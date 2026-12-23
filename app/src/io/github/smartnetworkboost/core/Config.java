package io.github.smartnetworkboost.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * All rule parameters are configurable; no thresholds are hardcoded in the engine.
 * Pure Java (org.json is provided by Android at runtime; for JVM tests a tiny stub is on classpath).
 */
public final class Config {

    public enum TriggerMode { ASK, AUTO, NOTIFY_ONLY, DISABLED }
    public enum Direction { DOWNLOAD, UPLOAD, BOTH }
    public enum Scope { GLOBAL, SELECTED_APPS, GLOBAL_EXCLUDE, FOREGROUND_ONLY, FOREGROUND_AND_BACKGROUND }
    public enum NetworkType { ANY, WIFI, MOBILE, WIFI_AND_MOBILE }

    public static final String DEFAULT_SPEEDTEST_URL =
            "https://speed.cloudflare.com/__down?bytes=100000000";

    // Trigger / end thresholds (bytes per second)
    public long triggerBytesPerSec = 20L * 1024 * 1024;
    public int triggerDurationSec = 5;
    public long endBytesPerSec = 1L * 1024 * 1024;
    public int endDurationSec = 10;
    public int minBoostSec = 30;
    public int maxTempBoostMin = 120;
    public int cooldownMin = 5;
    public int sampleIntervalMs = 1000;

    public TriggerMode triggerMode = TriggerMode.ASK;
    public Direction direction = Direction.DOWNLOAD;
    public Scope scope = Scope.GLOBAL;
    public NetworkType networkType = NetworkType.ANY;

    public boolean wifiThresholdEnabled = false;
    public long wifiTriggerBytesPerSec = 20L * 1024 * 1024;
    public boolean mobileThresholdEnabled = false;
    public long mobileTriggerBytesPerSec = 20L * 1024 * 1024;
    public boolean perAppThresholdEnabled = false;
    public boolean lowBatteryLimit = true;
    public int lowBatteryPercent = 20;
    public boolean mobileDataWarning = true;
    public long mobileDataWarningBytes = 200L * 1024 * 1024;
    public boolean quietHoursEnabled = false;
    public int quietStartHour = 23;
    public int quietEndHour = 7;
    public boolean autoRecommendEnabled = true;

    // Capability switches: default conservative, never open all apps.
    public boolean smartEnabled = false;          // OFF on first install
    public boolean lspEnabled = true;             // used only if hook is loaded
    public boolean rootExtensionEnabled = false;  // explicit opt-in
    public boolean doubleWifiEnabled = true;
    public boolean doubleDataEnabled = true;
    public boolean nativeSlaEnabled = true;

    public boolean notifyEnabled = true;
    public boolean notifyVibrate = true;
    public String speedTestUrl = DEFAULT_SPEEDTEST_URL;

    public final Map<String, AppRule> apps = new LinkedHashMap<>();

    public static final class AppRule {
        public String packageName;
        public boolean allowTrigger = true;
        public boolean excludeMonitor = false;
        public boolean doubleWifi = false;
        public boolean doubleData = false;
        public boolean customThreshold = false;
        public long triggerBytesPerSec = 0L;
        public boolean customEndRule = false;
        public long endBytesPerSec = 0L;
        public boolean foregroundPriority = false;
        public boolean forceManual = false;

        AppRule(String pkg) { this.packageName = pkg; }
    }

    public static Config defaults() {
        return new Config();
    }

    public AppRule app(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        AppRule r = apps.get(pkg);
        if (r == null) {
            r = new AppRule(pkg);
            apps.put(pkg, r);
        }
        return r;
    }

