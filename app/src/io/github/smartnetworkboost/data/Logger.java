package io.github.smartnetworkboost.data;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Rolling on-device diagnostic log (max 512 KB, no personal data). */
public final class Logger {
    private static final String FILE = "snb-diagnostics.log";
    private static final long MAX_BYTES = 512L * 1024L;

    public static void log(Context ctx, String message) {
        if (ctx == null || message == null) return;
        try {
            File f = new File(ctx.getFilesDir(), FILE);
            String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                    + " | " + message.replace('\n', ' ') + "\n";
            FileOutputStream out = new FileOutputStream(f, true);
            try {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
            if (f.length() > MAX_BYTES) trim(f);
        } catch (IOException ignored) {}
    }

    public static File getLogFile(Context ctx) {
        return new File(ctx.getFilesDir(), FILE);
    }

    public static String readTail(Context ctx, int maxChars) {
        try {
            File f = getLogFile(ctx);
            if (!f.exists()) return "";
            byte[] all = new byte[(int) Math.min(f.length(), MAX_BYTES)];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                int n = 0, r;
                while (n < all.length && (r = in.read(all, n, all.length - n)) > 0) n += r;
                String s = new String(all, 0, n, StandardCharsets.UTF_8);
                return s.length() <= maxChars ? s : s.substring(s.length() - maxChars);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return "log read failed: " + e;
        }
    }

    private static void trim(File f) throws IOException {
        byte[] all = java.nio.file.Files.readAllBytes(f.toPath());
        String s = new String(all, StandardCharsets.UTF_8);
        String tail = s.substring(Math.min(s.length(), (int) (MAX_BYTES / 2)));
        int nl = tail.indexOf('\n');
        if (nl >= 0) tail = tail.substring(nl + 1);
        try (FileOutputStream out = new FileOutputStream(f, false)) {
            out.write(tail.getBytes(StandardCharsets.UTF_8));
        }
    }
}
