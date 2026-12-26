package com.filey.manager.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.SurfaceView;

/**
 * Hardware HWC zero-copy SurfaceView with exact Fit (letterbox) & Fill (edge-to-edge crop) modes.
 */
public class AspectRatioSurfaceView extends SurfaceView {
    private int videoWidth = 0;
    private int videoHeight = 0;
    private boolean fillMode = false;

    public AspectRatioSurfaceView(Context context) {
        super(context);
    }

    public AspectRatioSurfaceView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setVideoSize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        if (this.videoWidth == width && this.videoHeight == height) return;
        this.videoWidth = width;
        this.videoHeight = height;
        requestLayout();
    }

    public void resetVideoSize() {
        this.videoWidth = 0;
        this.videoHeight = 0;
        this.fillMode = false;
        requestLayout();
    }

    public void setFillMode(boolean fill) {
        if (this.fillMode == fill) return;
        this.fillMode = fill;
        requestLayout();
    }

    public boolean isFillMode() {
        return fillMode;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxW = MeasureSpec.getSize(widthMeasureSpec);
        int maxH = MeasureSpec.getSize(heightMeasureSpec);
        if (videoWidth <= 0 || videoHeight <= 0 || maxW <= 0 || maxH <= 0) {
            setMeasuredDimension(maxW, maxH);
            return;
        }
        float videoAspect = (float) videoWidth / (float) videoHeight;
        float viewAspect = (float) maxW / (float) maxH;
        int outW;
        int outH;
        if (fillMode) {
            if (videoAspect > viewAspect) {
                outH = maxH;
                outW = Math.max(1, Math.round(maxH * videoAspect));
            } else {
                outW = maxW;
                outH = Math.max(1, Math.round(maxW / videoAspect));
            }
        } else {
            if (videoAspect > viewAspect) {
                outW = maxW;
                outH = Math.max(1, Math.round(maxW / videoAspect));
            } else {
                outH = maxH;
                outW = Math.max(1, Math.round(maxH * videoAspect));
            }
        }
        setMeasuredDimension(outW, outH);
    }
}
