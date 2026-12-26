package com.filey.manager.ui.view;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.PdfTextExtractor;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

import java.util.Collections;
import java.util.List;

/**
 * Direct On-Page PDF Text Selection Overlay:
 * - Translucent accent highlights over selected PDF TextSpans
 * - Draggable Start & End teardrop handles right on the PDF page
 * - Floating flagship action pill (Copy · Line · Reader · Close)
 */
public class PdfTextSelectionOverlay extends FrameLayout {

    public interface OnOpenReaderListener {
        void onOpenReader();
    }

    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stemPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pageRect = new RectF();
    private final RectF tmpRect = new RectF();

    private List<PdfTextExtractor.TextSpan> spans = Collections.emptyList();
    private int selStart = -1;
    private int selEnd = -1;
    private int draggingHandle = 0; // 0 = none, 1 = start, 2 = end
    private float startHandleX, startHandleY, endHandleX, endHandleY;
    private final float handleRadius;
    private final float hitSlop;

    private LinearLayout actionPill;
    private OnOpenReaderListener openReaderListener;

    public PdfTextSelectionOverlay(Context context) {
        this(context, null);
    }

    public PdfTextSelectionOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        this.handleRadius = ThemeHelper.dp(context, 9f);
        this.hitSlop = ThemeHelper.dp(context, 28f);
        refreshThemeColors();
        buildActionPill(context);
    }

    public void setOnOpenReaderListener(OnOpenReaderListener l) {
        this.openReaderListener = l;
    }

    public void refreshThemeColors() {
        int accent = AccentPalette.getAccentColor(getContext());
        highlightPaint.setColor((accent & 0x00FFFFFF) | 0x48000000);
        handlePaint.setColor(accent);
        stemPaint.setColor(accent);
        stemPaint.setStrokeWidth(ThemeHelper.dp(getContext(), 2.2f));
    }

    private void buildActionPill(Context ctx) {
        actionPill = new LinearLayout(ctx);
        actionPill.setOrientation(LinearLayout.HORIZONTAL);
        actionPill.setGravity(Gravity.CENTER_VERTICAL);
        int padH = ThemeHelper.dp(ctx, 6f);
        int padV = ThemeHelper.dp(ctx, 4f);
        actionPill.setPadding(padH, padV, padH, padV);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ctx.getColor(R.color.bg_card));
        bg.setCornerRadius(ThemeHelper.dp(ctx, 22f));
        bg.setStroke(ThemeHelper.dp(ctx, 1f), ctx.getColor(R.color.surface_rim));
        actionPill.setBackground(bg);
        actionPill.setElevation(ThemeHelper.dp(ctx, 10f));
        actionPill.setVisibility(View.GONE);

        actionPill.addView(makePillButton(ctx, "Copy", true, this::copySelection));
        actionPill.addView(makePillDivider(ctx));
        actionPill.addView(makePillButton(ctx, "Line", false, this::selectFullLine));
        actionPill.addView(makePillDivider(ctx));
        actionPill.addView(makePillButton(ctx, "Reader", false, () -> {
            clearSelection();
            if (openReaderListener != null) openReaderListener.onOpenReader();
        }));
        actionPill.addView(makePillDivider(ctx));
        actionPill.addView(makePillButton(ctx, "\u2715", false, this::clearSelection));

        addView(actionPill, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    private TextView makePillButton(Context ctx, String label, boolean accentColor, Runnable action) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(accentColor ? AccentPalette.getAccentColor(ctx) : ctx.getColor(R.color.text_primary));
        tv.setPadding(ThemeHelper.dp(ctx, 12f), ThemeHelper.dp(ctx, 7f), ThemeHelper.dp(ctx, 12f), ThemeHelper.dp(ctx, 7f));
        tv.setOnClickListener(v -> action.run());
        return tv;
    }

    private View makePillDivider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(ctx.getColor(R.color.divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ThemeHelper.dp(ctx, 1f), ThemeHelper.dp(ctx, 16f));
        v.setLayoutParams(lp);
        return v;
    }

    public boolean hasActiveSelection() {
        return selStart >= 0 && selEnd >= selStart && !spans.isEmpty();
    }

    public void updatePageRect(RectF newRect) {
        if (newRect == null || !hasActiveSelection()) return;
        pageRect.set(newRect);
        positionActionPill();
        invalidate();
    }

    public boolean startSelectionAt(float screenX, float screenY, RectF currentPageRect, List<PdfTextExtractor.TextSpan> pageSpans) {
        if (currentPageRect == null || pageSpans == null || pageSpans.isEmpty()) return false;
        if (currentPageRect.width() <= 10f || currentPageRect.height() <= 10f) return false;

        refreshThemeColors();
        this.pageRect.set(currentPageRect);
        this.spans = pageSpans;

        int hit = findNearestSpan(screenX, screenY);
        if (hit < 0) {
            clearSelection();
            return false;
        }
        selStart = hit;
        selEnd = hit;
        draggingHandle = 0;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        setVisibility(View.VISIBLE);
        actionPill.setVisibility(View.VISIBLE);
        post(this::positionActionPill);
        invalidate();
        return true;
    }

    public void clearSelection() {
        selStart = -1;
        selEnd = -1;
        draggingHandle = 0;
        if (actionPill != null) actionPill.setVisibility(View.GONE);
        setVisibility(View.GONE);
        invalidate();
    }

    private void selectFullLine() {
        if (!hasActiveSelection()) return;
        int line = spans.get(selStart).lineGroup;
        int s = selStart;
        int e = selEnd;
        while (s > 0 && spans.get(s - 1).lineGroup == line) s--;
        while (e + 1 < spans.size() && spans.get(e + 1).lineGroup == line) e++;
        selStart = s;
        selEnd = e;
        positionActionPill();
        invalidate();
    }

    private void copySelection() {
        String text = getSelectedText();
        if (text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("PDF Text", text));
            Toast.makeText(getContext(), "Copied selected text", Toast.LENGTH_SHORT).show();
        }
        clearSelection();
    }

    public String getSelectedText() {
        if (!hasActiveSelection()) return "";
        StringBuilder sb = new StringBuilder();
        int prevLine = -1;
        for (int i = selStart; i <= selEnd && i < spans.size(); i++) {
            PdfTextExtractor.TextSpan sp = spans.get(i);
            if (sb.length() > 0) {
                sb.append(sp.lineGroup != prevLine ? '\n' : ' ');
            }
            sb.append(sp.text);
            prevLine = sp.lineGroup;
        }
        return sb.toString().trim();
    }

    private int findNearestSpan(float sx, float sy) {
        float nx = (sx - pageRect.left) / pageRect.width();
        float ny = (sy - pageRect.top) / pageRect.height();
        if (nx < -0.05f || nx > 1.05f || ny < -0.05f || ny > 1.05f) return -1;

        int bestIdx = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < spans.size(); i++) {
            PdfTextExtractor.TextSpan sp = spans.get(i);
            if (nx >= sp.nL - 0.01f && nx <= sp.nR + 0.01f && ny >= sp.nT - 0.01f && ny <= sp.nB + 0.01f) {
                return i;
            }
            float cx = (sp.nL + sp.nR) * 0.5f;
            float cy = (sp.nT + sp.nB) * 0.5f;
            float dx = nx - cx;
            float dy = (ny - cy) * 1.6f; // prefer same line
            float d = dx * dx + dy * dy;
            if (d < bestDist) {
                bestDist = d;
                bestIdx = i;
            }
        }
        return bestDist <= 0.018f ? bestIdx : -1;
    }

    private void mapSpanToScreen(PdfTextExtractor.TextSpan sp, RectF out) {
        out.set(
                pageRect.left + sp.nL * pageRect.width(),
                pageRect.top + sp.nT * pageRect.height(),
                pageRect.left + sp.nR * pageRect.width(),
                pageRect.top + sp.nB * pageRect.height()
        );
    }

    private void positionActionPill() {
        if (!hasActiveSelection() || actionPill == null) return;
        PdfTextExtractor.TextSpan first = spans.get(selStart);
        PdfTextExtractor.TextSpan last = spans.get(selEnd);
        RectF rFirst = new RectF();
        RectF rLast = new RectF();
        mapSpanToScreen(first, rFirst);
        mapSpanToScreen(last, rLast);

        actionPill.measure(MeasureSpec.makeMeasureSpec(getWidth(), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(getHeight(), MeasureSpec.AT_MOST));
        int pw = actionPill.getMeasuredWidth();
        int ph = actionPill.getMeasuredHeight();
        int margin = ThemeHelper.dp(getContext(), 12f);

        float centerX = (rFirst.left + rLast.right) * 0.5f;
        int left = Math.round(centerX - pw * 0.5f);
        left = Math.max(margin, Math.min(getWidth() - pw - margin, left));

        int top = Math.round(rFirst.top - ph - ThemeHelper.dp(getContext(), 16f));
        if (top < ThemeHelper.dp(getContext(), 68f)) {
            top = Math.round(rLast.bottom + handleRadius * 2f + ThemeHelper.dp(getContext(), 14f));
        }
        top = Math.max(margin, Math.min(getHeight() - ph - margin, top));

        LayoutParams lp = (LayoutParams) actionPill.getLayoutParams();
        lp.leftMargin = left;
        lp.topMargin = top;
        actionPill.setLayoutParams(lp);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!hasActiveSelection()) return;

        float corner = ThemeHelper.dp(getContext(), 3f);
        for (int i = selStart; i <= selEnd && i < spans.size(); i++) {
            mapSpanToScreen(spans.get(i), tmpRect);
            canvas.drawRoundRect(tmpRect, corner, corner, highlightPaint);
        }

        // Start teardrop handle (left edge)
        mapSpanToScreen(spans.get(selStart), tmpRect);
        startHandleX = tmpRect.left;
        startHandleY = tmpRect.bottom + handleRadius;
        canvas.drawLine(tmpRect.left, tmpRect.top, tmpRect.left, tmpRect.bottom + handleRadius * 0.6f, stemPaint);
        canvas.drawCircle(startHandleX, startHandleY, handleRadius, handlePaint);

        // End teardrop handle (right edge)
        mapSpanToScreen(spans.get(selEnd), tmpRect);
        endHandleX = tmpRect.right;
        endHandleY = tmpRect.bottom + handleRadius;
        canvas.drawLine(tmpRect.right, tmpRect.top, tmpRect.right, tmpRect.bottom + handleRadius * 0.6f, stemPaint);
        canvas.drawCircle(endHandleX, endHandleY, handleRadius, handlePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!hasActiveSelection()) return false;
        float x = ev.getX();
        float y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (Math.hypot(x - startHandleX, y - startHandleY) <= hitSlop) {
                    draggingHandle = 1;
                    return true;
                }
                if (Math.hypot(x - endHandleX, y - endHandleY) <= hitSlop) {
                    draggingHandle = 2;
                    return true;
                }
                // Tap outside pill & handles dismisses selection
                clearSelection();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (draggingHandle != 0) {
                    int idx = findNearestSpan(x, y - handleRadius);
                    if (idx >= 0) {
                        if (draggingHandle == 1) {
                            selStart = Math.min(idx, selEnd);
                        } else {
                            selEnd = Math.max(idx, selStart);
                        }
                        positionActionPill();
                        invalidate();
                    }
                    return true;
                }
                return false;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                draggingHandle = 0;
                return true;
        }
        return false;
    }
}
