package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.filey.manager.ui.ZoomImageView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java offline PDF markup overlay supporting Pen, Highlighter, Eraser,
 * per-page Undo/Redo, Hide/Show toggle, and normalized [0..1] PDF coordinate baking.
 */
public class PdfAnnotationView extends View {
    public static final int TOOL_NONE = 0;
    public static final int TOOL_PEN = 1;
    public static final int TOOL_HIGHLIGHTER = 2;
    public static final int TOOL_ERASER = 3;

    public static final class Stroke {
        public final int color;
        public final float widthRatio; // relative to page width
        public final boolean highlighter;
        public final List<Float> xs = new ArrayList<>();
        public final List<Float> ys = new ArrayList<>();

        public Stroke(int color, float widthRatio, boolean highlighter) {
            this.color = color;
            this.widthRatio = widthRatio;
            this.highlighter = highlighter;
        }
    }

    private static final class HistoryEntry {
        final boolean added; // true = stroke added, false = stroke erased
        final Stroke stroke;
        final int index;

        HistoryEntry(boolean added, Stroke stroke, int index) {
            this.added = added;
            this.stroke = stroke;
            this.index = index;
        }
    }

    private final Map<Integer, List<Stroke>> pageStrokes = new HashMap<>();
    private final Map<Integer, Deque<HistoryEntry>> pageUndo = new HashMap<>();
    private final Map<Integer, Deque<HistoryEntry>> pageRedo = new HashMap<>();

    private final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path drawPath = new Path();
    private final RectF displayRect = new RectF();

    private ZoomImageView boundZoomView;
    private int currentPage = 0;
    private boolean editMode = false;
    private boolean annotationsVisible = true;
    private int activeTool = TOOL_PEN;
    private int penColor = 0xFFE53935;
    private int highlighterColor = 0x7AFFCA28;
    private Stroke activeStroke;
    private Runnable onHistoryChanged;

    public PdfAnnotationView(Context context) {
        super(context);
        init();
    }

    public PdfAnnotationView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        drawPaint.setStyle(Paint.Style.STROKE);
        drawPaint.setStrokeCap(Paint.Cap.ROUND);
        drawPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void bindZoomView(ZoomImageView zv) {
        this.boundZoomView = zv;
        if (zv != null) {
            zv.setOnMatrixChangeListener(this::invalidate);
        }
    }

    public void setOnHistoryChangedListener(Runnable r) {
        this.onHistoryChanged = r;
    }

    public void setCurrentPage(int pageIndex) {
        this.currentPage = pageIndex;
        this.activeStroke = null;
        invalidate();
        notifyHistory();
    }

    public void setEditMode(boolean enabled) {
        this.editMode = enabled;
        this.activeStroke = null;
        invalidate();
    }

    public void setActiveTool(int tool) {
        this.activeTool = tool;
    }

    public int getActiveTool() {
        return activeTool;
    }

    public void setPenColor(int color) {
        this.penColor = color;
    }

    public void setHighlighterColor(int color) {
        this.highlighterColor = color;
    }

    public void setAnnotationsVisible(boolean visible) {
        this.annotationsVisible = visible;
        invalidate();
    }

    public boolean isAnnotationsVisible() {
        return annotationsVisible;
    }

    public boolean canUndo() {
        Deque<HistoryEntry> stack = pageUndo.get(currentPage);
        return stack != null && !stack.isEmpty();
    }

    public boolean canRedo() {
        Deque<HistoryEntry> stack = pageRedo.get(currentPage);
        return stack != null && !stack.isEmpty();
    }

    public boolean hasAnyAnnotations() {
        for (List<Stroke> list : pageStrokes.values()) {
            if (list != null && !list.isEmpty()) return true;
        }
        return false;
    }

    public void undo() {
        Deque<HistoryEntry> undo = pageUndo.get(currentPage);
        if (undo == null || undo.isEmpty()) return;
        HistoryEntry entry = undo.pop();
        List<Stroke> list = getStrokes(currentPage);
        if (entry.added) {
            list.remove(entry.stroke);
        } else {
            int idx = Math.max(0, Math.min(entry.index, list.size()));
            list.add(idx, entry.stroke);
        }
        getRedo(currentPage).push(entry);
        invalidate();
        notifyHistory();
    }

    public void redo() {
        Deque<HistoryEntry> redo = pageRedo.get(currentPage);
        if (redo == null || redo.isEmpty()) return;
        HistoryEntry entry = redo.pop();
        List<Stroke> list = getStrokes(currentPage);
        if (entry.added) {
            int idx = Math.max(0, Math.min(entry.index, list.size()));
            list.add(idx, entry.stroke);
        } else {
            list.remove(entry.stroke);
        }
        getUndo(currentPage).push(entry);
        invalidate();
        notifyHistory();
    }

    private List<Stroke> getStrokes(int page) {
        List<Stroke> list = pageStrokes.get(page);
        if (list == null) {
            list = new ArrayList<>();
            pageStrokes.put(page, list);
        }
        return list;
    }

    private Deque<HistoryEntry> getUndo(int page) {
        Deque<HistoryEntry> d = pageUndo.get(page);
        if (d == null) {
            d = new ArrayDeque<>();
            pageUndo.put(page, d);
        }
        return d;
    }

