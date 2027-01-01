package com.rafif.band9manager;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.rafif.band9manager.Band9Protocol.DeviceCredential;
import com.rafif.band9manager.Band9Protocol.DeviceInfo;
import com.rafif.band9manager.Band9Protocol.DeviceStatus;
import com.rafif.band9manager.Band9Protocol.L1Config;
import com.rafif.band9manager.Band9Protocol.QuickAppItem;
import com.rafif.band9manager.Band9Protocol.RpkInfo;
import com.rafif.band9manager.Band9Protocol.RpkInstallResult;
import com.rafif.band9manager.Band9Protocol.Sha256MatchStatus;
import com.rafif.band9manager.Band9Protocol.StorageInfo;
import com.rafif.band9manager.Band9Protocol.WatchFaceItem;
import com.rafif.band9manager.Band9Session.State;
import com.rafif.band9manager.BatteryStats.AppendResult;
import com.rafif.band9manager.BatteryStats.BatterySnapshot;
import com.rafif.band9manager.BatteryStats.DrainSummary;
import com.rafif.band9manager.TelemetryViews.AppLogoView;
import com.rafif.band9manager.TelemetryViews.BatteryHistoryChartView;
import com.rafif.band9manager.TelemetryViews.StatusPulseDotView;
import com.rafif.band9manager.TelemetryViews.StorageMeterView;
import com.rafif.band9manager.TelemetryViews.WatchFaceThumbView;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Obsidian Instrument OLED 4-tab Operate UI for Xiaomi Smart Band 9.
 * Zero external dependencies, zero emoji, strict craft-floor typography & spacing.
 */
public final class MainActivity extends Activity implements Band9Session.Callback {

    // Palette tokens
    private static final int C_CANVAS = 0xFF0A0E14;
    private static final int C_CARD = 0xFF131922;
    private static final int C_WELL = 0xFF0C1017;
    private static final int C_BORDER = 0xFF252E3D;
    private static final int C_DIVIDER = 0xFF1E2736;
    private static final int C_TEXT_PRI = 0xFFF1F5F9;
    private static final int C_TEXT_SEC = 0xFF8E9BAD;
    private static final int C_CYAN = 0xFF22D3EE;
    private static final int C_INK_CYAN = 0xFF051318;
    private static final int C_EMERALD = 0xFF34D399;
    private static final int C_AMBER = 0xFFFBBF24;
    private static final int C_CORAL = 0xFFF87171;
    private static final int C_VIOLET = 0xFFA78BFA;

