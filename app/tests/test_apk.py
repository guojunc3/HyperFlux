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
                  "versionName='1.0.0'", "launchable-activity:",
                  "sdkVersion:'26'"):
        ok(token in b, "manifest badging: " + token)
    perms = subprocess.run([str(AAPT), "dump", "permissions", str(APK)],
                           capture_output=True, text=True)
    ok(perms.returncode == 0, "aapt permissions")
    for p in ("android.permission.POST_NOTIFICATIONS",
              "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
              "android.permission.RECEIVE_BOOT_COMPLETED",
              "android.permission.PACKAGE_USAGE_STATS"):
        ok(p in perms.stdout, "permission " + p)
    xml = subprocess.run([str(AAPT), "dump", "xmltree", str(APK), "AndroidManifest.xml"],
                         capture_output=True, text=True)
    ok(xml.returncode == 0, "aapt xmltree")
    for token in ("android.service.quicksettings.action.QS_TILE",
                  "android.service.quicksettings.action.QS_TILE_PREFERENCES",
                  "io.github.smartnetworkboost.config",
                  "android.permission.WRITE_SECURE_SETTINGS",
                  "android.intent.action.BOOT_COMPLETED",
                  "xposedmodule", "xposedminversion", "xposedscope"):
        ok(token in xml.stdout, "manifest xmltree: " + token)


if __name__ == "__main__":
    test_core()
    test_apk()
    print("APK_TEST_OK checks=%d size=%d" % (CHECKS, APK.stat().st_size))
