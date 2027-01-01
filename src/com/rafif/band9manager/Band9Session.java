package com.rafif.band9manager;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import com.rafif.band9manager.Band9Protocol.AuthStep2Reply;
import com.rafif.band9manager.Band9Protocol.DeviceCredential;
import com.rafif.band9manager.Band9Protocol.DeviceInfo;
import com.rafif.band9manager.Band9Protocol.DeviceStatus;
import com.rafif.band9manager.Band9Protocol.L1Config;
import com.rafif.band9manager.Band9Protocol.L1Frame;
import com.rafif.band9manager.Band9Protocol.L1StreamDecoder;
import com.rafif.band9manager.Band9Protocol.MassPrepareReply;
import com.rafif.band9manager.Band9Protocol.MiWearSessionKeys;
import com.rafif.band9manager.Band9Protocol.QuickAppItem;
import com.rafif.band9manager.Band9Protocol.RpkInfo;
import com.rafif.band9manager.Band9Protocol.RpkInstallResult;
import com.rafif.band9manager.Band9Protocol.RpkPrepareReply;
import com.rafif.band9manager.Band9Protocol.SppLinkDecoder;
import com.rafif.band9manager.Band9Protocol.SppLinkFrame;
import com.rafif.band9manager.Band9Protocol.StorageInfo;
import com.rafif.band9manager.Band9Protocol.WatchFaceItem;
import com.rafif.band9manager.Band9Protocol.WearPacketHeader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persistent Xiaomi Smart Band 9 RFCOMM SPP session controller.
 * Implements strict generation-token isolation, non-blocking disconnect outside writeLock,
 * single pending-request slot + unsolicited router, 25s one-shot heartbeat, and exact
 * destructive safety guards per analyzer-contract.md.
 */
public final class Band9Session {

    public static final UUID UUID_SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final long HEARTBEAT_INTERVAL_MS = 25_000L;
    private static final long HEARTBEAT_IDLE_THRESHOLD_MS = 20_000L;

    public enum State {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        TRANSFERRING
    }

    public interface Callback {
        void onStateChanged(State state, String detail);
        void onLog(String line);
        void onL1Config(L1Config config);
        void onDeviceInfo(DeviceInfo info);
        void onBatteryStatus(DeviceStatus status, boolean unsolicited);
        void onStorageInfo(StorageInfo storage);
        void onQuickApps(List<QuickAppItem> apps, boolean freshFetch);
        void onWatchFaces(List<WatchFaceItem> faces, boolean freshFetch);
        void onTransferProgress(int percent, String stage);
        void onInstallComplete(boolean success, String message);
        void onUnsolicitedInstallResult(RpkInstallResult result);
        void onRawProbeReply(int reqType, int reqId, byte[] rawPacket, String treeDump);
        void onActionError(String action, String message);
    }

    private interface PacketPredicate {
        boolean test(byte[] pkt, WearPacketHeader hdr);
    }

    private static final class PendingRequest {
        final int expectedType;
        final int expectedId;
        final PacketPredicate predicate;
        final CompletableFuture<byte[]> future;

        PendingRequest(int expectedType, int expectedId, PacketPredicate predicate, CompletableFuture<byte[]> future) {
            this.expectedType = expectedType;
            this.expectedId = expectedId;
            this.predicate = predicate;
            this.future = future;
        }

        boolean matches(byte[] pkt, WearPacketHeader hdr) {
            if (hdr == null) return false;
            if (expectedType >= 0 && hdr.type != expectedType) return false;
            if (expectedId >= 0 && hdr.id != expectedId) return false;
            return predicate == null || predicate.test(pkt, hdr);
        }
    }

    private final Context context;
    private final Callback callback;

    private final Object stateLock = new Object();
    private final Object writeLock = new Object();
    private final Object ackLock = new Object();

    private final AtomicLong sessionGen = new AtomicLong(0L);
    private final AtomicBoolean closed = new AtomicBoolean(true);

    private volatile State state = State.DISCONNECTED;
    private volatile BluetoothSocket activeSocket = null;
    private volatile OutputStream outputStream = null;
    private volatile Thread readerThread = null;
    private volatile AtomicBoolean activeReaderDetached = new AtomicBoolean(false);
    private volatile Throwable readerError = null;
    private volatile boolean l1Mode = false;
    private volatile MiWearSessionKeys sessionKeys = null;
    private volatile boolean authenticated = false;
    private volatile int waitingAckSeq = -1;
    private volatile CountDownLatch ackLatch = null;
    private volatile PendingRequest pendingReq = null;
    private volatile CompletableFuture<byte[]> installResultFuture = null;
    private volatile long lastActivityMs = 0L;
    private volatile int consecutiveHeartbeatTimeouts = 0;
    private volatile String connectedMac = null;

    private volatile List<WatchFaceItem> cachedWatchFaces = Collections.emptyList();
    private volatile List<QuickAppItem> cachedQuickApps = Collections.emptyList();

    private int txSeq = 0;
    private int maxPdu = 32768;

    private final BlockingQueue<SppLinkFrame> linkQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<byte[]> configQueue = new LinkedBlockingQueue<>();

