package com.rafif.band9manager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure-Java battery telemetry ring buffer and honest discharge-cycle drain estimator.
 * Never fabricates chemical health % or cycle counts that Band 9 firmware does not expose.
 */
public final class BatteryStats {

    public static final int MAX_SNAPSHOTS = 120;
    public static final long DEDUP_WINDOW_SEC = 900L; // 15 minutes
    public static final long MIN_SPAN_SEC = 7200L;    // 2 hours
    public static final long MAX_LAST_CHARGE_SPAN_SEC = 60L * 86400L; // 60 days
    private static final int REBOUND_TOLERANCE_PCT = 2;
    private static final String FORMAT_HEADER = "v1";

    private BatteryStats() {}

    public static final class BatterySnapshot {
        public final long capturedAtSec;
        public final int capacity;
        public final int chargeStatus;
        public final long lastChargeTs;

        public BatterySnapshot(long capturedAtSec, int capacity, int chargeStatus, long lastChargeTs) {
            this.capturedAtSec = capturedAtSec;
            this.capacity = capacity;
            this.chargeStatus = chargeStatus;
            this.lastChargeTs = lastChargeTs;
        }

        public boolean isValid() {
            return capturedAtSec > 0L
                    && capacity >= 0 && capacity <= 100
                    && chargeStatus >= 0 && chargeStatus <= 3
                    && lastChargeTs >= 0L;
        }

        public boolean isChargingOrFull() {
            return chargeStatus == Band9Protocol.CHARGE_CHARGING
                    || chargeStatus == Band9Protocol.CHARGE_FULL;
        }
    }

    public static final class AppendResult {
        public final List<BatterySnapshot> snapshots;
        public final boolean changed;

        public AppendResult(List<BatterySnapshot> snapshots, boolean changed) {
            this.snapshots = snapshots;
            this.changed = changed;
        }
    }

    public static final class DrainSummary {
        public final boolean hasEstimate;
        public final boolean insufficientDrop;
        public final int sampleCount;
        public final long spanSec;
        public final int startCapacity;
        public final int endCapacity;
        public final double drainPctPerDay;
        public final double estimatedFullDays;
        public final boolean fromLastCharge;

        public DrainSummary(
                boolean hasEstimate,
                boolean insufficientDrop,
                int sampleCount,
                long spanSec,
                int startCapacity,
                int endCapacity,
                double drainPctPerDay,
                double estimatedFullDays
        ) {
            this(hasEstimate, insufficientDrop, sampleCount, spanSec,
                    startCapacity, endCapacity, drainPctPerDay, estimatedFullDays, false);
        }

        public DrainSummary(
                boolean hasEstimate,
                boolean insufficientDrop,
                int sampleCount,
                long spanSec,
                int startCapacity,
                int endCapacity,
                double drainPctPerDay,
                double estimatedFullDays,
                boolean fromLastCharge
        ) {
            this.hasEstimate = hasEstimate;
            this.insufficientDrop = insufficientDrop;
            this.sampleCount = sampleCount;
            this.spanSec = spanSec;
            this.startCapacity = startCapacity;
            this.endCapacity = endCapacity;
            this.drainPctPerDay = drainPctPerDay;
            this.estimatedFullDays = estimatedFullDays;
            this.fromLastCharge = fromLastCharge;
        }
    }

    public static String serialize(List<BatterySnapshot> list) {
        StringBuilder sb = new StringBuilder();
        sb.append(FORMAT_HEADER).append('\n');
        if (list == null || list.isEmpty()) return sb.toString();
        List<BatterySnapshot> trimmed = trimOldest(list);
        for (BatterySnapshot s : trimmed) {
            if (!s.isValid()) continue;
            sb.append(s.capturedAtSec)
                    .append(',')
                    .append(s.capacity)
                    .append(',')
                    .append(s.chargeStatus)
                    .append(',')
                    .append(s.lastChargeTs)
                    .append('\n');
        }
        return sb.toString();
    }

