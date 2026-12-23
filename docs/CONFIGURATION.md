# 自定义配置说明

## 1. 主 APK 配置（SharedPreferences JSON）

所有参数可配置，无硬编码业务阈值；默认值与允许范围：

| 参数 | 默认 | 范围 |
|---|---|---|
| `triggerBytesPerSec` | 20 MB/s | 1–200 MB/s |
| `triggerDurationSec` | 5 s | 1–60 s |
| `endBytesPerSec` | 1 MB/s | 0–20 MB/s |
| `endDurationSec` | 10 s | 3–60 s |
| `minBoostSec` | 30 s | 0–300 s |
| `maxTempBoostMin` | 120 min | 5–240 min |
| `cooldownMin` | 5 min | 1–60 min |
| `sampleIntervalMs` | 1000 ms | 500–5000 ms |
| `lowBatteryPercent` | 20% | 5–50% |
| `mobileDataWarningBytes` | 200 MB | 1–5000 MB |

枚举：`triggerMode`（`ASK`/`AUTO`/`NOTIFY_ONLY`/`DISABLED`）、`direction`（`DOWNLOAD`/`UPLOAD`/`BOTH`）、`scope`（`GLOBAL`/`GLOBAL_EXCLUDE`/`SELECTED_APPS`/`FOREGROUND_ONLY`/`FOREGROUND_AND_BACKGROUND`）、`networkType`（`ANY`/`WIFI`/`MOBILE`/`WIFI_AND_MOBILE`）。

开关：`smartEnabled`（默认 false）、`lspEnabled`、`nativeSlaEnabled`、`rootExtensionEnabled`（默认 false）、`doubleWifiEnabled`、`doubleDataEnabled`、`wifiThresholdEnabled`、`mobileThresholdEnabled`、`perAppThresholdEnabled`、`lowBatteryLimit`、`mobileDataWarning`、`quietHoursEnabled`、`autoRecommendEnabled`、`notifyEnabled`、`notifyVibrate`。

主题：`themeMode`（`SYSTEM` / `LIGHT` / `DARK` / `DYNAMIC`，API<31 时 `DYNAMIC` 降级为 `SYSTEM`）。主题切换仅影响 `MainActivity` 配置上下文，不影响后台服务与业务状态。

v1.0.1 Hook 配置三态分类：`wifiPackages` / `dataPackages` 缺失时按旧配置兼容回退 `packages`；字段存在但为空时保持为空（不串扰）；字段有值时仅注入该分类。同时提供 `enabled`（`AUTO_TEMP || MANUAL_PERSISTENT`）、`lspEnabled`、`doubleWifiEnabled`、`doubleDataEnabled`、`version`、`full_config`。

每应用 `AppRule`：`allowTrigger`、`excludeMonitor`、`doubleWifi`、`doubleData`、`customThreshold` + `triggerBytesPerSec`、`customEndRule` + `endBytesPerSec`、`foregroundPriority`、`forceManual`。

配置损坏时自动回退到 `config_json_last_good`；支持恢复默认、导出/导入 JSON。

## 2. 可选 Root 扩展 `/data/adb/smartnetworkboost/config.ini`

主 APK 在用户显式启用 Root 扩展时按 `Config.toRootIni()` 增量写入以下格式（不会覆盖用户已有其他段落）：

```ini
[global]
enabled=1
boot_apply=0
reload_mode=observer

[double_wifi]
enabled=1
packages=com.example.downloader

[double_data]
enabled=1
packages=com.example.downloader

[sla]
cloud_whitelist=com.example.downloader

[traffic]
sample_interval_ms=1000
```

- `enabled=1` 才允许 `apply` 执行 Settings 写入；`boot_apply=1` 才允许开机执行一次 `apply`。
- `reload_mode=observer`（默认）依赖系统 ContentObserver；`restart` 才会强制停止 NetworkBoost/SLA 进程。
- 所有 Settings 写入按 key 首次写入前精确备份至 `/data/adb/smartnetworkboost/backup/`，并写 `/data/adb/smartnetworkboost/journal.txt`；不修改全局路由。
