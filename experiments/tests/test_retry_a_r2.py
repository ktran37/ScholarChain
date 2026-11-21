"""A's attempt-2 restart (P15-WO-22): the four committed retry manifests p15-a1..a4-*-r2.
README "Retry procedure", row A1 (applied after A2 attempt 1 failed and a Terraform-only fix
changed a Terraform output the stages compare): A1-A4 rerun with --attempt 2, new outputDirs,
new records, same snapshot, bounds and vector cap. Offline: no AWS, no git."""

import json
import os
import shutil
import sys
import tempfile
import unittest

import helpers
from test_manifests import validate

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402

CHAIN = ("p15-a1-hadoop-10k", "p15-a2-er-10k", "p15-a3-spark-10k", "p15-a4-loader-10k")
STAGE = dict(zip(CHAIN, stage_run.STAGES))
RECORD = {"p15-a1-hadoop-10k": "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-hadoop-r2.md",
          "p15-a2-er-10k": "docs/agent-runs/phase-15/human-gate-batch-p15-a-er-r2.md",
          "p15-a3-spark-10k": "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-spark-r2.md",
          "p15-a4-loader-10k": "docs/agent-runs/phase-15/human-gate-batch-p15-a-loader-r2.md"}
# the flags a restart from A1 may change: the free retry flags plus --attempt (not free: hence the
# README rule that all four are committed together BEFORE the A1 rerun)
RESTART_FLAGS = stage_run.RETRY_FREE_FLAGS + ("--attempt",)


def path(mid):
    return os.path.join(helpers.EXPERIMENTS, mid, "manifest.json")


def load(mid):
    return helpers.load_json(path(mid))


def flag(cmd, name):
    return cmd[cmd.index(name) + 1] if name in cmd else None


def strip(cmd, flags):
    out, skip = [], False
    for x in cmd:
        if skip:
            skip = False
        elif x in flags:
            skip = True
        else:
            out.append(x)
    return out


class ARestartManifestsTest(unittest.TestCase):
    def test_the_four_validate_against_the_runner_schema(self):
        for cid in CHAIN:
            self.assertEqual(validate(path(cid + "-r2")), (0, "OK"), cid)

    def test_each_differs_from_its_canonical_only_by_attempt_record_and_chain(self):
        for cid in CHAIN:
            o, r = load(cid), load(cid + "-r2")
            self.assertEqual(r["id"], cid + "-r2")
            self.assertEqual(stage_run.RETRY_SUFFIX_RE.sub("", r["id"]), cid)
            self.assertEqual(strip(r["command"], RESTART_FLAGS), strip(o["command"], RESTART_FLAGS), cid)
            self.assertEqual((flag(o["command"], "--attempt"), flag(r["command"], "--attempt")), ("1", "2"), cid)
            for k in ("schemaVersion", "region", "costBoundUsd", "wallClockBoundSeconds", "maxTotalQueries", "description"):
                self.assertEqual(r[k], o[k], (cid, k))
            self.assertEqual(r["outputDir"], "target/experiments/%s/raw-run-01" % r["id"])
            self.assertTrue(stage_run.OUT_RE.match(r["outputDir"]))
            self.assertNotEqual(r["outputDir"], o["outputDir"])
            self.assertEqual(r["metricLocations"], [r["outputDir"]] + o["metricLocations"][1:])
            rl, ol = r["resourceLimits"], o["resourceLimits"]
            self.assertEqual((rl["attempt"], rl["retryOf"], rl["snapshotLabel"]), (2, cid, ol["snapshotLabel"]))
            self.assertEqual(rl["approvalRecordStage"], flag(r["command"], "--record"))
            changed = {k for k in set(rl) | set(ol) if rl.get(k) != ol.get(k)}
            self.assertEqual(changed - {"attempt", "approvalRecordStage", "previousStage", "retryOf", "retryReason"}, set(), cid)

    def test_the_chain_reads_only_the_r2_outputs(self):
        for prev, cid in zip(CHAIN, CHAIN[1:]):
            r, p = load(cid + "-r2"), load(prev + "-r2")
            self.assertEqual(flag(r["command"], "--previous"), p["outputDir"], cid)
            self.assertEqual(flag(r["command"], "--previous-id"), p["id"], cid)
            self.assertEqual(r["resourceLimits"]["previousStage"], p["id"], cid)
        a1 = load(CHAIN[0] + "-r2")["command"]
        self.assertIsNone(flag(a1, "--previous"))
        snaps = {flag(load(c + "-r2")["command"], "--snapshot") for c in CHAIN}
        self.assertEqual(snaps, {"snapshot-2026-11-20"})  # same snapshot: nothing was loaded (README row A1)

    def test_records_are_new_one_per_stage_and_of_the_stage_kind(self):
        old = {flag(load(c)["command"], "--record") for c in CHAIN}
        new = [flag(load(c + "-r2")["command"], "--record") for c in CHAIN]
        self.assertEqual(new, [RECORD[c] for c in CHAIN])
        self.assertEqual(len(set(new)), 4)
        self.assertFalse(old & set(new))
        for c, rec in zip(CHAIN, new):
            self.assertTrue(stage_run.RECORD_RE.match(rec), rec)
            kind = "pipeline" if STAGE[c] in ("hadoop", "spark") else "batch"
            self.assertTrue(os.path.basename(rec).startswith("human-gate-%s-" % kind), rec)

    def test_the_vector_cap_share_is_unchanged(self):
        o, r = load(CHAIN[3])["command"], load(CHAIN[3] + "-r2")["command"]
        for f in ("--vector-cap", "--loader-max-vectors"):
            self.assertEqual((flag(r, f), flag(o, f)), ("1000", "1000"), f)
        self.assertEqual(load(CHAIN[3] + "-r2")["resourceLimits"]["vectorCap"], 1000)

    def test_stage_run_accepts_each_command(self):
        for cid in CHAIN:
            a = stage_run.parse_args(load(cid + "-r2")["command"][1:])
            self.assertEqual((a.stage, a.attempt, a.experiment), (STAGE[cid], 2, "a"), cid)
            self.assertIsNone(a.spark_attempt)  # the Spark run's --attempt follows --attempt (2)

    def test_added_between_stages_each_would_be_refused(self):
        """Why the four are committed together BEFORE the A1 rerun: --attempt is not a free retry
        flag, so any of them added after a stage of the attempt-2 chain refuses the next stage."""
        root = tempfile.mkdtemp(prefix="sc-exp-a-r2-")
        try:
            for mid in os.listdir(helpers.EXPERIMENTS):
                src = path(mid)
                if mid.startswith("p15-") and os.path.isfile(src):
                    os.makedirs(os.path.join(root, "experiments", mid))
                    shutil.copyfile(src, os.path.join(root, "experiments", mid, "manifest.json"))
            for cid in CHAIN:
                rel = "experiments/%s-r2/manifest.json" % cid
                p = stage_run.retry_rule_problems([("A", rel)], "a", root)
                self.assertTrue(p and "differs" in p[0] and "--attempt" not in stage_run.RETRY_FREE_FLAGS, (cid, p))
            # committed at the A1-r2 baseline they are not a change at all: the rule sees nothing
            self.assertEqual(stage_run.retry_rule_problems([], "a", root), [])
        finally:
            shutil.rmtree(root, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
