"""Shared helpers of the Phase 16 suite tests (offline; temporary directories only)."""

import json
import os
import shutil
import stat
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


def executable(path, text):
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(text)
    os.chmod(path, stat.S_IRWXU)


class Shadow(unittest.TestCase):
    """A temporary repository root with COPIES of the suite's own scripts and of the named committed
    files. The scripts derive their repository from their own path, so a copy never sees the real
    target/, the real run claim or the real sbt build. `self.bin` is first on PATH: it holds a
    tripwire sbt and java (a call is recorded and fails) and a pgrep that finds no other sbt; a test
    replaces them with its own stubs. EXTRA: committed files copied to the same path."""

    EXTRA = ()

    def setUp(self):
        self.root = os.path.realpath(tempfile.mkdtemp(prefix="p16-shadow-"))
        self.suite = os.path.join(self.root, "experiments", "p16-evaluation")
        os.makedirs(self.suite)
        for n in sorted(os.listdir(SUITE)):
            if n.endswith((".sh", ".py")):
                shutil.copy2(os.path.join(SUITE, n), self.suite)
        for rel in self.EXTRA:
            os.makedirs(os.path.dirname(os.path.join(self.root, rel)), exist_ok=True)
            shutil.copy2(os.path.join(REPO, rel), os.path.join(self.root, rel))
        self.bin = os.path.join(self.root, "bin")
        os.mkdir(self.bin)
        self.trip = os.path.join(self.root, "tripwire-called")
        for n in ("sbt", "java"):
            executable(os.path.join(self.bin, n), '#!/usr/bin/env bash\necho %s > "%s"\nexit 97\n' % (n, self.trip))
        executable(os.path.join(self.bin, "pgrep"), "#!/usr/bin/env bash\nexit 1\n")

    def tearDown(self):
        make_writable(self.root)
        shutil.rmtree(self.root)

    def put(self, rel, text):
        p = os.path.join(self.root, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w", encoding="utf-8") as fh:
            fh.write(text)
        return rel

    def env(self, **over):
        e = {k: v for k, v in os.environ.items() if not k.startswith(("SCHOLARCHAIN_", "AWS_", "SC_"))}
        e["PATH"] = self.bin + os.pathsep + e.get("PATH", "")
        e.update(over)
        return e


def make_writable(root):
    for dp, dns, fns in os.walk(root):
        os.chmod(dp, 0o755)
        for n in dns + fns:
            p = os.path.join(dp, n)
            if not os.path.islink(p):
                os.chmod(p, 0o755)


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