    private final ExecutorService cmdExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Band9CmdExec");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Band9Heartbeat");
        t.setDaemon(true);
        return t;
    });
    private volatile ScheduledFuture<?> heartbeatFuture = null;
    private volatile Future<?> activeCmdFuture = null;
    private volatile boolean destroyed = false;

    public Band9Session(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    public State getState() {
        return state;
    }

    public String getConnectedMac() {
        return connectedMac;
    }

    public boolean isConnected() {
        State s = state;
        return s == State.CONNECTED || s == State.TRANSFERRING;
    }

    public static Set<String> getBondedMacs(Context context) {
        Set<String> result = new HashSet<>();
        try {
            BluetoothManager mgr = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = mgr != null ? mgr.getAdapter() : null;
            if (adapter == null || !adapter.isEnabled()) return result;
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice dev : bonded) {
                    String norm = Band9Protocol.normalizeMac(dev.getAddress());
                    if (norm != null) result.add(norm);
                }
            }
        } catch (Throwable ignored) {
            // Permission missing or BT disabled -> empty set per contract
        }
        return result;
    }

    public void connect(DeviceCredential credential, boolean forceIosAuth) {
        connect(credential, forceIosAuth, null);
    }

    public void connectAndInstall(DeviceCredential credential, boolean forceIosAuth, RpkInfo pendingRpk) {
        connect(credential, forceIosAuth, pendingRpk);
    }

    private void connect(DeviceCredential credential, boolean forceIosAuth, RpkInfo pendingRpk) {
        if (destroyed) return;
        if (credential == null || credential.mac == null || credential.keys.isEmpty()) {
            callback.onActionError("Connect", "No saved Band 9 credential. Import a Mi Fitness log first.");
            return;
        }
        final long gen;
        synchronized (stateLock) {
            if (state != State.DISCONNECTED) {
                log("Already " + state.name().toLowerCase(Locale.US) + "; ignoring duplicate connect.");
                return;
            }
            gen = sessionGen.incrementAndGet();
            closed.set(false);
            state = State.CONNECTING;
            connectedMac = credential.mac;
            consecutiveHeartbeatTimeouts = 0;
        }
        callback.onStateChanged(State.CONNECTING, "Connecting to " + Band9Protocol.redactMac(credential.mac));

        activeCmdFuture = cmdExecutor.submit(() -> {
            try {
                runConnectWithIosFallback(gen, credential, forceIosAuth);
                if (!isSessionActive(gen)) return;
                synchronized (stateLock) {
                    if (sessionGen.get() != gen || closed.get()) return;
                    state = State.CONNECTED;
                    lastActivityMs = SystemClock.elapsedRealtime();
                }
                callback.onStateChanged(State.CONNECTED, "Connected");
                runInitialSync(gen);
                if (isSessionActive(gen)) {
                    armHeartbeat(gen, HEARTBEAT_INTERVAL_MS);
                    if (pendingRpk != null) {
                        installRpkOnExecutor(gen, pendingRpk);
                    }
                }
            } catch (Throwable t) {
                if (isSessionActive(gen)) {
                    String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                    log("[ERR] Connect failed: " + msg);
                    disconnectIfGen(gen, msg);
                }
            }
        });
    }

    private void runConnectWithIosFallback(long gen, DeviceCredential cred, boolean forceIosAuth) throws Exception {
        try {
            runConnectAttempt(gen, cred, forceIosAuth);
        } catch (AuthSilentTimeoutException e) {
            if (!forceIosAuth && isSessionActive(gen)) {
                log("Auth step 4 timed out with Android PhoneInfo; retrying once with iOS fallback...");
                detachReaderAndCloseSocket();
                resetTransportFields();
                runConnectAttempt(gen, cred, true);
            } else {
                throw e;
            }
        }
    }

    private void resetTransportFields() {
        l1Mode = false;
        sessionKeys = null;
        authenticated = false;
        waitingAckSeq = -1;
        ackLatch = null;
        pendingReq = null;
        readerError = null;
        txSeq = 0;
        maxPdu = 32768;
        linkQueue.clear();
        configQueue.clear();
    }

    private void runConnectAttempt(long gen, DeviceCredential cred, boolean asIos) throws Exception {
        resetTransportFields();

        BluetoothManager mgr = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = mgr != null ? mgr.getAdapter() : null;
        if (adapter == null) throw new IOException("Bluetooth adapter is unavailable on this device.");
        if (!adapter.isEnabled()) throw new IOException("Phone Bluetooth is OFF. Turn Bluetooth ON and retry.");

        String targetMac = cred.mac;
        if (Band9Protocol.isSuffixMac(targetMac)) {
            DeviceCredential resolved = Band9Protocol.resolveSuffixCredential(cred, getBondedMacs(context));
            if (Band9Protocol.isSuffixMac(resolved.mac)) {
                throw new IOException("Log only contained MAC suffix " + Band9Protocol.redactMac(targetMac)
                        + " and no matching bonded Band was found on this phone.");
            }
            targetMac = resolved.mac;
        }
        BluetoothDevice device = adapter.getRemoteDevice(targetMac);
        try {
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                throw new IOException("Band " + Band9Protocol.redactMac(cred.mac)
                        + " is not bonded to this phone. Pair it in Mi Fitness first.");
            }
        } catch (SecurityException se) {
            throw new IOException("Bluetooth Connect permission is required.");
        }
        try {
            if (adapter.isDiscovering()) adapter.cancelDiscovery();
        } catch (SecurityException ignored) {
            // BLUETOOTH_SCAN optional
        }

        log("[1/4] Connecting RFCOMM SPP to " + Band9Protocol.redactMac(cred.mac) + "...");
        BluetoothSocket sock = connectRfcommWithFallbacks(gen, device);
        if (!isSessionActive(gen)) {
            closeQuiet(sock);
            throw new IOException("Session cancelled");
        }
        outputStream = sock.getOutputStream();
        startReaderThread(gen, sock.getInputStream());

        log("[2/4] Sending SPP link probe (BA DC FE)...");
        writeRaw(gen, Band9Protocol.encodeSppLinkProbe(1));
        SppLinkFrame linkReply = pollOrThrow(gen, linkQueue, 5000L, "SPP BA DC FE version reply");
        if (linkReply.payload.length < 1) throw new IOException("Empty SPP version reply from Band.");
        int protoVer = linkReply.payload[0] & 0xFF;
        String verStr = linkReply.payload.length >= 3
                ? ((linkReply.payload[0] & 0xFF) + "." + (linkReply.payload[1] & 0xFF) + "." + (linkReply.payload[2] & 0xFF))
                : String.valueOf(protoVer);
        log("      SPP link version: v" + verStr);
        if (protoVer < 2) throw new IOException("Unsupported legacy SPP v1 band (expected Band 9 V2).");
        l1Mode = true;

        log("[3/4] Negotiating L1 Session Config (0xA5A5)...");
        writeRaw(gen, Band9Protocol.encodeL1Frame(2, 0, Band9Protocol.L1_SESSION_CONFIG_REQ));
        byte[] cfgPayload = pollOrThrow(gen, configQueue, 6000L, "L1 Session Config response");
        L1Config cfg = Band9Protocol.parseL1ConfigTlv(cfgPayload);
        maxPdu = Math.min(maxPdu, cfg.maxPdu);
        log("      Band L1 config: " + cfg);
        callback.onL1Config(cfg);

        log("[4/4] Authenticating (" + cred.keys.size() + " key(s), mode=" + (asIos ? "iOS" : "Android") + ")...");
        byte[] phoneNonce = new byte[16];
        new SecureRandom().nextBytes(phoneNonce);

        byte[] step2Raw = sendAndWaitPacket(
                gen, 1, 1,
                Band9Protocol.buildAuthStep1Packet(phoneNonce),
                Band9Protocol.TYPE_ACCOUNT, 26,
                (pkt, hdr) -> Band9Protocol.parseAuthStep2Packet(pkt) != null,
                15_000L, "auth step2 (1/26)"
        );
        AuthStep2Reply step2 = Band9Protocol.parseAuthStep2Packet(step2Raw);
        if (step2 == null) throw new IOException("Malformed auth step2 packet.");

        MiWearSessionKeys matched = null;
        for (int i = 0; i < cred.keys.size(); i++) {
            MiWearSessionKeys derived = Band9Protocol.deriveMiWearKeys(cred.keys.get(i), phoneNonce, step2.watchNonce);
            byte[] expectedHmac = Band9Protocol.hmacSha256(
                    derived.decryptKey,
                    Band9Protocol.concat(step2.watchNonce, phoneNonce)
            );
            if (MessageDigest.isEqual(expectedHmac, step2.watchHmac)) {
                matched = derived;
                log("      Key #" + (i + 1) + " verified.");
                break;
            }
        }
        if (matched == null) {
            throw new IOException("Auth key mismatch. Export a newer log from Mi Fitness -> Settings -> About.");
        }
        sessionKeys = matched;

        String modelName = Build.MODEL != null && !Build.MODEL.isEmpty() ? Build.MODEL : "Android";
        byte[] step3 = Band9Protocol.buildAuthStep3Packet(
                matched, phoneNonce, step2.watchNonce, asIos, (float) Build.VERSION.SDK_INT, modelName
        );
        byte[] step4Raw;
        try {
            step4Raw = sendAndWaitPacket(
                    gen, 1, 1, step3,
                    Band9Protocol.TYPE_ACCOUNT, 27,
                    (pkt, hdr) -> Band9Protocol.parseAuthStep4Status(pkt) != null,
                    12_000L, "auth step4 (1/27)"
            );
        } catch (TimeoutIOException te) {
            throw new AuthSilentTimeoutException(te.getMessage());
        }
        Integer authStatus = Band9Protocol.parseAuthStep4Status(step4Raw);
        if (authStatus == null || (authStatus != 0 && authStatus != 1)) {
            throw new IOException("Band rejected auth step4 (status=" + authStatus + ").");
        }
        authenticated = true;
        log("      Authenticated (status=" + authStatus + ").");
    }

    private BluetoothSocket connectRfcommWithFallbacks(long gen, BluetoothDevice device) throws IOException {
        String[] labels = {
                "UUID 1101 (insecure)",
                "UUID 1101 (secure)",
                "RFCOMM Channel 5 (reflection)",
                "RFCOMM Channel 1 (reflection)"
        };
        IOException lastError = null;
        for (int attempt = 0; attempt < labels.length; attempt++) {
            if (!isSessionActive(gen)) throw new IOException("Session cancelled");
            BluetoothSocket candidate = null;
            try {
                log("      Trying " + labels[attempt] + "...");
                if (attempt == 0) {
                    candidate = device.createInsecureRfcommSocketToServiceRecord(UUID_SPP);
                } else if (attempt == 1) {
                    candidate = device.createRfcommSocketToServiceRecord(UUID_SPP);
                } else if (attempt == 2) {
                    candidate = createInsecureChannelSocket(device, 5);
                } else {
                    candidate = createInsecureChannelSocket(device, 1);
                }
                if (candidate == null) throw new IOException("Socket creation returned null");
                // Assign BEFORE connect() so disconnect() can immediately unblock via close()
                activeSocket = candidate;
                if (!isSessionActive(gen)) {
                    closeQuiet(candidate);
                    activeSocket = null;
                    throw new IOException("Session cancelled");
                }
                candidate.connect();
                if (!isSessionActive(gen)) {
                    closeQuiet(candidate);
                    throw new IOException("Session cancelled");
                }
                log("      RFCOMM connected via " + labels[attempt] + ".");
                return candidate;
            } catch (SecurityException se) {
                lastError = new IOException("Bluetooth permission denied: " + se.getMessage(), se);
                closeQuiet(candidate);
                if (activeSocket == candidate) activeSocket = null;
                throw lastError;
            } catch (IOException e) {
                lastError = e;
                if (!isSessionActive(gen)) {
                    closeQuiet(candidate);
                    throw new IOException("Session cancelled");
                }
                log("      " + labels[attempt] + " failed: " + e.getMessage());
                closeQuiet(candidate);
                if (activeSocket == candidate) activeSocket = null;
                try {
                    Thread.sleep(250L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted during RFCOMM connect");
                }
                if (!isSessionActive(gen)) throw new IOException("Session cancelled");
            }
        }
        throw new IOException(
                "Could not open RFCOMM SPP link (" + (lastError != null ? lastError.getMessage() : "unknown") + "). "
                        + "Mi Fitness may hold Channel 5: briefly force-stop Mi Fitness in Android Settings, keep Band 9 awake & close, then retry."
        );
    }

    private static BluetoothSocket createInsecureChannelSocket(BluetoothDevice device, int channel) {
        try {
            Method m = BluetoothDevice.class.getMethod("createInsecureRfcommSocket", int.class);
            return (BluetoothSocket) m.invoke(device, channel);
        } catch (Throwable t) {
            return null;
        }
    }

    // =========================================================================
    // Initial Sync & Heartbeat
    // =========================================================================

    private void runInitialSync(long gen) throws IOException {
        queryDeviceInfoInternal(gen);
        queryDeviceStatusInternal(gen, false);
        queryQuickAppsInternal(gen, true);
        queryWatchFacesInternal(gen, true);
        queryStorageInfoInternal(gen);
    }

    private void armHeartbeat(long gen, long delayMs) {
        if (!isSessionActive(gen) || destroyed) return;
        ScheduledFuture<?> prev = heartbeatFuture;
        if (prev != null) prev.cancel(false);
        heartbeatFuture = heartbeatScheduler.schedule(() -> {
            if (!isSessionActive(gen) || state != State.CONNECTED || destroyed) return;
            cmdExecutor.execute(() -> runHeartbeatTick(gen));
        }, Math.max(1000L, delayMs), TimeUnit.MILLISECONDS);
    }

    private void runHeartbeatTick(long gen) {
        if (!isSessionActive(gen) || state != State.CONNECTED) return;
        long elapsed = SystemClock.elapsedRealtime() - lastActivityMs;
        if (elapsed < HEARTBEAT_IDLE_THRESHOLD_MS) {
            armHeartbeat(gen, HEARTBEAT_INTERVAL_MS - elapsed);
            return;
        }
        try {
            byte[] resp = sendEncryptedAndWait(
                    gen, Band9Protocol.buildDeviceStatusRequest(),
                    Band9Protocol.TYPE_SYSTEM, Band9Protocol.SYS_GET_DEVICE_STATUS,
                    null, 5000L, "heartbeat (2/1)"
            );
            if (!isSessionActive(gen)) return;
            consecutiveHeartbeatTimeouts = 0;
            lastActivityMs = SystemClock.elapsedRealtime();
            DeviceStatus ds = Band9Protocol.parseDeviceStatusResponse(resp);
            if (ds != null) callback.onBatteryStatus(ds, false);
            armHeartbeat(gen, HEARTBEAT_INTERVAL_MS);
        } catch (TimeoutIOException te) {
            if (!isSessionActive(gen)) return;
            consecutiveHeartbeatTimeouts++;
            log("[WARN] Heartbeat 2/1 timed out (" + consecutiveHeartbeatTimeouts + "/2)");
            if (consecutiveHeartbeatTimeouts >= 2) {
                disconnectIfGen(gen, "Keep-alive timeout (2/1)");
            } else {
                armHeartbeat(gen, HEARTBEAT_INTERVAL_MS);
            }
        } catch (Throwable t) {
            if (isSessionActive(gen)) {
                disconnectIfGen(gen, "Connection lost: " + t.getMessage());
            }
        }
    }

    // =========================================================================
    // Public Commands (Serialized on cmdExecutor)
    // =========================================================================

    public void refreshAll() {
        submitConnectedCommand("Refresh", gen -> {
            queryDeviceStatusInternal(gen, false);
            queryStorageInfoInternal(gen);
            queryQuickAppsInternal(gen, true);
            queryWatchFacesInternal(gen, true);
        });
    }

    public void refreshQuickApps() {
        submitConnectedCommand("List QuickApps", gen -> queryQuickAppsInternal(gen, true));
    }

    public void refreshWatchFaces() {
        submitConnectedCommand("List WatchFaces", gen -> queryWatchFacesInternal(gen, true));
    }

    public void refreshDeviceStatus() {
        submitConnectedCommand("Refresh Battery", gen -> {
            queryDeviceStatusInternal(gen, false);
            queryStorageInfoInternal(gen);
        });
    }

    public void launchQuickApp(QuickAppItem item) {
        if (item == null || item.packageName.isEmpty()) {
            callback.onActionError("Open QuickApp", "Invalid QuickApp package.");
            return;
        }
        submitConnectedCommand("Open QuickApp", gen -> {
            byte[] req = Band9Protocol.buildLaunchQuickAppRequest(item.packageName, item.fingerprint, "");
            byte[] resp = sendEncryptedAndWait(
                    gen, req,
                    Band9Protocol.TYPE_THIRDPARTY_APP, Band9Protocol.TPA_LAUNCH_APP,
                    null, 8000L, "LAUNCH_APP (20/4)"
            );
            WearPacketHeader hdr = Band9Protocol.parseWearPacketHeader(resp);
            if (hdr == null || !hdr.isOk()) {
                callback.onActionError("Open QuickApp", "Band returned error " + (hdr != null ? hdr.errorCode : "null") + " for " + item.displayName());
                return;
            }
            lastActivityMs = SystemClock.elapsedRealtime();
            log("Opened QuickApp on Band 9: " + item.packageName);
        });
    }

    /**
     * Guarded QuickApp uninstall. Default-blocks when can_remove=false unless force=true.
     */
    public void removeQuickApp(QuickAppItem item, boolean force) {
        if (item == null || item.packageName.isEmpty()) {
            callback.onActionError("Uninstall QuickApp", "Invalid QuickApp package.");
            return;
        }
        if (!item.canRemove && !force) {
            callback.onActionError(
                    "Uninstall QuickApp",
                    "Blocked: system/locked QuickApp (can_remove=false). Confirmation required for Force Uninstall."
            );
            return;
        }
        submitConnectedCommand("Uninstall QuickApp", gen -> {
            if (!item.canRemove) {
                log("[WARN] Force-uninstalling locked QuickApp: " + item.packageName);
            }
            byte[] req = Band9Protocol.buildRemoveQuickAppRequest(item.packageName, item.fingerprint);
            byte[] resp = sendEncryptedAndWait(
                    gen, req,
                    Band9Protocol.TYPE_THIRDPARTY_APP, Band9Protocol.TPA_REMOVE_APP,
                    null, 10_000L, "REMOVE_APP (20/3)"
            );
            WearPacketHeader hdr = Band9Protocol.parseWearPacketHeader(resp);
            if (hdr == null || !hdr.isOk()) {
                callback.onActionError("Uninstall QuickApp",
                        "Band rejected uninstall (error=" + (hdr != null ? hdr.errorCode : "null") + ").");
                return;
            }
            lastActivityMs = SystemClock.elapsedRealtime();
            log("Uninstall acknowledged for " + item.packageName + "; verifying list...");
            List<QuickAppItem> after = queryQuickAppsInternal(gen, false);
            if (after != null) {
                for (QuickAppItem a : after) {
                    if (item.packageName.equals(a.packageName)) {
                        log("[WARN] " + item.packageName + " still appears in 20/0 list after uninstall.");
                        break;
                    }
                }
            }
            queryStorageInfoInternal(gen);
        });
    }

    public void setWatchFace(WatchFaceItem item) {
        if (item == null || item.id.isEmpty()) {
            callback.onActionError("Set WatchFace", "Invalid watchface ID.");
            return;
        }
        submitConnectedCommand("Set WatchFace", gen -> {
            byte[] req = Band9Protocol.buildSetWatchFaceRequest(item.id);
            byte[] resp = sendEncryptedAndWait(
                    gen, req,
                    Band9Protocol.TYPE_WATCH_FACE, Band9Protocol.WF_SET_WATCH_FACE,
                    null, 10_000L, "SET_WATCH_FACE (4/1)"
            );
            Boolean ok = Band9Protocol.parseWatchFaceActionSuccess(resp, Band9Protocol.WF_SET_WATCH_FACE);
            if (!Boolean.TRUE.equals(ok)) {
                WearPacketHeader hdr = Band9Protocol.parseWearPacketHeader(resp);
                callback.onActionError("Set WatchFace",
                        "Band rejected switch to " + item.displayName()
                                + (hdr != null && hdr.errorCode != null ? (" (error=" + hdr.errorCode + ")") : ""));
                return;
            }
            lastActivityMs = SystemClock.elapsedRealtime();
            log("Active watchface switched to: " + item.displayName() + " (" + item.id + ")");
            queryWatchFacesInternal(gen, false);
        });
    }

    /**
     * Hard-blocked watchface deletion: NO force parameter exists.
     */
    public void removeWatchFace(WatchFaceItem item) {
        if (item == null || item.id.isEmpty()) {
            callback.onActionError("Delete WatchFace", "Invalid watchface ID.");
            return;
        }
        if (item.isCurrent || isWatchFaceMarkedCurrentInCache(item.id)) {
            callback.onActionError("Delete WatchFace", "Cannot delete the active watchface. Switch active watchface first.");
            return;
        }
        if (!item.canRemove) {
            callback.onActionError("Delete WatchFace", "System watchface is non-removable (can_remove=false).");
            return;
        }
        submitConnectedCommand("Delete WatchFace", gen -> {
            // Re-check against latest cached 4/0 list on cmdExecutor to prevent TOCTOU behind in-flight setWatchFace
            if (isWatchFaceMarkedCurrentInCache(item.id)) {
                callback.onActionError("Delete WatchFace", "Cannot delete the active watchface. Switch active watchface first.");
                return;
            }
            if (!item.canRemove) {
                callback.onActionError("Delete WatchFace", "System watchface is non-removable (can_remove=false).");
                return;
            }
            byte[] req = Band9Protocol.buildRemoveWatchFaceRequest(item.id);
            byte[] resp = sendEncryptedAndWait(
                    gen, req,
                    Band9Protocol.TYPE_WATCH_FACE, Band9Protocol.WF_REMOVE_WATCH_FACE,
                    null, 10_000L, "REMOVE_WATCH_FACE (4/2)"
            );
            Boolean ok = Band9Protocol.parseWatchFaceActionSuccess(resp, Band9Protocol.WF_REMOVE_WATCH_FACE);
            if (!Boolean.TRUE.equals(ok)) {
                WearPacketHeader hdr = Band9Protocol.parseWearPacketHeader(resp);
                callback.onActionError("Delete WatchFace",
                        "Band rejected deleting " + item.displayName()
                                + (hdr != null && hdr.errorCode != null ? (" (error=" + hdr.errorCode + ")") : ""));
                return;
            }
            lastActivityMs = SystemClock.elapsedRealtime();
            log("Deleted watchface: " + item.displayName() + " (" + item.id + ")");
            queryWatchFacesInternal(gen, false);
            queryStorageInfoInternal(gen);
        });
    }

    private boolean isWatchFaceMarkedCurrentInCache(String id) {
        for (WatchFaceItem f : cachedWatchFaces) {
            if (id.equals(f.id) && f.isCurrent) return true;
        }
        return false;
    }

    public void sendRawProbe(int type, int id, byte[] rawExtraFields) {
        final byte[] pkt;
        try {
            pkt = Band9Protocol.buildRawWearPacket(type, id, rawExtraFields);
        } catch (IllegalArgumentException e) {
            callback.onActionError("Raw Probe", e.getMessage());
            return;
        }
        submitConnectedCommand("Raw Probe", gen -> {
            log(String.format(Locale.US, "[PROBE TX %d/%d] %s", type, id, Band9Protocol.bytesToHex(pkt)));
            byte[] resp = sendEncryptedAndWait(
                    gen, pkt, type, id, null, 8000L, "raw probe (" + type + "/" + id + ")"
            );
            lastActivityMs = SystemClock.elapsedRealtime();
            String tree = Band9Protocol.dumpProtobufTree(resp);
            callback.onRawProbeReply(type, id, resp, tree);
        });
    }

    public void installRpk(RpkInfo rpk) {
        if (rpk == null) {
            callback.onActionError("Install RPK", "No .rpk file selected.");
            return;
        }
        submitConnectedCommand("Install RPK", gen -> installRpkOnExecutor(gen, rpk));
    }

    private void installRpkOnExecutor(long gen, RpkInfo rpk) {
        if (!isSessionActive(gen)) return;
        ScheduledFuture<?> hf = heartbeatFuture;
        if (hf != null) hf.cancel(false);

        synchronized (stateLock) {
            if (sessionGen.get() != gen || closed.get() || state != State.CONNECTED) return;
            state = State.TRANSFERRING;
        }
        callback.onStateChanged(State.TRANSFERRING, "Installing " + rpk.packageName);
        callback.onTransferProgress(6, "Preparing RPK");

        CompletableFuture<byte[]> resFuture = new CompletableFuture<>();
        boolean success = false;
        String finalMsg = "";

        try {
            log(String.format(
                    Locale.US,
                    "[RPK] Prepare: %s v%s (code=%d, %,d B)",
                    rpk.packageName, rpk.versionName, rpk.versionCode, rpk.rawBytes.length
            ));
            byte[] prepRaw = sendEncryptedAndWait(
                    gen,
                    Band9Protocol.buildRpkPreparePacket(rpk.packageName, rpk.versionCode, rpk.rawBytes.length),
                    Band9Protocol.TYPE_THIRDPARTY_APP, Band9Protocol.TPA_PREPARE_INSTALL_APP,
                    (pkt, hdr) -> Band9Protocol.parseRpkPrepareResponse(pkt) != null,
                    20_000L, "RPK_PREPARE (20/1)"
            );
            RpkPrepareReply prep = Band9Protocol.parseRpkPrepareResponse(prepRaw);
            if (prep == null || prep.status != 0) {
                throw new IOException("Band rejected RPK_PREPARE (status=" + (prep != null ? prep.status : "null") + ").");
            }

            // Allocate (20, 2) future BEFORE MASS_PREPARE so early cached-install pushes never race
            installResultFuture = resFuture;

            byte[] massRaw = sendEncryptedAndWait(
                    gen,
                    Band9Protocol.buildMassPreparePacket(rpk.md5, rpk.rawBytes.length),
                    Band9Protocol.TYPE_MASS, 0,
                    (pkt, hdr) -> Band9Protocol.parseMassPrepareResponse(pkt) != null,
                    20_000L, "MASS_PREPARE (22/0)"
            );
            MassPrepareReply mass = Band9Protocol.parseMassPrepareResponse(massRaw);
            if (mass == null || mass.status != 0) {
                throw new IOException("Band rejected MASS_PREPARE (status=" + (mass != null ? mass.status : "null") + ").");
            }
            if (mass.md5 != null && !Arrays.equals(mass.md5, rpk.md5)) {
                throw new IOException("Band returned mismatched MD5 in MASS_PREPARE.");
            }

            int sliceSize = mass.sliceSize != null ? mass.sliceSize : (prep.sliceSize != null ? prep.sliceSize : 4096);
            sliceSize = Math.min(sliceSize, Math.max(maxPdu - 64, 512));

            if (mass.resumeOffset < rpk.rawBytes.length) {
                List<byte[]> parts = Band9Protocol.buildMassParts(rpk, mass.resumeOffset, sliceSize);
                log(String.format(Locale.US, "      MASS READY (resume=%d, slice=%d B, parts=%d)",
                        mass.resumeOffset, sliceSize, parts.size()));
                for (int i = 0; i < parts.size(); i++) {
                    if (!isSessionActive(gen)) throw new IOException("Session disconnected");
                    sendL1DataReliable(gen, 2, 1, parts.get(i), 6000L);
                    int pct = 12 + (int) (((i + 1) * 78L) / parts.size());
                    callback.onTransferProgress(pct, String.format(Locale.US, "Uploading %d/%d", i + 1, parts.size()));
                }
            } else {
                log("      Band already cached full .rpk; waiting for install result...");
            }

            callback.onTransferProgress(94, "Installing on Band 9");
            byte[] resRaw;
            try {
                resRaw = resFuture.get(120_000L, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                throw new TimeoutIOException("Timeout waiting for RPK_INSTALL_RESULT (20/2)");
            } catch (ExecutionException ee) {
                throw new IOException(ee.getCause() != null ? ee.getCause().getMessage() : "Install aborted", ee.getCause());
            } catch (CancellationException ce) {
                throw new IOException("Install cancelled");
            }
            RpkInstallResult result = Band9Protocol.parseRpkInstallResult(resRaw);
            if (result == null || result.status != 0) {
                throw new IOException("Install failed on Band 9 (status="
                        + (result != null ? result.status : "null") + ").");
            }
            success = true;
            String installedPkg = result.packageName.isEmpty() ? rpk.packageName : result.packageName;
            finalMsg = "Installed " + installedPkg;
            callback.onTransferProgress(100, "Installed");
            log("SUCCESS: " + finalMsg);
        } catch (Throwable t) {
            finalMsg = t.getMessage() != null ? t.getMessage() : "Install error";
            log("[ERR] Install failed: " + finalMsg);
            if (t instanceof IOException && !isSessionActive(gen)) {
                return;
            }
        } finally {
            if (installResultFuture == resFuture) {
                installResultFuture = null;
            }
            boolean restored = false;
            if (isSessionActive(gen)) {
                synchronized (stateLock) {
                    if (sessionGen.get() == gen && !closed.get() && state == State.TRANSFERRING) {
                        state = State.CONNECTED;
                        lastActivityMs = SystemClock.elapsedRealtime();
                        restored = true;
                    }
                }
            }
            if (restored) {
                callback.onStateChanged(State.CONNECTED, "Connected");
                callback.onInstallComplete(success, finalMsg);
                if (success) {
                    try {
                        queryQuickAppsInternal(gen, true);
                        queryStorageInfoInternal(gen);
                    } catch (IOException ignored) {
                        // Non-fatal follow-up refresh
                    }
                }
                armHeartbeat(gen, HEARTBEAT_INTERVAL_MS);
            } else {
                callback.onInstallComplete(false, finalMsg.isEmpty() ? "Disconnected during transfer" : finalMsg);
            }
        }
    }

    // =========================================================================
    // Internal Serialized Queries
    // =========================================================================

    private void queryDeviceInfoInternal(long gen) throws IOException {
        try {
            byte[] resp = sendEncryptedAndWait(
                    gen, Band9Protocol.buildDeviceInfoProbe(),
                    Band9Protocol.TYPE_SYSTEM, Band9Protocol.SYS_GET_DEVICE_INFO,
                    null, 5000L, "GET_DEVICE_INFO (2/2)"
            );
            DeviceInfo info = Band9Protocol.parseDeviceInfoResponse(resp);
            if (info != null) {
                // Never log raw serialNumber or imei
                log("Device: " + info.model + " · FW " + info.firmwareVersion + " · SN " + Band9Protocol.redactSerial(info.serialNumber));
                callback.onDeviceInfo(info);
            }
            lastActivityMs = SystemClock.elapsedRealtime();
        } catch (TimeoutIOException e) {
            log("[WARN] Device info (2/2) timed out; continuing.");
        }
    }

    private void queryDeviceStatusInternal(long gen, boolean unsolicited) throws IOException {
        try {
            byte[] resp = sendEncryptedAndWait(
                    gen, Band9Protocol.buildDeviceStatusRequest(),
                    Band9Protocol.TYPE_SYSTEM, Band9Protocol.SYS_GET_DEVICE_STATUS,
                    null, 5000L, "GET_DEVICE_STATUS (2/1)"
            );
            DeviceStatus ds = Band9Protocol.parseDeviceStatusResponse(resp);
            if (ds != null) {
                log("Battery: " + ds.capacity + "% (" + ds.chargeStatusLabel() + ")");
                callback.onBatteryStatus(ds, unsolicited);
            } else {
                log("[WARN] Battery status (2/1) unparsed (" + resp.length + " B).");
            }
            lastActivityMs = SystemClock.elapsedRealtime();
        } catch (TimeoutIOException e) {
            log("[WARN] Battery status (2/1) timed out; continuing.");
        }
    }

    private void queryStorageInfoInternal(long gen) throws IOException {
        try {
            byte[] resp = sendEncryptedAndWait(
                    gen, Band9Protocol.buildStorageInfoRequest(),
                    Band9Protocol.TYPE_SYSTEM, Band9Protocol.SYS_GET_STORAGE_INFO,
                    null, 2500L, "GET_STORAGE_INFO (2/62)"
            );
            StorageInfo st = Band9Protocol.parseStorageInfoResponse(resp);
            if (st != null) {
                log("Storage: " + Band9Protocol.formatBytes(st.usedBytes) + " / " + Band9Protocol.formatBytes(st.totalBytes));
                callback.onStorageInfo(st);
            } else {
                log("[INFO] Storage info (2/62) not reported by firmware (" + resp.length + " B).");
            }
            lastActivityMs = SystemClock.elapsedRealtime();
        } catch (TimeoutIOException e) {
            log("[INFO] Storage info (2/62) not supported on this firmware; skipped.");
        }
    }

    private List<QuickAppItem> queryQuickAppsInternal(long gen, boolean freshFetch) throws IOException {
        try {
            byte[] resp = sendEncryptedAndWait(
                    gen, Band9Protocol.buildQuickAppListRequest(),
                    Band9Protocol.TYPE_THIRDPARTY_APP, Band9Protocol.TPA_GET_INSTALLED_LIST,
                    null, 7000L, "QuickApp list (20/0)"
            );
            List<QuickAppItem> apps = Band9Protocol.parseQuickAppListResponse(resp);
            if (apps != null) {
                int removable = 0;
                for (QuickAppItem a : apps) if (a.canRemove) removable++;
                log("QuickApps (20/0): " + apps.size() + " installed (" + removable + " removable)");
                cachedQuickApps = apps;
                callback.onQuickApps(apps, freshFetch);
            } else {
                log("[WARN] Could not parse QuickApp list (20/0) (" + resp.length + " B).");
            }
            lastActivityMs = SystemClock.elapsedRealtime();
            return apps;
        } catch (TimeoutIOException e) {
            log("[WARN] QuickApp list (20/0) timed out; continuing.");
            return null;
        }
    }

    private List<WatchFaceItem> queryWatchFacesInternal(long gen, boolean freshFetch) throws IOException {
        try {
            byte[] resp = sendEncryptedAndWait(
                    gen, Band9Protocol.buildWatchFaceListRequest(),
                    Band9Protocol.TYPE_WATCH_FACE, Band9Protocol.WF_GET_INSTALLED_LIST,
                    null, 7000L, "WatchFace list (4/0)"
            );
            List<WatchFaceItem> faces = Band9Protocol.parseWatchFaceListResponse(resp);
            if (faces != null) {
                log("WatchFaces (4/0): " + faces.size() + " installed");
                cachedWatchFaces = faces;
                callback.onWatchFaces(faces, freshFetch);
            } else {
                log("[WARN] Could not parse WatchFace list (4/0) (" + resp.length + " B).");
            }
            lastActivityMs = SystemClock.elapsedRealtime();
            return faces;
        } catch (TimeoutIOException e) {
            log("[WARN] WatchFace list (4/0) timed out; continuing.");
            return null;
        }
    }

    private interface SessionTask {
        void run(long gen) throws Exception;
    }

    private void submitConnectedCommand(String actionName, SessionTask task) {
        if (destroyed) return;
        final long gen = sessionGen.get();
        if (!isSessionActive(gen) || state != State.CONNECTED) {
            callback.onActionError(actionName, state == State.TRANSFERRING
                    ? "Wait for the current .rpk transfer to finish."
                    : "Not connected to Band 9.");
            return;
        }
        activeCmdFuture = cmdExecutor.submit(() -> {
            if (!isSessionActive(gen) || state != State.CONNECTED) return;
            try {
                task.run(gen);
            } catch (TimeoutIOException te) {
                if (isSessionActive(gen)) {
                    callback.onActionError(actionName, te.getMessage());
                }
            } catch (IOException ioe) {
                if (isSessionActive(gen)) {
                    disconnectIfGen(gen, "Connection lost: " + ioe.getMessage());
                }
            } catch (Throwable t) {
                if (isSessionActive(gen)) {
                    callback.onActionError(actionName, t.getMessage() != null ? t.getMessage() : "Command failed");
                }
            }
        });
    }

    // =========================================================================
    // Reader Thread, Pending Slot & Unsolicited Router
    // =========================================================================

    private void startReaderThread(long gen, InputStream inputStream) {
        final AtomicBoolean detached = new AtomicBoolean(false);
        activeReaderDetached = detached;
        Thread t = new Thread(() -> {
            SppLinkDecoder linkDecoder = new SppLinkDecoder();
            L1StreamDecoder l1Decoder = new L1StreamDecoder();
            byte[] buf = new byte[4096];
            try {
                while (isSessionActive(gen) && !detached.get()) {
                    int n = inputStream.read(buf);
                    if (n < 0) {
                        throw new IOException("Band closed RFCOMM stream (EOF)");
                    }
                    if (n == 0) continue;
                    if (!l1Mode) {
                        for (SppLinkFrame f : linkDecoder.feed(buf, 0, n)) {
                            linkQueue.offer(f);
                        }
                    } else {
                        for (L1Frame frame : l1Decoder.feed(buf, 0, n)) {
                            handleL1Rx(gen, detached, frame);
                        }
                    }
                }
            } catch (Throwable err) {
                if (isSessionActive(gen) && !detached.get() && Thread.currentThread() == readerThread) {
                    readerError = err;
                    failWaiters(err);
                    disconnectIfGen(gen, err.getMessage() != null ? err.getMessage() : "RFCOMM stream closed");
                }
            }
        }, "Band9SppReader-" + gen);
        t.setDaemon(true);
        readerThread = t;
        t.start();
    }

    private void handleL1Rx(long gen, AtomicBoolean detached, L1Frame frame) throws IOException, GeneralSecurityException {
        if (!isSessionActive(gen) || detached.get()) return;
        if (frame.type == 1) {
            synchronized (ackLock) {
                if (ackLatch != null && frame.seq == waitingAckSeq) {
                    ackLatch.countDown();
                }
            }
            return;
        }
        if (frame.type == 2) {
            configQueue.offer(frame.payload);
            return;
        }
        if (frame.type == 3) {
            // Always ACK immediately
            writeRaw(gen, Band9Protocol.encodeL1Ack(frame.seq));
            if (frame.payload.length < 2) return;
            int ch = frame.payload[0] & 0xFF;
            int sub = frame.payload[1] & 0xFF;
            if (ch != 1) return;
            byte[] body = Arrays.copyOfRange(frame.payload, 2, frame.payload.length);
            byte[] pkt;
            if (sub == 1) {
                pkt = body;
            } else if (sub == 2) {
                MiWearSessionKeys k = sessionKeys;
                if (k == null || !authenticated) return;
                pkt = Band9Protocol.aesCtrV2Crypt(k.decryptKey, body);
            } else {
                return;
            }
            routeWearPacket(gen, pkt);
        }
    }

    private void routeWearPacket(long gen, byte[] pkt) {
        if (!isSessionActive(gen)) return;
        WearPacketHeader hdr = Band9Protocol.parseWearPacketHeader(pkt);

        // 1. Check active pending request slot
        PendingRequest pr = pendingReq;
        if (pr != null && pr.matches(pkt, hdr)) {
            pr.future.complete(pkt);
            return;
        }

        if (hdr == null) {
            log("[RX unsolicited malformed (" + pkt.length + " B)]");
            return;
        }

        // 2. (20, 2) REPORT_INSTALL_RESULT race guard
        if (hdr.type == Band9Protocol.TYPE_THIRDPARTY_APP && hdr.id == Band9Protocol.TPA_REPORT_INSTALL_RESULT) {
            CompletableFuture<byte[]> irf = installResultFuture;
            if (irf != null) {
                irf.complete(pkt);
            } else {
                RpkInstallResult res = Band9Protocol.parseRpkInstallResult(pkt);
                if (res != null) {
                    callback.onUnsolicitedInstallResult(res);
                }
            }
            return;
        }

        // 3. Unsolicited battery push (2/97 or 2/1)
        if (hdr.type == Band9Protocol.TYPE_SYSTEM
                && (hdr.id == Band9Protocol.SYS_UNSOLICITED_BATTERY || hdr.id == Band9Protocol.SYS_GET_DEVICE_STATUS)) {
            DeviceStatus ds = Band9Protocol.parseDeviceStatusResponse(pkt);
            if (ds != null) {
                callback.onBatteryStatus(ds, true);
                return;
            }
        }

        // 3b. Unsolicited QuickApp list (20/0) pushed by Band 9 on connect
        if (hdr.type == Band9Protocol.TYPE_THIRDPARTY_APP && hdr.id == Band9Protocol.TPA_GET_INSTALLED_LIST) {
            List<QuickAppItem> apps = Band9Protocol.parseQuickAppListResponse(pkt);
            if (apps != null) {
                log("[RX push 20/0] QuickApps: " + apps.size() + " installed");
                cachedQuickApps = apps;
                callback.onQuickApps(apps, true);
                return;
            }
        }

        // 3c. Unsolicited WatchFace list (4/0)
        if (hdr.type == Band9Protocol.TYPE_WATCH_FACE && hdr.id == Band9Protocol.WF_GET_INSTALLED_LIST) {
            List<WatchFaceItem> faces = Band9Protocol.parseWatchFaceListResponse(pkt);
            if (faces != null) {
                log("[RX push 4/0] WatchFaces: " + faces.size() + " installed");
                cachedWatchFaces = faces;
                callback.onWatchFaces(faces, true);
                return;
            }
        }

        // 4. Discard unknown unsolicited packets safely
        log("[RX unsolicited " + hdr.type + "/" + hdr.id + " (" + pkt.length + " B)]");
    }

    // =========================================================================
    // Low-Level Reliable L1 TX / RX
    // =========================================================================

    private byte[] sendEncryptedAndWait(
            long gen, byte[] wearPkt, int expectedType, int expectedId,
            PacketPredicate predicate, long timeoutMs, String label
    ) throws IOException {
        MiWearSessionKeys k = sessionKeys;
        if (k == null || !authenticated) {
            throw new IllegalStateException("Session not authenticated");
        }
        byte[] enc;
        try {
            enc = Band9Protocol.aesCtrV2Crypt(k.encryptKey, wearPkt);
        } catch (GeneralSecurityException e) {
            throw new IOException("Encryption failed: " + e.getMessage(), e);
        }
        return sendAndWaitPacket(gen, 1, 2, enc, expectedType, expectedId, predicate, timeoutMs, label);
    }

    private byte[] sendAndWaitPacket(
            long gen, int channel, int subFlags, byte[] body,
            int expectedType, int expectedId, PacketPredicate predicate,
            long timeoutMs, String label
    ) throws IOException {
        CompletableFuture<byte[]> fut = new CompletableFuture<>();
        PendingRequest req = new PendingRequest(expectedType, expectedId, predicate, fut);
        // Ordering invariant: install pendingReq BEFORE sending frame
        pendingReq = req;
        try {
            sendL1DataReliable(gen, channel, subFlags, body, 5000L);
            try {
                return fut.get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                throw new TimeoutIOException("Timeout waiting for " + label);
            } catch (ExecutionException ee) {
                Throwable cause = ee.getCause();
                throw new IOException(cause != null ? cause.getMessage() : ("Error waiting for " + label), cause);
            } catch (CancellationException ce) {
                throw new IOException("Cancelled waiting for " + label);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted waiting for " + label);
            }
        } finally {
            if (pendingReq == req) {
                pendingReq = null;
            }
        }
    }

    private void sendL1DataReliable(long gen, int channel, int subFlags, byte[] body, long timeoutMs) throws IOException {
        int seq = txSeq & 0xFF;
        txSeq = (txSeq + 1) & 0xFF;
        byte[] frame = Band9Protocol.encodeL1DataFrame(seq, channel, subFlags, body);

        for (int attempt = 1; attempt <= 3; attempt++) {
            if (!isSessionActive(gen)) throw new IOException("Session disconnected");
            checkReaderError();
            CountDownLatch latch = new CountDownLatch(1);
            synchronized (ackLock) {
                waitingAckSeq = seq;
                ackLatch = latch;
            }
            writeRaw(gen, frame);
            try {
                boolean gotAck = latch.await(timeoutMs, TimeUnit.MILLISECONDS);
                // Guard against false-positive countDown() from disconnect()
                if (!isSessionActive(gen)) throw new IOException("Session disconnected");
                checkReaderError();
                if (gotAck) return;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted waiting for L1 ACK");
            } finally {
                synchronized (ackLock) {
                    if (ackLatch == latch) {
                        ackLatch = null;
                        waitingAckSeq = -1;
                    }
                }
            }
            if (!isSessionActive(gen)) throw new IOException("Session disconnected");
            checkReaderError();
            if (attempt == 3) {
                throw new TimeoutIOException("L1 ACK timeout (ch=" + channel + ", seq=" + seq + ")");
            }
            log("      [RETRY] L1 ACK timeout seq=" + seq + " (" + attempt + "/3)");
        }
    }

    private void writeRaw(long gen, byte[] data) throws IOException {
        synchronized (writeLock) {
            if (!isSessionActive(gen) || outputStream == null) {
                throw new IOException("RFCOMM socket is closed");
            }
            outputStream.write(data);
            outputStream.flush();
        }
    }

    private <T> T pollOrThrow(long gen, BlockingQueue<T> queue, long timeoutMs, String label) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (true) {
            if (!isSessionActive(gen)) throw new IOException("Session disconnected");
            checkReaderError();
            long rem = deadline - SystemClock.elapsedRealtime();
            if (rem <= 0L) throw new TimeoutIOException("Timeout waiting for " + label);
            try {
                T item = queue.poll(Math.min(rem, 250L), TimeUnit.MILLISECONDS);
                if (item != null) return item;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted waiting for " + label);
            }
        }
    }

    private void checkReaderError() throws IOException {
        Throwable err = readerError;
        if (err != null) {
            throw new IOException("RFCOMM read error: " + err.getMessage(), err);
        }
    }

    private boolean isSessionActive(long gen) {
        return sessionGen.get() == gen && !closed.get();
    }

    // =========================================================================
    // Deterministic Non-Blocking Teardown
    // =========================================================================

    private void disconnectIfGen(long gen, String reason) {
        synchronized (stateLock) {
            if (sessionGen.get() != gen || state == State.DISCONNECTED) return;
        }
        disconnect(reason);
    }

    public void disconnect(String reason) {
        final String safeReason = (reason != null && !reason.isEmpty()) ? reason : "Disconnected";
        synchronized (stateLock) {
            if (state == State.DISCONNECTED && closed.get()) return;
            sessionGen.incrementAndGet();
            closed.set(true);
            state = State.DISCONNECTED;
            connectedMac = null;
        }

        ScheduledFuture<?> hf = heartbeatFuture;
        if (hf != null) {
            hf.cancel(false);
            heartbeatFuture = null;
        }
        Future<?> cf = activeCmdFuture;
        if (cf != null) {
            cf.cancel(true);
            activeCmdFuture = null;
        }

        failWaiters(new CancellationException(safeReason));

        // Close socket WITHOUT acquiring writeLock so UI thread never ANRs on stalled BT write
        detachReaderAndCloseSocket();

        log("Disconnected: " + safeReason);
        callback.onStateChanged(State.DISCONNECTED, safeReason);
    }

    private void detachReaderAndCloseSocket() {
        activeReaderDetached.set(true);
        Thread rt = readerThread;
        readerThread = null;
        closeSocketOnly();
        if (rt != null) {
            rt.interrupt();
        }
    }

    private void failWaiters(Throwable cause) {
        PendingRequest pr = pendingReq;
        if (pr != null) {
            pr.future.completeExceptionally(cause);
            pendingReq = null;
        }
        CompletableFuture<byte[]> irf = installResultFuture;
        if (irf != null) {
            irf.completeExceptionally(cause);
            installResultFuture = null;
        }
        synchronized (ackLock) {
            if (ackLatch != null) {
                ackLatch.countDown();
            }
        }
    }

    private void closeSocketOnly() {
        BluetoothSocket sock = activeSocket;
        activeSocket = null;
        outputStream = null;
        closeQuiet(sock);
    }

    private static void closeQuiet(BluetoothSocket sock) {
        if (sock != null) {
            try {
                sock.close();
            } catch (IOException ignored) {}
        }
    }

    public void destroy() {
        destroyed = true;
        disconnect("App closed — released Channel 5");
        heartbeatScheduler.shutdownNow();
        cmdExecutor.shutdownNow();
    }

    private void log(String msg) {
        callback.onLog(msg);
    }

    private static final class TimeoutIOException extends IOException {
        TimeoutIOException(String message) {
            super(message);
        }
    }

    private static final class AuthSilentTimeoutException extends IOException {
        AuthSilentTimeoutException(String message) {
            super(message);
        }
    }
}
