package io.github.smartnetworkboost.ui;

import android.os.AsyncTask;
import android.os.SystemClock;

import io.github.smartnetworkboost.core.Config;
import io.github.smartnetworkboost.data.HistoryStore;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** User-initiated active throughput calibration (never runs automatically). */
public final class SpeedTestTask extends AsyncTask<Void, Long, SpeedTestTask.Result> {
    public interface Listener {
        void onProgress(long bytes, long elapsedMs, long bps, String error);
        void onDone(Result r);
    }

    public static final class Result {
        public boolean ok;
        public long bytes;
        public long durationMs;
        public long bps;
        public String error = "";
        public String network = "UNKNOWN";
    }

    private final Config cfg;
    private final String network;
    private final Listener listener;
    private final int durationSec;

    public SpeedTestTask(Config cfg, String network, int durationSec, Listener listener) {
        this.cfg = cfg;
        this.network = network;
        this.durationSec = Math.max(3, Math.min(30, durationSec));
        this.listener = listener;
    }

    @Override protected Result doInBackground(Void... ignored) {
        Result r = new Result();
        r.network = network;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(cfg.speedTestUrl).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");
            conn.connect();
            if (conn.getResponseCode() >= 400) {
                r.error = "HTTP " + conn.getResponseCode();
                return r;
            }
            long deadline = SystemClock.elapsedRealtime() + durationSec * 1000L;
            long total = 0L;
            long start = SystemClock.elapsedRealtime();
            byte[] buf = new byte[64 * 1024];
            try (InputStream in = conn.getInputStream()) {
                while (SystemClock.elapsedRealtime() < deadline) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    total += n;
                    long elapsed = Math.max(1L, SystemClock.elapsedRealtime() - start);
                    publishProgress(total, elapsed, total * 8000L / elapsed);
                }
            }
            r.bytes = total;
            r.durationMs = Math.max(1L, SystemClock.elapsedRealtime() - start);
            r.bps = total * 8000L / r.durationMs;
            r.ok = total > 0;
            if (!r.ok) r.error = "no data received";
        } catch (Exception e) {
            r.error = e.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
        return r;
    }

    @Override protected void onProgressUpdate(Long... values) {
        listener.onProgress(values[0], values[1], values[2], null);
    }

    @Override protected void onPostExecute(Result r) {
        listener.onProgress(r.bytes, r.durationMs, r.bps, r.error);
        listener.onDone(r);
    }
}
