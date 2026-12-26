package com.filey.manager.ui.view;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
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
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 44)));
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
            d.dismiss();
            if (onNegative != null) onNegative.run();
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 44), 1f);
        nlp.rightMargin = ThemeHelper.dp(a, 10);
        btnRow.addView(btnNeg, nlp);

        int bg = danger ? a.getColor(R.color.kosh_brick) : AccentPalette.getAccentColor(a);
        int fg = danger ? Color.WHITE : AccentPalette.getOnAccentColor(a);
        TextView btnPos = makeFilledPill(a, positiveLabel, bg, fg);
        btnPos.setOnClickListener(v -> {
            d.dismiss();
            if (onPositive != null) onPositive.run();
        });
        btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 44), 1f));

        card.addView(btnRow, brp);
        showWithCard(a, d, card);
    }

    public static void trashOrDelete(Activity a, String title, String message,
                                     String trashLabel, Runnable onTrash,
                                     String deleteForeverLabel, Runnable onDeleteForever) {
        if (a == null || a.isFinishing()) return;
        Dialog d = createBase(a);
        LinearLayout card = buildCard(a);
        addHeader(a, card, R.drawable.ic_kosh_trash, true, title, message);

        LinearLayout stack = new LinearLayout(a);
        stack.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(a, 18);

        int accent = AccentPalette.getAccentColor(a);
        TextView btnTrash = makeFilledPill(a, trashLabel, accent, AccentPalette.getOnAccentColor(a));
        btnTrash.setOnClickListener(v -> {
            d.dismiss();
            if (onTrash != null) onTrash.run();
        });
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 44));
        p1.bottomMargin = ThemeHelper.dp(a, 8);
        stack.addView(btnTrash, p1);

        TextView btnForever = makeOutlinedDangerPill(a, deleteForeverLabel);
        btnForever.setOnClickListener(v -> {
            d.dismiss();
            if (onDeleteForever != null) onDeleteForever.run();
        });
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 44));
        p2.bottomMargin = ThemeHelper.dp(a, 8);
        stack.addView(btnForever, p2);

        TextView btnCancel = makeTonalPill(a, "Cancel", a.getColor(R.color.text_secondary));
        btnCancel.setOnClickListener(v -> d.dismiss());
        stack.addView(btnCancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 42)));

        card.addView(stack, slp);
        showWithCard(a, d, card);
    }

    public static void input(Activity a, int iconRes, String title, String hint, String initialText,
                             int inputType, String positiveLabel, OnInput onSubmit) {
        if (a == null || a.isFinishing()) return;
        Dialog d = createBase(a);
        LinearLayout card = buildCard(a);
        addHeader(a, card, iconRes, false, title, null);

        EditText et = new EditText(a);
        et.setSingleLine(true);
        et.setInputType(inputType != 0 ? inputType : InputType.TYPE_CLASS_TEXT);
        et.setHint(hint);
        et.setTextColor(a.getColor(R.color.text_primary));
        et.setHintTextColor(a.getColor(R.color.text_tertiary));
        et.setTextSize(14.5f);
        int padH = ThemeHelper.dp(a, 14);
        int padV = ThemeHelper.dp(a, 12);
        et.setPadding(padH, padV, padH, padV);

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(a.getColor(R.color.bg_card_elevated));
        inputBg.setCornerRadius(ThemeHelper.dp(a, 14));
        inputBg.setStroke(ThemeHelper.dp(a, 1), a.getColor(R.color.surface_rim));
        et.setBackground(inputBg);

        if (initialText != null && !initialText.isEmpty()) {
            et.setText(initialText);
            int dot = initialText.lastIndexOf('.');
            if (dot > 0 && inputType == InputType.TYPE_CLASS_TEXT) {
                et.setSelection(0, dot);
            } else {
                et.setSelection(initialText.length());
            }
        }

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = ThemeHelper.dp(a, 14);
        card.addView(et, ilp);

        LinearLayout btnRow = new LinearLayout(a);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(a, 18);

        TextView btnNeg = makeTonalPill(a, "Cancel", a.getColor(R.color.text_primary));
        btnNeg.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 44), 1f);
        nlp.rightMargin = ThemeHelper.dp(a, 10);
        btnRow.addView(btnNeg, nlp);

        TextView btnPos = makeFilledPill(a, positiveLabel,
                AccentPalette.getAccentColor(a), AccentPalette.getOnAccentColor(a));
        btnPos.setOnClickListener(v -> {
            String val = et.getText() != null ? et.getText().toString().trim() : "";
            d.dismiss();
            if (onSubmit != null) onSubmit.onSubmit(val);
        });
        btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, ThemeHelper.dp(a, 44), 1f));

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

        int dangerColor = a.getColor(R.color.kosh_brick);
        int textPrimary = a.getColor(R.color.text_primary);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean isDanger = dangerFlags != null && i < dangerFlags.length && dangerFlags[i];
            TextView row = makeTonalPill(a, items[i], isDanger ? dangerColor : textPrimary);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            row.setPadding(ThemeHelper.dp(a, 16), 0, ThemeHelper.dp(a, 16), 0);
            row.setOnClickListener(v -> {
                d.dismiss();
                if (onChoice != null) onChoice.onSelected(idx);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 44));
            if (i < items.length - 1) rlp.bottomMargin = ThemeHelper.dp(a, 8);
            list.addView(row, rlp);
        }

        card.addView(list, llp);
        showWithCard(a, d, card);
    }

    private static Dialog createBase(Activity a) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(true);
        return d;
    }

    private static LinearLayout buildCard(Activity a) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeHelper.dp(a, 22);
        card.setPadding(pad, ThemeHelper.dp(a, 12), pad, ThemeHelper.dp(a, 18));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.bg_card));
        bg.setCornerRadius(ThemeHelper.dp(a, 24));
        bg.setStroke(ThemeHelper.dp(a, 1), a.getColor(R.color.surface_rim));
        card.setBackground(bg);

        // Subtle pill handle signaling Swipe-Down-to-Shrink dismissal
        View handle = new View(a);
        handle.setBackgroundResource(R.drawable.bg_kosh_handle);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(a, 36), ThemeHelper.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = ThemeHelper.dp(a, 14);
        card.addView(handle, hlp);
        return card;
    }

    private static void addHeader(Activity a, LinearLayout card, int iconRes, boolean danger,
                                  String title, String message) {
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        if (iconRes != 0) {
            FrameLayout badge = new FrameLayout(a);
            badge.setBackgroundResource(R.drawable.bg_flagship_icon_badge);
            ImageView iv = new ImageView(a);
            iv.setImageResource(iconRes);
            int tint = danger ? a.getColor(R.color.kosh_brick) : AccentPalette.getAccentColor(a);
            ThemeHelper.tintBadge(badge, iv, tint, a);
            badge.addView(iv, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(a, 18), ThemeHelper.dp(a, 18), Gravity.CENTER));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(a, 36), ThemeHelper.dp(a, 36));
            blp.rightMargin = ThemeHelper.dp(a, 12);
            top.addView(badge, blp);
        }

        TextView tvTitle = new TextView(a);
        tvTitle.setText(title);
        tvTitle.setTextColor(a.getColor(R.color.text_primary));
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        if (message != null && !message.isEmpty()) {
            TextView tvMsg = new TextView(a);
            tvMsg.setText(message);
            tvMsg.setTextColor(a.getColor(R.color.text_secondary));
            tvMsg.setTextSize(13.5f);
            tvMsg.setLineSpacing(ThemeHelper.dp(a, 3), 1f);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = ThemeHelper.dp(a, 10);
            card.addView(tvMsg, mlp);
        }
    }

    private static TextView makeFilledPill(Activity a, String text, int fillColor, int textColor) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(ThemeHelper.dp(a, 22));
        tv.setBackground(bg);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static TextView makeTonalPill(Activity a, String text, int textColor) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.bg_card_elevated));
        bg.setCornerRadius(ThemeHelper.dp(a, 22));
        bg.setStroke(ThemeHelper.dp(a, 1), a.getColor(R.color.surface_rim));
        tv.setBackground(bg);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static TextView makeOutlinedDangerPill(Activity a, String text) {
        TextView tv = new TextView(a);
        tv.setText(text);
        int brick = a.getColor(R.color.kosh_brick);
        tv.setTextColor(brick);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((brick & 0x00FFFFFF) | 0x18000000);
        bg.setCornerRadius(ThemeHelper.dp(a, 22));
        bg.setStroke(ThemeHelper.dp(a, 1), (brick & 0x00FFFFFF) | 0x55000000);
        tv.setBackground(bg);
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

        wrapper.addView(swipeHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        d.setContentView(wrapper);

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setWindowAnimations(0);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = MotionSpec.isReducedMotion(a) ? baseDim : 0f;
            w.setAttributes(lp);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        if (MotionSpec.isReducedMotion(a)) {
            d.show();
            return;
        }
        swipeHost.setAlpha(1f);
        swipeHost.setTranslationY(ThemeHelper.dp(a, 14));
        swipeHost.setScaleX(0.94f);
        swipeHost.setScaleY(0.94f);
        d.show();
        MotionSpec.animateWindowDim(w, 0f, baseDim, 170L, MotionSpec.EMPHASIZED_DECEL);
        swipeHost.animate()
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(170L)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .withLayer()
                .start();
    }
}
