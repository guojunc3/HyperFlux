# Smart NetworkBoost 用户手册

## 1. 安装

1. 安装 `dist/SmartNetworkBoost.apk`（无需 Root 即可安装与使用界面、监测、规则引擎、通知、磁贴）。
2. 首次打开：应用默认处于 `OFF`，不会改动任何系统设置或白名单。
3. 授予通知权限（“检测到持续高速下载”提醒需要通知权限；Android 13+ 运行时请求）。
4. 长按控制中心空白处，把「Smart NetworkBoost」磁贴拖入控制中心。

可选 LSPosed：见 [LSPOSED.md](LSPOSED.md)。可选 Root 扩展：见 [../root-extension/README.md](../root-extension/README.md)。

## 2. 页面功能

| 页面 | 功能 |
|---|---|
| 主页 | 实时下/上行速度、总流量、当前状态、状态机最近迁移、快捷开关（智能监测、LSP 注入、原生 SLA、双 Wi-Fi、双数据、Root 扩展、通知） |
| 设置 | 触发模式（询问/自动/只提醒/关闭）、阈值、持续时间、结束规则、最短/最长加速时间、冷却、流量方向、监测范围、网络类型、独立阈值、低电量/流量警告/静默时段、测速地址、恢复默认、导出/导入配置 |
| 应用管理 | 列出已安装第三方 App；逐项设置允许触发、排除监测、双 Wi-Fi、双数据、独立阈值、独立结束规则、前台优先级、强制手动加速 |
| 诊断 | 显示 LSP 信标（`stage/hooks/hits/sla=UNKNOWN`）、Hook 日志、Root/SLA/网络能力指标、链路吞吐、日志导出 |
| 自适应阈值 | 用户主动发起测速（提示流量消耗），近 7 天速度分布与推荐阈值，推荐需用户确认后应用 |

## 3. 典型使用流程

1. 在「应用管理」中为目标下载 App 勾选「双 Wi-Fi」与/或「双数据」，并启用 LSPosed 模块作用域。
2. 在主页开启「智能监测」→ 状态变为 `SMART_STANDBY`，此时仍不注入任何白名单。
3. 开始高速下载（默认 20 MB/s 持续 5 秒）→ 状态 `AUTO_PENDING`，通知询问「检测到持续高速下载，是否开启多链路加速？」
   - 点「开启加速」→ `AUTO_TEMP`，白名单注入生效，最长 120 分钟；低速（默认 1 MB/s 持续 10 秒且已满 30 秒最短加速时间）自动结束并撤回注入 → `SMART_STANDBY`。
   - 点「暂不开启」→ 进入 5 分钟冷却，不注入。
4. 磁贴：点击关闭态 → `MANUAL_PERSISTENT`（持续加速，不受低速判定影响，必须手动关闭）；再次点击 → 回到 `SMART_STANDBY`（智能监测开启时）或 `OFF`；长按 → 打开设置。
5. 优先级：`MANUAL_PERSISTENT` > `AUTO_TEMP`；`AUTO_TEMP` 超时绝不恢复成 `MANUAL_PERSISTENT`。

## 4. 状态说明

| 状态 | 含义 |
|---|---|
| `OFF` | 智能监测关闭，不干预 |
| `SMART_STANDBY` | 监测中，未触发，未注入白名单 |
| `AUTO_PENDING` | 达到阈值，等待用户决定 |
| `AUTO_TEMP` | 临时加速中，可自动结束 |
| `MANUAL_PERSISTENT` | 手动持续加速，需手动关闭 |
| `ERROR` | 能力异常，进入安全态（不改动系统网络） |

## 5. 重要提醒

- 「资格开放」「Hook 命中」「SLA 服务运行」都不等于两条物理链路同时传输。请在「诊断」导出日志，并结合 `/sys/class/net/wlan0`、`wlan1`、`rmnet_data*` 的 `rx_bytes` 增量与真实下载 App 的测速对比确认。
- 更多限制见 [COMPATIBILITY.md](COMPATIBILITY.md) 与 [TESTING.md](TESTING.md)。
