package io.github.smartnetworkboost.service;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Process;

import io.github.smartnetworkboost.core.Config;
import io.github.smartnetworkboost.core.RuleEngine.Sample;
import io.github.smartnetworkboost.data.Logger;
import io.github.smartnetworkboost.util.Capabilities;

import java.util.HashMap;
import java.util.Map;

/** Samples global, UID, and (when Root extension is present) per-interface traffic. */
public final class TrafficMonitor {
    private final Context ctx;
    private final ConnectivityManager cm;
    private final NetworkStatsManager nsm;
    private long lastGlobalRx = -1L;
    private long lastGlobalTx = -1L;
    private long lastMobileBytes = -1L;
    private long lastTimeMs = 0L;
    private final Map<Integer, long[]> lastUid = new HashMap<>();
    private long mobileSessionBytes = 0L;
    private boolean nsmPermitted = false;
    private long counterResetCount = 0L;

    public TrafficMonitor(Context ctx) {
        this.ctx = ctx;
        this.cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.nsm = (NetworkStatsManager) ctx.getSystemService(Context.NETWORK_STATS_SERVICE);
        try {
            nsmPermitted = ctx.checkCallingOrSelfPermission(
                    android.Manifest.permission.PACKAGE_USAGE_STATS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {}
    }

    public Sample sample(Config cfg, String foregroundPkg) {
        Sample s = new Sample();
        long now = System.currentTimeMillis();
        s.timeMs = now;
        s.sampleErrorMs = lastTimeMs > 0 ? Math.abs((now - lastTimeMs) - cfg.sampleIntervalMs) : 0;

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        long mobile = TrafficStats.getMobileRxBytes() + TrafficStats.getMobileTxBytes();
        long dt = Math.max(1L, now - lastTimeMs);
        s.globalDataAvailable = rx >= 0 && tx >= 0;
        s.counterResetCount = counterResetCount;
        if (lastGlobalRx >= 0 && (rx < lastGlobalRx || tx < lastGlobalTx)) {
            // Counter reset (reboot / network stack restart / interface teardown).
            counterResetCount++;
            s.counterResetCount = counterResetCount;
            s.counterReset = true;
            lastUid.clear();
            Logger.log(ctx, "traffic counter reset rx=" + rx + " tx=" + tx
                    + " prevRx=" + lastGlobalRx + " prevTx=" + lastGlobalTx);
        } else if (lastGlobalRx >= 0 && rx >= lastGlobalRx && tx >= lastGlobalTx && s.globalDataAvailable) {
            s.downBytesPerSec = (rx - lastGlobalRx) * 1000L / dt;
            s.upBytesPerSec = (tx - lastGlobalTx) * 1000L / dt;
        }
        if (lastMobileBytes >= 0 && mobile >= lastMobileBytes) {
            mobileSessionBytes += Math.max(0L, mobile - lastMobileBytes);
        }
        if (lastMobileBytes >= 0 && mobile < lastMobileBytes) {
            // Mobile counter reset: do not add a negative delta.
            Logger.log(ctx, "mobile traffic counter reset");
        }
        s.mobileSessionBytes = mobileSessionBytes;
        lastGlobalRx = rx;
        lastGlobalTx = tx;
        lastMobileBytes = mobile;
        lastTimeMs = now;

        // UID-level sampling is best-effort diagnostics / SELECTED_APPS / GLOBAL_EXCLUDE only.
        // GLOBAL mode NEVER substitutes this partial UID sum for global TrafficStats.
        Map<Integer, String> uidPkgs = new HashMap<>();
        for (Config.AppRule r : cfg.apps.values()) {
            try {
                int uid = ctx.getPackageManager().getApplicationInfo(r.packageName, 0).uid;
                if (uid >= 0) uidPkgs.put(uid, r.packageName);
            } catch (Throwable ignored) {}
        }
        if (foregroundPkg != null) {
            try {
                int uid = ctx.getPackageManager().getApplicationInfo(foregroundPkg, 0).uid;
                if (uid >= 0) uidPkgs.put(uid, foregroundPkg);
            } catch (Throwable ignored) {}
        }
        uidPkgs.put(Process.myUid(), ctx.getPackageName());

        for (Map.Entry<Integer, String> e : uidPkgs.entrySet()) {
            int uid = e.getKey();
            long urx = TrafficStats.getUidRxBytes(uid);
            long utx = TrafficStats.getUidTxBytes(uid);
            if (urx < 0 || utx < 0) {
                if (cfg.scope == Config.Scope.GLOBAL_EXCLUDE) {
                    Config.AppRule r = cfg.apps.get(e.getValue());
                    if (r != null && r.excludeMonitor) s.globalExcludeAccurate = false;
                }
                continue;
            }
            long[] prev = lastUid.get(uid);
            if (prev != null && !s.counterReset) {
                long d = Math.max(0L, urx - prev[0]) * 1000L / dt;
                long u = Math.max(0L, utx - prev[1]) * 1000L / dt;
                s.uidRates.put(uid, new long[]{d, u});
                s.uidPackages.put(uid, e.getValue());
            }
            lastUid.put(uid, new long[]{urx, utx});
        }
        s.uidDataAvailable = !s.uidRates.isEmpty();
        s.uidCoverageComplete = false; // Android does not expose all UID stats to third-party apps.
        if (cfg.scope == Config.Scope.GLOBAL_EXCLUDE) {
            s.globalExcludeAccurate = !s.counterReset && s.globalDataAvailable;
            for (Config.AppRule r : cfg.apps.values()) {
                if (!r.excludeMonitor) continue;
                Integer uid = null;
                try {
                    uid = ctx.getPackageManager().getApplicationInfo(r.packageName, 0).uid;
                } catch (Throwable ignored) {}
                if (uid == null || !s.uidRates.containsKey(uid)) {
                    s.globalExcludeAccurate = false;
                    break;
                }
            }
        }
        s.foregroundUid = foregroundPkg == null ? -1 : uidPkgs.entrySet().stream()
                .filter(e -> foregroundPkg.equals(e.getValue()))
                .mapToInt(Map.Entry::getKey).findFirst().orElse(-1);

        // Network capabilities
        if (cm != null) {
            Network[] networks = cm.getAllNetworks();
            for (Network n : networks) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc == null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) s.wifiAvailable = true;
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) s.mobileAvailable = true;
            }
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(active);
                if (nc != null) {
                    s.onWifi = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                    s.onMobile = nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
                }
            }
        }

        Intent battery = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) s.batteryPercent = level * 100 / scale;
            int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            s.charging = plugged != 0;
        }
        s.quietNow = quietNow(cfg, now);
        return s;
    }

    /** Optional transport-specific totals when PACKAGE_USAGE_STATS is granted. */
    public long wifiTotalDeltaBytes(long sinceMs) {
        if (!nsmPermitted || nsm == null) return -1L;
        try {
            NetworkStats.Bucket b = nsm.querySummaryForDevice(
                    ConnectivityManager.TYPE_WIFI, null, sinceMs, System.currentTimeMillis());
            return b == null ? -1L : (b.getRxBytes() + b.getTxBytes());
        } catch (Throwable t) {
            Logger.log(ctx, "NetworkStatsManager wifi query unavailable: " + t);
            return -1L;
        }
    }

    public boolean isNetworkStatsPermitted() { return nsmPermitted; }

    private static boolean quietNow(Config c, long nowMs) {
        if (!c.quietHoursEnabled) return false;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(nowMs);
        int hour = cal.get(java.util.Calendar.HOUR_OF_DAY);
        if (c.quietStartHour == c.quietEndHour) return false;
        if (c.quietStartHour < c.quietEndHour) {
            return hour >= c.quietStartHour && hour < c.quietEndHour;
        }
        return hour >= c.quietStartHour || hour < c.quietEndHour;
    }
}
