package io.github.smartnetworkboost.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Bundle;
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
import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.core.StateMachine.Event;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.data.HistoryStore;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.service.MonitorService;
import io.github.smartnetworkboost.util.Capabilities;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Main UI: status, rules, app management, diagnostics, active speed calibration. */
public final class MainActivity extends Activity {
    private static final int REQ_NOTIFICATION = 42;
    private static final int REQ_USAGE_STATS = 43;

    private StateManager sm;
    private LinearLayout root;
    private TextView header;
    private int tab = 0;
    private String appFilter = "";
    private TextView speedTestStatus;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sm = StateManager.get(this);
        root = Ui.vertical(this);
        header = Ui.text(this, "");
        root.addView(header);
        HorizontalScrollView tabs = new HorizontalScrollView(this);
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"状态", "规则", "应用", "诊断", "测速"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button b = Ui.button(this, names[i], v -> { tab = idx; render(); });
            b.setMinWidth(150);
            tabBar.addView(b);
        }
        tabs.addView(tabBar);
        root.addView(tabs);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        requestPermissionsIfNeeded();
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
        }
    }

    private void render() {
        Config c = sm.config();
        Capabilities.HookInfo hook = Capabilities.hookInfo(this);
        String capability = "状态=" + sm.state()
                + " | LSP=" + (hook.loaded ? ("已加载 hooks=" + hook.hooks + " hits=" + hook.hits) : "未加载")
                + " | Root=" + (Capabilities.hasRoot() ? "可用" : "无")
                + " | Root扩展=" + (Capabilities.rootExtensionInstalled() ? "已安装" : "未安装")
                + " | SLA=" + Capabilities.slaStatus();
        header.setText(capability);
        header.setTextColor(Color.parseColor(
                sm.state() == State.ERROR ? "#FFB3261E" : "#FF202124"));
        int idx = root.indexOfChild(header);
        while (root.getChildCount() > idx + 1) root.removeViewAt(root.getChildCount() - 1);
        switch (tab) {
            case 0: renderStatus(c); break;
            case 1: renderRules(c); break;
            case 2: renderApps(c); break;
            case 3: renderDiagnostics(c, hook); break;
            default: renderSpeedTest(c); break;
        }
    }

    private void renderStatus(Config c) {
        root.addView(Ui.title(this, "运行状态与能力"));
        String dl = HistoryStore.formatMbps(Math.max(0L, TrafficStats.getTotalRxBytes() - 0L));
        root.addView(Ui.text(this,
                "当前状态：" + sm.state() + "（" + sm.machine.getReason() + "）\n"
                + "状态机最近变更：\n" + tail(join(sm.history.recentTransitions(5)), 1200)
                + "\n说明：Hook 加载 ≠ SLA 接受目标 UID ≠ 物理链路并发，请结合诊断与实测判断。"));
        root.addView(Ui.divider(root, this));

        CheckBox smart = Ui.check(this, "启用智能监测（默认关闭）", c.smartEnabled);
        smart.setOnCheckedChangeListener((v, on) -> {
            sm.configStore.update(cfg -> cfg.smartEnabled = on);
            if (on) startMonitor();
            else stopMonitor();
            render();
        });
        root.addView(smart);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(Ui.button(this, "手动持续加速", v -> {
            sm.transition(Event.MANUAL_ON, "ui_manual_on", "ui");
            render();
        }));
        actions.addView(Ui.button(this, "关闭手动加速", v -> {
            sm.transition(Event.MANUAL_OFF, "ui_manual_off", "ui");
            render();
        }));
        actions.addView(Ui.button(this, "启动监测服务", v -> startMonitor()));
        root.addView(actions);

        CheckBox rootExt = Ui.check(this, "启用可选 Root 扩展（仅名单/Settings，不改路由）", c.rootExtensionEnabled);
        rootExt.setOnCheckedChangeListener((v, on) -> {
            boolean enable = on;
            if (enable && !Capabilities.rootExtensionInstalled()) {
                Toast.makeText(this, "未检测到 Root 扩展 ZIP，请先安装可选 Root 扩展", Toast.LENGTH_LONG).show();
                enable = false;
                rootExt.setChecked(false);
            }
            final boolean value = enable;
            sm.configStore.update(cfg -> cfg.rootExtensionEnabled = value);
            render();
        });
        root.addView(rootExt);

        root.addView(Ui.button(this, "恢复原生设置并关闭加速（含 Root 扩展回滚）", v ->
                new AlertDialog.Builder(this)
                        .setTitle("确认恢复原生状态？")
                        .setMessage("将调用 Root 扩展 restore 精确还原备份的 Settings 值，并关闭加速状态。")
                        .setPositiveButton("恢复", (d, w) -> {
                            String r = sm.restoreAndReset();
                            Toast.makeText(this, r, Toast.LENGTH_LONG).show();
                            render();
                        })
                        .setNegativeButton("取消", null).show()));
        root.addView(Ui.text(this, "下行累计：" + dl + " MB · 轮询间隔：" + c.sampleIntervalMs + " ms"));
    }

    private void renderRules(Config c) {
        root.addView(Ui.title(this, "智能规则（修改即时生效并持久化）"));
        EditText triggerMb = Ui.number(this, mbText(c.triggerBytesPerSec), 1);
        EditText dur = Ui.number(this, String.valueOf(c.triggerDurationSec), 0);
        EditText endMb = Ui.number(this, mbText(c.endBytesPerSec), 1);
        EditText endDur = Ui.number(this, String.valueOf(c.endDurationSec), 0);
        EditText minBoost = Ui.number(this, String.valueOf(c.minBoostSec), 0);
        EditText maxTemp = Ui.number(this, String.valueOf(c.maxTempBoostMin), 0);
        EditText cooldown = Ui.number(this, String.valueOf(c.cooldownMin), 0);
        EditText interval = Ui.number(this, String.valueOf(c.sampleIntervalMs), 0);
        EditText lowBattery = Ui.number(this, String.valueOf(c.lowBatteryPercent), 0);
        EditText quietStart = Ui.number(this, String.valueOf(c.quietStartHour), 0);
        EditText quietEnd = Ui.number(this, String.valueOf(c.quietEndHour), 0);

        root.addView(Ui.row(this, "触发阈值 (MB/s, 1~200)", triggerMb));
        root.addView(Ui.row(this, "触发持续 (秒, 1~60)", dur));
        root.addView(Ui.row(this, "结束阈值 (MB/s, 0~20)", endMb));
        root.addView(Ui.row(this, "低速持续 (秒, 3~60)", endDur));
        root.addView(Ui.row(this, "最短加速 (秒, 0~300)", minBoost));
        root.addView(Ui.row(this, "临时加速上限 (分钟, 5~240)", maxTemp));
        root.addView(Ui.row(this, "提醒冷却 (分钟, 1~60)", cooldown));
        root.addView(Ui.row(this, "采样间隔 (ms, 500~5000)", interval));
        root.addView(Ui.row(this, "低电量阈值 (%)", lowBattery));
        root.addView(Ui.row(this, "静默开始/结束 (时)", quietStart));
        root.addView(quietEnd);

        Button save = Ui.button(this, "保存规则", v -> {
            sm.configStore.update(cfg -> {
                try {
                    cfg.triggerBytesPerSec = Math.round(Double.parseDouble(triggerMb.getText().toString()) * MB);
                    cfg.triggerDurationSec = Integer.parseInt(dur.getText().toString());
                    cfg.endBytesPerSec = Math.round(Double.parseDouble(endMb.getText().toString()) * MB);
                    cfg.endDurationSec = Integer.parseInt(endDur.getText().toString());
                    cfg.minBoostSec = Integer.parseInt(minBoost.getText().toString());
                    cfg.maxTempBoostMin = Integer.parseInt(maxTemp.getText().toString());
                    cfg.cooldownMin = Integer.parseInt(cooldown.getText().toString());
                    cfg.sampleIntervalMs = Integer.parseInt(interval.getText().toString());
                    cfg.lowBatteryPercent = Integer.parseInt(lowBattery.getText().toString());
                    cfg.quietStartHour = Integer.parseInt(quietStart.getText().toString());
                    cfg.quietEndHour = Integer.parseInt(quietEnd.getText().toString());
                } catch (NumberFormatException e) {
                    Toast.makeText(this, "数值格式错误，已保持旧值", Toast.LENGTH_SHORT).show();
                }
            });
            Toast.makeText(this, "规则已保存（超范围值自动收敛）", Toast.LENGTH_SHORT).show();
            render();
        });
        root.addView(save);

        root.addView(Ui.title(this, "触发方式 / 方向 / 范围 / 网络"));
        root.addView(choiceRow("触发方式", new String[]{"询问", "自动开启", "只提醒", "关闭"},
                c.triggerMode.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.triggerMode = Config.TriggerMode.values()[i])));
        root.addView(choiceRow("流量方向", new String[]{"仅下载", "仅上传", "双向"},
                c.direction.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.direction = Config.Direction.values()[i])));
        root.addView(choiceRow("监测范围", new String[]{"全局", "指定App", "全局排除", "仅前台", "前后台"},
                c.scope.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.scope = Config.Scope.values()[i])));
        root.addView(choiceRow("网络类型", new String[]{"所有", "Wi-Fi", "移动数据", "双网可用"},
                c.networkType.ordinal(), i -> sm.configStore.update(cfg ->
                        cfg.networkType = Config.NetworkType.values()[i])));

        root.addView(Ui.title(this, "高级条件"));
        addToggle("Wi-Fi 独立阈值", c.wifiThresholdEnabled, on -> sm.configStore.update(cfg -> cfg.wifiThresholdEnabled = on));
        addToggle("移动数据独立阈值", c.mobileThresholdEnabled, on -> sm.configStore.update(cfg -> cfg.mobileThresholdEnabled = on));
        addToggle("App 独立阈值", c.perAppThresholdEnabled, on -> sm.configStore.update(cfg -> cfg.perAppThresholdEnabled = on));
        addToggle("低电量限制", c.lowBatteryLimit, on -> sm.configStore.update(cfg -> cfg.lowBatteryLimit = on));
        addToggle("移动数据流量警告", c.mobileDataWarning, on -> sm.configStore.update(cfg -> cfg.mobileDataWarning = on));
        addToggle("静默时段", c.quietHoursEnabled, on -> sm.configStore.update(cfg -> cfg.quietHoursEnabled = on));
        addToggle("自适应阈值推荐", c.autoRecommendEnabled, on -> sm.configStore.update(cfg -> cfg.autoRecommendEnabled = on));
        addToggle("通知提醒", c.notifyEnabled, on -> sm.configStore.update(cfg -> cfg.notifyEnabled = on));
        addToggle("通知振动", c.notifyVibrate, on -> sm.configStore.update(cfg -> cfg.notifyVibrate = on));
        addToggle("双 Wi-Fi 资格开放", c.doubleWifiEnabled, on -> sm.configStore.update(cfg -> cfg.doubleWifiEnabled = on));
        addToggle("双数据资格开放", c.doubleDataEnabled, on -> sm.configStore.update(cfg -> cfg.doubleDataEnabled = on));
        addToggle("原生 SLA 策略", c.nativeSlaEnabled, on -> sm.configStore.update(cfg -> cfg.nativeSlaEnabled = on));
        addToggle("LSP 钩子白名单", c.lspEnabled, on -> sm.configStore.update(cfg -> cfg.lspEnabled = on));

        root.addView(Ui.button(this, "恢复默认配置", v ->
                new AlertDialog.Builder(this).setTitle("恢复默认？")
                        .setPositiveButton("恢复", (d, w) -> { sm.configStore.resetDefaults(); render(); })
                        .setNegativeButton("取消", null).show()));
    }

    private void renderApps(Config c) {
        root.addView(Ui.title(this, "应用管理（仅显式勾选的第三方 App）"));
        EditText filter = Ui.string(this, appFilter);
        filter.setHint("输入包名筛选");
        root.addView(filter);
        root.addView(Ui.button(this, "应用筛选", v -> { appFilter = filter.getText().toString().toLowerCase(Locale.ROOT); render(); }));

        PackageManager pm = getPackageManager();
        List<ApplicationInfo> infos = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        infos.sort((a, b) -> {
            boolean ua = (a.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            boolean ub = (b.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            if (ua != ub) return ua ? -1 : 1;
            String an = a.loadLabel(pm).toString();
            String bn = b.loadLabel(pm).toString();
            return an.compareToIgnoreCase(bn);
        });
        int shown = 0;
        for (ApplicationInfo info : infos) {
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (!appFilter.isEmpty() && !info.packageName.toLowerCase(Locale.ROOT).contains(appFilter)) continue;
            if (++shown > 120) break;
            String label = info.loadLabel(pm) + "\n" + info.packageName
                    + " · UID " + info.uid;
            CheckBox cb = Ui.check(this, label, c.apps.containsKey(info.packageName));
            cb.setOnCheckedChangeListener((v, on) -> {
                if (on) sm.configStore.update(cfg -> cfg.app(info.packageName));
                else sm.configStore.update(cfg -> cfg.apps.remove(info.packageName));
            });
            root.addView(cb);
            if (c.apps.containsKey(info.packageName)) {
                Config.AppRule r = c.apps.get(info.packageName);
                LinearLayout flags = new LinearLayout(this);
                flags.setOrientation(LinearLayout.HORIZONTAL);
                addSmallFlag(flags, "触发", r.allowTrigger, on -> sm.configStore.update(cfg -> cfg.app(info.packageName).allowTrigger = on));
                addSmallFlag(flags, "排除", r.excludeMonitor, on -> sm.configStore.update(cfg -> cfg.app(info.packageName).excludeMonitor = on));
                addSmallFlag(flags, "双WiFi", r.doubleWifi, on -> sm.configStore.update(cfg -> cfg.app(info.packageName).doubleWifi = on));
                addSmallFlag(flags, "双数据", r.doubleData, on -> sm.configStore.update(cfg -> cfg.app(info.packageName).doubleData = on));
                addSmallFlag(flags, "前台优先", r.foregroundPriority, on -> sm.configStore.update(cfg -> cfg.app(info.packageName).foregroundPriority = on));
                root.addView(flags);
            }
        }
        root.addView(Ui.text(this, "已显示 " + shown + " 个第三方应用。双 Wi-Fi / 双数据勾选后才会进入白名单。"));
    }

    private void renderDiagnostics(Config c, Capabilities.HookInfo hook) {
        root.addView(Ui.title(this, "诊断与底层能力"));
        String iface = Capabilities.interfaceRates();
        root.addView(Ui.text(this,
                "Hook 状态：" + hook.raw + "\n"
                + "Hook 日志：\n" + tail(hook.log, 1500) + "\n"
                + "SLA 状态：" + Capabilities.slaStatus() + "\n"
                + "Root：" + (Capabilities.hasRoot() ? "可用" : "不可用")
                + " · Root 扩展：" + (Capabilities.rootExtensionInstalled() ? "已安装" : "未安装") + "\n"
                + "NetworkStatsManager 权限：" + (new io.github.smartnetworkboost.service.TrafficMonitor(this).isNetworkStatsPermitted() ? "已授予" : "未授予") + "\n"
                + "接口统计（root）：\n" + tail(iface, 1000) + "\n"
                + "注意：资格开放和 SLA 受理不等于物理双链路并发。"));
        root.addView(Ui.title(this, "状态变更记录"));
        root.addView(Ui.text(this, tail(join(sm.history.recentTransitions(20)), 2500)));
        root.addView(Ui.button(this, "导出诊断日志到剪贴板/分享", v -> shareLog()));
        root.addView(Ui.button(this, "清空历史记录", v -> {
            sm.history.clearAll();
            Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show();
            render();
        }));
    }

    private void renderSpeedTest(Config c) {
        root.addView(Ui.title(this, "主动测速与自适应阈值"));
        root.addView(Ui.text(this,
                "测速由您主动发起，会消耗移动数据/Wi-Fi 流量（最多约 100 MB）。\n"
                + "测速地址：" + c.speedTestUrl + "\n"
                + "最近 7 天基于未加速下载样本 P80 的推荐阈值："
                + (sm.history.recommendTriggerBps() == null ? "样本不足" :
                   HistoryStore.formatMbps(sm.history.recommendTriggerBps()) + " MB/s")));
        speedTestStatus = Ui.text(this, "尚未测速");
        root.addView(speedTestStatus);
        root.addView(Ui.button(this, "开始 8 秒主动测速（消耗流量）", v -> {
            new AlertDialog.Builder(this)
                    .setTitle("主动测速会消耗流量")
                    .setMessage("将从 " + c.speedTestUrl + " 下载约 8 秒，建议连接 Wi-Fi 后继续。")
                    .setPositiveButton("开始测速", (d, w) -> runSpeedTest(c))
                    .setNegativeButton("取消", null).show();
        }));
        root.addView(Ui.button(this, "应用推荐阈值（需确认）", v -> {
            Long rec = sm.history.recommendTriggerBps();
            if (rec == null) {
                Toast.makeText(this, "样本不足，请先积累 7 天数据或主动测速", Toast.LENGTH_SHORT).show();
                return;
            }
            final long value = rec;
            new AlertDialog.Builder(this)
                    .setTitle("应用推荐触发阈值？")
                    .setMessage("将触发阈值设为 " + HistoryStore.formatMbps(value) + " MB/s")
                    .setPositiveButton("确认应用", (d, w) -> {
                        sm.configStore.update(cfg -> cfg.triggerBytesPerSec = value);
                        render();
                    })
                    .setNegativeButton("取消", null).show();
        }));
        root.addView(Ui.title(this, "历史测速记录"));
        root.addView(Ui.text(this, tail(join(sm.history.recentSpeedTests(10)), 2000)));
    }

    private void runSpeedTest(Config c) {
        String net = "WIFI/MOBILE";
        SpeedTestTask task = new SpeedTestTask(c, net, 8, new SpeedTestTask.Listener() {
            @Override public void onProgress(long bytes, long elapsedMs, long bps, String error) {
                if (speedTestStatus != null) {
                    speedTestStatus.setText(error != null ? ("错误：" + error)
                            : "已下载 " + (bytes / 1024 / 1024) + " MB · "
                            + HistoryStore.formatMbps(bps) + " Mbps · "
                            + (elapsedMs / 1000) + " 秒");
                }
            }
            @Override public void onDone(SpeedTestTask.Result r) {
                if (r.ok) sm.history.addSpeedTest(System.currentTimeMillis(), r.bytes, r.durationMs, c.speedTestUrl, r.network);
                Logger.log(MainActivity.this, "speedtest ok=" + r.ok + " bps=" + r.bps + " err=" + r.error);
                render();
            }
        });
        task.execute();
    }

    private void shareLog() {
        try {
            File f = Logger.getLogFile(this);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "Smart NetworkBoost diagnostics");
            i.putExtra(Intent.EXTRA_TEXT, Logger.readTail(this, 16000));
            startActivity(Intent.createChooser(i, "导出诊断日志"));
        } catch (Throwable t) {
            Toast.makeText(this, "导出失败：" + t, Toast.LENGTH_SHORT).show();
        }
    }

    private void startMonitor() {
        try { startForegroundService(new Intent(this, MonitorService.class)); }
        catch (Throwable t) { Toast.makeText(this, "无法启动服务：" + t, Toast.LENGTH_LONG).show(); }
    }

    private void stopMonitor() {
        stopService(new Intent(this, MonitorService.class));
    }

    private LinearLayout choiceRow(String label, String[] options, int selected, java.util.function.IntConsumer onPick) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(Ui.text(this, label));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            Button b = Ui.button(this, options[i], v -> { onPick.accept(idx); render(); });
            b.setBackgroundColor(Color.parseColor(idx == selected ? "#FFBBDEFB" : "#FFE0E0E0"));
            r.addView(b);
        }
        l.addView(r);
        return l;
    }

    private void addToggle(String label, boolean on, java.util.function.Consumer<Boolean> setter) {
        CheckBox cb = Ui.check(this, label, on);
        cb.setOnCheckedChangeListener((v, checked) -> { setter.accept(checked); });
        root.addView(cb);
    }

    private void addSmallFlag(LinearLayout parent, String label, boolean on, java.util.function.Consumer<Boolean> setter) {
        CheckBox cb = Ui.check(this, label, on);
        cb.setTextSize(11);
        cb.setOnCheckedChangeListener((v, checked) -> setter.accept(checked));
        parent.addView(cb);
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
