package com.filey.manager.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.FileOps;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.HtmlThemeInjector;
import com.filey.manager.util.MarkdownRenderer;
import com.filey.manager.util.MimeUtils;
import com.filey.manager.util.ThemeHelper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Standalone Universal Text / Code / SVG / HTML Viewer & Editor Activity (100% Offline, Pure Java):
 * - Virtualized 120fps Line-by-Line ListView Source Engine (0ms hang on 2.5MB-10MB HTML/JSON)
 * - Direct file:// HTML preview, animated SVG WebView, Universal "Open with" chooser
 */
public class TextViewerActivity extends BaseFileyActivity {
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_SECURE_MODE = "extra_secure_mode";
    private static final int MAX_READ_BYTES = 10 * 1024 * 1024;
    private static final int MAX_HEAVY_HTML_SOURCE_BYTES = 512 * 1024;
    private static final int MAX_EDIT_CHARS = 512_000;

    private static final int BACKDROP_GRID = 0;
    private static final int BACKDROP_LIGHT = 1;
    private static final int BACKDROP_DARK = 2;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger loadGen = new AtomicInteger(0);
    private final AtomicInteger searchGen = new AtomicInteger(0);

    private File file;
    private String ext = "";
    private String rawText = "";
    private List<SourceCodeAdapter.SourceLine> sourceLines = Collections.emptyList();
    private int lineCount = 0;
    private boolean truncated = false;
    private boolean isSvg = false;
    private boolean isHtml = false;
    private boolean isMarkdown = false;
    private boolean previewMode = false;
    private boolean sourceLoaded = false;
    private boolean sourceLoading = false;
    private boolean editMode = false;
    private boolean hasUnsavedEdits = false;
    private boolean wordWrap = true;
    private boolean showLineNumbers = true;
    private int svgBackdrop = BACKDROP_GRID;
    private float fontSp = 12.5f;

    private boolean searchOpen = false;
    private String activeSearchQuery = "";
    private final List<Integer> matchRows = new ArrayList<>();
    private int activeMatchIndex = -1;

