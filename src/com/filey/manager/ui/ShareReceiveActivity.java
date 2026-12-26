package com.filey.manager.ui;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.widget.Toast;

import com.filey.manager.data.FileIndexDb;
import com.filey.manager.engine.FolderSizeCache;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Handles Android ACTION_SEND and ACTION_SEND_MULTIPLE intents so users can share
 * files from any app directly into Filey (Downloads/Shared).
 */
public class ShareReceiveActivity extends BaseFileyActivity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent == null) {
            finish();
            return;
        }

        List<Uri> uris = new ArrayList<>();
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) uris.addAll(list);
        }

        if (uris.isEmpty()) {
            Toast.makeText(this, "No files to save", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        Toast.makeText(this, "Saving " + uris.size() + (uris.size() == 1 ? " file..." : " files..."),
                Toast.LENGTH_SHORT).show();

        io.execute(() -> {
            File targetDir = new File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Shared");
            if (!targetDir.exists()) targetDir.mkdirs();

            int saved = 0;
            for (Uri uri : uris) {
                try {
                    String name = queryDisplayName(uri);
                    if (name == null || name.trim().isEmpty()) {
                        name = "shared_" + System.currentTimeMillis();
                    }
                    name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
                    File dest = uniqueFile(targetDir, name);
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) continue;
                        try (InputStream bin = new BufferedInputStream(in);
                             OutputStream out = new BufferedOutputStream(new FileOutputStream(dest))) {
                            byte[] buf = new byte[16384];
                            int n;
                            while ((n = bin.read(buf)) != -1) out.write(buf, 0, n);
                            out.flush();
                        }
                    }
                    FileIndexDb.get(this).upsertFileAsync(dest);
                    saved++;
                } catch (Throwable ignored) {}
            }
            FolderSizeCache.invalidatePath(targetDir.getAbsolutePath());

            final int count = saved;
            final String dirPath = targetDir.getAbsolutePath();
            main.post(() -> {
                if (count > 0) {
                    Toast.makeText(this,
                            "Saved " + count + (count == 1 ? " file" : " files") + " to Downloads/Shared",
                            Toast.LENGTH_LONG).show();
                    Intent open = new Intent(this, FolderActivity.class);
                    open.putExtra(FolderActivity.EXTRA_PATH, dirPath);
                    open.putExtra(FolderActivity.EXTRA_TITLE, "Shared");
                    startActivity(open);
                } else {
                    Toast.makeText(this, "Could not save shared file(s)", Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        });
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Throwable ignored) {}
        String seg = uri.getLastPathSegment();
        return seg != null ? new File(seg).getName() : null;
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File cand = new File(dir, base + " (" + i + ")" + ext);
            if (!cand.exists()) return cand;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
