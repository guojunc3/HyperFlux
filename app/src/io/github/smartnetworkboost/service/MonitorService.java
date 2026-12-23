package io.github.smartnetworkboost.service;

import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.quicksettings.TileService;

import io.github.smartnetworkboost.core.Config;
import io.github.smartnetworkboost.core.RuleEngine;
import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.core.StateMachine.Event;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.data.HistoryStore;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.util.Capabilities;

/**
 * Foreground traffic monitor and rule execution service.
 *
 * Android 15+ (targetSdk 36) does not allow starting a foreground service from
 * BOOT_COMPLETED or on a silent process restart. Only explicit user-originated
 * starts (Activity / Tile / Recovery notification) are allowed; boot and system
 * recovery show a user-tappable recovery notification instead of silently
 * claiming to monitor. FGS specialUse timeout is handled by onTimeout().
 */
public final class MonitorService extends Service {
    public static final String ACTION_START = "io.github.smartnetworkboost.START_MONITOR";
    public static final String ACTION_STOP_MONITOR = "io.github.smartnetworkboost.STOP_MONITOR";
    public static final String EXTRA_ORIGIN = NotificationHelper.EXTRA_ORIGIN;
    /** Latest real traffic sample; read-only snapshot for UI, never a source of boost state. */
    public static volatile RuleEngine.Sample lastSample;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StateManager sm;
    private TrafficMonitor monitor;
    private Runnable tick;
    private boolean running = false;
    private boolean gracefulStop = false;
    private String origin = "NONE";
    private long startedAtMs = 0L;

    @Override public void onCreate() {
        super.onCreate();
        NotificationHelper.ensureChannels(this);
        sm = StateManager.get(this);
        monitor = new TrafficMonitor(this);
        startForeground(NotificationHelper.ID_STATUS, statusNotification("初始化中"));
    }

    private android.app.Notification statusNotification(String detail) {
        return new android.app.Notification.Builder(this, NotificationHelper.CHANNEL_STATUS)
                .setSmallIcon(io.github.smartnetworkboost.R.drawable.ic_stat_boost)
                .setContentTitle("Smart NetworkBoost")
                .setContentText(detail)
                .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (intent != null) {
            if (NotificationHelper.ACTION_ACCEPT.equals(action)) {
                NotificationHelper.cancelPrompt(this);
                sm.transition(Event.USER_ACCEPT, "notification_accept", "notification");
            } else if (NotificationHelper.ACTION_DECLINE.equals(action)) {
                NotificationHelper.cancelPrompt(this);
                sm.transition(Event.USER_REJECT, "notification_decline", "notification");
            } else if (NotificationHelper.ACTION_STOP.equals(action)) {
                stopBoostByUser();
            }
        }

        boolean explicitUser = ACTION_START.equals(action);
        String reqOrigin = intent == null ? "SYSTEM_RESTART"
                : intent.getStringExtra(EXTRA_ORIGIN);
        if (reqOrigin == null) reqOrigin = explicitUser ? "USER" : "UNKNOWN";

        if (!explicitUser && Build.VERSION.SDK_INT >= 35) {
            // Silent boot / system restart FGS start is prohibited on Android 15+.
            gracefulStop("android15_background_start_restricted:" + reqOrigin, true);
            return START_NOT_STICKY;
        }

        Config cfg = sm.config();
        if (!cfg.smartEnabled && !sm.isBoostActive()) {
            gracefulStop("smart_disabled_no_monitor", false);
            return START_NOT_STICKY;
        }

        if (!running) {
            running = true;
            gracefulStop = false;
            origin = reqOrigin;
            startedAtMs = System.currentTimeMillis();
            sm.setMonitorStatus(true, origin, "", startedAtMs);
            NotificationHelper.cancelRecovery(this);
            scheduleNext();
            Logger.log(this, "monitor started origin=" + origin + " uidData="
                    + monitor.isNetworkStatsPermitted());
        }
        return START_STICKY;
    }

    /** Called on Android 8+ when a specialUse / dataSync foreground service hits its limit. */
    @Override public void onTimeout(int foregroundServiceType, int startId) {
        Logger.log(this, "onTimeout type=" + foregroundServiceType + " startId=" + startId);
        gracefulStop("android_fgs_timeout_type_" + foregroundServiceType, true);
        stopSelf(startId);
    }

    private void gracefulStop(String reason, boolean showRecovery) {
        running = false;
        gracefulStop = true;
        handler.removeCallbacksAndMessages(null);
        sm.setMonitorStatus(false, origin, reason, 0L);
        NotificationHelper.cancelStatus(this);
        stopForeground(STOP_FOREGROUND_REMOVE);
        if (showRecovery) {
            NotificationHelper.showRecovery(this, "后台监测已停止（" + reason + "），点击恢复", "USER");
        }
        Logger.log(this, "monitor stopped reason=" + reason);
    }

