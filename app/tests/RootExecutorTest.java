package io.github.smartnetworkboost.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Regression tests for P1-1: Root command executor must never block the caller. */
public final class RootExecutorTest {
    static int checks = 0;
    static void ok(boolean cond, String name) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + name);
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("snb-root-test").toFile();
        File su = new File(dir, "su");
        String script = "#!/bin/sh\n"
                + "case \"$2\" in\n"
                + "  *DENIED*) echo 'su: permission denied' >&2; exit 1;;\n"
                + "  *NONZERO*) echo 'boom' >&2; exit 7;;\n"
                + "  *FLOOD*) i=0; while [ $i -lt 20000 ]; do echo \"out-$i\"; "
                + "echo \"err-$i\" >&2; i=$((i+1)); done; exit 0;;\n"
                + "  *) exec /bin/sh -c \"$2\";;\n"
                + "esac\n";
        Files.write(su.toPath(), script.getBytes(StandardCharsets.UTF_8));
        ok(su.setExecutable(true), "fake su executable");

        System.setProperty("snb.su.path", new File(dir, "nonexistent-su").getAbsolutePath());
        RootExecutor.Result missing = RootExecutor.execute("echo hi", 1000);
        ok(!missing.ok && missing.error == RootExecutor.ErrorType.SU_MISSING, "su missing");

        System.setProperty("snb.su.path", su.getAbsolutePath());
        RootExecutor.Result denied = RootExecutor.execute("DENIED", 1000);
        ok(!denied.ok && denied.error == RootExecutor.ErrorType.SU_DENIED, "su denied");

        RootExecutor.Result nonzero = RootExecutor.execute("NONZERO", 1000);
        ok(!nonzero.ok && nonzero.error == RootExecutor.ErrorType.NONZERO, "nonzero exit");

        RootExecutor.Result good = RootExecutor.execute("echo ok", 1000);
        ok(good.ok && good.out.contains("ok"), "success path");

        long t0 = System.currentTimeMillis();
        CompletableFuture<RootExecutor.Result> hang = RootExecutor.submit("sleep 60", 600);
        long submitElapsed = System.currentTimeMillis() - t0;
        ok(submitElapsed < 300, "submit() returns immediately (non-blocking): " + submitElapsed + "ms");
        RootExecutor.Result timedOut = hang.get(6, TimeUnit.SECONDS);
        ok(!timedOut.ok && timedOut.error == RootExecutor.ErrorType.TIMEOUT, "timeout classified");
        ok(System.currentTimeMillis() - t0 < 5000, "timeout bounded");

        RootExecutor.Result flood = RootExecutor.execute("FLOOD", 8000);
        ok(flood.ok && flood.out.length() > 30000 && flood.err.length() > 30000,
                "large stdout+stderr drained without deadlock");

        System.out.println("ROOT_EXECUTOR_TEST_OK checks=" + checks);
    }
}
