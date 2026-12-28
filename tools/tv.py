#!/usr/bin/env python3
"""Android TV setup. All mutations require an explicit command and --apply."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
HOME = "com.gathin.tvhome/.MainActivity"
APPS = {"castroom": ("Castroom.apk", "local.castroom.tv"),
        "jiotv": ("JioTV.apk", "com.jiotvz.exo"),
        "launcher": ("Zephyr.apk", "com.gathin.tvhome")}
OPTIONAL = {"feedback": "com.google.android.feedback",
            "guide": "com.oneplus.tv.userguide",
            "relax": "com.coloros.relax.tv"}
PROFILE = ("OnePlus", "C00", "Cebu", "30")


def check(ok, msg):
    if not ok:
        raise ValueError(msg)


class TV:
    def __init__(self, serial):
        self.cmd = [os.getenv("ADB", "adb"), "-s", serial]
        check(self.adb("get-state") == "device", "Connect and authorize this TV first.")
        self.profile = tuple(self.prop(k) for k in ("ro.product.manufacturer", "ro.product.model",
                                                    "ro.product.device", "ro.build.version.sdk"))
        self.abis = self.prop("ro.product.cpu.abilist").split(",")
        self.firmware = self.prop("ro.build.fingerprint")
        identity = self.prop("ro.serialno")
        if identity in ("", "unknown"):
            identity = self.shell("settings get secure android_id")
        check(identity not in ("", "null", "unknown"), "Could not identify TV.")
        digest = hashlib.sha256(identity.encode()).hexdigest()
        self.path = ROOT / ".tv-state" / (digest + ".json")

    def adb(self, *args):
        return subprocess.check_output(self.cmd + list(args), text=True, timeout=120).strip()

    def shell(self, command):
        return self.adb("shell", command)

    def prop(self, name):
        return self.shell("getprop " + name)

    def home(self):
        result = self.shell("cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME")
        return result.splitlines()[-1] if result else ""

    def state(self, package):
        text = self.shell("dumpsys package " + package)
        match = re.search(r"User 0: [^\n]*installed=true[^\n]*\benabled=(\d+)", text)
        return int(match[1]) if match else None

    def save(self, data):
        self.path.parent.mkdir(mode=0o700, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(data, indent=2))
        tmp.replace(self.path)

    def set_home(self, component):
        check(re.fullmatch(r"[\w.]+/[\w.$]+", component) and "ResolverActivity" not in component,
              "Choose a default Home on the TV first.")
        self.shell("cmd package set-home-activity --user 0 " + component)
        check(self.home() == component, "Home did not change. Check the TV settings.")

    def install(self, names, apply):
        check(int(self.profile[3]) >= 26, "Android TV 8 or later required.")
        if "jiotv" in names:
            check("armeabi-v7a" in self.abis, "This build of JioTV requires ARMv7 support.")
        for name in names:
            apk = ROOT / "dist" / APPS[name][0]
            check(apk.is_file(), "Build first. Missing " + apk.name)
        for name in names:
            filename, package = APPS[name]
            print("Install or update", filename)
            if apply:
                result = self.adb("install", "-r", str(ROOT / "dist" / filename))
                check("Success" in result and self.state(package) in (0, 1),
                      "Installation failed or package disabled. Existing data was preserved.")

    def run(self, args):
        print("TV", *self.profile, "| ABI", ",".join(self.abis))
        current = self.home()
        print("Current Home", current)
        if args.action == "audit":
            for key, pkg in list(OPTIONAL.items()) + [(key, v[1]) for key, v in APPS.items()]:
                state = self.state(pkg)
                print(key, pkg, {None: "absent", 0: "default", 1: "enabled"}.get(state, "disabled"))
            print("Cleanup profile", "matched" if self.profile == PROFILE else "unsupported")
            return
        if not args.apply:
            print("Preview only. Add --apply to make changes.")
        if args.action == "install":
            self.install(args.apps or list(APPS), args.apply)
            return
        check(self.profile == PROFILE and self.firmware, "This profile requires OnePlus C00 Cebu, API 30.")
        data = json.loads(self.path.read_text()) if self.path.exists() else {"firmware": self.firmware, "packages": {}}
        check(data["firmware"] == self.firmware, "Firmware changed. Review the saved state manually.")
        if args.action == "home":
            if current == HOME:
                print("Zephyr is already Home.")
                return
            check(self.state(HOME.split("/")[0]) in (0, 1), "Install Zephyr first.")
            check(re.fullmatch(r"[\w.]+/[\w.]+", current) and "ResolverActivity" not in current
                  and "home" not in data, "Set a default Home first or restore the previous change.")
            print("Switch Home to", HOME)
            if args.apply:
                self.shell("am start -W -n " + HOME)
                time.sleep(2)
                check("com.gathin.tvhome/" in self.shell("dumpsys window | grep mCurrentFocus"),
                      "Zephyr did not take focus. Home unchanged.")
                data["home"] = current
                self.save(data)
                try:
                    self.set_home(HOME)
                except Exception:
                    self.set_home(current)
                    raise
        elif args.action == "clean":
            check(args.items, "Select at least one optional item with --items.")
            check(current == HOME, "Verify Zephyr as Home before cleanup.")
            for key in dict.fromkeys(args.items):
                package = OPTIONAL[key]
                state = self.state(package)
                if state not in (0, 1) or package in data["packages"]:
                    print("Skip", package)
                    continue
                print("Disable for user 0", package)
                if args.apply:
                    data["packages"][package] = state
                    self.save(data)
                    self.shell("pm disable-user --user 0 " + package)
                    check(self.state(package) == 3, "Check package status before continuing.")
        else:
            for package, state in list(data["packages"].items()):
                check(package in OPTIONAL.values() and state in (0, 1), "Invalid saved package.")
                print("Restore", package)
                if args.apply:
                    operation = "default-state" if state == 0 else "enable"
                    self.shell("pm " + operation + " --user 0 " + package)
                    check(self.state(package) == state, "Restore failed. State retained.")
                    del data["packages"][package]
                    self.save(data)
            if "home" in data:
                print("Restore Home", data["home"])
                check(current in (HOME, data["home"]), "Home changed outside the tool. Review it first.")
                if args.apply:
                    self.set_home(data["home"])
                    del data["home"]
                    self.save(data)
            if args.apply and not data["packages"] and "home" not in data:
                self.path.unlink(missing_ok=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="Exact device listed by adb devices")
    parser.add_argument("action", choices=["audit", "install", "home", "clean", "restore"], default="audit", nargs="?")
    parser.add_argument("--apps", choices=list(APPS), nargs="+")
    parser.add_argument("--items", choices=list(OPTIONAL), nargs="+")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    try:
        TV(args.serial).run(args)
    except (OSError, subprocess.SubprocessError, ValueError) as error:
        sys.exit(str(error))
