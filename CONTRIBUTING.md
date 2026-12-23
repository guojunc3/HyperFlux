# Contributing

Thanks for helping improve Smart NetworkBoost.

## Ground rules

- **No false capability claims**: never report SLA as active or physical multi-link
  concurrency without real interface/UID traffic evidence.
- **Conservative by default**: no global enable-all hooks, no numeric UIDs injected
  into package-name lists, no global routing changes in the root extension.
- **Reversibility**: every system settings write must back up the exact original value
  and provide a restore path.

## Development

```sh
bash tools/setup-android-sdk.sh   # downloads minimal build-tools r36 + android-36
bash build.sh                     # builds APK + root ZIP and runs all local tests
```

Tests must pass before opening a pull request:

- `app/tests/CoreTest.java` via `python3 app/tests/test_apk.py` (pure Java core logic)
- `app/tests/test_apk.py` (APK manifest, signature, DEX structure)
- `root-extension/tests/test_root_ext.py` (mocked Android shell environment)

## Pull requests

1. Fork and branch from `main`.
2. Keep changes focused; add or update tests for behaviour changes.
3. Update `CHANGELOG.md` and relevant docs under `docs/` for user-visible changes.
4. Describe the device / HyperOS version and attach redacted logs for device-specific fixes.

## Reporting device issues

Use the bug report template and include: device, HyperOS build fingerprint, LSPosed
version, `smartnetworkboost_hook_state`, `snb-root probe` output and state transition log.
