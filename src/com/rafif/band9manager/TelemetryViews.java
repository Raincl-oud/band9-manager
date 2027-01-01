package com.rafif.band9manager;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import com.rafif.band9manager.BatteryStats.BatterySnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Zero-dependency Canvas telemetry views for the Obsidian Instrument OLED UI.
 * Every animator cancels before restart and cleans up in onDetachedFromWindow().
 */
public final class TelemetryViews {

    private TelemetryViews() {}

    // =========================================================================
    // 1. Live Connection Status Dot (breathing pulse -> spring settle)
    // =========================================================================

    public static final class StatusPulseDotView extends View {
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator pulseAnim;
        private int dotColor = 0xFF8E9BAD;
        private boolean pulsing = false;
        private float pulseProgress = 0f;
        private float dotScale = 1f;

        public StatusPulseDotView(Context context) {
            super(context);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(MotionHelper.dp(context, 1.5f));
        }

        public void setStatus(int color, boolean shouldPulse) {
            boolean wasPulsing = this.pulsing;
            this.dotColor = color;
            this.pulsing = shouldPulse;
            cancelAnimator();

            if (!isAttachedToWindow() || MotionHelper.isReducedMotion(getContext())) {
                pulseProgress = 0f;
                dotScale = 1f;
                invalidate();
                return;
            }

            if (shouldPulse) {
                pulseAnim = ValueAnimator.ofFloat(0f, 1f);
                pulseAnim.setDuration(900L);
                pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
                pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
                pulseAnim.setInterpolator(MotionHelper.EASE_OUT);
                pulseAnim.addUpdateListener(a -> {
                    pulseProgress = (Float) a.getAnimatedValue();
                    dotScale = 0.88f + 0.16f * pulseProgress;
                    invalidate();
                });
                pulseAnim.start();
            } else if (wasPulsing) {
                pulseProgress = 0f;
                pulseAnim = ValueAnimator.ofFloat(0.75f, 1.0f);
                pulseAnim.setDuration(260L);
                pulseAnim.setInterpolator(MotionHelper.SPRING);
                pulseAnim.addUpdateListener(a -> {
                    dotScale = (Float) a.getAnimatedValue();
                    invalidate();
                });
                pulseAnim.start();
            } else {
                pulseProgress = 0f;
                dotScale = 1f;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float cy = h / 2f;
            float maxR = Math.min(w, h) / 2f;
            float coreR = Math.max(2f, maxR * 0.46f * dotScale);

            if (pulsing && pulseProgress > 0.01f) {
                float ringR = coreR + (maxR - coreR - 1f) * pulseProgress;
                int alpha = Math.round(140 * (1f - pulseProgress));
                ringPaint.setColor((dotColor & 0x00FFFFFF) | (alpha << 24));
                canvas.drawCircle(cx, cy, ringR, ringPaint);
            }
            dotPaint.setColor(dotColor);
            canvas.drawCircle(cx, cy, coreR, dotPaint);
        }

        private void cancelAnimator() {
            if (pulseAnim != null) {
                pulseAnim.cancel();
                pulseAnim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            cancelAnimator();
            super.onDetachedFromWindow();
        }
    }

    // =========================================================================
    // 2. Segmented Storage Meter Bar (smooth animated fill)
    // =========================================================================

    public static final class StorageMeterView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private ValueAnimator anim;
        private float targetRatio = 0f;
        private float drawnRatio = 0f;
        private boolean hasData = false;

        public StorageMeterView(Context context) {
            super(context);
            trackPaint.setColor(0xFF0C1017);
            tickPaint.setColor(0xFF1E2736);
            tickPaint.setStrokeWidth(MotionHelper.dp(context, 1f));
        }

        public void setRatio(double ratio, boolean validData) {
            boolean wasHasData = this.hasData;
            this.hasData = validData;
            float clamped = validData ? (float) Math.max(0.0, Math.min(1.0, ratio)) : 0f;
            float start = drawnRatio;
            targetRatio = clamped;
            if (wasHasData == validData && Math.abs(start - targetRatio) < 0.001f) {
                return;
            }
            cancelAnimator();

            if (MotionHelper.isReducedMotion(getContext())) {
                drawnRatio = targetRatio;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(start, targetRatio);
            anim.setDuration(380L);
            anim.setInterpolator(MotionHelper.EASE_OUT);
            anim.addUpdateListener(a -> {
                drawnRatio = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, r, r, trackPaint);

            // Subtle border stroke
            tickPaint.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, r, r, tickPaint);

            if (hasData && drawnRatio > 0.002f) {
                float fillW = Math.max(h, w * drawnRatio);
                fillW = Math.min(w, fillW);
                int color = drawnRatio >= 0.85f ? 0xFFF87171
                        : (drawnRatio >= 0.70f ? 0xFFFBBF24 : 0xFF22D3EE);
                fillPaint.setColor(color);
                rect.set(0f, 0f, fillW, h);
                canvas.drawRoundRect(rect, r, r, fillPaint);
            }
        }

        private void cancelAnimator() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            cancelAnimator();
            super.onDetachedFromWindow();
        }
    }