    public void clamp() {
        triggerBytesPerSec = clamp(triggerBytesPerSec, mb(1), mb(200));
        triggerDurationSec = clamp(triggerDurationSec, 1, 60);
        endBytesPerSec = clamp(endBytesPerSec, 0L, mb(20));
        endDurationSec = clamp(endDurationSec, 3, 60);
        minBoostSec = clamp(minBoostSec, 0, 300);
        maxTempBoostMin = clamp(maxTempBoostMin, 5, 240);
        cooldownMin = clamp(cooldownMin, 1, 60);
        sampleIntervalMs = clamp(sampleIntervalMs, 500, 5000);
        wifiTriggerBytesPerSec = clamp(wifiTriggerBytesPerSec, mb(1), mb(200));
        mobileTriggerBytesPerSec = clamp(mobileTriggerBytesPerSec, mb(1), mb(200));
        lowBatteryPercent = clamp(lowBatteryPercent, 5, 50);
        mobileDataWarningBytes = clamp(mobileDataWarningBytes, mb(1), mb(5000));
        quietStartHour = clamp(quietStartHour, 0, 23);
        quietEndHour = clamp(quietEndHour, 0, 23);
        if (triggerMode == null) triggerMode = TriggerMode.ASK;
        if (direction == null) direction = Direction.DOWNLOAD;
        if (scope == null) scope = Scope.GLOBAL;
        if (networkType == null) networkType = NetworkType.ANY;
        if (speedTestUrl == null || !speedTestUrl.startsWith("https://")) {
            speedTestUrl = DEFAULT_SPEEDTEST_URL;
        }
        for (AppRule r : apps.values()) {
            if (r.customThreshold) r.triggerBytesPerSec = clamp(r.triggerBytesPerSec, mb(1), mb(200));
            if (r.customEndRule) r.endBytesPerSec = clamp(r.endBytesPerSec, 0L, mb(20));
        }
    }

