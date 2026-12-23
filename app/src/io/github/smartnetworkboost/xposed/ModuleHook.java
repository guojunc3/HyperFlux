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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.smartnetworkboost.core.HookConfig;

/**
 * Smart NetworkBoost LSPosed entry.
 *
 * Design rules:
 * - Only configured packages are ever added to a whitelist.
 * - Never returns true for all apps, never opens all system UIDs.
 * - Every hook is defensive: missing classes/methods degrade to native behaviour.
 * - Diagnostics separate LOAD / HOOK / HIT / RESULT / ERROR per target process.
 * - Hook beacon reports method hits only; it never claims physical link concurrency.
 */
public final class ModuleHook implements IXposedHookLoadPackage {

    public static final String BEACON_KEY = "smartnetworkboost_hook_state";
    public static final String BEACON_PREFIX = "smartnetworkboost_hook_state_";
    public static final String LOG_KEY = "smartnetworkboost_hook_log";
    public static final String LOG_PREFIX = "smartnetworkboost_hook_log_";
    public static final String CONFIG_URI = "content://io.github.smartnetworkboost/config";
    public static final String MODULE_VERSION = "1.0.1";
    private static final String TAG = "SmartNetworkBoost.LSP";

    private static final AtomicInteger hookRegistered = new AtomicInteger(0);
    private static final AtomicInteger hitCount = new AtomicInteger(0);
    private static volatile long lastHitTime = 0L;
    private static volatile String process = "unknown";
    private static volatile String stage = "LOAD";
    private static volatile String targetClass = "";
    private static volatile String targetMethod = "";
    private static volatile String lastError = "";
    private static volatile String configVersion = "";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;
        process = safeProcess(lpparam);
        stage = "LOAD";
        lastError = "";
        writeEvent("LOAD", "", "", "");
        try {
            if ("com.android.settings".equals(lpparam.packageName)) {
                hookSettingsLinkTurbo(lpparam);
            } else if ("com.xiaomi.NetworkBoost".equals(lpparam.packageName)) {
                hookNativeSla(lpparam);
            }
        } catch (Throwable t) {
            setError("hook_error:" + t);
        }
    }

    private static String safeProcess(XC_LoadPackage.LoadPackageParam p) {
        String n = p.processName == null ? p.packageName : p.processName;
        return n == null ? "unknown" : n.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    /** Verified HyperCeiler/Cemiuiler injection point, narrowed to explicit user packages. */
    private void hookSettingsLinkTurbo(XC_LoadPackage.LoadPackageParam lpparam) {
        Class<?> client;
        try {
            client = XposedHelpers.findClass("com.android.settings.wifi.linkturbo.LinkTurboClient", lpparam.classLoader);
        } catch (Throwable missing) {
            setError("linkturbo_client_missing");
            return;
        }
        int localHooks = 0;
        for (Method m : client.getDeclaredMethods()) {
            if (!"getLinkTurboDefaultPn".equals(m.getName())) continue;
            if (m.getParameterTypes().length != 0) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            onHit("LinkTurboClient", "getLinkTurboDefaultPn");
                            HookConfig cfg = readConfig();
                            Object merged = mergeWhitelist(param.getResult(), cfg, true,
                                    allowedFor(cfg, "getLinkTurboDefaultPn"));
                            onResult("LinkTurboClient", "getLinkTurboDefaultPn",
                                    merged != param.getResult(), cfg);
                            if (merged != param.getResult()) {
                                param.setResult(merged);
                            }
                        } catch (Throwable t) {
                            setError("linkturbo_fallback:" + t);
                        }
                    }
                });
                hookRegistered.incrementAndGet();
                localHooks++;
                writeEvent("HOOK", "LinkTurboClient", "getLinkTurboDefaultPn", "registered");
            } catch (Throwable t) {
                setError("hook_getLinkTurboDefaultPn_failed:" + t);
            }
        }
        if (localHooks == 0) setError("getLinkTurboDefaultPn_signature_missing");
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
                if (!isWhitelistMethod(name)) continue;
                try {
                    final boolean returnsValue = m.getReturnType() != void.class;
                    final String methodName = name;
                    final String classNameFinal = className;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                onHit(classNameFinal, methodName);
                                HookConfig cfg = readConfig();
                                Set<String> allowed = allowedFor(cfg, methodName);
                                Object merged = returnsValue
                                        ? mergeWhitelist(param.getResult(), cfg, true, allowed)
                                        : param.getResult();
                                onResult(classNameFinal, methodName, merged != param.getResult(), cfg);
                                if (merged != param.getResult()) param.setResult(merged);
                            } catch (Throwable t) {
                                setError("sla_fallback:" + methodName + ":" + t);
                            }
                        }
                    });
                    hookRegistered.incrementAndGet();
                    localHooks++;
                    writeEvent("HOOK", className, name, "registered");
                } catch (Throwable t) {
                    setError("sla_hook_failed:" + className + "." + name + ":" + t);
                }
            }
        }
        if (localHooks == 0) setError("native_sla_classes_or_methods_missing");
    }

    private static boolean isWhitelistMethod(String name) {
        return name.equals("generateFinalWhiteList") || name.equals("getSLAAppList")
                || name.equals("getLinkTurboDefaultPn") || name.equals("getLinkTurboWhiteList")
                || name.equals("sendMsgSetSLAAppList")
                || name.equals("setDoubleWifiUidToSlad")
                || name.equals("setDoubleDataUidToSlad");
    }

    private static Set<String> allowedFor(HookConfig cfg, String methodName) {
        if (!cfg.enabled || !cfg.lspEnabled) return Collections.emptySet();
        String n = methodName == null ? "" : methodName.toLowerCase(Locale.ROOT);
        if (n.contains("doublewifi") || n.contains("dwuidlist") || n.contains("double_wifi")) {
            return cfg.wifi ? cfg.wifiPackages : Collections.<String>emptySet();
        }
        if (n.contains("doubledata") || n.contains("dduidlist") || n.contains("dual_data")) {
            return cfg.data ? cfg.dataPackages : Collections.<String>emptySet();
        }
        Set<String> both = new LinkedHashSet<>();
        if (cfg.wifi) both.addAll(cfg.wifiPackages);
        if (cfg.data) both.addAll(cfg.dataPackages);
        return both;
    }

    private static Object mergeWhitelist(Object original, HookConfig cfg, boolean mergeReturn,
                                         Set<String> allowedRaw) {
        if (!cfg.enabled || !cfg.lspEnabled || cfg.packages.isEmpty()
                && cfg.wifiPackages.isEmpty() && cfg.dataPackages.isEmpty()) {
            return original; // exact native behaviour
        }
        Set<String> allowed = HookConfig.splitPackages(HookConfig.join(allowedRaw));
        if (allowed.isEmpty()) return original;

        if (original instanceof String) {
            Set<String> out = new LinkedHashSet<>(HookConfig.splitPackages((String) original));
            out.addAll(allowed);
            return HookConfig.join(out);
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
            return HookConfig.join(allowed);
        }
        return original;
    }

    private static HookConfig readConfig() {
        Context ctx = currentContext();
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
                HookConfig parsed = HookConfig.parse(json);
                configVersion = parsed.configVersion;
                return parsed;
            } finally {
                cur.close();
            }
        } catch (Throwable t) {
            setError("config_read_failed:" + t);
            return HookConfig.disabled();
        }
    }

    private static Context currentContext() {
        try {
            Context c = AndroidAppHelper.currentApplication();
            if (c != null) return c;
        } catch (Throwable ignored) {}
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            return (Context) at.getMethod("currentApplication").invoke(null);
        } catch (Throwable ignored) {}
        return null;
    }

    private static void onHit(String cls, String method) {
        hitCount.incrementAndGet();
        lastHitTime = System.currentTimeMillis();
        targetClass = cls;
        targetMethod = method;
        writeEvent("HIT", cls, method, "hit=" + hitCount.get());
    }

    private static void onResult(String cls, String method, boolean modified, HookConfig cfg) {
        writeEvent("RESULT", cls, method,
                (modified ? "merged=" + HookConfig.join(allowedFor(cfg, method)) : "unchanged")
                        + ";boostActive=" + cfg.enabled);
    }

    private static void setError(String err) {
        lastError = err.length() > 300 ? err.substring(0, 300) : err;
        stage = "ERROR";
        writeEvent("ERROR", targetClass, targetMethod, lastError);
    }

    /**
     * Writes a per-process beacon so concurrent target processes never clobber each other,
     * plus a compatible aggregate beacon with the maximum observed hits/hooks.
     */
    private static void writeEvent(String eventStage, String cls, String method, String detail) {
        stage = eventStage;
        if (cls != null && !cls.isEmpty()) targetClass = cls;
        if (method != null && !method.isEmpty()) targetMethod = method;
        Context ctx = currentContext();
        if (ctx == null) return;
        String value = "stage=" + stage
                + ";targetProcess=" + process
                + ";targetClass=" + targetClass
                + ";targetMethod=" + targetMethod
                + ";hookRegistered=" + hookRegistered.get()
                + ";hitCount=" + hitCount.get()
                + ";lastHitTime=" + lastHitTime
                + ";lastError=" + lastError
                + ";currentConfigVersion=" + configVersion
                + ";module=" + MODULE_VERSION
                + ";detail=" + (detail == null ? "" : detail)
                + ";time=" + System.currentTimeMillis();
        if (value.length() > 4000) value = value.substring(0, 4000);
        try {
            ContentResolver cr = ctx.getContentResolver();
            Settings.Global.putString(cr, BEACON_PREFIX + process, value);
            String prevAgg = Settings.Global.getString(cr, BEACON_KEY);
            int aggHooks = Math.max(hookRegistered.get(), intField(prevAgg, "hookRegistered"));
            int aggHits = Math.max(hitCount.get(), intField(prevAgg, "hitCount"));
            String agg = "stage=" + stage
                    + ";targetProcess=" + process
                    + ";targetClass=" + targetClass
                    + ";targetMethod=" + targetMethod
                    + ";hookRegistered=" + aggHooks
                    + ";hitCount=" + aggHits
                    + ";lastHitTime=" + lastHitTime
                    + ";lastError=" + lastError
                    + ";currentConfigVersion=" + configVersion
                    + ";module=" + MODULE_VERSION
                    + ";time=" + System.currentTimeMillis();
            Settings.Global.putString(cr, BEACON_KEY, agg);
        } catch (Throwable ignored) {}
        logEvent(eventStage + ":" + process + ":" + targetClass + "." + targetMethod + ":" + detail);
    }

    private static int intField(String s, String key) {
        if (s == null) return 0;
        int i = s.indexOf(key + "=");
        if (i < 0) return 0;
        i += key.length() + 1;
        int end = i;
        while (end < s.length() && Character.isDigit(s.charAt(end))) end++;
        try { return Integer.parseInt(s.substring(i, end)); } catch (Throwable t) { return 0; }
    }

    private static void logEvent(String event) {
        try { XposedBridge.log(TAG + " " + event); } catch (Throwable ignored) {}
        Context ctx = currentContext();
        if (ctx == null) return;
        String line = System.currentTimeMillis() + " [" + process + "] " + event;
        try {
            ContentResolver cr = ctx.getContentResolver();
            appendLine(cr, LOG_PREFIX + process, line);
            appendLine(cr, LOG_KEY, line);
        } catch (Throwable ignored) {}
    }

    private static void appendLine(ContentResolver cr, String key, String line) {
        try {
            String prev = Settings.Global.getString(cr, key);
            String next = (prev == null ? "" : prev) + "\n" + line;
            if (next.length() > 8000) next = next.substring(next.length() - 8000);
            Settings.Global.putString(cr, key, next);
        } catch (Throwable ignored) {}
    }
}
