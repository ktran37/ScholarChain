"""run_er_held_out.sh (refusals, and the collection after a FAKE sbt on PATH: no real sbt, no model
call, no AWS) and the replay's flags against the P0 record (P16-WO-01 round 2)."""

import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest

import helpers

WRAPPER = os.path.join(helpers.SUITE, "run_er_held_out.sh")
REPLAY = os.path.join(helpers.SUITE, "replay_local_10k.sh")
CLAIM = os.path.join(helpers.REPO, "docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json")

FAKE_SBT = r'''#!/usr/bin/env bash
# test double of sbt: writes the report the entry would write and the summary line; no model call
[[ "$1" == "-batch" && "$2" == "set ThisBuild / bgCopyClasspath := false" && $# -eq 3 ]] || { echo "fake sbt: unexpected argv" >&2; exit 9; }
arg="$3"
out="${arg##*--out-dir }"
mkdir -p "$out"
env | grep '^SCHOLARCHAIN_' | LC_ALL=C sort > "$out/fake-env.txt"
printf '{"inputs":{"llmEvaluation":{"providerCalls":%s}},"results":{}}\n' "${FAKE_CALLS}" > "$out/held-out-evaluation-report.json"
echo '[info] running'
echo '{"event":"model_call","outcome":"OK"}' >&2
printf '{"event":"held_out_llm_evaluation_run","exitCode":%s,"counters":{"modelCallsStarted":%s}}\n' "${FAKE_EXIT}" "${FAKE_CALLS}" >&2
exit 1
'''


EXPECTED_ENV = [
    "SCHOLARCHAIN_APPLICATION_REGION=us-east-1",
    "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID=claude-haiku-5-5",
    "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER=local",
    "SCHOLARCHAIN_MODELS_LLM_PROVIDER=anthropic",
    "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS=16000",
    "SCHOLARCHAIN_MODELS_MAX_RETRIES=2",
    "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS=120000",
    "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL=claude-haiku-5-5",
    "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL=claude-haiku-5-5",
    "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID=scholarchain-course/anthropic",
]


# a stand-in value (not an AWS key format) that must never appear in any output of the wrapper
FAKE_KEY_ID = "test-fake-key-id-value"


def good_env(out, bindir=None):
    """The human supplies only AWS_PROFILE (follow-up of WO-01d round 2); no SCHOLARCHAIN_* at all."""
    e = {k: v for k, v in os.environ.items() if not k.startswith(("SCHOLARCHAIN_", "AWS_"))}
    e.update({"SC_EXPERIMENT_OUTPUT_DIR": out, "SC_EXPERIMENT_MAX_TOTAL_QUERIES": "114", "AWS_PROFILE": "test-profile-name",
              "AWS_ACCESS_KEY_ID": FAKE_KEY_ID})
    if bindir:
        e["PATH"] = bindir + os.pathsep + e.get("PATH", "")
    return e


