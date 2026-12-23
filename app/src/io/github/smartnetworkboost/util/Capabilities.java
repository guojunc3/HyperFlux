package io.github.smartnetworkboost.util;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import android.provider.Settings;

import io.github.smartnetworkboost.core.Config;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.util.RootExecutor.Result;
import io.github.smartnetworkboost.xposed.ModuleHook;

import java.util.concurrent.Future;

/**
 * Honest capability probing and native capability control.
 * Distinguishes: hook LOAD / HOOK / HIT / RESULT, SLA setting, SLAD service,
 * and physical concurrency (NEVER claimed here).
 *
 * All Root commands run on RootExecutor's background thread; no UI, Tile or
 * BroadcastReceiver main thread ever blocks on su.
 */
public final class Capabilities {

    public static final String ROOT_INI = "/data/adb/smartnetworkboost/config.ini";
    public static final String ROOT_BIN =
            "/data/adb/modules/smartnetworkboost_root/files/bin/snb-root";
    public static final String SLA_SETTING_KEY = "linkturbo_is_slad_running";

    public static final class HookInfo {
        public boolean loaded;
        public int hooks;
        public int hits;
        public String stage = "NOT_LOADED";
        public String targetProcess = "";
        public String targetClass = "";
        public String targetMethod = "";
        public long lastHitTime = 0L;
        public String lastError = "";
        public String currentConfigVersion = "";
        public boolean hookRegistered;
        public String raw = "NOT_LOADED";
        public String log = "";
    }

    private static Context appCtx;
    private static volatile boolean lastRootResult = false;
    private static volatile boolean rootExtensionPresent = false;
    private static volatile long lastRootCheck = 0L;
    private static volatile String sladServiceStatus = "UNKNOWN";
    private static volatile String slaPropValue = "UNKNOWN";

    /** Warm up root/SLAD probes asynchronously; never blocks the caller. */
    public static synchronized void refreshAsync(Context ctx) {
        if (ctx == null) return;
        appCtx = ctx.getApplicationContext();
        RootExecutor.submit("id -u", 3000).thenAccept(r -> {
            lastRootCheck = System.currentTimeMillis();
            lastRootResult = r.ok && r.out.trim().equals("0");
            if (!lastRootResult) {
                rootExtensionPresent = false;
                sladServiceStatus = "UNKNOWN";
                return;
            }
            RootExecutor.submit("test -x " + ROOT_BIN + " && echo yes", 3000).thenAccept(ext ->
                    rootExtensionPresent = ext.ok && ext.out.contains("yes"));
            RootExecutor.submit("service list | grep -i slaservice", 3000).thenAccept(svc -> {
                if (svc.error == RootExecutor.ErrorType.TIMEOUT) {
                    sladServiceStatus = "PROBE_TIMEOUT";
                } else if (svc.ok) {
                    sladServiceStatus = svc.out.trim().isEmpty() ? "ABSENT" : "REGISTERED";
                } else {
                    sladServiceStatus = "PROBE_FAILED:" + svc.error;
                }
            });
            RootExecutor.submit("getprop " + SLA_SETTING_KEY, 3000).thenAccept(p ->
                    slaPropValue = p.ok ? (p.out.trim().isEmpty() ? "UNSET" : p.out.trim()) : "UNKNOWN");
        });
    }

