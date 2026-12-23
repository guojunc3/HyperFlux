# Changelog

All notable changes to this project will be documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-23

### Added
- Main APK (`io.github.smartnetworkboost`): configuration UI, smart monitoring,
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
