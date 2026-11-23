"""A's attempt-3 restart (P15-WO-25): the four committed retry manifests p15-a1..a4-*-r3 and the
Spark-runtime input checks in stage_run.py. README "Retry procedure", row A1 (applied after A3
attempt 2 failed on EMR's Scala 2.12 Spark and the fix P15-WO-24 changed code outside
docs/agent-runs/): A1-A4 rerun with --attempt 3, new outputDirs, new records, same snapshot, bounds
and vector cap. The staged Spark runtime (bounded-run/<env>/inputs/spark-runtime/, P15-WO-24) is
matched by prefix. Offline: no AWS, no git (fakes only)."""

import json
import os
import shutil
import sys
import tempfile
import unittest

import helpers
from test_manifests import validate
from test_stages import ER_ARGS, LD_ARGS, S, StageBase, batch_record

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402

CHAIN = ("p15-a1-hadoop-10k", "p15-a2-er-10k", "p15-a3-spark-10k", "p15-a4-loader-10k")
STAGE = dict(zip(CHAIN, stage_run.STAGES))
RECORD_STEM = {"p15-a1-hadoop-10k": "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-hadoop",
               "p15-a2-er-10k": "docs/agent-runs/phase-15/human-gate-batch-p15-a-er",
               "p15-a3-spark-10k": "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-spark",
               "p15-a4-loader-10k": "docs/agent-runs/phase-15/human-gate-batch-p15-a-loader"}


def records(n):
    """The per-stage record names of A's attempt-n restart (rN)."""
    return {c: "%s-r%d.md" % (RECORD_STEM[c], n) for c in CHAIN}


R3 = tuple(c + "-r3" for c in CHAIN)
RECORD = records(3)


class AttemptParams:
    """The attempt this module's classes check (test_retry_a_r4 subclasses them with N = 4)."""
    N = 3
    PRIOR = {"-r2": 2}  # earlier retry manifests that must stay as they were: suffix -> attempt

    @classmethod
    def suffix(cls):
        return "-r%d" % cls.N

    @classmethod
    def ids(cls):
        return tuple(c + cls.suffix() for c in CHAIN)

    @classmethod
    def record(cls):
        return records(cls.N)
RESTART_FLAGS = stage_run.RETRY_FREE_FLAGS + ("--attempt",)
RUNTIME_KEY = "bounded-run/course/inputs/spark-runtime/spark-3.5.9-bin-hadoop3-scala2.13.tgz"


def path(mid):
    # SCRIPTS_EXPERIMENTS: the repository's experiments/ by default, the mutant copy under mutants.py,
    # so a mutated manifest is what these tests read (M72, M73)
    return os.path.join(helpers.SCRIPTS_EXPERIMENTS, mid, "manifest.json")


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