    private static final int REQ_PICK_LOG = 1001;
    private static final int REQ_PICK_RPK = 1002;
    private static final int REQ_BT_PERMS = 1003;
    private static final int MAX_LOG_CHARS = 32_000;
    private static final int MAX_RPK_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LOG_BYTES = 64 * 1024 * 1024;
    private static final String URL_CATALOG = "https://raincl-oud.github.io/band9-manager/?tab=catalog";
    private static final String URL_BANDBBS = "https://www.bandbbs.cn/";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Band9FileIO");
        t.setDaemon(true);
        return t;
    });
    private LocalStore store;
    private Band9Session session;

    private DeviceCredential savedCred;
    private RpkInfo pendingRpkToInstall;
    private RpkInfo installingRpk;
    private Sha256MatchStatus pendingRpkHashStatus = Sha256MatchStatus.NO_HASH;
    private boolean pendingRpkVerifyAttempted = false;
    private boolean autoInstallStagedOnConnect = false;
    private boolean pendingConnectAfterPerm = false;
    private boolean suppressNextStopDisconnect = false;

    private State currentState = State.DISCONNECTED;
    private DeviceInfo lastDeviceInfo;
    private DeviceStatus lastBatteryStatus;
    private StorageInfo lastStorageInfo;
    private L1Config lastL1Config;
    private List<QuickAppItem> currentApps = new ArrayList<>();
    private List<WatchFaceItem> currentFaces = new ArrayList<>();
    private List<BatterySnapshot> batteryHistory = new ArrayList<>();
    private final StringBuilder consoleBuf = new StringBuilder();
    private int activeTabIndex = 0;

    // Root & header views
    private LinearLayout rootView;
    private TextView headerSubtitle;
    private StatusPulseDotView statusDot;
    private Button headerConnBtn;
    private LinearLayout helperBanner;
    private TextView helperBannerText;

    // Tab containers & nav
    private View[] tabPages = new View[4];
    private ImageView[] tabIcons = new ImageView[4];
    private TextView[] tabLabels = new TextView[4];

    // Apps tab views
    private TextView appsSummaryText;
    private Button appsRefreshBtn;
    private Button appsInstallBtn;
    private LinearLayout pendingRpkCard;
    private AppLogoView pendingRpkLogoView;
    private TextView pendingRpkText;
    private TextView pendingRpkHashText;
    private TextView pendingRpkHashBadge;
    private Button pendingRpkInstallBtn;
    private Button pendingRpkVerifyBtn;
    private Button pendingRpkDismissBtn;
    private final Map<String, Bitmap> appIconCache = new HashMap<>();
    private LinearLayout transferCard;
    private TextView transferStageText;
    private TextView transferPctText;
    private ProgressBar transferBar;
    private LinearLayout appsListContainer;

    // Faces tab views
    private TextView facesSummaryText;
    private Button facesRefreshBtn;
    private LinearLayout facesListContainer;

    // Device tab views
    private TextView storageStatsText;
    private TextView storageFreeText;
    private StorageMeterView storageMeter;
    private Button storageRefreshBtn;

    private TextView batteryCapText;
    private TextView batteryStatusChip;
    private TextView batteryLastChargeText;
    private TextView batteryDrainText;
    private TextView batteryRuntimeText;
    private TextView batteryMetaText;
    private BatteryHistoryChartView batteryChart;
    private Button batteryRefreshBtn;
    private Button batteryClearBtn;

    private TextView devModelText;
    private TextView devFirmwareText;
    private TextView devSerialText;
    private TextView devL1Text;
    private TextView credSummaryText;
    private Button importLogBtn;
    private Button clearKeyBtn;
    private CheckBox iosAuthCheck;

    // Log tab views
    private LinearLayout probeBody;
    private Button probeToggleBtn;
    private EditText probeTypeInput;
    private EditText probeIdInput;
    private EditText probeHexInput;
    private Button probeSendBtn;
    private TextView consoleText;
    private ScrollView consoleScroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            store = new LocalStore(this);
            savedCred = store.loadCredential();
            batteryHistory = store.loadBatterySnapshots();
            session = new Band9Session(this, this);

            setContentView(buildRootLayout());
            configureSystemBars();
            applyEdgeToEdgeInsets();

            refreshCredentialViews();
            refreshDeviceTelemetryViews();
            renderAppsList(false);
            renderFacesList(false);
            updateConnectionChrome(State.DISCONNECTED, savedCred != null ? "Ready to connect" : "Import Mi Fitness log first");
            appendLog("Band9 Manager ready. Offline mode — zero network permissions.");
            if (savedCred != null) {
                appendLog("Loaded saved key for " + Band9Protocol.redactMac(savedCred.mac)
                        + " (" + savedCred.keys.size() + " key(s)).");
            }
            handleIncomingIntent(getIntent());
        } catch (Throwable t) {
            showStartupErrorFallback(t);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(action)) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(action)) {
            if (Build.VERSION.SDK_INT >= 33) {
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            } else {
                @SuppressWarnings("deprecation")
                Uri legacy = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                uri = legacy;
            }
            if (uri == null && intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
                uri = intent.getClipData().getItemAt(0).getUri();
            }
        }
        if (uri == null) return;
        // Consume immediately so rotation or re-resume never re-imports the same .rpk
        setIntent(new Intent(Intent.ACTION_MAIN));
        selectTab(0);
        handlePickedRpk(uri);
    }

    private void showStartupErrorFallback(Throwable t) {
        StringBuilder sb = new StringBuilder();
        sb.append(t.getClass().getName()).append(": ").append(t.getMessage()).append('\n');
        for (StackTraceElement el : t.getStackTrace()) {
            sb.append("  at ").append(el).append('\n');
        }
        Throwable cause = t.getCause();
        while (cause != null) {
            sb.append("Caused by: ").append(cause.getClass().getName()).append(": ").append(cause.getMessage()).append('\n');
            for (StackTraceElement el : cause.getStackTrace()) {
                sb.append("  at ").append(el).append('\n');
            }
            cause = cause.getCause();
        }
        final String trace = sb.toString();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(C_CANVAS);
        box.setPadding(dp(16), dp(48), dp(16), dp(24));

        TextView head = makeText("Startup Error", 18, C_CORAL, true);
        box.addView(head);

        Button copy = new Button(this);
        copy.setText("Copy Stack Trace");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Band9ManagerCrash", trace));
                Toast.makeText(this, "Stack trace copied", Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(copy);

        ScrollView sv = new ScrollView(this);
        TextView tv = makeMonoText(trace, 11, C_TEXT_PRI);
        tv.setTextIsSelectable(true);
        sv.addView(tv);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(box);
    }

    @Override
    protected void onResume() {
        super.onResume();
        suppressNextStopDisconnect = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations() && !suppressNextStopDisconnect) {
            clearKeepScreenOn();
            if (session != null) {
                session.disconnect("Left app — released Channel 5");
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (!isChangingConfigurations()) {
            clearKeepScreenOn();
            mainHandler.removeCallbacksAndMessages(null);
            ioExecutor.shutdownNow();
            if (session != null) {
                session.destroy();
            }
        }
        super.onDestroy();
    }

    private void configureSystemBars() {
        Window w = getWindow();
        if (w == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
                if (rootView != null) {
                    rootView.post(() -> {
                        try {
                            WindowInsetsController ctrl = w.getInsetsController();
                            if (ctrl != null) {
                                ctrl.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                                ctrl.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                            }
                        } catch (Throwable ignored) {}
                    });
                }
            } else {
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                w.setStatusBarColor(C_CANVAS);
                w.setNavigationBarColor(C_CANVAS);
            }
        } catch (Throwable ignored) {}
    }

    private void applyEdgeToEdgeInsets() {
        rootView.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.ime()
                                | WindowInsets.Type.displayCutout()
                );
                top = sys.top;
                bottom = sys.bottom;
                left = sys.left;
                right = sys.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });
        rootView.requestApplyInsets();
    }

    private void setKeepScreenOn(boolean keepOn) {
        Window w = getWindow();
        if (keepOn) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void clearKeepScreenOn() {
        setKeepScreenOn(false);
    }

    // =========================================================================
    // UI Construction (Obsidian Instrument OLED)
    // =========================================================================

    private View buildRootLayout() {
        rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setBackgroundColor(C_CANVAS);

        // Fixed Top Header
        rootView.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootView.addView(makeDivider());

        // Collapsible HyperOS Channel-5 Helper Banner
        helperBanner = buildHelperBanner();
        rootView.addView(helperBanner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Tab Page Stack
        FrameLayout contentHost = new FrameLayout(this);
        tabPages[0] = buildAppsTab();
        tabPages[1] = buildFacesTab();
        tabPages[2] = buildDeviceTab();
        tabPages[3] = buildLogTab();
        for (int i = 0; i < 4; i++) {
            tabPages[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            contentHost.addView(tabPages[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        rootView.addView(contentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom Navigation Bar (>= 56dp height)
        rootView.addView(makeDivider());
        rootView.addView(buildBottomNav(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));
        updateTabChrome(0);
        return rootView;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(C_CANVAS);
        header.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);

        TextView title = makeText("Band9 Manager", 18, C_TEXT_PRI, true);
        titles.addView(title);

        headerSubtitle = makeText("Disconnected", 12, C_TEXT_SEC, false);
        headerSubtitle.setFontFeatureSettings("tnum");
        headerSubtitle.setSingleLine(true);
        headerSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        titles.addView(headerSubtitle, subLp);

        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Persistent Channel 5 pill
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(roundRect(C_CARD, C_BORDER, dp(1), dp(20)));
        pill.setPadding(dp(10), dp(4), dp(6), dp(4));

        statusDot = new StatusPulseDotView(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        dotLp.rightMargin = dp(6);
        pill.addView(statusDot, dotLp);

        headerConnBtn = makeCompactButton("Connect", C_CYAN, C_INK_CYAN, 0);
        headerConnBtn.setMinHeight(dp(36));
        headerConnBtn.setMinimumWidth(dp(84));
        headerConnBtn.setPadding(dp(12), dp(0), dp(12), dp(0));
        headerConnBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            onHeaderConnectTapped();
        });
        pill.addView(headerConnBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.leftMargin = dp(10);
        header.addView(pill, pillLp);
        return header;
    }

    private LinearLayout buildHelperBanner() {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackgroundColor(C_WELL);
        banner.setPadding(dp(16), dp(8), dp(12), dp(8));

        helperBannerText = makeText(
                "Mi Fitness auto-reconnects every 2–4s and steals Channel 5. Temporarily disable Mi Fitness Nearby Devices permission (or Xiaomi Interconnectivity), manage your Band, then re-enable it.",
                11.5f, C_TEXT_SEC, false
        );
        helperBannerText.setLineSpacing(dp(2), 1f);
        banner.addView(helperBannerText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button appInfoBtn = makeCompactButton("Mi Fitness", C_CARD, C_CYAN, C_BORDER);
        appInfoBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            openMiFitnessAppInfo();
        });
        LinearLayout.LayoutParams biLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        biLp.leftMargin = dp(8);
        banner.addView(appInfoBtn, biLp);
        return banner;
    }

    private void openMiFitnessAppInfo() {
        String[] pkgs = {"com.xiaomi.wearable", "com.xiaomi.health"};
        for (String pkg : pkgs) {
            try {
                getPackageManager().getPackageInfo(pkg, 0);
                Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + pkg));
                startActivity(i);
                return;
            } catch (Throwable ignored) {}
        }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_SETTINGS));
        } catch (Throwable ignored) {}
    }

    private View buildBottomNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(C_CANVAS);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        int[] iconRes = {
                R.drawable.ic_tab_apps,
                R.drawable.ic_tab_faces,
                R.drawable.ic_tab_device,
                R.drawable.ic_tab_log
        };
        String[] titles = {"Apps", "Faces", "Device", "Log"};

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(56));
            item.setClickable(true);
            item.setFocusable(true);
            item.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x2222D3EE), null, roundRect(0xFFFFFFFF, 0, 0, dp(8))));

            ImageView iv = new ImageView(this);
            iv.setImageResource(iconRes[i]);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            tabIcons[i] = iv;
            item.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView tv = makeText(titles[i], 11, C_TEXT_SEC, true);
            LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tvLp.topMargin = dp(3);
            tabLabels[i] = tv;
            item.addView(tv, tvLp);

            MotionHelper.attachPressScale(item);
            item.setOnClickListener(v -> {
                if (idx == activeTabIndex) return;
                MotionHelper.hapticTap(v);
                selectTab(idx);
            });
            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    private void selectTab(int idx) {
        if (idx == activeTabIndex) return;
        int prev = activeTabIndex;
        int dir = idx > prev ? 1 : -1;
        activeTabIndex = idx;
        updateTabChrome(idx);
        MotionHelper.switchTab(tabPages[prev], tabPages[idx], dir);
    }

    private void updateTabChrome(int selected) {
        for (int i = 0; i < 4; i++) {
            int color = i == selected ? C_CYAN : C_TEXT_SEC;
            tabIcons[i].setColorFilter(color);
            tabLabels[i].setTextColor(color);
        }
    }

    // -------------------------------------------------------------------------
    // Tab 1: Apps (QuickApp Manager)
    // -------------------------------------------------------------------------

    private View buildAppsTab() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = makeTabColumn();

        // Top action strip
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);

        appsSummaryText = makeText("0 QuickApps", 14, C_TEXT_PRI, true);
        appsSummaryText.setFontFeatureSettings("tnum");
        strip.addView(appsSummaryText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        appsRefreshBtn = makeCompactButton("Refresh", C_CARD, C_TEXT_PRI, C_BORDER);
        appsRefreshBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            session.refreshQuickApps();
        });
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        rfLp.rightMargin = dp(8);
        strip.addView(appsRefreshBtn, rfLp);

        appsInstallBtn = makeCompactButton("Install .rpk", C_CYAN, C_INK_CYAN, 0);
        appsInstallBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            openDocumentPicker(REQ_PICK_RPK, new String[]{"application/octet-stream", "application/zip", "*/*"});
        });
        strip.addView(appsInstallBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        body.addView(strip, matchWrapMarginBottom(8));

        // Zero-Internet browser shortcuts (leave Channel 5 release active in onStop)
        LinearLayout linkStrip = new LinearLayout(this);
        linkStrip.setOrientation(LinearLayout.HORIZONTAL);
        linkStrip.setGravity(Gravity.CENTER_VERTICAL);

        Button catalogBtn = makeCompactButton("Catalog", C_CARD, C_CYAN, C_BORDER);
        catalogBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            openExternalUrl(URL_CATALOG);
        });
        LinearLayout.LayoutParams catLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        catLp.rightMargin = dp(8);
        linkStrip.addView(catalogBtn, catLp);

        Button bandBbsBtn = makeCompactButton("BandBBS", C_CARD, C_TEXT_SEC, C_BORDER);
        bandBbsBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            openExternalUrl(URL_BANDBBS);
        });
        linkStrip.addView(bandBbsBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        body.addView(linkStrip, matchWrapMarginBottom(12));

        // Staged .rpk card (always stages first across all session states)
        pendingRpkCard = makeCard();
        pendingRpkCard.setVisibility(View.GONE);

        LinearLayout pendingHeadRow = new LinearLayout(this);
        pendingHeadRow.setOrientation(LinearLayout.HORIZONTAL);
        pendingHeadRow.setGravity(Gravity.CENTER_VERTICAL);

        pendingRpkLogoView = new AppLogoView(this);
        LinearLayout.LayoutParams pLogoLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        pLogoLp.rightMargin = dp(12);
        pendingHeadRow.addView(pendingRpkLogoView, pLogoLp);

        LinearLayout pendingTextCol = new LinearLayout(this);
        pendingTextCol.setOrientation(LinearLayout.VERTICAL);
        pendingRpkText = makeText("", 13, C_TEXT_PRI, true);
        pendingRpkText.setLineSpacing(dp(2), 1f);
        pendingTextCol.addView(pendingRpkText);

        LinearLayout hashRow = new LinearLayout(this);
        hashRow.setOrientation(LinearLayout.HORIZONTAL);
        hashRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrLp.topMargin = dp(5);
        pendingRpkHashText = makeMonoText("SHA-256: \u2014", 11.5f, C_TEXT_SEC);
        pendingRpkHashText.setSingleLine(true);
        pendingRpkHashText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        hashRow.addView(pendingRpkHashText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pendingRpkHashBadge = makeChip("", C_TEXT_SEC);
        pendingRpkHashBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hbLp.leftMargin = dp(8);
        hashRow.addView(pendingRpkHashBadge, hbLp);
        pendingTextCol.addView(hashRow, hrLp);

        pendingHeadRow.addView(pendingTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pendingRpkCard.addView(pendingHeadRow);

        LinearLayout pendingActions = new LinearLayout(this);
        pendingActions.setOrientation(LinearLayout.HORIZONTAL);
        pendingActions.setPadding(0, dp(10), 0, 0);
        pendingRpkInstallBtn = makeCompactButton("Connect & Install", C_CYAN, C_INK_CYAN, 0);
        pendingRpkInstallBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            onStagedRpkInstallTapped();
        });
        pendingActions.addView(pendingRpkInstallBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

        pendingRpkVerifyBtn = makeCompactButton("Verify Clipboard", C_WELL, C_CYAN, C_BORDER);
        pendingRpkVerifyBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            verifyStagedRpkClipboard();
        });
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        verLp.leftMargin = dp(8);
        pendingActions.addView(pendingRpkVerifyBtn, verLp);

        pendingRpkDismissBtn = makeCompactButton("Dismiss", C_WELL, C_TEXT_SEC, C_BORDER);
        pendingRpkDismissBtn.setOnClickListener(v -> {
            pendingRpkToInstall = null;
            pendingRpkHashStatus = Sha256MatchStatus.NO_HASH;
            pendingRpkVerifyAttempted = false;
            autoInstallStagedOnConnect = false;
            refreshPendingRpkCard();
        });
        LinearLayout.LayoutParams disLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        disLp.leftMargin = dp(8);
        pendingActions.addView(pendingRpkDismissBtn, disLp);
        pendingRpkCard.addView(pendingActions);
        body.addView(pendingRpkCard, matchWrapMarginBottom(12));

        // Transfer progress card
        transferCard = makeCard();
        transferCard.setVisibility(View.GONE);
        LinearLayout trRow = new LinearLayout(this);
        trRow.setOrientation(LinearLayout.HORIZONTAL);
        transferStageText = makeText("Preparing RPK", 13, C_TEXT_PRI, true);
        trRow.addView(transferStageText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        transferPctText = makeText("0%", 13, C_CYAN, true);
        transferPctText.setFontFeatureSettings("tnum");
        trRow.addView(transferPctText);
        transferCard.addView(trRow);

        transferBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        transferBar.setMax(100);
        transferBar.setProgressTintList(ColorStateList.valueOf(C_CYAN));
        transferBar.setProgressBackgroundTintList(ColorStateList.valueOf(C_WELL));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.topMargin = dp(10);
        transferCard.addView(transferBar, pbLp);
        body.addView(transferCard, matchWrapMarginBottom(12));

        // QuickApp card container
        appsListContainer = new LinearLayout(this);
        appsListContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(appsListContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sv.addView(body);
        return sv;
    }

    private void renderAppsList(boolean freshFetch) {
        appsListContainer.removeAllViews();
        int customCount = 0;
        for (QuickAppItem a : currentApps) {
            if (a.canRemove) customCount++;
        }
        if (currentState == State.DISCONNECTED && currentApps.isEmpty()) {
            appsSummaryText.setText("QuickApps");
            appsListContainer.addView(makeEmptyCard(
                    "Not connected",
                    "Connect to Band 9 to list installed QuickApps, or tap Install .rpk to stage a package first."
            ));
            return;
        }
        appsSummaryText.setText(String.format(Locale.US, "%d QuickApps · %d removable", currentApps.size(), customCount));
        if (currentApps.isEmpty()) {
            appsListContainer.addView(makeEmptyCard(
                    "No QuickApps installed",
                    "Use Install .rpk above to sideload a Xiaomi Vela QuickApp."
            ));
            return;
        }
        for (int i = 0; i < currentApps.size(); i++) {
            final QuickAppItem item = currentApps.get(i);
            final LinearLayout card = buildQuickAppCard(item);
            appsListContainer.addView(card, matchWrapMarginBottom(10));
            if (freshFetch) {
                MotionHelper.revealStagger(card, i);
            }
        }
    }

    private LinearLayout buildQuickAppCard(QuickAppItem item) {
        LinearLayout card = makeCard();
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        AppLogoView logoView = new AppLogoView(this);
        logoView.bind(item.displayName(), item.packageName, getCachedAppLogo(item.packageName));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        logoLp.rightMargin = dp(12);
        headerRow.addView(logoView, logoLp);

        LinearLayout metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);

        // Top row: Name + chip
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = makeText(item.displayName(), 15, C_TEXT_PRI, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chip = makeChip(
                item.canRemove ? "CUSTOM" : "SYSTEM",
                item.canRemove ? C_EMERALD : C_TEXT_SEC
        );
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = dp(8);
        top.addView(chip, chipLp);
        metaCol.addView(top);

        // Monospace package ID + tabular version code
        TextView pkg = makeMonoText(item.packageName, 12, C_TEXT_SEC);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pkgLp.topMargin = dp(3);
        metaCol.addView(pkg, pkgLp);

        TextView ver = makeText("vCode " + item.versionCode, 11.5f, C_TEXT_SEC, false);
        ver.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.topMargin = dp(2);
        metaCol.addView(ver, verLp);

        headerRow.addView(metaCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(headerRow);

        // Flat divider inside card (no nested card soup)
        View div = makeDivider();
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dLp.topMargin = dp(10);
        dLp.bottomMargin = dp(10);
        card.addView(div, dLp);

        // Action buttons
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        boolean idleConnected = currentState == State.CONNECTED;

        Button openBtn = makeCompactButton("Open", C_WELL, C_CYAN, C_BORDER);
        openBtn.setEnabled(idleConnected);
        openBtn.setAlpha(idleConnected ? 1f : 0.45f);
        openBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            session.launchQuickApp(item);
        });
        actions.addView(openBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        if (item.canRemove) {
            Button uninstallBtn = makeCompactButton("Uninstall", C_WELL, C_CORAL, C_CORAL);
            uninstallBtn.setEnabled(idleConnected);
            uninstallBtn.setAlpha(idleConnected ? 1f : 0.45f);
            uninstallBtn.setOnClickListener(v -> confirmRemoveQuickApp(item, card, false));
            actions.addView(uninstallBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        } else {
            Button lockedBtn = makeCompactButton("Locked", C_WELL, C_TEXT_SEC, C_BORDER);
            lockedBtn.setEnabled(idleConnected);
            lockedBtn.setAlpha(0.75f);
            lockedBtn.setOnClickListener(v -> {
                MotionHelper.hapticReject(v);
                Toast.makeText(this, "System/locked app (can_remove=false). Long-press Force to override.", Toast.LENGTH_SHORT).show();
            });
            lockedBtn.setOnLongClickListener(v -> {
                if (!idleConnected) return true;
                confirmRemoveQuickApp(item, card, true);
                return true;
            });
            actions.addView(lockedBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

            Button forceBtn = makeCompactButton("Force", C_WELL, C_CORAL, C_BORDER);
            forceBtn.setEnabled(idleConnected);
            forceBtn.setAlpha(idleConnected ? 0.9f : 0.4f);
            forceBtn.setOnClickListener(v -> confirmRemoveQuickApp(item, card, true));
            LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            fLp.leftMargin = dp(8);
            actions.addView(forceBtn, fLp);
        }

        card.addView(actions);
        return card;
    }

    private void confirmRemoveQuickApp(QuickAppItem item, View rowCard, boolean force) {
        if (force) {
            new AlertDialog.Builder(this)
                    .setTitle("Force Uninstall Locked App?")
                    .setMessage(item.displayName() + "\n" + item.packageName
                            + "\n\nBand 9 reports can_remove=false for this package. Force-removing a system QuickApp may break built-in band features.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue to Confirm", (d, w) -> new AlertDialog.Builder(this)
                            .setTitle("Final Confirmation")
                            .setMessage("Send REMOVE_APP (20/3) for locked package " + item.packageName + "?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Force Uninstall", (d2, w2) -> {
                                MotionHelper.hapticConfirm(rootView);
                                MotionHelper.collapseRow(rowCard, () -> session.removeQuickApp(item, true));
                            })
                            .show())
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Uninstall QuickApp?")
                    .setMessage("Remove " + item.displayName() + " (" + item.packageName + ") from Band 9?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Uninstall", (d, w) -> {
                        MotionHelper.hapticConfirm(rootView);
                        MotionHelper.collapseRow(rowCard, () -> session.removeQuickApp(item, false));
                    })
                    .show();
        }
    }

    // -------------------------------------------------------------------------
    // Tab 2: Faces (Watchface Manager)
    // -------------------------------------------------------------------------

    private View buildFacesTab() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = makeTabColumn();

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);

        facesSummaryText = makeText("Watchfaces", 14, C_TEXT_PRI, true);
        facesSummaryText.setFontFeatureSettings("tnum");
        strip.addView(facesSummaryText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        facesRefreshBtn = makeCompactButton("Refresh", C_CARD, C_TEXT_PRI, C_BORDER);
        facesRefreshBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            session.refreshWatchFaces();
        });
        strip.addView(facesRefreshBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        body.addView(strip, matchWrapMarginBottom(12));

        facesListContainer = new LinearLayout(this);
        facesListContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(facesListContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sv.addView(body);
        return sv;
    }

    private void renderFacesList(boolean freshFetch) {
        facesListContainer.removeAllViews();
        if (currentState == State.DISCONNECTED && currentFaces.isEmpty()) {
            facesSummaryText.setText("Watchfaces");
            facesListContainer.addView(makeEmptyCard(
                    "Not connected",
                    "Connect to Band 9 to inspect installed watchfaces, switch the active face, or delete custom watchfaces."
            ));
            return;
        }
        int removable = 0;
        for (WatchFaceItem f : currentFaces) {
            if (f.canRemove && !f.isCurrent) removable++;
        }
        facesSummaryText.setText(String.format(Locale.US, "%d Watchfaces · %d deletable", currentFaces.size(), removable));
        if (currentFaces.isEmpty()) {
            facesListContainer.addView(makeEmptyCard("No watchfaces returned", "Pull Refresh to query WatchFace list (4/0) again."));
            return;
        }
        for (int i = 0; i < currentFaces.size(); i++) {
            final WatchFaceItem item = currentFaces.get(i);
            final LinearLayout card = buildWatchFaceCard(item);
            facesListContainer.addView(card, matchWrapMarginBottom(10));
            if (freshFetch) {
                MotionHelper.revealStagger(card, i);
            }
        }
    }

    private LinearLayout buildWatchFaceCard(WatchFaceItem item) {
        LinearLayout card = makeCard();
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        WatchFaceThumbView thumbView = new WatchFaceThumbView(this);
        thumbView.bind(item.id, item.displayName(), item.isCurrent, item.canRemove);
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(dp(34), dp(62));
        thumbLp.rightMargin = dp(12);
        headerRow.addView(thumbView, thumbLp);

        LinearLayout metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = makeText(item.displayName(), 15, C_TEXT_PRI, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (item.isCurrent) {
            TextView activeChip = makeChip("ACTIVE", C_VIOLET);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(6);
            top.addView(activeChip, lp);
        }
        TextView typeChip = makeChip(
                item.canRemove ? "CUSTOM" : "SYSTEM",
                item.canRemove ? C_EMERALD : C_TEXT_SEC
        );
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = dp(6);
        top.addView(typeChip, tLp);
        metaCol.addView(top);

        TextView idTv = makeMonoText(item.id, 12, C_TEXT_SEC);
        idTv.setSingleLine(true);
        idTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams idLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        idLp.topMargin = dp(4);
        metaCol.addView(idTv, idLp);

        // Hide version chip when omitted on wire
        if (item.versionCode != null) {
            TextView ver = makeText("v" + item.versionCode, 11.5f, C_TEXT_SEC, false);
            ver.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vLp.topMargin = dp(2);
            metaCol.addView(ver, vLp);
        }

        headerRow.addView(metaCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(headerRow);

        View div = makeDivider();
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dLp.topMargin = dp(10);
        dLp.bottomMargin = dp(10);
        card.addView(div, dLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        boolean idleConnected = currentState == State.CONNECTED;
        Button setBtn = makeCompactButton(item.isCurrent ? "Active" : "Set Active",
                item.isCurrent ? C_WELL : C_CYAN,
                item.isCurrent ? C_VIOLET : C_INK_CYAN,
                item.isCurrent ? C_BORDER : 0);
        setBtn.setEnabled(idleConnected && !item.isCurrent);
        setBtn.setAlpha((idleConnected && !item.isCurrent) ? 1f : 0.6f);
        setBtn.setOnClickListener(v -> {
            MotionHelper.hapticConfirm(v);
            session.setWatchFace(item);
        });
        actions.addView(setBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // Hard safety block: active or non-removable watchfaces can NEVER be deleted
        boolean canDelete = idleConnected && !item.isCurrent && item.canRemove;
        Button delBtn = makeCompactButton("Delete", C_WELL, canDelete ? C_CORAL : C_TEXT_SEC,
                canDelete ? C_CORAL : C_BORDER);
        delBtn.setEnabled(canDelete);
        delBtn.setAlpha(canDelete ? 1f : 0.4f);
        delBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Delete Watchface?")
                .setMessage("Remove " + item.displayName() + " (" + item.id + ") from Band 9?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    MotionHelper.hapticConfirm(rootView);
                    MotionHelper.collapseRow(card, () -> session.removeWatchFace(item));
                })
                .show());
        actions.addView(delBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

        card.addView(actions);
        return card;
    }

    // -------------------------------------------------------------------------
    // Tab 3: Device (Storage, Battery Health, Hardware & Credentials)
    // -------------------------------------------------------------------------

    private View buildDeviceTab() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = makeTabColumn();

        // Storage Card
        LinearLayout storageCard = makeCard();
        LinearLayout stHead = new LinearLayout(this);
        stHead.setOrientation(LinearLayout.HORIZONTAL);
        stHead.setGravity(Gravity.CENTER_VERTICAL);
        stHead.addView(makeText("Storage", 15, C_TEXT_PRI, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        storageRefreshBtn = makeCompactButton("Refresh", C_WELL, C_TEXT_PRI, C_BORDER);
        storageRefreshBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            session.refreshDeviceStatus();
        });
        stHead.addView(storageRefreshBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        storageCard.addView(stHead);

        storageStatsText = makeText("\u2014", 13, C_TEXT_PRI, true);
        storageStatsText.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ssLp.topMargin = dp(10);
        storageCard.addView(storageStatsText, ssLp);

        storageMeter = new StorageMeterView(this);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        smLp.topMargin = dp(8);
        storageCard.addView(storageMeter, smLp);

        storageFreeText = makeText("Connect to read Band 9 storage (2/62)", 12, C_TEXT_SEC, false);
        storageFreeText.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams sfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sfLp.topMargin = dp(6);
        storageCard.addView(storageFreeText, sfLp);
        body.addView(storageCard, matchWrapMarginBottom(12));

        // Battery & Honest Health Card
        LinearLayout batCard = makeCard();
        LinearLayout batHead = new LinearLayout(this);
        batHead.setOrientation(LinearLayout.HORIZONTAL);
        batHead.setGravity(Gravity.CENTER_VERTICAL);
        batHead.addView(makeText("Battery & Local Health", 15, C_TEXT_PRI, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        batteryStatusChip = makeChip("UNKNOWN", C_TEXT_SEC);
        batHead.addView(batteryStatusChip);
        batCard.addView(batHead);

        LinearLayout batMetrics = new LinearLayout(this);
        batMetrics.setOrientation(LinearLayout.HORIZONTAL);
        batMetrics.setPadding(0, dp(10), 0, dp(8));

        LinearLayout col1 = makeMetricCell("Charge");
        batteryCapText = makeText("\u2014", 20, C_TEXT_PRI, true);
        batteryCapText.setFontFeatureSettings("tnum");
        col1.addView(batteryCapText, 0);
        batMetrics.addView(col1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout col2 = makeMetricCell("Avg drain");
        batteryDrainText = makeText("\u2014", 16, C_CYAN, true);
        batteryDrainText.setFontFeatureSettings("tnum");
        col2.addView(batteryDrainText, 0);
        batMetrics.addView(col2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout col3 = makeMetricCell("Est. runtime");
        batteryRuntimeText = makeText("\u2014", 16, C_EMERALD, true);
        batteryRuntimeText.setFontFeatureSettings("tnum");
        col3.addView(batteryRuntimeText, 0);
        batMetrics.addView(col3, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        batCard.addView(batMetrics);

        batteryLastChargeText = makeText("Last charge: \u2014", 12, C_TEXT_SEC, false);
        batteryLastChargeText.setFontFeatureSettings("tnum");
        batCard.addView(batteryLastChargeText);

        batteryMetaText = makeText("", 11.5f, C_TEXT_SEC, false);
        batteryMetaText.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams bmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bmLp.topMargin = dp(2);
        batCard.addView(batteryMetaText, bmLp);

        // Chart inside flat inset well
        LinearLayout chartWell = new LinearLayout(this);
        chartWell.setOrientation(LinearLayout.VERTICAL);
        chartWell.setBackground(roundRect(C_WELL, C_DIVIDER, dp(1), dp(10)));
        chartWell.setPadding(dp(8), dp(8), dp(8), dp(6));
        batteryChart = new BatteryHistoryChartView(this);
        chartWell.addView(batteryChart, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(128)));
        LinearLayout.LayoutParams cwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cwLp.topMargin = dp(10);
        batCard.addView(chartWell, cwLp);

        TextView honestNote = makeText(
                "Estimated from local sessions (firmware does not report chemical health %)",
                11, C_TEXT_SEC, false
        );
        LinearLayout.LayoutParams hnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hnLp.topMargin = dp(8);
        batCard.addView(honestNote, hnLp);

        LinearLayout batActions = new LinearLayout(this);
        batActions.setOrientation(LinearLayout.HORIZONTAL);
        batActions.setPadding(0, dp(10), 0, 0);
        batteryRefreshBtn = makeCompactButton("Refresh", C_WELL, C_CYAN, C_BORDER);
        batteryRefreshBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            session.refreshDeviceStatus();
        });
        batActions.addView(batteryRefreshBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)));
        batteryClearBtn = makeCompactButton("Clear History", C_WELL, C_TEXT_SEC, C_BORDER);
        batteryClearBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Clear Battery History?")
                .setMessage("Delete all local battery snapshots stored on this phone?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (d, w) -> {
                    batteryHistory.clear();
                    store.clearBatterySnapshots();
                    refreshDeviceTelemetryViews();
                })
                .show());
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        bcLp.leftMargin = dp(8);
        batActions.addView(batteryClearBtn, bcLp);
        batCard.addView(batActions);
        body.addView(batCard, matchWrapMarginBottom(12));

        // Hardware & Credentials Card
        LinearLayout devCard = makeCard();
        devCard.addView(makeText("Device & Credentials", 15, C_TEXT_PRI, true));
        View d0 = makeDivider();
        LinearLayout.LayoutParams d0Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        d0Lp.topMargin = dp(8);
        d0Lp.bottomMargin = dp(8);
        devCard.addView(d0, d0Lp);

        devModelText = addKvRow(devCard, "Model", "\u2014", false);
        devFirmwareText = addKvRow(devCard, "Firmware", "\u2014", true);
        devSerialText = addKvRow(devCard, "Serial", "\u2014", true);
        devL1Text = addKvRow(devCard, "L1 Link", "\u2014", true);
        credSummaryText = addKvRow(devCard, "Saved key", "None", true);

        iosAuthCheck = new CheckBox(this);
        iosAuthCheck.setText("Force iOS PhoneInfo auth fallback");
        iosAuthCheck.setTextColor(C_TEXT_SEC);
        iosAuthCheck.setTextSize(12.5f);
        iosAuthCheck.setButtonTintList(ColorStateList.valueOf(C_CYAN));
        iosAuthCheck.setChecked(store.isForceIosAuth());
        iosAuthCheck.setOnCheckedChangeListener((btn, checked) -> store.setForceIosAuth(checked));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(8);
        devCard.addView(iosAuthCheck, cbLp);

        LinearLayout credBtns = new LinearLayout(this);
        credBtns.setOrientation(LinearLayout.HORIZONTAL);
        credBtns.setPadding(0, dp(10), 0, 0);
        importLogBtn = makeCompactButton("Import Log", C_CYAN, C_INK_CYAN, 0);
        importLogBtn.setOnClickListener(v -> {
            MotionHelper.hapticTap(v);
            openDocumentPicker(REQ_PICK_LOG, new String[]{"application/zip", "application/gzip", "text/plain", "*/*"});
        });
        credBtns.addView(importLogBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        clearKeyBtn = makeCompactButton("Clear Key", C_WELL, C_CORAL, C_BORDER);
        clearKeyBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Clear Saved Key?")
                .setMessage("Remove the stored Mi Fitness auth key from this phone? You can re-import the log anytime.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (d, w) -> {
                    session.disconnect("Cleared saved credential");
                    store.clearCredential();
                    savedCred = null;
                    refreshCredentialViews();
                    updateConnectionChrome(State.DISCONNECTED, "Import Mi Fitness log first");
                })
                .show());
        LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        ckLp.leftMargin = dp(8);
        credBtns.addView(clearKeyBtn, ckLp);
        devCard.addView(credBtns);
        body.addView(devCard, matchWrapMarginBottom(12));

        sv.addView(body);
        return sv;
    }

    private void refreshCredentialViews() {
        if (savedCred == null) {
            credSummaryText.setText("None");
            clearKeyBtn.setEnabled(false);
            clearKeyBtn.setAlpha(0.45f);
        } else {
            String label = (!savedCred.name.isEmpty() ? savedCred.name + " · " : "")
                    + Band9Protocol.redactMac(savedCred.mac)
                    + " (" + savedCred.keys.size() + " key" + (savedCred.keys.size() == 1 ? "" : "s") + ")";
            credSummaryText.setText(label);
            clearKeyBtn.setEnabled(true);
            clearKeyBtn.setAlpha(1f);
        }
    }

    private void refreshDeviceTelemetryViews() {
        // Storage
        if (lastStorageInfo != null) {
            storageStatsText.setText(String.format(
                    Locale.US, "%s / %s used",
                    Band9Protocol.formatBytes(lastStorageInfo.usedBytes),
                    Band9Protocol.formatBytes(lastStorageInfo.totalBytes)
            ));
            storageFreeText.setText(String.format(
                    Locale.US, "%s free (%.0f%% used)",
                    Band9Protocol.formatBytes(lastStorageInfo.freeBytes),
                    lastStorageInfo.usedRatio * 100.0
            ));
            storageMeter.setRatio(lastStorageInfo.usedRatio, true);
        } else {
            storageStatsText.setText("\u2014");
            storageFreeText.setText("Connect to read Band 9 storage (2/62)");
            storageMeter.setRatio(0.0, false);
        }

        // Device info
        if (lastDeviceInfo != null) {
            String m = lastDeviceInfo.model.isEmpty() ? "\u2014" : lastDeviceInfo.model;
            if (!lastDeviceInfo.productDevice.isEmpty()) m += " (" + lastDeviceInfo.productDevice + ")";
            devModelText.setText(m);
            devFirmwareText.setText(lastDeviceInfo.firmwareVersion.isEmpty() ? "\u2014" : lastDeviceInfo.firmwareVersion);
            devSerialText.setText(Band9Protocol.redactSerial(lastDeviceInfo.serialNumber));
        } else {
            devModelText.setText("\u2014");
            devFirmwareText.setText("\u2014");
            devSerialText.setText("\u2014");
        }
        devL1Text.setText(lastL1Config != null
                ? ("v" + lastL1Config.version + " · " + lastL1Config.maxPdu + " B PDU")
                : "\u2014");

        // Battery live status
        if (lastBatteryStatus != null) {
            batteryCapText.setText(lastBatteryStatus.capacity + "%");
            int chipColor = lastBatteryStatus.chargeStatus == Band9Protocol.CHARGE_CHARGING ? C_AMBER
                    : (lastBatteryStatus.chargeStatus == Band9Protocol.CHARGE_FULL ? C_EMERALD
                    : (lastBatteryStatus.capacity <= 15 ? C_CORAL : C_CYAN));
            batteryStatusChip.setText(lastBatteryStatus.chargeStatusLabel());
            styleChip(batteryStatusChip, chipColor);
            if (lastBatteryStatus.lastChargeTs > 0L) {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
                batteryLastChargeText.setText("Last charge: " + sdf.format(new Date(lastBatteryStatus.lastChargeTs * 1000L)));
            } else {
                batteryLastChargeText.setText("Last charge: \u2014");
            }
        } else {
            batteryCapText.setText("\u2014");
            batteryStatusChip.setText("UNKNOWN");
            styleChip(batteryStatusChip, C_TEXT_SEC);
            batteryLastChargeText.setText("Last charge: \u2014");
        }

        // Honest discharge summary
        DrainSummary sum = BatteryStats.computeDrainSummary(batteryHistory);
        if (sum.hasEstimate && sum.fromLastCharge) {
            batteryDrainText.setText(String.format(Locale.US, "%.1f%%/d", sum.drainPctPerDay));
            batteryRuntimeText.setText(String.format(Locale.US, "%.1f d", sum.estimatedFullDays));
            String agoStr = sum.spanSec >= 48L * 3600L
                    ? String.format(Locale.US, "%.1fd", sum.spanSec / 86400.0)
                    : String.format(Locale.US, "%.0fh", sum.spanSec / 3600.0);
            batteryMetaText.setText(String.format(
                    Locale.US, "Est. from last charge (%s ago \u00B7 100%% \u2192 %d%%)",
                    agoStr, sum.endCapacity
            ));
        } else if (sum.hasEstimate) {
            batteryDrainText.setText(String.format(Locale.US, "%.1f%%/d", sum.drainPctPerDay));
            batteryRuntimeText.setText(String.format(Locale.US, "%.1f d", sum.estimatedFullDays));
            batteryMetaText.setText(String.format(
                    Locale.US, "%d snapshots · latest cycle %.1fh (%d%% -> %d%%)",
                    batteryHistory.size(), sum.spanSec / 3600.0, sum.startCapacity, sum.endCapacity
            ));
        } else if (sum.insufficientDrop) {
            batteryDrainText.setText("\u2014");
            batteryRuntimeText.setText("\u2014");
            batteryMetaText.setText(String.format(
                    Locale.US, "%d snapshots · no net drop over %.1fh yet",
                    batteryHistory.size(), sum.spanSec / 3600.0
            ));
        } else {
            batteryDrainText.setText("\u2014");
            batteryRuntimeText.setText("\u2014");
            batteryMetaText.setText(String.format(
                    Locale.US, "%d/%d snapshots · need >= 2h discharging cycle to estimate",
                    batteryHistory.size(), BatteryStats.MAX_SNAPSHOTS
            ));
        }
        batteryChart.setSnapshots(batteryHistory);
    }

    // -------------------------------------------------------------------------
    // Tab 4: Log (Raw Protobuf Probe + Redacted Console)
    // -------------------------------------------------------------------------

    private View buildLogTab() {
        LinearLayout col = makeTabColumn();

        // Collapsible Raw Protobuf Probe card
        LinearLayout probeCard = makeCard();
        LinearLayout pHead = new LinearLayout(this);
        pHead.setOrientation(LinearLayout.HORIZONTAL);
        pHead.setGravity(Gravity.CENTER_VERTICAL);
        pHead.addView(makeText("Raw Protobuf Probe", 14, C_TEXT_PRI, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        probeToggleBtn = makeCompactButton("Expand", C_WELL, C_CYAN, C_BORDER);
        probeToggleBtn.setOnClickListener(v -> {
            boolean show = probeBody.getVisibility() != View.VISIBLE;
            probeBody.setVisibility(show ? View.VISIBLE : View.GONE);
            probeToggleBtn.setText(show ? "Collapse" : "Expand");
        });
        pHead.addView(probeToggleBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        probeCard.addView(pHead);

        probeBody = new LinearLayout(this);
        probeBody.setOrientation(LinearLayout.VERTICAL);
        probeBody.setVisibility(View.GONE);
        probeBody.setPadding(0, dp(10), 0, 0);

        LinearLayout numRow = new LinearLayout(this);
        numRow.setOrientation(LinearLayout.HORIZONTAL);
        probeTypeInput = makeInput("type (e.g. 2)", InputType.TYPE_CLASS_NUMBER);
        probeIdInput = makeInput("id (e.g. 90)", InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        tLp.rightMargin = dp(8);
        numRow.addView(probeTypeInput, tLp);
        numRow.addView(probeIdInput, new LinearLayout.LayoutParams(0, dp(42), 1f));
        probeBody.addView(numRow);

        probeHexInput = makeInput("optional extra hex fields (e.g. 22 02 08 01)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        probeHexInput.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams hxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        hxLp.topMargin = dp(8);
        probeBody.addView(probeHexInput, hxLp);

        probeSendBtn = makeCompactButton("Send Probe", C_CYAN, C_INK_CYAN, 0);
        probeSendBtn.setOnClickListener(v -> onSendProbeTapped());
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        psLp.topMargin = dp(8);
        probeBody.addView(probeSendBtn, psLp);
        probeCard.addView(probeBody);
        col.addView(probeCard, matchWrapMarginBottom(10));

        // Console header buttons
        LinearLayout cHead = new LinearLayout(this);
        cHead.setOrientation(LinearLayout.HORIZONTAL);
        cHead.setGravity(Gravity.CENTER_VERTICAL);
        cHead.addView(makeText("Console", 14, C_TEXT_PRI, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button copyBtn = makeCompactButton("Copy Log", C_CARD, C_TEXT_PRI, C_BORDER);
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Band9Manager Log", consoleBuf.toString()));
                Toast.makeText(this, "Copied redacted log", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        cpLp.rightMargin = dp(8);
        cHead.addView(copyBtn, cpLp);

        Button clearBtn = makeCompactButton("Clear", C_CARD, C_TEXT_SEC, C_BORDER);
        clearBtn.setOnClickListener(v -> {
            consoleBuf.setLength(0);
            consoleText.setText("");
        });
        cHead.addView(clearBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        col.addView(cHead, matchWrapMarginBottom(8));

        // Console well (never animate log appends)
        consoleScroll = new ScrollView(this);
        consoleScroll.setBackground(roundRect(C_WELL, C_BORDER, dp(1), dp(12)));
        consoleScroll.setPadding(dp(12), dp(10), dp(12), dp(10));
        consoleText = makeMonoText("", 11, C_TEXT_PRI);
        consoleText.setTextIsSelectable(true);
        consoleText.setLineSpacing(dp(2), 1f);
        consoleScroll.addView(consoleText, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(consoleScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return col;
    }

    private void onSendProbeTapped() {
        String tStr = probeTypeInput.getText().toString().trim();
        String iStr = probeIdInput.getText().toString().trim();
        if (tStr.isEmpty() || iStr.isEmpty()) {
            Toast.makeText(this, "Enter numeric WearPacket type and id.", Toast.LENGTH_SHORT).show();
            return;
        }
        int type;
        int id;
        byte[] extra;
        try {
            type = Integer.parseInt(tStr);
            id = Integer.parseInt(iStr);
            extra = Band9Protocol.parseHexStrict(probeHexInput.getText().toString());
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }
        MotionHelper.hapticTap(probeSendBtn);
        session.sendRawProbe(type, id, extra);
    }

    // =========================================================================
    // Connection, Permissions & SAF Document Pickers
    // =========================================================================

    private void openExternalUrl(String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        // Intentionally do NOT set suppressNextStopDisconnect so leaving releases Channel 5
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No browser app available to open " + url, Toast.LENGTH_LONG).show();
        }
    }

    private void verifyStagedRpkClipboard() {
        if (pendingRpkToInstall == null) return;
        String clipText = "";
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (cs != null) clipText = cs.toString();
        }
        pendingRpkVerifyAttempted = true;
        pendingRpkHashStatus = Band9Protocol.compareSha256Text(pendingRpkToInstall.sha256Hex, clipText);
        if (pendingRpkHashStatus == Sha256MatchStatus.MATCH) {
            MotionHelper.hapticConfirm(rootView);
            Toast.makeText(this, "SHA-256 verified against clipboard.", Toast.LENGTH_SHORT).show();
        } else if (pendingRpkHashStatus == Sha256MatchStatus.MISMATCH) {
            autoInstallStagedOnConnect = false;
            MotionHelper.hapticReject(rootView);
            Toast.makeText(this, "WARNING: SHA-256 mismatch with clipboard!", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "No 64-char SHA-256 hash found in clipboard.", Toast.LENGTH_SHORT).show();
        }
        refreshPendingRpkCard();
    }

    private void onStagedRpkInstallTapped() {
        if (pendingRpkToInstall == null) return;
        if (pendingRpkHashStatus == Sha256MatchStatus.MISMATCH) {
            new AlertDialog.Builder(this)
                    .setTitle("SHA-256 Mismatch Warning")
                    .setMessage("The clipboard SHA-256 does NOT match this .rpk file.\n\nPackage: "
                            + pendingRpkToInstall.packageName
                            + "\nFile hash: " + Band9Protocol.truncateSha256(pendingRpkToInstall.sha256Hex)
                            + "\n\nThe file may be corrupted or from a different release. Only proceed if you trust it.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Install Anyway", (d, w) -> {
                        MotionHelper.hapticConfirm(rootView);
                        proceedInstallStagedRpk();
                    })
                    .show();
            return;
        }
        proceedInstallStagedRpk();
    }

    private void proceedInstallStagedRpk() {
        if (pendingRpkToInstall == null) return;
        if (currentState == State.CONNECTED) {
            installingRpk = pendingRpkToInstall;
            session.installRpk(pendingRpkToInstall);
        } else if (currentState == State.DISCONNECTED) {
            autoInstallStagedOnConnect = true;
            startConnectWithOptionalRpk(pendingRpkToInstall);
        }
    }

    private void refreshPendingRpkCard() {
        if (pendingRpkCard == null) return;
        if (pendingRpkToInstall == null) {
            pendingRpkCard.setVisibility(View.GONE);
            return;
        }
        pendingRpkCard.setVisibility(View.VISIBLE);
        if (pendingRpkLogoView != null) {
            Bitmap stagedBmp = getCachedAppLogo(pendingRpkToInstall.packageName);
            if (stagedBmp == null && pendingRpkToInstall.iconBytes != null) {
                stagedBmp = decodeBoundedIcon(pendingRpkToInstall.iconBytes);
                if (stagedBmp != null) {
                    appIconCache.put(pendingRpkToInstall.packageName.toLowerCase(Locale.US), stagedBmp);
                }
            }
            pendingRpkLogoView.bind(pendingRpkToInstall.packageName, pendingRpkToInstall.packageName, stagedBmp);
        }
        pendingRpkText.setText(String.format(
                Locale.US,
                "Staged: %s v%s (code %d \u00B7 %s)",
                pendingRpkToInstall.packageName,
                pendingRpkToInstall.versionName,
                pendingRpkToInstall.versionCode,
                Band9Protocol.formatBytes(pendingRpkToInstall.rawBytes.length)
        ));
        pendingRpkHashText.setText("SHA-256: " + Band9Protocol.truncateSha256(pendingRpkToInstall.sha256Hex));

        if (pendingRpkHashStatus == Sha256MatchStatus.MATCH) {
            pendingRpkHashBadge.setVisibility(View.VISIBLE);
            pendingRpkHashBadge.setText("VERIFIED");
            styleChip(pendingRpkHashBadge, C_EMERALD);
        } else if (pendingRpkHashStatus == Sha256MatchStatus.MISMATCH) {
            pendingRpkHashBadge.setVisibility(View.VISIBLE);
            pendingRpkHashBadge.setText("MISMATCH");
            styleChip(pendingRpkHashBadge, C_CORAL);
        } else if (pendingRpkVerifyAttempted) {
            pendingRpkHashBadge.setVisibility(View.VISIBLE);
            pendingRpkHashBadge.setText("NO HASH");
            styleChip(pendingRpkHashBadge, C_AMBER);
        } else {
            pendingRpkHashBadge.setVisibility(View.GONE);
        }

        boolean canVerify = currentState != State.TRANSFERRING;
        boolean canDismiss = currentState != State.TRANSFERRING;
        pendingRpkVerifyBtn.setEnabled(canVerify);
        pendingRpkVerifyBtn.setAlpha(canVerify ? 1f : 0.45f);
        pendingRpkDismissBtn.setEnabled(canDismiss);
        pendingRpkDismissBtn.setAlpha(canDismiss ? 1f : 0.45f);

        switch (currentState) {
            case CONNECTED:
                pendingRpkInstallBtn.setText("Install Now");
                pendingRpkInstallBtn.setEnabled(true);
                pendingRpkInstallBtn.setAlpha(1f);
                styleButton(pendingRpkInstallBtn, C_CYAN, C_INK_CYAN, 0);
                break;
            case CONNECTING:
                pendingRpkInstallBtn.setText("Connecting\u2026");
                pendingRpkInstallBtn.setEnabled(false);
                pendingRpkInstallBtn.setAlpha(0.6f);
                styleButton(pendingRpkInstallBtn, C_WELL, C_AMBER, C_AMBER);
                break;
            case TRANSFERRING:
                pendingRpkInstallBtn.setText("Installing\u2026");
                pendingRpkInstallBtn.setEnabled(false);
                pendingRpkInstallBtn.setAlpha(0.6f);
                styleButton(pendingRpkInstallBtn, C_WELL, C_CYAN, C_BORDER);
                break;
            default:
                pendingRpkInstallBtn.setText("Connect & Install");
                pendingRpkInstallBtn.setEnabled(true);
                pendingRpkInstallBtn.setAlpha(1f);
                styleButton(pendingRpkInstallBtn, C_CYAN, C_INK_CYAN, 0);
                break;
        }
    }

    private void onHeaderConnectTapped() {
        if (currentState == State.DISCONNECTED) {
            startConnectWithOptionalRpk(null);
        } else {
            autoInstallStagedOnConnect = false;
            session.disconnect("Disconnected by user — released Channel 5");
        }
    }

    private void startConnectWithOptionalRpk(RpkInfo rpkToInstall) {
        if (savedCred == null) {
            autoInstallStagedOnConnect = false;
            Toast.makeText(this, "Import a Mi Fitness log in the Device tab first.", Toast.LENGTH_LONG).show();
            selectTab(2);
            return;
        }
        if (!hasBluetoothPermissions()) {
            pendingConnectAfterPerm = true;
            if (rpkToInstall != null) pendingRpkToInstall = rpkToInstall;
            suppressNextStopDisconnect = true;
            try {
                requestPermissions(new String[]{
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_SCAN
                }, REQ_BT_PERMS);
            } catch (Throwable t) {
                suppressNextStopDisconnect = false;
                autoInstallStagedOnConnect = false;
                Toast.makeText(this, "Grant Bluetooth permission in Android Settings.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (Band9Protocol.isSuffixMac(savedCred.mac)) {
            DeviceCredential resolved = Band9Protocol.resolveSuffixCredential(savedCred, Band9Session.getBondedMacs(this));
            if (!Band9Protocol.isSuffixMac(resolved.mac)) {
                savedCred = resolved;
                store.saveCredential(resolved);
                refreshCredentialViews();
                appendLog("Resolved bonded MAC for " + Band9Protocol.redactMac(resolved.mac));
            }
        }
        // Keep pendingRpkToInstall staged until INSTALL_SUCCESS or explicit Dismiss
        session.connect(savedCred, store.isForceIosAuth());
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void openDocumentPicker(int requestCode, String[] mimeTypes) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        suppressNextStopDisconnect = true;
        try {
            startActivityForResult(intent, requestCode);
        } catch (ActivityNotFoundException e) {
            suppressNextStopDisconnect = false;
            Toast.makeText(this, "No document picker available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BT_PERMS) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            boolean shouldConnect = pendingConnectAfterPerm;
            pendingConnectAfterPerm = false;
            if (granted && shouldConnect) {
                if (savedCred != null && Band9Protocol.isSuffixMac(savedCred.mac)) {
                    DeviceCredential resolved = Band9Protocol.resolveSuffixCredential(savedCred, Band9Session.getBondedMacs(this));
                    if (!Band9Protocol.isSuffixMac(resolved.mac)) {
                        savedCred = resolved;
                        store.saveCredential(resolved);
                        refreshCredentialViews();
                        appendLog("Resolved bonded MAC for " + Band9Protocol.redactMac(resolved.mac));
                    }
                }
                if (pendingRpkToInstall != null && autoInstallStagedOnConnect) {
                    session.connect(savedCred, store.isForceIosAuth());
                } else {
                    session.connect(savedCred, store.isForceIosAuth());
                }
            } else if (!granted) {
                autoInstallStagedOnConnect = false;
                Toast.makeText(this, "BLUETOOTH_CONNECT permission is required to talk to Band 9.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_PICK_LOG) {
            handlePickedLog(uri);
        } else if (requestCode == REQ_PICK_RPK) {
            handlePickedRpk(uri);
        }
    }

    private void handlePickedLog(Uri uri) {
        Toast.makeText(this, "Parsing Mi Fitness log...", Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("Could not open selected log.");
                byte[] raw = Band9Protocol.readAllBytesBounded(in, MAX_LOG_BYTES);
                if (raw == null) throw new IllegalStateException("Log file exceeds 64 MB limit.");
                List<DeviceCredential> parsed = Band9Protocol.parseMiFitnessLogBytes(raw);
                List<BatterySnapshot> importedBat = Band9Protocol.parseMiFitnessBatteryHistory(raw);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    int addedCount = 0;
                    if (importedBat != null && !importedBat.isEmpty()) {
                        int before = batteryHistory.size();
                        batteryHistory = BatteryStats.mergeSnapshots(batteryHistory, importedBat);
                        store.saveBatterySnapshots(batteryHistory);
                        addedCount = Math.max(0, batteryHistory.size() - before);
                        refreshDeviceTelemetryViews();
                        appendLog(String.format(Locale.US, "Imported %d wearable battery sample(s) from Mi Fitness log (%d total stored).",
                                importedBat.size(), batteryHistory.size()));
                    }
                    if ((parsed == null || parsed.isEmpty()) && importedBat != null && !importedBat.isEmpty()) {
                        Toast.makeText(this,
                                "Imported " + importedBat.size() + " battery snapshots (no new encryptKey found).",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    selectCredentialBondedFirst(parsed);
                });
            } catch (SecurityException se) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this)
                            .setTitle("Log Import Failed")
                            .setMessage("Could not read shared file. Pick it via Import Log instead.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Throwable t) {
                final String msg = t.getMessage() != null ? t.getMessage() : "Could not read log file.";
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this)
                            .setTitle("Log Import Failed")
                            .setMessage(msg + "\n\nExport a fresh log from Mi Fitness -> Settings -> About.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    private void selectCredentialBondedFirst(List<DeviceCredential> parsed) {
        if (parsed == null || parsed.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No Keys Found")
                    .setMessage("No device encryptKey entries were found in that file.\nExport a log from Mi Fitness -> Settings -> About and pick the .zip or .gz file.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        boolean hasBtPerm = hasBluetoothPermissions();
        Set<String> bondedMacs = hasBtPerm ? Band9Session.getBondedMacs(this) : java.util.Collections.emptySet();
        List<DeviceCredential> resolvedList = new ArrayList<>(parsed.size());
        for (DeviceCredential c : parsed) {
            resolvedList.add(Band9Protocol.resolveSuffixCredential(c, bondedMacs));
        }
        List<DeviceCredential> bonded = new ArrayList<>();
        for (DeviceCredential c : resolvedList) {
            if (bondedMacs.contains(c.mac)) bonded.add(c);
        }

        if (bonded.size() == 1) {
            applySelectedCredential(bonded.get(0), false);
        } else if (bonded.size() > 1) {
            showCredentialChooserDialog(bonded, false);
        } else if (resolvedList.size() == 1) {
            applySelectedCredential(resolvedList.get(0), hasBtPerm);
        } else {
            showCredentialChooserDialog(resolvedList, hasBtPerm);
        }
    }

    private void showCredentialChooserDialog(List<DeviceCredential> candidates, boolean markUnbonded) {
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            DeviceCredential c = candidates.get(i);
            String title = !c.name.isEmpty() ? c.name : (!c.model.isEmpty() ? c.model : "Band");
            labels[i] = title + " \u00B7 " + Band9Protocol.redactMac(c.mac)
                    + " \u00B7 " + c.keys.size() + " keys"
                    + (markUnbonded ? " (not bonded)" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Select Band 9 Device")
                .setItems(labels, (d, which) -> applySelectedCredential(candidates.get(which), markUnbonded))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applySelectedCredential(DeviceCredential cred, boolean notBondedWarning) {
        String activeMac = session.getConnectedMac();
        if (activeMac != null && !activeMac.equals(cred.mac)) {
            session.disconnect("Switched saved device");
        }
        savedCred = cred;
        store.saveCredential(cred);
        refreshCredentialViews();
        String msg = "Saved " + Band9Protocol.redactMac(cred.mac) + " (" + cred.keys.size() + " key(s)).";
        appendLog(msg);
        if (notBondedWarning) {
            msg += " Warning: MAC not currently bonded on this phone.";
            appendLog("[WARN] Selected credential is not currently bonded.");
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        updateConnectionChrome(currentState, currentState == State.DISCONNECTED ? "Ready to connect" : "Connected");
    }

    private Bitmap getCachedAppLogo(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) return null;
        String key = packageName.trim().toLowerCase(Locale.US);
        if (appIconCache.containsKey(key)) {
            return appIconCache.get(key);
        }
        byte[] raw = store != null ? store.loadAppIconBytes(packageName) : null;
        Bitmap bmp = raw != null ? decodeBoundedIcon(raw) : null;
        appIconCache.put(key, bmp);
        return bmp;
    }

    private static Bitmap decodeBoundedIcon(byte[] raw) {
        if (raw == null || raw.length == 0) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 2048 || bounds.outHeight > 2048) {
                return null;
            }
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sample > 128) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void handlePickedRpk(Uri uri) {
        Toast.makeText(this, "Validating .rpk package...", Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("Could not open selected .rpk.");
                byte[] raw = Band9Protocol.readAllBytesBounded(in, MAX_RPK_BYTES);
                if (raw == null) throw new IllegalStateException(".rpk file exceeds 16 MB safety limit.");
                RpkInfo rpk = Band9Protocol.loadRpkBytes(raw);
                final Bitmap decodedIcon = rpk.iconBytes != null ? decodeBoundedIcon(rpk.iconBytes) : null;
                if (rpk.iconBytes != null && store != null) {
                    store.saveAppIcon(rpk.packageName, rpk.iconBytes);
                }
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (decodedIcon != null) {
                        appIconCache.put(rpk.packageName.toLowerCase(Locale.US), decodedIcon);
                    }
                    appendLog(String.format(Locale.US, "Staged .rpk: %s v%s (code=%d, %s, sha256=%s%s)",
                            rpk.packageName, rpk.versionName, rpk.versionCode,
                            Band9Protocol.formatBytes(rpk.rawBytes.length),
                            Band9Protocol.truncateSha256(rpk.sha256Hex),
                            rpk.iconPath != null ? ", icon=" + rpk.iconPath : ""));
                    pendingRpkToInstall = rpk;
                    pendingRpkHashStatus = Sha256MatchStatus.NO_HASH;
                    pendingRpkVerifyAttempted = false;
                    autoInstallStagedOnConnect = false;
                    selectTab(0);
                    refreshPendingRpkCard();
                    renderAppsList(false);
                });
            } catch (SecurityException se) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this)
                            .setTitle("Could Not Open File")
                            .setMessage("Could not read shared file. Pick it via Install .rpk instead.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Throwable t) {
                final String msg = t.getMessage() != null ? t.getMessage() : "Could not parse .rpk file.";
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this)
                            .setTitle("Invalid .rpk Package")
                            .setMessage(msg)
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    // =========================================================================
    // Band9Session.Callback (Always Posted to Main Thread)
    // =========================================================================

    @Override
    public void onStateChanged(State state, String detail) {
        mainHandler.post(() -> {
            currentState = state;
            setKeepScreenOn(state == State.TRANSFERRING);
            updateConnectionChrome(state, detail);
            if (state == State.DISCONNECTED) {
                autoInstallStagedOnConnect = false;
                installingRpk = null;
            } else if (state == State.CONNECTED && autoInstallStagedOnConnect && pendingRpkToInstall != null) {
                autoInstallStagedOnConnect = false;
                if (pendingRpkHashStatus != Sha256MatchStatus.MISMATCH) {
                    installingRpk = pendingRpkToInstall;
                    session.installRpk(pendingRpkToInstall);
                }
            }
            refreshPendingRpkCard();
            renderAppsList(false);
            renderFacesList(false);
        });
    }

    private void updateConnectionChrome(State state, String detail) {
        boolean idleConnected = state == State.CONNECTED;
        appsRefreshBtn.setEnabled(idleConnected);
        appsRefreshBtn.setAlpha(idleConnected ? 1f : 0.45f);
        facesRefreshBtn.setEnabled(idleConnected);
        facesRefreshBtn.setAlpha(idleConnected ? 1f : 0.45f);
        storageRefreshBtn.setEnabled(idleConnected);
        storageRefreshBtn.setAlpha(idleConnected ? 1f : 0.45f);
        batteryRefreshBtn.setEnabled(idleConnected);
        batteryRefreshBtn.setAlpha(idleConnected ? 1f : 0.45f);
        probeSendBtn.setEnabled(idleConnected);
        probeSendBtn.setAlpha(idleConnected ? 1f : 0.45f);

        String batSuffix = lastBatteryStatus != null ? (" \u00B7 " + lastBatteryStatus.capacity + "%") : "";
        switch (state) {
            case CONNECTING:
                statusDot.setStatus(C_AMBER, true);
                headerConnBtn.setText("Cancel");
                styleButton(headerConnBtn, C_WELL, C_AMBER, C_AMBER);
                headerSubtitle.setText(detail != null ? detail : "Connecting...");
                helperBanner.setVisibility(View.VISIBLE);
                break;
            case CONNECTED:
                statusDot.setStatus(C_EMERALD, false);
                headerConnBtn.setText("Disconnect");
                styleButton(headerConnBtn, C_WELL, C_TEXT_PRI, C_BORDER);
                headerSubtitle.setText("Smart Band 9" + batSuffix);
                helperBanner.setVisibility(View.GONE);
                break;
            case TRANSFERRING:
                statusDot.setStatus(C_CYAN, true);
                headerConnBtn.setText("Abort");
                styleButton(headerConnBtn, C_WELL, C_CORAL, C_CORAL);
                headerSubtitle.setText(detail != null ? detail : "Transferring...");
                helperBanner.setVisibility(View.GONE);
                transferCard.setVisibility(View.VISIBLE);
                break;
            default:
                statusDot.setStatus(C_TEXT_SEC, false);
                headerConnBtn.setText("Connect");
                styleButton(headerConnBtn, C_CYAN, C_INK_CYAN, 0);
                headerSubtitle.setText(detail != null ? detail : "Disconnected");
                helperBanner.setVisibility(View.VISIBLE);
                break;
        }
    }

    @Override
    public void onLog(String line) {
        mainHandler.post(() -> appendLog(line));
    }

    @Override
    public void onL1Config(L1Config config) {
        mainHandler.post(() -> {
            lastL1Config = config;
            refreshDeviceTelemetryViews();
        });
    }

    @Override
    public void onDeviceInfo(DeviceInfo info) {
        mainHandler.post(() -> {
            lastDeviceInfo = info;
            refreshDeviceTelemetryViews();
        });
    }

    @Override
    public void onBatteryStatus(DeviceStatus status, boolean unsolicited) {
        mainHandler.post(() -> {
            lastBatteryStatus = status;
            long nowSec = System.currentTimeMillis() / 1000L;
            AppendResult ar = BatteryStats.appendSnapshot(
                    batteryHistory,
                    new BatterySnapshot(nowSec, status.capacity, status.chargeStatus, status.lastChargeTs)
            );
            batteryHistory = ar.snapshots;
            if (ar.changed) {
                store.saveBatterySnapshots(batteryHistory);
            }
            if (currentState == State.CONNECTED) {
                headerSubtitle.setText("Smart Band 9 \u00B7 " + status.capacity + "%");
            }
            refreshDeviceTelemetryViews();
            if (unsolicited) {
                appendLog("[BAT push] " + status.capacity + "% (" + status.chargeStatusLabel() + ")");
            }
        });
    }

    @Override
    public void onStorageInfo(StorageInfo storage) {
        mainHandler.post(() -> {
            lastStorageInfo = storage;
            refreshDeviceTelemetryViews();
        });
    }

    @Override
    public void onQuickApps(List<QuickAppItem> apps, boolean freshFetch) {
        mainHandler.post(() -> {
            currentApps = new ArrayList<>(apps);
            renderAppsList(freshFetch);
        });
    }

    @Override
    public void onWatchFaces(List<WatchFaceItem> faces, boolean freshFetch) {
        mainHandler.post(() -> {
            currentFaces = new ArrayList<>(faces);
            renderFacesList(freshFetch);
        });
    }

    @Override
    public void onTransferProgress(int percent, String stage) {
        mainHandler.post(() -> {
            transferCard.setVisibility(View.VISIBLE);
            transferBar.setProgress(Math.max(0, Math.min(100, percent)), !MotionHelper.isReducedMotion(this));
            transferPctText.setText(percent + "%");
            transferStageText.setText(stage);
        });
    }

    @Override
    public void onInstallComplete(boolean success, String message) {
        mainHandler.post(() -> {
            if (success) {
                MotionHelper.hapticConfirm(rootView);
                transferStageText.setText(message);
                transferPctText.setText("100%");
                transferBar.setProgress(100);
                if (installingRpk == null || pendingRpkToInstall == installingRpk) {
                    pendingRpkToInstall = null;
                    pendingRpkHashStatus = Sha256MatchStatus.NO_HASH;
                    pendingRpkVerifyAttempted = false;
                    autoInstallStagedOnConnect = false;
                }
                installingRpk = null;
                refreshPendingRpkCard();
            } else {
                installingRpk = null;
                MotionHelper.hapticReject(rootView);
                transferStageText.setText("Failed: " + message);
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    @Override
    public void onUnsolicitedInstallResult(RpkInstallResult result) {
        mainHandler.post(() -> appendLog(String.format(
                Locale.US, "[RX unsolicited 20/2] status=%d pkg=%s", result.status, result.packageName)));
    }

    @Override
    public void onRawProbeReply(int reqType, int reqId, byte[] rawPacket, String treeDump) {
        mainHandler.post(() -> {
            appendLog(String.format(Locale.US, "[PROBE RX %d/%d] (%d B) %s",
                    reqType, reqId, rawPacket.length, Band9Protocol.bytesToHex(rawPacket)));
            appendLog(treeDump.trim());
        });
    }

    @Override
    public void onActionError(String action, String message) {
        mainHandler.post(() -> {
            MotionHelper.hapticReject(rootView);
            appendLog("[ERR] " + action + ": " + message);
            Toast.makeText(this, action + ": " + message, Toast.LENGTH_LONG).show();
            // Re-sync lists after failed optimistic row collapse
            if ("Uninstall QuickApp".equals(action)) {
                renderAppsList(false);
            } else if ("Delete WatchFace".equals(action)) {
                renderFacesList(false);
            }
        });
    }

    private void appendLog(String line) {
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.US);
        String entry = "[" + sdf.format(new Date()) + "] " + line + "\n";
        consoleBuf.append(entry);
        if (consoleBuf.length() > MAX_LOG_CHARS) {
            consoleBuf.delete(0, consoleBuf.length() - MAX_LOG_CHARS);
        }
        if (consoleText != null) {
            consoleText.setText(consoleBuf.toString());
            if (consoleScroll != null) {
                consoleScroll.post(() -> consoleScroll.fullScroll(View.FOCUS_DOWN));
            }
        }
    }

    // =========================================================================
    // View Factory Helpers
    // =========================================================================

    private LinearLayout makeTabColumn() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(16), dp(14), dp(16), dp(16));
        return ll;
    }

    private LinearLayout makeCard() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(roundRect(C_CARD, C_BORDER, dp(1), dp(14)));
        ll.setPadding(dp(14), dp(14), dp(14), dp(14));
        return ll;
    }

    private LinearLayout makeEmptyCard(String title, String body) {
        LinearLayout card = makeCard();
        card.addView(makeText(title, 14, C_TEXT_PRI, true));
        TextView desc = makeText(body, 12.5f, C_TEXT_SEC, false);
        desc.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        card.addView(desc, lp);
        return card;
    }

    private LinearLayout makeMetricCell(String label) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        TextView lbl = makeText(label, 11, C_TEXT_SEC, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        cell.addView(lbl, lp);
        return cell;
    }

    private TextView addKvRow(LinearLayout parent, String key, String value, boolean mono) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView k = makeText(key, 12.5f, C_TEXT_SEC, false);
        row.addView(k, new LinearLayout.LayoutParams(dp(86), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView v = mono ? makeMonoText(value, 12, C_TEXT_PRI) : makeText(value, 12.5f, C_TEXT_PRI, false);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row);
        return v;
    }

    private TextView makeText(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView makeMonoText(String text, float sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.MONOSPACE);
        return tv;
    }

    private TextView makeChip(String text, int accentColor) {
        TextView tv = makeText(text, 10, accentColor, true);
        tv.setPadding(dp(8), dp(3), dp(8), dp(3));
        styleChip(tv, accentColor);
        return tv;
    }

    private void styleChip(TextView tv, int accentColor) {
        tv.setTextColor(accentColor);
        int bg = (accentColor & 0x00FFFFFF) | 0x1A000000;
        int stroke = (accentColor & 0x00FFFFFF) | 0x55000000;
        tv.setBackground(roundRect(bg, stroke, dp(1), dp(10)));
    }

    private Button makeCompactButton(String text, int bgColor, int textColor, int strokeColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(12), dp(0), dp(12), dp(0));
        b.setMinimumHeight(dp(36));
        b.setMinimumWidth(dp(48));
        b.setStateListAnimator(null);
        styleButton(b, bgColor, textColor, strokeColor);
        MotionHelper.attachPressScale(b);
        return b;
    }

    private void styleButton(Button b, int bgColor, int textColor, int strokeColor) {
        b.setTextColor(textColor);
        int strokeW = strokeColor != 0 ? dp(1) : 0;
        GradientDrawable base = roundRect(bgColor, strokeColor, strokeW, dp(10));
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x3322D3EE), base, roundRect(0xFFFFFFFF, 0, 0, dp(10))));
    }

    private EditText makeInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(C_TEXT_SEC);
        et.setTextColor(C_TEXT_PRI);
        et.setTextSize(12.5f);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setPadding(dp(10), dp(0), dp(10), dp(0));
        et.setBackground(roundRect(C_WELL, C_BORDER, dp(1), dp(8)));
        return et;
    }

    private View makeDivider() {
        View v = new View(this);
        v.setBackgroundColor(C_DIVIDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return v;
    }

    private GradientDrawable roundRect(int fill, int stroke, int strokeWidth, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(radiusPx);
        if (strokeWidth > 0) {
            gd.setStroke(strokeWidth, stroke);
        }
        return gd;
    }

    private LinearLayout.LayoutParams matchWrapMarginBottom(int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private int dp(float dp) {
        return MotionHelper.dpInt(this, dp);
    }
}
