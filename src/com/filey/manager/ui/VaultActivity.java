package com.filey.manager.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.VaultStore;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.ui.view.VaultPatternView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Filey Safe Folder 3.0 Activity:
 * - Dual lock auth: 4/6-digit PIN + custom 3x3 tactile Pattern + Biometric (optional auto-prompt)
 * - Full-bleed Vault Browser: Grid/List toggle, Category filter chips, live Search, Sort
 * - Direct-tap FLAG_SECURE previews across ALL formats (Images swipe gallery, Video, Audio, PDF, Text, ZIP)
 * - Long-press Multi-Select: batch Move out of Safe folder, batch Delete forever, in-vault Rename
 */
public class VaultActivity extends BaseFileyActivity {
    private static final int MAX_PIN_DOTS = 6;
    private static final int AUTH_CHOOSER = 0;
    private static final int AUTH_PIN = 1;
    private static final int AUTH_PATTERN = 2;

    private static final int FILTER_ALL = 0;
    private static final int FILTER_IMAGES = 1;
    private static final int FILTER_VIDEOS = 2;
    private static final int FILTER_AUDIO = 3;
    private static final int FILTER_DOCS = 4;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbPool = Executors.newFixedThreadPool(2);
    private final ExecutorService cleanupIo = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    // Lock Views
    private View lockContainer, contentsContainer, pinDotsRow, badgeVaultShield;
    private View chooserPanel, pinPanel, patternPanel, btnBio, btnBioKey;
    private TextView tvLockTitle, tvLockSub, btnForgot, btnPinLenToggle;
    private VaultPatternView patternView;
    private final View[] dots = new View[MAX_PIN_DOTS];

    // Browser Views
    private View appBar, selectionBar, searchBar, emptyWrap, btnFabAdd;
    private TextView tvVaultSub, tvVaultEmpty, tvSelCount, btnSelAll;
    private ImageView ivViewToggle;
    private EditText etSearch;
    private LinearLayout filterChipsRow;
    private GridView gvVault;

    // Auth State
    private final StringBuilder pinBuffer = new StringBuilder();
    private String firstSetupSecret = null;
    private int authPanelMode = AUTH_PIN;
    private int prevAuthPanelMode = -1;
    private int lastRenderedPinLen = 0;
    private int activePinLen = 6;
    private boolean changingLock = false;
    private boolean verifyingAuth = false;
    private boolean unlocked = false;
    private boolean launchingPreview = false;
    private volatile boolean openingPreview = false;
    private VaultImageOverlay imageOverlay;
    private boolean autoBioTriggeredOnce = false;

    // Browser State
    private final List<VaultStore.VaultItem> allItems = new ArrayList<>();
    private final List<VaultStore.VaultItem> filteredItems = new ArrayList<>();
    private final Set<Long> selectedIds = new HashSet<>();
    private boolean selectionMode = false;
    private boolean listMode = false;
    private int activeFilter = FILTER_ALL;
    private int sortMode = 0;
    private String searchQuery = "";
    private VaultGridAdapter adapter;
    private final LruCache<Long, Bitmap> thumbMemCache = new LruCache<>(96);
    private final Set<Long> thumbInFlight = Collections.synchronizedSet(new HashSet<>());
    private final Set<Long> justDecodedThumbs = Collections.synchronizedSet(new HashSet<>());
    private volatile boolean vaultFlinging = false;
    private boolean fabHiddenByScroll = false;
    private int lastFirstVisibleItem = 0;