class AAttempt3ManifestsTest(AttemptParams, unittest.TestCase):
    def test_the_four_validate_against_the_runner_schema(self):
        for mid in self.ids():
            self.assertEqual(validate(path(mid)), (0, "OK"), mid)

    def test_each_differs_from_its_canonical_only_by_attempt_record_and_chain(self):
        for cid in CHAIN:
            o, r = load(cid), load(cid + self.suffix())
            self.assertEqual(r["id"], cid + self.suffix())
            self.assertEqual(stage_run.RETRY_SUFFIX_RE.sub("", r["id"]), cid)
            self.assertEqual(strip(r["command"], RESTART_FLAGS), strip(o["command"], RESTART_FLAGS), cid)
            self.assertEqual((flag(o["command"], "--attempt"), flag(r["command"], "--attempt")), ("1", str(self.N)), cid)
            for k in ("schemaVersion", "region", "costBoundUsd", "wallClockBoundSeconds", "maxTotalQueries", "description"):
                self.assertEqual(r[k], o[k], (cid, k))
            self.assertEqual(r["outputDir"], "target/experiments/%s/raw-run-01" % r["id"])
            self.assertTrue(stage_run.OUT_RE.match(r["outputDir"]))
            self.assertNotEqual(r["outputDir"], o["outputDir"])
            self.assertEqual(r["metricLocations"], [r["outputDir"]] + o["metricLocations"][1:])
            rl, ol = r["resourceLimits"], o["resourceLimits"]
            self.assertEqual((rl["attempt"], rl["retryOf"], rl["snapshotLabel"]), (self.N, cid, ol["snapshotLabel"]))
            self.assertEqual(rl["approvalRecordStage"], flag(r["command"], "--record"))
            allowed = {"attempt", "approvalRecordStage", "previousStage", "retryOf", "retryReason"}
            if STAGE[cid] == "spark":
                allowed.add("sparkRuntime")  # the stated runtime deviation (P15-WO-23/24), text only
            changed = {k for k in set(rl) | set(ol) if rl.get(k) != ol.get(k)}
            self.assertEqual(changed - allowed, set(), cid)
            self.assertIn("--attempt %d" % self.N, rl["retryReason"])

    def test_the_r2_manifests_are_untouched_by_the_restart(self):
        for cid in CHAIN:
            for suffix, n in self.PRIOR.items():
                rp = load(cid + suffix)
                self.assertEqual((flag(rp["command"], "--attempt"), rp["resourceLimits"]["attempt"]), (str(n), n),
                                 (cid, suffix))
                self.assertEqual(rp["outputDir"], "target/experiments/%s%s/raw-run-01" % (cid, suffix))

    def test_the_chain_reads_only_the_r3_outputs(self):
        for prev, cid in zip(CHAIN, CHAIN[1:]):
            r, p = load(cid + self.suffix()), load(prev + self.suffix())
            self.assertEqual(flag(r["command"], "--previous"), p["outputDir"], cid)
            self.assertEqual(flag(r["command"], "--previous-id"), p["id"], cid)
            self.assertEqual(r["resourceLimits"]["previousStage"], p["id"], cid)
        self.assertIsNone(flag(load(self.ids()[0])["command"], "--previous"))
        self.assertEqual({flag(load(m)["command"], "--snapshot") for m in self.ids()}, {"snapshot-2026-11-20"})

    def test_records_are_new_one_per_stage_and_of_the_stage_kind(self):
        older = {flag(load(c + s)["command"], "--record") for c in CHAIN for s in ("",) + tuple(self.PRIOR)}
        new = [flag(load(c + self.suffix())["command"], "--record") for c in CHAIN]
        self.assertEqual(new, [self.record()[c] for c in CHAIN])
        self.assertEqual(len(set(new)), 4)
        self.assertFalse(older & set(new))
        for c, rec in zip(CHAIN, new):
            self.assertTrue(stage_run.RECORD_RE.match(rec), rec)
            kind = "pipeline" if STAGE[c] in ("hadoop", "spark") else "batch"
            self.assertTrue(os.path.basename(rec).startswith("human-gate-%s-" % kind), rec)

    def test_bounds_and_the_vector_cap_share_are_unchanged(self):
        ids = self.ids()
        self.assertEqual([load(m)["costBoundUsd"] for m in ids], [0.45, 0.45, 0.45, 0.25])
        o, r = load(CHAIN[3])["command"], load(ids[3])["command"]
        for f in ("--vector-cap", "--loader-max-vectors"):
            self.assertEqual((flag(r, f), flag(o, f)), ("1000", "1000"), f)
        self.assertEqual(load(ids[3])["resourceLimits"]["vectorCap"], 1000)
        for k in ("snapshotLabel", "capacityMode", "emrNodesMin", "emrNodesMax", "emrInstanceType", "experimentCostBoundUsd",
                  "batchMaxMinutes", "erMaxPairs", "loaderMaxVectors", "vectorCapShare"):
            self.assertEqual({load(m)["resourceLimits"][k] for m in ids}, {load(CHAIN[0])["resourceLimits"][k]}, k)
        a3 = load(ids[2])
        self.assertIn(stage_run.SPARK_RUNTIME_PREFIX, a3["resourceLimits"]["sparkRuntime"])
        self.assertEqual(a3["resourceLimits"]["emrRelease"], load(CHAIN[2])["resourceLimits"]["emrRelease"])
        self.assertEqual(a3["resourceLimits"]["sparkRuntime"], load(R3[2])["resourceLimits"]["sparkRuntime"])

    def test_stage_run_accepts_each_command(self):
        for cid in CHAIN:
            a = stage_run.parse_args(load(cid + self.suffix())["command"][1:])
            self.assertEqual((a.stage, a.attempt, a.experiment), (STAGE[cid], self.N, "a"), cid)
            self.assertIsNone(a.spark_attempt)  # the Spark run's --attempt follows --attempt (N)

    def test_added_between_stages_each_would_be_refused(self):
        """Why the four are committed (with P15-WO-24) BEFORE the A1-r3 run: --attempt is not a free
        retry flag, so any of them added after a stage of the attempt-3 chain refuses the next stage."""
        root = tempfile.mkdtemp(prefix="sc-exp-a-r3-")
        try:
            for mid in os.listdir(helpers.SCRIPTS_EXPERIMENTS):
                src = path(mid)
                if mid.startswith("p15-") and os.path.isfile(src):
                    os.makedirs(os.path.join(root, "experiments", mid))
                    shutil.copyfile(src, os.path.join(root, "experiments", mid, "manifest.json"))
            for mid in self.ids():
                p = stage_run.retry_rule_problems([("A", "experiments/%s/manifest.json" % mid)], "a", root)
                self.assertTrue(p and "differs" in p[0], (mid, p))
            self.assertEqual(stage_run.retry_rule_problems([], "a", root), [])
            p = stage_run.retry_rule_problems([("M", "scripts/run-bounded-pipeline.sh")], "a", root)
            self.assertTrue(p and p[0].startswith("M scripts/run-bounded-pipeline.sh"), p)
        finally:
            shutil.rmtree(root, ignore_errors=True)


