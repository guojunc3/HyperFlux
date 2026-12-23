# HyperFlux（流擎）v1.0.1

[![CI](https://github.com/guojunc3/HyperFlux/actions/workflows/ci.yml/badge.svg)](https://github.com/guojunc3/HyperFlux/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-HyperOS%20%2F%20Android%208%2B-green.svg)](docs/COMPATIBILITY.md)

**HyperFlux（流擎）** 是面向 **Redmi K90 Pro Max / HyperOS 中国版** 的全局智能多链路网络加速管理器（全新安装，不兼容旧版应用与模块）。单一主 APK 提供界面、后台流量监测、智能规则引擎、通知与 Quick Settings 磁贴；LSPosed 模块入口内嵌于同一 APK；Root 扩展为可选 Magisk / KernelSU 模块。

> **真实性声明**：本项目在**无目标真机 / ADB / 模拟器**的环境构建，已完成源码级构建、纯 Java 单元测试、APK 结构校验和 Root 扩展模拟环境测试；**真机与模拟器视觉/功能验收、P2–P6 尚未执行**，且未实现单 TCP 连接聚合。资格开放、Hook 命中、SLA 服务运行均不等于物理链路并发。详见 [docs/TESTING.md](docs/TESTING.md) 与 [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)。

## 核心行为

1. 默认不干预系统网络（首次安装 `smartEnabled=false`）。
2. 实时监测全局与 UID 级下载/上传流量。
3. 按用户自定义阈值判断是否触发，并提醒用户。
4. 用户确认后启用小米原生 SLA / SLAD 多链路资格；下载结束后自动恢复原生状态。
5. 控制中心磁贴支持手动持续加速；参数、应用策略与统计全部可配置、可导出。

## v1.0.1 主要变更

- **稳定性修复**：`MonitorService` 改用 `foregroundServiceType="specialUse"`（声明 subtype、保留 `targetSdkVersion=36`）；全局流量检测不再退化为有限 UID 求和；`MANUAL_PERSISTENT` 独立于 `smartEnabled`；双 Wi-Fi / 双数据名单严格三态分离；`RootExecutor` 异步读取 stdout/stderr 并真正限时终止；Hook 诊断区分 `LOAD/HOOK/HIT/RESULT/ERROR` 并跨进程聚合；SLA 状态改由 `Settings.System.getInt()` 读取。
- **UI/UX 重设计**：MIUIX / HyperOS 风格自绘组件 + Android 12+ 平台 Material You 动态配色（零第三方 UI 依赖），六个页面、浅色/深色/跟随系统/动态配色四态主题，详见 [docs/UI_DESIGN.md](docs/UI_DESIGN.md)。

## 设计原则

- **只做显式白名单增量合并**：只注入用户在应用管理中勾选的包名，保留系统原有条目；绝不对所有 App 返回 true、不开放所有系统 UID、不注入 `*` 或数字 UID 到包名列表。
- **不虚报生效**：Hook 信标只报告 `LOAD / HOOK / HIT`（`sla=UNKNOWN`）；Root 扩展的 `probe` / `sla` / `traffic` 仅为采样与指示指标。
- **可回滚**：Root 扩展首次写入前按 key 精确备份，支持 `restore` / `uninstall`；默认不改全局路由、不启动常驻 Root 守护进程。

## 下载与安装

从 [Releases](https://github.com/guojunc3/HyperFlux/releases) 获取：

| 产物 | 说明 |
|---|---|
| `HyperFlux.apk` | 主 APK（内嵌 LSPosed 模块，v2/v3 签名，Android 8.0+ / API 26+） |
| `hyperflux-root.zip` | 可选 Magisk / KernelSU 扩展（默认关闭，无路由改动） |

1. 安装主 APK，授予通知权限；首次打开处于 `OFF`，不会改动任何系统设置。
2. 开启主页「智能监测」，在「应用管理」勾选目标下载 App 的双 Wi-Fi / 双数据资格。
3. 按需在 LSPosed 中启用模块并勾选作用域（见 [docs/LSPOSED.md](docs/LSPOSED.md)）。
4. 可选：安装 Root 扩展并按 [root-extension/README.md](root-extension/README.md) 配置。

### 全新安装与旧版清理（不兼容旧版）

HyperFlux 采用全新应用身份（`io.github.hyperflux`、LSPosed 入口 `io.github.hyperflux.xposed.ModuleHook`、Root 模块 `hyperflux_root`），不覆盖安装旧版、不迁移旧配置与历史数据。若设备曾安装旧版 Smart NetworkBoost：

1. 先按旧版恢复指南执行 `/data/adb/modules/smartnetworkboost_root/files/bin/snb-root uninstall`（如装过旧 Root 扩展）。
2. 在 Magisk / KernelSU 中移除旧模块 `smartnetworkboost_root`，并删除残留目录 `/data/adb/smartnetworkboost` 与 `/data/adb/modules/smartnetworkboost_root`。
3. 在 LSPosed 中停用旧模块，卸载旧版 APK 并清除其应用数据。
4. 再按上述步骤全新安装 HyperFlux。

卸载 HyperFlux：关闭智能监测与手动加速 → 卸载主 APK → 在 LSPosed 中停用模块；如装过 Root 扩展，先执行 `hf-root uninstall` 再移除 `hyperflux_root`。详见 [docs/RECOVERY.md](docs/RECOVERY.md)。

## 仓库结构

```
HyperFlux/
├── build.sh                  # 一键构建 APK + Root ZIP 并执行全部测试
├── app/                      # 主 APK 源码、资源、清单与离线构建/测试工具链
│   ├── AndroidManifest.xml
│   ├── assets/xposed_init    # LSPosed 模块入口声明
│   ├── res/                  # 图标与字符串资源
│   ├── src/                  # core / data / service / ui / notification / tile / xposed
│   ├── build.sh              # 独立 APK 构建脚本
│   └── tests/                # CoreTest.java + test_apk.py
├── root-extension/           # 可选 Magisk / KernelSU 模块与模拟环境测试
├── docs/                     # 用户手册、LSPosed、配置、兼容性、恢复、测试文档
├── tools/setup-android-sdk.sh# 下载最小 Android 构建工具链（CI 与本地复用）
└── .github/workflows/ci.yml  # 构建与测试自动化
```

## 从源码构建

```sh
bash tools/setup-android-sdk.sh   # 仅首次需要：下载 build-tools r36 + android-36
bash build.sh                     # 构建到 dist/ 并运行所有本地测试
```

CI 工作流已启用：[.github/workflows/ci.yml](.github/workflows/ci.yml)（构建 + 全量本地测试 + 上传产物）；其副本保存在 [ci/workflows/ci.yml](ci/workflows/ci.yml)。

也可通过 `ANDROID_SDK_ROOT` / `ANDROID_HOME` 指向已有 Android SDK。调试签名密钥在构建时生成于被忽略的 `app/build/`，不会进入版本库。

## 本地测试状态

| 测试 | 结果 |
|---|---|
| `app/tests/CoreTest.java`（纯 Java 59 项，含 v1.0.1 回归） | `CORE_TEST_OK checks=59` |
| `app/tests/RootExecutorTest.java`（Root 超时/拒绝/大输出 9 项） | `ROOT_EXECUTOR_TEST_OK checks=9` |
| `app/tests/test_apk.py`（构建/签名/清单/DEX/资源/源码契约 61 项） | `APK_TEST_OK checks=61` |
| `root-extension/tests/test_root_ext.py`（模拟 Android shell 17 项） | `ALL LOCAL TESTS PASSED` |

## 文档

- [用户手册](docs/USER_GUIDE.md)
- [LSPosed 配置与 Hook 目标说明](docs/LSPOSED.md)
- [自定义配置说明](docs/CONFIGURATION.md)
- [兼容性与能力边界](docs/COMPATIBILITY.md)
- [故障恢复与卸载指南](docs/RECOVERY.md)
- [测试证据与分阶段验收](docs/TESTING.md)
- [UI 组件与主题实现说明](docs/UI_DESIGN.md)
- [Root 扩展说明](root-extension/README.md)
- [更新日志](CHANGELOG.md) · [贡献指南](CONTRIBUTING.md) · [安全策略](SECURITY.md)

## 许可

[MIT](LICENSE)
