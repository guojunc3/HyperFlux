#!/usr/bin/env python3
"""Local verification for SmartNetworkBoost APK and pure-Java core logic.

No Android device required; real-device verification is documented separately.
"""
import os
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
ROOT = HERE.parent
SDK = Path(os.environ.get("ANDROID_SDK_ROOT")
           or os.environ.get("ANDROID_HOME")
           or (ROOT / "tools" / "android-sdk"))
AAPT = SDK / "android-16/aapt"
APK = HERE / "SmartNetworkBoost.apk"
CORE = HERE / "src/io/github/smartnetworkboost/core"
UTIL = HERE / "src/io/github/smartnetworkboost/util"
RES = HERE / "res"
CHECKS = 0


def ok(cond, msg):
    global CHECKS
    CHECKS += 1
    if not cond:
        raise AssertionError("FAIL: " + msg)


def test_core():
    with tempfile.TemporaryDirectory() as td:
        sources = [
            CORE / "StateMachine.java",
            CORE / "Config.java",
            CORE / "RuleEngine.java",
            CORE / "HookConfig.java",
            CORE / "HookDiagnostics.java",
            HERE / "tests/CoreTest.java",
            *sorted((HERE / "tests/org/json").glob("*.java")),
        ]
        out = Path(td) / "classes"
        out.mkdir()
        cmd = ["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(out),
               *[str(p) for p in sources]]
        r = subprocess.run(cmd, capture_output=True, text=True)
        ok(r.returncode == 0, "core javac: " + r.stderr[-1200:])
        r = subprocess.run(["java", "-cp", str(out), "io.github.smartnetworkboost.core.CoreTest"],
                           capture_output=True, text=True)
        ok(r.returncode == 0 and "CORE_TEST_OK" in r.stdout,
           "core unit tests: " + r.stdout + r.stderr[-1200:])
        print(r.stdout.strip())

        # R6: RootExecutor non-blocking / timeout / flood regression
        rout = Path(td) / "rootclasses"
        rout.mkdir()
        rc = subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-d", str(rout),
                             str(UTIL / "RootExecutor.java"), str(HERE / "tests/RootExecutorTest.java")],
                            capture_output=True, text=True)
        ok(rc.returncode == 0, "root executor javac: " + rc.stderr[-1200:])
        rr = subprocess.run(["java", "-cp", str(rout), "io.github.smartnetworkboost.util.RootExecutorTest"],
                            capture_output=True, text=True, timeout=30)
        ok(rr.returncode == 0 and "ROOT_EXECUTOR_TEST_OK" in rr.stdout,
           "root executor tests: " + rr.stdout + rr.stderr[-1200:])
        print(rr.stdout.strip())


def test_source_contracts():
    """Static checks for fixes that require Android runtime APIs (R8, R9, UI theme contract)."""
    caps = (UTIL / "Capabilities.java").read_text(encoding="utf-8")
    ok("Settings.System.getInt" in caps and "linkturbo_is_slad_running" in caps,
       "R8 SLA status read via Settings.System (not SystemProperties.get)")
    ok("SystemProperties.get" not in caps, "R8 no SystemProperties.get SLA workaround")
    manifest = (HERE / "AndroidManifest.xml").read_text(encoding="utf-8")
    ok("android:foregroundServiceType=\"specialUse\"" in manifest,
       "R9 foreground service type specialUse")
    ok("PROPERTY_SPECIAL_USE_FGS_SUBTYPE" in manifest, "R9 specialUse subtype declared")
    ok("FOREGROUND_SERVICE_DATA_SYNC" not in manifest, "R9 no dataSync foreground service")
    ok("android:targetSdkVersion=\"36\"" in manifest, "R9 targetSdkVersion remains 36")
    for theme in ("values/styles.xml", "values/colors.xml", "values-night/colors.xml",
                  "values-v31/colors.xml", "values-v31/styles.xml", "values-night-v31/colors.xml"):
        ok((RES / theme).is_file(), "theme resource " + theme)
    for icon in ("ic_home.xml", "ic_smart.xml", "ic_apps.xml", "ic_stats.xml",
                 "ic_health.xml", "ic_settings.xml"):
        ok((RES / "drawable" / icon).is_file(), "vector tab icon " + icon)
    main = (HERE / "src/io/github/smartnetworkboost/ui/MainActivity.java").read_text(encoding="utf-8")
    for page in ("renderHome", "renderSmart", "renderApps", "renderStats",
                 "renderDiagnostics", "renderSettings"):
        ok("private void " + page in main, "UI page " + page)
    ok("system_accent1" not in main or "values-v31/colors.xml" in str(RES), "dynamic color resources")
    ok("createConfigurationContext" in main and "DynamicColors" not in main,
       "theme override via createConfigurationContext, no third-party UI lib")


def test_apk():
    ok(APK.is_file(), "APK exists")
    with zipfile.ZipFile(APK) as z:
        ok(z.testzip() is None, "APK zip integrity")
        names = set(z.namelist())
        ok("classes.dex" in names, "classes.dex present")
        dex = z.read("classes.dex")
        ok(dex.startswith(b"dex\n"), "valid dex magic")
        ok(z.read("assets/xposed_init").decode().strip()
           == "io.github.smartnetworkboost.xposed.ModuleHook", "xposed_init")
        for token in (b"getLinkTurboDefaultPn", b"smartnetworkboost_hook_state",
                      b"io.github.smartnetworkboost.config", b"MANUAL_PERSISTENT"):
            ok(token in dex, "dex contains " + token.decode())

    badging = subprocess.run([str(AAPT), "dump", "badging", str(APK)],
                             capture_output=True, text=True)
    ok(badging.returncode == 0, "aapt badging")
    b = badging.stdout
    for token in ("package: name='io.github.smartnetworkboost'",
                  "versionName='1.0.1'", "launchable-activity:",
                  "sdkVersion:'26'", "targetSdkVersion:'36'"):
        ok(token in b, "manifest badging: " + token)
    perms = subprocess.run([str(AAPT), "dump", "permissions", str(APK)],
                           capture_output=True, text=True)
    ok(perms.returncode == 0, "aapt permissions")
    for p in ("android.permission.POST_NOTIFICATIONS",
              "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
              "android.permission.RECEIVE_BOOT_COMPLETED",
              "android.permission.PACKAGE_USAGE_STATS"):
        ok(p in perms.stdout, "permission " + p)
    ok("android.permission.FOREGROUND_SERVICE_DATA_SYNC" not in perms.stdout,
       "no legacy dataSync permission")
    xml = subprocess.run([str(AAPT), "dump", "xmltree", str(APK), "AndroidManifest.xml"],
                         capture_output=True, text=True)
    ok(xml.returncode == 0, "aapt xmltree")
    for token in ("android.service.quicksettings.action.QS_TILE",
                  "android.service.quicksettings.action.QS_TILE_PREFERENCES",
                  "io.github.smartnetworkboost.config",
                  "android.permission.WRITE_SECURE_SETTINGS",
                  "android.intent.action.BOOT_COMPLETED",
                  "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE",
                  "xposedmodule", "xposedminversion", "xposedscope"):
        ok(token in xml.stdout, "manifest xmltree: " + token)


if __name__ == "__main__":
    test_core()
    test_source_contracts()
    test_apk()
    print("APK_TEST_OK checks=%d size=%d" % (CHECKS, APK.stat().st_size))
