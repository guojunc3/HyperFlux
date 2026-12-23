# Smart NetworkBoost Root Extension（可选）

这是 Smart NetworkBoost 主 APK 的**可选 Root 扩展**（Magisk / KernelSU 模块），不是必需组件。默认配置全部关闭；**不修改全局路由**（无 `ip rule` / `ip route` 写入），**不启动常驻 Root 看护进程**。

## 功能范围

- 只做 Settings 白名单增量合并：发现设备上真实存在的双 Wi‑Fi / 双数据 / SLA 白名单 key，首次写入前按 key 备份精确原值到 `/data/adb/smartnetworkboost/backup/`，合并配置包（保留原有条目），记录写入日志 `/data/adb/smartnetworkboost/journal.txt`。
- 不重复写入 HyperCeiler / MultiRoute 的 key，绝不触碰 `global/multiroute_module_state`。
- 精确回滚（`restore` / `uninstall`）、权限级流量采样（`traffic`）、Capability / SLA 指标探测（`probe`、`sla`）。
- 与主 APK 共用 `/data/adb/smartnetworkboost/config.ini`，支持 `[global]`、`[double_wifi]`、`[double_data]`、`[sla]`、`[traffic]`、`[native]` 段落。

## 安装与卸载

1. 通过 Magisk / KernelSU 安装 `smartnetworkboost-root.zip`（安装时不会覆盖已有 `config.ini`）。
2. 编辑 `/data/adb/smartnetworkboost/config.ini`，将 `[global] enabled=1` 及所需分类的 `enabled=1`、`packages=包名` 填好。
3. 手动应用：

   ```sh
   su
   /data/adb/modules/smartnetworkboost_root/files/bin/snb-root apply
   /data/adb/modules/smartnetworkboost_root/files/bin/snb-root status
   ```

   模块 id 为 `smartnetworkboost_root`，对应安装路径 `/data/adb/modules/smartnetworkboost_root/files/bin/snb-root`。
4. 卸载模块**之前**先执行：

   ```sh
   su
   /data/adb/modules/smartnetworkboost_root/files/bin/snb-root uninstall
   ```

   `uninstall` 会按备份恢复精确原值、删除 journal，并仅删除本扩展自己的 `config.ini` 与 `backup/`，不触碰其他模块或主 APK 的文件；随后在 Magisk / KernelSU 中移除模块。

## 命令

| 命令 | 作用 |
|---|---|
| `apply` | 发现真实 key、首次写入前备份原值、只增量合并配置包、写 journal；再次执行可对抗云端覆盖（无看护进程） |
| `restore` | 按备份恢复精确原值（原本不存在的 key 执行 `settings delete`），删除 journal |
| `status` | 只读显示应用/备份状态 |
| `probe` | 输出机器可读 `key=value`：`root_uid`、`sys.multiroute.state`、`global/multiroute_module_state`、`linkturbo_is_slad_running`、`net.mptcp.enabled`、`ro.build.fingerprint`、`sla_service_present`、`sla_services`、`interfaces` |
| `traffic [秒数] [次数]` | 采样 `/sys/class/net/<iface>/statistics/{rx,tx}_bytes`（wlan0/wlan1/rmnet_data*/tun0）与 `/proc/uid_stat/<uid>/{tcp_rcv,tcp_snd}` 或 `dumpsys netstats`，每行带 `timestamp` 与 `source=...`；支持 `traffic 2 5` 重复采样并输出增量 |
| `sla` | 基于属性、服务列表与相关 settings 报告 `isSladRunning` 等价指标；明确不宣称物理并发 |
| `uninstall` | `restore` + 删除本扩展 config/backup |
| `help` | 帮助 |

## 开机行为

- `post-fs-data.sh`：仅在存在 journal（即此前执行过 `apply`）时执行一次 `restore`，保证 Whitelist 修改不会隐式跨重启残留；不启动任何守护进程。
- `service.sh`：仅当 `[global] enabled=1` **且** `boot_apply=1` 时执行一次 `apply`；无 `sleep`、无后台循环、无路由改动。
- `[native] reload_mode=observer`（默认）依赖系统 ContentObserver；仅显式设为 `restart` 时才会 `am force-stop` NetworkBoost/SLA 包。

## 本地构建与测试（Linux 主机）

```sh
bash build.sh
```

`build.sh` 会对所有脚本执行 `sh -n`，运行 `tests/test_root_ext.py`（模拟 Android `settings`/`cmd`/`getprop`/`service`/`sysctl`/`dumpsys` 与 sysfs/proc 的假 shell 环境，覆盖首次合并、云端覆盖后显式 re-apply、精确 restore、uninstall、全局关闭 no-op、流量缺失文件解析、probe、sla、开机脚本和 `reload_mode=restart`），随后打包 `smartnetworkboost-root.zip`。

## 真实性说明

本工作环境**没有目标真机 / ADB 连接**，因此未进行真机验证。HyperOS 各版本白名单 key 名称、格式与 SLA 实际调度行为需在设备上通过 `probe` / `status` 核对；`traffic` 与 `sla` 输出仅是采样与指示指标，不构成单 TCP 连接聚合或双链路物理并发的证明。
