package io.github.smartnetworkboost.service;

import android.app.Service;
import android.content.Intent;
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

/** Foreground traffic monitor and rule execution service. */
public final class MonitorService extends Service {
    public static final String ACTION_START = "io.github.smartnetworkboost.START_MONITOR";
    public static final String ACTION_STOP_MONITOR = "io.github.smartnetworkboost.STOP_MONITOR";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StateManager sm;
    private TrafficMonitor monitor;
    private Runnable tick;
    private boolean running = false;

    @Override public void onCreate() {
        super.onCreate();
        NotificationHelper.ensureChannels(this);
        sm = StateManager.get(this);
        monitor = new TrafficMonitor(this);
        startForeground(NotificationHelper.ID_STATUS,
                new android.app.Notification.Builder(this, NotificationHelper.CHANNEL_STATUS)
                        .setSmallIcon(io.github.smartnetworkboost.R.drawable.ic_stat_boost)
                        .setContentTitle("Smart NetworkBoost")
                        .setContentText("监测中 · " + sm.state())
                        .build());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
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
        if (!running) {
            running = true;
            scheduleNext();
            Logger.log(this, "monitor started, uidData=" + monitor.isNetworkStatsPermitted());
        }
        return START_STICKY;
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
        String fgPkg = foregroundPackage();
        RuleEngine.Sample sample = monitor.sample(cfg, fgPkg);
        State state = sm.state();
        sm.machine.checkExpiry(sample.timeMs, "UNKNOWN");
        state = sm.state();

        RuleEngine.Evaluation ev = sm.rules.evaluate(cfg, state, sample, sample.timeMs);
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
                + "  数据=" + (sample.onMobile ? "Y" : "N");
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
        running = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
