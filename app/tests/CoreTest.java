package io.github.smartnetworkboost.core;

import io.github.smartnetworkboost.core.StateMachine.Event;
import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.core.StateMachine.Transition;
import io.github.smartnetworkboost.core.RuleEngine.Decision;
import io.github.smartnetworkboost.core.RuleEngine.Sample;
import org.json.JSONObject;

import java.util.Collections;

/** Pure-Java unit checks for the state machine, rule engine and configuration. */
public final class CoreTest {
    static int checks = 0;
    static void ok(boolean cond, String name) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + name);
    }

    public static void main(String[] args) throws Exception {
        Config c = new Config();
        ok(!c.smartEnabled, "default smartEnabled off");
        ok(c.triggerBytesPerSec == 20L * 1024 * 1024, "default trigger 20 MB/s");
        ok(c.triggerDurationSec == 5 && c.endDurationSec == 10, "default durations");
        ok(c.minBoostSec == 30 && c.maxTempBoostMin == 120 && c.cooldownMin == 5, "default timers");
        ok(c.lspWhitelistPackages().isEmpty(), "default whitelist empty");

        // Config JSON round-trip and clamping
        c.triggerBytesPerSec = 999L * 1024 * 1024;
        c.endDurationSec = 1;
        c.clamp();
        ok(c.triggerBytesPerSec == 200L * 1024 * 1024, "trigger clamp 200");
        ok(c.endDurationSec == 3, "end dur clamp 3");
        c.triggerBytesPerSec = 20L * 1024 * 1024;
        c.endDurationSec = 10;
        JSONObject j = c.toJson();
        Config c2 = Config.fromJson(j.toString());
        ok(c2.triggerBytesPerSec == c.triggerBytesPerSec && c2.endBytesPerSec == c.endBytesPerSec,
                "json round trip");
        Config.AppRule r = c2.app("com.example.downloader");
        r.doubleWifi = true;
        r.allowTrigger = true;
        ok(c2.lspWhitelistPackages().contains("com.example.downloader"), "explicit whitelist");
        ok(c2.toRootIni().contains("com.example.downloader"), "root ini includes package");

        // State machine transitions
        StateMachine sm = new StateMachine();
        sm.onEvent(Event.INIT, 1000, "", "init", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.OFF, "init OFF");
        sm.onEvent(Event.ENABLE_SMART, 1100, "", "ui", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.SMART_STANDBY, "enable smart");
        sm.onEvent(Event.TRIGGER, 1200, "high", "rule", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.AUTO_PENDING, "pending prompt");
        sm.onEvent(Event.USER_ACCEPT, 1300, "accept", "notification", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.AUTO_TEMP, "auto temp");
        long accept = sm.getActivatedAtMs();
        // Cannot end before min boost
        sm.checkExpiry(accept + 10000, "UNKNOWN");
        ok(sm.getState() == State.AUTO_TEMP, "min boost hold");
        sm.checkExpiry(accept + 7200000 + 1000, "UNKNOWN");
        ok(sm.getState() == State.SMART_STANDBY, "auto temp expiry");
        // Restore must not promote AUTO_TEMP to MANUAL_PERSISTENT
        String snap = sm.serialize();
        sm.onEvent(Event.TRIGGER, 9000000, "", "rule", "UNKNOWN", 30000, 7200000);
        sm.onEvent(Event.USER_ACCEPT, 9000100, "", "rule", "UNKNOWN", 30000, 7200000);
        StateMachine sm2 = new StateMachine();
        sm2.restore(snap, 9001000, "UNKNOWN");
        ok(sm2.getState() == State.SMART_STANDBY, "restore no promotion");
        // Manual persistent priority
        sm.onEvent(Event.MANUAL_ON, 9100000, "", "tile", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.MANUAL_PERSISTENT, "manual on");
        sm.checkExpiry(9100000 + 9900000, "UNKNOWN");
        ok(sm.getState() == State.MANUAL_PERSISTENT, "manual immune to timeout");
        sm.onEvent(Event.USER_ACCEPT, 9101000, "", "rule", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.MANUAL_PERSISTENT, "manual priority over auto");
        sm.onEvent(Event.MANUAL_OFF, 9102000, "smart", "tile", "UNKNOWN", 30000, 7200000);
        ok(sm.getState() == State.SMART_STANDBY, "manual off");

        // Rule engine: trigger after sustained speed
        Config rc = new Config();
        StateMachine rs = new StateMachine();
        rs.onEvent(Event.ENABLE_SMART, 0, "", "test", "UNKNOWN", 0, 7200000);
        RuleEngine engine = new RuleEngine();
        long t = 1000;
        for (int i = 0; i < 5; i++) {
            Sample s = sample(25L * 1024 * 1024, 0, true);
            Decision d = engine.evaluate(rc, rs.getState(), s, t += 1000).decision;
            ok(d == Decision.NONE, "no premature trigger");
        }
        Sample fast = sample(25L * 1024 * 1024, 0, true);
        ok(engine.evaluate(rc, rs.getState(), fast, t + 1000).decision == Decision.ASK, "ask after 5s");
        ok(engine.evaluate(rc, State.AUTO_TEMP, timed(sample(25L * 1024 * 1024, 0, true), t + 1000), t + 1000)
                .decision == Decision.NONE, "no duplicate ask while boosting");
        ok(engine.evaluate(rc, State.AUTO_TEMP, timed(sample(0, 0, true), t + 2000), t + 2000)
                .decision == Decision.NONE, "low timer started");
        RuleEngine.Evaluation evLow = engine.evaluate(rc, State.AUTO_TEMP,
                timed(sample(0, 0, true), t + 12000), t + 12000);
        ok(evLow.decision == Decision.NONE, "min boost held: " + evLow.reason);
        RuleEngine.Evaluation evEnd = engine.evaluate(rc, State.AUTO_TEMP,
                timed(sample(0, 0, true), t + 32000), t + 32000);
        ok(evEnd.decision == Decision.END_AUTO,
                "end after 10s low speed: " + evEnd.reason + " observed=" + evEnd.observedBps
                + " thr=" + evEnd.effectiveThresholdBps);
        ok(engine.evaluate(rc, State.MANUAL_PERSISTENT, timed(sample(0, 0, true), t + 3000), t + 3000)
                .decision == Decision.NONE, "manual never auto-ends");
        // Multi-app end: one app finished, another still fast
        Config.AppRule a = rc.app("com.a"), b = rc.app("com.b");
        Sample mixed = sample(0, 0, false);
        mixed.uidRates.put(101, new long[]{25L * 1024 * 1024, 0});
        mixed.uidPackages.put(101, "com.a");
        mixed.uidRates.put(102, new long[]{0, 0});
        mixed.uidPackages.put(102, "com.b");
        ok(engine.evaluate(rc, State.AUTO_TEMP, timed(mixed, t + 4000), t + 4000).decision != Decision.END_AUTO,
                "no end while another app still downloads");
        // Low battery / quiet / data warning
        Config guard = new Config();
        guard.lowBatteryLimit = true;
        Sample low = sample(25L * 1024 * 1024, 0, true);
        low.batteryPercent = 10;
        low.charging = false;
        ok(engine.evaluate(guard, State.SMART_STANDBY, low, t).decision == Decision.BLOCKED_LOW_BATTERY,
                "low battery guard");
        guard.lowBatteryLimit = false;
        guard.quietHoursEnabled = true;
        guard.quietStartHour = 0; guard.quietEndHour = 23;
        low.quietNow = true;
        ok(engine.evaluate(guard, State.SMART_STANDBY, low, t).decision == Decision.BLOCKED_QUIET,
                "quiet hours guard");
        guard.quietHoursEnabled = false;
        guard.mobileDataWarning = true;
        low.onWifi = false;
        low.onMobile = true;
        low.mobileSessionBytes = 2L * 1024 * 1024 * 1024;
        ok(engine.evaluate(guard, State.SMART_STANDBY, low, t).decision == Decision.BLOCKED_DATA_WARNING,
                "mobile data warning guard");
        // Trigger modes
        engine.resetTimers(); engine.setLastTriggerMs(0);
        rc.triggerMode = Config.TriggerMode.AUTO;
        ok(sustained(engine, rc, rs.getState(), t + 1000) == Decision.AUTO_ON, "auto mode");
        rc.triggerMode = Config.TriggerMode.NOTIFY_ONLY;
        engine.resetTimers(); engine.setLastTriggerMs(0);
        ok(sustained(engine, rc, rs.getState(), t + 1000) == Decision.NOTIFY_ONLY, "notify-only mode");
        rc.triggerMode = Config.TriggerMode.DISABLED;
        engine.resetTimers(); engine.setLastTriggerMs(0);
        ok(sustained(engine, rc, rs.getState(), t + 1000) == Decision.NONE, "disabled mode");

        v101Regressions();
        System.out.println("CORE_TEST_OK checks=" + checks);
    }

    private static Sample sample(long down, long up, boolean uidAvail) {
        Sample s = new Sample();
        s.downBytesPerSec = down;
        s.upBytesPerSec = up;
        s.uidDataAvailable = uidAvail;
        s.wifiAvailable = true;
        s.onWifi = true;
        s.batteryPercent = 80;
        s.charging = true;
        return s;
    }

    private static Sample timed(Sample s, long nowMs) { s.timeMs = nowMs; return s; }

    private static void ev(StateMachine sm, Event e) {
        sm.onEvent(e, System.currentTimeMillis(), "test", "test", "UNKNOWN",
                30_000L, 120L * 60 * 1000L);
    }

    private static Decision sustainedGlobal(RuleEngine re, Config c, Sample template, long startMs) {
        Decision last = Decision.NONE;
        for (int i = 0; i < 6; i++) {
            long now = startMs + i * 1000L;
            Sample s = sample(template.downBytesPerSec, template.upBytesPerSec, true);
            s.uidDataAvailable = template.uidDataAvailable;
            s.uidCoverageComplete = template.uidCoverageComplete;
            s.uidRates.putAll(template.uidRates);
            last = re.evaluate(c, StateMachine.State.SMART_STANDBY, timed(s, now), now).decision;
        }
        return last;
    }

    private static Decision sustained(RuleEngine e, Config c, State st, long startMs) {
        Decision last = Decision.NONE;
        for (int i = 0; i < 6; i++) {
            long now = startMs + i * 1000L;
            last = e.evaluate(c, st, timed(sample(25L * 1024 * 1024, 0, true), now), now).decision;
        }
        return last;
    }

    // ---------- v1.0.1 regression checks (P0/P1 fixes) ----------
    private static void v101Regressions() {
        // R1: smartEnabled=false + MANUAL_PERSISTENT must still produce a valid hook config.
        Config c = new Config();
        c.smartEnabled = false;
        c.app("com.example.dl").doubleWifi = true;
        c.app("com.example.dl").doubleData = true;
        c.clamp();
        HookConfig hc = new HookConfig();
        hc.enabled = true; // boostActive = AUTO_TEMP || MANUAL_PERSISTENT
        hc.lspEnabled = c.lspEnabled;
        hc.wifi = c.doubleWifiEnabled;
        hc.data = c.doubleDataEnabled;
        hc.wifiPackages = HookConfig.splitPackages(c.lspWifiPackages());
        hc.dataPackages = HookConfig.splitPackages(c.lspDataPackages());
        HookConfig parsed = HookConfig.parse(hc.toJson());
        ok(parsed.lspEnabled == c.lspEnabled, "R1 lspEnabled mirrors config");
        ok(parsed.enabled && parsed.wifi && parsed.data, "R1 manual boost independent of smartEnabled");

        // R2: AUTO_TEMP vs MANUAL_PERSISTENT exit behavior does not interfere.
        StateMachine sm = new StateMachine();
        ev(sm, Event.ENABLE_SMART);
        ev(sm, Event.TRIGGER);
        ev(sm, Event.USER_ACCEPT);
        ok(sm.getState() == State.AUTO_TEMP, "R2 entered AUTO_TEMP");
        ev(sm, Event.MANUAL_ON);
        ok(sm.getState() == State.MANUAL_PERSISTENT, "R2 manual overrides auto");
        ev(sm, Event.AUTO_TIMEOUT);
        ok(sm.getState() == State.MANUAL_PERSISTENT, "R2 auto timeout does not end manual");
        ev(sm, Event.SPEED_LOW);
        ok(sm.getState() == State.MANUAL_PERSISTENT, "R2 low speed does not end manual");
        ev(sm, Event.MANUAL_OFF);
        ok(sm.getState() == State.OFF || sm.getState() == State.SMART_STANDBY,
                "R2 manual off returns standby");

        // R3: empty category never falls back to all packages (A-E table).
        String json = "{\"enabled\":true,\"doubleWifiEnabled\":true,\"doubleDataEnabled\":true,"
                + "\"packages\":\"com.a,com.b,com.c,com.d\","
                + "\"wifiPackages\":\"com.a,com.c\","
                + "\"dataPackages\":\"com.b,com.c\"}";
        HookConfig h = HookConfig.parse(json);
        ok(h.wifiPackages.contains("com.a") && h.wifiPackages.contains("com.c")
                && !h.wifiPackages.contains("com.b") && !h.wifiPackages.contains("com.d"),
                "R3 A/B/C/D wifi category exact");
        ok(h.dataPackages.contains("com.b") && h.dataPackages.contains("com.c")
                && !h.dataPackages.contains("com.a") && !h.dataPackages.contains("com.d"),
                "R3 A/B/C/D data category exact");
        HookConfig empty = HookConfig.parse("{\"enabled\":true,\"doubleWifiEnabled\":true,"
                + "\"doubleDataEnabled\":true,\"packages\":\"com.a\",\"wifiPackages\":\"\","
                + "\"dataPackages\":\"\"}");
        ok(empty.wifiPackages.isEmpty() && empty.dataPackages.isEmpty(), "R3 E empty stays empty");
        HookConfig legacy = HookConfig.parse("{\"enabled\":true,\"packages\":\"com.a\"}");
        ok(legacy.wifiPackages.contains("com.a") && legacy.dataPackages.contains("com.a"),
                "R3 legacy config compatible");
        ok(!HookConfig.validPackage("*") && !HookConfig.validPackage("10086")
                && !HookConfig.validPackage("com.a;pm clear"), "R3 package sanitizer");

        // R4 + R5: GLOBAL mode uses global stats; limited UID data never degrades it.
        Config g = new Config();
        g.scope = Config.Scope.GLOBAL;
        g.smartEnabled = true;
        g.triggerMode = Config.TriggerMode.AUTO;
        RuleEngine re = new RuleEngine();
        Sample s = sample(25L * 1024 * 1024, 0, true);
        s.uidDataAvailable = false;
        s.uidCoverageComplete = false;
        ok(sustainedGlobal(re, g, s, 10_000L) == Decision.AUTO_ON,
                "R4/R5 global trigger without UID data");
        Sample s2 = sample(25L * 1024 * 1024, 0, true);
        s2.uidRates.put(10123, new long[]{1L * 1024 * 1024, 0L}); // configured UID slower than global
        s2.uidDataAvailable = true;
        ok(sustainedGlobal(new RuleEngine(), g, s2, 100_000L) == Decision.AUTO_ON,
                "R4 global dominated by global counter, not limited UID sum");

        // R7: Hook HIT count from multiple target processes is readable & merged.
        HookDiagnostics d = HookDiagnostics.parse("stage=LOAD;hookRegistered=2;hitCount=0");
        d.merge("stage=HIT;targetProcess=com.xiaomi.NetworkBoost:slad;hookRegistered=3;hitCount=7;"
                + "lastHitTime=123456;currentConfigVersion=v101;t=1");
        d.merge("stage=HOOK;targetProcess=system_server;hookRegistered=1;hitCount=2");
        ok(d.hooks == 3 && d.hits == 7 && d.lastHitTime == 123456L,
                "R7 HIT count aggregated across processes");
        ok("HIT".equals(d.stage) && d.loaded && "v101".equals(d.currentConfigVersion),
                "R7 stage/version distinct from LOAD/HOOK");
        ok("com.xiaomi.NetworkBoost:slad".equals(d.targetProcess), "R7 target process recorded");

        // R10: corrupt config / missing fields / nested objects fall back safely.
        Config bad = Config.fromJson("{not json at all");
        ok(bad.triggerBytesPerSec == 20L * 1024 * 1024, "R10 corrupt config defaults");
        Config partial = Config.fromJson("{\"triggerBytesPerSec\":123456}");
        ok(partial.sampleIntervalMs == 1000, "R10 missing fields default");
        HookConfig badHook = HookConfig.parse("{\"enabled\":true,\"full_config\":{\"a\":1,"
                + "\"b\":\"x,y\"},\"wifiPackages\":\"com.a\",\"dataPackages\":\"\"}");
        ok(badHook.enabled && badHook.wifiPackages.contains("com.a")
                && badHook.dataPackages.isEmpty(), "R10 nested object skipped safely");
    }
}
