package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Google-Files-Grade Flagship Progress Sheet (100% Pure Java):
 * - 1:1 locked visual progress bar & percentage readout (never lags behind displayed %)
 * - Continuous 60fps target-chasing fill that glides smoothly to 100% edge-to-edge before dismiss
 * - Live title, current filename, item count / byte-speed-ETA telemetry, Hide & Cancel actions
 */
public final class KoshProgressSheet {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long COMPLETE_HOLD_MS = 160L;

    private final Activity activity;
    private final Dialog dialog;
    private final View cardView;
    private final ImageView ivHeaderIcon;
    private final boolean isDanger;
    private final TextView tvTitle;
    private final TextView tvSubtitle;
    private final TextView tvTelemetry;
    private final TextView tvPercent;
    private final TextView btnCancel;
    private final TextView btnHide;
    private final SmoothProgressTrackView progressView;
    private volatile boolean dismissed = false;
    private volatile boolean finishing = false;
    private volatile boolean cancelled = false;
    private volatile int lastTargetPercent = 0;
    private final long startedAtMs = System.currentTimeMillis();
    private volatile long lastSmartEmitMs = 0L;

    public KoshProgressSheet(Activity activity, int iconRes, boolean danger,
                             String initialTitle, boolean allowHide, Runnable onCancel) {
        this.activity = activity;
        this.isDanger = danger;
        this.dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        int accent = danger ? Color.parseColor("#EF5350") : AccentPalette.getAccentColor(activity);
        int accentBg = danger
                ? Color.argb(38, 239, 83, 80)
                : ThemeHelper.withAlpha(accent, 34);
        int trackColor = ThemeHelper.withAlpha(accent, 42);

        LinearLayout card = new LinearLayout(activity);
        this.cardView = card;
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(activity.getColor(R.color.bg_card));
        cardBg.setCornerRadius(ThemeHelper.dp(activity, 24));
        cardBg.setStroke(ThemeHelper.dp(activity, 1), activity.getColor(R.color.surface_rim));
        card.setBackground(cardBg);
        int pad = ThemeHelper.dp(activity, 22);
        card.setPadding(pad, pad, pad, ThemeHelper.dp(activity, 18));

        // Header row: icon badge + title & current filename
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconBox = new FrameLayout(activity);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(accentBg);
        iconBg.setCornerRadius(ThemeHelper.dp(activity, 14));
        iconBox.setBackground(iconBg);
        int boxSz = ThemeHelper.dp(activity, 44);
        ImageView iv = new ImageView(activity);
        this.ivHeaderIcon = iv;
        iv.setImageResource(iconRes);
        iv.setColorFilter(accent);
        int iconSz = ThemeHelper.dp(activity, 22);
        iconBox.addView(iv, new FrameLayout.LayoutParams(iconSz, iconSz, Gravity.CENTER));
        header.addView(iconBox, new LinearLayout.LayoutParams(boxSz, boxSz));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = ThemeHelper.dp(activity, 14);

        tvTitle = new TextView(activity);
        tvTitle.setText(initialTitle != null ? initialTitle : "Working…");
        tvTitle.setTextColor(activity.getColor(R.color.text_primary));
        tvTitle.setTextSize(16.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);

        tvSubtitle = new TextView(activity);
        tvSubtitle.setText("Preparing…");
        tvSubtitle.setTextColor(activity.getColor(R.color.text_secondary));
        tvSubtitle.setTextSize(12.5f);
        tvSubtitle.setSingleLine(true);
        tvSubtitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(activity, 2);
        textCol.addView(tvSubtitle, slp);

        header.addView(textCol, tlp);
        card.addView(header);

        // Smooth rounded progress bar — locked 1:1 with tvPercent on every frame
        progressView = new SmoothProgressTrackView(activity, accent, trackColor);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 8));
        plp.topMargin = ThemeHelper.dp(activity, 18);
        card.addView(progressView, plp);

        // Telemetry row: left = count/bytes/speed/ETA, right = %
        LinearLayout metaRow = new LinearLayout(activity);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = ThemeHelper.dp(activity, 9);

        tvTelemetry = new TextView(activity);
        tvTelemetry.setText("");
        tvTelemetry.setTextColor(activity.getColor(R.color.text_secondary));
        tvTelemetry.setTextSize(12f);
        tvTelemetry.setSingleLine(true);
        tvTelemetry.setEllipsize(TextUtils.TruncateAt.END);
        metaRow.addView(tvTelemetry, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvPercent = new TextView(activity);
        tvPercent.setText("0%");
        tvPercent.setTextColor(accent);
        tvPercent.setTextSize(12.5f);
        tvPercent.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pctLp.leftMargin = ThemeHelper.dp(activity, 10);
        metaRow.addView(tvPercent, pctLp);

        card.addView(metaRow, mlp);

        progressView.setOnDisplayProgressChanged(frac -> {
            if (!dismissed) {
                int pct = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                tvPercent.setText(pct + "%");
            }
        });

        // Action row: Hide (optional) + Cancel
        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(activity, 16);

        if (allowHide) {
            btnHide = makeOutlinePill(activity, "Hide");
            btnHide.setOnClickListener(v -> dismissImmediately());
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 38));
            hlp.rightMargin = ThemeHelper.dp(activity, 8);
            btnRow.addView(btnHide, hlp);
        } else {
            btnHide = null;
        }

        if (onCancel != null) {
            btnCancel = makeOutlinePill(activity, "Cancel");
            btnCancel.setOnClickListener(v -> {
                cancelled = true;
                btnCancel.setEnabled(false);
                btnCancel.setAlpha(0.5f);
                btnCancel.setText("Cancelling…");
                onCancel.run();
            });
            btnRow.addView(btnCancel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 38)));
        } else {
            btnCancel = null;
        }

        if (btnRow.getChildCount() > 0) {
            card.addView(btnRow, brp);
        }

        FrameLayout wrapper = new FrameLayout(activity);
        int side = ThemeHelper.dp(activity, 20);
        int bottom = ThemeHelper.dp(activity, 28);
        wrapper.setPadding(side, side, side, bottom);
        wrapper.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        dialog.setContentView(wrapper);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setWindowAnimations(0);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = MotionSpec.isReducedMotion(activity) ? 0.52f : 0f;
            w.setAttributes(lp);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        if (!MotionSpec.isReducedMotion(activity)) {
            card.setAlpha(1f);
            card.setScaleX(1f);
            card.setScaleY(1f);
            card.setTranslationY(ThemeHelper.dp(activity, 220));
            MotionSpec.animateWindowDim(w, 0f, 0.52f, 185L, MotionSpec.EMPHASIZED_DECEL);
            card.animate()
                    .translationY(0f)
                    .setDuration(185L)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .withLayer()
                    .start();
        }
    }

    public static KoshProgressSheet show(Activity activity, int iconRes, boolean danger,
                                         String title, boolean allowHide, Runnable onCancel) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        KoshProgressSheet sheet = new KoshProgressSheet(
                activity, iconRes, danger, title, allowHide, onCancel);
        try {
            sheet.dialog.show();
        } catch (Throwable ignored) {
            sheet.dismissed = true;
        }
        return sheet;
    }

    public boolean isShowing() {
        return !dismissed && dialog.isShowing();
    }

    public void updateItemProgress(int done, int total, String currentName) {
        updateSmartProgress(0L, 0L, done, total, currentName);
    }

    /**
     * Smart Adaptive Progress Engine:
     * - Single large file: real byte-accurate % + "1.42 GB / 3.70 GB · 185 MB/s · 12s left"
     * - Multiple files (mixed sizes): combined byte-accurate % + "3 / 12 · 1.42 GB / 4.20 GB · 160 MB/s"
     * - Zero-byte / entry-only ops (e.g. folder delete): real nested entry count "128 / 450 items"
     */
    public void updateSmartProgress(long doneBytes, long totalBytes,
                                    int doneItems, int totalItems, String currentName) {
        if (dismissed || finishing) return;
        int safeTotalItems = Math.max(1, totalItems);
        int safeDoneItems = Math.max(0, Math.min(doneItems, safeTotalItems));

        int pct;
        if (totalBytes > 0L) {
            long clampedBytes = Math.max(0L, Math.min(doneBytes, totalBytes));
            pct = (int) Math.min(100L, (clampedBytes * 100L) / totalBytes);
        } else {
            pct = (int) Math.min(100L, (safeDoneItems * 100L) / safeTotalItems);
        }

        long now = System.currentTimeMillis();
        boolean isBoundary = (pct == 0 || pct >= 100 || doneBytes >= totalBytes && totalBytes > 0L);
        if (!isBoundary && (now - lastSmartEmitMs) < 65L && pct == lastTargetPercent) {
            return;
        }
        lastSmartEmitMs = now;

        String telemetry = buildSmartTelemetry(doneBytes, totalBytes, safeDoneItems, safeTotalItems, now);
        updatePercent(pct, null, currentName, telemetry);
    }

    private String buildSmartTelemetry(long doneBytes, long totalBytes,
                                       int doneItems, int totalItems, long nowMs) {
        if (totalBytes > 0L) {
            long clamped = Math.max(0L, Math.min(doneBytes, totalBytes));
            StringBuilder sb = new StringBuilder();
            if (totalItems > 1) {
                int shownItem = Math.min(totalItems, Math.max(1, doneItems + (clamped < totalBytes && doneItems < totalItems ? 1 : 0)));
                sb.append(shownItem).append(" / ").append(totalItems).append(" · ");
            }
            sb.append(FormatUtils.formatSize(clamped))
                    .append(" / ")
                    .append(FormatUtils.formatSize(totalBytes));

            long elapsedMs = nowMs - startedAtMs;
            if (elapsedMs >= 500L && clamped > 64L * 1024L && clamped < totalBytes) {
                long bps = (clamped * 1000L) / elapsedMs;
                if (bps > 0L) {
                    sb.append(" · ").append(FormatUtils.formatSize(bps)).append("/s");
                    long remSec = (totalBytes - clamped) / bps;
                    if (totalItems <= 1 && remSec >= 1L && remSec < 36000L) {
                        sb.append(" · ").append(formatEta(remSec));
                    }
                }
            }
            return sb.toString();
        }
        if (totalItems > 1) {
            return doneItems + " / " + totalItems + " items";
        }
        return doneItems + " / " + totalItems;
    }

    private static String formatEta(long sec) {
        if (sec < 60L) return sec + "s left";
        long min = sec / 60L;
        long rem = sec % 60L;
        if (min < 60L) return min + "m " + rem + "s left";
        return (min / 60L) + "h " + (min % 60L) + "m left";
    }

    public void updatePercent(int percent, String title, String subtitle, String telemetry) {
        if (dismissed || finishing) return;
        final int clamped = Math.max(0, Math.min(100, percent));
        lastTargetPercent = clamped;
        MAIN.post(() -> {
            if (dismissed || finishing || activity.isFinishing() || activity.isDestroyed()) return;
            if (title != null && !title.isEmpty()) tvTitle.setText(title);
            if (subtitle != null && !subtitle.isEmpty()) tvSubtitle.setText(subtitle);
            if (telemetry != null) tvTelemetry.setText(telemetry);
            progressView.setIndeterminate(false);
            progressView.setTargetProgress(clamped / 100f, null);
        });
    }

    public void setIndeterminate(String title, String subtitle) {
        if (dismissed || finishing) return;
        MAIN.post(() -> {
            if (dismissed || finishing || activity.isFinishing() || activity.isDestroyed()) return;
            if (title != null && !title.isEmpty()) tvTitle.setText(title);
            if (subtitle != null && !subtitle.isEmpty()) tvSubtitle.setText(subtitle);
            tvPercent.setText("");
            progressView.setIndeterminate(true);
        });
    }

    /**
     * Smoothly completes the bar to 100% edge-to-edge before dismissing (when not cancelled),
     * so fast operations never vanish mid-fill.
     */
    public void dismissSafely() {
        if (dismissed || finishing) return;
        if (cancelled) {
            dismissImmediately();
            return;
        }
        finishing = true;
        MAIN.post(() -> {
            if (dismissed || activity.isFinishing() || activity.isDestroyed()) {
                dismissImmediately();
                return;
            }
            if (btnCancel != null) btnCancel.setEnabled(false);
            if (btnHide != null) btnHide.setEnabled(false);
            progressView.setIndeterminate(false);
            float finalTarget = lastTargetPercent > 0 ? Math.max(1f, lastTargetPercent / 100f) : 1f;
            progressView.setTargetProgress(finalTarget, () -> {
                if (dismissed) return;
                tvPercent.setText("100%");
                progressView.stopShimmer();
                if (!isDanger && ivHeaderIcon != null && !MotionSpec.isReducedMotion(activity)) {
                    ivHeaderIcon.setImageResource(R.drawable.ic_kosh_check);
                    ivHeaderIcon.setScaleX(0.55f);
                    ivHeaderIcon.setScaleY(0.55f);
                    ivHeaderIcon.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(210L)
                            .setInterpolator(MotionSpec.SPRING_SOFT)
                            .start();
                }
                MAIN.postDelayed(this::animateDismissOut, 210L);
            });
        });
    }

    private void animateDismissOut() {
        if (dismissed) return;
        if (cardView == null || MotionSpec.isReducedMotion(activity)
                || activity.isFinishing() || activity.isDestroyed()) {
            dismissImmediately();
            return;
        }
        cardView.animate().cancel();
        cardView.setAlpha(1f);
        float outY = Math.max(cardView.getHeight(), ThemeHelper.dp(activity, 220)) + ThemeHelper.dp(activity, 72);
        MotionSpec.animateWindowDim(dialog.getWindow(), 0.52f, 0f, 145L, MotionSpec.EMPHASIZED_ACCEL);
        cardView.animate()
                .translationY(outY)
                .setDuration(145L)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withLayer()
                .withEndAction(() -> {
                    cardView.setVisibility(View.INVISIBLE);
                    dismissImmediately();
                })
                .start();
    }

    /** Immediate synchronous dismiss (used on Hide tap, Cancel, or Activity.onPause). */
    public void dismissImmediately() {
        if (dismissed) return;
        dismissed = true;
        finishing = true;
        MAIN.post(() -> {
            progressView.stopAnimators();
            try {
                if (dialog.isShowing() && !activity.isFinishing() && !activity.isDestroyed()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {}
        });
    }

    private static TextView makeOutlinePill(Activity a, String label) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(a.getColor(R.color.text_primary));
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        int hPad = ThemeHelper.dp(a, 18);
        tv.setPadding(hPad, 0, hPad, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.bg_card_elevated));
        bg.setCornerRadius(ThemeHelper.dp(a, 19));
        bg.setStroke(ThemeHelper.dp(a, 1), a.getColor(R.color.surface_rim));
        tv.setBackground(bg);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private interface OnDisplayProgressChanged {
        void onChanged(float fraction);
    }

    /**
     * Continuous 60fps target-chasing rounded progress bar:
     * - Never restarts easing from 0 velocity on rapid ticks
     * - Keeps bar fill width and displayed percentage 1:1 mathematically locked
     * - Fires onReached callback the instant displayProgress reaches targetProgress
     */
    private static final class SmoothProgressTrackView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF fillRect = new RectF();
        private float displayProgress = 0f;
        private float targetProgress = 0f;
        private boolean indeterminate = false;
        private float sweepPhase = 0f;
        private float shimmerPhase = 0f;
        private ValueAnimator chaseAnim;
        private ValueAnimator sweepAnim;
        private ValueAnimator shimmerAnim;
        private OnDisplayProgressChanged listener;
        private Runnable pendingReachedCallback;

        SmoothProgressTrackView(Context ctx, int fillColor, int trackColor) {
            super(ctx);
            trackPaint.setColor(trackColor);
            fillPaint.setColor(fillColor);
        }

        void setOnDisplayProgressChanged(OnDisplayProgressChanged l) {
            this.listener = l;
        }

        void setTargetProgress(float target, Runnable onReached) {
            float clamped = Math.max(0f, Math.min(1f, target));
            if (clamped < targetProgress && clamped < 0.05f) {
                displayProgress = clamped;
            }
            this.targetProgress = clamped;
            if (onReached != null) {
                this.pendingReachedCallback = onReached;
            }
            if (Math.abs(targetProgress - displayProgress) <= 0.002f) {
                displayProgress = targetProgress;
                if (listener != null) listener.onChanged(displayProgress);
                invalidate();
                fireReachedIfReady();
                return;
            }
            ensureChaseLoop();
            if (clamped > 0f && clamped < 0.995f) {
                ensureShimmerLoop();
            }
        }

        private void ensureShimmerLoop() {
            if (indeterminate || MotionSpec.isReducedMotion(getContext())) return;
            if (shimmerAnim != null && shimmerAnim.isRunning()) return;
            shimmerAnim = ValueAnimator.ofFloat(0f, 1f);
            shimmerAnim.setDuration(1350L);
            shimmerAnim.setRepeatCount(ValueAnimator.INFINITE);
            shimmerAnim.setInterpolator(new LinearInterpolator());
            shimmerAnim.addUpdateListener(a -> {
                shimmerPhase = (float) a.getAnimatedValue();
                invalidate();
            });
            shimmerAnim.start();
        }

        void stopShimmer() {
            if (shimmerAnim != null) {
                shimmerAnim.cancel();
                shimmerAnim = null;
            }
            invalidate();
        }

        private void ensureChaseLoop() {
            if (chaseAnim != null && chaseAnim.isRunning()) return;
            chaseAnim = ValueAnimator.ofFloat(0f, 1f);
            chaseAnim.setDuration(1000L);
            chaseAnim.setRepeatCount(ValueAnimator.INFINITE);
            chaseAnim.setInterpolator(new LinearInterpolator());
            chaseAnim.addUpdateListener(a -> {
                float diff = targetProgress - displayProgress;
                if (Math.abs(diff) <= 0.004f) {
                    displayProgress = targetProgress;
                    if (listener != null) listener.onChanged(displayProgress);
                    invalidate();
                    if (chaseAnim != null) {
                        chaseAnim.cancel();
                        chaseAnim = null;
                    }
                    fireReachedIfReady();
                    return;
                }
                // Crisp velocity: fast catch-up without stalling on rapid updates
                float step = Math.signum(diff) * Math.max(0.055f, Math.abs(diff) * 0.34f);
                if (Math.abs(step) > Math.abs(diff)) {
                    displayProgress = targetProgress;
                } else {
                    displayProgress += step;
                }
                if (listener != null) listener.onChanged(displayProgress);
                invalidate();
            });
            chaseAnim.start();
        }

        private void fireReachedIfReady() {
            if (pendingReachedCallback != null && Math.abs(targetProgress - displayProgress) <= 0.004f) {
                Runnable r = pendingReachedCallback;
                pendingReachedCallback = null;
                r.run();
            }
        }

        void setIndeterminate(boolean ind) {
            if (this.indeterminate == ind) return;
            this.indeterminate = ind;
            if (ind) {
                if (sweepAnim != null) sweepAnim.cancel();
                sweepAnim = ValueAnimator.ofFloat(0f, 1f);
                sweepAnim.setDuration(1100);
                sweepAnim.setRepeatCount(ValueAnimator.INFINITE);
                sweepAnim.setInterpolator(new LinearInterpolator());
                sweepAnim.addUpdateListener(a -> {
                    sweepPhase = (float) a.getAnimatedValue();
                    invalidate();
                });
                sweepAnim.start();
            } else {
                if (sweepAnim != null) {
                    sweepAnim.cancel();
                    sweepAnim = null;
                }
            }
            invalidate();
        }

        void stopAnimators() {
            pendingReachedCallback = null;
            if (chaseAnim != null) {
                chaseAnim.cancel();
                chaseAnim = null;
            }
            if (sweepAnim != null) {
                sweepAnim.cancel();
                sweepAnim = null;
            }
            if (shimmerAnim != null) {
                shimmerAnim.cancel();
                shimmerAnim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stopAnimators();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float r = h / 2f;
            trackRect.set(0f, 0f, w, h);
            canvas.drawRoundRect(trackRect, r, r, trackPaint);

            if (indeterminate) {
                float segW = w * 0.34f;
                float start = (sweepPhase * (w + segW)) - segW;
                float left = Math.max(0f, start);
                float right = Math.min(w, start + segW);
                if (right > left) {
                    fillRect.set(left, 0f, right, h);
                    canvas.drawRoundRect(fillRect, r, r, fillPaint);
                }
            } else if (displayProgress > 0.001f) {
                float fillW = Math.min(w, Math.max(h, w * displayProgress));
                fillRect.set(0f, 0f, fillW, h);
                canvas.drawRoundRect(fillRect, r, r, fillPaint);
                if (shimmerAnim != null && shimmerAnim.isRunning() && displayProgress < 0.995f && fillW > h * 2f) {
                    float bandW = Math.max(h * 3f, fillW * 0.32f);
                    float cx = -bandW + (fillW + bandW * 2f) * shimmerPhase;
                    shimmerPaint.setShader(new LinearGradient(
                            cx - bandW * 0.5f, 0f, cx + bandW * 0.5f, 0f,
                            new int[]{0x00FFFFFF, 0x48FFFFFF, 0x00FFFFFF},
                            new float[]{0f, 0.5f, 1f},
                            Shader.TileMode.CLAMP));
                    canvas.save();
                    canvas.clipRect(0f, 0f, fillW, h);
                    canvas.drawRoundRect(fillRect, r, r, shimmerPaint);
                    canvas.restore();
                }
            }
        }
    }
}
