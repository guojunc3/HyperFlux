# UI 组件与主题实现说明（v1.0.1）

## 1. 技术方案选型与依据

调查结论（2026-12-23）：

| 候选 | 维护与许可 | 可用性结论 |
|---|---|---|
| `compose-miuix-ui/miuix` v0.9.5-rc06 | Apache-2.0，活跃 | 仅 Compose Multiplatform；需 Kotlin 2.5 / Compose 1.13 / minCompileSdk=37，与本工程 Java 8 + `javac` + `minSdk 26 / targetSdk 36` 不兼容 |
| 小米原 View/XML MIUIX（`fan.miuix:*` 1.0.13.0） | AGPL-3.0，GitHub Packages 鉴权 | 无公开可下载 AAR，许可证与分发限制不满足 |
| `HiMiuix` | LGPL-2.1，2025-08 后停更 | 依赖 AndroidX，停止维护 |
| Material Components 1.14.0 | Apache-2.0，minSdk 23 | 需约 20 个 AndroidX AAR 传递依赖，离线构建代价高 |

**最终方案**：MIUIX / HyperOS 风格自绘 View 组件 + Android 12+ 平台 Material You 动态配色 + AndroidX 兼容生命周期（通过 `android.app.Activity` 与平台 API 实现）。**新增第三方 UI 依赖：0**，因此无新增传递依赖与许可证负担；平台主题资源属 Android SDK（Apache-2.0）。

## 2. 主题系统

- 基础样式：`Theme.HyperFlux`（parent=`android:Theme.DeviceDefault.DayNight`，`windowNoTitle=true`、`windowActionBar=false`），位于 `app/res/values/styles.xml` 与 `app/res/values-v31/styles.xml`。
- 四态主题（MainActivity 右上角主题按钮循环切换，持久化到 SharedPreferences）：
  1. 跟随系统（SYSTEM）；
  2. 浅色（LIGHT）；
  3. 深色（DARK）；
  4. 动态配色（DYNAMIC，API 31+；API < 31 自动降级为三态）。
- 动态配色通过 `values-v31/colors.xml` 与 `values-night-v31/colors.xml` 绑定 `@android:color/system_accent1_*`、`system_neutral1_*`；静态回退色在 `values/colors.xml`、`values-night/colors.xml`。
- 显式浅/深色通过 `attachBaseContext()` 的 `createConfigurationContext()` 强制 `uiMode`，**不重建后台服务、不改变任何业务状态**。
- 统一语义色：`hf_accent`、`hf_accent_soft`、`hf_bg`、`hf_surface`、`hf_surface_alt`、`hf_border`、`hf_text_primary`、`hf_text_secondary`、`hf_ok`、`hf_warn`、`hf_error`、`hf_neutral`。

## 3. 视觉组件（`app/src/io/github/hyperflux/ui/Ui.java`）

- 减少无意义卡片与边框，主状态区使用单一 Hero 区；卡片 `bg_card.xml`、胶囊 `bg_pill.xml` / `bg_pill_inactive.xml` / `bg_chip.xml`、输入 `bg_field.xml`、Hero `bg_hero.xml`。
- 统一图标系统：`app/res/drawable/ic_*.xml` 共 22 个矢量图标（首页/智能/应用/统计/诊断/设置/刷新/Wi-Fi/蜂窝/上下行/勾/警告/错误/主题/闪电），**不使用 Emoji 充当功能图标**。
- 统一间距 `Ui.dp()`、文字层级 `title/subtitle/section`，开关行 `switchRow`、操作按钮 `actionButton`、状态徽标 `chip`、速度格式化 `speed/bytes/durationMs`。

## 4. 六个页面（`app/src/io/github/hyperflux/ui/MainActivity.java`）

| 页面 | 方法 | 数据来源 |
|---|---|---|
| A 首页 Dashboard | `renderHome` | `StateManager`、`StatusSnapshot`、`MonitorService.lastSample`、`Capabilities.hookInfo()/slaStatus()` |
| B 智能加速 | `renderSmart` | `ConfigStore`（常用参数优先，高级条件折叠） |
| C 应用管理 | `renderApps` | `PackageManager` + `Config.apps`（双 Wi-Fi / 双数据独立开关、搜索筛选） |
| D 网络与统计 | `renderStats` | `TrafficStats`、`Capabilities.interfaceRatesAsync()`、`UsageStats` 推荐阈值 |
| E 诊断中心 | `renderDiagnostics` | `Capabilities`（SLA/Hook/Root）、`StateManager` 状态与事件日志、后台服务状态 |
| F 设置 | `renderSettings` | `ConfigStore`、`ThemeStore`、恢复默认与回滚入口 |

- UI 不自行维护加速状态：由 `StateManager.setObserver` + 1 秒 ticker 从业务快照重绘，且仅 HOME/STATS/DIAG 重绘，避免应用管理列表重建。
- 所有异步操作（接口速率、测速、SLA 读、Root 刷新）通过后台线程/回调完成，不阻塞主线程；错误使用普通用户可理解的中文提示。

## 5. 截图验收状态（诚实声明）

本环境 `adb devices -l` 为空，且未安装 Android 模拟器（无 `emulator` 二进制），因此**尚未获得六个页面、浅色/深色/动态配色的真实运行截图**，HyperOS 真机视觉适配未完成。

`docs/screenshots/` 下的 15 张图片为 **HyperFlux 品牌 UI 布局预览**（6 页浅色、6 页深色、3 页动态配色，图内标注"UI 布局预览（非真机截图）"），仅用于展示重设计后的信息层级与主题，不能作为真机运行或视觉适配验收证据。

在连接 K90PM 或可靠模拟器后，可用以下命令采集：

```sh
adb install -r dist/HyperFlux.apk
adb shell am start -n io.github.hyperflux/.ui.MainActivity
# 依次点击 6 个底部/顶部分段导航，切换主题按钮；采集：
adb exec-out screencap -p > docs/screenshots/home_light.png
adb exec-out screencap -p > docs/screenshots/home_dark.png
adb exec-out screencap -p > docs/screenshots/home_dynamic.png
```

验收项：六页完整、浅色/深色/动态配色、旋转与窗口尺寸变化、字体缩放、无障碍描述、异步反馈、主题切换不影响后台服务。