    public static HookInfo hookInfo(Context ctx) {
        HookInfo h = new HookInfo();
        if (ctx == null) return h;
        try {
            ContentResolver cr = ctx.getContentResolver();
            // Per-process keys prevent concurrent target processes from clobbering each other.
            Cursor c = cr.query(Settings.Global.CONTENT_URI, new String[]{"name", "value"},
                    "name LIKE ?", new String[]{ModuleHook.BEACON_PREFIX + "%"}, null);
            String aggregate = null;
            io.github.smartnetworkboost.core.HookDiagnostics diag =
                    io.github.smartnetworkboost.core.HookDiagnostics.parse(null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        String name = c.getString(c.getColumnIndex("name"));
                        String value = c.getString(c.getColumnIndex("value"));
                        if (value != null && !value.isEmpty()) {
                            h.log += (h.log.isEmpty() ? "" : "\n") + name + "=" + value;
                            diag.merge(value);
                            aggregate = value;
                        }
                    }
                } finally {
                    c.close();
                }
            }
            if (aggregate == null) aggregate = Settings.Global.getString(cr, ModuleHook.BEACON_KEY);
            if (aggregate != null && !aggregate.isEmpty()) {
                h.raw = aggregate;
                diag.merge(aggregate);
            }
            h.stage = diag.stage;
            h.loaded = diag.loaded;
            h.hooks = diag.hooks;
            h.hookRegistered = diag.hooks > 0;
            h.hits = diag.hits;
            h.lastHitTime = diag.lastHitTime;
            h.lastError = diag.lastError;
            h.targetProcess = diag.targetProcess;
            h.targetClass = diag.targetClass;
            h.targetMethod = diag.targetMethod;
            h.currentConfigVersion = diag.currentConfigVersion;
            h.log = Settings.Global.getString(cr, ModuleHook.LOG_KEY) + "\n" + h.log;
        } catch (Throwable t) {
            h.lastError = "settings_read_failed:" + t;
        }
        return h;
    }

    /** Cached, non-blocking root status (refreshed by refreshAsync). */
    public static boolean hasRoot() {
        if (System.currentTimeMillis() - lastRootCheck > 60_000L && appCtx != null) {
            refreshAsync(appCtx);
        }
        return lastRootResult;
    }

    public static boolean rootExtensionInstalled() {
        if (!hasRoot()) return false;
        return rootExtensionPresent;
    }

    /** SLA setting from Settings.System (native SlaManager source), never SystemProperties. */
    public static String slaStatus() {
        return slaStatus(appCtx);
    }

    public static String slaStatus(Context ctx) {
        String setting = "UNKNOWN";
        String read = "UNSET";
        try {
            ContentResolver cr = (ctx == null ? appCtx : ctx).getContentResolver();
            int val = Settings.System.getInt(cr, SLA_SETTING_KEY, -1);
            if (val >= 0) {
                setting = String.valueOf(val);
                read = "OK";
            } else {
                read = "UNSET";
            }
        } catch (SecurityException se) {
            read = "PERMISSION_DENIED";
        } catch (Throwable t) {
            read = "READ_ERROR:" + t.getClass().getSimpleName();
        }
        String svc = hasRoot() ? sladServiceStatus : "UNKNOWN";
        return "setting=" + setting + ";service=" + svc + ";read=" + read
                + ";prop=" + slaPropValue;
    }

    public static void interfaceRatesAsync(java.util.function.Consumer<Result> cb) {
        if (!hasRoot()) {
            cb.accept(new Result(false, RootExecutor.ErrorType.SU_MISSING, "root_required", ""));
            return;
        }
        RootExecutor.submit(ROOT_BIN + " traffic 1 1", 6000).thenAccept(cb);
    }

    /** Legacy blocking helper; forbidden on the main thread. */
    public static ShellResult runRoot(String command, int timeoutMs) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("runRoot() must not be called on the main thread");
        }
        Result r = RootExecutor.execute(command, timeoutMs);
        return new ShellResult(r.ok, r.out + (r.err.isEmpty() ? "" : "\n" + r.err));
    }

    public static final class ShellResult {
        public final boolean ok;
        public final String out;
        ShellResult(boolean ok, String out) { this.ok = ok; this.out = out == null ? "" : out; }
    }

    /** Apply native acceleration only via explicitly enabled, verified capabilities. */
    public static String applyBoost(Context ctx, Config cfg, State state) {
        boolean active = state == State.AUTO_TEMP || state == State.MANUAL_PERSISTENT;
        HookInfo h = hookInfo(ctx);
        StringBuilder result = new StringBuilder();
        result.append("hook=").append(h.loaded
                ? ("LOADED(stage=" + h.stage + ",hooks=" + h.hooks + ",hits=" + h.hits + ")")
                : "NOT_LOADED");
        result.append(";root=").append(hasRoot() ? "YES" : "NO");
        result.append(";sla=").append(slaStatus(ctx));

        if (!active) {
            if (cfg.rootExtensionEnabled && hasRoot() && rootExtensionInstalled()) {
                queueRoot(ctx, ROOT_BIN + " restore", 8000, "restore root settings");
                result.append(";root_ext=QUEUED_RESTORE");
            }
            result.append(";action=RESTORE");
            return result.toString();
        }
        if (!cfg.nativeSlaEnabled) {
            result.append(";action=DISABLED_BY_CONFIG");
            return result.toString();
        }

        // LSPosed path reads ConfigProvider on native whitelist refresh.
        if (cfg.lspEnabled && h.loaded) {
            result.append(";lsp=CONFIG_PUBLISHED");
        }
        boolean queuedRoot = false;
        if (cfg.rootExtensionEnabled && hasRoot() && rootExtensionInstalled()) {
            String ini = cfg.toRootIni(active);
            String cmd = "mkdir -p /data/adb/smartnetworkboost && cat > " + ROOT_INI
                    + " <<'SNB_EOF'\n" + ini + "SNB_EOF\n" + ROOT_BIN + " apply";
            queueRoot(ctx, cmd, 10000, "root apply");
            queuedRoot = true;
            result.append(";root_ext=QUEUED_APPLY");
        }
        if (!h.loaded && !queuedRoot) {
            result.append(";action=NO_CAPABILITY");
            Logger.log(ctx, "boost requested but no verified LSP hook or root extension active");
        } else {
            result.append(";action=WHITELIST_REQUESTED");
        }
        return result.toString();
    }

    public static String restoreBoost(Context ctx) {
        String result = "hook=PASSIVE;root=" + (hasRoot() ? "YES" : "NO");
        if (hasRoot() && rootExtensionInstalled()) {
            queueRoot(ctx, ROOT_BIN + " restore", 8000, "root restore");
            result += ";root_ext=QUEUED_RESTORE";
        }
        return result;
    }

    private static void queueRoot(final Context ctx, final String cmd,
                                  final int timeoutMs, final String label) {
        try {
            RootExecutor.submit(cmd, timeoutMs).thenAccept(r -> {
                Logger.log(ctx, label + ": ok=" + r.ok + " error=" + r.error
                        + " out=" + r.out.trim() + " err=" + r.err.trim());
            });
        } catch (Throwable t) {
            Logger.log(ctx, label + " submit failed: " + t);
        }
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0L; }
    }
}
