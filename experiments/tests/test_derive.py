"""Derived tables come only from raw files, into a new directory, and leave the raw files intact."""

import hashlib
import os
import subprocess
import sys
import unittest

import helpers
from helpers import Sandbox
from test_e2e import common_collect, queue_sample


class DeriveTest(unittest.TestCase):
    def test_tables_and_plot_from_raw_c_output(self):
        sb = Sandbox("p15-c-embedding-backlog", max_queries=300, wall=3600, cost=0.3)
        try:
            m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-c-embedding-backlog", "manifest.json"))
            common_collect(sb)
            queue_sample(sb, 1, 0, 0, 0, 0)
            queue_sample(sb, 2, 300, 0, 2, 0)
            queue_sample(sb, 3, 0, 0, 0, 0)
            self.assertEqual(sb.run("experiments/embedding/backlog.py", m["command"][1:]).returncode, 0)
            sums = helpers.read_bytes(os.path.join(sb.out, "SHA256SUMS")).decode().splitlines()
            derived = os.path.join(sb.root, "derived")
            script = os.path.join(helpers.SCRIPTS_EXPERIMENTS, "derive", "derive_tables.py")
            r = subprocess.run([sys.executable, "-I", script, "--raw", sb.out, "--out", derived],
                               capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(sorted(os.listdir(derived)), ["provenance.json", "timeline.csv", "timeline.svg"])
            csv = helpers.read_bytes(os.path.join(derived, "timeline.csv")).decode().splitlines()
            self.assertEqual(csv[0], "at,visible,inFlight,dlqVisible,desired,running,pending")
            self.assertEqual(len(csv), 4)
            prov = helpers.load_json(os.path.join(derived, "provenance.json"))
            self.assertIn("samples.jsonl", prov["rawInputsSha256"])
            for line in sums:  # raw files unchanged
                h, rel = line.split("  ", 1)
                self.assertEqual(hashlib.sha256(helpers.read_bytes(os.path.join(sb.out, rel))).hexdigest(), h)
            again = subprocess.run([sys.executable, "-I", script, "--raw", sb.out, "--out", derived],
                                   capture_output=True, text=True)
            self.assertNotEqual(again.returncode, 0)  # a non-empty --out is refused
        finally:
            sb.close()


if __name__ == "__main__":
    unittest.main()