    private Deque<HistoryEntry> getRedo(int page) {
        Deque<HistoryEntry> d = pageRedo.get(page);
        if (d == null) {
            d = new ArrayDeque<>();
            pageRedo.put(page, d);
        }
        return d;
    }

    private void notifyHistory() {
        if (onHistoryChanged != null) onHistoryChanged.run();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!editMode || activeTool == TOOL_NONE || boundZoomView == null) {
            return false;
        }
        if (!boundZoomView.getImageDisplayRect(displayRect) || displayRect.width() <= 1f || displayRect.height() <= 1f) {
            return false;
        }
        float x = event.getX();
        float y = event.getY();
        float nx = (x - displayRect.left) / displayRect.width();
        float ny = (y - displayRect.top) / displayRect.height();

        if (activeTool == TOOL_ERASER) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    || event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                eraseNear(nx, ny);
            }
            return true;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f) return false;
                if (!annotationsVisible) annotationsVisible = true;
                boolean hi = (activeTool == TOOL_HIGHLIGHTER);
                activeStroke = new Stroke(
                        hi ? highlighterColor : penColor,
                        hi ? 0.032f : 0.0065f,
                        hi
                );
                activeStroke.xs.add(clamp01(nx));
                activeStroke.ys.add(clamp01(ny));
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (activeStroke != null) {
                    float cx = clamp01(nx);
                    float cy = clamp01(ny);
                    int n = activeStroke.xs.size();
                    if (n == 0 || Math.hypot(cx - activeStroke.xs.get(n - 1), cy - activeStroke.ys.get(n - 1)) > 0.003f) {
                        activeStroke.xs.add(cx);
                        activeStroke.ys.add(cy);
                        invalidate();
                    }
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (activeStroke != null) {
                    if (activeStroke.xs.size() == 1) {
                        // Single dot tap
                        activeStroke.xs.add(Math.min(1f, activeStroke.xs.get(0) + 0.001f));
                        activeStroke.ys.add(activeStroke.ys.get(0));
                    }
                    List<Stroke> list = getStrokes(currentPage);
                    int idx = list.size();
                    list.add(activeStroke);
                    getUndo(currentPage).push(new HistoryEntry(true, activeStroke, idx));
                    getRedo(currentPage).clear();
                    activeStroke = null;
                    invalidate();
                    notifyHistory();
                }
                return true;
        }
        return true;
    }

    private void eraseNear(float nx, float ny) {
        List<Stroke> list = getStrokes(currentPage);
        if (list.isEmpty()) return;
        float thresh = 0.035f;
        for (int i = list.size() - 1; i >= 0; i--) {
            Stroke s = list.get(i);
            boolean hit = false;
            for (int k = 0; k < s.xs.size(); k++) {
                float dx = s.xs.get(k) - nx;
                float dy = s.ys.get(k) - ny;
                if (dx * dx + dy * dy <= thresh * thresh) {
                    hit = true;
                    break;
                }
            }
            if (hit) {
                list.remove(i);
                getUndo(currentPage).push(new HistoryEntry(false, s, i));
                getRedo(currentPage).clear();
                invalidate();
                notifyHistory();
                break;
            }
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!annotationsVisible || boundZoomView == null) return;
        if (!boundZoomView.getImageDisplayRect(displayRect) || displayRect.width() <= 1f || displayRect.height() <= 1f) {
            return;
        }
        canvas.save();
        canvas.clipRect(displayRect);
        List<Stroke> list = pageStrokes.get(currentPage);
        if (list != null) {
            for (Stroke s : list) {
                renderStroke(canvas, s, displayRect.left, displayRect.top, displayRect.width(), displayRect.height());
            }
        }
        if (activeStroke != null) {
            renderStroke(canvas, activeStroke, displayRect.left, displayRect.top, displayRect.width(), displayRect.height());
        }
        canvas.restore();
    }

    /**
     * Replays all annotations for a given page onto an export PdfDocument Canvas.
     */
    public void drawPageStrokesToCanvas(Canvas canvas, int pageIndex, float pageWidth, float pageHeight) {
        if (!annotationsVisible) return;
        List<Stroke> list = pageStrokes.get(pageIndex);
        if (list == null || list.isEmpty()) return;
        for (Stroke s : list) {
            renderStroke(canvas, s, 0f, 0f, pageWidth, pageHeight);
        }
    }

    private void renderStroke(Canvas canvas, Stroke s, float ox, float oy, float w, float h) {
        int n = s.xs.size();
        if (n < 2) return;
        drawPaint.setColor(s.color);
        drawPaint.setStrokeWidth(Math.max(2f, s.widthRatio * w));
        drawPath.reset();
        float x0 = ox + s.xs.get(0) * w;
        float y0 = oy + s.ys.get(0) * h;
        drawPath.moveTo(x0, y0);
        for (int i = 1; i < n; i++) {
            float xi = ox + s.xs.get(i) * w;
            float yi = oy + s.ys.get(i) * h;
            float midX = (x0 + xi) * 0.5f;
            float midY = (y0 + yi) * 0.5f;
            drawPath.quadTo(x0, y0, midX, midY);
            x0 = xi;
            y0 = yi;
        }
        drawPath.lineTo(x0, y0);
        canvas.drawPath(drawPath, drawPaint);
    }
}
