package com.gmkim.sealionremote;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanSettings;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.view.MotionEvent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity {

    private static final int BG = 0xFF0F141A;
    private static final int SURFACE = 0xFF18222D;
    private static final int TXT = 0xFFE8EEF5;
    private static final int MUTED = 0xFF8B97A3;
    private static final int ACCENT = 0xFF38BDF8;
    private static final int BAD = 0xFFFF8A80;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    private volatile BydApi api;
    private String vin = "";
    private String energyType = "0";
    private String pinHash = "";
    private volatile boolean demo = false;
    private final AtomicInteger authEpoch = new AtomicInteger();
    private volatile boolean tablesLoaded;

    private int targetTemp = 22;

    // demo state
    private boolean demoLocked = true;
    private double demoBattery = 82;
    private double demoRange = 390;

    private LinearLayout loginBox, loadingBox, dashBox, settingsBox, rootContainer, autoRow, tempRow;
    private LinearLayout settingsHome;
    private final Map<String, LinearLayout> settingPages = new LinkedHashMap<>();
    private String settingsCategory = null;
    private LinearLayout headerRow, statsCard, statusBox;
    private TextView tileHintView;
    private EditText emailIn, pwIn, pinIn;
    private TextView loginStatus, statusView, resultView, tempView, setTempView, logView, countryNote;
    private Button autoBtn, durBtn, cycleBtn, confirmBtn, countryBtn;
    private TextView proxStatusView;
    private Button simpleDashBtn;
    private TextView headerTitleView;
    private LinearLayout hyundaiTabBar;
    private final Button[] hyundaiTabBtns = new Button[3];
    private int hyundaiTab = 0;
    private LinearLayout hyundaiAllGrid;
    private LinearLayout hyundaiStatusRoot;
    private TextView hyundaiResultView, hyUpdated, hyHood, hyDoor, hyWindow, hyTrunk;
    private TextView hyFl, hyFr, hyRl, hyRr, hyMileage, hyCons50, hyConsTotal;
    private TextView hyOverall, hyTheft, hyDrive, hyPower, hyDotCharge, hyDotEpb, hyDotAbs;
    private PullRefreshScrollView rootScroll;
    private static final int HY_BG = 0xFF090A0C;
    private static final int HY_CARD = 0xFF17191E;
    private static final int HY_TILE = 0xFF1B1D23;
    private static final int HY_ACCENT = 0xFF6EA8FF;
    private static final int HY_TXT = 0xFFF4F6FA;
    private static final int HY_MUTED = 0xFF8E949E;
    private final Map<String, List<View>> tileViewsRefs = new LinkedHashMap<>();
    private final java.util.Set<String> pressedTileIds = new java.util.HashSet<>();
    private final java.util.Set<String> lastActiveTiles = new java.util.HashSet<>();
    private ToneGenerator toneGen;
    private final List<TextView> airTempViews = new ArrayList<>();
    private LinearLayout tileGrid;
    private LinkedHashMap<String, TileDef> tileDefs;
    private final Map<String, List<TextView>> tileLabels = new LinkedHashMap<>();
    private TextView statLockVal, statBattVal, statRangeVal, statTempVal;
    private ImageView statLockIcon;
    private Button lockWinBtn, lockTrunkBtn, lowBattBtn;
    private Button proxBtn, proxDryBtn, deviceBtn, openRssiBtn, lockRssiBtn, graceBtn, confirmBtn2, snoozeBtn, airOnBtn, airOffBtn, btReconnectBtn, carAudioBtn;
    private Button bgBtn, alertsBtn, cmdBtn, soundBtn, volumeBtn;
    private Button bgIndicator, battOptBtn, lostBtn, simpleBtn, updateBtn;
    private volatile boolean updating = false;
    private Runnable pendingAfterPerms;
    private ScanCallback pickCb;
    private BluetoothLeScanner pickScanner;
    private Runnable pickTimeout;
    private boolean pickScanning = false;
    private boolean openWindowCapable = true;
    private AlertDialog pickDialog;
    private static final int REQ_PERMS = 1001;
    private volatile Map<String, Object> lastRt;
    /** When lastRt was read, so an old value is never labelled with the current time. */
    private volatile long lastRtAtMs = 0;
    private volatile int statusSeqCounter = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        targetTemp = Prefs.climateTemp(this);
        buildUi();
        applyUiMode();
        if (Prefs.hasAccount(this)) {
            if (Prefs.pinBlocked(this)) {
                prefillLoginFromPrefs();
                showLogin();
                loginStatus.setText("제어 PIN 오류가 있었어요. PIN을 확인하고 로그인해 주세요.");
            } else {
                showLoading();
                doLogin(Prefs.email(this), Prefs.password(this), Prefs.pin(this), true, 0);
            }
        } else {
            showLogin();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        stopPickScan();
        exec.shutdownNow();
    }

    private boolean alive() {
        return !isFinishing() && !isDestroyed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(autoTick);
        int sec = Prefs.autoRefresh(this);
        if (sec > 0) ui.postDelayed(autoTick, sec * 1000L);
        syncService();
        if (Prefs.hasAccount(this) && !demo && (Prefs.proxEnabled(this) || Prefs.notifBg(this))) {
            ui.postDelayed(() -> {
                if (!ProximityService.running && Prefs.hasAccount(this)
                        && (Prefs.proxEnabled(this) || Prefs.notifBg(this))) {
                    syncService();
                }
            }, 1500);
        }
        if (proxBtn != null) updateSettingLabels();
        updateBgIndicator();
        if (api != null && !demo && dashBox != null && dashBox.getVisibility() == View.VISIBLE) {
            // Network must not run on the main thread (NetworkOnMainThreadException).
            exec.submit(this::refreshStatusNow);
        }
        ui.postDelayed(this::updateBgIndicator, 1200);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(autoTick);
        ui.removeCallbacks(settingsTick);
    }

    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            updateBgIndicator();
            if (dashBox.getVisibility() == View.VISIBLE) {
                if (!demo && api != null) {
                    exec.submit(MainActivity.this::refreshStatusNow);
                }
            }
            ui.removeCallbacks(this);
            int sec = Prefs.autoRefresh(MainActivity.this);
            if (sec > 0) ui.postDelayed(this, sec * 1000L);
        }
    };

    // ---------------------------------------------------------------- UI

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(14f);
        b.setTextColor(TXT);
        b.setBackgroundColor(SURFACE);
        b.setAllCaps(false);
        b.setPadding(dp(6), dp(10), dp(6), dp(10));
        b.setOnClickListener(l);
        return b;
    }

    private Button smallButton(String s, View.OnClickListener l) {
        Button b = button(s, l);
        b.setTextSize(13f);
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        return b;
    }

    private void buildUi() {
        PullRefreshScrollView sv = new PullRefreshScrollView(this);
        rootScroll = sv;
        sv.setOnPullRefreshListener(() -> {
            if (dashBox != null && dashBox.getVisibility() == View.VISIBLE && api != null && !demo) {
                Toast.makeText(this, "상태를 새로고침합니다", Toast.LENGTH_SHORT).show();
                refreshStatus();
            }
        });
        sv.setBackgroundColor(BG);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(BG);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        rootContainer = container;

        buildLoginBox();
        buildLoadingBox();
        buildDashBox();
        buildSettingsBox();

        container.addView(loginBox);
        container.addView(loadingBox);
        container.addView(dashBox);
        container.addView(settingsBox);
        sv.addView(container);
        setContentView(sv);
    }

    private void buildLoginBox() {
        loginBox = new LinearLayout(this);
        loginBox.setOrientation(LinearLayout.VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_directions_car);
        logo.setColorFilter(ACCENT);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(60), dp(60));
        llp.bottomMargin = dp(8);
        loginBox.addView(logo, llp);
        loginBox.addView(text("씨라이언7 리모컨", 24f, TXT));
        TextView sub = text("BYD 계정으로 로그인 (비공식 앱)", 13f, MUTED);
        sub.setPadding(0, dp(4), 0, dp(16));
        loginBox.addView(sub);

        emailIn = new EditText(this);
        emailIn.setHint("BYD 앱 이메일");
        emailIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailIn.setTextColor(TXT);
        emailIn.setHintTextColor(MUTED);
        loginBox.addView(emailIn);

        pwIn = new EditText(this);
        pwIn.setHint("비밀번호");
        pwIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwIn.setTextColor(TXT);
        pwIn.setHintTextColor(MUTED);
        loginBox.addView(pwIn);

        pinIn = new EditText(this);
        pinIn.setHint("제어 PIN 6자리");
        pinIn.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinIn.setTextColor(TXT);
        pinIn.setHintTextColor(MUTED);
        loginBox.addView(pinIn);

        Button loginBtn = button("로그인", v -> {
            String e = emailIn.getText().toString().trim();
            String p = pwIn.getText().toString();
            String pin = pinIn.getText().toString().trim();
            if (e.isEmpty() || p.isEmpty()) {
                loginStatus.setText("이메일과 비밀번호를 입력해 주세요.");
                return;
            }
            if (pin.length() != 6) {
                loginStatus.setText("제어 PIN 6자리를 입력해 주세요.");
                return;
            }
            doLogin(e, p, pin);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        loginBox.addView(loginBtn, lp);

        loginStatus = text("", 13f, MUTED);
        loginStatus.setPadding(0, dp(10), 0, 0);
        loginBox.addView(loginStatus);

        Button demoBtn = button("차 없이 둘러보기 (데모)", v -> startDemo());
        demoBtn.setTextColor(ACCENT);
        demoBtn.setBackgroundColor(BG);
        demoBtn.setTextSize(13f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(18);
        loginBox.addView(demoBtn, dlp);

        TextView hint = text("국가 설정: " + Country.byKey(Prefs.country(this)).name
                + " (설정에서 바꿀 수 있어요)", 12f, MUTED);
        hint.setPadding(0, dp(6), 0, 0);
        loginBox.addView(hint);
    }

    private void buildLoadingBox() {
        loadingBox = new LinearLayout(this);
        loadingBox.setOrientation(LinearLayout.VERTICAL);
        loadingBox.setGravity(Gravity.CENTER);
        loadingBox.setPadding(0, dp(120), 0, dp(20));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_directions_car);
        logo.setColorFilter(ACCENT);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(64), dp(64));
        llp.bottomMargin = dp(10);
        logo.setLayoutParams(llp);
        loadingBox.addView(logo);
        loadingBox.addView(text("씨라이언7 리모컨", 22f, TXT));
        TextView t = text("자동 로그인 중...", 14f, MUTED);
        t.setPadding(0, dp(10), 0, 0);
        loadingBox.addView(t);
    }

    private void buildDashBox() {
        dashBox = new LinearLayout(this);
        dashBox.setOrientation(LinearLayout.VERTICAL);
        dashBox.setVisibility(View.GONE);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("씨라이언7 리모컨", 18f, TXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        headerTitleView = title;
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        simpleDashBtn = new Button(this);
        simpleDashBtn.setAllCaps(false);
        simpleDashBtn.setTextSize(12f);
        simpleDashBtn.setText(Prefs.uiModeName(this));
        simpleDashBtn.setMinWidth(0);
        simpleDashBtn.setMinimumWidth(0);
        simpleDashBtn.setPadding(dp(8), 0, dp(8), 0);
        simpleDashBtn.setOnClickListener(v -> cycleUiMode());
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        sblp.rightMargin = dp(8);
        header.addView(simpleDashBtn, sblp);
        ImageView gear = new ImageView(this);
        gear.setImageResource(R.drawable.ic_settings);
        gear.setColorFilter(MUTED);
        gear.setBackground(roundBg(SURFACE, 12f));
        gear.setPadding(dp(8), dp(8), dp(8), dp(8));
        gear.setOnClickListener(v -> showSettings());
        header.addView(gear, new LinearLayout.LayoutParams(dp(40), dp(40)));
        headerRow = header;
        dashBox.addView(header);

        bgIndicator = button("", v -> onBgIndicatorTap());
        bgIndicator.setTextSize(13f);
        bgIndicator.setBackground(roundBg(SURFACE, 18f));
        bgIndicator.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams bilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bilp.topMargin = dp(8);
        dashBox.addView(bgIndicator, bilp);
        updateBgIndicator();

        // --- status card: 4 stat cells ---
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setBackground(roundBg(SURFACE, 16f));
        stats.setPadding(dp(4), dp(12), dp(4), dp(12));
        StatCell lockCell = makeStatCell(R.drawable.ic_lock, "잠금");
        StatCell battCell = makeStatCell(R.drawable.ic_battery_full, "배터리");
        StatCell rangeCell = makeStatCell(R.drawable.ic_route, "주행가능");
        StatCell tempCell = makeStatCell(R.drawable.ic_thermostat, "실내");
        statLockVal = lockCell.value;
        statLockIcon = lockCell.icon;
        statBattVal = battCell.value;
        statRangeVal = rangeCell.value;
        statTempVal = tempCell.value;
        stats.addView(lockCell.cell, statLp());
        stats.addView(battCell.cell, statLp());
        stats.addView(rangeCell.cell, statLp());
        stats.addView(tempCell.cell, statLp());
        statsCard = stats;
        statusView = text("상태 확인 중...", 12.5f, MUTED);
        statusView.setPadding(dp(2), dp(6), dp(2), dp(2));
        statusView.setLineSpacing(dp(2), 1f);
        statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        statusBox.addView(statsCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        statusBox.addView(statusView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(10);
        dashBox.addView(statusBox, stlp);

        autoRow = new LinearLayout(this);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        autoRow.addView(smallButton("모든 자동 기능 정지", v -> stopAllAutomation()));
        dashBox.addView(autoRow);

        // --- climate temperature row ---
        tempRow = new LinearLayout(this);
        tempRow.setOrientation(LinearLayout.HORIZONTAL);
        tempRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView snow = new ImageView(this);
        snow.setImageResource(R.drawable.ic_ac_unit);
        snow.setColorFilter(ACCENT);
        tempRow.addView(snow, new LinearLayout.LayoutParams(dp(22), dp(22)));
        tempView = text("", 15f, ACCENT);
        tempView.setPadding(dp(8), 0, 0, 0);
        tempRow.addView(tempView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tempRow.addView(button("−", v -> changeTemp(-1)));
        tempRow.addView(button("+", v -> changeTemp(1)));
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = dp(8);
        dashBox.addView(tempRow, trlp);
        updateTempLabel();

        // --- 3 x 5 function tiles (long-press to change or delete) ---
        initTileDefs();
        tileHintView = text("버튼을 길게 누르면 기능 변경·삭제", 11.5f, MUTED);
        tileHintView.setPadding(dp(2), dp(6), dp(2), dp(2));
        dashBox.addView(tileHintView);
        tileGrid = new LinearLayout(this);
        tileGrid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(2);
        dashBox.addView(tileGrid, glp);
        rebuildTileGrid();

        resultView = text("", 14f, MUTED);
        resultView.setPadding(0, dp(10), 0, dp(10));
        dashBox.addView(resultView);
    }

    private LinearLayout hyundaiCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundBg(HY_CARD, 20f));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView hyundaiRowLabel(String label) {
        TextView t = text(label, 14.5f, HY_TXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void addHyundaiRow(LinearLayout card, String label, TextView value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        row.addView(hyundaiRowLabel(label), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        value.setTextSize(13.5f);
        value.setTextColor(HY_MUTED);
        value.setGravity(Gravity.END);
        row.addView(value);
        card.addView(row);
    }

    private void buildHyundaiAllGrid() {
        hyundaiAllGrid = new LinearLayout(this);
        hyundaiAllGrid.setOrientation(LinearLayout.VERTICAL);
        if (tileDefs == null) initTileDefs();
        java.util.List<TileDef> all = new java.util.ArrayList<>(tileDefs.values());
        for (int i = 0; i < all.size(); i += 4) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < 4; j++) {
                int idx = i + j;
                if (idx >= all.size()) {
                    View spacer = new View(this);
                    LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, dp(66), 1f);
                    elp.setMargins(dp(3), dp(3), dp(3), dp(3));
                    row.addView(spacer, elp);
                    continue;
                }
                final TileDef d = all.get(idx);
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setBackground(roundBg(HY_TILE, 16f));
                cell.setClickable(true);
                cell.setPadding(dp(2), dp(6), dp(2), dp(6));
                ImageView iv = new ImageView(this);
                iv.setImageResource(d.iconRes);
                iv.setColorFilter(HY_ACCENT);
                cell.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
                TextView tv = text(d.title, 10.5f, HY_TXT);
                tv.setGravity(Gravity.CENTER);
                tv.setMaxLines(1);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = dp(4);
                cell.addView(tv, tlp);
                cell.setOnClickListener(v -> {
                    Notifier.playSound(this, soundForTileId(d.id));
                    onTileTap(d.id);
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(66), 1f);
                clp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(cell, clp);
            }
            hyundaiAllGrid.addView(row);
        }
    }

    private TextView hv() {
        TextView t = new TextView(this);
        return t;
    }

    private void buildHyundaiStatusPanel() {
        hyundaiStatusRoot = new LinearLayout(this);
        hyundaiStatusRoot.setOrientation(LinearLayout.VERTICAL);

        hyUpdated = text("", 12f, HY_MUTED);
        hyUpdated.setGravity(Gravity.CENTER);
        hyUpdated.setPadding(0, dp(10), 0, dp(2));
        hyundaiStatusRoot.addView(hyUpdated);

        // Tire pressure + openness card
        LinearLayout c1 = hyundaiCard();
        LinearLayout trowTop = new LinearLayout(this);
        trowTop.setOrientation(LinearLayout.HORIZONTAL);
        hyFl = hv(); hyFr = hv();
        for (TextView t : new TextView[]{hyFl, hyFr}) {
            t.setTextSize(16f); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(HY_TXT);
            t.setGravity(Gravity.CENTER);
            trowTop.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        c1.addView(trowTop);
        ImageView carTop = new ImageView(this);
        carTop.setImageResource(R.drawable.ic_directions_car);
        carTop.setColorFilter(HY_ACCENT);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(92), dp(92));
        clp.topMargin = dp(4); clp.bottomMargin = dp(4);
        clp.gravity = Gravity.CENTER_HORIZONTAL;
        c1.addView(carTop, clp);
        LinearLayout trowBot = new LinearLayout(this);
        trowBot.setOrientation(LinearLayout.HORIZONTAL);
        hyRl = hv(); hyRr = hv();
        for (TextView t : new TextView[]{hyRl, hyRr}) {
            t.setTextSize(16f); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(HY_TXT);
            t.setGravity(Gravity.CENTER);
            trowBot.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        c1.addView(trowBot);
        View div = new View(this);
        div.setBackgroundColor(0xFF262A33);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(8); dlp.bottomMargin = dp(2);
        c1.addView(div, dlp);
        hyHood = hv(); addHyundaiRow(c1, "후드", hyHood);
        hyDoor = hv(); addHyundaiRow(c1, "도어", hyDoor);
        hyWindow = hv(); addHyundaiRow(c1, "윈도우", hyWindow);
        hyTrunk = hv(); addHyundaiRow(c1, "트렁크", hyTrunk);
        hyundaiStatusRoot.addView(c1);

        // Mileage / consumption card
        LinearLayout c3 = hyundaiCard();
        LinearLayout mrow = new LinearLayout(this);
        mrow.setOrientation(LinearLayout.HORIZONTAL);
        mrow.setGravity(Gravity.CENTER_VERTICAL);
        mrow.addView(hyundaiRowLabel("총 주행거리"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hyMileage = hv(); hyMileage.setTextSize(23f); hyMileage.setTypeface(Typeface.DEFAULT_BOLD); hyMileage.setTextColor(HY_TXT);
        mrow.addView(hyMileage);
        c3.addView(mrow);
        TextView l50 = text("최근 50 km 평균 전력 소비량", 13f, HY_MUTED);
        l50.setPadding(0, dp(12), 0, dp(2));
        c3.addView(l50);
        hyCons50 = hv(); hyCons50.setTextSize(15f); hyCons50.setTypeface(Typeface.DEFAULT_BOLD); hyCons50.setTextColor(HY_TXT);
        c3.addView(hyCons50);
        TextView ltot = text("누적 평균 전력 소비량", 13f, HY_MUTED);
        ltot.setPadding(0, dp(12), 0, dp(2));
        c3.addView(ltot);
        hyConsTotal = hv(); hyConsTotal.setTextSize(15f); hyConsTotal.setTypeface(Typeface.DEFAULT_BOLD); hyConsTotal.setTextColor(HY_TXT);
        c3.addView(hyConsTotal);
        hyundaiStatusRoot.addView(c3);

        // Overall state card
        LinearLayout c4 = hyundaiCard();
        hyOverall = hv(); addHyundaiRow(c4, "차량 전체 상태", hyOverall);
        hyTheft = hv(); addHyundaiRow(c4, "도난 방지 상태", hyTheft);
        hyDrive = hv(); addHyundaiRow(c4, "주행 상태", hyDrive);
        hyPower = hv(); addHyundaiRow(c4, "시동 상태", hyPower);
        hyundaiStatusRoot.addView(c4);
    }

    private TextView addHyundaiSystemRow(LinearLayout card, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        row.addView(hyundaiRowLabel(label), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView dot = text("●", 14f, HY_MUTED);
        row.addView(dot);
        card.addView(row);
        return dot;
    }

    private static Object firstVal(Map<String, Object> rt, String... keys) {
        if (rt == null) return null;
        for (String k : keys) {
            Object v = rt.get(k);
            if (v != null && !BydApi.s(v).isEmpty()) return v;
        }
        return null;
    }

    private static String fmtNum(Object v) {
        String s = BydApi.s(v);
        if (s.isEmpty() || s.equals("--")) return "";
        try {
            double d = Double.parseDouble(s);
            if (d < 0) return "";
            return (d == Math.rint(d)) ? String.valueOf((long) d) : String.valueOf(d);
        } catch (Exception e) {
            return s;
        }
    }

    private void updateHyundaiStatus(Map<String, Object> rt) {
        if (hyundaiStatusRoot == null) return;
        String upd = rt == null || rt.isEmpty() ? "—"
                : new SimpleDateFormat("yy. MM. dd. a h:mm", Locale.KOREA).format(new Date(lastRtAtMs));
        if (hyUpdated != null) hyUpdated.setText("업데이트: " + upd);
        if (rt == null || rt.isEmpty()) {
            for (TextView t : new TextView[]{hyFl, hyFr, hyRl, hyRr}) if (t != null) t.setText("—");
            for (TextView t : new TextView[]{hyHood, hyDoor, hyWindow, hyTrunk, hyMileage, hyCons50, hyConsTotal,
                    hyOverall, hyTheft, hyDrive, hyPower}) if (t != null) t.setText("—");
            return;
        }
        String[] tireKeys = {"leftFrontTirepressure", "rightFrontTirepressure", "leftRearTirepressure", "rightRearTirepressure"};
        TextView[] tires = {hyFl, hyFr, hyRl, hyRr};
        long unit = BydApi.lng(firstVal(rt, "tirePressUnit", "tirePressureUnit"));
        for (int i = 0; i < 4; i++) {
            double val = BydApi.dbl(rt.get(tireKeys[i]));
            if (Double.isNaN(val) || val <= 0) {
                if (tires[i] != null) tires[i].setText("—");
                continue;
            }
            double psi;
            if (unit == 1) psi = val * 14.5038;
            else if (unit == 3) psi = val * 0.145038;
            else if (unit == 2) psi = val;
            else psi = val > 50 ? val * 0.145038 : (val > 10 ? val : val * 14.5038);
            if (tires[i] != null) tires[i].setText(String.format(Locale.US, "%.1f psi", psi));
        }
        long hood = BydApi.lng(firstVal(rt, "forehold", "foreHold"));
        if (hyHood != null) hyHood.setText(hood == 0 ? "닫기" : (hood == 1 ? "열림" : "미확인"));
        String doors = doorText(rt), lock = lockText(rt);
        if (hyDoor != null) {
            if ("모두 닫힘".equals(doors) && "잠김".equals(lock)) hyDoor.setText("닫혀 있고 잠겨 있음");
            else if ("모두 닫힘".equals(doors)) hyDoor.setText("닫혀 있음 · " + lock);
            else hyDoor.setText(doors);
        }
        String win = windowText(rt);
        if (hyWindow != null) hyWindow.setText("모두 닫힘".equals(win) ? "닫기" : ("일부 미확인".equals(win) ? "미확인" : win));
        long trunk = BydApi.lng(firstVal(rt, "trunkLid", "backCover"));
        if (hyTrunk != null) hyTrunk.setText(trunk == 0 ? "닫기" : (trunk == 1 ? "열림" : "미확인"));

        Object mil = firstVal(rt, "totalMileage", "totalMileageV2");
        String ms = fmtNum(mil);
        String mileageText = "—";
        if (!ms.isEmpty()) {
            try {
                mileageText = String.format(Locale.US, "%,d", Math.round(Double.parseDouble(ms))) + "km";
            } catch (Exception e) {
                mileageText = ms + "km";
            }
        }
        if (hyMileage != null) hyMileage.setText(mileageText);
        if (hyCons50 != null) hyCons50.setText(consumptionText(firstVal(rt, "recent50kmEnergy", "recent50KmEnergy")));
        if (hyConsTotal != null) hyConsTotal.setText(consumptionText(firstVal(rt, "totalConsumption", "totalEnergy", "energyConsumption")));

        long online = BydApi.lng(rt.get("onlineState"));
        if (hyOverall != null) hyOverall.setText(online == 1 ? "온라인" : (online == 0 ? "오프라인" : "미확인"));
        if (hyTheft != null) hyTheft.setText("미확인");
        double speed = BydApi.dbl(rt.get("speed"));
        if (hyDrive != null) hyDrive.setText((!Double.isNaN(speed) && speed > 1) ? "주행 중" : "정차");
        long gear = BydApi.lng(rt.get("powerGear"));
        if (hyPower != null) hyPower.setText(gear == 3 ? "시동 켜짐" : (gear == 2 ? "시동 시작 중" : (gear == 1 ? "시동 꺼짐" : "미확인")));
    }

    /** "20.3kW·h/100km" or Chinese "19.9度/百公里" → "20.3 kWh/100km". */
    private static String consumptionText(Object raw) {
        String s = BydApi.s(raw).trim();
        if (s.isEmpty() || s.equals("--") || s.equals("-")) return "—";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+(?:\\.\\d+)?)").matcher(s);
        if (m.find()) return m.group(1) + " kWh/100km";
        return s;
    }

    /** Normal values up to maxNormal are shown green (e.g. EPB 0/1); higher is a warning. */
    private void setDotNormal(TextView dot, Object value, long maxNormal) {
        if (dot == null) return;
        if (value == null) {
            dot.setTextColor(0xFF58606C);
            return;
        }
        long v = BydApi.lng(value);
        dot.setTextColor((v >= 0 && v <= maxNormal) ? 0xFF4ADE80 : 0xFFFF6B6B);
    }

    private void setDot(TextView dot, Object value) {
        if (dot == null) return;
        if (value == null) {
            dot.setTextColor(0xFF58606C);
            return;
        }
        long v = BydApi.lng(value);
        dot.setTextColor(v == 0 ? 0xFF4ADE80 : 0xFFFF6B6B);
    }

    private void buildHyundaiTabBar() {
        hyundaiTabBar = new LinearLayout(this);
        hyundaiTabBar.setOrientation(LinearLayout.HORIZONTAL);
        hyundaiTabBar.setPadding(0, dp(10), 0, dp(4));
        String[] names = {"홈", "제어", "상태"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(names[i]);
            b.setTextSize(14f);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, dp(8), 0, dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            hyundaiTabBar.addView(b, lp);
            hyundaiTabBtns[i] = b;
        }
        refreshHyundaiTabBar();
    }

    private void refreshHyundaiTabBar() {
        for (int i = 0; i < 3; i++) {
            Button b = hyundaiTabBtns[i];
            if (b == null) continue;
            final int idx = i;
            boolean active = hyundaiTab == idx;
            b.setBackground(roundBg(active ? 0xFF222B3A : 0x00000000, 14f));
            b.setTextColor(active ? HY_ACCENT : HY_MUTED);
            b.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            b.setOnClickListener(v -> {
                hyundaiTab = idx;
                applyUiMode();
            });
        }
    }

    private void cycleUiMode() {
        int m = Prefs.uiMode(this);
        int next = m == Prefs.MODE_STANDARD ? Prefs.MODE_SIMPLE
                : (m == Prefs.MODE_SIMPLE ? Prefs.MODE_HYUNDAI : Prefs.MODE_STANDARD);
        Prefs.setUiMode(this, next);
        if (next == Prefs.MODE_HYUNDAI) hyundaiTab = 0;
        updateSettingLabels();
        applyUiMode();
    }

    private void applyUiMode() {
        int mode = Prefs.uiMode(this);
        boolean simple = mode == Prefs.MODE_SIMPLE;
        boolean hyundai = mode == Prefs.MODE_HYUNDAI;
        int bg = hyundai ? HY_BG : (simple ? Color.BLACK : BG);
        int card = hyundai ? HY_CARD : SURFACE;
        int accent = hyundai ? HY_ACCENT : ACCENT;
        if (rootScroll != null) rootScroll.setBackgroundColor(bg);
        if (rootContainer != null) rootContainer.setBackgroundColor(bg);
        if (headerTitleView != null) {
            headerTitleView.setText(hyundai ? "내 씨라이언 7" : "씨라이언7 리모컨");
            headerTitleView.setTextColor(hyundai ? HY_TXT : TXT);
            headerTitleView.setTextSize(hyundai ? 21f : 18f);
        }
        if (simpleDashBtn != null) {
            simpleDashBtn.setText(Prefs.uiModeName(this));
            simpleDashBtn.setBackground(roundBg(hyundai ? 0xFF22252C : (simple ? ACCENT : SURFACE), 12f));
            simpleDashBtn.setTextColor(hyundai ? HY_ACCENT : (simple ? 0xFF08121A : MUTED));
            simpleDashBtn.setTypeface(Typeface.DEFAULT_BOLD);
        }
        if (bgIndicator != null) {
            bgIndicator.setVisibility(simple ? View.GONE : View.VISIBLE);
            bgIndicator.setTextSize(hyundai ? 12f : 13f);
            bgIndicator.setBackground(roundBg(card, hyundai ? 14f : 18f));
            bgIndicator.setPadding(dp(12), hyundai ? dp(7) : dp(9), dp(12), hyundai ? dp(7) : dp(9));
        }
        if (autoRow != null) autoRow.setVisibility(simple ? View.GONE : View.VISIBLE);
        if (tempRow != null) {
            tempRow.setVisibility(simple ? View.GONE : View.VISIBLE);
            if (hyundai) {
                tempRow.setBackground(roundBg(HY_CARD, 18f));
                tempRow.setPadding(dp(12), dp(10), dp(12), dp(10));
            } else {
                tempRow.setBackground(null);
                tempRow.setPadding(0, 0, 0, 0);
            }
        }
        if (tempView != null) tempView.setTextColor(accent);
        if (tileHintView != null) {
            tileHintView.setVisibility(simple ? View.GONE : View.VISIBLE);
            tileHintView.setText(hyundai ? "원격 제어 · 길게 눌러 편집" : "버튼을 길게 누르면 기능 변경·삭제");
            tileHintView.setTextColor(hyundai ? HY_MUTED : MUTED);
        }
        float statSize = simple ? 15f : (hyundai ? 19f : 17f);
        if (statLockVal != null) {
            statLockVal.setTextSize(statSize);
            statLockVal.setTextColor(hyundai ? HY_TXT : TXT);
            statBattVal.setTextSize(statSize);
            statBattVal.setTextColor(hyundai ? HY_TXT : TXT);
            statRangeVal.setTextSize(statSize);
            statRangeVal.setTextColor(hyundai ? HY_TXT : TXT);
            statTempVal.setTextSize(statSize);
            statTempVal.setTextColor(hyundai ? HY_TXT : TXT);
        }
        if (statusView != null) {
            statusView.setTextSize(simple ? 11.5f : (hyundai ? 13.5f : 12.5f));
            statusView.setTextColor(hyundai ? HY_TXT : MUTED);
            if (hyundai) {
                statusView.setBackground(roundBg(HY_CARD, 20f));
                statusView.setPadding(dp(14), dp(14), dp(14), dp(14));
                statusView.setLineSpacing(dp(3), 1f);
            } else {
                statusView.setBackground(null);
                statusView.setPadding(dp(2), dp(6), dp(2), dp(2));
                statusView.setLineSpacing(dp(2), 1f);
            }
        }
        if (resultView != null) {
            resultView.setTextSize(simple ? 15f : 14f);
            resultView.setTextColor(hyundai ? HY_MUTED : MUTED);
        }
        if (statsCard != null) {
            if (simple) {
                statsCard.setBackground(null);
                statsCard.setPadding(dp(2), dp(4), dp(2), dp(2));
            } else if (hyundai) {
                statsCard.setBackground(roundBg(HY_CARD, 22f));
                statsCard.setPadding(dp(8), dp(16), dp(8), dp(16));
            } else {
                statsCard.setBackground(roundBg(SURFACE, 16f));
                statsCard.setPadding(dp(4), dp(12), dp(4), dp(12));
            }
        }
        if (statusBox != null) {
            if (simple) {
                statusBox.setBackground(roundBg(SURFACE, 12f));
                statusBox.setPadding(dp(8), dp(6), dp(8), dp(8));
            } else if (hyundai) {
                statusBox.setBackground(null);
                statusBox.setPadding(0, 0, 0, 0);
            } else {
                statusBox.setBackground(null);
                statusBox.setPadding(0, 0, 0, 0);
            }
        }
        if (dashBox != null && headerRow != null && tileGrid != null && statusBox != null && resultView != null) {
            dashBox.removeAllViews();
            // Detach children first: statsCard/statusView move between statusBox and dashBox by mode.
            if (statusBox != null) statusBox.removeAllViews();
            if (!hyundai && statsCard != null && statusView != null && statusBox != null) {
                statusBox.addView(statsCard, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                statusBox.addView(statusView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            dashBox.addView(headerRow);
            if (simple) {
                dashBox.addView(tileGrid);
                dashBox.addView(statusBox);
                dashBox.addView(resultView);
            } else if (hyundai) {
                if (hyundaiTabBar == null) buildHyundaiTabBar();
                refreshHyundaiTabBar();
                dashBox.addView(hyundaiTabBar);
                if (hyundaiResultView == null) {
                    hyundaiResultView = text("", 13f, HY_MUTED);
                    hyundaiResultView.setPadding(0, dp(8), 0, dp(8));
                }
                if (hyundaiTab == 0) {
                    if (statsCard != null) {
                        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        slp.topMargin = dp(10);
                        dashBox.addView(statsCard, slp);
                    }
                    if (tileHintView != null) {
                        tileHintView.setText("빠른 제어 · 길게 눌러 편집");
                        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        hlp.topMargin = dp(12);
                        dashBox.addView(tileHintView, hlp);
                    }
                    dashBox.addView(tileGrid);
                    dashBox.addView(hyundaiResultView);
                } else if (hyundaiTab == 1) {
                    if (bgIndicator != null) dashBox.addView(bgIndicator);
                    if (tempRow != null) {
                        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        tlp.topMargin = dp(12);
                        dashBox.addView(tempRow, tlp);
                    }
                    TextView hint = text("전체 기능 · 설정할 수 있는 모든 기능", 12f, HY_MUTED);
                    hint.setPadding(dp(2), dp(12), dp(2), dp(6));
                    dashBox.addView(hint);
                    if (hyundaiAllGrid == null) buildHyundaiAllGrid();
                    dashBox.addView(hyundaiAllGrid);
                    if (autoRow != null) {
                        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        alp.topMargin = dp(8);
                        dashBox.addView(autoRow, alp);
                    }
                    dashBox.addView(hyundaiResultView);
                } else {
                    if (hyundaiStatusRoot == null) buildHyundaiStatusPanel();
                    updateHyundaiStatus(lastRt);
                    dashBox.addView(hyundaiStatusRoot);
                }
            } else {
                if (bgIndicator != null) dashBox.addView(bgIndicator);
                dashBox.addView(statusBox);
                if (autoRow != null) dashBox.addView(autoRow);
                if (tempRow != null) dashBox.addView(tempRow);
                if (tileHintView != null) dashBox.addView(tileHintView);
                dashBox.addView(tileGrid);
                dashBox.addView(resultView);
            }
        }
        rebuildTileGrid();
    }

    // ---------------------------------------------------------- function tiles

    private static class TileDef {
        final String id, title, sub;
        final int iconRes, bg, iconColor;

        TileDef(String id, String title, String sub, int iconRes, int bg, int iconColor) {
            this.id = id;
            this.title = title;
            this.sub = sub;
            this.iconRes = iconRes;
            this.bg = bg;
            this.iconColor = iconColor;
        }
    }

    private void addTileDef(String id, String title, String sub, int iconRes, int bg, int iconColor) {
        tileDefs.put(id, new TileDef(id, title, sub, iconRes, bg, iconColor));
    }

    private void initTileDefs() {
        if (tileDefs != null) return;
        tileDefs = new LinkedHashMap<>();
        addTileDef("depart", "출차 준비", "해제+공조", R.drawable.ic_directions_car, 0xFF1D4ED8, Color.WHITE);
        addTileDef("finish", "하차 마무리", "공조끔+잠금", R.drawable.ic_lock, 0xFF3730A3, Color.WHITE);
        addTileDef("closelock", "닫고 잠금", "창문+트렁크+잠금", R.drawable.ic_lock, 0xFF1B3B2C, 0xFF6BDF9A);
        addTileDef("closeall", "모두 닫기", "창문+트렁크", R.drawable.ic_window, 0xFF1D3A2F, 0xFF6BDF9A);
        addTileDef("lock", "잠금", "문 잠금", R.drawable.ic_lock, 0xFF1B3B2C, 0xFF6BDF9A);
        addTileDef("unlock", "잠금 해제", "문 열기", R.drawable.ic_lock_open, 0xFF1B3350, 0xFF7DD3FC);
        addTileDef("hazard", "비상등", "불 켜기", R.drawable.ic_warning, 0xFF3A2A16, 0xFFFFB454);
        addTileDef("air_on", "공조 켜기", "", R.drawable.ic_ac_unit, 0xFF163A3F, 0xFF7DD3FC);
        addTileDef("air_off", "공조 끄기", "STOP · 공조 정지", R.drawable.ic_power_settings_new, 0xFF2A2F3A, MUTED);
        addTileDef("find", "차 찾기", "불+경음", R.drawable.ic_search, 0xFF15303A, ACCENT);
        addTileDef("win_close", "창문 닫기", "전체 창문", R.drawable.ic_window, 0xFF1D3A2F, 0xFF6BDF9A);
        addTileDef("win_open", "창문 환기", "전체 창문", R.drawable.ic_air, 0xFF1D3A2F, ACCENT);
        addTileDef("trunk_open", "트렁크 열기", "", R.drawable.ic_luggage, 0xFF1B2B44, ACCENT);
        addTileDef("trunk_close", "트렁크 닫기", "", R.drawable.ic_luggage, 0xFF1B2B44, MUTED);
        addTileDef("seat_driver", "운전석 시트", "—", R.drawable.ic_chair, 0xFF18222D, 0xFF9DD6FF);
        addTileDef("seat_pass", "조수석 시트", "—", R.drawable.ic_chair, 0xFF18222D, 0xFF9DD6FF);
        addTileDef("wheel", "핸들 열선", "꺼짐", R.drawable.ic_heat_pump, 0xFF18222D, 0xFFFFB454);
        addTileDef("gps", "위치 확인", "지도로 열기", R.drawable.ic_my_location, 0xFF15303A, ACCENT);
        addTileDef("refresh", "새로고침", "상태 다시 읽기", R.drawable.ic_refresh, SURFACE, ACCENT);
    }

    private void rebuildTileGrid() {
        if (tileGrid == null) return;
        tileGrid.removeAllViews();
        tileLabels.clear();
        tileViewsRefs.clear();
        airTempViews.clear();
        List<String> layout = Prefs.tileLayout(this);
        boolean simple = Prefs.simpleMode(this);
        int tileHeight = dp(simple ? 100 : 104);
        int firstEmpty = -1;
        for (int row = 0; row < 5; row++) {
            boolean rowEmpty = true;
            for (int col = 0; col < 3; col++) {
                if (!layout.get(row * 3 + col).isEmpty()) {
                    rowEmpty = false;
                    break;
                }
            }
            // A fully emptied row disappears, so the box below moves up.
            if (rowEmpty) {
                for (int col = 0; col < 3; col++) {
                    if (firstEmpty < 0) firstEmpty = row * 3 + col;
                }
                continue;
            }
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                final int idx = row * 3 + col;
                String id = layout.get(idx);
                if (id.isEmpty() && firstEmpty < 0) firstEmpty = idx;
                View v = id.isEmpty() ? makeEmptyTile(idx) : makeFunctionTile(id, idx);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tileHeight, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                r.addView(v, lp);
            }
            tileGrid.addView(r);
        }
        lastActiveTiles.clear();
        updateTileVisualStates(false);
        // Keep an add button whenever a slot is free (also after whole rows were deleted).
        boolean hasFree = false;
        for (String id : layout) if (id.isEmpty()) { hasFree = true; break; }
        if (hasFree) {
            final int slot = firstEmpty >= 0 ? firstEmpty : 0;
            Button add = smallButton("+ 버튼 추가", v -> openFunctionPicker(slot));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.setMargins(dp(3), dp(4), dp(3), dp(3));
            tileGrid.addView(add, alp);
        }
        updateSeatButtons();
    }

    private View makeFunctionTile(String id, final int idx) {
        TileDef d = tileDefs.get(id);
        if (d == null) return makeEmptyTile(idx);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        boolean hyundaiTile = Prefs.uiMode(this) == Prefs.MODE_HYUNDAI;
        box.setBackground(tileBackground(hyundaiTile ? HY_TILE : d.bg, false));
        box.setPadding(dp(4), dp(8), dp(4), dp(8));
        box.setClickable(true);
        box.setOnTouchListener((v, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) v.setAlpha(0.55f);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) v.setAlpha(1f);
            return false;
        });
        box.setOnClickListener(v -> {
            Notifier.playSound(this, soundForTileId(d.id));
            pressedTileIds.add(d.id);
            updateTileVisualStates(false);
            ui.postDelayed(() -> {
                pressedTileIds.remove(d.id);
                updateTileVisualStates(false);
            }, 1500);
            onTileTap(d.id);
        });
        box.setOnLongClickListener(v -> {
            openTileMenu(idx);
            return true;
        });
        boolean simple = Prefs.simpleMode(this);
        boolean airOn = "air_on".equals(d.id);
        ImageView iv = new ImageView(this);
        iv.setImageResource(d.iconRes);
        iv.setColorFilter(hyundaiTile ? HY_ACCENT : d.iconColor);
        int iconDp = airOn ? (simple ? 26 : 22) : (simple ? 34 : 28);
        box.addView(iv, new LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)));
        String sub = airOn ? "" : (simple ? "" : (isMacroId(d.id) ? macroSummary(d.id) : d.sub));
        TextView tv = new TextView(this);
        tv.setText(sub.isEmpty() ? d.title : d.title + "\n" + sub);
        tv.setTextSize(airOn ? (simple ? 14f : 12.5f) : (simple ? 15f : 13f));
        tv.setTextColor(hyundaiTile ? HY_TXT : (simple ? Color.WHITE : TXT));
        if (simple) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(airOn ? 1 : (simple ? 1 : 2));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(airOn ? 3 : 5);
        box.addView(tv, tlp);
        if (airOn) {
            // Temperature sits inside the tile as a compact second line.
            TextView tvTemp = new TextView(this);
            tvTemp.setText(targetTemp + "°C");
            tvTemp.setTextSize(simple ? 12f : 11f);
            tvTemp.setTextColor(0xFF9DD6FF);
            tvTemp.setGravity(Gravity.CENTER);
            tvTemp.setIncludeFontPadding(false);
            tvTemp.setMaxLines(1);
            box.addView(tvTemp, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            airTempViews.add(tvTemp);
        }
        List<TextView> list = tileLabels.get(d.id);
        if (list == null) {
            list = new ArrayList<>();
            tileLabels.put(d.id, list);
        }
        list.add(tv);
        List<View> vlist = tileViewsRefs.get(d.id);
        if (vlist == null) {
            vlist = new ArrayList<>();
            tileViewsRefs.put(d.id, vlist);
        }
        vlist.add(box);
        return box;
    }

    // ---- tile press/active feedback & short sounds ----

    private void playUiTone(int tone, int durationMs) {
        if (!Prefs.notifSound(this)) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
            if (toneGen == null) toneGen = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70);
            toneGen.startTone(tone, durationMs);
        } catch (Exception ignored) {
        }
    }

    private GradientDrawable tileBackground(int baseColor, boolean active) {
        GradientDrawable g = new GradientDrawable();
        int r = Color.red(baseColor), gr = Color.green(baseColor), b = Color.blue(baseColor);
        boolean hyundai = Prefs.uiMode(this) == Prefs.MODE_HYUNDAI;
        if (active) {
            // Brighten toward white so the active state is obvious at a glance.
            r = r + (255 - r) * 42 / 100;
            gr = gr + (255 - gr) * 42 / 100;
            b = b + (255 - b) * 42 / 100;
            g.setColor(Color.rgb(r, gr, b));
            g.setStroke(dp(hyundai ? 2 : 3), hyundai ? HY_ACCENT : Color.WHITE);
        } else {
            g.setColor(baseColor);
        }
        g.setCornerRadius(dp(hyundai ? 20 : 14));
        return g;
    }

    private boolean isTileActive(String id) {
        Map<String, Object> rt = lastRt;
        if (rt == null) return false;
        switch (id) {
            case "lock":
                return "잠김".equals(lockText(rt));
            case "unlock":
                return "열림".equals(lockText(rt));
            case "closelock":
                return "잠김".equals(lockText(rt));
            case "air_on":
                return BydApi.lng(rt.get("airRunState")) == 1;
            case "air_off":
                return BydApi.lng(rt.get("airRunState")) == 2;
            case "seat_driver":
                return seatIsOn(rt, "mainSeatHeatState", "mainSeatVentilationState");
            case "seat_pass":
                return seatIsOn(rt, "copilotSeatHeatState", "copilotSeatVentilationState");
            case "wheel":
                return isWheelOn(rt);
            default:
                return false;
        }
    }

    private static boolean seatIsOn(Map<String, Object> rt, String heatKey, String ventKey) {
        if (rt == null) return false;
        long h = BydApi.lng(rt.get(heatKey));
        long v = BydApi.lng(rt.get(ventKey));
        return h == 3 || h == 2 || v == 3 || v == 2;
    }

    /** Repaint tile backgrounds for active/pressed state; beeps briefly when the active set changes. */
    private void updateTileVisualStates(boolean allowSound) {
        if (tileDefs == null) return;
        boolean hyundai = Prefs.uiMode(this) == Prefs.MODE_HYUNDAI;
        java.util.Set<String> nowActive = new java.util.HashSet<>();
        for (Map.Entry<String, TileDef> e : tileDefs.entrySet()) {
            String id = e.getKey();
            boolean active = isTileActive(id) || pressedTileIds.contains(id);
            if (active) nowActive.add(id);
            List<View> vs = tileViewsRefs.get(id);
            if (vs == null) continue;
            for (View v : vs) v.setBackground(tileBackground(hyundai ? HY_TILE : e.getValue().bg, active));
        }
        boolean changed = allowSound && !lastActiveTiles.isEmpty() && !nowActive.equals(lastActiveTiles);
        lastActiveTiles.clear();
        lastActiveTiles.addAll(nowActive);
        // 상태 변화 소리는 별도로 내지 않습니다(버튼별 기능음·완료음으로 대체).
    }

    private View makeEmptyTile(final int idx) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(roundBg(0xFF131B24, 14f));
        box.setPadding(dp(4), dp(8), dp(4), dp(8));
        box.setClickable(true);
        box.setOnClickListener(v -> openFunctionPicker(idx));
        TextView plus = text("+", 26f, MUTED);
        plus.setGravity(Gravity.CENTER);
        box.addView(plus);
        TextView lab = text("버튼 추가", 12f, MUTED);
        lab.setGravity(Gravity.CENTER);
        box.addView(lab);
        return box;
    }

    private void onTileTap(String id) {
        switch (id) {
            case "depart": execMacro("depart"); break;
            case "finish": execMacro("finish"); break;
            case "closelock": execMacro("closelock"); break;
            case "closeall": execMacro("closeall"); break;
            case "lock": send("LOCKDOOR", null, "잠금"); break;
            case "unlock": send("OPENDOOR", null, "잠금 해제"); break;
            case "hazard": send("FLASHLIGHTNOWHISTLE", null, "비상등"); break;
            case "air_on": send("OPENAIR", climateParams(), "공조 켜기"); break;
            case "air_off": send("CLOSEAIR", null, "공조 끄기"); break;
            case "find": send("FINDCAR", null, "차 찾기"); break;
            case "win_close": send("CLOSEWINDOW", null, "창문 닫기"); break;
            case "win_open":
                if (!openWindowCapable) {
                    setResult("이 차량은 원격 창문 환기를 지원하지 않아요 (차량 기능 정보 기준)");
                } else {
                    send("OPENWINDOW", null, "창문 환기");
                }
                break;
            case "trunk_open": send("OPENTRUNK", null, "트렁크 열기"); break;
            case "trunk_close": send("CLOSETRUNK", null, "트렁크 닫기"); break;
            case "seat_driver": openSeatDialog("1", "운전석"); break;
            case "seat_pass": openSeatDialog("2", "조수석"); break;
            case "wheel": toggleSteeringHeat(); break;
            case "gps": fetchGps(); break;
            case "refresh": refreshStatus(); break;
            default: break;
        }
    }

    private void sendMulti(String name, String[] types, String[] labels) {
        confirmThen(name, () -> execSequence(name, types, labels, null));
    }

    private void openTileMenu(final int idx) {
        if (!alive()) return;
        List<String> layout = Prefs.tileLayout(this);
        final String id = layout.get(idx);
        String name = id.isEmpty() ? "빈 칸" : tileDefs.get(id).title;
        final boolean macro = isMacroId(id);
        final boolean air = "air_on".equals(id) || "air_off".equals(id);
        final java.util.List<String> opts = new ArrayList<>();
        if (air) opts.add("공조 설정 (온도·지속·공기)");
        if (macro) opts.add("구성 편집 (기능 선택)");
        opts.add("기능 변경");
        opts.add("이동 (자리 바꾸기)");
        opts.add("삭제 (빈 칸으로)");
        new AlertDialog.Builder(this)
                .setTitle(name + " 버튼")
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    String choice = opts.get(w);
                    if (choice.startsWith("공조 설정")) {
                        openClimateSettingsDialog();
                    } else if (choice.startsWith("구성 편집")) {
                        openMacroEditor(id);
                    } else if (choice.equals("기능 변경")) {
                        openFunctionPicker(idx);
                    } else if (choice.startsWith("이동")) {
                        openMovePicker(idx);
                    } else {
                        layout.set(idx, "");
                        Prefs.setTileLayout(this, layout);
                        rebuildTileGrid();
                        setResult(name + " 버튼을 삭제했어요. 빈 칸을 눌러 다시 추가할 수 있어요.");
                    }
                })
                .show();
    }

    /** Move a tile to another slot (3x5 positions); an occupied target is swapped. */
    private void openMovePicker(final int fromIdx) {
        if (!alive()) return;
        final List<String> layout = Prefs.tileLayout(this);
        String moving = layout.get(fromIdx);
        final String[] labels = new String[15];
        for (int i = 0; i < 15; i++) {
            String occupant = layout.get(i);
            String what;
            if (i == fromIdx) what = "(지금 자리)";
            else if (occupant.isEmpty()) what = "비어 있음";
            else what = tileDefs.get(occupant) != null ? tileDefs.get(occupant).title : occupant;
            labels[i] = (i / 3 + 1) + "행 " + (i % 3 + 1) + "열 — " + what;
        }
        new AlertDialog.Builder(this)
                .setTitle("이동할 자리 선택")
                .setItems(labels, (d, w) -> {
                    if (w == fromIdx) return;
                    String target = layout.get(w);
                    layout.set(w, moving);
                    layout.set(fromIdx, target);
                    Prefs.setTileLayout(this, layout);
                    rebuildTileGrid();
                    setResult("버튼을 " + (w / 3 + 1) + "행 " + (w % 3 + 1) + "열로 옮겼어요");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    /** Long-press on a climate tile: adjust temperature, run duration and air mode. */
    private void openClimateSettingsDialog() {
        if (!alive()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));

        final TextView tempVal = text(targetTemp + "°C", 17f, ACCENT);
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        trow.addView(text("공조 온도", 15f, TXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        trow.addView(smallButton("−", v -> {
            changeTemp(-1);
            tempVal.setText(targetTemp + "°C");
        }));
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvlp.leftMargin = dp(10);
        tvlp.rightMargin = dp(10);
        trow.addView(tempVal, tvlp);
        trow.addView(smallButton("+", v -> {
            changeTemp(1);
            tempVal.setText(targetTemp + "°C");
        }));
        box.addView(trow);

        final Button durChoice = smallButton(durLabel(Prefs.climateDuration(this)), v -> {
            int cur = Prefs.climateDuration(this);
            Prefs.setClimateDuration(this, cur >= 5 ? 1 : cur + 1);
            updateSettingLabels();
            updateTempLabel();
            ((Button) v).setText(durLabel(Prefs.climateDuration(this)));
        });
        box.addView(dialogRow("공조 지속 시간", durChoice));

        final Button airChoice = smallButton(Prefs.climateCycle(this) == 2 ? "실내 순환" : "외기", v -> {
            Prefs.setClimateCycle(this, Prefs.climateCycle(this) == 2 ? 1 : 2);
            updateSettingLabels();
            ((Button) v).setText(Prefs.climateCycle(this) == 2 ? "실내 순환" : "외기");
        });
        box.addView(dialogRow("공조 공기", airChoice));

        new AlertDialog.Builder(this)
                .setTitle("공조 설정")
                .setView(box)
                .setPositiveButton("닫기", null)
                .show();
    }

    private LinearLayout dialogRow(String label, View control) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        row.addView(text(label, 15f, TXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(control);
        return row;
    }

    private void openFunctionPicker(final int idx) {
        if (!alive()) return;
        final List<String> ids = new ArrayList<>(tileDefs.keySet());
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            TileDef d = tileDefs.get(ids.get(i));
            labels[i] = d.sub.isEmpty() ? d.title : (d.title + " — " + d.sub);
        }
        new AlertDialog.Builder(this)
                .setTitle("버튼 기능 선택")
                .setItems(labels, (d, w) -> {
                    List<String> layout = Prefs.tileLayout(this);
                    layout.set(idx, ids.get(w));
                    Prefs.setTileLayout(this, layout);
                    rebuildTileGrid();
                    setResult(tileDefs.get(ids.get(w)).title + " 버튼으로 바꿨어요");
                })
                .show();
    }

    private GradientDrawable roundBg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(Math.round(radiusDp)));
        return g;
    }

    private LinearLayout.LayoutParams statLp() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static class Tile {
        View view;
        TextView label;
    }

    private Tile makeTile(int iconRes, String label, int bg, int iconColor, int textColor,
                          View.OnClickListener l) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(roundBg(bg, 14f));
        box.setPadding(dp(4), dp(10), dp(4), dp(10));
        box.setClickable(true);
        box.setOnClickListener(l);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(iconColor);
        box.addView(iv, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setTextColor(textColor);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(2);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        box.addView(tv, tlp);
        Tile t = new Tile();
        t.view = box;
        t.label = tv;
        return t;
    }

    private void addTileRow(LinearLayout parent, View... tiles) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : tiles) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            row.addView(v, lp);
        }
        parent.addView(row);
    }

    private static class StatCell {
        LinearLayout cell;
        ImageView icon;
        TextView value;
    }

    private StatCell makeStatCell(int iconRes, String label) {
        StatCell sc = new StatCell();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(ACCENT);
        col.addView(iv, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView val = new TextView(this);
        val.setText("—");
        val.setTextSize(17f);
        val.setTextColor(TXT);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(2);
        col.addView(val, vlp);
        TextView lab = new TextView(this);
        lab.setText(label);
        lab.setTextSize(11f);
        lab.setTextColor(MUTED);
        lab.setGravity(Gravity.CENTER);
        col.addView(lab);
        sc.cell = col;
        sc.icon = iv;
        sc.value = val;
        return sc;
    }

    private void buildSettingsBox() {
        settingsBox = new LinearLayout(this);
        settingsBox.setOrientation(LinearLayout.VERTICAL);
        settingsBox.setVisibility(View.GONE);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("설정", 18f, TXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(smallButton("← 뒤로", v -> {
            if (api != null || demo) showDash(); else showLogin();
        }));
        settingsBox.addView(header);

        settingsHome = new LinearLayout(this);
        settingsHome.setOrientation(LinearLayout.VERTICAL);
        settingsHome.setPadding(0, dp(8), 0, 0);
        settingsBox.addView(settingsHome);

        LinearLayout pageControl = categoryPage("차량 제어");
        addToPage(pageControl, "자동 상태 확인", autoBtn = smallButton("", v -> {
            int cur = Prefs.autoRefresh(this);
            int next = cur == 0 ? 30 : (cur == 30 ? 60 : (cur == 60 ? 300 : 0));
            Prefs.setAutoRefresh(this, next);
            updateSettingLabels();
            ui.removeCallbacks(autoTick);
            if (next > 0) ui.postDelayed(autoTick, next * 1000L);
        }));

        LinearLayout tempRow = new LinearLayout(this);
        tempRow.setOrientation(LinearLayout.HORIZONTAL);
        tempRow.setGravity(Gravity.CENTER_VERTICAL);
        setTempView = text("", 15f, ACCENT);
        tempRow.addView(setTempView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tempRow.addView(smallButton("−", v -> changeTemp(-1)));
        tempRow.addView(smallButton("+", v -> changeTemp(1)));
        addToPage(pageControl, "공조 온도", tempRow);

        durBtn = smallButton("", v -> {
            int cur = Prefs.climateDuration(this);
            Prefs.setClimateDuration(this, cur >= 5 ? 1 : cur + 1);
            updateSettingLabels();
        });
        addToPage(pageControl, "공조 지속 시간", durBtn);

        cycleBtn = smallButton("", v -> {
            Prefs.setClimateCycle(this, Prefs.climateCycle(this) == 2 ? 1 : 2);
            updateSettingLabels();
        });
        addToPage(pageControl, "공조 공기", cycleBtn);

        confirmBtn = smallButton("", v -> {
            Prefs.setConfirmActions(this, !Prefs.confirmActions(this));
            updateSettingLabels();
        });
        addToPage(pageControl, "명령 전 확인", confirmBtn);

        lockWinBtn = smallButton("", v -> {
            Prefs.setLockCloseWindows(this, !Prefs.lockCloseWindows(this));
            updateSettingLabels();
        });
        addToPage(pageControl, "잠글 때 창문 닫기", lockWinBtn);

        lockTrunkBtn = smallButton("", v -> {
            Prefs.setLockCloseTrunk(this, !Prefs.lockCloseTrunk(this));
            updateSettingLabels();
        });
        addToPage(pageControl, "잠그기 전 트렁크 닫기", lockTrunkBtn);
        addPage("control", pageControl);

        LinearLayout pageUse = categoryPage("화면·사용");
        simpleBtn = smallButton("", v -> cycleUiMode());
        addToPage(pageUse, "화면 모드 (표준·심플·현기)", simpleBtn);

        addToPage(pageUse, "버튼 배치 초기화", smallButton("초기화", v -> {
            Prefs.resetTileLayout(this);
            Prefs.resetMacroActions(this);
            rebuildTileGrid();
            setResult("버튼 배치를 처음 상태로 되돌렸어요");
        }));
        addPage("use", pageUse);

        LinearLayout pageAlerts = categoryPage("알림·소리");
        lowBattBtn = smallButton("", v -> {
            int cur = Prefs.lowBatteryThreshold(this);
            int next;
            if (cur == 0) next = 10;
            else if (cur == 10) next = 15;
            else if (cur == 15) next = 20;
            else if (cur == 20) next = 30;
            else next = 0;
            Prefs.setLowBatteryThreshold(this, next);
            updateSettingLabels();
        });
        addToPage(pageAlerts, "배터리 낮음 경고", lowBattBtn);

        bgBtn = smallButton("", v -> {
            if (!Prefs.notifBg(this)) {
                ensurePermissions(() -> {
                    Prefs.setNotifBg(this, true);
                    updateSettingLabels();
                    syncService();
                });
            } else {
                Prefs.setNotifBg(this, false);
                updateSettingLabels();
                syncService();
            }
        });
        addToPage(pageAlerts, "상시 알림 (백그라운드)", bgBtn);

        alertsBtn = smallButton("", v -> {
            Prefs.setNotifAlerts(this, !Prefs.notifAlerts(this));
            updateSettingLabels();
        });
        addToPage(pageAlerts, "상태 경고 (문·창문·배터리)", alertsBtn);

        cmdBtn = smallButton("", v -> {
            Prefs.setNotifCmd(this, !Prefs.notifCmd(this));
            updateSettingLabels();
        });
        addToPage(pageAlerts, "잠금/해제 알림", cmdBtn);

        soundBtn = smallButton("", v -> {
            Prefs.setNotifSound(this, !Prefs.notifSound(this));
            Notifier.ensureChannels(this);
            updateSettingLabels();
        });
        addToPage(pageAlerts, "알림음", soundBtn);

        volumeBtn = smallButton("", v -> {
            int[] vals = {10, 20, 30, 40, 50, 60, 70, 80, 100};
            int cur = Prefs.soundVolume(this);
            int next = vals[0];
            for (int i = 0; i < vals.length; i++) {
                if (vals[i] == cur) { next = vals[(i + 1) % vals.length]; break; }
            }
            Prefs.setSoundVolume(this, next);
            updateSettingLabels();
            Notifier.playSound(this, R.raw.snd_ok);
        });
        addToPage(pageAlerts, "소리 음량", volumeBtn);

        addToPage(pageAlerts, "소리 테스트", smallButton("재생", v -> {
            if (!Prefs.notifSound(this)) {
                setResult("알림음 설정이 꺼져 있어 소리가 나지 않아요 (설정 → 알림음 켜짐으로)");
                return;
            }
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
                setResult("폰이 무음/진동 모드라 소리가 나지 않아요");
                return;
            }
            Notifier.playSound(this, R.raw.snd_lock);
            setResult("소리 테스트 재생 — 안 들리면 알림 볼륨을 확인해 주세요");
        }));

        battOptBtn = smallButton("", v -> openBatterySettings());
        addToPage(pageAlerts, "배터리 최적화 예외", battOptBtn);
        addPage("alerts", pageAlerts);

        LinearLayout pageProx = categoryPage("근접 자동화 (BLE 워치키)");
        proxBtn = smallButton("", v -> toggleProx());
        addToPage(pageProx, "근접 자동화", proxBtn);

        proxDryBtn = smallButton("", v -> {
            boolean on = !Prefs.proxDryRun(this);
            Prefs.setProxDryRun(this, on);
            updateSettingLabels();
            syncService();
            if (on) {
                Notifier.alert(this, Notifier.ID_CMD, "근접 시험 (알림만)",
                        "켜짐 — 차 옆에 가면 실제 동작 대신 알림만 옵니다 (차량 조작 안 함)");
            }
        });
        addToPage(pageProx, "근접 시험 (알림만)", proxDryBtn);

        deviceBtn = smallButton("", v -> pickBluetoothDevice());
        addToPage(pageProx, "내 차 블루투스", deviceBtn);

        proxStatusView = text("", 12f, MUTED);
        proxStatusView.setPadding(0, dp(2), 0, dp(8));
        proxStatusView.setLineSpacing(dp(1), 1f);
        pageProx.addView(proxStatusView);

        openRssiBtn = smallButton("", v -> {
            Prefs.setProxOpenRssi(this, nextOpenRssi(Prefs.proxOpenRssi(this), Prefs.proxLockRssi(this)));
            updateSettingLabels();
            syncService();
        });
        addToPage(pageProx, "열림 강도 (접근)", openRssiBtn);

        lockRssiBtn = smallButton("", v -> {
            Prefs.setProxLockRssi(this, nextLockRssi(Prefs.proxLockRssi(this), Prefs.proxOpenRssi(this)));
            updateSettingLabels();
            syncService();
        });
        addToPage(pageProx, "잠김 강도 (이탈)", lockRssiBtn);

        graceBtn = smallButton("", v -> {
            int[] vals = {0, 5, 10, 15, 20, 30};
            Prefs.setProxGraceSec(this, nextIn(vals, Prefs.proxGraceSec(this)));
            updateSettingLabels();
            syncService();
        });
        addToPage(pageProx, "접근 후 잠금 유예", graceBtn);

        confirmBtn2 = smallButton("", v -> {
            int[] vals = {0, 500, 1000, 2000, 3000, 5000};
            Prefs.setProxConfirmMs(this, nextIn(vals, Prefs.proxConfirmMs(this)));
            updateSettingLabels();
            syncService();
        });
        addToPage(pageProx, "이탈 확인 시간", confirmBtn2);

        lostBtn = smallButton("", v -> {
            int[] vals = {15, 25, 40, 60};
            Prefs.setProxLostSec(this, nextIn(vals, Prefs.proxLostSec(this)));
            updateSettingLabels();
            syncService();
        });
        addToPage(pageProx, "신호 끊김 판정", lostBtn);

        snoozeBtn = smallButton("", v -> openSnoozeDialog());
        addToPage(pageProx, "잠깐 자동 잠금 쉬기", snoozeBtn);

        airOnBtn = smallButton("", v -> {
            Prefs.setProxAutoAirOn(this, !Prefs.proxAutoAirOn(this));
            updateSettingLabels();
        });
        addToPage(pageProx, "접근 시 공조 켜기", airOnBtn);
        btReconnectBtn = smallButton("", v -> {
            Prefs.setProxBtReconnect(this, !Prefs.proxBtReconnect(this));
            updateSettingLabels();
            setResult(Prefs.proxBtReconnect(this)
                    ? "공조가 켜진 차에 다가가 문이 열리면 10초 뒤 블루투스 연결을 확인하고, 안 돼 있으면 폰 블루투스를 껐다 켜요"
                    : "차 블루투스 다시 연결을 껐어요");
        });
        addToPage(pageProx, "출차 준비 후 차 블루투스 확인·다시 연결", btReconnectBtn);
        carAudioBtn = smallButton("", v -> openCarAudioDialog());
        addToPage(pageProx, "차 오디오 연결 중 자동 잠금·열림 보류", carAudioBtn);
        addToPage(pageProx, "신호 측정 (문제 진단용)", smallButton("시작", v -> openMeasureDialog()));

        airOffBtn = smallButton("", v -> {
            Prefs.setProxAutoAirOff(this, !Prefs.proxAutoAirOff(this));
            updateSettingLabels();
        });
        addToPage(pageProx, "이탈 시 공조 끄기", airOffBtn);
        addPage("prox", pageProx);

        LinearLayout pageAccount = categoryPage("계정·앱");
        countryBtn = smallButton("", v -> {
            Country next = Country.next(Prefs.country(this));
            Prefs.setCountry(this, next.key);
            updateSettingLabels();
            if (countryNote != null) countryNote.setText("국가/서버: " + next.name
                    + " — 바꿨다면 로그아웃 후 다시 로그인해 주세요.");
        });
        addToPage(pageAccount, "계정 국가(서버)", countryBtn);

        countryNote = text("", 12f, MUTED);
        countryNote.setPadding(0, dp(4), 0, dp(8));
        pageAccount.addView(countryNote);

        updateBtn = smallButton("", v -> checkForUpdate());
        addToPage(pageAccount, "업데이트 (GitHub)", updateBtn);

        TextView logTitle = text("최근 동작", 14f, TXT);
        logTitle.setPadding(0, dp(10), 0, dp(2));
        pageAccount.addView(logTitle);
        logView = text("", 12f, MUTED);
        logView.setPadding(0, dp(4), 0, dp(10));
        logView.setLineSpacing(dp(1), 1f);
        pageAccount.addView(logView);

        Button clearLogBtn = smallButton("최근 동작 지우기", v -> {
            Prefs.clearLog(this);
            refreshLog();
        });
        pageAccount.addView(clearLogBtn);
        pageAccount.addView(text("진단 기록: 근접 자동화·알림 버튼·상태 확인의 자세한 동작을 폰 안에 쌓아 둡니다(로그인·PIN·차대번호는 넣지 않음). 문제가 생기면 보내기로 파일을 공유하세요.", 12f, MUTED));
        Button shareDiagBtn = smallButton("진단 기록 보내기", v -> shareDiagLog());
        pageAccount.addView(shareDiagBtn);
        Button clearDiagBtn = smallButton("진단 기록 지우기", v -> {
            DiagLog.clear(this);
            setResult("진단 기록을 지웠어요");
        });
        pageAccount.addView(clearDiagBtn);

        Button logoutBtn = button("로그아웃 (계정 정보 지우기)", v -> logout());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        pageAccount.addView(logoutBtn, lp);
        addPage("account", pageAccount);

        settingsHome.addView(categoryCard("차량 제어", "공조 온도·지속 시간, 잠금 시 창문·트렁크", "control"));
        settingsHome.addView(categoryCard("화면·사용", "심플 모드, 자동 상태 확인, 버튼 배치 초기화", "use"));
        settingsHome.addView(categoryCard("알림·소리", "알림 종류·음량, 소리 테스트, 배터리 최적화", "alerts"));
        settingsHome.addView(categoryCard("근접 자동화", "BLE 워치키, 감도, 자동 공조, 시험 모드", "prox"));
        settingsHome.addView(categoryCard("계정·앱", "국가(서버), 업데이트, 최근 동작, 로그아웃", "account"));

        updateSettingLabels();
    }

    private LinearLayout categoryPage(String title) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setVisibility(View.GONE);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("← 설정", 14f, ACCENT);
        back.setPadding(0, dp(8), dp(12), dp(8));
        back.setOnClickListener(v -> showSettingsHome());
        head.addView(back);
        TextView t = text(title, 17f, TXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(head);
        return page;
    }

    private void addPage(String key, LinearLayout page) {
        settingPages.put(key, page);
        settingsBox.addView(page);
    }

    private void addToPage(LinearLayout page, String label, View control) {
        page.addView(settingRow(label, control));
    }

    private View categoryCard(String title, String desc, final String key) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(SURFACE);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(title, 16f, TXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(text("›", 20f, ACCENT));
        card.addView(top);
        TextView d = text(desc, 12f, MUTED);
        d.setPadding(0, dp(3), 0, 0);
        card.addView(d);
        card.setClickable(true);
        card.setOnClickListener(v -> openSettingsPage(key));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        card.setLayoutParams(lp);
        return card;
    }

    private void showSettingsHome() {
        settingsCategory = null;
        if (settingsHome != null) settingsHome.setVisibility(View.VISIBLE);
        for (LinearLayout page : settingPages.values()) page.setVisibility(View.GONE);
    }

    private void openSettingsPage(String key) {
        LinearLayout page = settingPages.get(key);
        if (page == null) return;
        settingsCategory = key;
        if (settingsHome != null) settingsHome.setVisibility(View.GONE);
        for (LinearLayout p : settingPages.values()) p.setVisibility(p == page ? View.VISIBLE : View.GONE);
        updateSettingLabels();
        refreshLog();
    }

    @Override
    public void onBackPressed() {
        if (settingsBox != null && settingsBox.getVisibility() == View.VISIBLE && settingsCategory != null) {
            showSettingsHome();
            return;
        }
        super.onBackPressed();
    }

    private LinearLayout settingRow(String label, View control) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        TextView t = text(label, 15f, TXT);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(control);
        return row;
    }

    private boolean isLocationEnabled() {
        try {
            android.location.LocationManager lm =
                    (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return false;
            if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
            return lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)
                    || lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    private String buildProxDiagText() {
        StringBuilder sb = new StringBuilder();
        sb.append("근접 상태: ").append(ProximityService.proxState);
        if (ProximityService.lastRssiAtMs > 0) {
            long ageSec = Math.max(0, (System.currentTimeMillis() - ProximityService.lastRssiAtMs) / 1000);
            sb.append(" · 마지막 신호 ").append(ProximityService.lastRssi)
                    .append(" dBm (").append(ageSec).append("초 전)");
        }
        if (Prefs.proxEnabled(this)) {
            sb.append("\n기준: 열림 ").append(Prefs.proxOpenRssi(this)).append(" / 잠김 ")
                    .append(Prefs.proxLockRssi(this)).append(" dBm");
            if (!Prefs.rssiConfigValid(this)) sb.append(" (간격 부족 — 6 dB 이상 필요)");
            if (Prefs.proxDryRun(this)) sb.append(" · 시험(알림만)");
        }
        sb.append("\n백그라운드: ").append(ProximityService.running ? "실행 중" : "꺼짐");
        if (!isLocationEnabled()) {
            sb.append("\n위치 서비스가 꺼져 있어요 — BLE 검색이 안 될 수 있어요");
        }
        if (!isIgnoringBatteryOpt()) {
            sb.append("\n배터리 최적화 예외를 허용하면 화면 꺼짐에서 더 잘 유지돼요");
        }
        return sb.toString();
    }

    private void updateSettingLabels() {
        int sec = Prefs.autoRefresh(this);
        autoBtn.setText(sec == 0 ? "끔" : (sec == 30 ? "30초" : (sec == 60 ? "1분" : "5분")));
        durBtn.setText(durLabel(Prefs.climateDuration(this)));
        cycleBtn.setText(Prefs.climateCycle(this) == 2 ? "실내 순환" : "외기");
        confirmBtn.setText(Prefs.confirmActions(this) ? "켜짐" : "꺼짐");
        if (simpleBtn != null) simpleBtn.setText(Prefs.uiModeName(this));
        if (updateBtn != null) updateBtn.setText("v" + Updater.currentVersionName(this) + " 확인");
        lockWinBtn.setText(Prefs.lockCloseWindows(this) ? "켜짐" : "꺼짐");
        lockTrunkBtn.setText(Prefs.lockCloseTrunk(this) ? "켜짐" : "꺼짐");
        int lb = Prefs.lowBatteryThreshold(this);
        lowBattBtn.setText(lb == 0 ? "끄기" : (lb + "% 이하"));
        countryBtn.setText(Country.byKey(Prefs.country(this)).name);
        proxBtn.setText(Prefs.proxEnabled(this) ? "켜짐" : "꺼짐");
        proxDryBtn.setText(Prefs.proxDryRun(this) ? "켜짐" : "꺼짐");
        String dev = Prefs.proxDeviceName(this);
        deviceBtn.setText(pickScanning ? "검색 중..." : (dev.isEmpty() ? "선택 안 됨" : dev));
        openRssiBtn.setText(Prefs.proxOpenRssi(this) + " dBm");
        lockRssiBtn.setText(Prefs.proxLockRssi(this) + " dBm");
        graceBtn.setText(Prefs.proxGraceSec(this) + "초");
        int cm = Prefs.proxConfirmMs(this);
        confirmBtn2.setText(cm >= 1000 ? (cm / 1000) + "초" : (cm / 1000.0) + "초");
        if (lostBtn != null) lostBtn.setText(Prefs.proxLostSec(this) + "초");
        long sn = Prefs.proxSnoozeUntil(this);
        if (sn > System.currentTimeMillis()) {
            long min = Math.max(1, (sn - System.currentTimeMillis()) / 60000);
            snoozeBtn.setText(min + "분 남음");
        } else {
            snoozeBtn.setText("안 쉼");
        }
        airOnBtn.setText(Prefs.proxAutoAirOn(this) ? "켜짐" : "꺼짐");
        if (carAudioBtn != null) {
            carAudioBtn.setText(!Prefs.proxHoldOnCarAudio(this) ? "꺼짐"
                    : Prefs.carAudioAddr(this).isEmpty() ? "켜짐 (자동: BYD)" : "켜짐 (" + Prefs.carAudioName(this) + ")");
        }
        if (btReconnectBtn != null) btReconnectBtn.setText(Prefs.proxBtReconnect(this) ? "켜짐" : "꺼짐");
        airOffBtn.setText(Prefs.proxAutoAirOff(this) ? "켜짐" : "꺼짐");
        bgBtn.setText(Prefs.notifBg(this) ? "켜짐" : "꺼짐");
        alertsBtn.setText(Prefs.notifAlerts(this) ? "켜짐" : "꺼짐");
        cmdBtn.setText(Prefs.notifCmd(this) ? "켜짐" : "꺼짐");
        soundBtn.setText(Prefs.notifSound(this) ? "켜짐" : "꺼짐");
        if (volumeBtn != null) volumeBtn.setText(Prefs.soundVolume(this) + "%");
        if (battOptBtn != null) battOptBtn.setText(isIgnoringBatteryOpt() ? "허용됨" : "설정 열기");
        if (proxStatusView != null) proxStatusView.setText(buildProxDiagText());
        updateBgIndicator();
        if (setTempView != null) setTempView.setText(targetTemp + "°C");
    }

    private String durLabel(int code) {
        switch (code) {
            case 1: return "10분";
            case 2: return "15분";
            case 3: return "20분";
            case 4: return "25분";
            default: return "30분";
        }
    }

    private void shareDiagLog() {
        try {
            DiagLog.logEnvironment(this);
            android.net.Uri uri = android.net.Uri.parse(
                    "content://" + getPackageName() + ".apkprovider" + ApkProvider.DIAG_PATH);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.setClipData(android.content.ClipData.newRawUri("diag", uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "진단 기록 보내기"));
        } catch (Exception e) {
            setResult("진단 기록을 보낼 수 없어요: " + e.getMessage());
        }
    }

    private void refreshLog() {
        String l = Prefs.actionLog(this);
        logView.setText(l == null || l.trim().isEmpty() ? "기록 없음" : l);
    }

    private void addRow(LinearLayout parent, Button a, Button b) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        row.addView(a, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMargins(dp(3), dp(3), dp(3), dp(3));
        row.addView(b, lp2);
        parent.addView(row);
    }

    private void changeTemp(int delta) {
        int t = targetTemp + delta;
        if (t < 15) t = 15;
        if (t > 31) t = 31;
        if (t == targetTemp) return;
        targetTemp = t;
        Prefs.setClimateTemp(this, targetTemp);
        updateTempLabel();
        if (setTempView != null) setTempView.setText(targetTemp + "°C");
    }

    private void updateTempLabel() {
        tempView.setText("공조 온도 " + targetTemp + "°C · " + durLabel(Prefs.climateDuration(this)));
        for (TextView t : airTempViews) t.setText(targetTemp + "°C");
    }

    private Map<String, Object> climateParams() {
        int scale = (int) Math.round(targetTemp - 14.0);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mainSettingTemp", scale);
        p.put("copilotSettingTemp", scale);
        p.put("cycleMode", Prefs.climateCycle(this));
        p.put("timeSpan", Prefs.climateDuration(this));
        p.put("remoteMode", 4);
        p.put("airAccuracy", 1);
        p.put("airConditioningMode", 1);
        p.put("airSet", null);
        return p;
    }

    private void showLoading() {
        loginBox.setVisibility(View.GONE);
        loadingBox.setVisibility(View.VISIBLE);
        dashBox.setVisibility(View.GONE);
        settingsBox.setVisibility(View.GONE);
    }

    private void showLogin() {
        loginBox.setVisibility(View.VISIBLE);
        loadingBox.setVisibility(View.GONE);
        dashBox.setVisibility(View.GONE);
        settingsBox.setVisibility(View.GONE);
    }

    private void showDash() {
        loginBox.setVisibility(View.GONE);
        loadingBox.setVisibility(View.GONE);
        dashBox.setVisibility(View.VISIBLE);
        settingsBox.setVisibility(View.GONE);
        updateTempLabel();
    }

    private void showSettings() {
        loginBox.setVisibility(View.GONE);
        loadingBox.setVisibility(View.GONE);
        dashBox.setVisibility(View.GONE);
        settingsBox.setVisibility(View.VISIBLE);
        showSettingsHome();
        updateSettingLabels();
        refreshLog();
        ui.removeCallbacks(settingsTick);
        ui.postDelayed(settingsTick, 1500);
    }

    private final Runnable settingsTick = new Runnable() {
        @Override
        public void run() {
            if (settingsBox != null && settingsBox.getVisibility() == View.VISIBLE && alive()) {
                updateSettingLabels();
                ui.postDelayed(this, 1500);
            }
        }
    };

    private void startDemo() {
        synchronized (this) {
            authEpoch.incrementAndGet();
            demo = true;
            api = null;
            vin = "";
            pinHash = "";
            lastRt = null;
            Prefs.setProxEnabled(this, false);
            Prefs.setNotifBg(this, false);
            Prefs.setProxSnoozeUntil(this, 0);
            ProximityService.invalidateSession();
        }
        stopService(new Intent(this, ProximityService.class));
        loginStatus.setText("");
        showDash();
        applyDemoStatus();
        updateBgIndicator();
        resultView.setText("데모 모드 — 실제 차량은 제어되지 않아요 (백그라운드 자동 기능도 꺼 뒀어요)");
    }

    private void applyDemoStatus() {
        if (statLockVal != null) {
            statLockVal.setText(demoLocked ? "잠김" : "열림");
            statLockIcon.setImageResource(demoLocked ? R.drawable.ic_lock : R.drawable.ic_lock_open);
            statLockIcon.setColorFilter(demoLocked ? 0xFF6BDF9A : 0xFFFFB454);
            statBattVal.setText((int) Math.round(demoBattery) + "%");
            statRangeVal.setText((int) Math.round(demoRange) + "km");
            statTempVal.setText("21°");
        }
        statusView.setText("문: 모두 닫힘 · 창문: 모두 닫힘\n공조: 꺼짐 · 충전 중\n시트: 운전석 꺼짐 · 조수석 꺼짐 · 핸들 꺼짐\n(데모 값)");
    }

    // ------------------------------------------------------------ actions

    private void ensureTables() throws Exception {
        synchronized (Bangcle.class) {
            if (!tablesLoaded) {
                Bangcle.load(getAssets().open("bangcle_tables.bin"));
                tablesLoaded = true;
            }
        }
    }

    private void post(Runnable r) {
        ui.post(() -> {
            if (!isFinishing() && !isDestroyed()) r.run();
        });
    }

    private void setResult(String s) {
        post(() -> {
            if (resultView != null) resultView.setText(s);
            if (hyundaiResultView != null) hyundaiResultView.setText(s);
        });
    }

    private void checkForUpdate() {
        if (updating) {
            setResult("업데이트 확인 중이에요...");
            return;
        }
        updating = true;
        setResult("업데이트 확인 중...");
        exec.submit(() -> {
            try {
                Updater.Info info = Updater.fetchLatest();
                int cur = Updater.currentVersionCode(this);
                if (info.versionCode <= cur) {
                    post(() -> {
                        updating = false;
                        setResult("최신 버전이에요 (현재 v" + Updater.currentVersionName(this)
                                + ", GitHub v" + info.versionName + ")");
                    });
                    return;
                }
                post(() -> {
                    if (!alive()) {
                        updating = false;
                        return;
                    }
                    askInstallUpdate(info);
                });
            } catch (Exception e) {
                post(() -> {
                    updating = false;
                    setResult("업데이트 확인 실패: " + e.getMessage());
                });
            }
        });
    }

    private void askInstallUpdate(final Updater.Info info) {
        new AlertDialog.Builder(this)
                .setTitle("새 버전 v" + info.versionName + " (현재 v" + Updater.currentVersionName(this) + ")")
                .setMessage("지금 다운로드해서 설치할까요? 설치 화면이 뜨면 '설치'를 눌러 주세요.")
                .setPositiveButton("다운로드·설치", (d, w) -> startUpdateDownload(info))
                .setNegativeButton("나중에", (d, w) -> updating = false)
                .setOnCancelListener(d -> updating = false)
                .show();
    }

    private void startUpdateDownload(final Updater.Info info) {
        if (!Updater.canInstall(this)) {
            setResult("'알 수 없는 앱 설치'를 허용한 뒤 다시 확인해 주세요. 설정 화면으로 이동합니다.");
            Updater.openInstallPermissionSettings(this);
            updating = false;
            return;
        }
        setResult("업데이트 다운로드 중...");
        exec.submit(() -> {
            try {
                Updater.download(this, info, pct -> post(() -> setResult("업데이트 다운로드 중... " + pct + "%")));
                post(() -> {
                    updating = false;
                    if (!alive()) return;
                    setResult("업데이트를 받았어요. 설치 화면에서 '설치'를 눌러 주세요.");
                    try {
                        startActivity(Updater.installIntent(this));
                    } catch (Exception e) {
                        setResult("설치 화면을 열지 못했어요: " + e.getMessage());
                    }
                });
            } catch (Exception e) {
                post(() -> {
                    updating = false;
                    setResult("업데이트 다운로드 실패: " + e.getMessage());
                });
            }
        });
    }

    private void loginFailed(final int epoch, final String msg) {
        post(() -> {
            if (epoch != authEpoch.get()) return;
            if (dashBox.getVisibility() != View.VISIBLE) {
                prefillLoginFromPrefs();
                showLogin();
            }
            loginStatus.setText(msg);
        });
    }

    /** If saved credentials exist, put them back in the login fields so no retyping is needed. */
    private void prefillLoginFromPrefs() {
        if (!Prefs.hasAccount(this)) return;
        if (emailIn.getText().toString().isEmpty()) emailIn.setText(Prefs.email(this));
        String savedPw = Prefs.password(this);
        if (pwIn.getText().toString().isEmpty() && !savedPw.isEmpty()) pwIn.setText(savedPw);
        String savedPin = Prefs.pin(this);
        if (pinIn.getText().toString().isEmpty() && !savedPin.isEmpty()) pinIn.setText(savedPin);
    }

    private void retryAutoLogin(int epoch, String email, String pw, String pin, int attempt) {
        ui.postDelayed(() -> {
            // The executor is shut down in onDestroy: submitting then would crash the app.
            if (!alive() || epoch != authEpoch.get()) return;
            doLogin(email, pw, pin, true, attempt);
        }, 2500);
    }

    private void doLogin(String email, String pw, String pin) {
        BydApi.clearRejectedLogin(); // the user pressed login: allow one real attempt
        doLogin(email, pw, pin, false, 0);
    }

    private void doLogin(String email, String pw, String pin, final boolean auto, final int attempt) {
        final int epoch = authEpoch.incrementAndGet();
        post(() -> loginStatus.setText("로그인 중..."));
        exec.submit(() -> {
            try {
                ensureTables();
                // pyBYD strips the password; do the same so stray spaces don't cause 3002.
                String cleanPw = pw == null ? "" : pw.trim();
                BydApi a = new BydApi(email, cleanPw);
                Country.byKey(Prefs.country(this)).applyTo(a);
                a.login();
                if (epoch != authEpoch.get()) return;
                List<Map<String, Object>> vs = a.getVehicles();
                if (epoch != authEpoch.get()) return;
                if (vs.isEmpty()) {
                    loginFailed(epoch, "계정에 등록된 차량이 없어요.");
                    return;
                }
                Map<String, Object> chosen = chooseVehicle(vs);
                if (chosen == null) {
                    post(() -> {
                        if (epoch == authEpoch.get() && alive()) {
                            showVehicleDialog(epoch, a, email, cleanPw, pin, vs);
                        }
                    });
                    return;
                }
                finishLogin(epoch, a, email, cleanPw, pin, chosen);
            } catch (BydApi.ApiException e) {
                if (auto && attempt < 1 && epoch == authEpoch.get()) {
                    retryAutoLogin(epoch, email, pw, pin, attempt + 1);
                } else {
                    loginFailed(epoch, "로그인 실패: " + describe(e));
                }
            } catch (Exception e) {
                if (auto && attempt < 1 && epoch == authEpoch.get()) {
                    retryAutoLogin(epoch, email, pw, pin, attempt + 1);
                } else {
                    loginFailed(epoch, "로그인 실패: " + e.getMessage());
                }
            }
        });
    }

    private Map<String, Object> chooseVehicle(List<Map<String, Object>> vs) {
        if (vs.size() == 1) return vs.get(0);
        String saved = Prefs.selectedVin(this);
        if (!saved.isEmpty()) {
            for (Map<String, Object> m : vs) {
                if (saved.equals(BydApi.s(m.get("vin")))) return m;
            }
        }
        return null;
    }

    private void showVehicleDialog(final int epoch, final BydApi a, final String email,
                                   final String pw, final String pin, final List<Map<String, Object>> vs) {
        if (!alive()) return;
        String[] labels = new String[vs.size()];
        for (int i = 0; i < vs.size(); i++) {
            Map<String, Object> m = vs.get(i);
            String name = BydApi.s(m.get("modelName"));
            String v = BydApi.s(m.get("vin"));
            labels[i] = (name.isEmpty() ? "차량" : name) + " · " + v;
        }
        new AlertDialog.Builder(this)
                .setTitle("제어할 차량 선택")
                .setItems(labels, (d, which) -> {
                    if (epoch != authEpoch.get()) return;
                    Map<String, Object> chosen = vs.get(which);
                    Prefs.setSelectedVin(this, BydApi.s(chosen.get("vin")));
                    loginStatus.setText("로그인 중...");
                    finishLogin(epoch, a, email, pw, pin, chosen);
                })
                .setNegativeButton("취소", (d, w) -> {
                    if (epoch == authEpoch.get()) showLogin();
                })
                .show();
    }

    private void finishLogin(final int epoch, final BydApi a, final String email,
                             final String pw, final String pin, final Map<String, Object> vehicle) {
        exec.submit(() -> {
            try {
                if (epoch != authEpoch.get()) return;
                String v = BydApi.s(vehicle.get("vin"));
                String et = BydApi.normalizeEnergy(BydApi.s(vehicle.get("energyType")));
                String ph = Crypto.md5Hex(pin);
                try {
                    a.verifyControlPassword(v, ph);
                } catch (BydApi.ApiException e) {
                    if (e.code.equals("5005") || e.code.equals("5006") || e.code.equals("5011")) {
                        // Stop automatic retries with a wrong PIN: it burns attempts and
                        // can lock the account.
                        Prefs.recordPinFailure(this);
                        // Keep saved email/password so the login screen is prefilled;
                        // only automatic retries are paused (manual 로그인은 바로 가능).
                        Prefs.blockPinFor(this, 10L * 60L * 1000L);
                        loginFailed(epoch, "제어 PIN이 맞지 않아요. 다시 확인해 주세요.");
                        return;
                    }
                    loginFailed(epoch, "PIN 확인 실패: " + describe(e));
                    return;
                }
                boolean saved;
                synchronized (this) {
                    if (epoch != authEpoch.get()) return;
                    api = a;
                    vin = v;
                    energyType = et;
                    pinHash = ph;
                    demo = false;
                    openWindowCapable = checkOpenWindowCapable(vehicle);
                    Prefs.setSelectedVin(this, v);
                    Prefs.clearPinFailures(this);
                    saved = Prefs.save(this, email, pw, pin);
                }
                post(() -> {
                    if (epoch != authEpoch.get()) return;
                    loginStatus.setText("");
                    showDash();
                    resultView.setText(saved ? "" : "로그인은 됐지만 계정 저장에 실패했어요 — 다음에 다시 로그인해 주세요");
                    statusView.setText("상태 확인 중...");
                });
                if (saved) refreshStatusNow();
                else refreshStatusQuiet();
            } catch (BydApi.ApiException e) {
                loginFailed(epoch, "로그인 실패: " + describe(e));
            } catch (Exception e) {
                loginFailed(epoch, "로그인 실패: " + e.getMessage());
            }
        });
    }

    private void logout() {
        synchronized (this) {
            authEpoch.incrementAndGet();
            Prefs.clearAccount(this);
            Prefs.setProxEnabled(this, false);
            Prefs.setNotifBg(this, false);
            Prefs.setProxSnoozeUntil(this, 0);
            api = null;
            vin = "";
            pinHash = "";
            lastRt = null;
            demo = false;
            ProximityService.invalidateSession();
        }
        stopService(new Intent(this, ProximityService.class));
        emailIn.setText("");
        pwIn.setText("");
        pinIn.setText("");
        loginStatus.setText("");
        showLogin();
        updateBgIndicator();
    }

    private static boolean checkOpenWindowCapable(Map<String, Object> vehicle) {
        if (vehicle == null) return true;
        Object fl = vehicle.get("vehicleFunLearnInfo");
        Map<?, ?> info = null;
        if (fl instanceof Map) {
            info = (Map<?, ?>) fl;
        } else if (fl instanceof String && ((String) fl).trim().startsWith("{")) {
            try {
                Object parsed = Json.parse((String) fl);
                if (parsed instanceof Map) info = (Map<?, ?>) parsed;
            } catch (Exception ignored) {
            }
        }
        if (info == null) return true;
        Object v = info.get("openWindowLearnInfo");
        if (v == null) return true;
        return "1".equals(BydApi.s(v));
    }

    private String describe(BydApi.ApiException e) {
        return BydApi.describeError(e);
    }

    private void confirmThen(String label, Runnable action) {
        if (!Prefs.confirmActions(this)) {
            action.run();
            return;
        }
        if (!alive()) return;
        new AlertDialog.Builder(this)
                .setMessage(label + " 실행할까요?")
                .setPositiveButton("실행", (d, w) -> action.run())
                .setNegativeButton("취소", null)
                .show();
    }

    private void send(String commandType, Map<String, Object> params, String label) {
        confirmThen(label, () -> {
            if (demo) {
                demoCommand(commandType, label);
                return;
            }
            ArrayList<String> types = new ArrayList<>();
            ArrayList<String> labels = new ArrayList<>();
            if ("LOCKDOOR".equals(commandType)) {
                if (Prefs.lockCloseTrunk(this)) {
                    types.add("CLOSETRUNK");
                    labels.add("트렁크 닫기");
                }
                if (Prefs.lockCloseWindows(this)) {
                    types.add("CLOSEWINDOW");
                    labels.add("창문 닫기");
                }
            }
            types.add(commandType);
            labels.add(label);
            execSequence(label, types.toArray(new String[0]), labels.toArray(new String[0]), params);
        });
    }

    private void demoCommand(String type, String label) {
        if ("LOCKDOOR".equals(type)) {
            demoLocked = true;
            Prefs.setLastLock(this, System.currentTimeMillis());
        } else if ("OPENDOOR".equals(type)) {
            demoLocked = false;
            Prefs.setLastUnlock(this, System.currentTimeMillis());
        }
        applyDemoStatus();
        setResult("데모: " + label + " 완료");
        Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " " + label + " 완료 (데모)");
    }

    private void onFail(String label, String why) {
        Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " " + label + " 실패"
                + (why == null || why.isEmpty() ? "" : ": " + why));
    }

    /**
     * Run commands one after another; params apply to the last step only. A failed
     * step does not abort the chain (LOCKDOOR is still attempted) and every step's
     * result is reported.
     */
    private void execSequence(final String name, final String[] types, final String[] labels,
                              final Map<String, Object> lastParams) {
        @SuppressWarnings("unchecked")
        Map<String, Object>[] perStep = new Map[types.length];
        if (types.length > 0) perStep[types.length - 1] = lastParams;
        execCommandList(name, types, labels, perStep);
    }

    private void execCommandList(final String name, final String[] types, final String[] labels,
                                 final Map<String, Object>[] paramsList) {
        setResult(name + " 보내는 중...");
        exec.submit(() -> {
            final BydApi a = api;
            if (a == null || demo || !Prefs.hasAccount(this)) {
                setResult("다시 로그인해 주세요.");
                return;
            }
            try {
                ensureTables();
                if (!a.commandsEnabled()) PinGuard.verify(this, a, vin, pinHash);
            } catch (BydApi.ApiException e) {
                onFail(name, describe(e));
                setResult(name + " 실패: " + describe(e));
                return;
            } catch (Exception e) {
                onFail(name, e.getMessage());
                setResult(name + " 오류: " + e.getMessage());
                return;
            }
            List<CommandSequence.Outcome> outs = CommandSequence.run(a, vin, pinHash,
                    types, labels, paramsList,
                    () -> api == a && !demo && Prefs.hasAccount(this), 400L);
            boolean anyFail = false;
            StringBuilder parts = new StringBuilder();
            for (CommandSequence.Outcome o : outs) {
                if (o.ok) {
                    if ("LOCKDOOR".equals(o.type)) Prefs.setLastLock(this, System.currentTimeMillis());
                    if ("OPENDOOR".equals(o.type)) Prefs.setLastUnlock(this, System.currentTimeMillis());
                } else {
                    anyFail = true;
                }
                if (types.length > 1) {
                    if (parts.length() > 0) parts.append(" · ");
                    parts.append(o.label).append(" ").append(outcomeText(o));
                }
            }
            String text;
            if (types.length == 1) {
                text = name + " " + outcomeText(outs.get(0));
            } else {
                text = name + ": " + parts;
            }
            long now = System.currentTimeMillis();
            if (anyFail) {
                Prefs.appendAction(this, timeStr(now) + " " + text);
            } else {
                Prefs.appendAction(this, timeStr(now) + " " + name + " 완료");
            }
            setResult(text);
            announceResult(text, anyFail, types);
            // Quiet: keep the command result on screen instead of "상태 업데이트 완료".
            refreshStatusQuiet();
        });
    }

    private int soundForCommand(String type) {
        if (type == null) return R.raw.remote_start;
        switch (type) {
            case "LOCKDOOR": return R.raw.snd_lock;
            case "OPENDOOR": return R.raw.snd_unlock;
            case "OPENAIR": return R.raw.snd_air_on;
            case "CLOSEAIR": return R.raw.snd_air_off;
            case "VENTILATIONHEATING": return R.raw.snd_seat;
            case "CLOSEWINDOW": case "OPENWINDOW": return R.raw.snd_window;
            case "OPENTRUNK": case "CLOSETRUNK": return R.raw.snd_trunk;
            case "FLASHLIGHTNOWHISTLE": return R.raw.snd_hazard;
            case "FINDCAR": return R.raw.snd_find;
            default: return R.raw.remote_start;
        }
    }

    /** Function-specific sound played immediately when a tile is pressed. */
    private int soundForTileId(String id) {
        if (id == null) return R.raw.remote_start;
        if (isMacroId(id)) {
            List<String> acts = Prefs.macroActions(this, id);
            for (int i = acts.size() - 1; i >= 0; i--) {
                String ct = macroCommandType(acts.get(i));
                if (ct != null) return soundForCommand(ct);
            }
            return R.raw.snd_ok;
        }
        switch (id) {
            case "lock": case "closelock": return R.raw.snd_lock;
            case "unlock": return R.raw.snd_unlock;
            case "air_on": return R.raw.snd_air_on;
            case "air_off": return R.raw.snd_air_off;
            case "seat_driver": case "seat_pass": case "wheel": return R.raw.snd_seat;
            case "win_close": case "win_open": return R.raw.snd_window;
            case "trunk_open": case "trunk_close": return R.raw.snd_trunk;
            case "hazard": return R.raw.snd_hazard;
            case "find": return R.raw.snd_find;
            default: return R.raw.snd_ok;
        }
    }

    private void announceResult(String text, boolean anyFail, String[] types) {
        // 버튼을 누를 때 기능별 소리가 이미 났고, 결과는 완료음/실패음으로 알립니다.
        int res = anyFail ? R.raw.snd_fail : R.raw.snd_ok;
        ProximityService.announceCommand(this, text, res);
    }

    private static String outcomeText(CommandSequence.Outcome o) {
        if (o.ok) return "완료";
        if ("OPENWINDOW".equals(o.type) && !o.skipped) {
            return "실패 — 이 차량은 원격 창문 환기를 지원하지 않을 수 있어요";
        }
        if (o.skipped) return "미실행(" + o.why + ")";
        if (o.unknown) return "결과 미확인(" + o.why + ")";
        return "실패(" + o.why + ")";
    }

    private void runMacro(boolean depart) {
        execMacro(depart ? "depart" : "finish");
    }

    // ---- configurable multi-function buttons (macro tiles) ----

    private static final String[] MACRO_ACTION_IDS = {
            "unlock", "air_on",
            "seat_driver_heat_hi", "seat_driver_heat_lo",
            "seat_pass_heat_hi", "seat_pass_heat_lo",
            "wheel_on", "win_open", "trunk_open",
            "hazard", "find", "win_close", "trunk_close",
            "air_off", "lock"
    };
    private static final String[] MACRO_ACTION_LABELS = {
            "잠금 해제 (문 열기)", "공조 켜기 (시동 준비)",
            "운전석 시트 열선 (강)", "운전석 시트 열선 (약)",
            "조수석 시트 열선 (강)", "조수석 시트 열선 (약)",
            "핸들 열선 켜기", "창문 환기 (지원 차량만)", "트렁크 열기",
            "비상등", "차 찾기", "창문 닫기", "트렁크 닫기",
            "공조 끄기", "문 잠금"
    };
    private static final String[] MACRO_ACTION_SHORT = {
            "해제", "공조",
            "운전석열선", "운전석열선",
            "조수석열선", "조수석열선",
            "핸들열선", "환기", "트렁크열기",
            "비상등", "차찾기", "창문닫기", "트렁크닫기",
            "공조끔", "잠금"
    };

    private static boolean isMacroId(String id) {
        for (String m : Prefs.MACRO_IDS) if (m.equals(id)) return true;
        return false;
    }

    private static int macroActionIndex(String id) {
        for (int i = 0; i < MACRO_ACTION_IDS.length; i++) if (MACRO_ACTION_IDS[i].equals(id)) return i;
        return -1;
    }

    private static String macroActionShort(String id) {
        int i = macroActionIndex(id);
        return i < 0 ? id : MACRO_ACTION_SHORT[i];
    }

    private String macroSummary(String macroId) {
        List<String> acts = Prefs.macroActions(this, macroId);
        if (acts.isEmpty()) return "구성 없음";
        if (acts.size() == 1) return macroActionShort(acts.get(0));
        if (acts.size() == 2) return macroActionShort(acts.get(0)) + "+" + macroActionShort(acts.get(1));
        return macroActionShort(acts.get(0)) + "+" + macroActionShort(acts.get(1)) + " 외" + (acts.size() - 2);
    }

    private String macroCommandType(String actionId) {
        switch (actionId) {
            case "unlock": return "OPENDOOR";
            case "lock": return "LOCKDOOR";
            case "air_on": return "OPENAIR";
            case "air_off": return "CLOSEAIR";
            case "seat_driver_heat_hi":
            case "seat_driver_heat_lo":
            case "seat_pass_heat_hi":
            case "seat_pass_heat_lo":
            case "wheel_on": return "VENTILATIONHEATING";
            case "win_open": return "OPENWINDOW";
            case "win_close": return "CLOSEWINDOW";
            case "trunk_open": return "OPENTRUNK";
            case "trunk_close": return "CLOSETRUNK";
            case "hazard": return "FLASHLIGHTNOWHISTLE";
            case "find": return "FINDCAR";
            default: return null;
        }
    }

    private Map<String, Object> macroParams(String actionId) {
        switch (actionId) {
            case "air_on": return climateParams();
            case "seat_driver_heat_hi": return seatParams("1", 0);
            case "seat_driver_heat_lo": return seatParams("1", 1);
            case "seat_pass_heat_hi": return seatParams("2", 0);
            case "seat_pass_heat_lo": return seatParams("2", 1);
            case "wheel_on": {
                Map<String, Object> p = seatParams("5", -1);
                p.put("chairType", "5");
                p.put("steeringWheelHeatState", 1);
                return p;
            }
            default: return null;
        }
    }

    private String macroCommandLabel(String actionId) {
        switch (actionId) {
            case "unlock": return "잠금 해제";
            case "lock": return "잠금";
            case "air_on": return "공조 켜기";
            case "air_off": return "공조 끄기";
            case "seat_driver_heat_hi": return "운전석 열선 강";
            case "seat_driver_heat_lo": return "운전석 열선 약";
            case "seat_pass_heat_hi": return "조수석 열선 강";
            case "seat_pass_heat_lo": return "조수석 열선 약";
            case "wheel_on": return "핸들 열선";
            case "win_open": return "창문 환기";
            case "win_close": return "창문 닫기";
            case "trunk_open": return "트렁크 열기";
            case "trunk_close": return "트렁크 닫기";
            case "hazard": return "비상등";
            case "find": return "차 찾기";
            default: return actionId;
        }
    }

    private void execMacro(final String macroId) {
        final String name = tileDefs != null && tileDefs.get(macroId) != null
                ? tileDefs.get(macroId).title : macroId;
        final List<String> acts = Prefs.macroActions(this, macroId);
        if (acts.isEmpty()) {
            setResult(name + ": 선택된 기능이 없어요. 버튼을 길게 눌러 구성을 편집해 주세요.");
            return;
        }
        confirmThen(name, () -> {
            if (demo) {
                if (acts.contains("lock")) demoLocked = true;
                if (acts.contains("unlock")) demoLocked = false;
                applyDemoStatus();
                setResult("데모: " + name + " 완료");
                Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " " + name + " 완료 (데모)");
                return;
            }
            List<String> types = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            List<Map<String, Object>> params = new ArrayList<>();
            for (String a : acts) {
                String ct = macroCommandType(a);
                if (ct == null) continue;
                if ("OPENWINDOW".equals(ct) && !openWindowCapable) continue;
                types.add(ct);
                labels.add(macroCommandLabel(a));
                params.add(macroParams(a));
            }
            if (types.isEmpty()) {
                setResult(name + ": 실행할 수 있는 기능이 없어요 (창문 환기는 지원 차량만)");
                return;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object>[] perStep = params.toArray(new Map[0]);
            execCommandList(name, types.toArray(new String[0]), labels.toArray(new String[0]), perStep);
        });
    }

    private void openMacroEditor(final String macroId) {
        if (!alive()) return;
        final List<String> cur = Prefs.macroActions(this, macroId);
        final boolean[] checked = new boolean[MACRO_ACTION_IDS.length];
        for (int i = 0; i < MACRO_ACTION_IDS.length; i++) checked[i] = cur.contains(MACRO_ACTION_IDS[i]);
        final String title = tileDefs.get(macroId) != null ? tileDefs.get(macroId).title : macroId;
        new AlertDialog.Builder(this)
                .setTitle(title + " 구성 (라디오/체크로 선택)")
                .setMultiChoiceItems(MACRO_ACTION_LABELS, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("저장", (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < MACRO_ACTION_IDS.length; i++) {
                        if (checked[i]) chosen.add(MACRO_ACTION_IDS[i]);
                    }
                    Prefs.setMacroActions(this, macroId, chosen);
                    rebuildTileGrid();
                    setResult(chosen.isEmpty() ? title + ": 선택된 기능이 없어요" : title + " 구성을 저장했어요");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---- seats & steering wheel heat ----

    private void updateSeatButtons() {
        Map<String, Object> rt = lastRt;
        setTileLabel("seat_driver", "운전석 시트\n" + seatStateLabel(rt, "mainSeatHeatState", "mainSeatVentilationState"));
        setTileLabel("seat_pass", "조수석 시트\n" + seatStateLabel(rt, "copilotSeatHeatState", "copilotSeatVentilationState"));
        setTileLabel("wheel", "핸들 열선\n" + (isWheelOn(rt) ? "켜짐" : "꺼짐"));
    }

    private void setTileLabel(String id, String text) {
        List<TextView> list = tileLabels.get(id);
        if (list == null) return;
        for (TextView t : list) t.setText(text);
    }

    private static String seatStateLabel(Map<String, Object> rt, String heatKey, String ventKey) {
        if (rt == null) return "—";
        long h = BydApi.lng(rt.get(heatKey));
        long v = BydApi.lng(rt.get(ventKey));
        if (h == 3) return "열선2";
        if (h == 2) return "열선1";
        if (v == 3) return "통풍2";
        if (v == 2) return "통풍1";
        if (h == 1 || v == 1) return "꺼짐";
        return "—";
    }

    private static boolean isWheelOn(Map<String, Object> rt) {
        if (rt == null) return false;
        Object sw = rt.get("steeringWheelHeatState");
        if (sw == null) sw = rt.get("stearingWheelHeatState");
        long s = BydApi.lng(sw);
        return s == -1 || s == 2;
    }

    private void openSeatDialog(String chair, String name) {
        if (!alive()) return;
        final String[] opts = {"열선 2 (강)", "열선 1 (약)", "끄기", "통풍 1 (약)", "통풍 2 (강)"};
        new AlertDialog.Builder(this)
                .setTitle(name + " 시트")
                .setItems(opts, (d, which) -> sendSeat(chair, which, name))
                .show();
    }

    private void sendSeat(String chair, int which, String name) {
        final String[] shortLabels = {"열선2", "열선1", "끄기", "통풍1", "통풍2"};
        final String label = name + " " + shortLabels[which];
        if (demo) {
            setResult("데모: " + label + " 완료");
            return;
        }
        confirmThen(label, () -> {
            Map<String, Object> p = seatParams(chair, which);
            execSequence(label, new String[]{"VENTILATIONHEATING"}, new String[]{label}, p);
        });
    }

    private Map<String, Object> seatParams(String chair, int which) {
        Map<String, Object> rt = lastRt;
        int mainHeat = cmdSeat(rt, "mainSeatHeatState");
        int mainVent = cmdSeat(rt, "mainSeatVentilationState");
        int copHeat = cmdSeat(rt, "copilotSeatHeatState");
        int copVent = cmdSeat(rt, "copilotSeatVentilationState");
        int lrHeat = cmdSeat(rt, "lrSeatHeatState");
        int lrVent = cmdSeat(rt, "lrSeatVentilationState");
        int rrHeat = cmdSeat(rt, "rrSeatHeatState");
        int rrVent = cmdSeat(rt, "rrSeatVentilationState");
        switch (which) {
            case 0: case 1: case 2:
                if ("1".equals(chair)) { mainHeat = which == 0 ? 1 : (which == 1 ? 2 : 3); mainVent = 3; }
                else if ("2".equals(chair)) { copHeat = which == 0 ? 1 : (which == 1 ? 2 : 3); copVent = 3; }
                break;
            default:
                if ("1".equals(chair)) { mainVent = which == 3 ? 2 : 1; mainHeat = 3; }
                else if ("2".equals(chair)) { copVent = which == 3 ? 2 : 1; copHeat = 3; }
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("chairType", chair);
        p.put("remoteMode", 1);
        p.put("mainHeat", mainHeat);
        p.put("mainVentilation", mainVent);
        p.put("copilotHeat", copHeat);
        p.put("copilotVentilation", copVent);
        p.put("lrSeatHeatState", lrHeat);
        p.put("lrSeatVentilationState", lrVent);
        p.put("lrThirdHeatState", 0);
        p.put("lrThirdVentilationState", 0);
        p.put("rrSeatHeatState", rrHeat);
        p.put("rrSeatVentilationState", rrVent);
        p.put("rrThirdHeatState", 0);
        p.put("rrThirdVentilationState", 0);
        p.put("steeringWheelHeatState", isWheelOn(rt) ? 1 : 3);
        return p;
    }

    private static int cmdSeat(Map<String, Object> rt, String key) {
        if (rt == null) return 0;
        long s = BydApi.lng(rt.get(key));
        if (s == 3) return 1;
        if (s == 2) return 2;
        if (s == 1) return 3;
        return 0;
    }

    private void toggleSteeringHeat() {
        boolean on = isWheelOn(lastRt);
        final String label = "핸들 열선 " + (on ? "끄기" : "켜기");
        if (demo) {
            setResult("데모: " + label + " 완료");
            return;
        }
        confirmThen(label, () -> {
            // pyBYD sends steering wheel heat through VENTILATIONHEATING with chairType "5"
            // and the full set of seat values.
            Map<String, Object> p = seatParams("5", -1);
            p.put("chairType", "5");
            p.put("steeringWheelHeatState", on ? 3 : 1);
            execSequence(label, new String[]{"VENTILATIONHEATING"}, new String[]{label}, p);
        });
    }

    private void refreshStatus() {
        if (demo) {
            applyDemoStatus();
            return;
        }
        setResult("상태 확인 중...");
        exec.submit(this::refreshStatusNow);
    }

    private void refreshStatusNow() {
        startStatusRefresh(true);
    }

    /** Refresh without touching the result line. */
    private void refreshStatusQuiet() {
        startStatusRefresh(false);
    }

    private void startStatusRefresh(final boolean announce) {
        final int seq = ++statusSeqCounter;
        ui.postDelayed(() -> {
            if (seq == statusSeqCounter) {
                statusSeqCounter++;
                if (api == null || demo) return; // logged out or switched to demo meanwhile
                markStatusUnknown("상태 확인 실패: 응답이 너무 늦어요");
                if (announce) setResult("상태 확인 실패: 응답이 늦어요. 다시 시도해 주세요");
            }
        }, 30000L);
        refreshStatusNowRetry(0, seq, announce);
    }

    private void refreshStatusNowRetry(int attempt, final int seq, final boolean announce) {
        BydApi a = api;
        if (a == null || demo || seq != statusSeqCounter) return;
        Map<String, Object> rt;
        try {
            ensureTables();
            rt = a.realtime(vin, energyType);
        } catch (Exception e) {
            if (seq != statusSeqCounter) return;
            if (attempt == 0 && api == a && !demo) {
                // Same recovery as reopening the app: build a fresh session and retry the read once.
                try {
                    ensureTables();
                    BydApi fresh = new BydApi(Prefs.email(this), Prefs.password(this).trim());
                    Country.byKey(Prefs.country(this)).applyTo(fresh);
                    fresh.login();
                    List<Map<String, Object>> vs = fresh.getVehicles();
                    if (!vs.isEmpty()) {
                        Map<String, Object> chosen = chooseVehicle(vs);
                        if (chosen == null) chosen = vs.get(0);
                        if (api == a && !demo && seq == statusSeqCounter) {
                            api = fresh;
                            vin = BydApi.s(chosen.get("vin"));
                            energyType = BydApi.normalizeEnergy(BydApi.s(chosen.get("energyType")));
                            pinHash = Crypto.md5Hex(Prefs.pin(this));
                            refreshStatusNowRetry(1, seq, announce);
                            return;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            if (seq != statusSeqCounter) return;
            final String msg = (e instanceof BydApi.ApiException)
                    ? ("상태 확인 실패: " + describe((BydApi.ApiException) e))
                    : ("상태 확인 오류: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            post(() -> {
                if (api != a || seq != statusSeqCounter) return;
                statusSeqCounter++;
                markStatusUnknown(msg);
                if (announce) setResult(msg);
            });
            return;
        }
        if (seq != statusSeqCounter) return;
        long rtAt = System.currentTimeMillis();
        if (!BydApi.isRealtimeReady(rt)) {
            long sharedAt = ProximityService.lastStatusAtMs;
            Map<String, Object> shared = ProximityService.recentStatus();
            if (shared != null && BydApi.isRealtimeReady(shared)) {
                rt = shared;
                rtAt = sharedAt;
            }
        }
        if (api != a || demo) return;
        lastRt = rt;
        lastRtAtMs = rtAt;
        final Map<String, Object> shown = rt;
        post(() -> {
            if (api != a || demo || seq != statusSeqCounter) return;
            statusSeqCounter++;
            applyStatus(shown);
            updateSeatButtons();
            updateTileVisualStates(true);
            if (announce) setResult("상태 업데이트 완료");
        });
    }

    /** Do not keep showing a stale "잠김" when the refresh failed. */
    private void markStatusUnknown(String msg) {
        if (statLockVal != null) {
            statLockVal.setText("미확인");
            statLockIcon.setImageResource(R.drawable.ic_lock);
            statLockIcon.setColorFilter(MUTED);
        }
        statusView.setText(msg + "\n잠금 상태를 확인하지 못했어요. 새로고침해 주세요.");
    }

    private void fetchGps() {
        if (demo) {
            setResult("데모: 위치 37.500000, 127.000000");
            return;
        }
        setResult("위치 확인 중...");
        exec.submit(() -> {
            try {
                ensureTables();
                BydApi a = api;
                if (a == null) return;
                Map<String, Object> g = BydApi.flattenGps(a.gps(vin));
                double lat = BydApi.dbl(g.get("latitude"));
                double lon = BydApi.dbl(g.get("longitude"));
                if (Double.isNaN(lat) || Double.isNaN(lon) || (lat == 0 && lon == 0)) {
                    setResult("위치를 받지 못했어요 (실내 주차 등)");
                } else {
                    setResult(String.format(Locale.US, "위치: %.6f, %.6f", lat, lon));
                    post(() -> showLocationDialog(lat, lon));
                }
            } catch (BydApi.ApiException e) {
                setResult("위치 확인 실패: " + describe(e));
            } catch (Exception e) {
                setResult("위치 오류: " + e.getMessage());
            }
        });
    }

    private void showLocationDialog(double lat, double lon) {
        if (!alive()) return;
        String coords = String.format(Locale.US, "%.6f, %.6f", lat, lon);
        new AlertDialog.Builder(this)
                .setTitle("차량 위치")
                .setMessage(coords)
                .setPositiveButton("지도에서 열기", (d, w) -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW,
                                Uri.parse("geo:" + lat + "," + lon + "?q=" + lat + "," + lon));
                        startActivity(i);
                    } catch (Exception e) {
                        setResult("지도 앱을 열 수 없어요");
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    // ---- background running indicator ----

    private void updateBgIndicator() {
        if (bgIndicator == null) return;
        boolean running = ProximityService.running;
        if (running) {
            String extra = Prefs.proxEnabled(this) ? "근접 자동화 켜짐" : "상태 알림";
            bgIndicator.setText("● 백그라운드 실행 중 · " + extra);
            bgIndicator.setTextColor(0xFF6BDF9A);
        } else {
            bgIndicator.setText("○ 백그라운드 꺼짐 — 눌러서 시작");
            bgIndicator.setTextColor(ACCENT);
        }
    }

    private void onBgIndicatorTap() {
        if (ProximityService.running) {
            if (!alive()) return;
            new AlertDialog.Builder(this)
                    .setTitle("백그라운드 실행 중")
                    .setMessage("근접 자동화와 상태 알림이 백그라운드에서 돌고 있어요. 끌까요?")
                    .setPositiveButton("끄기", (d, w) -> {
                        Prefs.setProxEnabled(this, false);
                        Prefs.setNotifBg(this, false);
                        syncService();
                        updateSettingLabels();
                        setResult("백그라운드를 껐어요");
                    })
                    .setNegativeButton("유지", null)
                    .show();
            return;
        }
        ensurePermissions(() -> {
            if (!ensureBluetooth()) return;
            Prefs.setProxEnabled(this, true);
            Prefs.setNotifBg(this, true);
            updateSettingLabels();
            syncService();
            ui.postDelayed(this::updateBgIndicator, 800);
            if (Prefs.proxDeviceAddr(this).isEmpty()) {
                setResult("백그라운드를 시작했어요. '내 차 블루투스'를 선택해 주세요.");
                pickBluetoothDevice();
            } else {
                setResult("백그라운드에서 실행 중이에요");
            }
        });
    }

    private boolean isIgnoringBatteryOpt() {
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void openBatterySettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    // ------------------------------------------------- proximity / notifications

    private static int nextIn(int[] vals, int cur) {
        for (int i = 0; i < vals.length; i++) {
            if (vals[i] == cur) return vals[(i + 1) % vals.length];
        }
        return vals[0];
    }

    private static int nextOpenRssi(int cur, int lockTh) {
        int[] vals = {-70, -68, -65, -62, -60, -58, -55};
        int idx = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i] == cur) { idx = i; break; }
        for (int k = 1; k <= vals.length; k++) {
            int c = vals[(idx + k) % vals.length];
            if (c - lockTh >= Prefs.RSSI_MIN_GAP) return c;
        }
        return cur;
    }

    private static int nextLockRssi(int cur, int openTh) {
        int[] vals = {-82, -80, -78, -76, -75, -74, -72};
        int idx = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i] == cur) { idx = i; break; }
        for (int k = 1; k <= vals.length; k++) {
            int c = vals[(idx + k) % vals.length];
            if (openTh - c >= Prefs.RSSI_MIN_GAP) return c;
        }
        return cur;
    }

    private void openSnoozeDialog() {
        if (!alive()) return;
        final String[] opts = {"안 쉼", "10분", "30분", "1시간"};
        final int[] mins = {0, 10, 30, 60};
        new AlertDialog.Builder(this)
                .setTitle("잠깐 자동 잠금 쉬기")
                .setItems(opts, (d, w) -> {
                    if (mins[w] == 0) Prefs.setProxSnoozeUntil(this, 0);
                    else Prefs.setProxSnoozeUntil(this, System.currentTimeMillis() + mins[w] * 60000L);
                    updateSettingLabels();
                    setResult(mins[w] == 0 ? "자동 잠금 쉬기 해제" : ("자동 잠금을 " + opts[w] + " 동안 쉬어요"));
                })
                .show();
    }

    /** Which paired device is the car's calls/music connection. */
    private void openCarAudioDialog() {
        if (!alive()) return;
        final List<String> labels = new ArrayList<>();
        final List<String[]> vals = new ArrayList<>();
        labels.add("끄기 (보류하지 않음)");
        vals.add(null);
        labels.add("자동 (이름에 BYD가 들어간 기기)");
        vals.add(new String[]{"", ""});
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad != null) {
                for (android.bluetooth.BluetoothDevice d : ad.getBondedDevices()) {
                    String n = d.getName() == null ? d.getAddress() : d.getName();
                    labels.add(n);
                    vals.add(new String[]{n, d.getAddress()});
                }
            }
        } catch (Exception ignored) {
        }
        new AlertDialog.Builder(this)
                .setTitle("차의 전화·음악 블루투스 기기")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    String[] v = vals.get(w);
                    Prefs.setProxHoldOnCarAudio(this, v != null);
                    if (v != null) Prefs.setCarAudio(this, v[0], v[1]);
                    updateSettingLabels();
                    setResult(v == null ? "차 오디오 연결 중에도 자동 잠금·열림을 해요"
                            : "차 오디오가 연결돼 있는 동안 자동 잠금·열림을 보류해요");
                })
                .show();
    }

    /** Signal survey: the user says where they are, every packet is recorded, no door command. */
    private void openMeasureDialog() {
        if (!alive()) return;
        if (demo || !Prefs.proxEnabled(this) || !ProximityService.running) {
            setResult("신호 측정은 근접 자동화를 켠 상태에서 할 수 있어요");
            return;
        }
        final String[] steps = {
                "1 운전석에 앉음",
                "2 운전석 문 앞에 섬 (밖)",
                "3 지금부터 걸어 나감",
                "4 멀리 도착",
                "5 지금부터 차로 돌아감",
                "6 차 문 앞 도착"};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final TextView info = new TextView(this);
        info.setTextSize(15f);
        info.setPadding(0, dp(4), 0, dp(10));
        box.addView(info);
        final String[] current = {"(아직 시작 안 함)"};
        for (final String s : steps) {
            Button b = new Button(this);
            b.setText(s);
            b.setAllCaps(false);
            b.setOnClickListener(v -> {
                ProximityService.measureMark(this, s.substring(0, 1));
                current[0] = s;
            });
            box.addView(b);
        }
        final Handler mh = new Handler(Looper.getMainLooper());
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            boolean on = ProximityService.measuring();
            long age = System.currentTimeMillis() - ProximityService.measureLastAtMs;
            info.setText("지금 위치: " + current[0] + "\n"
                    + (on ? "신호 " + (age < 5000 ? ProximityService.measureLastRssi + " dBm" : "없음")
                    + " · 받은 수 " + ProximityService.measureCount
                    : "위치 버튼을 누르면 측정을 시작해요")
                    + "\n측정 중에는 문을 자동으로 열거나 잠그지 않아요.");
            mh.postDelayed(tick[0], 500);
        };
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("신호 측정")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("끝내고 기록 보내기", (x, w) -> {
                    ProximityService.measureStop(this);
                    shareDiagLog();
                })
                .setNegativeButton("취소", (x, w) -> ProximityService.measureStop(this))
                .create();
        d.setOnDismissListener(x -> mh.removeCallbacks(tick[0]));
        d.show();
        tick[0].run();
    }

    private void stopAllAutomation() {
        Prefs.setProxEnabled(this, false);
        Prefs.setProxSnoozeUntil(this, 0);
        updateSettingLabels();
        syncService();
        setResult("근접 자동화를 껐어요");
    }

    private void syncService() {
        // Never run the background service in demo mode or without a logged-in account.
        boolean want = !demo && Prefs.hasAccount(this) && (Prefs.proxEnabled(this) || Prefs.notifBg(this));
        if (want) {
            Intent i = new Intent(this, ProximityService.class);
            i.setAction(ProximityService.ACTION_START);
            i.putExtra(ProximityService.EXTRA_FROM_APP, true);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } else {
            stopService(new Intent(this, ProximityService.class));
        }
        ui.postDelayed(this::updateBgIndicator, 800);
    }

    /** Device picking only needs location; do not also prompt for notifications here. */
    private void ensureScanPermissions(Runnable onOk) {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (need.isEmpty()) {
            onOk.run();
            return;
        }
        pendingAfterPerms = onOk;
        requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    private void ensurePermissions(Runnable onOk) {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            need.add("android.permission.POST_NOTIFICATIONS");
        }
        if (need.isEmpty()) {
            onOk.run();
            return;
        }
        pendingAfterPerms = onOk;
        requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            boolean all = grantResults.length > 0;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) all = false;
            }
            Runnable r = pendingAfterPerms;
            pendingAfterPerms = null;
            if (all && r != null) r.run();
            else setResult("권한이 허용되지 않아 진행할 수 없어요");
        }
    }

    private boolean ensureBluetooth() {
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null) {
            setResult("이 기기에는 블루투스가 없어요");
            return false;
        }
        if (!ad.isEnabled()) {
            setResult("블루투스를 켜 주세요");
            try {
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            } catch (Exception ignored) {
            }
            return false;
        }
        return true;
    }

    private void toggleProx() {
        if (Prefs.proxEnabled(this)) {
            Prefs.setProxEnabled(this, false);
            updateSettingLabels();
            syncService();
            return;
        }
        ensurePermissions(() -> {
            if (!ensureBluetooth()) return;
            Prefs.setProxEnabled(this, true);
            updateSettingLabels();
            syncService();
            if (Prefs.proxDeviceAddr(this).isEmpty()) {
                setResult("근접 자동화를 켰어요. '내 차 블루투스'를 선택해 주세요.");
                pickBluetoothDevice();
            } else {
                setResult("근접 자동화를 켰어요");
            }
        });
    }

    private static final long PICK_SCAN_MS = 5000L;

    private void pickBluetoothDevice() {
        if (pickScanning) return;
        ensureScanPermissions(() -> {
            if (!ensureBluetooth()) return;
            BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
            BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
            if (ad == null) return;
            BluetoothLeScanner sc0;
            try {
                sc0 = ad.getBluetoothLeScanner();
            } catch (Exception e) {
                sc0 = null;
            }
            if (sc0 == null) {
                setResult("BLE 스캔을 시작할 수 없어요");
                return;
            }
            final BluetoothLeScanner sc = sc0;
            stopPickScan();
            pickScanning = true;
            updateSettingLabels();
            setResult("주변 블루투스 기기 검색 중... (5초)");
            if (alive()) {
                pickDialog = new AlertDialog.Builder(this)
                        .setTitle("블루투스 기기 검색")
                        .setMessage("주변 기기를 찾는 중이에요... (최대 5초)")
                        .setNegativeButton("취소", (d, w) -> {
                            stopPickScan();
                            setResult("블루투스 검색을 취소했어요");
                        })
                        .show();
            }
            final LinkedHashMap<String, String> names = new LinkedHashMap<>();
            final LinkedHashMap<String, Integer> rssiMap = new LinkedHashMap<>();
            final ScanCallback cb = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, android.bluetooth.le.ScanResult result) {
                    BluetoothDevice d = result.getDevice();
                    if (d == null) return;
                    String name;
                    try {
                        name = d.getName();
                    } catch (Exception e) {
                        name = null;
                    }
                    if (name == null || name.isEmpty()) name = "(이름 없음)";
                    names.put(d.getAddress(), name);
                    Integer prev = rssiMap.get(d.getAddress());
                    if (prev == null || result.getRssi() > prev) rssiMap.put(d.getAddress(), result.getRssi());
                }

                @Override
                public void onScanFailed(int errorCode) {
                    post(() -> {
                        stopPickScan();
                        setResult("블루투스 검색 실패 (" + errorCode + ") — 다시 시도해 주세요");
                    });
                }
            };
            try {
                ScanSettings st = new ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
                sc.startScan(null, st, cb);
            } catch (Exception e) {
                stopPickScan();
                setResult("BLE 스캔 권한이 없어요");
                return;
            }
            pickScanner = sc;
            pickCb = cb;
            pickTimeout = () -> {
                stopPickScan();
                if (!alive()) return;
                if (names.isEmpty()) {
                    setResult("블루투스 기기를 찾지 못했어요. 차에 가까이서 다시 시도해 주세요.");
                    return;
                }
                // Stronger signals (closer devices) first.
                List<String> ordered = new ArrayList<>(names.keySet());
                ordered.sort((a, b) -> {
                    Integer ra = rssiMap.get(a), rb = rssiMap.get(b);
                    int va = ra == null ? Integer.MIN_VALUE : ra;
                    int vb = rb == null ? Integer.MIN_VALUE : rb;
                    return Integer.compare(vb, va);
                });
                final String[] addrs = ordered.toArray(new String[0]);
                String[] labels = new String[addrs.length];
                for (int i = 0; i < addrs.length; i++) {
                    Integer rr = rssiMap.get(addrs[i]);
                    labels[i] = names.get(addrs[i]) + " · " + addrs[i] + (rr == null ? "" : " · " + rr + " dBm");
                }
                new AlertDialog.Builder(this)
                        .setTitle("내 차 블루투스 선택")
                        .setItems(labels, (d2, w) -> {
                            String addr = addrs[w];
                            Prefs.setProxDevice(this, names.get(addr), addr);
                            updateSettingLabels();
                            setResult("블루투스 선택: " + names.get(addr) + " (" + addr + ")");
                            // Restart the scan with the new address filter.
                            syncService();
                        })
                        .show();
            };
            ui.postDelayed(pickTimeout, PICK_SCAN_MS);
        });
    }

    private void stopPickScan() {
        if (pickTimeout != null) {
            ui.removeCallbacks(pickTimeout);
            pickTimeout = null;
        }
        if (pickScanner != null && pickCb != null) {
            try {
                pickScanner.stopScan(pickCb);
            } catch (Exception ignored) {
            }
        }
        pickScanner = null;
        pickCb = null;
        if (pickDialog != null) {
            try {
                pickDialog.dismiss();
            } catch (Exception ignored) {
            }
            pickDialog = null;
        }
        boolean wasScanning = pickScanning;
        pickScanning = false;
        if (wasScanning && deviceBtn != null) updateSettingLabels();
    }

    // --------------------------------------------------------- formatting

    private String timeStr(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(ms));
    }

    private void applyStatus(Map<String, Object> rt) {
        if (statLockVal == null) return;
        if (rt == null || rt.isEmpty()) {
            statusView.setText("차량 상태를 받지 못했어요.");
            statLockVal.setText("—");
            statBattVal.setText("—");
            statRangeVal.setText("—");
            statTempVal.setText("—");
            return;
        }
        long online = BydApi.lng(rt.get("onlineState"));
        String lock = lockText(rt);
        statLockVal.setText(lock);
        boolean open = "열림".equals(lock);
        boolean locked = "잠김".equals(lock);
        statLockIcon.setImageResource(open ? R.drawable.ic_lock_open : R.drawable.ic_lock);
        statLockIcon.setColorFilter(open ? 0xFFFFB454 : (locked ? 0xFF6BDF9A : MUTED));

        double soc = BydApi.dbl(rt.get("elecPercent"));
        if (Double.isNaN(soc)) soc = BydApi.dbl(rt.get("powerBattery"));
        statBattVal.setText((!Double.isNaN(soc) && soc >= 0) ? ((int) Math.round(soc) + "%") : "—");

        double range = BydApi.dbl(rt.get("enduranceMileage"));
        if (Double.isNaN(range)) range = BydApi.dbl(rt.get("evEndurance"));
        statRangeVal.setText((!Double.isNaN(range) && range >= 0) ? ((int) Math.round(range) + "km") : "—");

        double temp = BydApi.dbl(rt.get("tempInCar"));
        statTempVal.setText((!Double.isNaN(temp) && temp > -100) ? (Math.round(temp) + "°") : "—");

        statusView.setText(formatDetail(rt, online, soc));
        updateHyundaiStatus(rt);
    }

    private String formatDetail(Map<String, Object> rt, long online, double soc) {
        StringBuilder sb = new StringBuilder();
        int lowTh = Prefs.lowBatteryThreshold(this);
        if (lowTh > 0 && !Double.isNaN(soc) && soc >= 0 && soc <= lowTh) {
            sb.append("⚠ 배터리 낮음 (").append((int) Math.round(soc)).append("%)\n");
        }
        if (online == 0) sb.append("차량 오프라인 (시동 꺼짐/잠자기)\n");
        sb.append("문: ").append(doorText(rt)).append(" · 창문: ").append(windowText(rt)).append("\n");
        sb.append(airText(rt));
        String chg = chargeLine(rt);
        if (!chg.isEmpty()) sb.append(" · ").append(chg);
        sb.append("\n");
        sb.append("시트: ").append(seatSummary(rt)).append("\n");
        long lk = Prefs.lastLock(this), ul = Prefs.lastUnlock(this);
        if (lk > 0 || ul > 0) {
            sb.append("최근 ");
            if (lk > 0) sb.append("잠금 ").append(timeStr(lk)).append(" ");
            if (ul > 0) sb.append("해제 ").append(timeStr(ul));
            sb.append("\n");
        }
        sb.append("(").append(new SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(new Date(lastRtAtMs))).append(" 기준)");
        int ac = ProximityService.alertCount;
        if (ac > 0) {
            sb.append("\n알림 ").append(ac).append("건");
            if (ProximityService.lastAlertText != null && !ProximityService.lastAlertText.isEmpty()) {
                sb.append(" · ").append(ProximityService.lastAlertText);
            }
        }
        return sb.toString().trim();
    }

    private String airText(Map<String, Object> rt) {
        long air = BydApi.lng(rt.get("airRunState"));
        String s;
        if (air == 1) s = "공조: 켜짐";
        else if (air == 2) s = "공조: 꺼짐";
        else s = "공조: —";
        double setTemp = BydApi.dbl(rt.get("mainSettingTempNew"));
        if (!Double.isNaN(setTemp) && setTemp > 0) {
            s += " (" + Math.round(setTemp) + "°C)";
        } else {
            long scale = BydApi.lng(rt.get("mainSettingTemp"));
            if (scale > 0 && scale <= 17) s += " (" + (scale + 14) + "°C)";
        }
        return s;
    }

    private String chargeLine(Map<String, Object> rt) {
        long charge = BydApi.lng(rt.get("chargeState"));
        if (charge == 1) {
            StringBuilder c = new StringBuilder("충전 중");
            double cp = BydApi.dbl(rt.get("chargePower"));
            if (Double.isNaN(cp)) {
                double rate = BydApi.dbl(rt.get("rate"));
                if (!Double.isNaN(rate) && rate < 0 && rate > -999) cp = Math.abs(rate);
            }
            if (!Double.isNaN(cp) && cp > 0) {
                String unit = BydApi.s(rt.get("chargePowerUnit"));
                if (unit.isEmpty()) unit = "kW";
                c.append(" · ").append(Math.round(cp * 10) / 10.0).append(" ").append(unit);
            }
            long fh = BydApi.lng(rt.get("fullHour"));
            long fm = BydApi.lng(rt.get("fullMinute"));
            if (fh >= 0 && fm >= 0) {
                c.append(" · 완충까지 ");
                if (fh > 0) c.append(fh).append("시간 ");
                c.append(fm).append("분");
            }
            return c.toString();
        }
        if (charge == 9) return "예약충전 대기";
        return "";
    }

    private String seatSummary(Map<String, Object> rt) {
        return "운전석 " + seatStateLabel(rt, "mainSeatHeatState", "mainSeatVentilationState")
                + " · 조수석 " + seatStateLabel(rt, "copilotSeatHeatState", "copilotSeatVentilationState")
                + " · 핸들 " + (isWheelOn(rt) ? "켜짐" : "꺼짐");
    }

    /** Only say "모두 닫힘" when every window is explicitly reported closed (1). */
    private String windowText(Map<String, Object> rt) {
        String[] keys = {"leftFrontWindow", "rightFrontWindow", "leftRearWindow", "rightRearWindow", "skylight"};
        String[] names = {"운전석", "보조석", "뒤왼쪽", "뒤오른쪽", "선루프"};
        StringBuilder sb = new StringBuilder();
        int unknown = 0;
        for (int i = 0; i < keys.length; i++) {
            long v = BydApi.lng(rt.get(keys[i]));
            if (v == 2) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(names[i]);
            } else if (v != 1) {
                unknown++;
            }
        }
        if (sb.length() == 0) return unknown == 0 ? "모두 닫힘" : "일부 미확인";
        return sb.toString() + " 열림" + (unknown > 0 ? " · 일부 미확인" : "");
    }

    /** Only say "잠김" when all four door locks are explicitly locked (2). */
    private String lockText(Map<String, Object> rt) {
        String[] keys = {"leftFrontDoorLock", "rightFrontDoorLock", "leftRearDoorLock", "rightRearDoorLock"};
        int locked = 0, unlocked = 0;
        for (String k : keys) {
            long v = BydApi.lng(rt.get(k));
            if (v == 2) locked++;
            else if (v == 1) unlocked++;
        }
        if (unlocked > 0) return "열림";
        if (locked == 4) return "잠김";
        return "미확인";
    }

    /** Only say "모두 닫힘" when every door/trunk is explicitly reported closed (0). */
    private String doorText(Map<String, Object> rt) {
        String[] keys = {"leftFrontDoor", "rightFrontDoor", "leftRearDoor", "rightRearDoor", "trunkLid", "forehold"};
        String[] names = {"운전석", "보조석", "뒤왼쪽", "뒤오른쪽", "트렁크", "프렁크"};
        StringBuilder sb = new StringBuilder();
        int unknown = 0;
        for (int i = 0; i < keys.length; i++) {
            long v = BydApi.lng(rt.get(keys[i]));
            if (v == 1) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(names[i]);
            } else if (v != 0) {
                unknown++;
            }
        }
        if (sb.length() == 0) return unknown == 0 ? "모두 닫힘" : "일부 미확인";
        return sb.toString() + " 열림" + (unknown > 0 ? " · 일부 미확인" : "");
    }
}