    // =========================================================================
    // 3. Battery History Timeline Chart (honest local snapshots)
    // =========================================================================

    public static final class BatteryHistoryChartView extends View {
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath = new Path();
        private final Path areaPath = new Path();

        private List<BatterySnapshot> snapshots = new ArrayList<>();
        private int lastSigCount = -1;
        private long lastSigFirstTs = -1L;
        private long lastSigLastTs = -1L;
        private int lastSigLastCap = -1;
        private int lastSigLastStatus = -1;
        private LinearGradient cachedGradient = null;
        private ValueAnimator anim;
        private float reveal = 1f;
        private final float padLeft;
        private final float padRight;
        private final float padTop;
        private final float padBottom;
        private final float dotRadius;

        public BatteryHistoryChartView(Context context) {
            super(context);
            padLeft = MotionHelper.dp(context, 34f);
            padRight = MotionHelper.dp(context, 10f);
            padTop = MotionHelper.dp(context, 12f);
            padBottom = MotionHelper.dp(context, 18f);
            dotRadius = MotionHelper.dp(context, 2.75f);

            gridPaint.setColor(0xFF1E2736);
            gridPaint.setStrokeWidth(MotionHelper.dp(context, 1f));

            linePaint.setColor(0xFF22D3EE);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(MotionHelper.dp(context, 2f));
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);

            dotPaint.setStyle(Paint.Style.FILL);

            labelPaint.setColor(0xFF8E9BAD);
            labelPaint.setTextSize(MotionHelper.dp(context, 10f));
            labelPaint.setTypeface(Typeface.MONOSPACE);
        }

