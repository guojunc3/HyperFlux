package io.github.smartnetworkboost.core;

import io.github.smartnetworkboost.core.Config.AppRule;
import io.github.smartnetworkboost.core.StateMachine.State;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Pure-Java intelligent rule engine. No Android dependencies. */
public final class RuleEngine {

    public enum Decision {
        NONE, ASK, AUTO_ON, NOTIFY_ONLY, END_AUTO,
        COOLDOWN, BLOCKED_LOW_BATTERY, BLOCKED_QUIET, BLOCKED_DATA_WARNING
    }

    public static final class Sample {
        public long timeMs;
        public long downBytesPerSec;
        public long upBytesPerSec;
        public boolean uidDataAvailable;
        /** Global TrafficStats availability; false only when the platform cannot report totals. */
        public boolean globalDataAvailable = true;
        /** Android cannot expose every UID's counters to a third-party app. */
        public boolean uidCoverageComplete = false;
        /** True only when every excluded UID's delta was reliably subtracted from global. */
        public boolean globalExcludeAccurate = false;
        public boolean counterReset = false;
        public long counterResetCount = 0L;
        public String precisionNote = "";
        /** uid -> {downBps, upBps, packageName} */
        public final Map<Integer, long[]> uidRates = new java.util.LinkedHashMap<>();
        public final Map<Integer, String> uidPackages = new java.util.LinkedHashMap<>();
        public int foregroundUid = -1;
        public boolean wifiAvailable;
        public boolean mobileAvailable;
        public boolean onWifi;
        public boolean onMobile;
        public int batteryPercent = 100;
        public boolean charging = true;
        public long mobileSessionBytes = 0L;
        public boolean quietNow;
        public long sampleErrorMs = 0L;
    }

    public static final class Evaluation {
        public final Decision decision;
        public final String reason;
        public final long effectiveThresholdBps;
        public final long observedBps;
        public final List<String> activePackages;

        Evaluation(Decision decision, String reason, long threshold, long observed, List<String> active) {
            this.decision = decision;
            this.reason = reason;
            this.effectiveThresholdBps = threshold;
            this.observedBps = observed;
            this.activePackages = active;
        }
    }

    private long highSinceMs = 0L;
    private long lowSinceMs = 0L;
    private long lastTriggerMs = 0L;
    private long autoBoostStartedMs = 0L;

    public void resetTimers() {
        highSinceMs = 0L;
        lowSinceMs = 0L;
        autoBoostStartedMs = 0L;
    }

    public void setLastTriggerMs(long t) { lastTriggerMs = t; }
    public long getLastTriggerMs() { return lastTriggerMs; }

