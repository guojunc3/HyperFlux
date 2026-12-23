package io.github.smartnetworkboost.data;

import android.content.Context;
import android.content.SharedPreferences;

import io.github.smartnetworkboost.core.Config;

import java.util.ArrayList;
import java.util.List;

/** Persistent configuration with corruption recovery and instant listeners. */
public final class ConfigStore {
    private static final String PREFS = "snb_config";
    private static final String KEY_JSON = "config_json";
    private static final String KEY_BACKUP = "config_json_last_good";

    public interface Listener { void onConfigChanged(Config config); }

    private final Context ctx;
    private final List<Listener> listeners = new ArrayList<>();
    private Config config;
    private String lastLoadWarning = "";

    public ConfigStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.config = load();
    }

    public Config get() { return config; }
    public String getLastLoadWarning() { return lastLoadWarning; }

    public synchronized void save(Config next) {
        next.clamp();
        String json = next.toJson().toString();
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putString(KEY_BACKUP, json).putString(KEY_JSON, json).apply();
        config = next;
        for (Listener l : listeners) {
            try { l.onConfigChanged(config); } catch (Throwable ignored) {}
        }
    }

    public synchronized void update(Modifier m) {
        Config copy = Config.fromJson(config.toJson().toString());
        m.apply(copy);
        save(copy);
    }

    public void resetDefaults() {
        Config c = Config.defaults();
        save(c);
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    private Config load() {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String json = p.getString(KEY_JSON, null);
        if (json != null) {
            try {
                Config c = Config.fromJson(json);
                if (c.toJson().length() > 2) {
                    Logger.log(ctx, "config loaded (" + json.length() + " bytes)");
                    return c;
                }
            } catch (Throwable ignored) {}
        }
        String backup = p.getString(KEY_BACKUP, null);
        if (backup != null) {
            try {
                Config c = Config.fromJson(backup);
                lastLoadWarning = "主配置损坏，已恢复上次有效配置";
                Logger.log(ctx, "config corrupted - restored last good backup");
                p.edit().putString(KEY_JSON, backup).apply();
                return c;
            } catch (Throwable ignored) {}
        }
        Config c = Config.defaults();
        if (json != null) {
            // Preserve corrupted payload for manual inspection.
            Logger.log(ctx, "config corrupted - defaults applied; raw length=" + json.length());
            lastLoadWarning = "配置损坏，已恢复默认值";
        }
        return c;
    }

    public interface Modifier { void apply(Config c); }
}
