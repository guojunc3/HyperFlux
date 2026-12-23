package io.github.smartnetworkboost.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java state machine for Smart NetworkBoost.
 * No Android dependencies so it can be unit-tested on the JVM.
 *
 * Priority: MANUAL_PERSISTENT > AUTO_TEMP.
 * AUTO_TEMP always expires; MANUAL_PERSISTENT never ends on download-idle rules.
 * Persistence never promotes AUTO_TEMP / AUTO_PENDING to MANUAL_PERSISTENT.
 */
public final class StateMachine {

    public enum State {
        OFF,
        SMART_STANDBY,
        AUTO_PENDING,
        AUTO_TEMP,
        MANUAL_PERSISTENT,
        ERROR
    }

    public enum Event {
        INIT,
        ENABLE_SMART,
        DISABLE,
        TRIGGER,
        USER_ACCEPT,
        USER_REJECT,
        SPEED_LOW,
        SPEED_HIGH,
        AUTO_TIMEOUT,
        MANUAL_ON,
        MANUAL_OFF,
        ERROR_OCCURRED,
        RECOVER,
        RESTORE
    }

    public static final class Transition {
        public final State from;
        public final State to;
        public final String reason;
        public final String source;
        public final long timeMs;
        public final String actualSlaState;

        Transition(State from, State to, String reason, String source, long timeMs, String actualSlaState) {
            this.from = from;
            this.to = to;
            this.reason = reason;
            this.source = source;
            this.timeMs = timeMs;
            this.actualSlaState = actualSlaState;
        }

        @Override public String toString() {
            return timeMs + " " + from + "->" + to + " reason=" + reason
                    + " source=" + source + " sla=" + actualSlaState;
        }
    }

    public static final class Snapshot {
        public final State state;
        public final long activatedAtMs;
        public final long expiresAtMs;
        public final String reason;

        Snapshot(State state, long activatedAtMs, long expiresAtMs, String reason) {
            this.state = state;
            this.activatedAtMs = activatedAtMs;
            this.expiresAtMs = expiresAtMs;
            this.reason = reason;
        }
    }

    public interface Listener {
        void onTransition(Transition t);
    }

    private static final int MAX_HISTORY = 200;

    private State state = State.OFF;
    private long activatedAtMs = 0L;
    private long expiresAtMs = 0L;
    private String reason = "init";
    private String lastSlaState = "UNKNOWN";
    private final List<Transition> history = new ArrayList<>();
    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public State getState() {
        return state;
    }

    public long getActivatedAtMs() {
        return activatedAtMs;
    }

    public long getExpiresAtMs() {
        return expiresAtMs;
    }

    public String getReason() {
        return reason;
    }

    public String getLastSlaState() {
        return lastSlaState;
    }

    public boolean isBoostActive() {
        return state == State.AUTO_TEMP || state == State.MANUAL_PERSISTENT;
    }

    public List<Transition> getHistory() {
        return Collections.unmodifiableList(history);
    }

    public Snapshot snapshot() {
        return new Snapshot(state, activatedAtMs, expiresAtMs, reason);
    }

    /** Serialize only the fields required for safe restoration. */
    public String serialize() {
        return state.name() + "|" + activatedAtMs + "|" + expiresAtMs + "|" + safe(reason);
    }

    /** Never restores AUTO_TEMP as MANUAL_PERSISTENT. */
    public Transition restore(String serialized, long nowMs, String actualSlaState) {
        State target = State.SMART_STANDBY;
        long activated = 0L;
        long expires = 0L;
        String why = "restore:default";
        if (serialized != null && !serialized.trim().isEmpty()) {
            String[] p = serialized.split("\\|", 4);
            try {
                State saved = State.valueOf(p[0].trim());
                activated = p.length > 1 ? Long.parseLong(p[1].trim()) : nowMs;
                expires = p.length > 2 ? Long.parseLong(p[2].trim()) : 0L;
                String savedReason = p.length > 3 ? p[3] : "restored";
                switch (saved) {
                    case OFF:
                        target = State.OFF;
                        why = "restore:off";
                        break;
                    case MANUAL_PERSISTENT:
                        // Only an explicit manual activation is persisted as manual.
                        target = State.MANUAL_PERSISTENT;
                        why = "restore:manual(" + savedReason + ")";
                        break;
                    case AUTO_TEMP:
                        if (expires > nowMs) {
                            target = State.AUTO_TEMP;
                            why = "restore:auto_temp(" + savedReason + ")";
                        } else {
                            target = State.SMART_STANDBY;
                            why = "restore:auto_temp_expired";
                            expires = 0L;
                        }
                        break;
                    case AUTO_PENDING:
                        // A stale prompt must never survive a restart.
                        target = State.SMART_STANDBY;
                        why = "restore:pending_dropped";
                        break;
                    case ERROR:
                        target = State.SMART_STANDBY;
                        why = "restore:error_recovered";
                        break;
                    default:
                        target = State.SMART_STANDBY;
                        why = "restore:standby";
                }
            } catch (Exception e) {
                target = State.SMART_STANDBY;
                why = "restore:corrupt_fallback";
                activated = nowMs;
                expires = 0L;
            }
        }
        return apply(target, why, "restore", nowMs, actualSlaState, activated, expires);
    }