    private void scheduleNext() {
        tick = () -> {
            if (!running) return;
            try {
                doTick();
            } catch (Throwable t) {
                Logger.log(this, "monitor_tick_error: " + t);
                sm.transition(Event.ERROR_OCCURRED, "monitor_exception:" + t, "monitor");
            }
            if (running) handler.postDelayed(tick, Math.max(500L, sm.config().sampleIntervalMs));
        };
        handler.postDelayed(tick, Math.max(500L, sm.config().sampleIntervalMs));
    }

    private void doTick() {
        Config cfg = sm.config();
        if (!cfg.smartEnabled && !sm.isBoostActive()) {
            gracefulStop("smart_disabled_no_monitor", false);
            return;
        }
        String fgPkg = foregroundPackage();
        RuleEngine.Sample sample = monitor.sample(cfg, fgPkg);
        String sla = Capabilities.slaStatus();
        sm.machine.checkExpiry(sample.timeMs, sla);
        State state = sm.state();

        RuleEngine.Evaluation ev = sm.rules.evaluate(cfg, state, sample, sample.timeMs);
        lastSample = sample;
        HistoryStore hist = sm.history;
        hist.addSample(sample.timeMs, sample.downBytesPerSec, sample.upBytesPerSec,
                sample.uidDataAvailable ? -1 : 0, 0,
                state == State.AUTO_TEMP || state == State.MANUAL_PERSISTENT,
                sample.sampleErrorMs);

        if (ev.decision == RuleEngine.Decision.ASK) {
            if (cfg.notifyEnabled) {
                NotificationHelper.showPrompt(this, "下行 " + HistoryStore.formatMbps(ev.observedBps)
                        + " Mbps · 阈值 " + HistoryStore.formatMbps(ev.effectiveThresholdBps) + " Mbps");
            }
            sm.transition(Event.TRIGGER, "speed=" + ev.observedBps, "rule_engine");
        } else if (ev.decision == RuleEngine.Decision.AUTO_ON) {
            sm.transition(Event.USER_ACCEPT, "auto_rule", "rule_engine");
        } else if (ev.decision == RuleEngine.Decision.NOTIFY_ONLY) {
            if (cfg.notifyEnabled) NotificationHelper.showPrompt(this, "仅提醒模式（不会自动开启）");
        } else if (ev.decision == RuleEngine.Decision.END_AUTO) {
            sm.transition(Event.SPEED_LOW, "speed=" + ev.observedBps, "rule_engine");
        } else if (ev.decision != RuleEngine.Decision.NONE) {
            Logger.log(this, "rule " + ev.decision + " " + ev.reason);
        }

        State now = sm.state();
        String title = "Smart NetworkBoost · " + now;
        String text = "↓ " + HistoryStore.formatMbps(sample.downBytesPerSec)
                + " Mbps  ↑ " + HistoryStore.formatMbps(sample.upBytesPerSec)
                + " Mbps  UID=" + (sample.uidDataAvailable ? "yes" : "no")
                + "  Wi-Fi=" + (sample.onWifi ? "Y" : "N")
                + "  数据=" + (sample.onMobile ? "Y" : "N")
                + "  SLA=" + sla;
        NotificationHelper.showStatus(this, title, text);
        TileService.requestListeningState(this,
                new android.content.ComponentName(this, io.github.smartnetworkboost.service.QuickBoostTile.class));
    }

    private String foregroundPackage() {
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am == null) return null;
            java.util.List<android.app.ActivityManager.RunningAppProcessInfo> list =
                    am.getRunningAppProcesses();
            if (list == null) return null;
            for (android.app.ActivityManager.RunningAppProcessInfo p : list) {
                if (p.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                        && p.pkgList != null && p.pkgList.length > 0) {
                    return p.pkgList[0];
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private void stopBoostByUser() {
        NotificationHelper.cancelPrompt(this);
        sm.transition(Event.MANUAL_OFF, "user_stop", "notification");
    }

    @Override public void onDestroy() {
        boolean unexpected = running && !gracefulStop;
        String reason = unexpected ? "service_killed_by_system" : sm.getMonitorDegradedReason();
        running = false;
        handler.removeCallbacksAndMessages(null);
        sm.setMonitorStatus(false, origin, reason, 0L);
        NotificationHelper.cancelStatus(this);
        if (unexpected) {
            NotificationHelper.showRecovery(this,
                    "后台监测被系统终止，点击恢复监测", "USER");
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
