package io.github.smartnetworkboost.core;

import android.content.Context;

import io.github.smartnetworkboost.core.StateMachine.Event;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.core.StateMachine.Transition;
import io.github.smartnetworkboost.data.ConfigStore;
import io.github.smartnetworkboost.data.HistoryStore;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.util.Capabilities;

/** Application-wide coordinator for state, config, rule engine and capability application. */
public final class StateManager {
    private static final String STATE_PREFS = "snb_state";
    private static final String KEY_STATE = "state_snapshot";

    private static StateManager instance;

    public final ConfigStore configStore;
    public final StateMachine machine;
    public final RuleEngine rules;
    public final HistoryStore history;
    private final Context ctx;

    public interface Observer { void onStateChanged(Transition t); }

    private Observer observer;

    /** Runtime foreground-monitor status; never persisted and never conflated with SLA status. */
    private volatile boolean monitorRunning = false;
    private volatile String monitorOrigin = "NONE";
    private volatile String monitorDegradedReason = "";
    private volatile long monitorStartedAtMs = 0L;

    public static synchronized StateManager get(Context ctx) {
        if (instance == null) instance = new StateManager(ctx.getApplicationContext());
        return instance;
    }

    private StateManager(Context ctx) {
        this.ctx = ctx;
        this.configStore = new ConfigStore(ctx);
        this.machine = new StateMachine();
        this.rules = new RuleEngine();
        this.history = new HistoryStore(ctx);
        String saved = ctx.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_STATE, "");
        Config cfg = configStore.get();
        machine.restore(saved, System.currentTimeMillis(), Capabilities.slaStatus());
        if (!cfg.smartEnabled && machine.getState() != State.MANUAL_PERSISTENT) {
            machine.onEvent(Event.DISABLE, System.currentTimeMillis(), "smart_disabled", "init",
                    Capabilities.slaStatus(), cfg.minBoostSec * 1000L, cfg.maxTempBoostMin * 60_000L);
        }
        machine.setListener(t -> {
            persistState();
            history.addTransition(t.toString());
            Logger.log(ctx, "STATE " + t);
            notifyObserver(t);
        });
        persistState();
        configStore.addListener(c -> {
            // Closing smart monitoring must NOT close an active MANUAL_PERSISTENT boost.
            if (!c.smartEnabled && machine.getState() == State.MANUAL_PERSISTENT) {
                applyCapabilities();
            } else if (!c.smartEnabled && machine.getState() != State.OFF) {
                transition(Event.DISABLE, "smart_disabled", "config");
            } else if (c.smartEnabled && machine.getState() == State.OFF) {
                transition(Event.ENABLE_SMART, "smart_enabled", "config");
            } else {
                applyCapabilities();
            }
        });
    }

    public void setObserver(Observer o) { this.observer = o; }

    public Config config() { return configStore.get(); }
    public State state() { return machine.getState(); }
    /** True only when a real boost state is active, independent of smartEnabled. */
    public boolean isBoostActive() { return machine.isBoostActive(); }

    public boolean isMonitorRunning() { return monitorRunning; }
    public String getMonitorOrigin() { return monitorOrigin; }
    public String getMonitorDegradedReason() { return monitorDegradedReason; }
    public long getMonitorStartedAtMs() { return monitorStartedAtMs; }

    public void setMonitorStatus(boolean running, String origin, String degradedReason, long startedAtMs) {
        this.monitorRunning = running;
        this.monitorOrigin = origin == null ? "NONE" : origin;
        this.monitorDegradedReason = degradedReason == null ? "" : degradedReason;
        this.monitorStartedAtMs = startedAtMs;
        notifyObserver(null);
    }

    private void notifyObserver(Transition t) {
        if (observer != null) {
            try { observer.onStateChanged(t); } catch (Throwable ignored) {}
        }
    }

    public Transition transition(Event event, String detail, String source) {
        Config c = config();
        String sla = Capabilities.slaStatus();
        String d = detail == null ? "" : detail;
        if (event == Event.MANUAL_OFF && c.smartEnabled) d += " smart";
        Transition t = machine.onEvent(event, System.currentTimeMillis(), d, source, sla,
                c.minBoostSec * 1000L, c.maxTempBoostMin * 60_000L);
        applyCapabilities();
        return t;
    }

    public void restoreOnBoot() {
        Config c = config();
        String saved = ctx.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_STATE, "");
        machine.restore(saved, System.currentTimeMillis(), Capabilities.slaStatus());
        if (!c.smartEnabled && machine.getState() != State.MANUAL_PERSISTENT) {
            machine.onEvent(Event.DISABLE, System.currentTimeMillis(), "smart_disabled", "boot",
                    Capabilities.slaStatus(), c.minBoostSec * 1000L, c.maxTempBoostMin * 60_000L);
        }
        applyCapabilities();
        Logger.log(ctx, "boot restore state=" + machine.getState());
    }

    public void applyCapabilities() {
        String result = Capabilities.applyBoost(ctx, config(), machine.getState());
        Logger.log(ctx, "capability " + machine.getState() + " " + result);
    }

    public String restoreAndReset() {
        String r = Capabilities.restoreBoost(ctx);
        machine.onEvent(Event.DISABLE, System.currentTimeMillis(),
                "uninstall_restore", "user", Capabilities.slaStatus(), 0, 0);
        Logger.log(ctx, "restore/reset " + r);
        return r;
    }

    /** JSON served to LSPosed hooks via ConfigProvider. */
    public String hookConfigJson() {
        Config c = config();
        State s = machine.getState();
        boolean active = isBoostActive();
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            // Manual boost is independent of smartEnabled; AUTO_PENDING never modifies whitelists.
            o.put("version", "1.0.1");
            o.put("enabled", c.lspEnabled && c.nativeSlaEnabled && active);
            o.put("boostActive", active);
            o.put("smartEnabled", c.smartEnabled);
            o.put("lspEnabled", c.lspEnabled);
            o.put("doubleWifiEnabled", c.doubleWifiEnabled);
            o.put("doubleDataEnabled", c.doubleDataEnabled);
            o.put("packages", c.lspWhitelistPackages());
            o.put("wifiPackages", c.lspWifiPackages());
            o.put("dataPackages", c.lspDataPackages());
            o.put("state", s.name());
            o.put("full_config", c.toJson().toString());
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private void persistState() {
        ctx.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_STATE, machine.serialize()).apply();
    }
}