    public static List<BatterySnapshot> deserialize(String raw) {
        if (raw == null || raw.isEmpty()) return new ArrayList<>();
        String[] lines = raw.split("\\r?\\n");
        if (lines.length == 0 || !FORMAT_HEADER.equals(lines[0].trim())) {
            return new ArrayList<>();
        }
        List<BatterySnapshot> out = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split(",");
            if (parts.length != 4) continue;
            try {
                long ts = Long.parseLong(parts[0]);
                int cap = Integer.parseInt(parts[1]);
                int status = Integer.parseInt(parts[2]);
                long lastChg = Long.parseLong(parts[3]);
                BatterySnapshot snap = new BatterySnapshot(ts, cap, status, lastChg);
                if (snap.isValid()) out.add(snap);
            } catch (NumberFormatException ignored) {
                // Skip malformed entry safely
            }
        }
        out.sort(Comparator.comparingLong(s -> s.capturedAtSec));
        return trimOldest(out);
    }

    public static AppendResult appendSnapshot(List<BatterySnapshot> existing, BatterySnapshot incoming) {
        List<BatterySnapshot> base = existing != null ? new ArrayList<>(existing) : new ArrayList<>();
        if (incoming == null || !incoming.isValid()) {
            return new AppendResult(trimOldest(base), false);
        }
        if (!base.isEmpty()) {
            BatterySnapshot last = base.get(base.size() - 1);
            if (incoming.capturedAtSec < last.capturedAtSec) {
                return new AppendResult(trimOldest(base), false);
            }
            if (incoming.capacity == last.capacity
                    && incoming.chargeStatus == last.chargeStatus
                    && incoming.lastChargeTs == last.lastChargeTs
                    && (incoming.capturedAtSec - last.capturedAtSec) < DEDUP_WINDOW_SEC) {
                return new AppendResult(trimOldest(base), false);
            }
        }
        base.add(incoming);
        return new AppendResult(trimOldest(base), true);
    }

    /**
     * Merges existing and imported snapshots sorted ascending by capturedAtSec.
     * On timestamp ties, richer records (known chargeStatus or non-zero lastChargeTs) win.
     * Applies 15-minute deduplication and caps to MAX_SNAPSHOTS newest entries.
     */
    public static List<BatterySnapshot> mergeSnapshots(
            List<BatterySnapshot> existing,
            List<BatterySnapshot> imported
    ) {
        List<BatterySnapshot> combined = new ArrayList<>();
        if (existing != null) {
            for (BatterySnapshot s : existing) {
                if (s != null && s.isValid()) combined.add(s);
            }
        }
        if (imported != null) {
            for (BatterySnapshot s : imported) {
                if (s != null && s.isValid()) combined.add(s);
            }
        }
        if (combined.isEmpty()) return combined;

        combined.sort((a, b) -> {
            int cmp = Long.compare(a.capturedAtSec, b.capturedAtSec);
            if (cmp != 0) return cmp;
            int scoreA = richnessScore(a);
            int scoreB = richnessScore(b);
            return Integer.compare(scoreB, scoreA); // richer record first
        });

        List<BatterySnapshot> merged = new ArrayList<>();
        for (BatterySnapshot s : combined) {
            if (!merged.isEmpty()) {
                BatterySnapshot last = merged.get(merged.size() - 1);
                if (s.capturedAtSec == last.capturedAtSec) {
                    // Already kept the richer record at this exact second
                    continue;
                }
            }
            AppendResult ar = appendSnapshot(merged, s);
            merged = ar.snapshots;
        }
        return trimOldest(merged);
    }

    private static int richnessScore(BatterySnapshot s) {
        int score = 0;
        if (s.chargeStatus != Band9Protocol.CHARGE_UNKNOWN) score += 2;
        if (s.lastChargeTs > 0L) score += 4;
        return score;
    }

    public static List<List<BatterySnapshot>> segmentDischargeCycles(List<BatterySnapshot> snapshots) {
        List<List<BatterySnapshot>> cycles = new ArrayList<>();
        if (snapshots == null || snapshots.isEmpty()) return cycles;

        List<BatterySnapshot> current = new ArrayList<>();
        boolean sawChargeSinceLast = false;

        for (BatterySnapshot s : snapshots) {
            if (!s.isValid()) continue;
            if (s.isChargingOrFull()) {
                if (!current.isEmpty()) {
                    cycles.add(current);
                    current = new ArrayList<>();
                }
                sawChargeSinceLast = true;
                continue;
            }
            if (!current.isEmpty()) {
                BatterySnapshot prev = current.get(current.size() - 1);
                boolean chargeTsChanged = (s.lastChargeTs > 0L && prev.lastChargeTs > 0L && s.lastChargeTs != prev.lastChargeTs)
                        || (prev.lastChargeTs == 0L && s.lastChargeTs > prev.capturedAtSec);
                boolean capacityJumped = s.capacity > prev.capacity + REBOUND_TOLERANCE_PCT;
                boolean nonMonotonic = s.capturedAtSec <= prev.capturedAtSec;
                if (sawChargeSinceLast || chargeTsChanged || capacityJumped || nonMonotonic) {
                    cycles.add(current);
                    current = new ArrayList<>();
                }
            }
            current.add(s);
            sawChargeSinceLast = false;
        }
        if (!current.isEmpty()) {
            cycles.add(current);
        }
        return cycles;
    }

    public static DrainSummary computeDrainSummary(List<BatterySnapshot> snapshots) {
        List<List<BatterySnapshot>> cycles = segmentDischargeCycles(snapshots);
        DrainSummary primaryInsufficient = null;
        if (!cycles.isEmpty()) {
            // Step 1 (Primary): pick the most recent contiguous discharge cycle with size >= 2 and spanSec >= 7200L
            for (int i = cycles.size() - 1; i >= 0; i--) {
                List<BatterySnapshot> cycle = cycles.get(i);
                if (cycle.size() < 2) continue;
                BatterySnapshot first = cycle.get(0);
                BatterySnapshot last = cycle.get(cycle.size() - 1);
                long spanSec = last.capturedAtSec - first.capturedAtSec;
                if (spanSec < MIN_SPAN_SEC) continue;
                int dropPct = first.capacity - last.capacity;
                if (dropPct > 0) {
                    double spanDays = spanSec / 86400.0;
                    double drainPctPerDay = dropPct / spanDays;
                    double estimatedFullDays = 100.0 / drainPctPerDay;
                    return new DrainSummary(
                            true, false, cycle.size(), spanSec,
                            first.capacity, last.capacity,
                            drainPctPerDay, estimatedFullDays, false
                    );
                } else if (primaryInsufficient == null) {
                    primaryInsufficient = new DrainSummary(
                            false, true, cycle.size(), spanSec,
                            first.capacity, last.capacity,
                            0.0, Double.NaN, false
                    );
                }
            }
        }

        // Step 2 (Fallback): single-connect estimate from lastChargeTs when no multi-snapshot cycle yields an estimate
        BatterySnapshot latestValid = null;
        if (snapshots != null) {
            for (int i = snapshots.size() - 1; i >= 0; i--) {
                BatterySnapshot s = snapshots.get(i);
                if (s != null && s.isValid()) {
                    latestValid = s;
                    break;
                }
            }
        }
        if (latestValid != null
                && !latestValid.isChargingOrFull()
                && latestValid.capacity < 100
                && latestValid.lastChargeTs > 0L) {
            long spanSec = latestValid.capturedAtSec - latestValid.lastChargeTs;
            if (spanSec >= MIN_SPAN_SEC && spanSec <= MAX_LAST_CHARGE_SPAN_SEC) {
                int dropPct = 100 - latestValid.capacity;
                double drainPctPerDay = (dropPct * 86400.0) / spanSec;
                double estimatedFullDays = 100.0 / drainPctPerDay;
                return new DrainSummary(
                        true, false, 1, spanSec,
                        100, latestValid.capacity,
                        drainPctPerDay, estimatedFullDays, true
                );
            }
        }

        if (primaryInsufficient != null) {
            return primaryInsufficient;
        }
        if (cycles.isEmpty()) {
            return new DrainSummary(false, false, 0, 0L, 0, 0, 0.0, Double.NaN, false);
        }
        // No cycle meets >= 2h guard; report latest cycle's progress
        List<BatterySnapshot> latest = cycles.get(cycles.size() - 1);
        long span = latest.size() >= 2
                ? latest.get(latest.size() - 1).capturedAtSec - latest.get(0).capturedAtSec
                : 0L;
        return new DrainSummary(
                false, false, latest.size(), Math.max(0L, span),
                latest.get(0).capacity, latest.get(latest.size() - 1).capacity,
                0.0, Double.NaN, false
        );
    }

    private static List<BatterySnapshot> trimOldest(List<BatterySnapshot> input) {
        if (input.size() <= MAX_SNAPSHOTS) return new ArrayList<>(input);
        return new ArrayList<>(input.subList(input.size() - MAX_SNAPSHOTS, input.size()));
    }
}