class HeldOutWrapper(unittest.TestCase):
    def setUp(self):
        base = os.path.join(helpers.REPO, "target", "p16-wo01-tests")
        os.makedirs(base, exist_ok=True)
        self.tmp = tempfile.mkdtemp(dir=base)
        self.out = os.path.join(self.tmp, "raw")
        os.mkdir(self.out)

    def tearDown(self):
        for dp, dns, fns in os.walk(self.tmp):
            for n in dns + fns:
                os.chmod(os.path.join(dp, n), 0o755)
            os.chmod(dp, 0o755)
        shutil.rmtree(self.tmp)

    def run_w(self, env):
        # Safety (follow-up 2): a refusal test must never reach a REAL sbt. When the caller gives no
        # fake sbt, a tripwire sbt is put first on PATH; it records the call and exits 97.
        if not env.get("PATH", "").startswith(os.path.join(self.tmp, "bin")):
            trip = os.path.join(self.tmp, "tripwire")
            os.makedirs(trip, exist_ok=True)
            t = os.path.join(trip, "sbt")
            with open(t, "w") as fh:
                fh.write("#!/usr/bin/env bash\necho tripwire > \"%s/tripwire-called\"\nexit 97\n" % self.tmp)
            os.chmod(t, stat.S_IRWXU)
            env = dict(env, PATH=trip + os.pathsep + env.get("PATH", ""))
        p = subprocess.run([WRAPPER], capture_output=True, text=True, env=env, cwd=helpers.REPO)
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "tripwire-called")), "the wrapper reached sbt in a refusal test")
        return p

    def test_refusals_print_names_only(self):
        cases = [
            ({"SC_EXPERIMENT_OUTPUT_DIR": ""}, "SC_EXPERIMENT_OUTPUT_DIR"),
            ({"SC_EXPERIMENT_MAX_TOTAL_QUERIES": "200"}, "SC_EXPERIMENT_MAX_TOTAL_QUERIES"),
            ({"AWS_PROFILE": None}, "AWS_PROFILE"),
            ({"SCHOLARCHAIN_MODELS_LLM_PROVIDER": "test-entry-id"}, "SCHOLARCHAIN_MODELS_LLM_PROVIDER"),
            ({"SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID": "test-entry-id"}, "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID"),
            ({"SCHOLARCHAIN_AWS_ENDPOINTS_S3": "http://fake-endpoint-value"}, "SCHOLARCHAIN_AWS_ENDPOINTS_S3"),
            # review C finding 1: exported short-lived environment values are required
            ({"AWS_ACCESS_KEY_ID": None}, "AWS_ACCESS_KEY_ID"),
            # review C finding 3: no inherited endpoint override
            ({"AWS_ENDPOINT_URL": "http://fake-endpoint-value"}, "AWS_ENDPOINT_URL"),
            ({"AWS_ENDPOINT_URL_SECRETS_MANAGER": "http://fake-endpoint-value"}, "AWS_ENDPOINT_URL_SECRETS_MANAGER"),
        ]
        for extra, name in cases:
            env = good_env(self.out)
            for k, v in extra.items():
                if v is None:
                    env.pop(k, None)
                else:
                    env[k] = v
            p = self.run_w(env)
            self.assertEqual(p.returncode, 2, (extra, p.stderr))
            self.assertIn(name, p.stderr)
            self.assertNotIn("test-entry-id", p.stdout + p.stderr)
            self.assertNotIn("fake-endpoint-value", p.stdout + p.stderr)
            self.assertNotIn(FAKE_KEY_ID, p.stdout + p.stderr)
            self.assertEqual(os.listdir(self.out), [])

    def test_a_non_empty_output_or_an_existing_claim_is_refused(self):
        open(os.path.join(self.out, "x"), "w").close()
        p = self.run_w(good_env(self.out))
        self.assertEqual(p.returncode, 2)
        self.assertIn("not empty", p.stderr)

    def collect(self, exit_code, calls):
        if os.path.exists(CLAIM):
            self.skipTest("the real once-only claim exists; the held-out run has happened")
        if subprocess.run(["pgrep", "-f", "sbt-launch"], capture_output=True).returncode == 0:
            self.skipTest("another sbt is running (the wrapper refuses then)")
        bindir = os.path.join(self.tmp, "bin")
        os.mkdir(bindir)
        fake = os.path.join(bindir, "sbt")
        with open(fake, "w") as fh:
            fh.write(FAKE_SBT)
        os.chmod(fake, stat.S_IRWXU)
        env = good_env(self.out, bindir)
        env.update({"FAKE_EXIT": str(exit_code), "FAKE_CALLS": str(calls)})
        p = self.run_w(env)
        with open(os.path.join(self.out, "held-out-run.json")) as fh:
            run = json.load(fh)
        return p, run

    def test_collection_uses_the_summary_line_not_the_sbt_exit(self):
        p, run = self.collect(0, 37)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual((run["sbtExitCode"], run["entryExitCode"], run["entryExitCodeSource"]), (1, 0, "summary line exitCode"))
        self.assertEqual((run["modelCallsStarted"], run["reportProviderCalls"], run["modelCallCap"]), (37, 37, 114))
        self.assertEqual(run["status"], "SUCCEEDED")
        with open(os.path.join(self.out, "held-out", "fake-env.txt")) as fh:
            self.assertEqual(fh.read().split("\n")[:-1], EXPECTED_ENV)
        # review C finding 5: provenance of the environment, written before the run, no key material
        with open(os.path.join(self.out, "held-out-env.json")) as fh:
            prov = json.load(fh)
        self.assertEqual(prov["rule"], "p16-held-out-env/2")
        self.assertEqual(prov["keyStoreName"], "scholarchain-course/anthropic")
        self.assertEqual(sorted(prov["envLines"]), EXPECTED_ENV)
        self.assertEqual(sorted(prov["readFromFiles"]), ["SCHOLARCHAIN_APPLICATION_REGION", "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID",
                                                          "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL", "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL"])
        self.assertLess(prov["writtenAtUtc"], run["startedAtUtc"] + "~")
        for dp, _, fns in os.walk(self.out):
            for fn in fns:
                with open(os.path.join(dp, fn), "rb") as fh:
                    self.assertNotIn(FAKE_KEY_ID.encode(), fh.read(), fn)
        with open(os.path.join(self.out, "counters.json")) as fh:
            self.assertEqual(json.load(fh)["totalQueries"], 37)
        self.assertTrue(os.path.isfile(os.path.join(self.out, "SHA256SUMS")))
        self.assertFalse(os.stat(os.path.join(self.out, "held-out-run.json")).st_mode & stat.S_IWUSR)

    def test_a_failed_entry_is_kept_and_labelled(self):
        p, run = self.collect(3, 0)
        self.assertEqual(p.returncode, 3)
        self.assertEqual(run["status"], "FAILED")
        self.assertFalse(run["retried"])


