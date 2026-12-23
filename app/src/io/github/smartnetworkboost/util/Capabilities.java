package io.github.smartnetworkboost.util;

import android.content.Context;
import android.provider.Settings;

import io.github.smartnetworkboost.core.Config;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.data.Logger;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Honest capability probing and native capability control.
 * Distinguishes: hook loaded, hook hit, SLA accepted, physical concurrency (NOT claimed here).
 */
public final class Capabilities {

    public static final String ROOT_INI = "/data/adb/smartnetworkboost/config.ini";
    public static final String ROOT_BIN =
            "/data/adb/modules/smartnetworkboost_root/files/bin/snb-root";

    public static final class HookInfo {
        public boolean loaded;
        public int hooks;
        public int hits;
        public String raw = "NOT_LOADED";
        public String log = "";
    }

    private static long lastRootCheck = 0L;
    private static boolean lastRootResult = false;

    public static HookInfo hookInfo(Context ctx) {
        HookInfo h = new HookInfo();
        try {
            String raw = Settings.Global.getString(ctx.getContentResolver(), "smartnetworkboost_hook_state");
            h.log = Settings.Global.getString(ctx.getContentResolver(), "smartnetworkboost_hook_log");
            if (raw == null || raw.isEmpty()) return h;
            h.raw = raw;
            for (String part : raw.split(";")) {
                String[] kv = part.split("=", 2);
                if (kv.length != 2) continue;
                if ("stage".equals(kv[0]) && ("hooks".equals(kv[1]) || "ready".equals(kv[1]))) h.loaded = true;
                if ("hooks".equals(kv[0])) h.hooks = parseInt(kv[1]);
                if ("hits".equals(kv[0])) h.hits = parseInt(kv[1]);
            }
        } catch (Throwable ignored) {}
        return h;
    }

    public static synchronized boolean hasRoot() {
        long now = System.currentTimeMillis();
        if (now - lastRootCheck < 60_000L) return lastRootResult;
        lastRootCheck = now;
        ShellResult r = runRoot("id -u", 3000);
        lastRootResult = r.ok && r.out.trim().equals("0");
        return lastRootResult;
    }

    public static boolean rootExtensionInstalled() {
        if (!hasRoot()) return false;
        ShellResult r = runRoot("test -x " + ROOT_BIN + " && echo yes", 3000);
        return r.ok && r.out.contains("yes");
    }

    public static ShellResult runRoot(String command, int timeoutMs) {
        try {
            Process p = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }
            boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!done) {
                p.destroyForcibly();
                return new ShellResult(false, "timeout\n" + sb);
            }
            return new ShellResult(p.exitValue() == 0, sb.toString());
        } catch (Exception e) {
            return new ShellResult(false, e.toString());
        }
    }

    public static final class ShellResult {
        public final boolean ok;
        public final String out;
        ShellResult(boolean ok, String out) { this.ok = ok; this.out = out == null ? "" : out; }
    }

    /** SLA state from system property + service presence; never claims link aggregation. */
    public static String slaStatus() {
        String prop = "UNKNOWN";
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            prop = (String) sp.getMethod("get", String.class, String.class)
                    .invoke(null, "linkturbo_is_slad_running", "UNKNOWN");
        } catch (Throwable ignored) {}
        String svc = "UNKNOWN";
        if (hasRoot()) {
            if ("UNKNOWN".equals(prop)) {
                ShellResult pr = runRoot("getprop linkturbo_is_slad_running", 3000);
                if (pr.ok) prop = pr.out.trim().isEmpty() ? "UNSET" : pr.out.trim();
            }
            ShellResult r = runRoot("service list | grep -i slaservice", 3000);
            if (r.ok) svc = r.out.trim().isEmpty() ? "ABSENT" : "REGISTERED";
        }
        return "prop=" + prop + ";service=" + svc;
    }

    public static String interfaceRates() {
        if (!hasRoot()) return "root_required";
        ShellResult r = runRoot(ROOT_BIN + " traffic 1 1", 6000);
        return r.ok ? r.out.trim() : "probe_failed:" + r.out.trim();
    }

    /** Apply native acceleration only via explicitly enabled, verified capabilities. */
    public static String applyBoost(Context ctx, Config cfg, State state) {
        boolean active = state == State.AUTO_TEMP || state == State.MANUAL_PERSISTENT;
        HookInfo h = hookInfo(ctx);
        StringBuilder result = new StringBuilder();
        result.append("hook=").append(h.loaded ? ("LOADED(hooks=" + h.hooks + ",hits=" + h.hits + ")") : "NOT_LOADED");
        result.append(";root=").append(hasRoot() ? "YES" : "NO");
        result.append(";sla=").append(slaStatus());

        if (!active) {
            if (cfg.rootExtensionEnabled && hasRoot() && rootExtensionInstalled()) {
                ShellResult r = runRoot(ROOT_BIN + " restore", 8000);
                Logger.log(ctx, "restore root settings: ok=" + r.ok + " " + r.out.trim());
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
        boolean didRoot = false;
        if (cfg.rootExtensionEnabled && hasRoot() && rootExtensionInstalled()) {
            String ini = cfg.toRootIni();
            ShellResult write = runRoot("mkdir -p /data/adb/smartnetworkboost && cat > " + ROOT_INI
                    + " <<'SNB_EOF'\n" + ini + "SNB_EOF\n" + ROOT_BIN + " apply", 10000);
            didRoot = write.ok;
            result.append(";root_ext=").append(didRoot ? "APPLIED" : "FAILED:" + write.out.trim());
            Logger.log(ctx, "root apply: " + write.out.trim());
        }
        if (!h.loaded && !didRoot) {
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
            ShellResult r = runRoot(ROOT_BIN + " restore", 8000);
            result += ";root_ext=" + (r.ok ? "RESTORED" : "FAILED:" + r.out.trim());
        }
        return result;
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }
}
