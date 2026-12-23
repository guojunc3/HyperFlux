# LSPosed 配置与 Hook 目标说明

## 1. 启用步骤

1. 安装 `SmartNetworkBoost.apk` 后在 LSPosed 中启用「Smart NetworkBoost」模块。
2. 作用域勾选：
   - `com.android.settings`（System UI / 设置中的 LinkTurbo 名单入口）
   - `com.xiaomi.NetworkBoost`（SLA / SLAD 服务进程）
3. 强制停止以上两个进程并重启（或重启设备），让 LSPosed 注入生效。
4. 在应用「诊断」页查看 Hook 信标（v1.0.1 每目标进程独立键 `smartnetworkboost_hook_state_<proc>`）：`stage=HOOK` 且 `hookRegistered>0` 表示模块已加载并挂钩；`stage=HIT` 且 `hitCount>0` 表示业务方法实际被调用；另有 `targetProcess`、`targetClass`、`targetMethod`、`lastHitTime`、`lastError`、`currentConfigVersion`。`LOAD` ≠ `HOOK` ≠ `HIT` ≠ SLA 已接受。应用内绝不显示“SLA 已生效”或“双链路并发已开启”。

## 2. 已验证调用链（HyperOS 3.0 / 3.1 静态取证；OS4 按同族推断）

- `/system_ext/framework/NetworkBoost.jar` → `com.xiaomi.NetworkBoost`（`SLAAppLib`、`SLAService`、`SLAToast`、`SLSAppLib`、`IAIDLSLAService`），运行在 `com.xiaomi.NetworkBoost` 进程（`NetworkBoostService` 注册 `xiaomi.SLAService`），**不是 system_server**。
- `/system_ext/framework/com.xiaomi.slalib.jar` → `com.xiaomi.slalib`（`SlaManager`、`SLAApp`）。
- `com.android.settings.wifi.linkturbo.LinkTurboClient#getLinkTurboDefaultPn()` 反射调用 `SlaManager.getLinkTurboDefaultPn()` → AIDL → `SLAService.getLinkTurboDefaultPn()` → `SLAAppLib.getLinkTurboDefaultPn()`，返回 `mSLAAppDefaultPN ∪ mSLSGameAppPN` 包名列表（来自 `cloud_sla_whitelist` / `cloud_sls_whitelist`）。
- `SLAAppLib` 监听 `Settings.System`: `cloud_sla_whitelist`、`cloud_sls_whitelist`、`cloud_double_wifi_uidlist`、`link_turbo_mode`；`Settings.Global`: `dual_data_concurrent_mode_white_list_pkg_name`、`dual_data_concurrent_limited_white_list_pkg_name`。目标 OS4.0.8.0.XPMCNXM 还实测存在 `cloud_double_wifi_uidlist_v2`、`cloud_sla_whitelist_v2`。
- `setUidWhiteListToSlad()` 从 `getLinkTurboWhiteList()` + 下载服务 UID 生成逗号分隔**数字 UID** → `SLAService.setSLAUidList(String)` → `vendor.qti.sla.service.ISlaAIDLService`/HIDL → `/vendor/bin/slad`。
- `setDoubleWifiUidToSlad()` / `setDoubleDataUidToSlad()` 尽管 key 名为 uidlist，传入的是逗号分隔**包名**，经 `generateFinalWhiteList(List)` → `SLAService.setDWUidList` / `setDDUidList` → HAL。

## 3. 本模块的实际 Hook 点

| 进程 | 类 / 方法 | 注入策略 |
|---|---|---|
| `com.android.settings` | `LinkTurboClient#getLinkTurboDefaultPn()` | 仅在 `enabled` 且 boost 激活时，把已配置包名并入原生返回值；保留原条目 |
| `com.xiaomi.NetworkBoost` | `SLAAppLib` / `SlaManager` / `SLAToast` 的 `generateFinalWhiteList`、`getSLAAppList`、`getLinkTurboDefaultPn`、`getLinkTurboWhiteList`、`sendMsgSetSLAAppList`、`setDoubleWifiUidToSlad`、`setDoubleDataUidToSlad` | 方法名区分双 Wi-Fi / 双数据 / 通用名单；只注入对应分类的合法包名（必须含 `.`，禁用 `*` 与纯数字 UID）；签名缺失时跳过 |

配置通过 `content://io.github.smartnetworkboost/config` 提供，字段 `enabled` 仅在 `lspEnabled && nativeSlaEnabled && (AUTO_TEMP || MANUAL_PERSISTENT)` 时为 true（v1.0.1 起不再以 `smartEnabled` 为门控，手动持续模式独立于智能监测）；因此待机期间不注入任何条目，下载结束后自动恢复原生名单。`wifiPackages` / `dataPackages` 为三态字段：缺失=旧配置兼容回退 `packages`，存在且空=保持空，存在且有值=仅对应分类。

## 4. 安全不变量

- 从不返回“全部应用”、从不打开系统 UID、从不把数字 UID 塞进包名列表。
- 从不伪造 `isSladRunning` / `linkturbo_is_slad_running` 返回值。
- 不在 Hook 中调用 `setLinkTurboEnable(true)` 或 `startSlad()`。
- 配置读取失败或异常时返回原生结果，Settings / SLA 进程不会因本模块崩溃。

## 5. 尚未验证项

HyperOS 4.0.8.0.XPMCNXM 的实际 smali 类签名、SLAD 是否接受第三方包名、云端配置覆盖周期、以及是否形成物理并发，均需在真机通过 LSPosed 日志与流量采样验证（见 [TESTING.md](TESTING.md) 同目录）。
