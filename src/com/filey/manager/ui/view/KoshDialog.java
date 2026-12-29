package com.filey.manager.ui.view;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.util.TypedValue;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * 100% Pure-Java Flagship Dialog System — replaces every stock Android AlertDialog
 * across Filey with Filey's rounded surface_card, surface_rim, Lucide icons, and live accent pills.
 */
public final class KoshDialog {

    public interface OnInput {
        void onSubmit(String text);
    }

    public interface OnChoice {
        void onSelected(int index);
    }

    private KoshDialog() {}

    public static void info(Activity a, int iconRes, String title, String message, String closeLabel) {
        if (a == null || a.isFinishing()) return;
        Dialog d = createBase(a);
        LinearLayout card = buildCard(a);
        addHeader(a, card, iconRes, false, title, message);

        LinearLayout btnRow = new LinearLayout(a);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(a, 18);
        TextView btnOk = makeFilledPill(a, closeLabel != null ? closeLabel : "Close",
                AccentPalette.getAccentColor(a), AccentPalette.getOnAccentColor(a));
        btnOk.setOnClickListener(v -> d.dismiss());
        btnRow.addView(btnOk, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 50)));
        card.addView(btnRow, brp);

        showWithCard(a, d, card);
    }

    public static void confirm(Activity a, int iconRes, boolean danger, String title, String message,
                               String positiveLabel, Runnable onPositive) {
        confirm(a, iconRes, danger, title, message, positiveLabel, onPositive, "Cancel", null);
    }

    public static void confirm(Activity a, int iconRes, boolean danger, String title, String message,
                               String positiveLabel, Runnable onPositive,
                               String negativeLabel, Runnable onNegative) {
        if (a == null || a.isFinishing()) return;
        Dialog d = createBase(a);
        LinearLayout card = buildCard(a);
        addHeader(a, card, iconRes, danger, title, message);

        LinearLayout btnRow = new LinearLayout(a);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(a, 20);

        TextView btnNeg = makeTonalPill(a, negativeLabel != null ? negativeLabel : "Cancel",
                a.getColor(R.color.text_primary));
        btnNeg.setOnClickListener(v -> {
            if (onNegative != null) {
                dismissImmediate(d);
                onNegative.run();
            } else {
                d.dismiss();
            }
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 52), 1f);
        nlp.rightMargin = ThemeHelper.dp(a, 10);
        btnRow.addView(btnNeg, nlp);

        int bg = AccentPalette.getAccentColor(a);
        int fg = ThemeHelper.contrastColorFor(bg);
        TextView btnPos = makeFilledPill(a, positiveLabel, bg, fg);
        btnPos.setOnClickListener(v -> {
            if (onPositive != null) {
                dismissImmediate(d);
                onPositive.run();
            } else {
                d.dismiss();
            }
        });
        btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 52), 1f));

        card.addView(btnRow, brp);
        showWithCard(a, d, card);
    }

    public static void trashOrDelete(Activity a, String title, String message,
                                     String trashLabel, Runnable onTrash,
                                     String deleteForeverLabel, Runnable onDeleteForever) {
        if (a == null || a.isFinishing()) return;
        Dialog d = createBase(a);

        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.fy_sheet));
        float topR = ThemeHelper.dp(a, 28);
        bg.setCornerRadii(new float[]{topR, topR, topR, topR, 0f, 0f, 0f, 0f});
        sheet.setBackground(bg);
        int padH = ThemeHelper.dp(a, 22);
        sheet.setPadding(padH, ThemeHelper.dp(a, 18), padH, ThemeHelper.dp(a, 24));

        // Google Files-style animated Trash Bin illustration at top center
        AnimatedTrashBinView animBin = new AnimatedTrashBinView(a);
        LinearLayout.LayoutParams binLp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(a, 82), ThemeHelper.dp(a, 82));
        binLp.bottomMargin = ThemeHelper.dp(a, 12);
        sheet.addView(animBin, binLp);

        TextView tvTitle = new TextView(a);
        tvTitle.setText(title != null ? title : "Files will move to Trash");
        tvTitle.setTextColor(a.getColor(R.color.text_primary));
        tvTitle.setTextSize(20f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        sheet.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (message != null && !message.isEmpty()) {
            TextView tvMsg = new TextView(a);
            tvMsg.setText(message);
            tvMsg.setTextColor(a.getColor(R.color.text_secondary));
            tvMsg.setTextSize(13.5f);
            tvMsg.setLineSpacing(0f, 1.25f);
            tvMsg.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = ThemeHelper.dp(a, 8);
            sheet.addView(tvMsg, mlp);
        }

        int accent = AccentPalette.getAccentColor(a);
        int onAccent = ThemeHelper.contrastColorFor(accent);
        TextView btnTrash = makeFilledPill(a, trashLabel, accent, onAccent);
        btnTrash.setOnClickListener(v -> {
            d.dismiss();
            if (onTrash != null) onTrash.run();
        });
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 52));
        p1.topMargin = ThemeHelper.dp(a, 22);
        p1.bottomMargin = ThemeHelper.dp(a, 10);
        sheet.addView(btnTrash, p1);

        // Harmonious theme-first secondary row: Delete forever + Cancel (no harsh red)
        LinearLayout secRow = new LinearLayout(a);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        int textPrim = a.getColor(R.color.text_primary);
        TextView btnForever = makeTonalPill(a, deleteForeverLabel, textPrim);
        attachPillIcon(a, btnForever, R.drawable.ic_lu_trash_x, accent);
        btnForever.setOnClickListener(v -> {
            d.dismiss();
            if (onDeleteForever != null) onDeleteForever.run();
        });
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 48), 1f);
        p2.rightMargin = ThemeHelper.dp(a, 10);
        secRow.addView(btnForever, p2);

        TextView btnCancel = makeTonalPill(a, "Cancel", textPrim);
        btnCancel.setOnClickListener(v -> d.dismiss());
        secRow.addView(btnCancel, new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 48), 1f));

        sheet.addView(secRow, srp);
        showAsBottomSheet(a, d, sheet);
    }

    private static void showAsBottomSheet(Activity a, Dialog d, View sheet) {
        final float baseDim = ThemeHelper.isNightActive(a) ? 0.60f : 0.42f;
        FrameLayout wrapper = new FrameLayout(a);
        wrapper.setPadding(0, 0, 0, 0);
        KoshBottomSheet.SwipeDismissContainer swipeHost =
                new KoshBottomSheet.SwipeDismissContainer(a, d, baseDim, false);
        swipeHost.setOrientation(LinearLayout.VERTICAL);
        swipeHost.addView(sheet, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(swipeHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        d.setContentView(wrapper);

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setWindowAnimations(0);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = MotionSpec.isReducedMotion(a) ? baseDim : 0f;
            w.setAttributes(lp);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        d.show();
        if (!MotionSpec.isReducedMotion(a)) {
            sheet.setTranslationY(ThemeHelper.dp(a, 240));
            MotionSpec.animateWindowDim(w, 0f, baseDim, 190L, MotionSpec.EMPHASIZED_DECEL);
            sheet.animate()
                    .translationY(0f)
                    .setDuration(200L)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .withLayer()
                    .start();
        }
    }

    public static void input(Activity a, int iconRes, String title, String hint, String initialText,
                             int inputType, String positiveLabel, OnInput onSubmit) {
        if (a == null || a.isFinishing()) return;
        Dialog d = createBase(a);
        LinearLayout card = buildCard(a);
        addHeader(a, card, iconRes, false, title, null);

        // Screen 22 Exact: 2dp accent-outlined box with crisp inside-top-left label ("Folder name")
        int accentCol = AccentPalette.getAccentColor(a);
        LinearLayout fieldBox = new LinearLayout(a);
        fieldBox.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(android.graphics.Color.TRANSPARENT);
        inputBg.setCornerRadius(ThemeHelper.dp(a, 16));
        inputBg.setStroke(ThemeHelper.dp(a, 2), accentCol);
        fieldBox.setBackground(inputBg);
        int padH = ThemeHelper.dp(a, 16);
        int padTop = ThemeHelper.dp(a, 10);
        int padBot = ThemeHelper.dp(a, 12);
        fieldBox.setPadding(padH, padTop, padH, padBot);

        TextView floatLbl = new TextView(a);
        String floatText = (hint != null && !hint.isEmpty() && (title == null || !hint.equalsIgnoreCase(title)))
                ? hint : "Folder name";
        floatLbl.setText(floatText);
        floatLbl.setTextSize(12f);
        floatLbl.setTextColor(accentCol);
        floatLbl.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        fieldBox.addView(floatLbl, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText et = new EditText(a);
        et.setSingleLine(true);
        et.setBackground(null);
        et.setInputType(inputType != 0 ? inputType : InputType.TYPE_CLASS_TEXT);
        et.setHint(hint);
        et.setTextColor(a.getColor(R.color.text_primary));
        et.setHintTextColor(a.getColor(R.color.text_tertiary));
        et.setTextSize(15.5f);
        et.setPadding(0, ThemeHelper.dp(a, 3), 0, 0);

        if (initialText != null && !initialText.isEmpty()) {
            et.setText(initialText);
            int dot = initialText.lastIndexOf('.');
            if (dot > 0 && inputType == InputType.TYPE_CLASS_TEXT) {
                et.setSelection(0, dot);
            } else {
                et.setSelection(initialText.length());
            }
        }
        fieldBox.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fieldBox.setOnClickListener(v -> et.requestFocus());

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = ThemeHelper.dp(a, 16);
        card.addView(fieldBox, ilp);

        LinearLayout btnRow = new LinearLayout(a);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(a, 18);

        TextView btnNeg = makeTonalPill(a, "Cancel", a.getColor(R.color.text_primary));
        btnNeg.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 52), 1f);
        nlp.rightMargin = ThemeHelper.dp(a, 10);
        btnRow.addView(btnNeg, nlp);

        TextView btnPos = makeFilledPill(a, positiveLabel,
                AccentPalette.getAccentColor(a), AccentPalette.getOnAccentColor(a));
        btnPos.setOnClickListener(v -> {
            String val = et.getText() != null ? et.getText().toString().trim() : "";
            d.dismiss();
            if (onSubmit != null) onSubmit.onSubmit(val);
        });
        btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 52), 1f));

        card.addView(btnRow, brp);
        showWithCard(a, d, card);

        Window w = d.getWindow();
        if (w != null) {
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        et.requestFocus();
    }

    public static void choices(Activity a, int iconRes, String title, String[] items,
                               boolean[] dangerFlags, OnChoice onChoice) {
        if (a == null || a.isFinishing() || items == null || items.length == 0) return;
        Dialog d = createBase(a);
        LinearLayout card = buildCard(a);
        addHeader(a, card, iconRes, false, title, null);

        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = ThemeHelper.dp(a, 14);

        int dangerColor = AccentPalette.getAccentColor(a);
        int textPrimary = a.getColor(R.color.text_primary);
        boolean hasRadioCheck = false;
        for (String it : items) {
            if (it != null && it.endsWith(" \u2713")) { hasRadioCheck = true; break; }
        }
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean isDanger = dangerFlags != null && i < dangerFlags.length && dangerFlags[i];
            String rawLabel = items[i] != null ? items[i] : "";
            boolean isChecked = rawLabel.endsWith(" \u2713");
            String cleanLabel = isChecked ? rawLabel.substring(0, rawLabel.length() - 2) : rawLabel;

            LinearLayout rowBox = new LinearLayout(a);
            rowBox.setOrientation(LinearLayout.HORIZONTAL);
            rowBox.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable rbg = new GradientDrawable();
            rbg.setColor(isChecked ? AccentPalette.getSoftBg(a) : a.getColor(R.color.bg_card_elevated));
            rbg.setCornerRadius(ThemeHelper.dp(a, 24));
            rowBox.setBackground(rbg);
            rowBox.setPadding(ThemeHelper.dp(a, 18), 0, ThemeHelper.dp(a, 16), 0);
            ThemeHelper.applyPressScale(rowBox);

            TextView tv = new TextView(a);
            tv.setText(cleanLabel);
            tv.setTextSize(14.5f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setTextColor(isDanger ? dangerColor : (isChecked ? AccentPalette.getAccentColor(a) : textPrimary));
            rowBox.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (hasRadioCheck) {
                KoshCheckCircle radio = new KoshCheckCircle(a);
                radio.setCheckedImmediate(isChecked);
                rowBox.addView(radio, new LinearLayout.LayoutParams(ThemeHelper.dp(a, 22), ThemeHelper.dp(a, 22)));
            }

            rowBox.setOnClickListener(v -> {
                d.dismiss();
                if (onChoice != null) onChoice.onSelected(idx);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 50));
            if (i < items.length - 1) rlp.bottomMargin = ThemeHelper.dp(a, 8);
            list.addView(rowBox, rlp);
        }

        card.addView(list, llp);
        showWithCard(a, d, card);
    }

    private static final class AnimatedDialog extends Dialog {
        final Activity hostActivity;
        KoshBottomSheet.SwipeDismissContainer swipeHost;
        float baseDim = 0.42f;
        boolean animatingDismiss = false;

        AnimatedDialog(Activity a) {
            super(a);
            this.hostActivity = a;
        }

        void dismissNow() {
            animatingDismiss = true;
            if (swipeHost != null) {
                swipeHost.animate().cancel();
                swipeHost.setVisibility(View.GONE);
            }
            try { super.dismiss(); } catch (Throwable ignored) {}
        }

        @Override
        public void dismiss() {
            if (animatingDismiss || swipeHost == null || !isShowing()
                    || hostActivity == null || hostActivity.isFinishing() || hostActivity.isDestroyed()
                    || MotionSpec.isReducedMotion(hostActivity)) {
                dismissNow();
                return;
            }
            animatingDismiss = true;
            Window w = getWindow();
            MotionSpec.animateWindowDim(w, baseDim, 0f, 135L, MotionSpec.EMPHASIZED_ACCEL);
            swipeHost.animate().cancel();
            final Runnable finishDismiss = () -> {
                if (isShowing()) {
                    try { super.dismiss(); } catch (Throwable ignored) {}
                }
            };
            swipeHost.postDelayed(finishDismiss, 170L);
            swipeHost.animate()
                    .alpha(0f)
                    .translationY(ThemeHelper.dp(hostActivity, 12f))
                    .scaleX(0.94f)
                    .scaleY(0.94f)
                    .setDuration(135L)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .withLayer()
                    .withEndAction(() -> {
                        swipeHost.removeCallbacks(finishDismiss);
                        finishDismiss.run();
                    })
                    .start();
        }
    }

    private static void dismissImmediate(Dialog d) {
        if (d instanceof AnimatedDialog) {
            ((AnimatedDialog) d).dismissNow();
        } else if (d != null) {
            try { d.dismiss(); } catch (Throwable ignored) {}
        }
    }

    private static Dialog createBase(Activity a) {
        Dialog d = new AnimatedDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(true);
        return d;
    }

    private static LinearLayout buildCard(Activity a) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        int padH = ThemeHelper.dp(a, 24);
        int padV = ThemeHelper.dp(a, 24);
        card.setPadding(padH, padV, padH, padV);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.fy_sheet));
        bg.setCornerRadius(ThemeHelper.dp(a, 32));
        card.setBackground(bg);
        return card;
    }

    private static void addHeader(Activity a, LinearLayout card, int iconRes, boolean danger,
                                  String title, String message) {
        if (iconRes != 0) {
            boolean night = ThemeHelper.isNightActive(a);
            FrameLayout badge = new FrameLayout(a);
            GradientDrawable bBg = new GradientDrawable();
            bBg.setCornerRadius(ThemeHelper.dp(a, 18));
            bBg.setColor(com.filey.manager.util.AccentPalette.getSoftBg(a));
            badge.setBackground(bBg);
            ImageView iv = new ImageView(a);
            iv.setImageResource(iconRes);
            boolean dualTone = (iconRes == R.drawable.ic_fl_trash
                    || iconRes == R.drawable.ic_fl_folder
                    || iconRes == R.drawable.ic_fl_shield
                    || iconRes == R.drawable.ic_fl_lock
                    || iconRes == R.drawable.ic_fl_phone
                    || iconRes == R.drawable.ic_fl_apps);
            if (!dualTone) {
                iv.setColorFilter(AccentPalette.getAccentColor(a));
            }
            badge.addView(iv, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(a, 26), ThemeHelper.dp(a, 26), Gravity.CENTER));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(a, 56), ThemeHelper.dp(a, 56));
            blp.bottomMargin = ThemeHelper.dp(a, 16);
            card.addView(badge, blp);
        }

        TextView tvTitle = new TextView(a);
        tvTitle.setText(title);
        tvTitle.setTextColor(a.getColor(R.color.text_primary));
        tvTitle.setTextSize(23f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        card.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (message != null && !message.isEmpty()) {
            TextView tvMsg = new TextView(a);
            tvMsg.setText(message);
            tvMsg.setTextColor(a.getColor(R.color.text_secondary));
            tvMsg.setTextSize(14f);
            tvMsg.setLineSpacing(ThemeHelper.dp(a, 3), 1f);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = ThemeHelper.dp(a, 8);
            card.addView(tvMsg, mlp);
        }
    }

    private static void attachLucideIcon(Activity a, TextView tv, int iconRes, int tint) {
        if (iconRes == 0) return;
        String label = tv.getText() != null ? tv.getText().toString() : "";
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(ThemeHelper.dp(a, 12), 0, ThemeHelper.dp(a, 12), 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && label.length() > 8) {
            tv.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        ThemeHelper.setCenteredIconText(tv, iconRes, tint, label, 16, 6);
    }

    private static int inferButtonIcon(String label, boolean danger) {
        if (label == null) return 0;
        String l = label.toLowerCase();
        if (l.contains("cancel") || l.contains("clear") || l.contains("select all")) return 0;
        if (l.contains("close") || l.contains("dismiss")) return R.drawable.ic_fl_close;
        if (l.contains("delete") || l.contains("remove") || l.contains("empty") || danger) return R.drawable.ic_fl_trash;
        if (l.contains("trash")) return R.drawable.ic_fl_trash;
        if (l.contains("rename")) return R.drawable.ic_fl_edit;
        if (l.contains("create") || l.contains("new") || l.contains("add")) return R.drawable.ic_lu_folder_plus;
        if (l.contains("move")) return R.drawable.ic_fl_move;
        if (l.contains("copy")) return R.drawable.ic_fl_copy;
        if (l.contains("restore")) return R.drawable.ic_lu_undo;
        return R.drawable.ic_fl_check;
    }

    private static TextView makeFilledPill(Activity a, String text, int fillColor, int textColor) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        int bgCol = fillColor;
        int fgCol = textColor;
        tv.setTextColor(fgCol);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgCol);
        bg.setCornerRadius(ThemeHelper.dp(a, 26));
        tv.setBackground(bg);
        attachLucideIcon(a, tv, inferButtonIcon(text, false), fgCol);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static TextView makeTonalPill(Activity a, String text, int textColor) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.fy_pill));
        bg.setCornerRadius(ThemeHelper.dp(a, 26));
        tv.setBackground(bg);
        // Clean text-only Cancel pill (no leading icon)
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static TextView makeOutlinedDangerPill(Activity a, String text) {
        TextView tv = new TextView(a);
        tv.setText(text);
        boolean night = ThemeHelper.isNightActive(a);
        int bgCol = night ? 0xFF4A1F1C : 0xFFFCE8E6;
        int fgCol = night ? 0xFFFFB4AB : 0xFFB3261E;
        tv.setTextColor(fgCol);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgCol);
        bg.setCornerRadius(ThemeHelper.dp(a, 26));
        tv.setBackground(bg);
        attachLucideIcon(a, tv, R.drawable.ic_fl_trash, fgCol);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static void showWithCard(Activity a, Dialog d, View card) {
        final float baseDim = ThemeHelper.isNightActive(a) ? 0.62f : 0.42f;
        FrameLayout wrapper = new FrameLayout(a);
        wrapper.setClipChildren(false);
        wrapper.setClipToPadding(false);
        int marginH = ThemeHelper.dp(a, 24);
        int marginV = ThemeHelper.dp(a, 16);
        wrapper.setPadding(marginH, marginV, marginH, marginV);

        KoshBottomSheet.SwipeDismissContainer swipeHost =
                new KoshBottomSheet.SwipeDismissContainer(a, d, baseDim, false);
        swipeHost.setOrientation(LinearLayout.VERTICAL);
        swipeHost.setClipChildren(false);
        swipeHost.setClipToPadding(false);
        swipeHost.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (d instanceof AnimatedDialog) {
            ((AnimatedDialog) d).swipeHost = swipeHost;
            ((AnimatedDialog) d).baseDim = baseDim;
        }

        wrapper.addView(swipeHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        d.setContentView(wrapper);

        final boolean reduced = MotionSpec.isReducedMotion(a);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setWindowAnimations(0);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = reduced ? baseDim : 0f;
            w.setAttributes(lp);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        if (reduced) {
            d.show();
            return;
        }
        swipeHost.setVisibility(View.INVISIBLE);
        swipeHost.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                swipeHost.getViewTreeObserver().removeOnPreDrawListener(this);
                swipeHost.setAlpha(0f);
                swipeHost.setTranslationY(ThemeHelper.dp(a, 14f));
                swipeHost.setScaleX(0.94f);
                swipeHost.setScaleY(0.94f);
                swipeHost.setVisibility(View.VISIBLE);
                MotionSpec.animateWindowDim(w, 0f, baseDim, 185L, MotionSpec.EMPHASIZED_DECEL);
                swipeHost.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(185L)
                        .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                        .withLayer()
                        .start();
                return true;
            }
        });
        d.show();
    }

    private static void attachPillIcon(Activity a, TextView pill, int iconRes, int tintColor) {
        if (iconRes == 0 || pill == null) return;
        String label = pill.getText() != null ? pill.getText().toString() : "";
        ThemeHelper.setCenteredIconText(pill, iconRes, tintColor, label, 17, 7);
    }

}