    public Evaluation evaluate(Config c, State state, Sample s, long nowMs) {
        if (state != State.AUTO_TEMP) autoBoostStartedMs = 0L;
        if (c.triggerMode == Config.TriggerMode.DISABLED) {
            return new Evaluation(Decision.NONE, "trigger_disabled", 0, 0, empty());
        }
        long observed = observedDirection(c, s);
        List<String> activePkgs = activePackages(c, s);
        s.precisionNote = "";
        if (c.scope == Config.Scope.GLOBAL_EXCLUDE && !s.globalExcludeAccurate) {
            s.precisionNote = "global_exclude_inaccurate_fallback";
        } else if (!s.uidCoverageComplete) {
            s.precisionNote = "uid_stats_partial";
        }

        if (state == State.AUTO_TEMP) {
            if (autoBoostStartedMs == 0L) autoBoostStartedMs = nowMs;
            long endThreshold = endThreshold(c, s);
            if (observed < endThreshold) {
                if (lowSinceMs == 0L) lowSinceMs = nowMs;
                long minMs = c.minBoostSec * 1000L;
                long endMs = c.endDurationSec * 1000L;
                if (nowMs - lowSinceMs >= endMs && nowMs - autoBoostStartedMs >= minMs) {
                    resetTimers();
                    return new Evaluation(Decision.END_AUTO, "low_speed_duration_met",
                            endThreshold, observed, activePkgs);
                }
            } else {
                lowSinceMs = 0L;
            }
            return new Evaluation(Decision.NONE, "auto_temp_running", endThreshold, observed, activePkgs);
        }

        if (state == State.OFF || state == State.ERROR || state == State.MANUAL_PERSISTENT) {
            resetTimers();
            return new Evaluation(Decision.NONE, "state_" + state.name().toLowerCase(), 0, observed, activePkgs);
        }
        if (state == State.AUTO_PENDING) {
            return new Evaluation(Decision.NONE, "awaiting_user_decision", 0, observed, activePkgs);
        }

        // SMART_STANDBY gating
        if (c.quietHoursEnabled && (s.quietNow || isQuietHour(c, nowMs))) {
            resetTimers();
            return new Evaluation(Decision.BLOCKED_QUIET, "quiet_hours", 0, observed, activePkgs);
        }
        if (c.lowBatteryLimit && !s.charging && s.batteryPercent <= c.lowBatteryPercent) {
            resetTimers();
            return new Evaluation(Decision.BLOCKED_LOW_BATTERY, "low_battery", 0, observed, activePkgs);
        }
        if (c.mobileDataWarning && s.onMobile && s.mobileSessionBytes >= c.mobileDataWarningBytes) {
            resetTimers();
            return new Evaluation(Decision.BLOCKED_DATA_WARNING, "mobile_data_warning", 0, observed, activePkgs);
        }
        if (!networkAllowed(c, s)) {
            resetTimers();
            return new Evaluation(Decision.NONE, "network_type_mismatch", 0, observed, activePkgs);
        }
        long cooldownMs = c.cooldownMin * 60_000L;
        if (lastTriggerMs > 0 && nowMs - lastTriggerMs < cooldownMs) {
            resetTimers();
            return new Evaluation(Decision.COOLDOWN, "cooldown_active", 0, observed, activePkgs);
        }
        if (!scopeAllowed(c, s)) {
            resetTimers();
            return new Evaluation(Decision.NONE, "scope_not_matched", 0, observed, activePkgs);
        }

        long threshold = threshold(c, s, activePkgs);
        if (threshold > 0 && observed >= threshold) {
            if (highSinceMs == 0L) highSinceMs = nowMs;
            if (nowMs - highSinceMs >= c.triggerDurationSec * 1000L) {
                Decision d;
                switch (c.triggerMode) {
                    case AUTO: d = Decision.AUTO_ON; break;
                    case NOTIFY_ONLY: d = Decision.NOTIFY_ONLY; break;
                    default: d = Decision.ASK;
                }
                lastTriggerMs = nowMs;
                highSinceMs = 0L;
                return new Evaluation(d, "sustained_high_download", threshold, observed, activePkgs);
            }
        } else {
            highSinceMs = 0L;
        }
        return new Evaluation(Decision.NONE, "below_threshold", threshold, observed, activePkgs);
    }

    long observedDirection(Config c, Sample s) {
        long down = s.downBytesPerSec;
        long up = s.upBytesPerSec;
        switch (c.scope) {
            case SELECTED_APPS:
            case FOREGROUND_AND_BACKGROUND: {
                long fd = 0L, fu = 0L;
                for (Map.Entry<Integer, long[]> e : s.uidRates.entrySet()) {
                    long[] r = e.getValue();
                    if (r == null || r.length < 2) continue;
                    if (!uidEligible(c, s, e.getKey())) continue;
                    fd += Math.max(0L, r[0]);
                    fu += Math.max(0L, r[1]);
                }
                down = fd;
                up = fu;
                break;
            }
            case FOREGROUND_ONLY: {
                long[] r = s.uidRates.get(s.foregroundUid);
                if (r != null && r.length >= 2 && uidEligible(c, s, s.foregroundUid)) {
                    down = Math.max(0L, r[0]);
                    up = Math.max(0L, r[1]);
                } else {
                    down = 0L;
                    up = 0L;
                }
                break;
            }
            case GLOBAL_EXCLUDE: {
                // Only subtract excluded UIDs when every excluded UID has a valid counter;
                // otherwise fall back to global totals instead of fabricating accuracy.
                if (s.globalExcludeAccurate && !s.uidRates.isEmpty()) {
                    long ed = 0L, eu = 0L;
                    for (Map.Entry<Integer, long[]> e : s.uidRates.entrySet()) {
                        long[] r = e.getValue();
                        if (r == null || r.length < 2) continue;
                        String pkg = s.uidPackages.get(e.getKey());
                        AppRule rule = pkg == null ? null : c.apps.get(pkg);
                        if (rule != null && rule.excludeMonitor) {
                            ed += Math.max(0L, r[0]);
                            eu += Math.max(0L, r[1]);
                        }
                    }
                    down = Math.max(0L, s.downBytesPerSec - ed);
                    up = Math.max(0L, s.upBytesPerSec - eu);
                }
                break;
            }
            case GLOBAL:
            default:
                // GLOBAL always uses full-system TrafficStats; never degrade to a partial UID sum.
                break;
        }
        switch (c.direction) {
            case DOWNLOAD: return Math.max(0L, down);
            case UPLOAD: return Math.max(0L, up);
            default: return Math.max(0L, down + up);
        }
    }