class SparkRuntimeScriptCheckTest(unittest.TestCase):
    """script_records_spark_runtime reads the approved script's text (live EMR stages refuse without it)."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-rt-")
        os.makedirs(os.path.join(self.root, "scripts"))
        self.old = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR")
        os.environ["SC_EXPERIMENT_SCRIPTS_DIR"] = self.root

    def tearDown(self):
        if self.old is None:
            os.environ.pop("SC_EXPERIMENT_SCRIPTS_DIR", None)
        else:
            os.environ["SC_EXPERIMENT_SCRIPTS_DIR"] = self.old
        shutil.rmtree(self.root, ignore_errors=True)

    def write(self, text):
        with open(os.path.join(self.root, "scripts", "run-bounded-pipeline.sh"), "w") as f:
            f.write(text)

    def test_absent_script_or_prefix_is_false_and_the_prefix_is_true(self):
        self.assertFalse(stage_run.script_records_spark_runtime())
        self.write('staged+=("${base_inputs}/jars/x.jar")  # checksumsSha256\n')
        self.assertFalse(stage_run.script_records_spark_runtime())
        self.write('staged+=("${base_inputs}/spark-runtime/spark-3.5.9-bin-hadoop3-scala2.13.tgz")\n')
        self.assertTrue(stage_run.script_records_spark_runtime())

    def test_subset_matches_by_prefix_only(self):
        cs = {RUNTIME_KEY: "R" * 43 + "=", "bounded-run/course/inputs/jars/s.jar": "S" * 43 + "=",
              "bounded-run/course/inputs/spark-runtimeX/a.jar": "X" * 43 + "=",
              "bounded-run/other/inputs/spark-runtime/a.jar": "Y" * 43 + "="}
        self.assertEqual(stage_run.spark_runtime_subset(cs), {RUNTIME_KEY: "R" * 43 + "="})
        self.assertEqual(stage_run.spark_runtime_subset("not recorded"), {})


class AAttempt3ChainTest(AttemptParams, StageBase):
    """The r3 manifests run through the fakes as one experiment when everything (P15-WO-24, these
    manifests, stage_run.py) is committed before A1-r3 (SC_FAKE_GIT_DIFF empty)."""

    def setUp(self):
        super().setUp()
        sb = self.sb
        rec = self.record()
        sb.record(rec[CHAIN[0]], "approval: bounded-pipeline-run\n")
        sb.record(rec[CHAIN[2]], "approval: bounded-pipeline-run\n")
        sb.record(rec[CHAIN[1]], batch_record("entity-resolution", ER_ARGS))
        sb.record(rec[CHAIN[3]], batch_record("loader", LD_ARGS))

    def stage3(self, i, **extra):
        mid = self.ids()[i]
        r = self.sb.run("experiments/pipeline/stage_run.py", load(mid)["command"][1:], self.sb.stage_env(mid, **extra))
        return r, os.path.join(self.sb.root, "target", "experiments", mid, "raw-run-01")

    def chain3(self, upto):
        dirs = []
        for i in range(upto):
            r, d = self.stage3(i)
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.sb.run_record(self.ids()[i])
            dirs.append(d)
        return dirs

    def test_the_attempt3_chain_is_one_experiment_and_compares_the_runtime(self):
        dirs = self.chain3(4)
        sp = helpers.load_json(os.path.join(dirs[2], "stage-result.json"))
        self.assertEqual((sp["status"], sp["attempt"], sp["sparkAttempt"]), ("SUCCEEDED", self.N, self.N))
        self.assertEqual(sp["sparkRuntimeChecksums"], {RUNTIME_KEY: "R" * 43 + "="})
        self.assertEqual(sp["stageInputChecksums"], self.spark_inputs)
        args = helpers.load_json(os.path.join(dirs[2], "stages", "spark", "spark-args.json"))["sparkArgs"]
        self.assertEqual(args[args.index("--attempt") + 1], str(self.N))
        self.assertIn("/out/attempt-%d/%s/" % (self.N, S), args[args.index("--hadoop-run-dir") + 1])
        ld = helpers.load_json(os.path.join(dirs[3], "stage-result.json"))
        n = len(self.hadoop_inputs) + len(self.spark_inputs)
        self.assertEqual(ld["inputChecksumCheck"], "equal (%d inputs)" % n)
        self.assertEqual(ld["inputChecksums"][RUNTIME_KEY], "R" * 43 + "=")
        self.assertIsNone(ld["sparkRuntimeChecksums"])
        h = helpers.load_json(os.path.join(dirs[0], "stage-result.json"))
        self.assertEqual(h["stageInputChecksums"], self.hadoop_inputs)
        # the version of the code under test: /3 when A ran (its committed evidence keeps /3), /4 since P15-WO-53
        self.assertEqual(h["pipelineVersion"], "experiment-pipeline/4")

    def test_a_code_change_after_a1_r3_refuses_the_next_stage(self):
        self.chain3(1)
        n = len(self.scripts())
        r, d = self.stage3(1, SC_FAKE_GIT_DIFF="M\tscripts/run-bounded-pipeline.sh\n")
        self.assertEqual(r.returncode, 3)
        self.assertIn("changed since the previous stage", r.stdout + r.stderr)
        self.assertEqual(len(self.scripts()), n)

    def test_a_spark_run_without_runtime_checksums_is_failed(self):
        self.sb.env["SC_FAKE_CHECKSUMS_SPARK"] = json.dumps(
            {"bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar": "S" * 43 + "="})
        self.chain3(2)
        r, d = self.stage3(2)
        self.assertEqual(r.returncode, 3)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "FAILED")
        self.assertIn("no staged Spark-runtime object", res["failure"])
        self.assertEqual(res["sparkRuntimeChecksums"], "not recorded")
        self.assertIn("bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar", res["stageInputChecksums"])

    def test_a_runtime_object_changed_after_the_spark_stage_refuses_the_loader(self):
        self.chain3(3)
        self.sb.aws(os.path.join("head", RUNTIME_KEY.replace("/", "__") + ".json"),
                    {"ContentLength": 1, "ChecksumSHA256": "Z" * 43 + "="})
        n = len(self.scripts())
        r, d = self.stage3(3)
        self.assertEqual(r.returncode, 3)
        self.assertIn("staged input(s) changed", r.stdout + r.stderr)
        chk = helpers.load_json(os.path.join(d, "stages", "loader", "input-checksum-check.json"))
        self.assertEqual([x["key"] for x in chk["differences"]], [RUNTIME_KEY])
        self.assertEqual(len(self.scripts()), n)

    def test_a_failed_spark_execution_is_labelled_and_records_what_the_script_wrote(self):
        self.chain3(2)
        r, d = self.stage3(2, SC_FAKE_PIPELINE_FAIL="spark")
        self.assertEqual(r.returncode, 3)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["label"]), ("FAILED", "FAILED STAGE (kept, not discarded)"))
        # the approved script writes run-summary.json only for a SUCCEEDED execution
        self.assertEqual((res["stageInputChecksums"], res["sparkRuntimeChecksums"]), ("not recorded", "not recorded"))


if __name__ == "__main__":
    unittest.main()
