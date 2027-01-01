package com.rafif.band9manager;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Interruptible native Android motion utilities & API 26+ haptics.
 * Strictly honors Settings.Global.ANIMATOR_DURATION_SCALE == 0 reduced-motion mode.
 */
public final class MotionHelper {

    public static final PathInterpolator EASE_OUT = new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    public static final OvershootInterpolator SPRING = new OvershootInterpolator(1.6f);
    private static final int[] STAGGER_DELAYS_MS = {0, 38, 68, 92, 110, 124};

    private MotionHelper() {}

    public static boolean isReducedMotion(Context context) {
        if (context == null) return false;
        try {
            return Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
            ) == 0f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static float dp(Context context, float dp) {
        return dp * context.getResources().getDisplayMetrics().density;
    }

    public static int dpInt(Context context, float dp) {
        return Math.round(dp(context, dp));
    }

    /**
     * Tactile press scale (0.96f down 80ms -> 1.0f rebound 180ms Overshoot).
     * Returns false so normal click/long-click listeners continue working.
     */
    public static void attachPressScale(View view) {
        view.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (!v.isEnabled() || isReducedMotion(v.getContext())) return false;
                v.animate().cancel();
                v.animate()
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .setDuration(80L)
                        .setInterpolator(EASE_OUT)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                if (isReducedMotion(v.getContext())) {
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                    return false;
                }
                v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(SPRING)
                        .start();
            }
            return false;
        });
    }

    /**
     * Tab switch: outgoing GONE immediately (zero overlapping hitboxes),
     * incoming fades + slides ±10dp matching tab index direction.
     */
    public static void switchTab(View outgoing, View incoming, int direction) {
        if (outgoing != null && outgoing != incoming) {
            outgoing.animate().cancel();
            outgoing.setVisibility(View.GONE);
            outgoing.setAlpha(1f);
            outgoing.setTranslationX(0f);
        }
        if (incoming == null) return;
        incoming.animate().cancel();
        incoming.setVisibility(View.VISIBLE);
        if (isReducedMotion(incoming.getContext()) || direction == 0) {
            incoming.setAlpha(1f);
            incoming.setTranslationX(0f);
            return;
        }
        float startX = dp(incoming.getContext(), 10f) * (direction > 0 ? 1f : -1f);
        incoming.setAlpha(0f);
        incoming.setTranslationX(startX);
        incoming.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(150L)
                .setInterpolator(EASE_OUT)
                .start();
    }

    /**
     * Organic non-uniform stagger reveal on fresh list fetches only, capped at first 6 cards.
     */
    public static void revealStagger(View view, int index) {
        view.animate().cancel();
        if (isReducedMotion(view.getContext()) || index >= STAGGER_DELAYS_MS.length) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            return;
        }
        view.setAlpha(0f);
        view.setTranslationY(dp(view.getContext(), 8f));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(STAGGER_DELAYS_MS[Math.max(0, index)])
                .setDuration(180L)
                .setInterpolator(EASE_OUT)
                .start();
    }

    /**
     * Smooth row collapse for uninstalled QuickApp / deleted watchface rows.
     * Disables clicks immediately and guarantees onEnd runs exactly once.
     */
    public static void collapseRow(View row, Runnable onEnd) {
        row.animate().cancel();
        row.setEnabled(false);
        row.setClickable(false);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final Runnable completeOnce = () -> {
            if (finished.compareAndSet(false, true) && onEnd != null) {
                onEnd.run();
            }
        };

        if (isReducedMotion(row.getContext()) || row.getHeight() <= 0) {
            row.setVisibility(View.GONE);
            completeOnce.run();
            return;
        }

        final int initialHeight = row.getHeight();
        final ViewGroup.LayoutParams lp = row.getLayoutParams();
        final int initTopMargin = lp instanceof ViewGroup.MarginLayoutParams
                ? ((ViewGroup.MarginLayoutParams) lp).topMargin : 0;
        final int initBottomMargin = lp instanceof ViewGroup.MarginLayoutParams
                ? ((ViewGroup.MarginLayoutParams) lp).bottomMargin : 0;

        ValueAnimator va = ValueAnimator.ofFloat(1f, 0f);
        va.setDuration(220L);
        va.setInterpolator(EASE_OUT);
        va.addUpdateListener(anim -> {
            float f = (Float) anim.getAnimatedValue();
            row.setAlpha(f);
            row.setTranslationX(-dp(row.getContext(), 12f) * (1f - f));
            if (lp != null) {
                lp.height = Math.max(0, Math.round(initialHeight * f));
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.topMargin = Math.round(initTopMargin * f);
                    mlp.bottomMargin = Math.round(initBottomMargin * f);
                }
                row.setLayoutParams(lp);
            }
        });
        va.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                row.setVisibility(View.GONE);
                completeOnce.run();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                completeOnce.run();
            }
        });
        va.start();
    }

    public static void hapticTap(View view) {
        if (view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    public static void hapticConfirm(View view) {
        if (view == null) return;
        int constant = Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CONFIRM
                : HapticFeedbackConstants.CONTEXT_CLICK;
        view.performHapticFeedback(constant);
    }

    public static void hapticReject(View view) {
        if (view == null) return;
        int constant = Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.REJECT
                : HapticFeedbackConstants.LONG_PRESS;
        view.performHapticFeedback(constant);
    }
}
