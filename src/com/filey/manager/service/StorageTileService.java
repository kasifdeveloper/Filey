package com.filey.manager.service;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import com.filey.manager.ui.MainActivity;
import com.filey.manager.util.FormatUtils;
import java.io.File;

public class StorageTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile == null) return;
        try {
            File ext = Environment.getExternalStorageDirectory();
            StatFs stat = new StatFs(ext.getAbsolutePath());
            tile.setLabel(FormatUtils.formatSize(stat.getAvailableBytes()) + " free");
            tile.setState(Tile.STATE_ACTIVE);
            tile.updateTile();
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onClick() {
        super.onClick();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = PendingIntent.getActivity(
                    this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pi);
        } else {
            startActivityAndCollapse(i);
        }
    }
}
