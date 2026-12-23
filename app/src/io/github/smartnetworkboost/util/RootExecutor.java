package io.github.smartnetworkboost.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Non-blocking Root command executor with real process timeout.
 *
 * stdout and stderr are consumed on dedicated daemon threads before waiting,
 * so a process producing large output can never deadlock the wait. Timeout
 * always terminates the process and releases streams and threads.
 */
public final class RootExecutor {
    public enum ErrorType { OK, SU_MISSING, SU_DENIED, TIMEOUT, NONZERO, IO_ERROR }

    public static final class Result {
        public final boolean ok;
        public final ErrorType error;
        public final String out;
        public final String err;

        Result(boolean ok, ErrorType error, String out, String err) {
            this.ok = ok;
            this.error = error;
            this.out = out == null ? "" : out;
            this.err = err == null ? "" : err;
        }
    }

    private static final int MAX_OUTPUT = 32768;
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "snb-root-executor");
        t.setDaemon(true);
        return t;
    });

    private RootExecutor() {}

    public static CompletableFuture<Result> submit(final String command, final int timeoutMs) {
        return CompletableFuture.supplyAsync(() -> execute(command, timeoutMs), POOL);
    }

    /** Call only from a background thread; use submit() from UI / Tile / BroadcastReceiver. */
    public static Result execute(String command, int timeoutMs) {
        Process p = null;
        Thread outThread = null;
        Thread errThread = null;
        try {
            String su = System.getProperty("snb.su.path", "su");
            p = new ProcessBuilder(su, "-c", command).start();
            final StringBuilder out = new StringBuilder();
            final StringBuilder err = new StringBuilder();
            outThread = reader(p.getInputStream(), out);
            errThread = reader(p.getErrorStream(), err);
            outThread.start();
            errThread.start();

            int timeout = Math.max(500, timeoutMs);
            boolean finished = p.waitFor(timeout, TimeUnit.MILLISECONDS);
            if (!finished) {
                p.destroy();
                p.waitFor(500, TimeUnit.MILLISECONDS);
                p.destroyForcibly();
                p.waitFor(1000, TimeUnit.MILLISECONDS);
                join(outThread);
                join(errThread);
                return new Result(false, ErrorType.TIMEOUT, out.toString(), err.toString());
            }
            join(outThread);
            join(errThread);
            int exit = p.exitValue();
            String o = out.toString();
            String e = err.toString();
            String combined = (o + "\n" + e).toLowerCase(java.util.Locale.ROOT);
            if (exit == 0) return new Result(true, ErrorType.OK, o, e);
            if (combined.contains("permission denied") || combined.contains("not allowed")) {
                return new Result(false, ErrorType.SU_DENIED, o, e);
            }
            return new Result(false, ErrorType.NONZERO, o, e);
        } catch (IOException ioe) {
            String msg = String.valueOf(ioe.getMessage()).toLowerCase(java.util.Locale.ROOT);
            ErrorType type = msg.contains("su") || msg.contains("no such file")
                    ? ErrorType.SU_MISSING : ErrorType.IO_ERROR;
            return new Result(false, type, "", String.valueOf(ioe));
        } catch (Throwable t) {
            return new Result(false, ErrorType.IO_ERROR, "", String.valueOf(t));
        } finally {
            if (p != null) {
                try { p.getOutputStream().close(); } catch (Throwable ignored) {}
                try { p.getInputStream().close(); } catch (Throwable ignored) {}
                try { p.getErrorStream().close(); } catch (Throwable ignored) {}
                p.destroy();
            }
        }
    }

    private static Thread reader(final InputStream in, final StringBuilder sink) {
        Thread t = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (sink.length() < MAX_OUTPUT) {
                        sink.append(line).append('\n');
                    }
                }
            } catch (Throwable ignored) {}
        }, "snb-root-reader");
        t.setDaemon(true);
        return t;
    }

    private static void join(Thread t) {
        if (t == null) return;
        try { t.join(1000L); } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
