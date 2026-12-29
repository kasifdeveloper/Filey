package com.filey.manager.ui;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.filey.manager.R;

/**
 * Standalone Trash Bin Activity delegating 100% to recycled TrashPaneController
 * for complete visual parity (grouped 28dp card, zero scroll lag, zero dual-shell drift).
 */
public class TrashActivity extends BaseFileyActivity {
    private TrashPaneController controller;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.fy_card));
        setContentView(root);
        root.setFitsSystemWindows(true);

        controller = new TrashPaneController(this, root, this::finish);
        root.addView(controller.getView(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        controller.onShow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (controller != null) controller.refreshActiveList();
    }

    @Override
    protected void onPause() {
        if (controller != null) controller.onHide();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (controller != null) {
            controller.handleBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (controller != null) controller.destroy();
        super.onDestroy();
    }
}
