"""Shared helpers of the Phase 16 suite tests (offline; temporary directories only)."""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SUITE = os.path.dirname(HERE)
REPO = os.path.dirname(os.path.dirname(SUITE))
sys.path.insert(0, SUITE)
sys.path.insert(0, HERE)

import fixtures  # noqa: E402,F401
import p16lib  # noqa: E402,F401


class World(unittest.TestCase):
    """A fresh fixture world per test."""

    def setUp(self):
        self.root = os.path.realpath(tempfile.mkdtemp(prefix="p16-test-"))
        self.manifest, self.m = fixtures.build(self.root)

    def tearDown(self):
        for dp, dns, fns in os.walk(self.root):
            for n in dns + fns:
                try:
                    os.chmod(os.path.join(dp, n), 0o755)
                except OSError:
                    pass
        shutil.rmtree(self.root, ignore_errors=True)

    def run_script(self, script, *extra, out="out", check=True):
        out_path = os.path.join(self.root, out)
        cmd = [sys.executable, "-I", os.path.join(SUITE, script), "--manifest", self.manifest, "--root", self.root,
               "--out", out_path] + list(extra)
        p = subprocess.run(cmd, capture_output=True, text=True)
        if check and p.returncode != 0:
            self.fail("%s exit %d\nstdout:%s\nstderr:%s" % (script, p.returncode, p.stdout, p.stderr))
        return p, out_path

    def load(self, path):
        with open(path, "r", encoding="utf-8") as fh:
            return json.load(fh)

    def rewrite_manifest(self, fn):
        fn(self.m)
        with open(self.manifest, "w", encoding="utf-8") as fh:
            json.dump(self.m, fh)