    /**
     * @param minDurationMs minimum AUTO_TEMP runtime before low speed may end it
     * @param maxDurationMs hard cap for AUTO_TEMP from activation
     */
    public Transition onEvent(Event event, long nowMs, String detail, String source,
                              String actualSlaState, long minDurationMs, long maxDurationMs) {
        detail = detail == null ? "" : detail;
        source = source == null ? "unknown" : source;
        switch (event) {
            case INIT:
                return apply(state == State.OFF ? State.OFF : State.SMART_STANDBY,
                        "init", source, nowMs, actualSlaState, nowMs, 0L);
            case ENABLE_SMART:
                if (state == State.OFF || state == State.ERROR) {
                    return apply(State.SMART_STANDBY, "smart_enabled", source, nowMs, actualSlaState, nowMs, 0L);
                }
                return noChange(nowMs, source, actualSlaState, "smart_enabled_ignored");
            case DISABLE:
                return apply(State.OFF, "smart_disabled", source, nowMs, actualSlaState, nowMs, 0L);
            case TRIGGER:
                if (state == State.SMART_STANDBY) {
                    return apply(State.AUTO_PENDING, detail.isEmpty() ? "threshold_met" : detail,
                            source, nowMs, actualSlaState, nowMs, 0L);
                }
                return noChange(nowMs, source, actualSlaState, "trigger_ignored_in_" + state);
            case USER_ACCEPT:
                if (state == State.AUTO_PENDING || state == State.SMART_STANDBY) {
                    long exp = nowMs + Math.max(0L, maxDurationMs);
                    return apply(State.AUTO_TEMP, "user_accepted", source, nowMs, actualSlaState, nowMs, exp);
                }
                return noChange(nowMs, source, actualSlaState, "accept_ignored_in_" + state);
            case USER_REJECT:
                if (state == State.AUTO_PENDING) {
                    return apply(State.SMART_STANDBY, "user_rejected_cooldown", source, nowMs, actualSlaState, nowMs, 0L);
                }
                return noChange(nowMs, source, actualSlaState, "reject_ignored_in_" + state);
            case MANUAL_ON:
                // MANUAL_PERSISTENT overrides AUTO_TEMP; no expiry.
                return apply(State.MANUAL_PERSISTENT, "manual_on", source, nowMs, actualSlaState, nowMs, 0L);
            case MANUAL_OFF:
                if (state == State.MANUAL_PERSISTENT) {
                    State next = detail.contains("smart") ? State.SMART_STANDBY : State.OFF;
                    return apply(next, "manual_off", source, nowMs, actualSlaState, nowMs, 0L);
                }
                return noChange(nowMs, source, actualSlaState, "manual_off_ignored");
            case SPEED_LOW:
                if (state == State.AUTO_TEMP) {
                    if (nowMs - activatedAtMs < minDurationMs) {
                        return noChange(nowMs, source, actualSlaState, "min_duration_not_reached");
                    }
                    return apply(State.SMART_STANDBY, "download_idle", source, nowMs, actualSlaState, nowMs, 0L);
                }
                // MANUAL_PERSISTENT deliberately ignores low speed.
                return noChange(nowMs, source, actualSlaState, "speed_low_no_auto");
            case SPEED_HIGH:
                return noChange(nowMs, source, actualSlaState, "speed_high_observed");
            case AUTO_TIMEOUT:
                if (state == State.AUTO_TEMP) {
                    return apply(State.SMART_STANDBY, "auto_max_duration", source, nowMs, actualSlaState, nowMs, 0L);
                }
                return noChange(nowMs, source, actualSlaState, "timeout_ignored");
            case ERROR_OCCURRED:
                return apply(State.ERROR, detail.isEmpty() ? "capability_error" : detail,
                        source, nowMs, actualSlaState, nowMs, 0L);
            case RECOVER:
                if (state == State.ERROR) {
                    return apply(State.SMART_STANDBY, "recovered", source, nowMs, actualSlaState, nowMs, 0L);
                }
                return noChange(nowMs, source, actualSlaState, "recover_ignored");
            case RESTORE:
                return restore(detail, nowMs, actualSlaState);
            default:
                return noChange(nowMs, source, actualSlaState, "unknown_event");
        }
    }

    /** Check the hard AUTO_TEMP expiry against wall clock. */
    public Transition checkExpiry(long nowMs, String actualSlaState) {
        if (state == State.AUTO_TEMP && expiresAtMs > 0 && nowMs >= expiresAtMs) {
            return apply(State.SMART_STANDBY, "auto_max_duration", "clock", nowMs, actualSlaState, nowMs, 0L);
        }
        return null;
    }

    private Transition apply(State next, String why, String source, long nowMs,
                             String sla, long activated, long expires) {
        Transition t = new Transition(state, next, why, source, nowMs, sla);
        state = next;
        reason = why;
        activatedAtMs = activated;
        expiresAtMs = expires;
        lastSlaState = sla == null ? "UNKNOWN" : sla;
        history.add(t);
        if (history.size() > MAX_HISTORY) history.remove(0);
        if (listener != null) listener.onTransition(t);
        return t;
    }

    private Transition noChange(long nowMs, String source, String sla, String why) {
        lastSlaState = sla == null ? "UNKNOWN" : sla;
        return new Transition(state, state, why, source, nowMs, lastSlaState);
    }

    private static String safe(String s) {
        return s == null ? "" : s.replace("|", ";").replace("\n", " ").replace("\r", " ");
    }
}
