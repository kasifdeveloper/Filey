package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Outline;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.LinearLayout;

import com.filey.manager.R;
import com.filey.manager.util.ThemeHelper;

/**
 * Hardware-clipped 24dp top-rounded nested content sheet (╭───────╮)
 * sitting cleanly beneath the seamless @color/fy_card status bar + top header.
 */
public class RoundedSheetContainer extends LinearLayout {

    public RoundedSheetContainer(Context context) {
        super(context);
        init(context);
    }

    public RoundedSheetContainer(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public RoundedSheetContainer(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setOrientation(VERTICAL);
        setBackgroundResource(R.drawable.bg_fy_body_sheet_24);
        final float radius = ThemeHelper.dp(context, 24f);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w > 0 && h > 0) {
                    outline.setRoundRect(0, 0, w, h + (int) Math.ceil(radius), radius);
                }
            }
        });
        setClipToOutline(true);
    }
}
