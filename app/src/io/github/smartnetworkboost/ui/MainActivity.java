package io.github.smartnetworkboost.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.smartnetworkboost.R;
import io.github.smartnetworkboost.core.Config;
import io.github.smartnetworkboost.core.RuleEngine;
import io.github.smartnetworkboost.core.StateMachine.Event;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.core.StatusSnapshot;
import io.github.smartnetworkboost.data.HistoryStore;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.service.MonitorService;
import io.github.smartnetworkboost.util.Capabilities;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Smart NetworkBoost v1.0.1 UI.
 * MIUIX / HyperOS visual language with Material You dynamic colors (Android 12+).
 * Business state is read exclusively from StateManager / capabilities / MonitorService;
 * this Activity keeps no independent copy of boost or monitor state.
 */
public final class MainActivity extends Activity {
    private static final int REQ_NOTIFICATION = 42;
    private static final String PREFS_UI = "snb_ui";
    private static final String KEY_THEME = "theme_mode";
    // 0=system DayNight, 1=light, 2=dark, 3=dynamic (Android 12+; falls back to system)
    private static final int THEME_SYSTEM = 0, THEME_LIGHT = 1, THEME_DARK = 2, THEME_DYNAMIC = 3;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (tab == Ui.PAGE_HOME || tab == Ui.PAGE_STATS || tab == Ui.PAGE_DIAG) render();
            handler.postDelayed(this, 1000L);
        }
    };

    private StateManager sm;
    private LinearLayout content;
    private LinearLayout tabBar;
    private TextView headerTitle;
    private TextView headerSub;
    private int tab = Ui.PAGE_HOME;
    private String appFilter = "";
    private boolean showAdvanced = false;
    private TextView speedTestStatus;
    private TextView interfaceStatus;
    private StatusSnapshot snap;

    @Override protected void attachBaseContext(Context newBase) {
        int mode = newBase.getSharedPreferences(PREFS_UI, MODE_PRIVATE).getInt(KEY_THEME, THEME_SYSTEM);
        if (mode == THEME_LIGHT || mode == THEME_DARK) {
            Configuration c = new Configuration(newBase.getResources().getConfiguration());
            c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | (mode == THEME_DARK ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            newBase = newBase.createConfigurationContext(c);
        }
        super.attachBaseContext(newBase);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        applyTheme();
        super.onCreate(savedInstanceState);
        sm = StateManager.get(this);
        sm.setObserver(t -> runOnUiThread(this::render));
        Capabilities.refreshAsync(this);

        LinearLayout outer = Ui.vert(this, 0);
        outer.setBackgroundColor(Ui.bg(this));

        // Header (MIUIX style, no large colored hero background)
        LinearLayout header = Ui.horiz(this);
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout headerText = Ui.vert(this, 0);
        headerText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerTitle = Ui.text(this, "Smart NetworkBoost", 20, Ui.textPrimary(this), true);
        headerSub = Ui.text(this, "HyperOS 原生多链路加速管理器", 11, Ui.textSecondary(this), false);
        headerText.addView(headerTitle);
        headerText.addView(headerSub);
        header.addView(headerText);
        header.addView(Ui.iconButton(this, R.drawable.ic_theme, Ui.textSecondary(this), v -> cycleTheme()));
        header.addView(Ui.iconButton(this, R.drawable.ic_refresh, Ui.textSecondary(this), v -> {
            Capabilities.refreshAsync(this);
            Toast.makeText(this, "正在刷新底层能力状态", Toast.LENGTH_SHORT).show();
            render();
        }));

        HorizontalScrollView tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabBar = Ui.horiz(this);
        tabBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 8));
        for (int i = 0; i < Ui.TABS.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, Ui.TABS[i], 13, Ui.textSecondary(this), true);
            t.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
            t.setBackgroundResource(R.drawable.bg_pill_inactive);
            t.setOnClickListener(v -> { tab = idx; render(); });
            tabBar.addView(t);
        }
        tabsScroll.addView(tabBar);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        content = Ui.vert(this, 16);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 40));
        scroll.addView(content);

        outer.addView(header);
        outer.addView(tabsScroll);
        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(outer);

        requestPermissionsIfNeeded();
        render();
        handler.post(ticker);
    }

    @Override protected void onResume() {
        super.onResume();
        Capabilities.refreshAsync(this);
        render();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        sm.setObserver(null);
        super.onDestroy();
    }

    private void applyTheme() {
        int mode = getSharedPreferences(PREFS_UI, MODE_PRIVATE).getInt(KEY_THEME, THEME_SYSTEM);
        if (mode == THEME_LIGHT) setTheme(R.style.Theme_SmartNetworkBoost_Light);
        else if (mode == THEME_DARK) setTheme(R.style.Theme_SmartNetworkBoost_Dark);
        else setTheme(R.style.Theme_SmartNetworkBoost); // DayNight, dynamic on API 31+
    }

    private void cycleTheme() {
        int mode = getSharedPreferences(PREFS_UI, MODE_PRIVATE).getInt(KEY_THEME, THEME_SYSTEM);
        String[] labels = {"跟随系统", "浅色", "深色", "动态配色"};
        int next = Build.VERSION.SDK_INT >= 31 ? (mode + 1) % 4 : (mode + 1) % 3;
        getSharedPreferences(PREFS_UI, MODE_PRIVATE).edit().putInt(KEY_THEME, next).apply();
        recreate();
        Toast.makeText(this, "主题：" + labels[next], Toast.LENGTH_SHORT).show();
    }

    private void requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
        }
    }

    private StatusSnapshot buildSnapshot() {
        StatusSnapshot s = new StatusSnapshot();
        Config c = sm.config();
        s.state = sm.state();
        s.smartEnabled = c.smartEnabled;
        s.boostActive = sm.isBoostActive();
        s.monitorRunning = sm.isMonitorRunning();
        s.monitorOrigin = sm.getMonitorOrigin();
        s.monitorDegradedReason = sm.getMonitorDegradedReason();
        s.monitorStartedAtMs = sm.getMonitorStartedAtMs();
        s.activatedAtMs = sm.machine.getActivatedAtMs();
        s.lastReason = sm.machine.getReason();
        s.lastSlaAtTransition = sm.machine.getLastSlaState();
        s.hasRoot = Capabilities.hasRoot();
        s.rootExtensionInstalled = Capabilities.rootExtensionInstalled();
        s.hook = Capabilities.hookInfo(this);
        s.slaStatus = Capabilities.slaStatus(this);
        s.totalRxBytes = Math.max(0L, TrafficStats.getTotalRxBytes());
        s.totalTxBytes = Math.max(0L, TrafficStats.getTotalTxBytes());
        s.hookConfig = sm.hookConfigJson();
        s.rootIni = c.toRootIni(s.boostActive);
        RuleEngine.Sample sample = MonitorService.lastSample;
        if (sample != null) {
            s.downBytesPerSec = sample.downBytesPerSec;
            s.upBytesPerSec = sample.upBytesPerSec;
            s.globalDataAvailable = sample.globalDataAvailable;
            s.uidDataAvailable = sample.uidDataAvailable;
            s.uidCoverageComplete = sample.uidCoverageComplete;
            s.globalExcludeAccurate = sample.globalExcludeAccurate;
            s.counterResetCount = sample.counterResetCount;
            s.precisionNote = sample.precisionNote == null ? "" : sample.precisionNote;
            s.wifiAvailable = sample.wifiAvailable;
            s.mobileAvailable = sample.mobileAvailable;
            s.onWifi = sample.onWifi;
            s.onMobile = sample.onMobile;
            s.batteryPercent = sample.batteryPercent;
            s.charging = sample.charging;
        }
        StringBuilder net = new StringBuilder();
        if (s.onWifi) net.append("Wi-Fi");
        if (s.onMobile) { if (net.length() > 0) net.append(" + "); net.append("移动数据"); }
        if (net.length() == 0) net.append("无活动数据网络");
        if (s.wifiAvailable && s.mobileAvailable) net.append(" · 双网均可用");
        s.networkSummary = net.toString();
        return s;
    }

    private void render() {
        snap = buildSnapshot();
        // Tab indicator
        for (int i = 0; i < tabBar.getChildCount(); i++) {
            TextView t = (TextView) tabBar.getChildAt(i);
            boolean active = i == tab;
            t.setTextColor(active ? Ui.color(this, R.color.snb_accent_text) : Ui.textSecondary(this));
            t.setBackgroundResource(active ? R.drawable.bg_pill : R.drawable.bg_pill_inactive);
        }
        headerSub.setText(snap.policySummary() + " · " + snap.capabilitySummary());
        headerSub.setTextColor(snap.state == State.ERROR ? Ui.error(this) : Ui.textSecondary(this));

        content.removeAllViews();
        switch (tab) {
            case Ui.PAGE_HOME: renderHome(snap); break;
            case Ui.PAGE_SMART: renderSmart(snap); break;
            case Ui.PAGE_APPS: renderApps(sm.config()); break;
            case Ui.PAGE_STATS: renderStats(snap); break;
            case Ui.PAGE_DIAG: renderDiagnostics(snap); break;
            default: renderSettings(snap); break;
        }
    }

    // ---------- A. Dashboard ----------
    private void renderHome(StatusSnapshot s) {
        Config c = sm.config();
        LinearLayout hero = Ui.card(this);
        hero.setBackgroundResource(R.drawable.bg_hero);
        LinearLayout statusLine = Ui.horiz(this);
        int statusColor = s.state == State.ERROR ? Ui.error(this)
                : s.boostActive ? Ui.ok(this) : Ui.accent(this);
        statusLine.addView(Ui.icon(this, s.boostActive ? R.drawable.ic_smart : R.drawable.ic_check,
                statusColor, 20));
        statusLine.addView(Ui.text(this, stateTitle(s), 17, Ui.textPrimary(this), true));
        statusLine.addView(Ui.chip(this, s.state.name(), statusColor, Ui.surface(this)));
        hero.addView(statusLine);

        String detail = s.boostActive
                ? "策略来源：" + (s.state == State.MANUAL_PERSISTENT ? "手动持续" : "自动临时")
                        + " · 已运行 " + Ui.durationMs(System.currentTimeMillis() - s.activatedAtMs)
                : s.state == State.AUTO_PENDING ? "检测到持续高速下载，等待您确认"
                : s.state == State.SMART_STANDBY ? "智能监测已就绪，等待触发条件"
                : "当前未启用加速，网络保持原生状态";
        hero.addView(Ui.subtitle(this, detail));
        if (s.lastReason != null && !s.lastReason.isEmpty()) {
            hero.addView(Ui.subtitle(this, "最近触发：" + s.lastReason + " · 来源：" + s.lastSource
                    + " · 当时 SLA：" + s.lastSlaAtTransition));
        }
        hero.addView(Ui.divider(this));
        LinearLayout speeds = Ui.horiz(this);
        speeds.addView(metric(this, "当前下载", Ui.speed(s.downBytesPerSec), R.drawable.ic_download));
        speeds.addView(metric(this, "当前上传", Ui.speed(s.upBytesPerSec), R.drawable.ic_upload));
        hero.addView(speeds);
        hero.addView(Ui.divider(this));
        LinearLayout facts = Ui.horiz(this);
        facts.addView(Ui.chip(this, "SLA " + s.slaStatus,
                s.slaStatus.startsWith("running") ? Ui.ok(this) : Ui.textSecondary(this), Ui.surface(this)));
        facts.addView(Ui.chip(this, "Hook " + s.hook.stage,
                s.hook.hooks > 0 ? Ui.ok(this) : Ui.neutral(this), Ui.surface(this)));
        facts.addView(Ui.chip(this, s.networkSummary, Ui.textSecondary(this), Ui.surface(this)));
        hero.addView(facts);
        content.addView(hero);

        // Core controls
        LinearLayout controls = Ui.card(this);
        controls.addView(Ui.switchRow(this, "智能监测", "持续监测全局下载流量，按阈值自动触发",
                c.smartEnabled, (v, on) -> {
                    sm.configStore.update(cfg -> cfg.smartEnabled = on);
                    if (on) startMonitor("USER");
                    else stopMonitor();
                    render();
                }));
        controls.addView(Ui.divider(this));
        controls.addView(Ui.switchRow(this, "手动持续加速", "独立于智能开关，不受低速自动结束影响",
                s.state == State.MANUAL_PERSISTENT, (v, on) -> {
                    if (on) {
                        sm.transition(Event.MANUAL_ON, "ui_manual_on", "ui");
                        startMonitor("TILE");
                    } else {
                        sm.transition(Event.MANUAL_OFF, "ui_manual_off", "ui");
                        if (!sm.config().smartEnabled) stopMonitor();
                    }
                    render();
                }));
        if (s.state == State.AUTO_TEMP || s.state == State.AUTO_PENDING) {
            controls.addView(Ui.divider(this));
            LinearLayout autoRow = Ui.horiz(this);
            autoRow.addView(Ui.subtitle(this, "临时加速剩余：" +
                    Ui.durationMs(Math.max(0L, sm.machine.getExpiresAtMs() - System.currentTimeMillis()))));
            autoRow.addView(Ui.actionButton(this, "立即结束", false, v -> {
                sm.transition(Event.USER_REJECT, "ui_stop_temp", "ui");
                render();
            }));
            controls.addView(autoRow);
        }
        content.addView(controls);

        // Monitoring health
        LinearLayout health = Ui.card(this);
        health.addView(Ui.title(this, "后台监测状态"));
        String monitorText = s.monitorRunning
                ? "运行中 · 来源 " + s.monitorOrigin + " · 已运行 "
                        + Ui.durationMs(System.currentTimeMillis() - s.monitorStartedAtMs)
                : "未运行";
        health.addView(Ui.subtitle(this, monitorText
                + (s.monitorDegradedReason.isEmpty() ? "" : " · 受限：" + s.monitorDegradedReason)));
        if (!s.monitorRunning && (c.smartEnabled || s.boostActive)) {
            health.addView(Ui.actionButton(this, "恢复监测", true, v -> startMonitor("USER")));
        } else if (s.monitorRunning) {
            health.addView(Ui.actionButton(this, "停止监测", false, v -> stopMonitor()));
        }
        health.addView(Ui.subtitle(this, "真实能力：Hook 加载 ≠ SLA 受理 ≠ 物理链路并发，请结合诊断与实测判断。"));
        content.addView(health);
    }

    private static LinearLayout metric(Context c, String label, String value, int iconRes) {
        LinearLayout l = Ui.vert(c, 0);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout head = Ui.horiz(c);
        head.addView(Ui.icon(c, iconRes, Ui.textSecondary(c), 14));
        head.addView(Ui.subtitle(c, label));
        l.addView(head);
        l.addView(Ui.text(c, value, 22, Ui.textPrimary(c), true));
        return l;
    }

    private static String stateTitle(StatusSnapshot s) {
        switch (s.state) {
            case MANUAL_PERSISTENT: return "手动持续加速";
            case AUTO_TEMP: return "自动临时加速";
            case AUTO_PENDING: return "等待确认加速";
            case SMART_STANDBY: return "智能监测待机";
            case ERROR: return "异常状态";
            default: return "原生状态 · 未干预";
        }
    }

    // ---------- B. Smart rules ----------
    private void renderSmart(StatusSnapshot s) {
        Config c = sm.config();
        LinearLayout basic = Ui.card(this);
        basic.addView(Ui.title(this, "核心触发参数"));
        EditText triggerMb = Ui.number(this, mbText(c.triggerBytesPerSec), 1);
        EditText dur = Ui.number(this, String.valueOf(c.triggerDurationSec), 0);
        EditText endMb = Ui.number(this, mbText(c.endBytesPerSec), 1);
        EditText endDur = Ui.number(this, String.valueOf(c.endDurationSec), 0);
        EditText minBoost = Ui.number(this, String.valueOf(c.minBoostSec), 0);
        EditText maxTemp = Ui.number(this, String.valueOf(c.maxTempBoostMin), 0);
        EditText cooldown = Ui.number(this, String.valueOf(c.cooldownMin), 0);
        basic.addView(Ui.row(this, "触发阈值 (MB/s, 1~200)", triggerMb));
        basic.addView(Ui.row(this, "触发持续 (秒, 1~60)", dur));
        basic.addView(Ui.row(this, "结束阈值 (MB/s, 0~20)", endMb));
        basic.addView(Ui.row(this, "低速持续 (秒, 3~60)", endDur));
        basic.addView(Ui.row(this, "最短加速 (秒, 0~300)", minBoost));
        basic.addView(Ui.row(this, "临时加速上限 (分钟, 5~240)", maxTemp));
        basic.addView(Ui.row(this, "提醒冷却 (分钟, 1~60)", cooldown));
        basic.addView(Ui.actionButton(this, "保存参数", true, v -> {
            sm.configStore.update(cfg -> {
                try {
                    cfg.triggerBytesPerSec = Math.round(Double.parseDouble(triggerMb.getText().toString()) * MB);
                    cfg.triggerDurationSec = Integer.parseInt(dur.getText().toString());
                    cfg.endBytesPerSec = Math.round(Double.parseDouble(endMb.getText().toString()) * MB);
                    cfg.endDurationSec = Integer.parseInt(endDur.getText().toString());
                    cfg.minBoostSec = Integer.parseInt(minBoost.getText().toString());
                    cfg.maxTempBoostMin = Integer.parseInt(maxTemp.getText().toString());
                    cfg.cooldownMin = Integer.parseInt(cooldown.getText().toString());
                } catch (NumberFormatException e) {
                    Toast.makeText(this, "数值格式错误，已保持旧值", Toast.LENGTH_SHORT).show();
                }
            });
            Toast.makeText(this, "参数已保存（超范围值自动收敛）", Toast.LENGTH_SHORT).show();
            render();
        }));
        content.addView(basic);

        LinearLayout modes = Ui.card(this);
        modes.addView(Ui.title(this, "触发策略"));
        modes.addView(choiceRow("触发方式", new String[]{"询问", "自动开启", "只提醒", "关闭"},
                c.triggerMode.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.triggerMode = Config.TriggerMode.values()[i])));
        modes.addView(choiceRow("流量方向", new String[]{"仅下载", "仅上传", "双向"},
                c.direction.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.direction = Config.Direction.values()[i])));
        modes.addView(choiceRow("监测范围", new String[]{"全局", "指定App", "全局排除", "仅前台", "前后台"},
                c.scope.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.scope = Config.Scope.values()[i])));
        modes.addView(choiceRow("网络类型", new String[]{"所有", "Wi-Fi", "移动数据", "双网可用"},
                c.networkType.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.networkType = Config.NetworkType.values()[i])));
        content.addView(modes);

        LinearLayout adv = Ui.card(this);
        LinearLayout advHeader = Ui.horiz(this);
        advHeader.addView(Ui.title(this, "高级条件"));
        advHeader.addView(Ui.actionButton(this, showAdvanced ? "收起" : "展开", false, v -> {
            showAdvanced = !showAdvanced; render();
        }));
        adv.addView(advHeader);
        if (showAdvanced) {
            adv.addView(switchRow("Wi-Fi 独立阈值", "按 Wi-Fi 环境单独设定触发阈值", c.wifiThresholdEnabled,
                    on -> sm.configStore.update(cfg -> cfg.wifiThresholdEnabled = on)));
            adv.addView(switchRow("移动数据独立阈值", "按蜂窝网络单独设定触发阈值", c.mobileThresholdEnabled,
                    on -> sm.configStore.update(cfg -> cfg.mobileThresholdEnabled = on)));
            adv.addView(switchRow("应用独立阈值", "允许单个应用覆盖全局阈值", c.perAppThresholdEnabled,
                    on -> sm.configStore.update(cfg -> cfg.perAppThresholdEnabled = on)));
            adv.addView(switchRow("低电量限制", "电量低于 " + c.lowBatteryPercent + "% 且未充电时不触发",
                    c.lowBatteryLimit, on -> sm.configStore.update(cfg -> cfg.lowBatteryLimit = on)));
            adv.addView(switchRow("移动数据流量警告", "单会话超过警告值时不自动开启",
                    c.mobileDataWarning, on -> sm.configStore.update(cfg -> cfg.mobileDataWarning = on)));
            adv.addView(switchRow("静默时段", c.quietStartHour + ":00 – " + c.quietEndHour + ":00 不提醒",
                    c.quietHoursEnabled, on -> sm.configStore.update(cfg -> cfg.quietHoursEnabled = on)));
            adv.addView(switchRow("自适应阈值推荐", "依据近 7 天下载分布给出建议，需确认后应用",
                    c.autoRecommendEnabled, on -> sm.configStore.update(cfg -> cfg.autoRecommendEnabled = on)));
            adv.addView(Ui.divider(this));
            adv.addView(Ui.subtitle(this, "采样间隔：" + c.sampleIntervalMs + " ms（可在设置中调整）"));
        }
        content.addView(adv);
    }

    // ---------- C. App management ----------
    private void renderApps(Config c) {
        LinearLayout search = Ui.card(this);
        search.addView(Ui.title(this, "应用管理"));
        search.addView(Ui.subtitle(this, "仅显式勾选的第三方 App 会进入原生白名单；双 Wi-Fi 与双数据独立控制。"));
        EditText filter = Ui.string(this, appFilter);
        filter.setHint("搜索应用名称或包名");
        search.addView(filter);
        LinearLayout btns = Ui.horiz(this);
        btns.addView(Ui.actionButton(this, "筛选", true, v -> {
            appFilter = filter.getText().toString().trim().toLowerCase(Locale.ROOT); render();
        }));
        btns.addView(Ui.actionButton(this, "清除筛选", false, v -> { appFilter = ""; render(); }));
        search.addView(btns);
        content.addView(search);

        PackageManager pm = getPackageManager();
        List<ApplicationInfo> infos = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        infos.sort((a, b) -> {
            boolean ua = (a.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            boolean ub = (b.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            if (ua != ub) return ua ? -1 : 1;
            return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
        });
        int shown = 0;
        for (ApplicationInfo info : infos) {
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            String label = info.loadLabel(pm).toString();
            if (!appFilter.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(appFilter)
                    && !info.packageName.toLowerCase(Locale.ROOT).contains(appFilter)) continue;
            if (++shown > 120) break;
            Config.AppRule rule = c.apps.get(info.packageName);
            LinearLayout card = Ui.card(this);
            LinearLayout head = Ui.horiz(this);
            LinearLayout meta = Ui.vert(this, 0);
            meta.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            meta.addView(Ui.title(this, label));
            meta.addView(Ui.subtitle(this, info.packageName + " · UID " + info.uid));
            head.addView(meta);
            SwitchLite enabled = new SwitchLite(this, rule != null, (Boolean on) -> {
                if (on) sm.configStore.update(cfg -> cfg.app(info.packageName));
                else sm.configStore.update(cfg -> cfg.apps.remove(info.packageName));
                render();
            });
            head.addView(enabled.view);
            card.addView(head);
            if (rule != null) {
                LinearLayout flags = Ui.horiz(this);
                flags.addView(flagChip("双 Wi-Fi", rule.doubleWifi, on ->
                        sm.configStore.update(cfg -> cfg.app(info.packageName).doubleWifi = on)));
                flags.addView(flagChip("双数据", rule.doubleData, on ->
                        sm.configStore.update(cfg -> cfg.app(info.packageName).doubleData = on)));
                flags.addView(flagChip("允许触发", rule.allowTrigger, on ->
                        sm.configStore.update(cfg -> cfg.app(info.packageName).allowTrigger = on)));
                flags.addView(flagChip("排除监测", rule.excludeMonitor, on ->
                        sm.configStore.update(cfg -> cfg.app(info.packageName).excludeMonitor = on)));
                flags.addView(flagChip("前台优先", rule.foregroundPriority, on ->
                        sm.configStore.update(cfg -> cfg.app(info.packageName).foregroundPriority = on)));
                card.addView(flags);
            }
            content.addView(card);
        }
        LinearLayout note = Ui.card(this);
        note.addView(Ui.subtitle(this, "已显示 " + shown + " 个第三方应用（上限 120）。未勾选的应用不会获得任何资格开放。"));
        content.addView(note);
    }

    private TextView flagChip(String label, boolean on, java.util.function.Consumer<Boolean> l) {
        CheckBox cb = Ui.check(this, label, on);
        cb.setTextSize(12);
        cb.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        cb.setOnCheckedChangeListener((v, checked) -> { l.accept(checked); render(); });
        return cb;
    }

    private static final class SwitchLite {
        final android.widget.Switch view;
        SwitchLite(Context c, boolean on, java.util.function.Consumer<Boolean> l) {
            view = new android.widget.Switch(c);
            view.setChecked(on);
            view.setOnCheckedChangeListener((v, checked) -> l.accept(checked));
        }
    }

    // ---------- D. Network & statistics ----------
    private void renderStats(StatusSnapshot s) {
        LinearLayout now = Ui.card(this);
        now.addView(Ui.title(this, "实时流量"));
        LinearLayout two = Ui.horiz(this);
        two.addView(metric(this, "下行速率", Ui.speed(s.downBytesPerSec), R.drawable.ic_download));
        two.addView(metric(this, "上行速率", Ui.speed(s.upBytesPerSec), R.drawable.ic_upload));
        now.addView(two);
        now.addView(Ui.divider(this));
        now.addView(Ui.subtitle(this, "累计接收 " + Ui.bytes(s.totalRxBytes) + " · 累计发送 " + Ui.bytes(s.totalTxBytes)));
        now.addView(Ui.subtitle(this, "当前网络：" + s.networkSummary));
        now.addView(Ui.subtitle(this, "全局统计：" + (s.globalDataAvailable ? "可用" : "不可用")
                + " · UID 统计：" + (s.uidDataAvailable ? "部分可用" : "不可用")
                + (s.uidCoverageComplete ? "（完整）" : "（不完整）")
                + " · 计数器重置：" + s.counterResetCount));
        if (!s.precisionNote.isEmpty()) now.addView(Ui.subtitle(this, "精度提示：" + s.precisionNote));
        content.addView(now);

        LinearLayout ifaces = Ui.card(this);
        ifaces.addView(Ui.title(this, "物理接口吞吐"));
        interfaceStatus = Ui.subtitle(this, "正在异步读取接口统计…");
        ifaces.addView(interfaceStatus);
        ifaces.addView(Ui.subtitle(this, "说明：接口级 RX/TX 需要 Root 扩展；多链路并发需实测接口同时有流量。"));
        content.addView(ifaces);
        Capabilities.interfaceRatesAsync(result -> runOnUiThread(() -> {
            if (interfaceStatus != null) {
                interfaceStatus.setText(result.ok
                        ? result.out.trim()
                        : "不可用：" + result.error + "（" + result.err + "）");
            }
        }));

        Long rec = sm.history.recommendTriggerBps();
        LinearLayout hist = Ui.card(this);
        hist.addView(Ui.title(this, "7 天统计与自适应阈值"));
        hist.addView(Ui.subtitle(this, "推荐触发阈值："
                + (rec == null ? "样本不足" : Ui.speed(rec))
                + "（依据未加速下载样本 P80，须用户确认后应用）"));
        hist.addView(Ui.actionButton(this, "主动测速并记录（消耗流量）", false, v ->
                new AlertDialog.Builder(this)
                        .setTitle("主动测速会消耗流量")
                        .setMessage("将从 " + sm.config().speedTestUrl + " 下载约 8 秒，请确认当前网络。")
                        .setPositiveButton("开始", (d, w) -> runSpeedTest())
                        .setNegativeButton("取消", null).show()));
        speedTestStatus = Ui.subtitle(this, "尚未测速");
        hist.addView(speedTestStatus);
        hist.addView(Ui.subtitle(this, "加速前后对比与历史采样：\n"
                + tail(join(sm.history.recentTransitions(12)), 1600)));
        content.addView(hist);
    }

    private void runSpeedTest() {
        Config c = sm.config();
        String net = "WIFI/MOBILE";
        SpeedTestTask task = new SpeedTestTask(c, net, 8, new SpeedTestTask.Listener() {
            @Override public void onProgress(long bytes, long elapsedMs, long bps, String error) {
                if (speedTestStatus != null) {
                    speedTestStatus.setText(error != null ? ("错误：" + error)
                            : "已下载 " + (bytes / 1024 / 1024) + " MB · "
                            + HistoryStore.formatMbps(bps) + " Mbps · " + (elapsedMs / 1000) + " 秒");
                }
            }
            @Override public void onDone(SpeedTestTask.Result r) {
                if (r.ok) sm.history.addSpeedTest(System.currentTimeMillis(), r.bytes, r.durationMs,
                        c.speedTestUrl, r.network);
                Logger.log(MainActivity.this, "speedtest ok=" + r.ok + " bps=" + r.bps + " err=" + r.error);
                render();
            }
        });
        task.execute();
    }

    // ---------- E. Diagnostics ----------
    private void renderDiagnostics(StatusSnapshot s) {
        LinearLayout diag = Ui.card(this);
        diag.addView(Ui.title(this, "底层能力诊断"));
        diag.addView(diagRow("SLA 状态", s.slaStatus,
                s.slaStatus.startsWith("running") ? Ui.ok(this) : Ui.neutral(this)));
        diag.addView(diagRow("LSPosed 加载", s.hook.stage + " · hooks=" + s.hook.hooks
                + " · HIT=" + s.hook.hits, s.hook.loaded ? Ui.ok(this) : Ui.neutral(this)));
        diag.addView(diagRow("Hook 注册 / 命中",
                (s.hook.hookRegistered ? "已注册" : "未注册") + " · " + s.hook.hits + " 次命中"
                        + (s.hook.lastHitTime > 0 ? " · 最近 " + Ui.durationMs(System.currentTimeMillis() - s.hook.lastHitTime) + "前" : ""),
                s.hook.hookRegistered ? Ui.ok(this) : Ui.warn(this)));
        if (!s.hook.lastError.isEmpty()) {
            diag.addView(Ui.subtitle(this, "Hook 错误：" + s.hook.lastError));
        }
        if (!s.hook.currentConfigVersion.isEmpty()) {
            diag.addView(Ui.subtitle(this, "配置版本：" + s.hook.currentConfigVersion
                    + " · 目标进程：" + s.hook.targetProcess + " · " + s.hook.targetClass + "#" + s.hook.targetMethod));
        }
        diag.addView(diagRow("Root / 扩展", (s.hasRoot ? "Root 可用" : "无 Root")
                + " · " + (s.rootExtensionInstalled ? "扩展已安装" : "扩展未安装"),
                s.hasRoot ? Ui.ok(this) : Ui.neutral(this)));
        diag.addView(diagRow("后台监测服务", s.monitorRunning ? "运行中 (" + s.monitorOrigin + ")" : "未运行",
                s.monitorRunning ? Ui.ok(this) : Ui.warn(this)));
        android.app.NotificationManager nm =
                (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean notifyGranted = nm != null && nm.areNotificationsEnabled();
        diag.addView(diagRow("通知权限", notifyGranted ? "已授予" : "未授予（无法弹出加速提醒）",
                notifyGranted ? Ui.ok(this) : Ui.error(this)));
        diag.addView(Ui.subtitle(this, "SLA 明细：" + s.slaStatus + "\nHook 原始记录："
                + tail(s.hook.raw, 500) + "\nHook 日志：\n" + tail(s.hook.log, 900)));
        content.addView(diag);

        LinearLayout logs = Ui.card(this);
        logs.addView(Ui.title(this, "状态变更与日志"));
        logs.addView(Ui.subtitle(this, tail(join(sm.history.recentTransitions(20)), 2200)
                + "\n\n应用日志：\n" + tail(Logger.readTail(this, 2200), 2200)));
        LinearLayout actions = Ui.horiz(this);
        actions.addView(Ui.actionButton(this, "导出诊断报告", true, v -> shareLog()));
        actions.addView(Ui.actionButton(this, "清空历史", false, v -> {
            sm.history.clearAll(); Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show(); render();
        }));
        logs.addView(actions);
        content.addView(logs);
    }

    private LinearLayout diagRow(String label, String value, int statusColor) {
        LinearLayout row = Ui.horiz(this);
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        row.addView(Ui.icon(this, R.drawable.ic_check, statusColor, 16));
        LinearLayout info = Ui.vert(this, 0);
        info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(Ui.title(this, label));
        info.addView(Ui.subtitle(this, value));
        row.addView(info);
        return row;
    }

    // ---------- F. Settings ----------
    private void renderSettings(StatusSnapshot s) {
        Config c = sm.config();
        LinearLayout caps = Ui.card(this);
        caps.addView(Ui.title(this, "底层能力开关"));
        caps.addView(switchRow("LSPosed 白名单开放", "需要安装并启用 LSPosed 模块",
                c.lspEnabled, on -> sm.configStore.update(cfg -> cfg.lspEnabled = on)));
        caps.addView(Ui.divider(this));
        caps.addView(switchRow("原生 SLA 策略", "启用小米原生双链路资格管理",
                c.nativeSlaEnabled, on -> sm.configStore.update(cfg -> cfg.nativeSlaEnabled = on)));
        caps.addView(Ui.divider(this));
        caps.addView(switchRow("双 Wi-Fi 资格开放", "仅影响已勾选双 Wi-Fi 的 App",
                c.doubleWifiEnabled, on -> sm.configStore.update(cfg -> cfg.doubleWifiEnabled = on)));
        caps.addView(Ui.divider(this));
        caps.addView(switchRow("双数据资格开放", "仅影响已勾选双数据的 App",
                c.doubleDataEnabled, on -> sm.configStore.update(cfg -> cfg.doubleDataEnabled = on)));
        caps.addView(Ui.divider(this));
        caps.addView(switchRow("Root 扩展（可选，默认关闭）",
                "仅用于 Settings / 名单持久化，默认不改路由",
                c.rootExtensionEnabled, on -> {
                    boolean enable = on;
                    if (enable && !Capabilities.rootExtensionInstalled()) {
                        Toast.makeText(this, "未检测到 Root 扩展，请先安装可选 Root ZIP", Toast.LENGTH_LONG).show();
                        enable = false;
                    }
                    final boolean value = enable;
                    sm.configStore.update(cfg -> cfg.rootExtensionEnabled = value);
                    render();
                }));
        content.addView(caps);

        LinearLayout prefs = Ui.card(this);
        prefs.addView(Ui.title(this, "通知与后台"));
        prefs.addView(switchRow("通知提醒", "触发加速和异常时显示通知",
                c.notifyEnabled, on -> sm.configStore.update(cfg -> cfg.notifyEnabled = on)));
        prefs.addView(Ui.divider(this));
        prefs.addView(switchRow("通知振动", "", c.notifyVibrate,
                on -> sm.configStore.update(cfg -> cfg.notifyVibrate = on)));
        prefs.addView(Ui.divider(this));
        EditText interval = Ui.number(this, String.valueOf(c.sampleIntervalMs), 0);
        prefs.addView(Ui.row(this, "采样间隔 (ms, 500~5000)", interval));
        prefs.addView(Ui.actionButton(this, "保存采样间隔", false, v -> {
            try {
                final int val = Integer.parseInt(interval.getText().toString());
                sm.configStore.update(cfg -> cfg.sampleIntervalMs = val);
                Toast.makeText(this, "已保存（超范围自动收敛）", Toast.LENGTH_SHORT).show();
            } catch (NumberFormatException e) {
                Toast.makeText(this, "格式错误", Toast.LENGTH_SHORT).show();
            }
        }));
        content.addView(prefs);

        LinearLayout about = Ui.card(this);
        about.addView(Ui.title(this, "主题、版本与恢复"));
        about.addView(Ui.actionButton(this, "切换主题（当前：" + themeLabel() + "）", false, v -> cycleTheme()));
        about.addView(Ui.subtitle(this, "Smart NetworkBoost v1.0.1 · targetSdk 36 · minSdk 26\n"
                + "视觉：MIUIX / HyperOS 风格 + Android 12+ Material You 动态配色（系统原生，无第三方 UI 依赖）"));
        about.addView(Ui.actionButton(this, "恢复默认配置", false, v ->
                new AlertDialog.Builder(this).setTitle("恢复默认配置？")
                        .setPositiveButton("恢复", (d, w) -> { sm.configStore.resetDefaults(); render(); })
                        .setNegativeButton("取消", null).show()));
        about.addView(Ui.actionButton(this, "恢复原生设置并关闭加速（含回滚）", false, v ->
                new AlertDialog.Builder(this)
                        .setTitle("确认恢复原生状态？")
                        .setMessage("将调用 Root 扩展精确还原备份的 Settings 值，并关闭加速状态。")
                        .setPositiveButton("恢复", (d, w) -> {
                            String r = sm.restoreAndReset();
                            Toast.makeText(this, r, Toast.LENGTH_LONG).show();
                            render();
                        })
                        .setNegativeButton("取消", null).show()));
        content.addView(about);
    }

    private String themeLabel() {
        int m = getSharedPreferences(PREFS_UI, MODE_PRIVATE).getInt(KEY_THEME, THEME_SYSTEM);
        return m == THEME_LIGHT ? "浅色" : m == THEME_DARK ? "深色"
                : m == THEME_DYNAMIC ? "动态配色" : "跟随系统";
    }

    // ---------- Helpers ----------
    private LinearLayout switchRow(String label, String desc, boolean checked,
                                   java.util.function.Consumer<Boolean> l) {
        return Ui.switchRow(this, label, desc, checked, (v, on) -> { l.accept(on); render(); });
    }

    private LinearLayout choiceRow(String label, String[] options, int selected,
                                   java.util.function.IntConsumer onPick) {
        LinearLayout l = Ui.vert(this, 0);
        l.addView(Ui.subtitle(this, label));
        LinearLayout r = Ui.horiz(this);
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, options[i], 12,
                    idx == selected ? Ui.color(this, R.color.snb_accent_text) : Ui.textSecondary(this), true);
            t.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
            t.setBackgroundResource(idx == selected ? R.drawable.bg_pill : R.drawable.bg_chip);
            if (idx != selected) t.getBackground().setTint(Ui.surfaceAlt(this));
            t.setOnClickListener(v -> { onPick.accept(idx); render(); });
            r.addView(t);
        }
        l.addView(r);
        return l;
    }

    private void shareLog() {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "Smart NetworkBoost v1.0.1 diagnostics");
            i.putExtra(Intent.EXTRA_TEXT, "UI=" + themeLabel() + " theme\n"
                    + "hookConfig=" + (snap == null ? "" : snap.hookConfig) + "\n\n"
                    + Logger.readTail(this, 16000));
            startActivity(Intent.createChooser(i, "导出诊断报告"));
        } catch (Throwable t) {
            Toast.makeText(this, "导出失败：" + t, Toast.LENGTH_SHORT).show();
        }
    }

    private void startMonitor(String origin) {
        try {
            Intent i = new Intent(this, MonitorService.class);
            i.setAction(MonitorService.ACTION_START);
            i.putExtra(MonitorService.EXTRA_ORIGIN, origin);
            startForegroundService(i);
        } catch (Throwable t) {
            Toast.makeText(this, "无法启动监测服务：" + t, Toast.LENGTH_LONG).show();
        }
    }

    private void stopMonitor() {
        try {
            Intent i = new Intent(this, MonitorService.class);
            i.setAction(MonitorService.ACTION_STOP_MONITOR);
            startService(i);
        } catch (Throwable ignored) {}
    }

    private static String mbText(long bps) {
        return String.format(Locale.US, "%.1f", bps / (1024.0 * 1024.0));
    }

    private static String tail(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private static String join(List<String> lines) {
        if (lines == null || lines.isEmpty()) return "(empty)";
        StringBuilder sb = new StringBuilder();
        for (String s : lines) { if (sb.length() > 0) sb.append('\n'); sb.append(s); }
        return sb.toString();
    }

    private static final long MB = 1024L * 1024L;
}