class HeldOutPrintEnv(unittest.TestCase):
    def test_print_env_is_exactly_the_allowlist(self):
        e = {k: v for k, v in os.environ.items() if not k.startswith("SCHOLARCHAIN_")}
        p = subprocess.run([WRAPPER, "--print-env"], capture_output=True, text=True, env=e)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(sorted(p.stdout.split("\n")[:-1]), EXPECTED_ENV)


class HeldOutEnvDerivation(unittest.TestCase):
    """held_out_env.py derives the allowlisted values from the frozen config and course.tfvars and
    fails closed when a source disagrees."""

    def setUp(self):
        self.d = tempfile.mkdtemp()
        with open(os.path.join(helpers.REPO, "modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json")) as fh:
            self.cfg = json.load(fh)
        with open(os.path.join(helpers.REPO, "infra/terraform/envs/course/course.tfvars")) as fh:
            self.tf = fh.read()

    def tearDown(self):
        shutil.rmtree(self.d)

    def run_env(self, cfg, tf):
        c, t = os.path.join(self.d, "c.json"), os.path.join(self.d, "c.tfvars")
        with open(c, "w") as fh:
            json.dump(cfg, fh)
        with open(t, "w") as fh:
            fh.write(tf)
        return subprocess.run([sys.executable, "-I", os.path.join(helpers.SUITE, "held_out_env.py"), "--config", c, "--tfvars", t],
                              capture_output=True, text=True)

    def test_the_committed_sources_give_the_allowlist(self):
        p = subprocess.run([sys.executable, "-I", os.path.join(helpers.SUITE, "held_out_env.py")], capture_output=True, text=True)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(sorted(p.stdout.split("\n")[:-1]), EXPECTED_ENV)

    def test_disagreeing_sources_fail_closed(self):
        bad = dict(self.cfg, model={"modelId": "another-model"})
        self.assertEqual(self.run_env(bad, self.tf).returncode, 2)
        bad = json.loads(json.dumps(self.cfg))
        bad["adjudication"]["timeoutMillis"] = 1
        self.assertEqual(self.run_env(bad, self.tf).returncode, 2)
        self.assertEqual(self.run_env(self.cfg, self.tf.replace('region      = "us-east-1"', 'region      = "eu-west-1"')).returncode, 2)
        self.assertEqual(self.run_env(self.cfg, self.tf.replace('"models.synthesisModel"                   = "claude-haiku-5-5"',
                                                                '"models.synthesisModel"                   = "x"')).returncode, 2)
        self.assertEqual(self.run_env(self.cfg, self.tf).returncode, 0)


class ReplayFlags(unittest.TestCase):
    def setUp(self):
        with open(REPLAY) as fh:
            self.src = fh.read()

    def test_er_flags_match_the_p0_record(self):
        er = self.src[self.src.index("run_stage er-raw"):self.src.index('erun="$(')]
        self.assertNotIn("--phase4-include-coauthor-pairs", er)
        for flag in ("-Xmx6g", "--repo-root", "--out-dir", "--decided-at", "--phase4-works", "--phase4-match-candidates",
                     "--phase4-pair-candidates"):
            self.assertIn(flag, er)
        self.assertIn('DECIDED_AT="2026-11-21T23:02:19Z"', self.src)

    def test_hadoop_and_spark_flags(self):
        self.assertIn("HADOOP_CMD=(java -Xmx6g", self.src)
        self.assertIn('--attempt "$ATTEMPT")', self.src)
        self.assertIn("ATTEMPT=5", self.src)
        spark = self.src[self.src.index("run_stage spark-b"):]
        for flag in ("-Xmx8g", '"${OPENS[@]}"', "--spark-config", '--master "local[*]"', '--attempt "$ATTEMPT"'):
            self.assertIn(flag, spark)

    def test_p0_add_opens_equal_the_build(self):
        p0 = os.path.join(helpers.REPO, "target/p16-local-preflight/logs/spark-jvm-opens.txt")
        if not os.path.isfile(p0):
            self.skipTest("P0 tree not present")
        with open(os.path.join(helpers.REPO, "build.sbt")) as fh:
            b = fh.read()
        blk = b[b.index("val sparkJavaOpens"):b.index('.map(p => s"--add-opens=$p=ALL-UNNAMED")')]
        build = ["--add-opens=%s=ALL-UNNAMED" % x for x in re.findall(r'"([^"]+)"', blk)]
        with open(p0) as fh:
            self.assertEqual(fh.read().split(), build)


