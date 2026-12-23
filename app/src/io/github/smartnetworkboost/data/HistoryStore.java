package io.github.smartnetworkboost.data;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Rolling 7-day traffic / state / speed-test history (JSONL, capped). */
public final class HistoryStore {
    private static final String SAMPLES = "snb-samples.jsonl";
    private static final String TRANSITIONS = "snb-transitions.jsonl";
    private static final String SPEEDTEST = "snb-speedtest.jsonl";
    private static final long MAX_BYTES = 256L * 1024L;
    private static final long SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000L;

    private final Context ctx;

    public HistoryStore(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    public void addSample(long timeMs, long downBps, long upBps, long wifiBps,
                          long mobileBps, boolean boosted, long errorMs) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", timeMs);
            o.put("d", downBps);
            o.put("u", upBps);
            o.put("w", wifiBps);
            o.put("m", mobileBps);
            o.put("b", boosted ? 1 : 0);
            o.put("e", errorMs);
            append(SAMPLES, o.toString());
        } catch (Exception ignored) {}
    }

    public void addTransition(String line) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("line", line);
            append(TRANSITIONS, o.toString());
        } catch (Exception ignored) {}
    }

    public void addSpeedTest(long timeMs, long bytes, long durationMs, String url, String network) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", timeMs);
            o.put("bytes", bytes);
            o.put("durationMs", durationMs);
            o.put("bps", durationMs > 0 ? bytes * 8000L / durationMs : 0L);
            o.put("url", url);
            o.put("network", network);
            append(SPEEDTEST, o.toString());
        } catch (Exception ignored) {}
    }

    /** Recommend trigger threshold from 7-day unboosted download distribution (P80). */
    public Long recommendTriggerBps() {
        long now = System.currentTimeMillis();
        List<Long> values = new ArrayList<>();
        for (String line : readLines(SAMPLES)) {
            try {
                JSONObject o = new JSONObject(line);
                long t = o.optLong("t", 0);
                if (now - t > SEVEN_DAYS_MS || t <= 0) continue;
                if (o.optInt("b", 0) != 0) continue;
                long d = o.optLong("d", 0);
                if (d >= 1024L * 1024L) values.add(d);
            } catch (Exception ignored) {}
        }
        if (values.size() < 10) return null;
        Collections.sort(values);
        long p80 = values.get((int) Math.floor(values.size() * 0.80));
        long mb = 1024L * 1024L;
        long rounded = Math.max(mb, Math.min(200L * mb, Math.round(p80 / (mb / 2.0)) * (mb / 2)));
        return rounded;
    }

    public List<String> recentTransitions(int limit) {
        List<String> out = new ArrayList<>();
        List<String> lines = readLines(TRANSITIONS);
        int start = Math.max(0, lines.size() - limit);
        for (int i = start; i < lines.size(); i++) {
            try { out.add(new JSONObject(lines.get(i)).optString("line", "")); }
            catch (Exception ignored) {}
        }
        return out;
    }

    public List<String> recentSpeedTests(int limit) {
        List<String> out = new ArrayList<>();
        List<String> lines = readLines(SPEEDTEST);
        int start = Math.max(0, lines.size() - limit);
        for (int i = start; i < lines.size(); i++) {
            try {
                JSONObject o = new JSONObject(lines.get(i));
                out.add(o.optLong("t", 0) + "  " + formatMbps(o.optLong("bps", 0))
                        + " Mbps  " + (o.optLong("bytes", 0) / (1024 * 1024)) + " MB  "
                        + o.optString("network", "?"));
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static String formatMbps(long bps) {
        return String.format(java.util.Locale.US, "%.2f", bps / 1_000_000.0);
    }

    public void clearAll() {
        for (String f : new String[]{SAMPLES, TRANSITIONS, SPEEDTEST}) {
            File file = new File(ctx.getFilesDir(), f);
            if (file.exists()) file.delete();
        }
    }

    private void append(String name, String line) throws Exception {
        File f = new File(ctx.getFilesDir(), name);
        try (FileOutputStream out = new FileOutputStream(f, true)) {
            out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        }
        if (f.length() > MAX_BYTES) {
            List<String> lines = readLines(name);
            int keep = Math.max(0, lines.size() - lines.size() / 2);
            StringBuilder sb = new StringBuilder();
            for (int i = keep; i < lines.size(); i++) sb.append(lines.get(i)).append('\n');
            try (FileOutputStream out = new FileOutputStream(f, false)) {
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private List<String> readLines(String name) {
        List<String> out = new ArrayList<>();
        try {
            File f = new File(ctx.getFilesDir(), name);
            if (!f.exists()) return out;
            String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            for (String line : s.split("\n")) if (!line.trim().isEmpty()) out.add(line);
        } catch (Exception ignored) {}
        return out;
    }
}