    private final Runnable lockoutTick = new Runnable() {
        @Override
        public void run() {
            int rem = VaultStore.get(VaultActivity.this).getLockoutRemainingSeconds();
            if (rem > 0) {
                tvLockSub.setText("Too many attempts · try again in " + rem + "s");
                if (patternView != null) patternView.setEnabled(false);
                main.postDelayed(this, 1000L);
            } else {
                if (patternView != null) patternView.setEnabled(true);
                refreshLockHeader();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyPrivacyShield();
        ThemeHelper.enableEdgeToEdge(this);
        setContentView(R.layout.activity_vault);
        View vaultWinRoot = findViewById(R.id.vault_window_root);
        if (vaultWinRoot instanceof ViewGroup) {
            final ViewGroup vwg = (ViewGroup) vaultWinRoot;
            vwg.setOnApplyWindowInsetsListener((v, insets) -> {
                for (int i = 0; i < vwg.getChildCount(); i++) {
                    vwg.getChildAt(i).dispatchApplyWindowInsets(insets);
                }
                return insets;
            });
        }
        View vaultContentHost = findViewById(R.id.vault_content_insets_host);
        if (vaultContentHost != null) {
            final int[] cached = new int[4];
            vaultContentHost.setOnApplyWindowInsetsListener((v, insets) -> {
                int l, t, r, b;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsetsIgnoringVisibility(
                            android.view.WindowInsets.Type.statusBars()
                            | android.view.WindowInsets.Type.navigationBars()
                            | android.view.WindowInsets.Type.displayCutout());
                    l = bars.left;
                    t = bars.top;
                    r = bars.right;
                    b = bars.bottom;
                } else {
                    l = insets.getSystemWindowInsetLeft();
                    t = insets.getSystemWindowInsetTop();
                    r = insets.getSystemWindowInsetRight();
                    b = insets.getSystemWindowInsetBottom();
                    if (t > 0) cached[1] = t; else t = cached[1];
                    if (b > 0) cached[3] = b; else b = cached[3];
                    if (l > 0) cached[0] = l; else l = cached[0];
                    if (r > 0) cached[2] = r; else r = cached[2];
                }
                if (v.getPaddingLeft() != l || v.getPaddingTop() != t
                        || v.getPaddingRight() != r || v.getPaddingBottom() != b) {
                    v.setPadding(l, t, r, b);
                }
                return insets;
            });
            vaultContentHost.requestApplyInsets();
        }
        ViewGroup vaultImgHost = findViewById(R.id.vault_image_overlay_host);
        if (vaultImgHost != null) {
            imageOverlay = new VaultImageOverlay(this, vaultImgHost);
        }

        // Lock UI bindings
        lockContainer = findViewById(R.id.vault_lock_container);
        contentsContainer = findViewById(R.id.vault_contents_container);
        chooserPanel = findViewById(R.id.vault_chooser_panel);
        pinPanel = findViewById(R.id.vault_pin_panel);
        patternPanel = findViewById(R.id.vault_pattern_panel);
        patternView = findViewById(R.id.vault_pattern_view);
        pinDotsRow = findViewById(R.id.vault_pin_dots);
        badgeVaultShield = findViewById(R.id.badge_vault_shield);
        tvLockTitle = findViewById(R.id.tv_vault_lock_title);
        tvLockSub = findViewById(R.id.tv_vault_lock_sub);
        btnForgot = findViewById(R.id.btn_vault_forgot);
        btnPinLenToggle = findViewById(R.id.btn_vault_pin_len_toggle);
        btnBio = findViewById(R.id.btn_vault_biometric);
        btnBioKey = findViewById(R.id.btn_vault_biometric_key);

        // Browser UI bindings
        appBar = findViewById(R.id.vault_appbar);
        selectionBar = findViewById(R.id.vault_selection_bar);
        searchBar = findViewById(R.id.vault_search_bar);
        emptyWrap = findViewById(R.id.vault_empty_wrap);
        btnFabAdd = findViewById(R.id.btn_vault_fab_add);
        tvVaultSub = findViewById(R.id.tv_vault_sub);
        tvVaultEmpty = findViewById(R.id.tv_vault_empty);
        tvSelCount = findViewById(R.id.tv_vault_sel_count);
        btnSelAll = findViewById(R.id.btn_vault_sel_all);
        ivViewToggle = findViewById(R.id.iv_vault_view_toggle);
        etSearch = findViewById(R.id.et_vault_search);
        filterChipsRow = findViewById(R.id.vault_filter_chips);
        gvVault = findViewById(R.id.gv_vault_items);

        int accent = AccentPalette.getAccentColor(this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_vault_shield),
                (ImageView) findViewById(R.id.iv_vault_shield), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_choose_pin),
                (ImageView) findViewById(R.id.iv_choose_pin), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_choose_pattern),
                (ImageView) findViewById(R.id.iv_choose_pattern), accent, this);
        ((ImageView) findViewById(R.id.iv_vault_bio_icon)).setColorFilter(accent);
        ((ImageView) findViewById(R.id.iv_vault_bio_key)).setColorFilter(accent);
        ThemeHelper.tintBadge(findViewById(R.id.btn_vault_lock_now),
                (ImageView) findViewById(R.id.iv_vault_lock_now), accent, this);
        ((ImageView) findViewById(R.id.iv_vault_sel_restore)).setColorFilter(accent);
        ThemeHelper.tintAccentPill(btnFabAdd, accent, this);
        ((ImageView) findViewById(R.id.iv_vault_fab_add)).setColorFilter(accent);
        ((TextView) findViewById(R.id.tv_vault_fab_add)).setTextColor(accent);

        if (patternView != null) {
            patternView.setColors(accent, getColor(R.color.kosh_brick), getColor(R.color.divider_strong));
            patternView.setOnPatternListener(new VaultPatternView.OnPatternListener() {
                @Override public void onPatternStart() {}
                @Override public void onPatternComplete(String patternSeq) {
                    handlePatternEntered(patternSeq);
                }
            });
        }

        dots[0] = findViewById(R.id.dot_1);
        dots[1] = findViewById(R.id.dot_2);
        dots[2] = findViewById(R.id.dot_3);
        dots[3] = findViewById(R.id.dot_4);
        dots[4] = findViewById(R.id.dot_5);
        dots[5] = findViewById(R.id.dot_6);

        View btnLockBack = findViewById(R.id.btn_vault_lock_back);
        View btnBack = findViewById(R.id.btn_vault_back);
        View btnLockNow = findViewById(R.id.btn_vault_lock_now);
        View btnSearch = findViewById(R.id.btn_vault_search);
        View btnViewToggle = findViewById(R.id.btn_vault_view_toggle);
        View btnMore = findViewById(R.id.btn_vault_more);
        ThemeHelper.applyPressScale(btnLockBack);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnLockNow);
        ThemeHelper.applyPressScale(btnFabAdd);
        btnLockBack.setOnClickListener(v -> handleLockBack());
        btnBack.setOnClickListener(v -> finish());
        btnLockNow.setOnClickListener(v -> lockNow(true));
        btnForgot.setOnClickListener(v -> confirmResetSafeFolder());

        // Lock Chooser cards
        View cardChoosePin = findViewById(R.id.card_choose_pin);
        View cardChoosePattern = findViewById(R.id.card_choose_pattern);
        ThemeHelper.applyPressScale(cardChoosePin);
        ThemeHelper.applyPressScale(cardChoosePattern);
        cardChoosePin.setOnClickListener(v -> {
            firstSetupSecret = null;
            pinBuffer.setLength(0);
            activePinLen = 6;
            authPanelMode = AUTH_PIN;
            refreshLockHeader();
            renderDots();
        });
        cardChoosePattern.setOnClickListener(v -> {
            firstSetupSecret = null;
            if (patternView != null) patternView.clearPattern();
            authPanelMode = AUTH_PATTERN;
            refreshLockHeader();
        });

        btnPinLenToggle.setOnClickListener(v -> {
            if (firstSetupSecret != null) return;
            activePinLen = (activePinLen == 6) ? 4 : 6;
            pinBuffer.setLength(0);
            refreshLockHeader();
            renderDots();
        });

        int[] keyIds = {
                R.id.key_0, R.id.key_1, R.id.key_2, R.id.key_3, R.id.key_4,
                R.id.key_5, R.id.key_6, R.id.key_7, R.id.key_8, R.id.key_9
        };
        for (int i = 0; i < keyIds.length; i++) {
            final int digit = i;
            View key = findViewById(keyIds[i]);
            ThemeHelper.applyPressScale(key);
            key.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                onDigitPressed(digit);
            });
        }
        View keyBack = findViewById(R.id.key_back);
        ThemeHelper.applyPressScale(keyBack);
        keyBack.setOnClickListener(v -> {
            if (verifyingAuth) return;
            if (pinBuffer.length() > 0) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                pinBuffer.deleteCharAt(pinBuffer.length() - 1);
                renderDots();
            }
        });

        ThemeHelper.applyPressScale(btnBio);
        btnBio.setOnClickListener(v -> triggerBiometric());
        if (btnBioKey != null) {
            ThemeHelper.applyPressScale(btnBioKey);
            btnBioKey.setOnClickListener(v -> triggerBiometric());
        }

        // Browser toolbar wiring
        listMode = AppPrefs.isVaultListMode(this);
        sortMode = AppPrefs.getVaultSortMode(this);
        applyGridOrListMode();

        btnSearch.setOnClickListener(v -> {
            if (searchBar.getVisibility() == View.VISIBLE) {
                closeSearchBar();
            } else {
                MotionSpec.slideInFromTop(searchBar, 14f, MotionSpec.DUR_SHORT);
                etSearch.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
            }
        });
        findViewById(R.id.btn_vault_search_clear).setOnClickListener(v -> {
            if (etSearch.getText().length() > 0) {
                etSearch.setText("");
            } else {
                closeSearchBar();
            }
        });
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                    searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.US);
                applyFilterAndSort();
            }
        });

        btnViewToggle.setOnClickListener(v -> {
            listMode = !listMode;
            AppPrefs.setVaultListMode(this, listMode);
            applyGridOrListMode();
            if (!MotionSpec.isReducedMotion(this)) {
                if (ivViewToggle != null) {
                    ivViewToggle.animate().cancel();
                    ivViewToggle.setScaleX(0.78f);
                    ivViewToggle.setScaleY(0.78f);
                    ivViewToggle.animate().scaleX(1f).scaleY(1f)
                            .setDuration(MotionSpec.DUR_SHORT)
                            .setInterpolator(MotionSpec.SPRING_SNAPPY).start();
                }
                if (gvVault != null && gvVault.getVisibility() == View.VISIBLE) {
                    gvVault.animate().cancel();
                    gvVault.setAlpha(0.45f);
                    gvVault.animate().alpha(1f)
                            .setDuration(180L)
                            .setInterpolator(MotionSpec.EMPHASIZED_DECEL).start();
                }
            }
        });

        btnMore.setOnClickListener(v -> {
            showVaultMenu();
        });

        // Multi-Select bar wiring
        findViewById(R.id.btn_vault_sel_close).setOnClickListener(v -> exitSelectionMode());
        btnSelAll.setOnClickListener(v -> {
            if (selectedIds.size() == filteredItems.size() && !filteredItems.isEmpty()) {
                selectedIds.clear();
            } else {
                selectedIds.clear();
                for (VaultStore.VaultItem it : filteredItems) selectedIds.add(it.id);
            }
            updateSelectionHeader();
            if (adapter != null) adapter.notifyDataSetChanged();
        });
        findViewById(R.id.btn_vault_sel_restore).setOnClickListener(v -> {
            List<VaultStore.VaultItem> chosen = getSelectedVaultItems();
            if (!chosen.isEmpty()) unlockVaultItems(chosen);
        });
        findViewById(R.id.btn_vault_sel_delete).setOnClickListener(v -> {
            List<VaultStore.VaultItem> chosen = getSelectedVaultItems();
            if (!chosen.isEmpty()) confirmDeleteVaultItems(chosen);
        });

        btnFabAdd.setOnClickListener(v -> {
            launchingPreview = true;
            Intent intent = new Intent(this, FolderActivity.class);
            intent.putExtra(FolderActivity.EXTRA_PATH, Environment.getExternalStorageDirectory().getAbsolutePath());
            intent.putExtra(FolderActivity.EXTRA_TITLE, "Add to Safe folder");
            startActivity(intent);
            Toast.makeText(this, "Select files and choose Move to Safe folder", Toast.LENGTH_LONG).show();
        });

        buildFilterChips();

        adapter = new VaultGridAdapter();
        gvVault.setAdapter(adapter);
        gvVault.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                boolean wasFling = vaultFlinging;
                vaultFlinging = (scrollState == SCROLL_STATE_FLING);
                if (wasFling && !vaultFlinging && adapter != null) {
                    adapter.notifyDataSetChanged();
                }
            }
            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (!unlocked || selectionMode || btnFabAdd == null || btnFabAdd.getVisibility() != View.VISIBLE) return;
                if (firstVisibleItem > lastFirstVisibleItem && firstVisibleItem >= 2 && !fabHiddenByScroll) {
                    fabHiddenByScroll = true;
                    float dy = ThemeHelper.dp(VaultActivity.this, 84f);
                    btnFabAdd.animate().cancel();
                    btnFabAdd.animate().translationY(dy).alpha(0f)
                            .setDuration(170L)
                            .setInterpolator(MotionSpec.EMPHASIZED_ACCEL).start();
                } else if ((firstVisibleItem < lastFirstVisibleItem || firstVisibleItem == 0) && fabHiddenByScroll) {
                    fabHiddenByScroll = false;
                    btnFabAdd.animate().cancel();
                    btnFabAdd.animate().translationY(0f).alpha(1f)
                            .setDuration(MotionSpec.DUR_SHORT)
                            .setInterpolator(MotionSpec.EMPHASIZED_DECEL).start();
                }
                lastFirstVisibleItem = firstVisibleItem;
            }
        });

        // Direct tap = Instant FLAG_SECURE Preview (or toggle in Selection Mode)
        gvVault.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= filteredItems.size()) return;
            VaultStore.VaultItem item = filteredItems.get(pos);
            if (selectionMode) {
                toggleSelection(item.id);
            } else {
                previewVaultItem(item);
            }
        });

        // Long-press = Multi-Select Mode
        gvVault.setOnItemLongClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= filteredItems.size()) return true;
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            VaultStore.VaultItem item = filteredItems.get(pos);
            if (!selectionMode) {
                selectionMode = true;
                selectedIds.clear();
            }
            toggleSelection(item.id);
            return true;
        });

        syncInitialAuthPanel();
        refreshLockHeader();
        renderDots();

        // Optional Auto-Biometric Prompt on open
        VaultStore store = VaultStore.get(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && store.hasLock()
                && AppPrefs.isVaultBiometricEnabled(this)
                && AppPrefs.isVaultBiometricAutoPrompt(this)
                && store.getLockoutRemainingSeconds() == 0
                && !autoBioTriggeredOnce) {
            autoBioTriggeredOnce = true;
            main.postDelayed(this::triggerBiometric, 180L);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (unlocked && selectionMode) {
            exitSelectionMode();
            return;
        }
        if (imageOverlay != null && imageOverlay.isShowing()) {
            imageOverlay.close();
            return;
        }
        if (unlocked && searchBar.getVisibility() == View.VISIBLE) {
            closeSearchBar();
            return;
        }
        if (!unlocked || changingLock) {
            handleLockBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void finish() {
        super.finish();
        if (!MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(R.anim.viewer_stay, R.anim.vault_exit);
        }
    }

    private void closeSearchBar() {
        etSearch.setText("");
        searchQuery = "";
        MotionSpec.slideOutToTop(searchBar, 12f, 160L);
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
        applyFilterAndSort();
    }

    private void applyGridOrListMode() {
        if (gvVault == null) return;
        int padH = ThemeHelper.dp(this, 16f);
        int padTop = ThemeHelper.dp(this, 4f);
        int padBot = ThemeHelper.dp(this, 84f);
        if (listMode) {
            gvVault.setNumColumns(1);
            gvVault.setHorizontalSpacing(0);
            gvVault.setVerticalSpacing(ThemeHelper.dp(this, 6f));
            ivViewToggle.setImageResource(R.drawable.ic_kosh_grid);
        } else {
            gvVault.setNumColumns(3);
            gvVault.setHorizontalSpacing(ThemeHelper.dp(this, 8f));
            gvVault.setVerticalSpacing(ThemeHelper.dp(this, 8f));
            ivViewToggle.setImageResource(R.drawable.ic_kosh_list);
        }
        gvVault.setPadding(padH, padTop, padH, padBot);
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void buildFilterChips() {
        filterChipsRow.removeAllViews();
        String[] labels = { "All", "Images", "Videos", "Audio", "Docs" };
        int accent = AccentPalette.getAccentColor(this);
        int cardBg = getColor(R.color.bg_card);
        int surfaceRim = getColor(R.color.surface_rim);
        int textSec = getColor(R.color.text_secondary);

        for (int i = 0; i < labels.length; i++) {
            final int filterIdx = i;
            boolean active = (activeFilter == i);
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(12.5f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setTextColor(active ? accent : textSec);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(ThemeHelper.dp(this, 16f));
            if (active) {
                bg.setColor(ThemeHelper.withAlpha(accent, 34));
                bg.setStroke(ThemeHelper.dp(this, 1f), ThemeHelper.withAlpha(accent, 80));
            } else {
                bg.setColor(cardBg);
                bg.setStroke(ThemeHelper.dp(this, 1f), surfaceRim);
            }
            chip.setBackground(bg);
            chip.setPadding(ThemeHelper.dp(this, 14f), ThemeHelper.dp(this, 6f),
                    ThemeHelper.dp(this, 14f), ThemeHelper.dp(this, 6f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = ThemeHelper.dp(this, 8f);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                if (activeFilter != filterIdx) {
                    activeFilter = filterIdx;
                    buildFilterChips();
                    applyFilterAndSort();
                    if (!MotionSpec.isReducedMotion(this)) {
                        View activeChip = filterChipsRow.getChildAt(filterIdx);
                        if (activeChip != null) {
                            activeChip.setScaleX(0.92f);
                            activeChip.setScaleY(0.92f);
                            activeChip.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(180L)
                                    .setInterpolator(MotionSpec.SPRING_SNAPPY).start();
                        }
                        if (gvVault != null && gvVault.getVisibility() == View.VISIBLE) {
                            gvVault.animate().cancel();
                            gvVault.setAlpha(0.55f);
                            gvVault.animate().alpha(1f)
                                    .setDuration(160L)
                                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL).start();
                        }
                    }
                }
            });
            filterChipsRow.addView(chip);
        }
    }

    private void toggleSelection(long itemId) {
        if (selectedIds.contains(itemId)) {
            selectedIds.remove(itemId);
            if (selectedIds.isEmpty()) {
                exitSelectionMode();
                return;
            }
        } else {
            selectedIds.add(itemId);
        }
        updateSelectionHeader();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedIds.clear();
        MotionSpec.slideOutToTop(selectionBar, 12f, 150L);
        MotionSpec.fadeIn(appBar, MotionSpec.DUR_SHORT);
        fabHiddenByScroll = false;
        if (btnFabAdd != null) {
            btnFabAdd.setTranslationY(0f);
            MotionSpec.popIn(btnFabAdd, MotionSpec.DUR_SHORT);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void updateSelectionHeader() {
        boolean entering = selectionBar.getVisibility() != View.VISIBLE;
        appBar.setVisibility(View.GONE);
        if (entering) {
            MotionSpec.slideInFromTop(selectionBar, 14f, MotionSpec.DUR_SHORT);
            MotionSpec.popOutGone(btnFabAdd, 150L);
        } else {
            selectionBar.setVisibility(View.VISIBLE);
            if (btnFabAdd != null && btnFabAdd.getVisibility() != View.GONE) {
                btnFabAdd.setVisibility(View.GONE);
            }
        }
        int n = selectedIds.size();
        tvSelCount.setText(n + " selected");
        btnSelAll.setText(n == filteredItems.size() && n > 0 ? "None" : "All");
    }

    private List<VaultStore.VaultItem> getSelectedVaultItems() {
        List<VaultStore.VaultItem> out = new ArrayList<>();
        for (VaultStore.VaultItem it : filteredItems) {
            if (selectedIds.contains(it.id)) out.add(it);
        }
        return out;
    }

    private void applyPrivacyShield() {
        if (AppPrefs.isVaultPrivacyShieldEnabled(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    private void showVaultMenu() {
        int accent = AccentPalette.getAccentColor(this);
        int neutral = getColor(R.color.text_secondary);
        int dangerColor = getColor(R.color.kosh_brick);

        VaultStore store = VaultStore.get(this);
        String[] sortLabels = { "Newest", "Name A–Z", "Largest" };
        String sortShort = sortLabels[Math.max(0, Math.min(2, sortMode))];
        String lockLabel = store.getLockType() == VaultStore.LOCK_TYPE_PATTERN
                ? "3×3 Pattern" : (store.getPinLength() + "-digit PIN");

        List<FileActionMenuHelper.SheetAction> primary = new ArrayList<>();
        primary.add(new FileActionMenuHelper.SheetAction(
                R.drawable.ic_kosh_sort, "Sort: " + sortShort, accent, false, this::showSortPicker));
        primary.add(new FileActionMenuHelper.SheetAction(
                R.drawable.ic_kosh_lock, "Change lock", neutral, false, this::startChangeLockFlow));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            boolean bioOn = AppPrefs.isVaultBiometricEnabled(this);
            primary.add(new FileActionMenuHelper.SheetAction(
                    R.drawable.ic_kosh_fingerprint,
                    bioOn ? "Fingerprint: On" : "Fingerprint: Off",
                    bioOn ? accent : neutral, false, () -> {
                        AppPrefs.setVaultBiometricEnabled(this, !bioOn);
                        if (bioOn) AppPrefs.setVaultBiometricAutoPrompt(this, false);
                        Toast.makeText(this, !bioOn ? "Fingerprint unlock enabled" : "Fingerprint unlock disabled", Toast.LENGTH_SHORT).show();
                    }));
            if (bioOn) {
                boolean autoOn = AppPrefs.isVaultBiometricAutoPrompt(this);
                primary.add(new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_kosh_fingerprint,
                        autoOn ? "Auto-prompt: On" : "Auto-prompt: Off",
                        autoOn ? accent : neutral, false, () -> {
                            AppPrefs.setVaultBiometricAutoPrompt(this, !autoOn);
                            Toast.makeText(this, !autoOn ? "Auto-prompt fingerprint on" : "Auto-prompt fingerprint off", Toast.LENGTH_SHORT).show();
                        }));
            }
        }

        boolean shieldOn = AppPrefs.isVaultPrivacyShieldEnabled(this);
        primary.add(new FileActionMenuHelper.SheetAction(
                R.drawable.ic_kosh_shield,
                shieldOn ? "Privacy shield: On" : "Privacy shield: Off",
                shieldOn ? accent : neutral, false, () -> {
                    boolean next = !shieldOn;
                    AppPrefs.setVaultPrivacyShieldEnabled(this, next);
                    applyPrivacyShield();
                    Toast.makeText(this, next
                            ? "Privacy shield on · screenshots blocked"
                            : "Privacy shield off · screenshots allowed", Toast.LENGTH_SHORT).show();
                }));

        boolean hidden = AppPrefs.isSafeFolderHidden(this);
        primary.add(new FileActionMenuHelper.SheetAction(
                R.drawable.ic_kosh_eye,
                hidden ? "Show on Home" : "Hide on Home",
                hidden ? accent : neutral, false, () -> {
                    AppPrefs.setSafeFolderHidden(this, !hidden);
                    Toast.makeText(this, !hidden ? "Safe folder hidden from Home" : "Safe folder visible on Home", Toast.LENGTH_SHORT).show();
                }));

        List<FileActionMenuHelper.SheetAction> danger = new ArrayList<>();
        danger.add(new FileActionMenuHelper.SheetAction(
                R.drawable.ic_kosh_trash, "Reset Safe folder", dangerColor, true, this::confirmResetSafeFolder));

        FileActionMenuHelper.showCustomTwoColumnMenu(
                this, null, R.drawable.ic_kosh_shield, accent,
                "Safe folder", lockLabel,
                primary, danger);
    }

    private void showSortPicker() {
        String[] labels = { "Newest first", "Name (A–Z)", "Largest first" };
        KoshDialog.choices(this, R.drawable.ic_kosh_sort, "Sort files", labels, null, which -> {
            sortMode = which;
            AppPrefs.setVaultSortMode(this, sortMode);
            applyFilterAndSort();
        });
    }

    // ==================== AUTH STATE MACHINE ====================

    private void syncInitialAuthPanel() {
        VaultStore store = VaultStore.get(this);
        int lockType = store.getLockType();
        if (lockType == VaultStore.LOCK_TYPE_NONE) {
            authPanelMode = AUTH_CHOOSER;
            activePinLen = 6;
        } else if (lockType == VaultStore.LOCK_TYPE_PATTERN) {
            authPanelMode = AUTH_PATTERN;
        } else {
            authPanelMode = AUTH_PIN;
            activePinLen = store.getPinLength();
        }
    }

    protected void startChangeLockFlow() {
        changingLock = true;
        firstSetupSecret = null;
        pinBuffer.setLength(0);
        lastRenderedPinLen = 0;
        if (patternView != null) patternView.clearPattern();
        authPanelMode = AUTH_CHOOSER;
        prevAuthPanelMode = AUTH_CHOOSER;
        animateToLockScreen();
        refreshLockHeader();
        renderDots();
    }

    private void handleLockBack() {
        boolean isSetup = changingLock || !VaultStore.get(this).hasLock();
        if (isSetup && authPanelMode != AUTH_CHOOSER) {
            firstSetupSecret = null;
            pinBuffer.setLength(0);
            lastRenderedPinLen = 0;
            if (patternView != null) patternView.clearPattern();
            authPanelMode = AUTH_CHOOSER;
            refreshLockHeader();
            renderDots();
            return;
        }
        if (changingLock) {
            changingLock = false;
            animateUnlockReveal();
            return;
        }
        finish();
    }

    private void confirmResetSafeFolder() {
        KoshDialog.confirm(this, R.drawable.ic_kosh_x, true,
                "Reset Safe folder?",
                "Resetting Safe folder will permanently delete all encrypted files inside and clear your lock. This cannot be undone.",
                "Reset & wipe",
                () -> {
                    final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_kosh_x, true,
                            "Resetting Safe folder…", false, null);
                    io.execute(() -> {
                        VaultStore.get(this).resetVault();
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            unlocked = false;
                            changingLock = false;
                            selectionMode = false;
                            selectedIds.clear();
                            firstSetupSecret = null;
                            pinBuffer.setLength(0);
                            if (patternView != null) patternView.clearPattern();
                            if (imageOverlay != null) imageOverlay.destroy();
        thumbMemCache.evictAll();
                            thumbInFlight.clear();
                            allItems.clear();
                            filteredItems.clear();
                            if (adapter != null) adapter.notifyDataSetChanged();
                            contentsContainer.setVisibility(View.GONE);
                            lockContainer.setVisibility(View.VISIBLE);
                            authPanelMode = AUTH_CHOOSER;
                            refreshLockHeader();
                            renderDots();
                            Toast.makeText(this, "Safe folder reset", Toast.LENGTH_SHORT).show();
                        });
                    });
                });
    }

    private void shakePinDots() {
        MotionSpec.shakeHorizontal(pinDotsRow);
    }

    private void refreshLockHeader() {
        VaultStore store = VaultStore.get(this);
        boolean hasLock = store.hasLock();
        boolean isSetup = changingLock || !hasLock;

        boolean panelChanged = (prevAuthPanelMode != -1 && prevAuthPanelMode != authPanelMode);
        int slideDir = (authPanelMode > prevAuthPanelMode) ? 1 : -1;
        prevAuthPanelMode = authPanelMode;

        chooserPanel.setVisibility(authPanelMode == AUTH_CHOOSER ? View.VISIBLE : View.GONE);
        pinPanel.setVisibility(authPanelMode == AUTH_PIN ? View.VISIBLE : View.GONE);
        patternPanel.setVisibility(authPanelMode == AUTH_PATTERN ? View.VISIBLE : View.GONE);

        if (panelChanged && !MotionSpec.isReducedMotion(this)) {
            View incoming = authPanelMode == AUTH_CHOOSER ? chooserPanel
                    : (authPanelMode == AUTH_PIN ? pinPanel : patternPanel);
            if (incoming != null) {
                incoming.animate().cancel();
                float dx = ThemeHelper.dp(this, 20f) * slideDir;
                incoming.setAlpha(0f);
                incoming.setTranslationX(dx);
                incoming.animate()
                        .alpha(1f)
                        .translationX(0f)
                        .setDuration(220L)
                        .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                        .setListener(null)
                        .start();
            }
            if (tvLockTitle != null) {
                tvLockTitle.animate().cancel();
                tvLockTitle.setAlpha(0.35f);
                tvLockTitle.animate().alpha(1f)
                        .setDuration(180L)
                        .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                        .start();
            }
        }

        btnForgot.setVisibility((hasLock && !changingLock) ? View.VISIBLE : View.GONE);
        boolean showBio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && hasLock && !changingLock && AppPrefs.isVaultBiometricEnabled(this);
        if (showBio && authPanelMode == AUTH_PIN) {
            if (btnBioKey != null) btnBioKey.setVisibility(View.VISIBLE);
            btnBio.setVisibility(View.GONE);
        } else if (showBio && authPanelMode == AUTH_PATTERN) {
            if (btnBioKey != null) btnBioKey.setVisibility(View.INVISIBLE);
            btnBio.setVisibility(View.VISIBLE);
        } else {
            if (btnBioKey != null) btnBioKey.setVisibility(View.INVISIBLE);
            btnBio.setVisibility(View.GONE);
        }

        boolean showLenToggle = isSetup && authPanelMode == AUTH_PIN && firstSetupSecret == null;
        btnPinLenToggle.setVisibility(showLenToggle ? View.VISIBLE : View.GONE);
        if (showLenToggle) {
            btnPinLenToggle.setText(activePinLen == 6 ? "Use 4-digit PIN" : "Use 6-digit PIN");
        }

        if (isSetup) {
            if (authPanelMode == AUTH_CHOOSER) {
                tvLockTitle.setText(changingLock ? "Change lock" : "Set up Safe folder");
                tvLockSub.setVisibility(View.GONE);
            } else if (authPanelMode == AUTH_PIN) {
                tvLockTitle.setText(firstSetupSecret == null ? "Create PIN" : "Confirm PIN");
                tvLockSub.setVisibility(View.GONE);
            } else {
                tvLockTitle.setText(firstSetupSecret == null ? "Draw pattern" : "Confirm pattern");
                tvLockSub.setVisibility(View.GONE);
            }
        } else {
            tvLockTitle.setText("Safe folder");
            int lockoutSec = store.getLockoutRemainingSeconds();
            if (lockoutSec > 0) {
                tvLockSub.setText("Try again in " + lockoutSec + "s");
                tvLockSub.setVisibility(View.VISIBLE);
                if (patternView != null) patternView.setEnabled(false);
                main.removeCallbacks(lockoutTick);
                main.postDelayed(lockoutTick, 1000L);
            } else {
                tvLockSub.setVisibility(View.GONE);
                if (patternView != null) patternView.setEnabled(true);
            }
        }
    }

    private void onDigitPressed(int digit) {
        if (verifyingAuth) return;
        VaultStore store = VaultStore.get(this);
        boolean isSetup = changingLock || !store.hasLock();
        if (!isSetup) {
            int lockoutSec = store.getLockoutRemainingSeconds();
            if (lockoutSec > 0) {
                shakePinDots();
                Toast.makeText(this, "Locked · try again in " + lockoutSec + "s", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (pinBuffer.length() >= activePinLen) return;
        pinBuffer.append(digit);
        renderDots();

        if (pinBuffer.length() == activePinLen) {
            final String entered = pinBuffer.toString();
            verifyingAuth = true;
            main.postDelayed(() -> handleFullPin(entered), 90L);
        }
    }

    private void handleFullPin(String entered) {
        VaultStore store = VaultStore.get(this);
        boolean isSetup = changingLock || !store.hasLock();

        if (isSetup) {
            pinBuffer.setLength(0);
            renderDots();
            if (firstSetupSecret == null) {
                firstSetupSecret = entered;
                verifyingAuth = false;
                refreshLockHeader();
            } else if (firstSetupSecret.equals(entered)) {
                final boolean wasChanging = changingLock;
                io.execute(() -> {
                    store.setPin(entered);
                    main.post(() -> {
                        firstSetupSecret = null;
                        changingLock = false;
                        verifyingAuth = false;
                        Toast.makeText(this, wasChanging ? "Safe folder PIN updated" : "Safe folder PIN set", Toast.LENGTH_SHORT).show();
                        enterUnlockedState();
                    });
                });
            } else {
                firstSetupSecret = null;
                verifyingAuth = false;
                shakePinDots();
                Toast.makeText(this, "PINs did not match. Try again.", Toast.LENGTH_SHORT).show();
                refreshLockHeader();
            }
            return;
        }

        io.execute(() -> {
            boolean ok = store.verifyPin(entered);
            main.post(() -> {
                pinBuffer.setLength(0);
                renderDots();
                verifyingAuth = false;
                if (ok) {
                    enterUnlockedState();
                } else {
                    shakePinDots();
                    onFailedAuthAttempt();
                }
            });
        });
    }

    private void handlePatternEntered(String patternSeq) {
        if (verifyingAuth) return;
        VaultStore store = VaultStore.get(this);
        boolean isSetup = changingLock || !store.hasLock();

        if (!isSetup && store.getLockoutRemainingSeconds() > 0) {
            if (patternView != null) patternView.showErrorAndClear();
            return;
        }
        if (patternSeq == null || patternSeq.length() < 4) {
            if (patternView != null) patternView.showErrorAndClear();
            Toast.makeText(this, "Connect at least 4 dots", Toast.LENGTH_SHORT).show();
            return;
        }

        if (isSetup) {
            if (firstSetupSecret == null) {
                firstSetupSecret = patternSeq;
                if (patternView != null) patternView.clearPattern();
                refreshLockHeader();
            } else if (firstSetupSecret.equals(patternSeq)) {
                verifyingAuth = true;
                final boolean wasChanging = changingLock;
                io.execute(() -> {
                    store.setPattern(patternSeq);
                    main.post(() -> {
                        firstSetupSecret = null;
                        changingLock = false;
                        verifyingAuth = false;
                        if (patternView != null) patternView.clearPattern();
                        Toast.makeText(this, wasChanging ? "Safe folder pattern updated" : "Safe folder pattern set", Toast.LENGTH_SHORT).show();
                        enterUnlockedState();
                    });
                });
            } else {
                firstSetupSecret = null;
                if (patternView != null) patternView.showErrorAndClear();
                Toast.makeText(this, "Patterns did not match. Try again.", Toast.LENGTH_SHORT).show();
                refreshLockHeader();
            }
            return;
        }

        verifyingAuth = true;
        io.execute(() -> {
            boolean ok = store.verifyPattern(patternSeq);
            main.post(() -> {
                verifyingAuth = false;
                if (ok) {
                    if (patternView != null) patternView.clearPattern();
                    enterUnlockedState();
                } else {
                    if (patternView != null) patternView.showErrorAndClear();
                    onFailedAuthAttempt();
                }
            });
        });
    }

    private void onFailedAuthAttempt() {
        VaultStore store = VaultStore.get(this);
        int fails = store.recordFailedPinAttempt();
        int lockoutSec = store.getLockoutRemainingSeconds();
        if (lockoutSec > 0) {
            Toast.makeText(this, "Too many attempts · locked for " + lockoutSec + "s", Toast.LENGTH_SHORT).show();
            refreshLockHeader();
        } else {
            int left = Math.max(1, 5 - fails);
            String label = authPanelMode == AUTH_PATTERN ? "Incorrect pattern" : "Incorrect PIN";
            Toast.makeText(this, label + " (" + left + " left before cooldown)", Toast.LENGTH_SHORT).show();
        }
    }

    private void renderDots() {
        int filled = pinBuffer.length();
        int prev = lastRenderedPinLen;
        lastRenderedPinLen = filled;
        int accent = AccentPalette.getAccentColor(this);
        int empty = getColor(R.color.divider_strong);
        int size = ThemeHelper.dp(this, 10f);
        boolean animOk = !MotionSpec.isReducedMotion(this);
        for (int i = 0; i < MAX_PIN_DOTS; i++) {
            if (i < activePinLen) {
                dots[i].setVisibility(View.VISIBLE);
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.OVAL);
                gd.setSize(size, size);
                gd.setColor(i < filled ? accent : empty);
                dots[i].setBackground(gd);
                if (animOk) {
                    if (filled > prev && i == filled - 1) {
                        dots[i].animate().cancel();
                        dots[i].setScaleX(0.55f);
                        dots[i].setScaleY(0.55f);
                        dots[i].animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(200L)
                                .setInterpolator(MotionSpec.SPRING_SOFT)
                                .start();
                    } else if (filled < prev && i == filled) {
                        dots[i].animate().cancel();
                        dots[i].setScaleX(1.18f);
                        dots[i].setScaleY(1.18f);
                        dots[i].animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(130L)
                                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                                .start();
                    }
                }
            } else {
                dots[i].setVisibility(View.GONE);
            }
        }
    }

    private void triggerBiometric() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        try {
            String fallbackLabel = VaultStore.get(this).getLockType() == VaultStore.LOCK_TYPE_PATTERN
                    ? "Use pattern" : "Use PIN";
            BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                    .setTitle("Unlock Safe folder")
                        .setNegativeButton(fallbackLabel, getMainExecutor(), (d, w) -> {})
                    .build();
            prompt.authenticate(new CancellationSignal(), getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            VaultStore.get(VaultActivity.this).resetPinLockout();
                            enterUnlockedState();
                        }
                    });
        } catch (Throwable t) {
            Toast.makeText(this, "Biometric unavailable on this device", Toast.LENGTH_SHORT).show();
        }
    }

    private void enterUnlockedState() {
        unlocked = true;
        fabHiddenByScroll = false;
        lastFirstVisibleItem = 0;
        animateUnlockReveal();
        loadVaultItems();
        cleanupIo.execute(() -> VaultStore.get(this).migrateLegacyItemsBackground());
    }

    private void animateUnlockReveal() {
        if (MotionSpec.isReducedMotion(this)) {
            lockContainer.setVisibility(View.GONE);
            contentsContainer.setVisibility(View.VISIBLE);
            contentsContainer.setAlpha(1f);
            contentsContainer.setTranslationY(0f);
            return;
        }
        if (badgeVaultShield != null) {
            badgeVaultShield.animate().cancel();
            badgeVaultShield.animate()
                    .scaleX(1.12f)
                    .scaleY(1.12f)
                    .setDuration(140L)
                    .setInterpolator(MotionSpec.SPRING_SOFT)
                    .withEndAction(() -> badgeVaultShield.animate()
                            .scaleX(1f).scaleY(1f)
                            .setDuration(120L)
                            .setInterpolator(MotionSpec.EMPHASIZED_DECEL).start())
                    .start();
        }
        lockContainer.animate().cancel();
        lockContainer.animate()
                .alpha(0f)
                .scaleX(1.05f)
                .scaleY(1.05f)
                .setDuration(200L)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        lockContainer.setVisibility(View.GONE);
                        lockContainer.setAlpha(1f);
                        lockContainer.setScaleX(1f);
                        lockContainer.setScaleY(1f);
                        lockContainer.animate().setListener(null);
                    }
                })
                .start();

        contentsContainer.animate().cancel();
        contentsContainer.setVisibility(View.VISIBLE);
        contentsContainer.setAlpha(0f);
        contentsContainer.setTranslationY(ThemeHelper.dp(this, 18f));
        contentsContainer.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(MotionSpec.DUR_MEDIUM)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .setListener(null)
                .start();

        if (!selectionMode && btnFabAdd != null) {
            btnFabAdd.animate().cancel();
            btnFabAdd.setVisibility(View.VISIBLE);
            btnFabAdd.setTranslationY(0f);
            btnFabAdd.setAlpha(0f);
            btnFabAdd.setScaleX(0.82f);
            btnFabAdd.setScaleY(0.82f);
            btnFabAdd.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(90L)
                    .setDuration(MotionSpec.DUR_MEDIUM)
                    .setInterpolator(MotionSpec.SPRING_SOFT)
                    .setListener(null)
                    .start();
        }
    }

    private void animateToLockScreen() {
        if (MotionSpec.isReducedMotion(this)) {
            contentsContainer.setVisibility(View.GONE);
            lockContainer.setVisibility(View.VISIBLE);
            lockContainer.setAlpha(1f);
            lockContainer.setScaleX(1f);
            lockContainer.setScaleY(1f);
            return;
        }
        contentsContainer.animate().cancel();
        contentsContainer.animate()
                .alpha(0f)
                .setDuration(160L)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        contentsContainer.setVisibility(View.GONE);
                        contentsContainer.setAlpha(1f);
                        contentsContainer.animate().setListener(null);
                    }
                })
                .start();

        lockContainer.animate().cancel();
        lockContainer.setVisibility(View.VISIBLE);
        lockContainer.setAlpha(0f);
        lockContainer.setScaleX(0.96f);
        lockContainer.setScaleY(0.96f);
        lockContainer.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(220L)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        openingPreview = false;
        if (launchingPreview) {
            launchingPreview = false;
            cleanupIo.execute(() -> VaultStore.get(this).wipeTempPreviews());
            if (unlocked) loadVaultItems();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (unlocked && !launchingPreview) {
            lockNow(false);
        }
    }

    private void lockNow() {
        lockNow(true);
    }

    private void lockNow(boolean animate) {
        if (imageOverlay != null) imageOverlay.closeImmediate();
        unlocked = false;
        changingLock = false;
        selectionMode = false;
        selectedIds.clear();
        firstSetupSecret = null;
        openingPreview = false;
        fabHiddenByScroll = false;
        lastFirstVisibleItem = 0;
        thumbMemCache.evictAll();
        thumbInFlight.clear();
        justDecodedThumbs.clear();
        cleanupIo.execute(() -> VaultStore.get(this).wipeTempPreviews());
        pinBuffer.setLength(0);
        lastRenderedPinLen = 0;
        if (patternView != null) patternView.clearPattern();
        syncInitialAuthPanel();
        prevAuthPanelMode = authPanelMode;
        renderDots();
        selectionBar.setVisibility(View.GONE);
        appBar.setVisibility(View.VISIBLE);
        if (btnFabAdd != null) {
            btnFabAdd.setTranslationY(0f);
            btnFabAdd.setAlpha(1f);
            btnFabAdd.setScaleX(1f);
            btnFabAdd.setScaleY(1f);
            btnFabAdd.setVisibility(View.VISIBLE);
        }
        if (animate) {
            animateToLockScreen();
        } else {
            contentsContainer.animate().cancel();
            lockContainer.animate().cancel();
            contentsContainer.setVisibility(View.GONE);
            contentsContainer.setAlpha(1f);
            lockContainer.setVisibility(View.VISIBLE);
            lockContainer.setAlpha(1f);
            lockContainer.setScaleX(1f);
            lockContainer.setScaleY(1f);
        }
        refreshLockHeader();
    }

    // ==================== VAULT DATA, FILTER, SORT & ACTIONS ====================

    private void loadVaultItems() {
        io.execute(() -> {
            List<VaultStore.VaultItem> list = VaultStore.get(this).listAll();
            main.post(() -> {
                allItems.clear();
                allItems.addAll(list);
                applyFilterAndSort();
            });
        });
    }

    private void applyFilterAndSort() {
        filteredItems.clear();
        long totalBytes = 0L;
        for (VaultStore.VaultItem it : allItems) {
            totalBytes += it.size;
            if (!matchesFilter(it, activeFilter)) continue;
            if (!searchQuery.isEmpty() && !it.name.toLowerCase(Locale.US).contains(searchQuery)) continue;
            filteredItems.add(it);
        }

        if (sortMode == 1) {
            Collections.sort(filteredItems, (a, b) -> a.name.compareToIgnoreCase(b.name));
        } else if (sortMode == 2) {
            Collections.sort(filteredItems, (a, b) -> Long.compare(b.size, a.size));
        } else {
            Collections.sort(filteredItems, (a, b) -> Long.compare(b.addedAt, a.addedAt));
        }

        tvVaultSub.setText(allItems.size() + (allItems.size() == 1 ? " item" : " items")
                + " · " + FormatUtils.formatSize(totalBytes));

        boolean empty = filteredItems.isEmpty();
        emptyWrap.setVisibility(empty ? View.VISIBLE : View.GONE);
        gvVault.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            if (!allItems.isEmpty()) {
                tvVaultEmpty.setText("No results");
            } else {
                tvVaultEmpty.setText("Empty");
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private static boolean matchesFilter(VaultStore.VaultItem it, int filter) {
        if (filter == FILTER_ALL) return true;
        String mime = it.mimeType != null ? it.mimeType.toLowerCase(Locale.US) : "";
        if (filter == FILTER_IMAGES) return mime.startsWith("image/");
        if (filter == FILTER_VIDEOS) return mime.startsWith("video/");
        if (filter == FILTER_AUDIO) return mime.startsWith("audio/");
        if (filter == FILTER_DOCS) {
            return !mime.startsWith("image/") && !mime.startsWith("video/") && !mime.startsWith("audio/");
        }
        return true;
    }

    private void showVaultItemOptions(VaultStore.VaultItem item) {
        int accent = AccentPalette.getAccentColor(this);
        int dangerColor = getColor(R.color.kosh_brick);
        List<FileActionMenuHelper.SheetAction> primary = new ArrayList<>();
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_eye, "Open", accent, false,
                () -> previewVaultItem(item)));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_rename, "Rename", accent, false,
                () -> promptRenameVaultItem(item)));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_undo, "Move out", accent, false,
                () -> unlockVaultItems(Collections.singletonList(item))));

        List<FileActionMenuHelper.SheetAction> danger = new ArrayList<>();
        danger.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_trash, "Delete forever", dangerColor, true,
                () -> confirmDeleteVaultItems(Collections.singletonList(item))));

        FileActionMenuHelper.showCustomTwoColumnMenu(
                this, null, R.drawable.ic_kosh_shield, accent,
                item.name, FormatUtils.formatSize(item.size),
                primary, danger);
    }

    private void promptRenameVaultItem(VaultStore.VaultItem item) {
        KoshDialog.input(this, R.drawable.ic_kosh_rename, "Rename",
                "File name", item.name, InputType.TYPE_CLASS_TEXT, "Rename", newName -> {
                    String trimmed = newName == null ? "" : newName.trim();
                    if (trimmed.isEmpty() || trimmed.equals(item.name)) return;
                    io.execute(() -> {
                        boolean ok = VaultStore.get(this).renameVaultItem(item.id, trimmed);
                        main.post(() -> {
                            Toast.makeText(this, ok ? "Renamed" : "Invalid file name", Toast.LENGTH_SHORT).show();
                            if (ok) loadVaultItems();
                        });
                    });
                });
    }

    private void unlockVaultItems(List<VaultStore.VaultItem> targetItems) {
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_kosh_undo, false,
                "Moving out of Safe folder…", true, () -> cancel.set(true));
        if (sheet != null && targetItems.size() == 1) {
            sheet.setIndeterminate("Moving out of Safe folder…", targetItems.get(0).name);
        }
        io.execute(() -> {
            int n = VaultStore.get(this).unlockFilesSmart(targetItems, cancel,
                    (bd, bt, d, t, name) -> { if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name); });
            main.post(() -> {
                if (sheet != null) sheet.dismissSafely();
                if (selectionMode) exitSelectionMode();
                Toast.makeText(this, n > 0
                        ? "Moved " + n + (n == 1 ? " file" : " files") + " out of Safe folder"
                        : "Restore failed", Toast.LENGTH_SHORT).show();
                loadVaultItems();
            });
        });
    }

    private void confirmDeleteVaultItems(List<VaultStore.VaultItem> targetItems) {
        int count = targetItems.size();
        String title = count == 1 ? "Delete permanently?" : "Delete " + count + " encrypted files?";
        String msg = count == 1
                ? "\"" + targetItems.get(0).name + "\" will be permanently erased and cannot be recovered."
                : "These " + count + " encrypted files will be permanently erased and cannot be recovered.";
        KoshDialog.confirm(this, R.drawable.ic_kosh_trash, true, title, msg, "Delete forever", () -> {
            final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_kosh_trash, true,
                    "Deleting encrypted files…", false, null);
            io.execute(() -> {
                VaultStore.get(this).deleteForeverWithProgress(targetItems, null,
                        (d, t, name) -> { if (sheet != null) sheet.updateItemProgress(d, t, name); });
                main.post(() -> {
                    if (sheet != null) sheet.dismissSafely();
                    if (selectionMode) exitSelectionMode();
                    loadVaultItems();
                });
            });
        });
    }

    /**
     * Direct-tap FLAG_SECURE preview across ALL supported formats:
     * - Images: full swipeable vaulted gallery (decrypts nearby vaulted images cleanly)
     * - Videos & Audio: MediaPlayerActivity with FLAG_SECURE
     * - PDFs: PdfViewerActivity with FLAG_SECURE
     * - Archives (.zip/.jar/.apk): ZipViewerActivity with FLAG_SECURE
     * - Text/Code/Other: TextViewerActivity with FLAG_SECURE
     */
    private void previewVaultItem(VaultStore.VaultItem item) {
        if (item == null || openingPreview || !unlocked) return;
        openingPreview = true;

        String mime = item.mimeType != null ? item.mimeType.toLowerCase(Locale.US) : "";
        String lowerName = item.name != null ? item.name.toLowerCase(Locale.US) : "";
        boolean isImg = mime.startsWith("image/")
                || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")
                || lowerName.endsWith(".png") || lowerName.endsWith(".webp")
                || lowerName.endsWith(".heic") || lowerName.endsWith(".gif");
        boolean isVid = mime.startsWith("video/")
                || lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv")
                || lowerName.endsWith(".mov") || lowerName.endsWith(".webm");
        boolean isAud = mime.startsWith("audio/")
                || lowerName.endsWith(".mp3") || lowerName.endsWith(".m4a")
                || lowerName.endsWith(".wav") || lowerName.endsWith(".flac")
                || lowerName.endsWith(".ogg");
        boolean isPdf = "application/pdf".equals(mime) || lowerName.endsWith(".pdf");
        boolean shieldOn = AppPrefs.isVaultPrivacyShieldEnabled(this);

        // Instant 0ms In-Window Single-Activity Image Viewer (RAM FV3 decrypt + full swipeable gallery)
        if (isImg && imageOverlay != null) {
            List<VaultStore.VaultItem> vaultImages = new ArrayList<>();
            int tappedImgIdx = 0;
            for (VaultStore.VaultItem candidate : filteredItems) {
                if (candidate == null) continue;
                String cm = candidate.mimeType != null ? candidate.mimeType.toLowerCase(Locale.US) : "";
                String cn = candidate.name != null ? candidate.name.toLowerCase(Locale.US) : "";
                boolean candImg = cm.startsWith("image/")
                        || cn.endsWith(".jpg") || cn.endsWith(".jpeg")
                        || cn.endsWith(".png") || cn.endsWith(".webp")
                        || cn.endsWith(".heic") || cn.endsWith(".gif");
                if (candImg) {
                    if (candidate.id == item.id) tappedImgIdx = vaultImages.size();
                    vaultImages.add(candidate);
                }
            }
            if (vaultImages.isEmpty()) {
                vaultImages.add(item);
                tappedImgIdx = 0;
            }
            openingPreview = false;
            imageOverlay.show(vaultImages, tappedImgIdx, thumbMemCache);
            return;
        }

        // Zero-wait O(1) streaming for FV3 encrypted videos & audio (0 temp file, <50ms open even for 2 GB video!)
        if ((isVid || isAud) && VaultStore.isV3File(new File(item.vaultFile))) {
            launchingPreview = true;
            Intent i = new Intent(this, MediaPlayerActivity.class);
            i.putExtra(MediaPlayerActivity.EXTRA_VAULT_FILE, item.vaultFile);
            i.putExtra(MediaPlayerActivity.EXTRA_VAULT_TITLE, item.name);
            i.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, isAud);
            i.putExtra(MediaPlayerActivity.EXTRA_SECURE_MODE, shieldOn);
            startActivity(i);
            return;
        }

        boolean showLoader = item.size > 24L * 1024L * 1024L;
        final KoshProgressSheet sheet = showLoader
                ? KoshProgressSheet.show(this, R.drawable.ic_kosh_shield, false, "Decrypting…", false, null)
                : null;
        if (sheet != null) sheet.setIndeterminate("Decrypting securely…", item.name);

        io.execute(() -> {
            File tmp = VaultStore.get(this).decryptToTempPreview(item);
            main.post(() -> {
                if (sheet != null) sheet.dismissSafely();
                if (isFinishing() || isDestroyed() || !unlocked) {
                    openingPreview = false;
                    return;
                }
                if (tmp == null || !tmp.exists()) {
                    openingPreview = false;
                    Toast.makeText(this, "Could not decrypt file", Toast.LENGTH_SHORT).show();
                    return;
                }
                launchingPreview = true;
                if (isImg) {
                    Intent i = new Intent(this, ImageViewerActivity.class);
                    i.putExtra(ImageViewerActivity.EXTRA_SINGLE_PATH, tmp.getAbsolutePath());
                    i.putExtra(ImageViewerActivity.EXTRA_SECURE_MODE, shieldOn);
                    startActivity(i);
                } else if (isVid) {
                    Intent i = new Intent(this, MediaPlayerActivity.class);
                    i.putExtra(MediaPlayerActivity.EXTRA_PATH, tmp.getAbsolutePath());
                    i.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, false);
                    i.putExtra(MediaPlayerActivity.EXTRA_SECURE_MODE, shieldOn);
                    startActivity(i);
                } else if (isAud) {
                    Intent i = new Intent(this, MediaPlayerActivity.class);
                    i.putExtra(MediaPlayerActivity.EXTRA_PATH, tmp.getAbsolutePath());
                    i.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, true);
                    i.putExtra(MediaPlayerActivity.EXTRA_SECURE_MODE, shieldOn);
                    startActivity(i);
                } else if (isPdf) {
                    Intent i = new Intent(this, PdfViewerActivity.class);
                    i.putExtra(PdfViewerActivity.EXTRA_PATH, tmp.getAbsolutePath());
                    i.putExtra(PdfViewerActivity.EXTRA_SECURE_MODE, shieldOn);
                    startActivity(i);
                } else if (lowerName.endsWith(".zip") || lowerName.endsWith(".jar") || lowerName.endsWith(".apk")) {
                    Intent i = new Intent(this, ZipViewerActivity.class);
                    i.putExtra(ZipViewerActivity.EXTRA_ZIP_PATH, tmp.getAbsolutePath());
                    i.putExtra(ZipViewerActivity.EXTRA_SECURE_MODE, shieldOn);
                    startActivity(i);
                } else {
                    Intent i = new Intent(this, TextViewerActivity.class);
                    i.putExtra(TextViewerActivity.EXTRA_PATH, tmp.getAbsolutePath());
                    i.putExtra(TextViewerActivity.EXTRA_SECURE_MODE, shieldOn);
                    startActivity(i);
                }
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(lockoutTick);
        thumbMemCache.evictAll();
        VaultStore.get(this).wipeTempPreviews();
        io.shutdownNow();
        thumbPool.shutdownNow();
        cleanupIo.shutdownNow();
    }

    // ==================== GRID & LIST ADAPTER ====================

    private static final class GridHolder {
        final ImageView iv;
        final TextView tv;
        final View videoBadge, selectScrim, checkBadge;
        GridHolder(View v) {
            this.iv = v.findViewById(R.id.iv_vault_icon);
            this.tv = v.findViewById(R.id.tv_vault_name);
            this.videoBadge = v.findViewById(R.id.vault_tile_video_badge);
            this.selectScrim = v.findViewById(R.id.vault_tile_select_scrim);
            this.checkBadge = v.findViewById(R.id.vault_tile_check_badge);
        }
    }

    private static final class ListHolder {
        final ImageView ivThumb, ivMore;
        final TextView tvName, tvMeta;
        final FrameLayout checkBadge;
        ListHolder(ImageView ivThumb, TextView tvName, TextView tvMeta, ImageView ivMore, FrameLayout checkBadge) {
            this.ivThumb = ivThumb;
            this.tvName = tvName;
            this.tvMeta = tvMeta;
            this.ivMore = ivMore;
            this.checkBadge = checkBadge;
        }
    }

    private class VaultGridAdapter extends BaseAdapter {
        private final LayoutInflater inflater = LayoutInflater.from(VaultActivity.this);
        private final int tileRadius = ThemeHelper.dp(VaultActivity.this, 16f);
        private final int iconPad = ThemeHelper.dp(VaultActivity.this, 28f);
        private final int listIconPad = ThemeHelper.dp(VaultActivity.this, 10f);
        private final int colSlate = getColor(R.color.kosh_slate);
        private final int colMauve = getColor(R.color.kosh_mauve);
        private final int colSage = getColor(R.color.kosh_sage);
        private final int colClay = getColor(R.color.kosh_clay);
        private final ViewOutlineProvider tileOutline = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), tileRadius);
            }
        };

        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int pos) { return listMode ? 1 : 0; }
        @Override public int getCount() { return filteredItems.size(); }
        @Override public Object getItem(int pos) { return filteredItems.get(pos); }
        @Override public long getItemId(int pos) { return filteredItems.get(pos).id; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            VaultStore.VaultItem it = filteredItems.get(pos);
            boolean isSelected = selectionMode && selectedIds.contains(it.id);
            int accent = AccentPalette.getAccentColor(VaultActivity.this);
            String mime = it.mimeType != null ? it.mimeType.toLowerCase(Locale.US) : "";

            if (listMode) {
                return buildListRow(it, mime, isSelected, accent, convertView);
            }
            return buildGridTile(it, mime, isSelected, accent, convertView, parent);
        }

        private View buildGridTile(VaultStore.VaultItem it, String mime, boolean isSelected,
                                   int accent, View convertView, ViewGroup parent) {
            View v;
            GridHolder h;
            if (convertView != null && convertView.getTag() instanceof GridHolder) {
                v = convertView;
                h = (GridHolder) convertView.getTag();
            } else {
                v = inflater.inflate(R.layout.item_vault_tile, parent, false);
                v.setClipToOutline(true);
                v.setOutlineProvider(tileOutline);
                h = new GridHolder(v);
                v.setTag(h);
            }

            h.tv.setText(it.name);
            h.videoBadge.setVisibility(mime.startsWith("video/") ? View.VISIBLE : View.GONE);
            h.selectScrim.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            if (isSelected) {
                GradientDrawable cbBg = new GradientDrawable();
                cbBg.setShape(GradientDrawable.OVAL);
                cbBg.setColor(accent);
                h.checkBadge.setBackground(cbBg);
                h.checkBadge.setVisibility(View.VISIBLE);
            } else {
                h.checkBadge.setVisibility(View.GONE);
            }

            bindThumbnail(h.iv, it, mime, iconPad);
            return v;
        }

        private View buildListRow(VaultStore.VaultItem it, String mime, boolean isSelected,
                                  int accent, View convertView) {
            LinearLayout row;
            ListHolder h;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof ListHolder) {
                row = (LinearLayout) convertView;
                h = (ListHolder) convertView.getTag();
            } else {
                row = new LinearLayout(VaultActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int padH = ThemeHelper.dp(VaultActivity.this, 12f);
                int padV = ThemeHelper.dp(VaultActivity.this, 10f);
                row.setPadding(padH, padV, ThemeHelper.dp(VaultActivity.this, 6f), padV);

                FrameLayout thumbWrap = new FrameLayout(VaultActivity.this);
                int ts = ThemeHelper.dp(VaultActivity.this, 44f);
                thumbWrap.setLayoutParams(new LinearLayout.LayoutParams(ts, ts));
                thumbWrap.setClipToOutline(true);
                thumbWrap.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), ThemeHelper.dp(VaultActivity.this, 11f));
                    }
                });
                thumbWrap.setBackgroundColor(getColor(R.color.bg_card_elevated));

                ImageView ivThumb = new ImageView(VaultActivity.this);
                thumbWrap.addView(ivThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                FrameLayout checkBadge = new FrameLayout(VaultActivity.this);
                ImageView ivChk = new ImageView(VaultActivity.this);
                ivChk.setImageResource(R.drawable.ic_kosh_check);
                ivChk.setColorFilter(0xFFFFFFFF);
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                        ThemeHelper.dp(VaultActivity.this, 16f), ThemeHelper.dp(VaultActivity.this, 16f), Gravity.CENTER);
                checkBadge.addView(ivChk, clp);
                thumbWrap.addView(checkBadge, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                row.addView(thumbWrap);

                LinearLayout textCol = new LinearLayout(VaultActivity.this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tlp.leftMargin = ThemeHelper.dp(VaultActivity.this, 12f);
                tlp.rightMargin = ThemeHelper.dp(VaultActivity.this, 6f);

                TextView tvName = new TextView(VaultActivity.this);
                tvName.setTextColor(getColor(R.color.text_primary));
                tvName.setTextSize(14f);
                tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                tvName.setSingleLine(true);
                tvName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                textCol.addView(tvName);

                TextView tvMeta = new TextView(VaultActivity.this);
                tvMeta.setTextColor(getColor(R.color.text_secondary));
                tvMeta.setTextSize(12f);
                tvMeta.setFontFeatureSettings("tnum");
                textCol.addView(tvMeta);
                row.addView(textCol, tlp);

                ImageView ivMore = new ImageView(VaultActivity.this);
                ivMore.setImageResource(R.drawable.ic_kosh_dots_v);
                ivMore.setColorFilter(getColor(R.color.text_secondary));
                ivMore.setBackgroundResource(R.drawable.bg_circle_ripple);
                int mp = ThemeHelper.dp(VaultActivity.this, 8f);
                ivMore.setPadding(mp, mp, mp, mp);
                int ms = ThemeHelper.dp(VaultActivity.this, 36f);
                row.addView(ivMore, new LinearLayout.LayoutParams(ms, ms));

                h = new ListHolder(ivThumb, tvName, tvMeta, ivMore, checkBadge);
                row.setTag(h);
            }

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(ThemeHelper.dp(VaultActivity.this, 14f));
            if (isSelected) {
                rowBg.setColor(ThemeHelper.withAlpha(accent, 28));
                rowBg.setStroke(ThemeHelper.dp(VaultActivity.this, 1f), ThemeHelper.withAlpha(accent, 90));
            } else {
                rowBg.setColor(getColor(R.color.bg_card));
                rowBg.setStroke(ThemeHelper.dp(VaultActivity.this, 1f), getColor(R.color.surface_rim));
            }
            row.setBackground(rowBg);

            h.tvName.setText(it.name);
            h.tvMeta.setText(FormatUtils.formatSize(it.size) + " · " + FormatUtils.formatDate(it.addedAt));
            if (isSelected) {
                h.checkBadge.setBackgroundColor(ThemeHelper.withAlpha(accent, 210));
                h.checkBadge.setVisibility(View.VISIBLE);
            } else {
                h.checkBadge.setVisibility(View.GONE);
            }
            h.ivMore.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
            h.ivMore.setOnClickListener(v -> {
                    showVaultItemOptions(it);
            });

            bindThumbnail(h.ivThumb, it, mime, listIconPad);
            return row;
        }

        private void bindThumbnail(ImageView iv, VaultStore.VaultItem it, String mime, int padPx) {
            iv.setTag(it.id);
            iv.setImageTintList(null);
            Bitmap cachedThumb = thumbMemCache.get(it.id);
            if (cachedThumb != null && !cachedThumb.isRecycled()) {
                iv.clearColorFilter();
                iv.setPadding(0, 0, 0, 0);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(cachedThumb);
                if (justDecodedThumbs.remove(it.id)) {
                    MotionSpec.fadeInThumbnail(iv);
                } else {
                    MotionSpec.resetThumbnailAlpha(iv);
                }
            } else {
                MotionSpec.resetThumbnailAlpha(iv);
                String lowerName = it.name != null ? it.name.toLowerCase(Locale.US) : "";
                boolean isImg = mime.startsWith("image/")
                        || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")
                        || lowerName.endsWith(".png") || lowerName.endsWith(".webp")
                        || lowerName.endsWith(".heic") || lowerName.endsWith(".gif");
                boolean isVid = mime.startsWith("video/")
                        || lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv")
                        || lowerName.endsWith(".mov") || lowerName.endsWith(".webm");
                boolean isPdf = "application/pdf".equals(mime) || lowerName.endsWith(".pdf");

                iv.setPadding(padPx, padPx, padPx, padPx);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (isImg) {
                    iv.setImageResource(R.drawable.ic_kosh_image);
                    iv.setColorFilter(colSlate);
                } else if (isVid) {
                    iv.setImageResource(R.drawable.ic_kosh_film);
                    iv.setColorFilter(colMauve);
                } else if (mime.startsWith("audio/")) {
                    iv.setImageResource(R.drawable.ic_kosh_music);
                    iv.setColorFilter(colSage);
                } else {
                    iv.setImageResource(R.drawable.ic_kosh_file);
                    iv.setColorFilter(colClay);
                }
                if (!vaultFlinging && (isImg || isVid || isPdf)) {
                    final long itemId = it.id;
                    if (thumbInFlight.add(itemId)) {
                        thumbPool.execute(() -> {
                            try {
                                Bitmap dec = VaultStore.get(VaultActivity.this).loadEncryptedThumbnail(it);
                                if (dec != null) {
                                    thumbMemCache.put(itemId, dec);
                                    justDecodedThumbs.add(itemId);
                                    main.post(() -> {
                                        if (unlocked && adapter != null) {
                                            adapter.notifyDataSetChanged();
                                        }
                                    });
                                }
                            } finally {
                                thumbInFlight.remove(itemId);
                            }
                        });
                    }
                }
            }
        }
    }
}
