"""The committed suite.json and the three experiment manifests; refusals of the shell commands.
Runs only argument refusals of the shell scripts (nothing heavy, no sbt, no AWS)."""

import json
import os
import shutil
import subprocess
import tempfile
import unittest

import helpers
import p16lib as L

SUITE_JSON = os.path.join(helpers.SUITE, "suite.json")
EVAL = os.path.join(helpers.SUITE, "p16-evaluation.manifest.json")
HELD = os.path.join(helpers.SUITE, "p16-er-held-out.manifest.json")
REPLAY = os.path.join(helpers.SUITE, "p16-replay.manifest.json")


def load(p):
    with open(p) as fh:
        return json.load(fh)


class Manifests(unittest.TestCase):
    def test_the_evaluation_command_quotes_the_suite_sha256(self):
        cmd = load(EVAL)["command"]
        self.assertEqual(cmd[0], "experiments/p16-evaluation/run_p16_evaluation.sh")
        self.assertEqual(cmd[cmd.index("--suite") + 1], "experiments/p16-evaluation/suite.json")
        self.assertEqual(cmd[cmd.index("--suite-sha256") + 1], L.sha256_file(SUITE_JSON))
        self.assertEqual(load(EVAL)["resourceLimits"]["suiteSha256"], L.sha256_file(SUITE_JSON))

    def test_benchmark_versions_are_recorded_in_both(self):
        s = load(SUITE_JSON)["benchmark"]
        for p in (EVAL, HELD):
            rl = load(p)["resourceLimits"]
            self.assertEqual(rl["benchmarkQuerySetSha256"], s["eQuerySet"]["sha256"])
            self.assertEqual(rl["goldSplitManifestSha256"], s["erGoldSet"]["splitManifest"]["sha256"])
            self.assertEqual(rl["goldSplitVersion"], "entity-work-grouped-split/7")

    def test_the_replay_manifest_binds_the_same_suite(self):
        m, ev = load(REPLAY), load(EVAL)
        self.assertEqual(m["command"], ev["command"] + ["--only", "replays"])
        for k in ("suiteSha256", "p0Sha256sums", "localReplays", "awsCalls", "modelCalls"):
            self.assertEqual(m["resourceLimits"][k], ev["resourceLimits"][k])
        self.assertEqual((m["id"], m["costBoundUsd"], m["region"]), ("p16-replay", ev["costBoundUsd"], ev["region"]))
        self.assertTrue(all(x.startswith(m["outputDir"] + "/") for x in m["metricLocations"]))
        self.assertIn("FAILED", m["description"])
        # P16-WO-03b round 2, F1 and F2: the limit is stated before the run; no replay-versus-replay step
        self.assertIn("resourceLimits.knownLimit", m["description"])
        for x in ("sparkLogicalEqual is expected to be false", "recordCountEqual", "EQUAL_NORMALIZED"):
            self.assertIn(x, m["resourceLimits"]["knownLimit"])
        self.assertNotIn("1-vs-2", json.dumps(m))

    def test_all_validate_against_the_runner_schema(self):
        if shutil.which("jq") is None:
            self.skipTest("jq not installed")
        for p in (EVAL, HELD, REPLAY):
            out = subprocess.run(["jq", "-r", "--slurpfile", "schema", os.path.join(helpers.REPO, "scripts/experiment-manifest.schema.json"),
                                  "-f", os.path.join(helpers.REPO, "scripts/lib/json-schema-subset.jq"), p], capture_output=True, text=True)
            self.assertEqual(out.stdout.strip(), "OK", out.stdout + out.stderr)

    def test_the_held_out_manifest_bounds_and_entry(self):
        m = load(HELD)
        self.assertNotIn("PLACEHOLDER", json.dumps(m))
        self.assertEqual((m["maxTotalQueries"], m["costBoundUsd"], m["resourceLimits"]["maxModelCalls"]), (114, 0.3, 114))
        self.assertEqual(m["command"], ["experiments/p16-evaluation/run_er_held_out.sh"])
        self.assertIn("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID", m["resourceLimits"]["requiredEnvironment"])
        p = subprocess.run([os.path.join(helpers.SUITE, "run_er_held_out.sh"), "--print-command"], capture_output=True, text=True)
        self.assertEqual(p.returncode, 0)
        argv = p.stdout.rstrip("\n").split("\n")
        # review A finding 1: without the setting the approval-root anchor refuses (bg-jobs code location)
        self.assertEqual(argv[:3], ["sbt", "-batch", "set ThisBuild / bgCopyClasspath := false"])
        self.assertEqual(len(argv), 4)
        import build_manifest as B
        self.assertEqual('sbt -batch "%s" "%s"' % (argv[2], argv[3]), B.ENTRY)
        self.assertIn("evaluate-held-out-llm", argv[3])
        self.assertNotIn("ReviewCli evaluate-held-out", argv[3])
        self.assertTrue(argv[3].endswith("--out-dir " + m["outputDir"] + "/held-out"))

    def test_suite_json_states_no_aws_and_no_model_call(self):
        s = load(SUITE_JSON)
        self.assertEqual((s["costBoundUsd"], s["awsCalls"]), (0, "none"))
        self.assertEqual(s["schema"], "p16-evaluation-manifest/1")
        self.assertIn("WIRED", s["groups"]["1-entity-resolution"]["wo03Commands"]["status"])

    def test_p0_pin_matches_when_p0_is_present(self):
        s = load(SUITE_JSON)
        p = os.path.join(helpers.REPO, s["p0"]["root"], "SHA256SUMS")
        if not os.path.isfile(p):
            self.skipTest("P0 tree not present (fresh clone)")
        self.assertEqual(L.sha256_file(p), s["p0"]["sha256sumsSha256"])


class ShellRefusals(unittest.TestCase):
    def sh(self, script, *args, env=None):
        e = dict(os.environ)
        e.pop("SC_EXPERIMENT_OUTPUT_DIR", None)
        if env:
            e.update(env)
        return subprocess.run([os.path.join(helpers.SUITE, script)] + list(args), capture_output=True, text=True, env=e)

    def test_replay_refusals(self):
        for args in ([], ["--out-root", "/tmp/x"], ["--out-root", "target/p16-local-preflight"], ["--out-root", "docs/x"],
                     ["--out-root", "target/../x"], ["--bogus"]):
            p = self.sh("replay_local_10k.sh", *args)
            self.assertEqual(p.returncode, 2, (args, p.stderr))

    def test_evaluation_command_refusals(self):
        self.assertEqual(self.sh("run_p16_evaluation.sh").returncode, 2)
        d = tempfile.mkdtemp()
        try:
            p = self.sh("run_p16_evaluation.sh", "--suite", "experiments/p16-evaluation/suite.json", "--suite-sha256", "0" * 64,
                        env={"SC_EXPERIMENT_OUTPUT_DIR": d})
            self.assertEqual(p.returncode, 2)
            self.assertIn("differs from the approved", p.stderr)
            self.assertEqual(os.listdir(d), [])
        finally:
            shutil.rmtree(d)

    def test_shell_syntax(self):
        for s in ("replay_local_10k.sh", "run_p16_evaluation.sh", "run_er_held_out.sh"):
            self.assertEqual(subprocess.run(["bash", "-n", os.path.join(helpers.SUITE, s)]).returncode, 0, s)


if __name__ == "__main__":
    unittest.main()
