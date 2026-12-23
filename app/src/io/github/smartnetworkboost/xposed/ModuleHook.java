package io.github.smartnetworkboost.xposed;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Settings;

import de.robv.android.xposed.AndroidAppHelper;
import de.robv.android.xposed.callbacks.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import de.robv.android.xposed.IXposedHookLoadPackage;

import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Smart NetworkBoost LSPosed entry.
 *
 * Design rules:
 * - Only configured packages are ever added to a whitelist.
 * - Never returns true for all apps, never opens all system UIDs.
 * - Every hook is defensive: missing classes/methods degrade to native behaviour.
 * - Hook beacon reports LOAD/HOOK/HIT only; it never claims physical link concurrency.
 */
public final class ModuleHook implements IXposedHookLoadPackage {

    public static final String BEACON_KEY = "smartnetworkboost_hook_state";
    public static final String LOG_KEY = "smartnetworkboost_hook_log";
    public static final String CONFIG_URI = "content://io.github.smartnetworkboost/config";
    public static final String MODULE_VERSION = "1.0.0";
    private static final String TAG = "SmartNetworkBoost.LSP";

    private static int hookCount = 0;
    private static int hitCount = 0;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;
        try {
            if ("com.android.settings".equals(lpparam.packageName)) {
                hookSettingsLinkTurbo(lpparam);
            } else if ("com.xiaomi.NetworkBoost".equals(lpparam.packageName)) {
                hookNativeSla(lpparam);
            }
        } catch (Throwable t) {
            logEvent("hook_error:" + lpparam.packageName + ":" + t);
        }
    }

    /** Verified HyperCeiler/Cemiuiler injection point, narrowed to explicit user packages. */
    private void hookSettingsLinkTurbo(XC_LoadPackage.LoadPackageParam lpparam) {
        Class<?> client;
        try {
            client = XposedHelpers.findClass("com.android.settings.wifi.linkturbo.LinkTurboClient", lpparam.classLoader);
        } catch (Throwable missing) {
            writeBeacon("stage=loaded;reason=linkturbo_client_missing");
            return;
        }
        boolean hooked = false;
        for (Method m : client.getDeclaredMethods()) {
            if (!"getLinkTurboDefaultPn".equals(m.getName())) continue;
            if (m.getParameterTypes().length != 0) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            hitCount++;
                            HookConfig cfg = readConfig();
                            Object merged = mergeWhitelist(param.getResult(), cfg, true, cfg.packages);
                            if (merged != param.getResult()) {
                                param.setResult(merged);
                                logEvent("linkturbo_hit:added=" + cfg.packages);
                            } else {
                                logEvent("linkturbo_hit:unchanged");
                            }
                        } catch (Throwable t) {
                            // Never break Settings on config errors: return native result.
                            logEvent("linkturbo_fallback:" + t);
                        }
                    }
                });
                hooked = true;
                hookCount++;
            } catch (Throwable t) {
                logEvent("hook_getLinkTurboDefaultPn_failed:" + t);
            }
        }
        writeBeacon(hooked
                ? "stage=hooks;target=LinkTurboClient.getLinkTurboDefaultPn;hooks=" + hookCount
                : "stage=loaded;reason=getLinkTurboDefaultPn_signature_missing");
    }

    /**
     * Optional, signature-agnostic hooks into com.xiaomi.NetworkBoost SLA service classes.
     * Only whitelist getters/setters are touched; isSladRunning and status returns are NEVER faked.
     */
    private void hookNativeSla(XC_LoadPackage.LoadPackageParam lpparam) {
        Set<String> classNames = new LinkedHashSet<>(Arrays.asList(
                "com.xiaomi.NetworkBoost.slaservice.SLAAppLib",
                "com.xiaomi.NetworkBoost.slaservice.SlaManager",
                "com.xiaomi.NetworkBoost.slaservice.SLAToast"
        ));
        int localHooks = 0;
        for (String className : classNames) {
            Class<?> cls;
            try {
                cls = XposedHelpers.findClass(className, lpparam.classLoader);
            } catch (Throwable missing) {
                continue;
            }
            for (Method m : cls.getDeclaredMethods()) {
                String name = m.getName();
                if (name.equals("generateFinalWhiteList") || name.equals("getSLAAppList")
                        || name.equals("getLinkTurboDefaultPn") || name.equals("getLinkTurboWhiteList")
                        || name.equals("sendMsgSetSLAAppList")
                        || name.equals("setDoubleWifiUidToSlad")
                        || name.equals("setDoubleDataUidToSlad")) {
                    try {
                        final boolean returnsValue = m.getReturnType() != void.class;
                        final String methodName = name;
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    hitCount++;
                                    HookConfig cfg = readConfig();
                                    Set<String> allowed = allowedFor(cfg, methodName);
                                    Object merged = returnsValue
                                            ? mergeWhitelist(param.getResult(), cfg, true, allowed)
                                            : param.getResult();
                                    if (merged != param.getResult()) {
                                        param.setResult(merged);
                                        logEvent("sla_hit:" + methodName + ":merged=" + allowed);
                                    } else {
                                        logEvent("sla_hit:" + methodName);
                                    }
                                } catch (Throwable t) {
                                    logEvent("sla_fallback:" + methodName + ":" + t);
                                }
                            }
                        });
                        localHooks++;
                        hookCount++;
                    } catch (Throwable ignored) {
                        logEvent("sla_hook_failed:" + className + "." + name);
                    }
                }
            }
        }
        writeBeacon("stage=hooks;target=com.xiaomi.NetworkBoost.SLA;hooks=" + localHooks
                + ";verified=" + (localHooks > 0));
    }

    private static Set<String> allowedFor(HookConfig cfg, String methodName) {
        if (!cfg.enabled || !cfg.lspEnabled) return Collections.emptySet();
        String n = methodName == null ? "" : methodName.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("doublewifi") || n.contains("dwuidlist") || n.contains("double_wifi")) {
            return cfg.wifi ? cfg.wifiPackages : Collections.<String>emptySet();
        }
        if (n.contains("doubledata") || n.contains("dduidlist") || n.contains("dual_data")) {
            return cfg.data ? cfg.dataPackages : Collections.<String>emptySet();
        }
        return (cfg.wifi || cfg.data) ? cfg.packages : Collections.<String>emptySet();
    }

    /** Only valid dotted package names are ever injected; never "*" or numeric UIDs. */
    private static boolean validPackage(String p) {
        if (p == null || p.length() < 3 || p.indexOf('.') < 0) return false;
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    private static Set<String> cleanPackages(Set<String> raw) {
        Set<String> out = new LinkedHashSet<>();
        for (String p : raw) {
            String clean = p == null ? "" : p.trim();
            if (validPackage(clean)) out.add(clean);
        }
        return out;
    }

    private static Object mergeWhitelist(Object original, HookConfig cfg, boolean mergeReturn,
                                         Set<String> allowedRaw) {
        if (!cfg.enabled || !cfg.lspEnabled || cfg.packages.isEmpty()) {
            return original; // exact native behaviour
        }
        Set<String> allowed = cleanPackages(allowedRaw);
        if (allowed.isEmpty()) return original;

        if (original instanceof String) {
            Set<String> out = new LinkedHashSet<>(splitPackages((String) original));
            out.addAll(allowed);
            return join(out);
        }
        if (original instanceof List) {
            List<Object> out = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Object o : (List<?>) original) {
                if (o != null) {
                    out.add(o);
                    seen.add(String.valueOf(o).trim());
                }
            }
            for (String p : allowed) {
                if (seen.add(p)) out.add(p);
            }
            return out;
        }
        if (original instanceof Set) {
            Set<Object> out = new LinkedHashSet<>((Set<?>) original);
            out.addAll(allowed);
            return out;
        }
        if (original instanceof String[]) {
            Set<String> out = new LinkedHashSet<>(Arrays.asList((String[]) original));
            out.addAll(allowed);
            return out.toArray(new String[0]);
        }
        if (original == null && mergeReturn) {
            return join(allowed);
        }
        return original;
    }

    private static HookConfig readConfig() {
        Context ctx = null;
        try { ctx = AndroidAppHelper.currentApplication(); } catch (Throwable ignored) {}
        if (ctx == null) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                ctx = (Context) at.getMethod("currentApplication").invoke(null);
            } catch (Throwable ignored) {}
        }
        if (ctx == null) return HookConfig.disabled();
        try {
            ContentResolver cr = ctx.getContentResolver();
            Cursor cur = cr.query(Uri.parse(CONFIG_URI), null, null, null, null);
            if (cur == null) return HookConfig.disabled();
            try {
                if (!cur.moveToFirst()) return HookConfig.disabled();
                int idx = cur.getColumnIndex("config_json");
                if (idx < 0) return HookConfig.disabled();
                String json = cur.getString(idx);
                return HookConfig.parse(json);
            } finally {
                cur.close();
            }
        } catch (Throwable t) {
            logEvent("config_read_failed:" + t);
            return HookConfig.disabled();
        }
    }

    private static void writeBeacon(String detail) {
        Context ctx = null;
        try { ctx = AndroidAppHelper.currentApplication(); } catch (Throwable ignored) {}
        if (ctx == null) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                ctx = (Context) at.getMethod("currentApplication").invoke(null);
            } catch (Throwable ignored) {}
        }
        if (ctx == null) return;
        try {
            String value = "stage=" + detail.split(";")[0]
                    + ";module=" + MODULE_VERSION
                    + ";hooks=" + hookCount
                    + ";hits=" + hitCount
                    + ";detail=" + detail
                    + ";sla=UNKNOWN"
                    + ";time=" + System.currentTimeMillis();
            if (value.length() > 4000) value = value.substring(0, 4000);
            Settings.Global.putString(ctx.getContentResolver(), BEACON_KEY, value);
        } catch (Throwable ignored) {}
    }

    private static void logEvent(String event) {
        try { XposedBridge.log(TAG + " " + event); } catch (Throwable ignored) {}
        Context ctx = null;
        try { ctx = AndroidAppHelper.currentApplication(); } catch (Throwable ignored) {}
        if (ctx == null) return;
        try {
            String prev = Settings.Global.getString(ctx.getContentResolver(), LOG_KEY);
            String line = System.currentTimeMillis() + " " + event;
            String next = (prev == null ? "" : prev) + "\n" + line;
            if (next.length() > 8000) next = next.substring(next.length() - 8000);
            Settings.Global.putString(ctx.getContentResolver(), LOG_KEY, next);
        } catch (Throwable ignored) {}
    }

    private static Set<String> splitPackages(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (String p : raw.split("[,\\s;:]+")) {
            if (!p.trim().isEmpty()) out.add(p.trim());
        }
        return out;
    }

    private static String join(Set<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (sb.length() > 0) sb.append(',');
            sb.append(v);
        }
        return sb.toString();
    }

    static final class HookConfig {
        boolean enabled = false;
        boolean lspEnabled = false;
        boolean wifi = false;
        boolean data = false;
        boolean doubleWifiXorDoubleData = false;
        Set<String> packages = new HashSet<>();
        Set<String> wifiPackages = new HashSet<>();
        Set<String> dataPackages = new HashSet<>();

        static HookConfig disabled() {
            HookConfig c = new HookConfig();
            c.enabled = false;
            return c;
        }

        static HookConfig parse(String json) {
            HookConfig c = disabled();
            if (json == null || json.isEmpty()) return c;
            try {
                JSONObject o = new JSONObject(json);
                c.enabled = o.optBoolean("enabled", false);
                c.lspEnabled = o.optBoolean("lspEnabled", true);
                c.wifi = o.optBoolean("doubleWifiEnabled", true);
                c.data = o.optBoolean("doubleDataEnabled", true);
                c.doubleWifiXorDoubleData = true;
                String raw = o.optString("packages", "");
                c.packages = splitPackages(raw);
                String wifiRaw = o.optString("wifiPackages", "");
                String dataRaw = o.optString("dataPackages", "");
                c.wifiPackages = wifiRaw.isEmpty() ? c.packages : splitPackages(wifiRaw);
                c.dataPackages = dataRaw.isEmpty() ? c.packages : splitPackages(dataRaw);
            } catch (Throwable ignored) {
                return disabled();
            }
            return c;
        }
    }
}