    public JSONObject toJson() {
        clamp();
        JSONObject o = new JSONObject();
        try {
            o.put("version", 1);
            o.put("triggerBytesPerSec", triggerBytesPerSec);
            o.put("triggerDurationSec", triggerDurationSec);
            o.put("endBytesPerSec", endBytesPerSec);
            o.put("endDurationSec", endDurationSec);
            o.put("minBoostSec", minBoostSec);
            o.put("maxTempBoostMin", maxTempBoostMin);
            o.put("cooldownMin", cooldownMin);
            o.put("sampleIntervalMs", sampleIntervalMs);
            o.put("triggerMode", triggerMode.name());
            o.put("direction", direction.name());
            o.put("scope", scope.name());
            o.put("networkType", networkType.name());
            o.put("wifiThresholdEnabled", wifiThresholdEnabled);
            o.put("wifiTriggerBytesPerSec", wifiTriggerBytesPerSec);
            o.put("mobileThresholdEnabled", mobileThresholdEnabled);
            o.put("mobileTriggerBytesPerSec", mobileTriggerBytesPerSec);
            o.put("perAppThresholdEnabled", perAppThresholdEnabled);
            o.put("lowBatteryLimit", lowBatteryLimit);
            o.put("lowBatteryPercent", lowBatteryPercent);
            o.put("mobileDataWarning", mobileDataWarning);
            o.put("mobileDataWarningBytes", mobileDataWarningBytes);
            o.put("quietHoursEnabled", quietHoursEnabled);
            o.put("quietStartHour", quietStartHour);
            o.put("quietEndHour", quietEndHour);
            o.put("autoRecommendEnabled", autoRecommendEnabled);
            o.put("smartEnabled", smartEnabled);
            o.put("lspEnabled", lspEnabled);
            o.put("rootExtensionEnabled", rootExtensionEnabled);
            o.put("doubleWifiEnabled", doubleWifiEnabled);
            o.put("doubleDataEnabled", doubleDataEnabled);
            o.put("nativeSlaEnabled", nativeSlaEnabled);
            o.put("notifyEnabled", notifyEnabled);
            o.put("notifyVibrate", notifyVibrate);
            o.put("speedTestUrl", speedTestUrl);
            JSONObject appObj = new JSONObject();
            for (AppRule r : apps.values()) {
                JSONObject a = new JSONObject();
                a.put("allowTrigger", r.allowTrigger);
                a.put("excludeMonitor", r.excludeMonitor);
                a.put("doubleWifi", r.doubleWifi);
                a.put("doubleData", r.doubleData);
                a.put("customThreshold", r.customThreshold);
                a.put("triggerBytesPerSec", r.triggerBytesPerSec);
                a.put("customEndRule", r.customEndRule);
                a.put("endBytesPerSec", r.endBytesPerSec);
                a.put("foregroundPriority", r.foregroundPriority);
                a.put("forceManual", r.forceManual);
                appObj.put(r.packageName, a);
            }
            o.put("apps", appObj);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    public static Config fromJson(String json) {
        Config c = defaults();
        if (json == null || json.trim().isEmpty()) { c.clamp(); return c; }
        try {
            JSONObject o = new JSONObject(json);
            c.triggerBytesPerSec = o.optLong("triggerBytesPerSec", c.triggerBytesPerSec);
            c.triggerDurationSec = o.optInt("triggerDurationSec", c.triggerDurationSec);
            c.endBytesPerSec = o.optLong("endBytesPerSec", c.endBytesPerSec);
            c.endDurationSec = o.optInt("endDurationSec", c.endDurationSec);
            c.minBoostSec = o.optInt("minBoostSec", c.minBoostSec);
            c.maxTempBoostMin = o.optInt("maxTempBoostMin", c.maxTempBoostMin);
            c.cooldownMin = o.optInt("cooldownMin", c.cooldownMin);
            c.sampleIntervalMs = o.optInt("sampleIntervalMs", c.sampleIntervalMs);
            c.triggerMode = parseEnum(TriggerMode.class, o.optString("triggerMode"), TriggerMode.ASK);
            c.direction = parseEnum(Direction.class, o.optString("direction"), Direction.DOWNLOAD);
            c.scope = parseEnum(Scope.class, o.optString("scope"), Scope.GLOBAL);
            c.networkType = parseEnum(NetworkType.class, o.optString("networkType"), NetworkType.ANY);
            c.wifiThresholdEnabled = o.optBoolean("wifiThresholdEnabled", false);
            c.wifiTriggerBytesPerSec = o.optLong("wifiTriggerBytesPerSec", c.wifiTriggerBytesPerSec);
            c.mobileThresholdEnabled = o.optBoolean("mobileThresholdEnabled", false);
            c.mobileTriggerBytesPerSec = o.optLong("mobileTriggerBytesPerSec", c.mobileTriggerBytesPerSec);
            c.perAppThresholdEnabled = o.optBoolean("perAppThresholdEnabled", false);
            c.lowBatteryLimit = o.optBoolean("lowBatteryLimit", true);
            c.lowBatteryPercent = o.optInt("lowBatteryPercent", c.lowBatteryPercent);
            c.mobileDataWarning = o.optBoolean("mobileDataWarning", true);
            c.mobileDataWarningBytes = o.optLong("mobileDataWarningBytes", c.mobileDataWarningBytes);
            c.quietHoursEnabled = o.optBoolean("quietHoursEnabled", false);
            c.quietStartHour = o.optInt("quietStartHour", c.quietStartHour);
            c.quietEndHour = o.optInt("quietEndHour", c.quietEndHour);
            c.autoRecommendEnabled = o.optBoolean("autoRecommendEnabled", true);
            c.smartEnabled = o.optBoolean("smartEnabled", false);
            c.lspEnabled = o.optBoolean("lspEnabled", true);
            c.rootExtensionEnabled = o.optBoolean("rootExtensionEnabled", false);
            c.doubleWifiEnabled = o.optBoolean("doubleWifiEnabled", true);
            c.doubleDataEnabled = o.optBoolean("doubleDataEnabled", true);
            c.nativeSlaEnabled = o.optBoolean("nativeSlaEnabled", true);
            c.notifyEnabled = o.optBoolean("notifyEnabled", true);
            c.notifyVibrate = o.optBoolean("notifyVibrate", true);
            c.speedTestUrl = o.optString("speedTestUrl", DEFAULT_SPEEDTEST_URL);
            JSONObject appObj = o.optJSONObject("apps");
            if (appObj != null) {
                java.util.Iterator<String> it = appObj.keys();
                while (it.hasNext()) {
                    String pkg = it.next();
                    JSONObject a = appObj.optJSONObject(pkg);
                    if (a == null || pkg == null || pkg.isEmpty()) continue;
                    AppRule r = c.app(pkg);
                    r.allowTrigger = a.optBoolean("allowTrigger", true);
                    r.excludeMonitor = a.optBoolean("excludeMonitor", false);
                    r.doubleWifi = a.optBoolean("doubleWifi", false);
                    r.doubleData = a.optBoolean("doubleData", false);
                    r.customThreshold = a.optBoolean("customThreshold", false);
                    r.triggerBytesPerSec = a.optLong("triggerBytesPerSec", 0L);
                    r.customEndRule = a.optBoolean("customEndRule", false);
                    r.endBytesPerSec = a.optLong("endBytesPerSec", 0L);
                    r.foregroundPriority = a.optBoolean("foregroundPriority", false);
                    r.forceManual = a.optBoolean("forceManual", false);
                }
            }
        } catch (Exception e) {
            Config safe = defaults();
            safe.clamp();
            return safe;
        }
        c.clamp();
        return c;
    }

    /** INI for the optional Root extension. Contains only explicit whitelists and switches. */
    public String toRootIni() {
        return toRootIni(rootExtensionEnabled);
    }

    /**
     * @param boostActive true for AUTO_TEMP or MANUAL_PERSISTENT, independent of smartEnabled.
     */
    public String toRootIni(boolean boostActive) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Generated by Smart NetworkBoost - do not edit while app is running\n");
        sb.append("[global]\n");
        sb.append("enabled=").append(rootExtensionEnabled && boostActive ? 1 : 0).append('\n');
        sb.append("boot_apply=0\n");
        sb.append("reload_mode=observer\n");
        sb.append("[double_wifi]\n");
        sb.append("enabled=").append(doubleWifiEnabled ? 1 : 0).append('\n');
        sb.append("packages=").append(packagesFor(true)).append('\n');
        sb.append("[double_data]\n");
        sb.append("enabled=").append(doubleDataEnabled ? 1 : 0).append('\n');
        sb.append("packages=").append(packagesFor(false)).append('\n');
        sb.append("[sla]\n");
        sb.append("cloud_whitelist=").append(allExplicitPackages()).append('\n');
        sb.append("[traffic]\n");
        sb.append("sample_interval_ms=").append(sampleIntervalMs).append('\n');
        return sb.toString();
    }

    public String packagesFor(boolean wifi) {
        StringBuilder sb = new StringBuilder();
        for (AppRule r : apps.values()) {
            boolean on = wifi ? r.doubleWifi : r.doubleData;
            if (on && r.packageName != null && !r.packageName.isEmpty()) {
                if (sb.length() > 0) sb.append(',');
                sb.append(r.packageName);
            }
        }
        return sb.toString();
    }

    public String allExplicitPackages() {
        StringBuilder sb = new StringBuilder();
        for (AppRule r : apps.values()) {
            if ((r.doubleWifi || r.doubleData || r.allowTrigger) && r.packageName != null) {
                if (sb.length() > 0) sb.append(',');
                sb.append(r.packageName);
            }
        }
        return sb.toString();
    }

    /** Packages eligible for LSP whitelist injection (explicit only, never all apps). */
    public String lspWhitelistPackages() {
        StringBuilder sb = new StringBuilder();
        for (AppRule r : apps.values()) {
            if ((r.doubleWifi || r.doubleData || r.forceManual) && r.packageName != null) {
                if (sb.length() > 0) sb.append(',');
                sb.append(r.packageName);
            }
        }
        return sb.toString();
    }

    public String lspWifiPackages() {
        StringBuilder sb = new StringBuilder();
        for (AppRule r : apps.values()) {
            if (r.doubleWifi && r.packageName != null) {
                if (sb.length() > 0) sb.append(',');
                sb.append(r.packageName);
            }
        }
        return sb.toString();
    }

    public String lspDataPackages() {
        StringBuilder sb = new StringBuilder();
        for (AppRule r : apps.values()) {
            if (r.doubleData && r.packageName != null) {
                if (sb.length() > 0) sb.append(',');
                sb.append(r.packageName);
            }
        }
        return sb.toString();
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E fallback) {
        try { return Enum.valueOf(type, value.toUpperCase()); }
        catch (Exception e) { return fallback; }
    }

    private static long mb(long n) { return n * 1024L * 1024L; }
    private static long clamp(long v, long lo, long hi) { return v < lo ? lo : (v > hi ? hi : v); }
    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
