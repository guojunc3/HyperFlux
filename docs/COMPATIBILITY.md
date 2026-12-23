# 兼容性与能力边界

## 目标设备与取证状态

- 目标：Redmi K90 Pro Max / HyperOS 中国版（实测指纹 `Redmi/polaris/polaris:16/.../OS4.0.8.0.XPMCNXM`）。
- 只读取证已确认：`cloud_double_wifi_uidlist_v2`、`cloud_sla_whitelist_v2` 存在；`linkturbo_is_slad_running` 与 `sys.multiroute.state` 可读取；存在 `wlan0` 与蜂窝接口；`net.mptcp.enabled` 状态可探测。
- 目标机未连 ADB，因此本版本**没有真机实测数据**；LSPosed 作用域、SLAD 包名接受度、云端覆盖周期、物理并发能力均待真机验证。

## 已实现的能力

- 完整普通 App 功能：配置、状态机、智能规则、通知、磁贴、应用管理、流量采样、诊断、自适应阈值与主动测速。
- 诚实的能力探测：LSP 信标（`LOAD/HOOK/HIT`，`sla=UNKNOWN`）、Root/SLA 指标、链路采样；无 Root/无 LSP 时给出明确未可用提示，不虚报 SLA 生效。
- 防御式 LSP 注入：仅显式包名、增量合并、按双 Wi-Fi/双数据分类、异常回退原生。
- 可选 Root 扩展：精确备份 Settings 白名单、对抗覆盖的显式 `apply`、精确 `restore`/`uninstall`、权限级流量采样。

## 明确的能力边界（不得误认为已完成）

1. **没有实现单 TCP 连接聚合**：未内置 MPTCP / Multipath QUIC 用户态代理，也未部署远端聚合节点；单连接下载不保证提速。
2. **资格开放 ≠ 物理并发**：即使 SLAD 接受目标包名，Qualcomm SLA 可能仅做多连接分流或链路切换；必须用双接口 `rx_bytes` 增量与真实下载 App 对比测速验证。
3. **NetworkStatsManager 限制**：高频 UID 级实时统计在部分 HyperOS 版本受权限/配额影响；应用按 `TrafficStats` + `NetworkStatsManager` + UID 统计可用性分级降级，并在诊断中标明采样来源与误差。
4. **不修改内核、基带、驱动或全局路由**：Root 扩展默认无 `ip rule`/`ip route` 写入、无常驻 Root 守护进程。
5. **后台限制**：前台服务 + 通知保活，受 Android Doze/厂商电池策略影响；在「设置 → 电池」中将应用设为无限制以保证监测连续性。

## 依赖版本

- 主 APK：`minSdkVersion 26`，`targetSdkVersion 34`，自带 LSPosed API 桩编译（运行时由 LSPosed 提供）。
- LSPosed：需支持 `xposedmodule` 元数据并可注入 `com.android.settings` 与 `com.xiaomi.NetworkBoost`；推荐最新稳定版。
- Root 扩展：Magisk / KernelSU，仅提供 `su` 与 `settings`/`cmd` 命令。
