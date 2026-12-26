package com.filey.manager.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.PermissionHelper;
import com.filey.manager.util.ThemeHelper;

public class PermissionActivity extends BaseFileyActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_permission);

        int accent = AccentPalette.getAccentColor(this);
        ThemeHelper.tintBadge(findViewById(R.id.perm_shield_badge), findViewById(R.id.iv_perm_shield), accent, this);

        TextView btnAllow = findViewById(R.id.btn_allow_storage);
        ThemeHelper.tintAccentPill(btnAllow, accent, this);
        btnAllow.setTextColor(AccentPalette.getOnAccentColor(this));
        ThemeHelper.applyPressScale(btnAllow);
        btnAllow.setOnClickListener(v -> PermissionHelper.requestFullStorageAccess(this));

        View btnExit = findViewById(R.id.btn_perm_exit);
        ThemeHelper.applyPressScale(btnExit);
        btnExit.setOnClickListener(v -> finishAffinity());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (PermissionHelper.hasFullStorageAccess(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (PermissionHelper.hasFullStorageAccess(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        }
    }
}
