# Changelog

All notable changes to this project will be documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.1] - 2026-12-23

### Changed
- **品牌更名**：项目正式更名为 **HyperFlux（流擎）**，全新安装身份（`io.github.hyperflux`、
  `hyperflux_root`、`/data/adb/hyperflux`、`hf-root` / `hf-traffic`、图标与界面/文档/测试全部统一），
  不兼容旧版且不迁移旧数据；未改动任何 HyperOS 原生 SLA / NetworkBoost 系统标识符。

### Fixed
- **P0-1 后台服务**：`MonitorService` 从 `dataSync` 切换为 `specialUse` FGS 并声明
  `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`，`BootReceiver` 校验启动来源与权限，系统终止后
  通知用户而非静默显示监测运行中；`targetSdkVersion` 保持 36。
- **P0-2 全局流量**：`TrafficMonitor` 在 GLOBAL / SELECTED_APPS / GLOBAL_EXCLUDE 下
  分离全局与 UID 统计，有限 UID 数据不再替代全局速率；处理计数器重置与负数差分；
  显式标注统计精度与覆盖不足。
- **P0-3 手动持续模式**：`StateManager.hookConfigJson()` 与 Root INI 生成改用
  `boostActive = AUTO_TEMP || MANUAL_PERSISTENT`，不再以 `smartEnabled` 作为门控；
  `AUTO_PENDING` 不提前改名单；MANUAL_PERSISTENT 退出仅由 `MANUAL_OFF` 触发。
- **P0-4 名单串扰**：`HookConfig` 将 `wifiPackages` / `dataPackages` 改为三态字段
  （缺失=兼容回退、存在且空=保持空、有内容=仅该类），继续过滤非法包名；`HookConfig`
  解析器可安全跳过嵌套 JSON 对象。
- **P1-1 Root 执行器**：`RootExecutor.submit()` 异步执行，stdout/stderr 独立守护线程读取，
  `waitFor(timeout)` 超时后 `destroy()` + `destroyForcibly()`；区分 `SU_MISSING` /
  `SU_DENIED` / `TIMEOUT` / `NONZERO`；`Capabilities.refreshAsync` 改为 `thenAccept`。
- **P1-2 Hook 诊断**：新增 `core/HookDiagnostics.java`，按目标进程写入独立信标，
  区分 `LOAD / HOOK / HIT / RESULT / ERROR`，跨进程聚合命中数、阶段优先级与
  `currentConfigVersion`，主程序可读取实时 HIT。
- **P1-3 SLA 状态**：`Capabilities.slaStatus()` 改用 `Settings.System.getInt()` 读取
  `linkturbo_is_slad_running`，区分权限失败/字段缺失/读取异常并保留 `UNKNOWN`；
  分开显示 Setting 值、SLAD 服务状态与 Hook 状态。

### Changed / Added
- **UI/UX 重设计**：MIUIX / HyperOS 风格自绘组件 + Android 12+ Material You 动态配色，
  零第三方 UI 依赖；六页（首页/智能加速/应用管理/网络与统计/诊断中心/设置），
  浅色/深色/跟随系统/动态配色四态主题，22 个矢量图标；详见 `docs/UI_DESIGN.md`。
- 新增 `core/StatusSnapshot.java`、`app/tests/RootExecutorTest.java`、
  `app/tests/test_apk.py` 源码契约检查与 10 项 P3 回归用例（总 59 + 9 + 61 项本地检查）。

### Known limitations
- 无真机 / 模拟器连接：六个页面与主题的**运行截图尚未采集**，HyperOS 真机视觉适配未完成。
- 真机验收 P2–P6 尚未执行；Android 15/16 服务启动行为仅通过清单静态校验与官方文档核对。
- 不实现单 TCP 连接聚合；资格开放 / Hook 命中 / SLA 运行不等于物理链路并发。

## [1.0.0] - 2026-12-23

### Added
- Main APK (`io.github.hyperflux`): configuration UI, smart monitoring,
  notification prompts, Quick Settings tile, per-app management, diagnostics,
  adaptive threshold recommendation and user-initiated speed test.
- Embedded LSPosed module: conservative, explicit-package-only whitelist injection
  for `com.android.settings` (`LinkTurboClient#getLinkTurboDefaultPn`) and
  `com.xiaomi.NetworkBoost` (`SLAAppLib`, `SlaManager`, `SLAToast`), separated by
  double Wi-Fi / double data categories, with native fallback on missing signatures.
- 6-state machine (`OFF`, `SMART_STANDBY`, `AUTO_PENDING`, `AUTO_TEMP`,
  `MANUAL_PERSISTENT`, `ERROR`) with full transition logging and rollback-safe restore.
- Optional Magisk / KernelSU root extension: exact-backup Settings whitelist writes,
  privileged traffic sampling, capability probes and `restore`/`uninstall`;
  no global routing changes and no always-on root daemon.
- Offline reproducible build toolchain setup and local test suites
  (39 core Java assertions, 30 APK checks, 17 root-extension checks).
- CI workflow, issue/PR templates and full documentation set under `docs/`.

### Known limitations
- Real-device (ADB) verification has not been performed; P2–P6 acceptance remains open.
- No single-TCP-connection aggregation (MPTCP / Multipath QUIC) is included.
- Qualifying an app for SLA / SLAD does not by itself prove physical multi-link concurrency.
