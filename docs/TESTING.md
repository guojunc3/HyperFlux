# 测试证据与分阶段验收（v1.0.1）

## 0. 验收状态区分（不得混为一谈）

| 类别 | 状态 |
|---|---|
| 已完成代码修改 | v1.0.1 P0 四项 + P1 三项 + UI 六页重设计 |
| 已完成自动化测试 | 是（见下表，全部本地通过） |
| 已完成模拟器测试 | **否**（本环境无 emulator 二进制与 AVD） |
| 已完成 K90PM 真机测试 | **否**（`adb devices -l` 为空） |
| 尚未验证 | 六个页面真实运行截图、浅色/深色/动态配色视觉、Android 15/16 真机 FGS 启动、LSPosed/SLA 实际命中、物理链路并发、P2–P6 全部真机项 |

## 1. 已完成的本地自动化验证

运行 `bash build.sh`（产物 `dist/SmartNetworkBoost.apk`、`dist/smartnetworkboost-root.zip`）：

| 测试 | 结果 |
|---|---|
| `app/tests/CoreTest.java`（纯 Java 59 项，含 10 项 v1.0.1 回归） | `CORE_TEST_OK checks=59` |
| `app/tests/RootExecutorTest.java`（9 项：su 缺失/拒绝/非零/超时非阻塞/大输出） | `ROOT_EXECUTOR_TEST_OK checks=9` |
| `app/tests/test_apk.py`（构建/签名/清单/DEX/资源/源码契约 61 项） | `APK_TEST_OK checks=61 size=100341` |
| `root-extension/tests/test_root_ext.py`（模拟 Android shell 17 项） | `ALL LOCAL TESTS PASSED` |
| `sh -n` 全部 Root 扩展脚本 | 通过 |
| `apksigner verify` | v2 / v3 签名通过 |

### P3 新增回归用例对照

| # | 用例 | 断言位置 | 结果 |
|---|---|---|---|
| 1 | `smartEnabled=false` + `MANUAL_PERSISTENT` 仍生成有效 Hook 配置 | `CoreTest.v101Regressions` R1 | PASS |
| 2 | `AUTO_TEMP` 与 `MANUAL_PERSISTENT` 退出不串扰 | R2 | PASS |
| 3 | 空分类列表不回退到全部 App（A–E 表 + 旧配置兼容 + 包名过滤） | R3 | PASS |
| 4 | GLOBAL 模式不会因有限 UID 数据退化 | R4 | PASS |
| 5 | 未配置后台 App 在全局模式下触发规则 | R5 | PASS |
| 6 | Root 命令超时不阻塞调用线程 | `RootExecutorTest` | PASS |
| 7 | Hook HIT 计数可跨进程合并并被主程序读取 | `CoreTest` R7 + `HookDiagnostics` 契约 | PASS（纯 Java） |
| 8 | SLA 状态从 `Settings.System.getInt()` 读取 | `test_apk.py::test_source_contracts` | PASS（源码契约；真机一致性待验） |
| 9 | Android 15/16 服务启动限制 | 清单静态检查：`specialUse` + subtype + 无 `dataSync`，`targetSdkVersion=36` | PASS（静态；真机行为待验） |
| 10 | 配置损坏/字段缺失安全回退 | `CoreTest` R10 | PASS |

### UI 静态契约检查

`test_source_contracts()` 验证：6 个页面方法存在、6 个主题资源文件存在、6 个矢量导航图标存在、使用 `createConfigurationContext` 且无第三方 UI 库。**这不是视觉/运行时验证**；截图清单与采集命令见 [UI_DESIGN.md](UI_DESIGN.md#5-截图验收状态诚实声明)。

## 2. 七项缺陷修复前后对照

| 缺陷 | 修复前 | v1.0.1 修复后 | 文件 |
|---|---|---|---|
| P0-1 后台服务 | `dataSync` FGS，无 `onTimeout`，`targetSdk 36` 启动受限 | `specialUse` FGS + subtype + BootReceiver 来源/权限校验 + 停止后 UI 同步 + 受限提示 | `AndroidManifest.xml`、`MonitorService.java`、`BootReceiver.java` |
| P0-2 全局流量 | 有限 UID 有数据即切换 UID 求和，漏检未配置 App | GLOBAL/SELECTED_APPS/GLOBAL_EXCLUDE 分离，全局速率主导；精度说明与计数器重置处理 | `TrafficMonitor.java`、`RuleEngine.java` |
| P0-3 手动门控 | `hookConfigJson()` 与 Root INI 以 `smartEnabled` 为前提 | `boostActive = AUTO_TEMP \|\| MANUAL_PERSISTENT`，独立退出 | `StateManager.java`、`Config.java` |
| P0-4 名单串扰 | 空分类回退到全部 packages | 三态字段：缺失=兼容、空=空、有值=仅对应分类 | `HookConfig.java`、`ModuleHook.java` |
| P1-1 Root 执行 | 先读流再 `waitFor` 可能永久阻塞 | 异步双流读取 + 真超时终止 + 错误类型区分 | `RootExecutor.java`、`Capabilities.java` |
| P1-2 Hook 诊断 | 命中计数仅写内存/另一日志，主程序读 `hits=0` | 每进程独立信标、`LOAD/HOOK/HIT/RESULT/ERROR`、跨进程聚合 | `ModuleHook.java`、`HookDiagnostics.java`、`Capabilities.java` |
| P1-3 SLA 读取 | `SystemProperties.get()` 与原生实现不符 | `Settings.System.getInt()`，区分失败原因并保留 `UNKNOWN` | `Capabilities.java` |

## 3. 真机验收清单（尚未执行）

| 阶段 | 验收项 | 证据要求 |
|---|---|---|
| P0 | APK 安装、界面、六页与三主题截图、配置保存、磁贴 | 截图 + 配置持久化日志 |
| P1 | `TrafficStats`/`NetworkStatsManager` 精度与 UID 可用性、规则触发 | 采样日志 + 通知触发时间 |
| P2 | LSPosed 加载与 Hook 命中 | `Settings.Global.smartnetworkboost_hook_state*`：`stage=HIT`、`hookRegistered>0`、`hitCount>0` |
| P3 | 原生 SLA 接受目标 UID / 包名；`Settings.System` SLA 值与 `SlaManager.isSladRunning()` 一致性 | `sla_hit:*:merged` + SLAD 日志/服务状态 |
| P4 | 真实物理链路同时传输 | `wlan0`/`wlan1`/`rmnet_data*` 的 `rx_bytes` 同时增长 |
| P5 | 真实下载 App 提速 | 单链路 vs 开启后多连接/单连接下载速度对比 |
| P6 | 自动结束、手动持续、故障恢复 | 状态迁移日志 + `snb-root restore`/重启验证 |

注意：`nb-multilink` 只能证明其自身连接的行为，不能代替真实下载 App 测试；`probe`/`sla`/`traffic` 输出仅为采样与指示指标，不构成物理并发证明。
