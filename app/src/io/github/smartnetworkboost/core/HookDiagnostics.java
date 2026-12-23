package io.github.smartnetworkboost.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure-Java parser for LSPosed hook diagnostic beacons.
 * Multiple target processes write independent semicolon-separated key=value beacons;
 * merging takes the maximum of hooks/hits/lastHitTime so no process can hide another's HIT.
 */
public final class HookDiagnostics {
    public String stage = "NOT_LOADED";
    public boolean loaded;
    public int hooks;
    public int hits;
    public long lastHitTime;
    public String lastError = "";
    public String targetProcess = "";
    public String targetClass = "";
    public String targetMethod = "";
    public String currentConfigVersion = "";
    private int bestRank = 0;

    private HookDiagnostics() {}

    public static HookDiagnostics parse(String raw) {
        HookDiagnostics d = new HookDiagnostics();
        d.merge(raw);
        return d;
    }

    public void merge(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        int observedRank = 0;
        for (String part : raw.split(";")) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2) continue;
            String k = kv[0].trim();
            String v = kv[1].trim();
            if ("stage".equals(k)) {
                observedRank = rank(v);
                if (observedRank >= rank(stage)) stage = v;
                loaded = "HOOK".equals(stage) || "HIT".equals(stage)
                        || "RESULT".equals(stage) || "ERROR".equals(stage);
            } else if ("hookRegistered".equals(k)) {
                int n = parseInt(v);
                hooks = Math.max(hooks, n);
                if (n > 0) loaded = true;
            } else if ("hitCount".equals(k) || "hits".equals(k)) {
                hits = Math.max(hits, parseInt(v));
            } else if ("lastHitTime".equals(k)) {
                lastHitTime = Math.max(lastHitTime, parseLong(v));
            } else if ("lastError".equals(k)) {
                if (!v.isEmpty()) lastError = v;
            } else if ("targetProcess".equals(k)) {
                if (observedRank >= bestRank) { targetProcess = v; }
            } else if ("targetClass".equals(k)) {
                if (observedRank >= bestRank) { targetClass = v; }
            } else if ("targetMethod".equals(k)) {
                if (observedRank >= bestRank) { targetMethod = v; }
            } else if ("currentConfigVersion".equals(k)) {
                if (observedRank >= bestRank) { currentConfigVersion = v; }
            }
        }
        if (observedRank > bestRank) bestRank = observedRank;
    }

    /** Snapshot of one beacon typed as map (useful for tests and diagnostics export). */
    public static Map<String, String> fields(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null) return out;
        for (String part : raw.split(";")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2) out.put(kv[0].trim(), kv[1].trim());
        }
        return out;
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return 0; }
    }

    private static int rank(String stage) {
        if ("HIT".equals(stage)) return 5;
        if ("RESULT".equals(stage)) return 4;
        if ("HOOK".equals(stage)) return 3;
        if ("LOAD".equals(stage)) return 2;
        if ("ERROR".equals(stage)) return 1;
        return 0;
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Throwable t) { return 0L; }
    }
}
