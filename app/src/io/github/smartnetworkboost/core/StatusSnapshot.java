package io.github.smartnetworkboost.core;

import io.github.smartnetworkboost.core.StateMachine.State;
import io.github.smartnetworkboost.util.Capabilities.HookInfo;

/**
 * Read-only view model assembled from the real state manager, capability probes and
 * the latest traffic sample. The UI renders this snapshot and never keeps its own
 * copy of boost/monitor state.
 */
public final class StatusSnapshot {
    public State state = State.OFF;
    public String stateLabel = "已关闭";
    public boolean boostActive;
    public boolean smartEnabled;
    public boolean monitorRunning;
    public String monitorOrigin = "";
    public String monitorDegradedReason = "";
    public long monitorStartedAtMs;
    public long activatedAtMs;
    public long lastTransitionMs;
    public String lastReason = "";
    public String lastSource = "";
    public String lastSlaAtTransition = "";
    public String transitionLog = "";

    public String slaStatus = "UNKNOWN";
    public String slaSettingRead = "";
    public String sladService = "";
    public String propValue = "";
    public boolean hasRoot;
    public boolean rootExtensionInstalled;
    public String rootProbe = "";
    public float hookLoadProgress = 0f;
    public HookInfo hook = new HookInfo();

    public long downBytesPerSec;
    public long upBytesPerSec;
    public long totalRxBytes;
    public long totalTxBytes;
    public boolean globalDataAvailable;
    public boolean uidDataAvailable;
    public boolean uidCoverageComplete;
    public boolean globalExcludeAccurate;
    public long counterResetCount;
    public String precisionNote = "";
    public boolean wifiAvailable;
    public boolean mobileAvailable;
    public boolean onWifi;
    public boolean onMobile;
    public int batteryPercent = -1;
    public boolean charging;
    public String networkSummary = "";
    public String interfaceSummary = "";
    public String hookConfig = "";
    public String rootIni = "";
    public String configVersion = "1.0.1";

    public String policySummary() {
        StringBuilder sb = new StringBuilder();
        if (boostActive) {
            if (state == State.MANUAL_PERSISTENT) sb.append("手动持续加速");
            else sb.append("自动临时加速");
        } else if (state == State.AUTO_PENDING) {
            sb.append("等待用户确认");
        } else {
            sb.append("未启用加速策略");
        }
        return sb.toString();
    }

    public String capabilitySummary() {
        if (hook.stage == null || "UNKNOWN".equals(hook.stage)) {
            return "LSPosed 未加载";
        }
        return "LSPosed " + hook.stage + (hook.hookRegistered ? " · 已注册" : "")
                + (hook.hits > 0 ? " · 命中 " + hook.hits : "");
    }
}
