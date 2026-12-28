import argparse
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from xml.etree import ElementTree
from tools.tv import TV, HOME, OPTIONAL, PROFILE, ROOT, APPS


class FakeTV(TV):
    def __init__(self, folder):
        self.path = Path(folder) / "state.json"
        self.profile = PROFILE
        self.firmware = "test"
        self.abis = ["armeabi-v7a"]
        self.current = HOME
        self.states = {pkg: 0 for pkg in OPTIONAL.values()}
        self.commands = []

    def home(self):
        return self.current

    def state(self, pkg):
        return self.states.get(pkg, 0)

    def shell(self, cmd):
        self.commands.append(cmd)
        if cmd.startswith("pm "):
            self.states[cmd.split()[-1]] = {"disable-user": 3, "default-state": 0, "enable": 1}[cmd.split()[1]]
        elif cmd.startswith("cmd package set-home-activity"):
            self.current = cmd.split()[-1]
        return "com.gathin.tvhome/.MainActivity"

    def action(self, name, apply=True):
        self.run(argparse.Namespace(action=name, items=list(OPTIONAL), apply=apply, apps=None))


class SetupTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tv = FakeTV(tmp.name)

    def test_preview(self):
        self.tv.action("clean", False)
        self.assertFalse(self.tv.commands)
        self.assertFalse(self.tv.path.exists())

    def test_restore_only_our_changes(self):
        self.tv.states[OPTIONAL["feedback"]] = 3
        self.tv.states[OPTIONAL["relax"]] = 1
        original = self.tv.states.copy()
        self.tv.action("clean")
        self.tv.action("clean")
        self.tv.action("restore")
        self.assertEqual(original, self.tv.states)
        self.assertFalse(self.tv.path.exists())
        self.assertFalse(any(OPTIONAL["feedback"] in s for s in self.tv.commands))

    def test_wrong_home(self):
        self.tv.current = "vendor/.Home"
        with self.assertRaises(ValueError):
            self.tv.action("clean")
        self.assertFalse(self.tv.commands)

    @patch("tools.tv.time.sleep")
    def test_home_restored(self, sleep):
        self.tv.current = "vendor/.Home"
        self.tv.action("home")
        self.assertEqual(self.tv.current, HOME)
        self.tv.action("restore")
        self.assertEqual(self.tv.current, "vendor/.Home")

    def test_wrong_firmware(self):
        self.tv.action("clean")
        self.tv.firmware = "updated"
        with self.assertRaises(ValueError):
            self.tv.action("restore")

    def test_other_tv(self):
        self.tv.profile = ("Other", "C00", "Cebu", "30")
        with self.assertRaises(ValueError):
            self.tv.action("clean")

    def test_reject_unlisted_package(self):
        self.tv.path.write_text(json.dumps({"firmware":"test","packages":{"com.android.settings":1}}))
        with self.assertRaises(ValueError):
            self.tv.action("restore")
        self.assertFalse(self.tv.commands)

    def test_abi_preflight(self):
        self.tv.abis = ["arm64-v8a"]
        with self.assertRaisesRegex(ValueError, "ARMv7"):
            self.tv.action("install")

    def test_dock_and_receiver(self):
        config = ElementTree.parse(ROOT / "apps/launcher/app/src/main/res/values/config.xml")
        dock = config.findall(".//string-array[@name='dock_apps']/item")
        self.assertEqual([i.text for i in dock[:2]], [APPS[k][1] for k in ("castroom", "jiotv")])
        page = ROOT / "apps/jiotv/server/web/static/tv/index.html"
        self.assertIn("/static/tv/tv.js", page.read_text())
        self.assertNotIn("lg.js", page.read_text())
