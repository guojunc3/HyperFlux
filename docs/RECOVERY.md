# 故障恢复与卸载指南

## 1. 主 APK 卸载

1. 在主页关闭「智能监测」与「手动持续加速」，确认状态为 `OFF`（LSP 注入随 `enabled=false` 停止，白名单恢复原生值）。
2. 在 Android 设置中卸载 Smart NetworkBoost。
3. 在 LSPosed 模块列表中取消勾选/停用 Smart NetworkBoost，并强制停止 `com.android.settings` 与 `com.xiaomi.NetworkBoost`。
4. 配置损坏时：应用自动回退 `config_json_last_good`；仍异常可在系统设置中清除应用数据或点击「恢复默认」。

## 2. 可选 Root 扩展回滚

卸载模块**之前**执行：

```sh
su
/data/adb/modules/smartnetworkboost_root/files/bin/snb-root uninstall
```

`uninstall` 等价于 `restore` + 删除本扩展的 `config.ini` 与 `backup/`：按 `/data/adb/smartnetworkboost/backup/` 中的精确原值恢复所有曾写入的 Settings key（原本不存在的 key 执行 `settings delete`），删除 journal；不触碰其他模块或主 APK 文件。随后在 Magisk / KernelSU 中移除模块。

`post-fs-data.sh` 仅在存在 journal 时执行一次 `restore`，保证 Whitelist 修改不会隐式跨重启残留；`service.sh` 仅在 `enabled=1` 且 `boot_apply=1` 时执行一次 `apply`，无后台循环。

## 3. 常见故障处理

| 症状 | 处理 |
|---|---|
| 监测停止 / 通知不弹 | 检查通知权限、电池无限制、前台服务是否被系统杀死；重启应用 |
| LSP 显示 `stage=LOAD` 无 `hookRegistered` | 确认 LSPosed 作用域已勾选 `com.android.settings` 与 `com.xiaomi.NetworkBoost`、模块已启用并重启这两个进程 |
| `hookRegistered>0` 但 `hitCount=0` | 仅说明方法尚未被调用（`HOOK` ≠ `HIT`）；触发下载或开启手动加速后再观察，并核对 `targetProcess` 与 `currentConfigVersion` |
| 「正在监测」但服务已停止 | 属 v1.0.0 已知缺陷，v1.0.1 已修复：查看诊断中心「后台监测服务」与通知提示，点击恢复入口重新启动 |
| Root 写入后异常 | 执行 `snb-root restore` 恢复精确原值；不要手动删除 backup 目录 |
| 网络异常 / 断流 | 关闭磁贴与智能监测 → 状态 `OFF`；如装了 Root 扩展执行 `snb-root restore`；必要时重启设备 |
| 服务重启后策略丢失 | LSP 方案随配置实时读取，重启后自动恢复；Root 扩展需显式执行 `snb-root apply`（或设置 `boot_apply=1`） |

## 4. 安全边界

本方案不刷写系统分区、不改内核/基带/驱动、不停用或删除 NetworkBoost 组件、不修改全局路由。任何异常优先退回 `OFF` + `restore`，保证原生网络可用。