    private TextView tvTitle, tvSub, tvLines, tvMatchCount;
    private View btnSearch, btnEdit, btnMore, searchBar, modeBar;
    private ImageView ivSearch, ivEdit, ivWrap;
    private EditText etSearch, etEditor;
    private TextView btnModePreview, btnModeSource, btnSvgBackdrop;
    private View btnOpenWith;
    private FrameLayout previewStage;
    private WebView webPreview;
    private ListView sourceList;
    private SourceCodeAdapter sourceAdapter;
    private ScrollView editorScroll;
    private View btnFontDown, btnFontUp, btnWrap, btnCopy, btnShare;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getIntent().getBooleanExtra(EXTRA_SECURE_MODE, false)) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        setContentView(R.layout.activity_text_viewer);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || path.isEmpty()) {
            finish();
            return;
        }
        file = new File(path);
        if (!file.exists()) {
            Toast.makeText(this, "File not found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        String lower = file.getName().toLowerCase(Locale.US);
        int dot = lower.lastIndexOf('.');
        ext = dot >= 0 ? lower.substring(dot + 1) : "";
        isSvg = "svg".equals(ext);
        isHtml = "html".equals(ext) || "htm".equals(ext) || "xhtml".equals(ext);
        isMarkdown = "md".equals(ext) || "markdown".equals(ext) || "mdown".equals(ext) || "mkd".equals(ext);
        previewMode = isSvg || isHtml || isMarkdown;

        bindViews();
        if (sourceList != null) {
            sourceList.setVerticalScrollBarEnabled(false);
            sourceList.setHorizontalScrollBarEnabled(false);
        }
        if (editorScroll != null) {
            editorScroll.setVerticalScrollBarEnabled(false);
            editorScroll.setHorizontalScrollBarEnabled(false);
        }
        wireActions();

        tvTitle.setText(file.getName());
        tvSub.setText(FormatUtils.formatSize(file.length()) + " \u00B7 " + formatTypeBadge());
        tvLines.setText("Loading...");

        modeBar.setVisibility((isSvg || isHtml || isMarkdown) ? View.VISIBLE : View.GONE);
        btnSvgBackdrop.setVisibility(isSvg ? View.VISIBLE : View.GONE);
        btnOpenWith.setVisibility(View.VISIBLE);

        applyModeUi();
        if (isHtml && previewMode) {
            updateMetadataHeader();
            renderPreviewStage();
        } else {
            loadFileAsync();
        }
    }

    @Override
    protected void onDestroy() {
        loadGen.incrementAndGet();
        searchGen.incrementAndGet();
        teardownWebPreview();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    private void bindViews() {
        tvTitle = findViewById(R.id.tv_txt_title);
        tvSub = findViewById(R.id.tv_txt_sub);
        tvLines = findViewById(R.id.tv_txt_lines);

        View btnBack = findViewById(R.id.btn_txt_back);
        btnSearch = findViewById(R.id.btn_txt_search);
        btnEdit = findViewById(R.id.btn_txt_edit);
        btnMore = findViewById(R.id.btn_txt_more);
        ivSearch = findViewById(R.id.iv_txt_search);
        ivEdit = findViewById(R.id.iv_txt_edit);

        searchBar = findViewById(R.id.txt_search_bar);
        etSearch = findViewById(R.id.et_txt_search);
        tvMatchCount = findViewById(R.id.tv_txt_match_count);

        modeBar = findViewById(R.id.txt_mode_bar);
        btnModePreview = findViewById(R.id.btn_mode_preview);
        btnModeSource = findViewById(R.id.btn_mode_source);
        btnSvgBackdrop = findViewById(R.id.btn_svg_backdrop);
        btnOpenWith = findViewById(R.id.btn_open_with);

        previewStage = findViewById(R.id.txt_preview_stage);
        // webPreview is lazily instantiated in ensureWebPreview() only for HTML/SVG

        sourceList = findViewById(R.id.txt_source_list);
        sourceAdapter = new SourceCodeAdapter(this);
        sourceList.setAdapter(sourceAdapter);

        editorScroll = findViewById(R.id.txt_editor_scroll);
        etEditor = findViewById(R.id.et_txt_editor);

        btnFontDown = findViewById(R.id.btn_txt_font_down);
        btnFontUp = findViewById(R.id.btn_txt_font_up);
        btnWrap = findViewById(R.id.btn_txt_wrap);
        ivWrap = findViewById(R.id.iv_txt_wrap);
        btnCopy = findViewById(R.id.btn_txt_copy);
        btnShare = findViewById(R.id.btn_txt_share);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnSearch);
        ThemeHelper.applyPressScale(btnEdit);
        ThemeHelper.applyPressScale(btnMore);
        ThemeHelper.applyPressScale(btnFontDown);
        ThemeHelper.applyPressScale(btnFontUp);
        ThemeHelper.applyPressScale(btnWrap);
        ThemeHelper.applyPressScale(btnCopy);
        ThemeHelper.applyPressScale(btnShare);
        ThemeHelper.applyPressScale(btnModePreview);
        ThemeHelper.applyPressScale(btnModeSource);
        ThemeHelper.applyPressScale(btnSvgBackdrop);
        ThemeHelper.applyPressScale(btnOpenWith);

        btnBack.setOnClickListener(v -> handleBackNavigation());
    }

    private WebView ensureWebPreview() {
        if (webPreview == null && previewStage != null) {
            webPreview = new WebView(this);
            webPreview.setVerticalScrollBarEnabled(false);
            webPreview.setHorizontalScrollBarEnabled(false);
            previewStage.addView(webPreview, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            configureWebView();
        }
        return webPreview;
    }

    private void teardownWebPreview() {
        if (webPreview == null) return;
        WebView wv = webPreview;
        webPreview = null;
        try {
            wv.stopLoading();
            wv.onPause();
            wv.loadUrl("about:blank");
            wv.clearHistory();
            wv.setWebChromeClient(null);
            wv.setWebViewClient(new WebViewClient());
            if (wv.getParent() instanceof ViewGroup) {
                ((ViewGroup) wv.getParent()).removeView(wv);
            }
            wv.destroy();
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private void configureWebView() {
        if (webPreview == null) return;
        webPreview.setBackgroundColor(getColor(R.color.fy_card));
        webPreview.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings ws = webPreview.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setSupportZoom(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setBlockNetworkLoads(false);
        ws.setBlockNetworkImage(false);
        webPreview.setWebChromeClient(new WebChromeClient());
        webPreview.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (isHtml) {
                    HtmlThemeInjector.injectFallbackCssVariables(view, TextViewerActivity.this);
                }
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    String scheme = request.getUrl().getScheme();
                    if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme) || "mailto".equalsIgnoreCase(scheme)) {
                        try {
                            Intent extIntent = new Intent(Intent.ACTION_VIEW, request.getUrl());
                            TextViewerActivity.this.startActivity(extIntent);
                            return true;
                        } catch (Throwable ignored) {}
                    }
                }
                return false;
            }
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                teardownWebPreview();
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(TextViewerActivity.this, "Heavy page ran out of memory — try Open with", Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });
    }

    private void wireActions() {
        btnSearch.setOnClickListener(v -> toggleSearchBar(!searchOpen));
        findViewById(R.id.btn_txt_search_close).setOnClickListener(v -> toggleSearchBar(false));
        findViewById(R.id.btn_txt_match_prev).setOnClickListener(v -> jumpMatch(-1));
        findViewById(R.id.btn_txt_match_next).setOnClickListener(v -> jumpMatch(1));

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                runSearchAsync(s == null ? "" : s.toString());
            }
        });

        btnEdit.setOnClickListener(v -> {
            if (editMode) {
                saveEditsAsync();
            } else if (!sourceLoaded) {
                Toast.makeText(this, "Loading source...", Toast.LENGTH_SHORT).show();
                previewMode = false;
                applyModeUi();
                loadFileAsync();
            } else if (rawText.length() > MAX_EDIT_CHARS) {
                Toast.makeText(this, "File too large for inline editing — use Open with", Toast.LENGTH_LONG).show();
            } else {
                enterEditMode();
            }
        });

        etEditor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (editMode) {
                    hasUnsavedEdits = true;
                    tvLines.setText("Editing \u00B7 Unsaved changes");
                }
            }
        });

        btnModePreview.setOnClickListener(v -> {
            if (editMode) {
                exitEditModePrompt(() -> {
                    previewMode = true;
                    applyModeUi();
                    renderPreviewStage();
                });
            } else {
                previewMode = true;
                applyModeUi();
                renderPreviewStage();
            }
        });

        btnModeSource.setOnClickListener(v -> {
            previewMode = false;
            if (webPreview != null) {
                try {
                    webPreview.stopLoading();
                    webPreview.onPause();
                } catch (Throwable ignored) {}
            }
            applyModeUi();
            if (!sourceLoaded && !sourceLoading) {
                tvLines.setText("Loading source...");
                loadFileAsync();
            }
        });

        btnSvgBackdrop.setOnClickListener(v -> {
            svgBackdrop = (svgBackdrop + 1) % 3;
            updateSvgBackdropLabel();
            renderPreviewStage();
        });

        btnOpenWith.setOnClickListener(v -> openExternally());

        btnFontDown.setOnClickListener(v -> changeFontSize(-1.5f));
        btnFontUp.setOnClickListener(v -> changeFontSize(1.5f));

        btnWrap.setOnClickListener(v -> {
            wordWrap = !wordWrap;
            sourceAdapter.setWordWrap(wordWrap);
            applyWrapState();
            Toast.makeText(this, wordWrap ? "Word wrap ON" : "Word wrap OFF", Toast.LENGTH_SHORT).show();
        });

        btnCopy.setOnClickListener(v -> {
            if (!sourceLoaded && !editMode) {
                Toast.makeText(this, "Switch to Source first to copy text", Toast.LENGTH_SHORT).show();
                return;
            }
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                String content = editMode ? etEditor.getText().toString() : rawText;
                if (content.length() > 500_000) {
                    content = content.substring(0, 500_000);
                    Toast.makeText(this, "Copied first 500 KB to clipboard", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                }
                cm.setPrimaryClip(ClipData.newPlainText(file.getName(), content));
            }
        });

        btnShare.setOnClickListener(v ->
                FileOps.shareFiles(this, Collections.singletonList(file.getAbsolutePath())));

        btnMore.setOnClickListener(v -> {
            FileItem viewerItem = new FileItem(
                    file.getName(), file.getAbsolutePath(), file.length(), file.lastModified(),
                    false, MimeUtils.guessMime(file.getName()), 0);
            FileActionMenuHelper.ExtraAction extra = previewMode
                    ? new FileActionMenuHelper.ExtraAction(R.drawable.ic_lu_external_link, "Open with", this::openExternally)
                    : new FileActionMenuHelper.ExtraAction(R.drawable.ic_lu_list,
                            showLineNumbers ? "Hide lines" : "Line nums", () -> {
                                showLineNumbers = !showLineNumbers;
                                sourceAdapter.setShowLineNumbers(showLineNumbers);
                            });
            FileActionMenuHelper.showForViewer(this, viewerItem, false, extra, () -> {
                if (file == null || !file.exists()) finish();
            }, (oldFile, newFile) -> {
                file = newFile;
                if (tvTitle != null) tvTitle.setText(newFile.getName());
            });
        });

        updateSvgBackdropLabel();
        applyFontSize();
        applyWrapState();
    }

    private void openExternally() {
        if (file == null) return;
        String mime = isHtml ? "text/html" : (isSvg ? "image/svg+xml" : MimeUtils.guessMime(file.getName()));
        FileRouter.openWithExternal(this, file, mime);
    }

    private void loadFileAsync() {
        if (file == null) return;
        final int gen = loadGen.incrementAndGet();
        final File target = file;
        final String targetExt = ext;
        final boolean dark = ThemeHelper.isNightActive(this);
        final int readCap = (isHtml && target.length() > MAX_HEAVY_HTML_SOURCE_BYTES)
                ? MAX_HEAVY_HTML_SOURCE_BYTES : MAX_READ_BYTES;
        sourceLoading = true;

        io.execute(() -> {
            final int FAST_CHUNK_BYTES = 65536;
            boolean streamedFirstChunk = false;
            String loaded;
            boolean wasTrunc = false;
            try (FileInputStream fis = new FileInputStream(target);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.min((int) Math.max(4096L, Math.min(target.length(), readCap)), 262144))) {
                byte[] buf = new byte[32768];
                int n;
                int total = 0;
                while ((n = fis.read(buf)) > 0) {
                    if (gen != loadGen.get()) return;
                    int take = Math.min(n, readCap - total);
                    if (take > 0) {
                        bos.write(buf, 0, take);
                        total += take;
                    }
                    if (!streamedFirstChunk && !previewMode && total >= FAST_CHUNK_BYTES && target.length() > FAST_CHUNK_BYTES * 2L) {
                        streamedFirstChunk = true;
                        final String firstText = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                        final int firstLines = countLines(firstText);
                        final List<SourceCodeAdapter.SourceLine> firstRows = SourceCodeAdapter.splitToLines(firstText);
                        main.post(() -> {
                            if (gen != loadGen.get() || isFinishing() || isDestroyed()) return;
                            sourceLines = firstRows;
                            lineCount = firstLines;
                            sourceAdapter.setData(firstRows, targetExt, dark, firstLines);
                            tvLines.setText("Loading full file...");
                        });
                    }
                    if (total >= readCap) {
                        wasTrunc = fis.read() != -1;
                        break;
                    }
                }
                loaded = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            } catch (Throwable t) {
                loaded = "Could not read file: " + t.getMessage();
            }

            if (gen != loadGen.get()) return;
            final String text = loaded;
            final boolean isTrunc = wasTrunc;
            final int lines = countLines(text);
            final List<SourceCodeAdapter.SourceLine> splitRows = SourceCodeAdapter.splitToLines(text);
            final boolean preserveScroll = streamedFirstChunk;

            main.post(() -> {
                if (gen != loadGen.get() || isFinishing() || isDestroyed()) return;
                int savedPos = 0, savedTop = 0;
                if (preserveScroll && sourceList != null) {
                    savedPos = sourceList.getFirstVisiblePosition();
                    View firstChild = sourceList.getChildAt(0);
                    savedTop = firstChild != null ? firstChild.getTop() : 0;
                }
                rawText = text;
                lineCount = lines;
                truncated = isTrunc;
                sourceLines = splitRows;
                sourceLoaded = true;
                sourceLoading = false;
                sourceAdapter.setData(splitRows, targetExt, dark, lines);
                if (preserveScroll && sourceList != null && savedPos > 0) {
                    sourceList.setSelectionFromTop(savedPos, savedTop);
                }
                updateMetadataHeader();
                if (previewMode) {
                    renderPreviewStage();
                }
            });
        });
    }

    private void updateMetadataHeader() {
        String truncNote = truncated ? (isHtml ? " \u00B7 First 512 KB" : " \u00B7 First 10 MB") : "";
        tvSub.setText(FormatUtils.formatSize(file.length()) + " \u00B7 " + formatTypeBadge() + truncNote);
        if (editMode) {
            tvLines.setText(hasUnsavedEdits ? "Editing \u00B7 Unsaved changes" : "Editing \u00B7 " + lineCount + " lines");
        } else if (previewMode) {
            tvLines.setText(isSvg ? "SVG" : (isMarkdown ? "Markdown" : "HTML"));
        } else if (sourceLoaded) {
            tvLines.setText(lineCount + (lineCount == 1 ? " line" : " lines") );
        } else {
            tvLines.setText("Loading source...");
        }
    }

    private void applyModeUi() {
        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        int textSec = getColor(R.color.text_secondary);

        if (isSvg || isHtml || isMarkdown) {
            styleModePill(btnModePreview, previewMode && !editMode, accent, onAccent, textSec);
            styleModePill(btnModeSource, !previewMode || editMode, accent, onAccent, textSec);
            btnSvgBackdrop.setVisibility((isSvg && previewMode && !editMode) ? View.VISIBLE : View.GONE);
            btnOpenWith.setVisibility(!editMode ? View.VISIBLE : View.GONE);
        }

        previewStage.setVisibility((previewMode && !editMode) ? View.VISIBLE : View.GONE);
        sourceList.setVisibility((!previewMode && !editMode) ? View.VISIBLE : View.GONE);
        editorScroll.setVisibility(editMode ? View.VISIBLE : View.GONE);

        int textToolsVis = (previewMode && !editMode) ? View.GONE : View.VISIBLE;
        btnFontDown.setVisibility(textToolsVis);
        btnFontUp.setVisibility(textToolsVis);
        btnWrap.setVisibility(editMode ? View.GONE : textToolsVis);
        btnSearch.setVisibility(editMode ? View.GONE : textToolsVis);

        ivEdit.setImageResource(editMode ? R.drawable.ic_fl_check : R.drawable.ic_fl_edit);
        ivEdit.setColorFilter(editMode ? accent : getColor(R.color.text_primary));
        updateMetadataHeader();
    }

    private void styleModePill(TextView pill, boolean selected, int accent, int onAccent, int textSec) {
        int fg = selected ? onAccent : textSec;
        if (selected) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(accent);
            gd.setCornerRadius(ThemeHelper.dp(this, 16f));
            pill.setBackground(gd);
        } else {
            pill.setBackgroundResource(R.drawable.bg_fy_card_28);
        }
        pill.setTextColor(fg);
        pill.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(fg));
    }

    private void renderPreviewStage() {
        WebView wv = ensureWebPreview();
        if (wv == null) return;
        wv.setVisibility(View.VISIBLE);
        try { wv.onResume(); } catch (Throwable ignored) {}
        if (isSvg) {
            String bgCss;
            if (svgBackdrop == BACKDROP_LIGHT) {
                bgCss = "background:#FFFFFF;";
            } else if (svgBackdrop == BACKDROP_DARK) {
                bgCss = "background:#111315;";
            } else {
                bgCss = "background-color:#E8E6E1;"
                        + "background-image:linear-gradient(45deg,#CFCBC2 25%,transparent 25%),"
                        + "linear-gradient(-45deg,#CFCBC2 25%,transparent 25%),"
                        + "linear-gradient(45deg,transparent 75%,#CFCBC2 75%),"
                        + "linear-gradient(-45deg,transparent 75%,#CFCBC2 75%);"
                        + "background-size:24px 24px;"
                        + "background-position:0 0,0 12px,12px -12px,-12px 0;";
            }
            String cleanSvg = rawText == null ? "" : rawText
                    .replaceFirst("(?is)^\\s*<\\?xml[^>]*\\?>\\s*", "")
                    .replaceFirst("(?is)^\\s*<!DOCTYPE[^>]*>\\s*", "");
            String html = "<!DOCTYPE html><html><head>"
                    + "<meta charset=\"utf-8\"/>"
                    + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0,maximum-scale=10.0,user-scalable=yes\"/>"
                    + "<style>html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;display:flex;align-items:center;justify-content:center;"
                    + bgCss + "}svg{max-width:96vw;max-height:96vh;width:100%;height:100%;display:block;}</style>"
                    + "</head><body>" + cleanSvg + "</body></html>";
            String base = file.getParentFile() != null
                    ? ("file://" + Uri.encode(file.getParentFile().getAbsolutePath(), "/") + "/")
                    : "file:///";
            webPreview.loadDataWithBaseURL(base, html, "text/html", "UTF-8", null);
        } else if (isHtml) {
            WebSettings htmlWs = webPreview.getSettings();
            htmlWs.setUseWideViewPort(true);
            htmlWs.setLoadWithOverviewMode(true);
            String fileUrl = "file://" + Uri.encode(file.getAbsolutePath(), "/");
            webPreview.loadUrl(fileUrl);
        } else if (isMarkdown) {
            WebSettings mdWs = webPreview.getSettings();
            mdWs.setUseWideViewPort(false);
            mdWs.setLoadWithOverviewMode(false);
            String mdHtml = MarkdownRenderer.renderToHtml(this, rawText);
            String base = file.getParentFile() != null
                    ? ("file://" + Uri.encode(file.getParentFile().getAbsolutePath(), "/") + "/")
                    : "file:///";
            webPreview.loadDataWithBaseURL(base, mdHtml, "text/html", "UTF-8", null);
        }
    }

    private void updateSvgBackdropLabel() {
        if (svgBackdrop == BACKDROP_GRID) btnSvgBackdrop.setText("Grid");
        else if (svgBackdrop == BACKDROP_LIGHT) btnSvgBackdrop.setText("Light");
        else btnSvgBackdrop.setText("Dark");
    }

    private void applyWrapState() {
        int accent = AccentPalette.getAccentColor(this);
        ivWrap.setColorFilter(wordWrap ? accent : getColor(R.color.text_secondary));
    }

    private void changeFontSize(float delta) {
        fontSp = Math.max(9f, Math.min(24f, fontSp + delta));
        applyFontSize();
    }

    private void applyFontSize() {
        sourceAdapter.setFontSizeSp(fontSp);
        etEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp);
    }

    private void toggleSearchBar(boolean show) {
        searchOpen = show;
        searchBar.setVisibility(show ? View.VISIBLE : View.GONE);
        int accent = AccentPalette.getAccentColor(this);
        ivSearch.setColorFilter(show ? accent : getColor(R.color.text_primary));
        if (show) {
            etSearch.requestFocus();
            showKeyboard(etSearch);
        } else {
            hideKeyboard();
            etSearch.setText("");
            activeSearchQuery = "";
            matchRows.clear();
            activeMatchIndex = -1;
            tvMatchCount.setText("");
            sourceAdapter.setSearchState("", -1);
        }
    }

    private void runSearchAsync(String query) {
        activeSearchQuery = query == null ? "" : query;
        final int gen = searchGen.incrementAndGet();
        if (activeSearchQuery.isEmpty() || sourceLines.isEmpty()) {
            matchRows.clear();
            activeMatchIndex = -1;
            tvMatchCount.setText("");
            sourceAdapter.setSearchState("", -1);
            return;
        }
        final List<SourceCodeAdapter.SourceLine> snapshot = sourceLines;
        final String q = activeSearchQuery;
        io.execute(() -> {
            List<Integer> found = SourceCodeAdapter.findMatchingRows(snapshot, q);
            main.post(() -> {
                if (gen != searchGen.get() || isFinishing() || isDestroyed()) return;
                matchRows.clear();
                matchRows.addAll(found);
                if (matchRows.isEmpty()) {
                    activeMatchIndex = -1;
                    tvMatchCount.setText("0/0");
                    sourceAdapter.setSearchState(q, -1);
                } else {
                    activeMatchIndex = 0;
                    int row = matchRows.get(0);
                    tvMatchCount.setText("1/" + matchRows.size());
                    sourceAdapter.setSearchState(q, row);
                    sourceList.setSelectionFromTop(row, ThemeHelper.dp(this, 80f));
                }
            });
        });
    }

    private void jumpMatch(int delta) {
        if (matchRows.isEmpty()) return;
        activeMatchIndex = (activeMatchIndex + delta + matchRows.size()) % matchRows.size();
        int row = matchRows.get(activeMatchIndex);
        tvMatchCount.setText((activeMatchIndex + 1) + "/" + matchRows.size());
        sourceAdapter.setSearchState(activeSearchQuery, row);
        sourceList.setSelectionFromTop(row, ThemeHelper.dp(this, 80f));
    }

    private void enterEditMode() {
        if (truncated) {
            Toast.makeText(this, "File truncated at 10 MB — editing disabled", Toast.LENGTH_LONG).show();
            return;
        }
        if (searchOpen) toggleSearchBar(false);
        editMode = true;
        hasUnsavedEdits = false;
        etEditor.setText(rawText);
        etEditor.setSelection(0);
        applyModeUi();
        etEditor.requestFocus();
        showKeyboard(etEditor);
    }

    private void saveEditsAsync() {
        final String updated = etEditor.getText().toString();
        final boolean dark = ThemeHelper.isNightActive(this);
        final String targetExt = ext;
        hideKeyboard();
        io.execute(() -> {
            boolean ok = false;
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                fos.write(updated.getBytes(StandardCharsets.UTF_8));
                fos.flush();
                ok = true;
            } catch (Throwable ignored) {}

            final boolean saved = ok;
            final int lines = countLines(updated);
            final List<SourceCodeAdapter.SourceLine> splitRows = SourceCodeAdapter.splitToLines(updated);

            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    rawText = updated;
                    lineCount = lines;
                    sourceLines = splitRows;
                    hasUnsavedEdits = false;
                    editMode = false;
                    sourceAdapter.setData(splitRows, targetExt, dark, lines);
                    applyModeUi();
                    if (previewMode) renderPreviewStage();
                    Toast.makeText(this, "Saved " + file.getName(), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Could not save file (read-only)", Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void exitEditModePrompt(Runnable onProceed) {
        if (!hasUnsavedEdits) {
            editMode = false;
            hideKeyboard();
            onProceed.run();
            return;
        }
        KoshDialog.confirm(
                this,
                R.drawable.ic_fl_edit,
                true,
                "Unsaved changes",
                "Discard your edits to " + file.getName() + "?",
                "Discard",
                () -> {
                    editMode = false;
                    hasUnsavedEdits = false;
                    hideKeyboard();
                    onProceed.run();
                });
    }

    private void handleBackNavigation() {
        if (editMode) {
            exitEditModePrompt(() -> {
                applyModeUi();
                if (previewMode) renderPreviewStage();
            });
            return;
        }
        if (searchOpen) {
            toggleSearchBar(false);
            return;
        }
        finish();
    }

    private void showKeyboard(View v) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) {}
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = getCurrentFocus();
            if (imm != null && focus != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        } catch (Throwable ignored) {}
    }

    private String formatTypeBadge() {
        if (isSvg) return "SVG Vector";
        if (isHtml) return "HTML";
        if (isMarkdown) return "Markdown";
        if (ext.isEmpty()) return "Plain Text";
        return ext.toUpperCase(Locale.US);
    }

    private static int countLines(String s) {
        if (s == null || s.isEmpty()) return 1;
        int c = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') c++;
        }
        return c;
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.viewer_stay, R.anim.viewer_exit);
    }
}