    private boolean uidEligible(Config c, Sample s, int uid) {
        String pkg = s.uidPackages.get(uid);
        if (pkg == null) return true;
        AppRule r = c.apps.get(pkg);
        if (r == null) return c.scope != Config.Scope.SELECTED_APPS;
        if (r.excludeMonitor) return false;
        if (c.scope == Config.Scope.SELECTED_APPS) return r.allowTrigger;
        return r.allowTrigger;
    }

    private List<String> activePackages(Config c, Sample s) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<Integer, long[]> e : s.uidRates.entrySet()) {
            long[] r = e.getValue();
            if (r == null || r.length < 2) continue;
            if (r[0] <= 0 && r[1] <= 0) continue;
            String pkg = s.uidPackages.get(e.getKey());
            if (pkg != null && !out.contains(pkg)) out.add(pkg);
        }
        return out;
    }

    private boolean scopeAllowed(Config c, Sample s) {
        switch (c.scope) {
            case GLOBAL:
                return s.globalDataAvailable;
            case GLOBAL_EXCLUDE:
                return s.globalDataAvailable;
            case SELECTED_APPS:
                return s.uidDataAvailable && hasEligibleUid(c, s);
            case FOREGROUND_ONLY:
                return s.foregroundUid > 0 && uidEligible(c, s, s.foregroundUid);
            case FOREGROUND_AND_BACKGROUND:
                return hasEligibleUid(c, s);
            default:
                return true;
        }
    }

    private boolean hasEligibleUid(Config c, Sample s) {
        if (!s.uidDataAvailable || s.uidRates.isEmpty()) return false;
        for (int uid : s.uidRates.keySet()) {
            if (uidEligible(c, s, uid)) return true;
        }
        return false;
    }

    private boolean networkAllowed(Config c, Sample s) {
        switch (c.networkType) {
            case WIFI: return s.onWifi;
            case MOBILE: return s.onMobile;
            case WIFI_AND_MOBILE: return s.wifiAvailable && s.mobileAvailable;
            default: return true;
        }
    }

    private long threshold(Config c, Sample s, List<String> activePkgs) {
        long t = c.triggerBytesPerSec;
        if (c.wifiThresholdEnabled && s.onWifi) t = c.wifiTriggerBytesPerSec;
        if (c.mobileThresholdEnabled && s.onMobile) t = c.mobileTriggerBytesPerSec;
        if (c.perAppThresholdEnabled) {
            long min = Long.MAX_VALUE;
            for (String pkg : activePkgs) {
                AppRule r = c.apps.get(pkg);
                if (r != null && r.customThreshold && r.triggerBytesPerSec > 0) {
                    min = Math.min(min, r.triggerBytesPerSec);
                }
            }
            if (min != Long.MAX_VALUE) t = min;
        }
        return t;
    }

    /** End threshold must respect still-active multi-app download tasks. */
    long endThreshold(Config c, Sample s) {
        long t = c.endBytesPerSec;
        for (Map.Entry<Integer, long[]> e : s.uidRates.entrySet()) {
            String pkg = s.uidPackages.get(e.getKey());
            if (pkg == null) continue;
            AppRule r = c.apps.get(pkg);
            if (r != null && r.customEndRule) {
                t = Math.max(t, r.endBytesPerSec);
            }
        }
        return t;
    }

    private static boolean isQuietHour(Config c, long nowMs) {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (c.quietStartHour == c.quietEndHour) return false;
        if (c.quietStartHour < c.quietEndHour) {
            return hour >= c.quietStartHour && hour < c.quietEndHour;
        }
        return hour >= c.quietStartHour || hour < c.quietEndHour;
    }

    private static List<String> empty() { return java.util.Collections.emptyList(); }
}