class ClasspathCheck(unittest.TestCase):
    """Round 4 (review B N1): the replay's exported classpaths must equal P0's before any stage runs."""

    def setUp(self):
        self.d = tempfile.mkdtemp()

    def tearDown(self):
        shutil.rmtree(self.d)

    def w(self, name, text):
        p = os.path.join(self.d, name)
        with open(p, "w") as fh:
            fh.write(text)
        return p

    def check(self, *pairs, sums=None):
        cmd = [sys.executable, "-I", os.path.join(helpers.SUITE, "classpath_check.py")]
        for pr in pairs:
            cmd += ["--pair", pr]
        if sums:
            cmd += ["--p0-sums", sums, "--p0-root", self.d]
        p = subprocess.run(cmd, capture_output=True, text=True)
        return p, (json.loads(p.stdout) if p.stdout.strip() else None)

    def test_same_entries_in_another_order_pass(self):
        a = self.w("p0.cp", helpers.REPO + "/modules/x/classes:/c/hadoop-common.jar\n")
        b = self.w("x.cp", "/c/hadoop-common.jar:" + helpers.REPO + "/modules/x/classes\n")
        p, r = self.check("hadoop=%s,%s" % (a, b))
        self.assertEqual(p.returncode, 0)
        self.assertTrue(r["pairs"]["hadoop"]["sameSet"])
        self.assertFalse(r["pairs"]["hadoop"]["sameOrder"])

    def test_a_missing_provided_jar_fails(self):
        a = self.w("p0.cp", "/c/hadoop-common.jar:/c/log4j-core.jar\n")
        b = self.w("x.cp", "/c/log4j-core.jar\n")
        p, r = self.check("hadoop=%s,%s" % (a, b))
        self.assertEqual(p.returncode, 1)
        self.assertEqual(r["pairs"]["hadoop"]["onlyInP0"], ["/c/hadoop-common.jar"])
        self.assertFalse(r["allSameSet"])

    def test_a_p0_file_failing_its_sum_is_an_input_error(self):
        a = self.w("p0.cp", "/c/a.jar\n")
        b = self.w("x.cp", "/c/a.jar\n")
        sums = self.w("SHA256SUMS", "%s  ./p0.cp\n" % ("0" * 64))
        p, _ = self.check("hadoop=%s,%s" % (a, b), sums=sums)
        self.assertEqual(p.returncode, 2)

    def test_the_replay_exports_compile_and_checks_before_any_stage(self):
        with open(REPLAY) as fh:
            s = fh.read()
        self.assertIn('CP_CONFIG="Compile"', s)
        code = "\n".join(l for l in s.split("\n") if not l.lstrip().startswith("#"))
        self.assertNotIn("Runtime", code)
        self.assertIn('"export hadoop/${CP_CONFIG}/fullClasspath"', code)
        self.assertLess(s.index("run_stage classpath-check"), s.index("run_stage hadoop"))
        for n in ("hadoop", "er", "spark"):
            self.assertIn('--pair "%s=$repo/$P0_ROOT/classpath/%s.cp,$OUT/classpath/%s.cp"' % (n, n, n), s)
        self.assertNotIn("quoted in the round-2 work order", s)

    def test_p0_classpaths_are_listed_in_p0_sums(self):
        sums = os.path.join(helpers.REPO, "target/p16-local-preflight/SHA256SUMS")
        if not os.path.isfile(sums):
            self.skipTest("P0 tree not present")
        import p16lib
        listed = p16lib.read_sums(sums)
        for n in ("hadoop", "er", "spark"):
            self.assertIn("classpath/%s.cp" % n, listed)


if __name__ == "__main__":
    unittest.main()
