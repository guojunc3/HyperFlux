# 测试证据与分阶段验收

## 已完成的本地验证（无真机 / ADB）

运行 `bash build.sh`：

| 测试 | 结果 |
|---|---|
| `app/tests/CoreTest.java`（纯 Java 39 项） | `CORE_TEST_OK checks=39` |
| `app/tests/test_apk.py`（构建/签名/清单/DEX/资源 30 项） | `APK_TEST_OK checks=30 size=66069` |
| `root-extension/tests/test_root_ext.py`（模拟 Android shell 17 项） | `ROOT_EXT_TEST_OK checks=17` |
| `sh -n` 全部 Root 扩展脚本 | 通过 |
| `apksigner verify` | v2 / v3 签名通过 |

核心测试覆盖：配置默认值/边界钳制/JSON 往返/INI 与 LSP 白名单生成；状态机 6 态迁移、优先级、最短/最长加速时间、恢复不误升级；规则引擎持续触发、冷却、低速结束与多 App 并发保护、静默时段/低电量/流量警告、三种触发模式。

## 真机验收清单（尚未执行）

| 阶段 | 验收项 | 证据要求 |
|---|---|---|
| P0 | APK 安装、界面、配置保存、磁贴 | 截图 + 配置持久化日志 |
| P1 | `TrafficStats`/`NetworkStatsManager` 精度与 UID 可用性、规则触发 | 采样日志 + 通知触发时间 |
| P2 | LSPosed 加载与 Hook 命中 | `Settings.Global.smartnetworkboost_hook_state`：`stage=hooks`、`hooks>0`、`hits>0` |
| P3 | 原生 SLA 接受目标 UID / 包名 | `sla_hit:*:merged` + SLAD 日志/服务状态 |
| P4 | 真实物理链路同时传输 | `wlan0`/`wlan1`/`rmnet_data*` 的 `rx_bytes` 同时增长 |
| P5 | 真实下载 App 提速 | 单链路 vs 开启后多连接/单连接下载速度对比 |
| P6 | 自动结束、手动持续、故障恢复 | 状态迁移日志 + `snb-root restore`/重启验证 |

注意：`nb-multilink` 只能证明其自身连接的行为，不能代替真实下载 App 测试；`probe`/`sla`/`traffic` 输出仅为采样与指示指标，不构成物理并发证明。