        public void setSnapshots(List<BatterySnapshot> data) {
            List<BatterySnapshot> next = data != null ? new ArrayList<>(data) : new ArrayList<>();
            int count = next.size();
            long firstTs = count > 0 ? next.get(0).capturedAtSec : -1L;
            long lastTs = count > 0 ? next.get(count - 1).capturedAtSec : -1L;
            int lastCap = count > 0 ? next.get(count - 1).capacity : -1;
            int lastStatus = count > 0 ? next.get(count - 1).chargeStatus : -1;

            boolean changed = count != lastSigCount
                    || firstTs != lastSigFirstTs
                    || lastTs != lastSigLastTs
                    || lastCap != lastSigLastCap
                    || lastStatus != lastSigLastStatus;

            this.snapshots = next;
            if (!changed) {
                return;
            }
            lastSigCount = count;
            lastSigFirstTs = firstTs;
            lastSigLastTs = lastTs;
            lastSigLastCap = lastCap;
            lastSigLastStatus = lastStatus;

            cancelAnimator();
            if (this.snapshots.size() < 2 || !isAttachedToWindow() || MotionHelper.isReducedMotion(getContext())) {
                reveal = 1f;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(380L);
            anim.setInterpolator(MotionHelper.EASE_OUT);
            anim.addUpdateListener(a -> {
                reveal = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float plotH = h - padTop - padBottom;
            if (plotH > 4f) {
                cachedGradient = new LinearGradient(
                        0f, padTop, 0f, padTop + plotH,
                        0x3822D3EE, 0x0222D3EE, Shader.TileMode.CLAMP
                );
            } else {
                cachedGradient = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float plotW = w - padLeft - padRight;
            float plotH = h - padTop - padBottom;
            if (plotW <= 4f || plotH <= 4f) return;

            // Horizontal reference lines (100%, 50%, 0%)
            int[] ticks = {100, 50, 0};
            for (int t : ticks) {
                float y = padTop + plotH * (1f - t / 100f);
                canvas.drawLine(padLeft, y, w - padRight, y, gridPaint);
                labelPaint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(t + "%", padLeft - MotionHelper.dp(getContext(), 6f),
                        y + MotionHelper.dp(getContext(), 3.5f), labelPaint);
            }

            if (snapshots.size() < 2) {
                labelPaint.setTextAlign(Paint.Align.CENTER);
                String msg = snapshots.isEmpty()
                        ? "No snapshots yet — connect to record"
                        : "1 snapshot recorded — need 2+ to plot";
                canvas.drawText(msg, padLeft + plotW / 2f, padTop + plotH / 2f, labelPaint);
                return;
            }

            long minTs = snapshots.get(0).capturedAtSec;
            long maxTs = snapshots.get(snapshots.size() - 1).capturedAtSec;
            long span = Math.max(1L, maxTs - minTs);

            linePath.reset();
            areaPath.reset();

            float firstX = 0f;
            float lastX = 0f;
            for (int i = 0; i < snapshots.size(); i++) {
                BatterySnapshot s = snapshots.get(i);
                float x = padLeft + plotW * ((float) (s.capturedAtSec - minTs) / (float) span);
                float y = padTop + plotH * (1f - s.capacity / 100f);
                if (i == 0) {
                    firstX = x;
                    linePath.moveTo(x, y);
                    areaPath.moveTo(x, padTop + plotH);
                    areaPath.lineTo(x, y);
                } else {
                    linePath.lineTo(x, y);
                    areaPath.lineTo(x, y);
                }
                lastX = x;
            }
            areaPath.lineTo(lastX, padTop + plotH);
            areaPath.close();

            if (cachedGradient == null) {
                cachedGradient = new LinearGradient(
                        0f, padTop, 0f, padTop + plotH,
                        0x3822D3EE, 0x0222D3EE, Shader.TileMode.CLAMP
                );
            }
            fillPaint.setShader(cachedGradient);

            canvas.save();
            canvas.clipRect(padLeft - 4f, 0f, padLeft + plotW * reveal + 4f, h);
            canvas.drawPath(areaPath, fillPaint);
            canvas.drawPath(linePath, linePaint);

            // Highlight charging / full points amber, discharging endpoints cyan
            for (int i = 0; i < snapshots.size(); i++) {
                BatterySnapshot s = snapshots.get(i);
                boolean drawDot = s.isChargingOrFull() || i == 0 || i == snapshots.size() - 1;
                if (!drawDot && snapshots.size() > 24) continue;
                float x = padLeft + plotW * ((float) (s.capturedAtSec - minTs) / (float) span);
                float y = padTop + plotH * (1f - s.capacity / 100f);
                dotPaint.setColor(s.isChargingOrFull() ? 0xFFFBBF24 : 0xFF22D3EE);
                canvas.drawCircle(x, y, dotRadius, dotPaint);
            }
            canvas.restore();

            // Span footer labels
            labelPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(formatSpanAgo(span), firstX, h - MotionHelper.dp(getContext(), 4f), labelPaint);
            labelPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("now", w - padRight, h - MotionHelper.dp(getContext(), 4f), labelPaint);
        }

        private static String formatSpanAgo(long spanSec) {
            if (spanSec < 3600L) return Math.max(1L, spanSec / 60L) + "m ago";
            if (spanSec < 86400L) return (spanSec / 3600L) + "h ago";
            return (spanSec / 86400L) + "d ago";
        }

        private void cancelAnimator() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            cancelAnimator();
            super.onDetachedFromWindow();
        }
    }

    // =========================================================================
    // 4. QuickApp Logo Badge (Real extracted .rpk Bitmap OR Monogram Fallback)
    // =========================================================================

    public static final class AppLogoView extends View {
        private static final int[] PALETTE = {
                0xFF22D3EE, // Cyan
                0xFF34D399, // Emerald
                0xFFA78BFA, // Violet
                0xFFFBBF24, // Amber
                0xFFFB923C  // Orange
        };

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF bounds = new RectF();
        private final RectF dstRect = new RectF();
        private final Rect srcRect = new Rect();
        private final Path clipPath = new Path();

        private Bitmap logoBitmap;
        private String monogram = "QA";
        private int accentColor = 0xFF22D3EE;

        public AppLogoView(Context context) {
            super(context);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(MotionHelper.dp(context, 1f));
            textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            textPaint.setTextAlign(Paint.Align.CENTER);
        }

        public void bind(String label, String key, Bitmap bitmap) {
            this.logoBitmap = (bitmap != null && !bitmap.isRecycled()) ? bitmap : null;
            this.monogram = computeMonogram(label, key);
            int hash = (key != null ? key : (label != null ? label : "")).hashCode();
            this.accentColor = PALETTE[Math.abs(hash) % PALETTE.length];
            invalidate();
        }

        private static String computeMonogram(String label, String key) {
            String src = (label != null && !label.trim().isEmpty()) ? label.trim() : (key != null ? key.trim() : "QA");
            String[] parts = src.split("[\\s._-]+");
            StringBuilder sb = new StringBuilder(2);
            for (String p : parts) {
                if (!p.isEmpty()) {
                    int cp = p.codePointAt(0);
                    if (Character.isLetterOrDigit(cp)) {
                        sb.appendCodePoint(Character.toUpperCase(cp));
                        if (sb.length() == 2) break;
                    }
                }
            }
            if (sb.length() == 0) {
                int cp = src.codePointAt(0);
                sb.appendCodePoint(Character.toUpperCase(cp));
            }
            return sb.toString();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float stroke = strokePaint.getStrokeWidth();
            float r = MotionHelper.dp(getContext(), 11f);
            bounds.set(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f);

            if (logoBitmap != null && !logoBitmap.isRecycled()) {
                bgPaint.setColor(0xFF070B11);
                canvas.drawRoundRect(bounds, r, r, bgPaint);

                float pad = MotionHelper.dp(getContext(), 4f);
                float availW = Math.max(1f, w - pad * 2f);
                float availH = Math.max(1f, h - pad * 2f);
                float bw = Math.max(1, logoBitmap.getWidth());
                float bh = Math.max(1, logoBitmap.getHeight());
                float scale = Math.min(availW / bw, availH / bh);
                float dw = bw * scale;
                float dh = bh * scale;
                float left = (w - dw) / 2f;
                float top = (h - dh) / 2f;

                canvas.save();
                clipPath.reset();
                clipPath.addRoundRect(bounds, r, r, Path.Direction.CW);
                canvas.clipPath(clipPath);
                srcRect.set(0, 0, logoBitmap.getWidth(), logoBitmap.getHeight());
                dstRect.set(left, top, left + dw, top + dh);
                canvas.drawBitmap(logoBitmap, srcRect, dstRect, bmpPaint);
                canvas.restore();

                strokePaint.setColor(0xFF283548);
                canvas.drawRoundRect(bounds, r, r, strokePaint);
            } else {
                bgPaint.setColor((accentColor & 0x00FFFFFF) | 0x20000000);
                canvas.drawRoundRect(bounds, r, r, bgPaint);
                strokePaint.setColor((accentColor & 0x00FFFFFF) | 0x66000000);
                canvas.drawRoundRect(bounds, r, r, strokePaint);

                textPaint.setColor(accentColor);
                textPaint.setTextSize(w * 0.37f);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float textY = (h / 2f) - (fm.ascent + fm.descent) / 2f;
                canvas.drawText(monogram, w / 2f, textY, textPaint);
            }
        }
    }

    // =========================================================================
    // 5. WatchFace Mini Band 9 OLED Capsule Preview (Offline Visual Motif)
    // =========================================================================

    public static final class WatchFaceThumbView extends View {
        private static final int[] ACCENTS = {
                0xFF22D3EE, // Cyan
                0xFF34D399, // Emerald
                0xFFA78BFA, // Violet
                0xFFFB923C, // Orange
                0xFFFBBF24  // Amber
        };

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF shellRect = new RectF();
        private final RectF screenRect = new RectF();

        private int motif = 0;
        private int accentColor = 0xFF22D3EE;
        private boolean isCurrent = false;
        private boolean isCustom = false;

        public WatchFaceThumbView(Context context) {
            super(context);
            strokePaint.setStyle(Paint.Style.STROKE);
            textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            textPaint.setTextAlign(Paint.Align.CENTER);
        }

        public void bind(String id, String name, boolean isCurrent, boolean canRemove) {
            this.isCurrent = isCurrent;
            this.isCustom = canRemove;
            int hash = Math.abs((id != null ? id : (name != null ? name : "")).hashCode());
            this.motif = hash % 4;
            this.accentColor = isCurrent ? 0xFFA78BFA : (canRemove ? ACCENTS[hash % ACCENTS.length] : 0xFF22D3EE);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float pad = MotionHelper.dp(getContext(), 1f);
            float shellR = w * 0.44f;
            shellRect.set(pad, pad, w - pad, h - pad);

            // Outer metallic Band 9 pill bezel
            fillPaint.setColor(0xFF141B26);
            canvas.drawRoundRect(shellRect, shellR, shellR, fillPaint);

            strokePaint.setStrokeWidth(MotionHelper.dp(getContext(), isCurrent ? 1.5f : 1f));
            strokePaint.setColor(isCurrent ? 0xFFA78BFA : (isCustom ? 0xFF34D399 : 0xFF2B374A));
            canvas.drawRoundRect(shellRect, shellR, shellR, strokePaint);

            // Inner true-black OLED screen
            float inset = MotionHelper.dp(getContext(), 3f);
            float scrR = Math.max(4f, (w - inset * 2f) * 0.42f);
            screenRect.set(inset, inset, w - inset, h - inset);
            fillPaint.setColor(0xFF000000);
            canvas.drawRoundRect(screenRect, scrR, scrR, fillPaint);

            float cx = w / 2f;
            float cy = h / 2f;

            // Active status dot at top of OLED screen
            if (isCurrent) {
                fillPaint.setColor(0xFFA78BFA);
                canvas.drawCircle(cx, inset + MotionHelper.dp(getContext(), 5f), MotionHelper.dp(getContext(), 2f), fillPaint);
            }

            if (motif == 0) {
                // Stacked crisp digital clock (09 / 41) + accent pill bar
                textPaint.setTextSize(w * 0.34f);
                textPaint.setColor(0xFFF1F5F9);
                canvas.drawText("09", cx, cy - MotionHelper.dp(getContext(), 2f), textPaint);
                textPaint.setColor(accentColor);
                canvas.drawText("41", cx, cy + w * 0.30f, textPaint);
                fillPaint.setColor(0xFF1E293B);
                canvas.drawRoundRect(cx - w * 0.22f, h - inset - MotionHelper.dp(getContext(), 9f),
                        cx + w * 0.22f, h - inset - MotionHelper.dp(getContext(), 6f), 4f, 4f, fillPaint);
            } else if (motif == 1) {
                // Radial ring gauge + centered digital time
                float ringR = (w - inset * 2f) * 0.34f;
                strokePaint.setStrokeWidth(MotionHelper.dp(getContext(), 2f));
                strokePaint.setColor(0xFF1E293B);
                canvas.drawCircle(cx, cy - MotionHelper.dp(getContext(), 2f), ringR, strokePaint);
                strokePaint.setColor(accentColor);
                RectF arc = new RectF(cx - ringR, cy - MotionHelper.dp(getContext(), 2f) - ringR,
                        cx + ringR, cy - MotionHelper.dp(getContext(), 2f) + ringR);
                canvas.drawArc(arc, -90f, 250f, false, strokePaint);
                textPaint.setTextSize(w * 0.22f);
                textPaint.setColor(0xFFF1F5F9);
                canvas.drawText("9:41", cx, cy + MotionHelper.dp(getContext(), 1f), textPaint);
                fillPaint.setColor(accentColor);
                canvas.drawCircle(cx, h - inset - MotionHelper.dp(getContext(), 8f), MotionHelper.dp(getContext(), 2f), fillPaint);
            } else if (motif == 2) {
                // Minimal analog watch hands (10:10) + 4 cardinal indices
                float dialR = (w - inset * 2f) * 0.36f;
                fillPaint.setColor(0xFF475569);
                canvas.drawCircle(cx, cy - dialR, 1.3f, fillPaint);
                canvas.drawCircle(cx, cy + dialR, 1.3f, fillPaint);
                canvas.drawCircle(cx - dialR, cy, 1.3f, fillPaint);
                canvas.drawCircle(cx + dialR, cy, 1.3f, fillPaint);
                strokePaint.setStrokeCap(Paint.Cap.ROUND);
                strokePaint.setStrokeWidth(MotionHelper.dp(getContext(), 1.8f));
                strokePaint.setColor(0xFFF1F5F9);
                canvas.drawLine(cx, cy, cx - dialR * 0.52f, cy - dialR * 0.38f, strokePaint);
                strokePaint.setColor(accentColor);
                canvas.drawLine(cx, cy, cx + dialR * 0.65f, cy - dialR * 0.50f, strokePaint);
                fillPaint.setColor(accentColor);
                canvas.drawCircle(cx, cy, MotionHelper.dp(getContext(), 1.8f), fillPaint);
            } else {
                // Telemetry split face: bold time + 3 mini metric bars
                textPaint.setTextSize(w * 0.26f);
                textPaint.setColor(0xFFF1F5F9);
                canvas.drawText("09:41", cx, cy - MotionHelper.dp(getContext(), 5f), textPaint);
                float barY = cy + MotionHelper.dp(getContext(), 3f);
                float barH = MotionHelper.dp(getContext(), 3f);
                float left = inset + MotionHelper.dp(getContext(), 4f);
                float maxW = (w - inset * 2f) - MotionHelper.dp(getContext(), 8f);
                float[] ratios = { 0.85f, 0.58f, 0.72f };
                int[] cols = { accentColor, 0xFF34D399, 0xFF64748B };
                for (int i = 0; i < ratios.length; i++) {
                    float y = barY + i * MotionHelper.dp(getContext(), 5.5f);
                    fillPaint.setColor(0xFF1A2230);
                    canvas.drawRoundRect(left, y, left + maxW, y + barH, 3f, 3f, fillPaint);
                    fillPaint.setColor(cols[i]);
                    canvas.drawRoundRect(left, y, left + maxW * ratios[i], y + barH, 3f, 3f, fillPaint);
                }
            }
        }
    }
}
