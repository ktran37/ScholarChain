"""run_er_held_out.sh (refusals, and the collection after a FAKE sbt on PATH) and the replay (its flags
against the P0 record; its control flow with FAKE sbt and java on PATH). Every run is of a COPY of the
scripts in a temporary repository (helpers.Shadow): no real sbt entry, no model call, no AWS, and the
real once-only run claim is neither read nor touched (P16-WO-03b)."""

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
import p16lib as L

WRAPPER = os.path.join(helpers.SUITE, "run_er_held_out.sh")
REPLAY = os.path.join(helpers.SUITE, "replay_local_10k.sh")
CLAIM = "docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json"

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


class HeldOutWrapper(helpers.Shadow):
    EXTRA = ("modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json",
             "infra/terraform/envs/course/course.tfvars")

    def setUp(self):
        super().setUp()
        self.out = os.path.join(self.root, "target", "raw")
        os.makedirs(self.out)

    def good_env(self):
        """The human supplies only AWS_PROFILE (follow-up of WO-01d round 2); no SCHOLARCHAIN_* at all."""
        return self.env(SC_EXPERIMENT_OUTPUT_DIR=self.out, SC_EXPERIMENT_MAX_TOTAL_QUERIES="114",
                        AWS_PROFILE="test-profile-name", AWS_ACCESS_KEY_ID=FAKE_KEY_ID)

    def run_w(self, env):
        # Safety (follow-up 2): a refusal test must never reach sbt, not even the tripwire.
        p = subprocess.run([os.path.join(self.suite, "run_er_held_out.sh")], capture_output=True, text=True, env=env, cwd=self.root)
        self.assertFalse(os.path.exists(self.trip), "the wrapper reached sbt in a refusal test")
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
            env = self.good_env()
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

    def test_a_non_empty_output_is_refused(self):
        open(os.path.join(self.out, "x"), "w").close()
        p = self.run_w(self.good_env())
        self.assertEqual(p.returncode, 2)
        self.assertIn("not empty", p.stderr)

    def test_an_existing_claim_is_refused(self):
        self.put(CLAIM, "{}\n")
        p = self.run_w(self.good_env())
        self.assertEqual(p.returncode, 2)
        self.assertIn("once-only claim", p.stderr)
        self.assertEqual(os.listdir(self.out), [])

    def test_another_sbt_is_refused(self):
        helpers.executable(os.path.join(self.bin, "pgrep"), "#!/usr/bin/env bash\nexit 0\n")
        p = self.run_w(self.good_env())
        self.assertEqual(p.returncode, 2)
        self.assertIn("another sbt is running", p.stderr)

    def collect(self, exit_code, calls):
        helpers.executable(os.path.join(self.bin, "sbt"), FAKE_SBT)
        p = self.run_w(dict(self.good_env(), FAKE_EXIT=str(exit_code), FAKE_CALLS=str(calls)))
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
        self.assertFalse(os.stat(os.path.join(self.out, "held-out-run.json")).st_mode & 0o200)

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


FAKE_REPLAY_SBT = r'''#!/usr/bin/env bash
# test double of sbt: the three exported classpath lines among sbt's own lines
[[ "$*" == "-batch export hadoop/Compile/fullClasspath export entityResolution/Compile/fullClasspath export sparkAnalytics/Compile/fullClasspath" ]] \
  || { echo "fake sbt: unexpected argv: $*" >&2; exit 9; }
printf '[info] loading\n/c/h1.jar:/c/h2.jar\n[info] x\n/c/e1.jar\n\n/c/s1.jar:/c/s2.jar\n[success] done\n'
'''

FAKE_JAVA = '''#!%s -I
"""Test double of java: the three mains, each with the flag set its real CLI accepts, writing the layout
its real CLI writes. FAKE_FAIL names the main that fails. Exit 9: an argument the real CLI would refuse."""
import hashlib, json, os, sys, time
argv = sys.argv[1:]
i = next(n for n, a in enumerate(argv) if a.startswith("org.scholarchain."))
jvm, main, args = argv[:i], argv[i].split(".")[-1], argv[i + 1:]


def stop(why):
    sys.stderr.write("fake java: %%s\\n" %% why)
    sys.exit(9)


def write(p, text):
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "x") as fh:
        fh.write(text)


if main == "PipelineDriver" and args[:1] == ["--local"]:
    args = args[1:]
if len(args) %% 2:
    stop("odd argument count")
pairs = list(zip(args[::2], args[1::2]))
opt = dict(pairs)
if jvm[jvm.index("-cp") + 1] != {"PipelineDriver": "/c/h1.jar:/c/h2.jar", "ResolveCli": "/c/e1.jar", "LocalRun": "/c/s1.jar:/c/s2.jar"}[main]:
    stop("classpath %%s" %% jvm)
if os.environ.get("FAKE_FAIL") == main:
    sys.stderr.write("fake java: %%s fails\\n" %% main)
    sys.exit(3)
if main == "PipelineDriver":
    run = os.path.join(opt["--snapshot"], "run-00000000000000000000000000000001")
    write(os.path.join(opt["--output-root"], run, "_run-manifest.json"),
          json.dumps({"root": opt["--output-root"], "variable": {"elapsedMillisTotal": time.time_ns()}}))
    for n in ("selected-works", "match-candidates", "pair-candidates"):
        write(os.path.join(opt["--export-jsonl-root"], run, "phase4-jsonl", n + ".jsonl"), "{}\\n")
elif main == "ResolveCli":
    if not all(os.path.isfile(v) for k, v in pairs if k.startswith("--phase4-")):
        stop("a phase4 file is missing")
    write(os.path.join(opt["--out-dir"], "run-00000000000000000000000000000002", "decisions.jsonl"), "{}\\n")
elif main == "LocalRun":
    want = {"--hadoop-run-dir", "--hadoop-format", "--resolution-run-dir", "--config", "--spark-config", "--output-root", "--attempt", "--master"}
    if len(pairs) != len(want) or set(opt) != want:
        stop("flags %%s" %% sorted(opt))
    if jvm[0] != "-Xmx8g" or jvm[1:3] != ["--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.nio=ALL-UNNAMED"] or len(jvm) != 5:
        stop("jvm %%s" %% jvm)
    if (opt["--hadoop-format"], opt["--attempt"], opt["--master"]) != ("sequencefile", "5", "local[*]"):
        stop("values")
    for k in ("--hadoop-run-dir", "--resolution-run-dir"):
        if not (os.path.isdir(opt[k]) and os.path.basename(opt[k]).startswith("run-")):
            stop(k)
    if not os.path.isfile(opt["--config"]):
        stop("--config")
    with open(opt["--spark-config"]) as fh:
        conf = [x.split("=", 1)[1].strip().strip('"') for x in fh if x.strip().startswith("checkpointDir")]
    if len(conf) != 1 or not os.path.isdir(conf[0]):
        stop("checkpointDir %%s" %% conf)
    # as the real job: the run ID hashes the Hadoop manifest's text (with its timings and paths); each
    # record carries the run ID and an absolute input path; the digest hashes the full record
    with open(os.path.join(opt["--hadoop-run-dir"], "_run-manifest.json")) as fh:
        rid = "run-" + hashlib.sha256(fh.read().encode()).hexdigest()[:32]
    run = os.path.join(opt["--output-root"], rid)
    record = json.dumps({"id": "w", "runId": rid, "inputPath": opt["--hadoop-run-dir"]}) + "\\n"
    dg = hashlib.sha256(record.encode()).hexdigest()
    write(os.path.join(run, "jsonl", "works", "part-00000.jsonl"), record)
    write(os.path.join(run, "works", "part-00000.c000.snappy.parquet"), dg)
    write(os.path.join(run, "works", ".part-00000.c000.snappy.parquet.crc"), dg[:8])
    write(os.path.join(run, "_table-digests.json"),
          json.dumps({"tables": {"works": {"recordCount": 1, "recordDigest": "msum-v1:1:" + dg[:32], "contentHash": "sha256:" + dg}}}))
    write(os.path.join(run, "_SUCCESS"), "")
    print("complete: " + run)
else:
    stop("main " + main)
''' % sys.executable

SPARK_CONFIG = "modules/spark/conf/course/spark-analytics.conf"


class ReplayRun(helpers.Shadow):
    """The real control flow of replay_local_10k.sh (and of run_p16_evaluation.sh --only replays) with
    FAKE sbt and java, the REAL diff, sed, git and shasum, and the committed Spark config (P16-WO-03b:
    before the fix nothing after the config derivation ever ran)."""

    EXTRA = (SPARK_CONFIG, "experiments/derive/redact_raw.py")

    def setUp(self):
        super().setUp()
        helpers.executable(os.path.join(self.bin, "sbt"), FAKE_REPLAY_SBT)
        helpers.executable(os.path.join(self.bin, "java"), FAKE_JAVA)
        self.inputs = {}
        for n in ("dblp", "dtd", "openalexWorks", "openalexAuthors", "crossrefWorks", "orcid0", "orcid1", "orcid2"):
            self.inputs["replay." + n] = self.put("datasets/%s.txt" % n, n + "\n")
        self.inputs["replay.sparkAppConfig"] = self.put("target/spark-config/application.conf", "a = 1\n")
        self.inputs["replay.sparkAnalyticsConfig"] = SPARK_CONFIG
        # P0: made by the same fake mains, so a replay equals it up to paths and the volatile keys
        self.p0 = os.path.join(self.root, "target", "p16-local-preflight")
        o = self.p0
        self.put("target/p16-local-preflight/logs/spark-jvm-opens.txt",
                 " --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED\n")
        for n, cp in (("hadoop", "/c/h1.jar:/c/h2.jar"), ("er", "/c/e1.jar"), ("spark", "/c/s1.jar:/c/s2.jar")):
            self.put("target/p16-local-preflight/classpath/%s.cp" % n, cp + "\n")
        os.makedirs(o + "/spark/checkpoints")
        self.put("target/p16-local-preflight/spark/config/c.conf", 'checkpointDir = "%s/spark/checkpoints"\n' % o)
        for cmd in (
            ["-Xmx6g", "-cp", "/c/h1.jar:/c/h2.jar", "org.scholarchain.hadoop.PipelineDriver", "--local", "--output-root", o + "/hadoop/out",
             "--export-jsonl-root", o + "/hadoop/export", "--snapshot", "snapshot-2026-11-20"],
            ["-Xmx6g", "-cp", "/c/e1.jar", "org.scholarchain.entityresolution.run.ResolveCli", "--out-dir", o + "/er/raw"],
            ["-Xmx8g", "--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.nio=ALL-UNNAMED", "-cp", "/c/s1.jar:/c/s2.jar",
             "org.scholarchain.spark.LocalRun", "--hadoop-run-dir", o + "/hadoop/out/snapshot-2026-11-20/run-00000000000000000000000000000001",
             "--hadoop-format", "sequencefile", "--resolution-run-dir", o + "/er/raw/run-00000000000000000000000000000002",
             "--config", self.root + "/target/spark-config/application.conf", "--spark-config", o + "/spark/config/c.conf",
             "--output-root", o + "/spark/b-local-checkpoint", "--attempt", "5", "--master", "local[*]"]):
            subprocess.run([os.path.join(self.bin, "java")] + cmd, check=True, capture_output=True, env=self.env())
        with open(os.path.join(o, "SHA256SUMS"), "w") as fh:
            for dp, _, fns in os.walk(o):
                for fn in fns:
                    if fn != "SHA256SUMS":
                        p = os.path.join(dp, fn)
                        fh.write("%s  ./%s\n" % (L.sha256_file(p), os.path.relpath(p, o)))
        self.write_suite()
        self.put(".gitignore", "target/\nbin/\n__pycache__/\ntripwire-called\n")
        subprocess.run(["git", "-C", self.root, "init", "-q"], check=True, capture_output=True)
        self.commit()

    def commit(self):
        for cmd in (["add", "-A"], ["-c", "user.name=t", "-c", "user.email=t@example.org", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "x"]):
            subprocess.run(["git", "-C", self.root] + cmd, check=True, capture_output=True)

    def write_suite(self):
        self.put("experiments/p16-evaluation/suite.json", json.dumps({
            "schema": "p16-evaluation-manifest/1",
            "inputs": {k: {"path": v, "sha256": L.sha256_file(os.path.join(self.root, v))} for k, v in self.inputs.items()},
            "p0": {"root": "target/p16-local-preflight", "sha256sumsSha256": L.sha256_file(os.path.join(self.p0, "SHA256SUMS"))}}))

    def replay(self, **env):
        p = subprocess.run([os.path.join(self.suite, "replay_local_10k.sh"), "--out-root", "target/rp"], capture_output=True,
                           text=True, env=self.env(**env))
        out = os.path.join(self.root, "target", "rp")
        with open(os.path.join(out, "manifest.json")) as fh:
            status = json.load(fh)["status"]
        sums = L.read_sums(os.path.join(out, "SHA256SUMS"))   # sealed on every path
        for rel, h in sums.items():
            self.assertEqual(L.sha256_file(os.path.join(out, rel)), h, rel)
        self.assertFalse(os.stat(os.path.join(out, "manifest.json")).st_mode & 0o200)
        self.assertEqual({os.path.relpath(os.path.join(dp, fn), out) for dp, _, fns in os.walk(out) for fn in fns}, set(sums) | {"SHA256SUMS"})
        stages = [(x["stage"], x["exit"]) for x in L.load_jsonl(os.path.join(out, "logs", "stages.jsonl"))]
        return p, status, stages, out

    def compare(self, out):
        return subprocess.run([sys.executable, "-I", os.path.join(self.suite, "determinism_compare.py"), "replay", "--manifest",
                               os.path.join(self.suite, "suite.json"), "--replay", out, "--out", os.path.join(self.root, "target", "cmp")],
                              capture_output=True, text=True)

    OK_STAGES = [("sbt-export", 0), ("classpath-check", 0), ("hadoop", 0), ("er-raw", 0), ("spark-b", 0)]

    def test_a_replay_reaches_spark_and_seals_succeeded(self):
        p, status, stages, out = self.replay()
        self.assertEqual((p.returncode, status, stages), (0, "SUCCEEDED", self.OK_STAGES), p.stdout + p.stderr)
        with open(os.path.join(out, "spark/config/derivation.diff")) as fh:
            diff = [x for x in fh if x[0] in "<>"]
        self.assertEqual(len(diff), 2)
        self.assertTrue(all("checkpointDir" in x for x in diff))
        self.assertEqual(self.compare(out).returncode, 0)
        with open(os.path.join(out, "manifest.json")) as fh:
            m = json.load(fh)
        self.assertEqual((m["replayRule"], m["locale"]), ("p16-replay/3", "shell LC_ALL=C; stages LC_ALL=en_US.UTF-8"))

    def test_the_jvm_stages_run_under_utf8_and_the_shell_tools_under_c(self):
        """Java 17 takes its default charset from the locale (US-ASCII under LC_ALL=C)."""
        log = os.path.join(self.root, "locale.log")
        for n in ("sbt", "java", "diff", "sort"):
            real = os.path.join(self.bin, n)
            if os.path.exists(real):
                os.rename(real, real + ".stub")
                real += ".stub"
            else:
                real = shutil.which(n)
            helpers.executable(os.path.join(self.bin, n), '#!/usr/bin/env bash\necho "%s ${LC_ALL:-unset}" >> "%s"\nexec "%s" "$@"\n' % (n, log, real))
        self.put(".git/info/exclude", "locale.log\n")
        p, status, _, _ = self.replay(LC_ALL="C")
        self.assertEqual((p.returncode, status), (0, "SUCCEEDED"), p.stderr)
        with open(log) as fh:
            seen = fh.read().split("\n")[:-1]
        self.assertEqual([x for x in seen if x.split()[0] in ("sbt", "java")], ["sbt en_US.UTF-8"] + ["java en_US.UTF-8"] * 3)
        self.assertEqual([x for x in seen if x.split()[0] in ("diff", "sort")], ["diff C", "sort C"])

    def refused(self, why):
        """A precondition refusal: exit 2, nothing written, no stage run."""
        p = subprocess.run([os.path.join(self.suite, "replay_local_10k.sh"), "--out-root", "target/rp"], capture_output=True,
                           text=True, env=self.env())
        self.assertEqual(p.returncode, 2, p.stdout + p.stderr)
        self.assertIn(why, p.stderr)
        self.assertFalse(os.path.exists(os.path.join(self.root, "target", "rp")))

    def test_a_changed_p0_sums_or_opens_file_is_refused(self):
        with open(os.path.join(self.p0, "logs", "spark-jvm-opens.txt"), "a") as fh:
            fh.write("--add-opens=java.base/java.io=ALL-UNNAMED\n")
        self.refused("spark-jvm-opens.txt")
        with open(os.path.join(self.p0, "SHA256SUMS"), "a") as fh:
            fh.write("%s  ./x\n" % ("0" * 64))
        self.refused("P0 SHA256SUMS")

    def test_an_opens_file_that_p0_does_not_list_is_refused(self):
        p = os.path.join(self.p0, "SHA256SUMS")
        with open(p) as fh:
            lines = [x for x in fh if "spark-jvm-opens" not in x]
        with open(p, "w") as fh:
            fh.write("".join(lines))
        self.write_suite()
        self.commit()
        self.refused("spark-jvm-opens.txt")

    def test_another_sbt_or_a_dirty_tree_is_refused_at_the_start_of_each_replay(self):
        self.put("experiments/p16-evaluation/classpath_check.py", "x = 1\n")
        self.refused("tracked files are modified")
        subprocess.run(["git", "-C", self.root, "checkout", "-q", "--", "."], check=True)
        helpers.executable(os.path.join(self.bin, "pgrep"), "#!/usr/bin/env bash\nexit 0\n")
        self.refused("another sbt is running")

    def test_a_failing_shasum_fails_the_seal(self):
        real = shutil.which("shasum")
        helpers.executable(os.path.join(self.bin, "shasum"),
                           '#!/usr/bin/env bash\n[[ "${!#}" == ./er/raw/* ]] && { echo "shasum: trouble" >&2; exit 1; }\nexec %s "$@"\n' % real)
        p = subprocess.run([os.path.join(self.suite, "replay_local_10k.sh"), "--out-root", "target/rp"], capture_output=True,
                           text=True, env=self.env())
        out = os.path.join(self.root, "target", "rp")
        self.assertEqual(p.returncode, 1, p.stdout + p.stderr)
        self.assertIn("NOT sealed", p.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "SHA256SUMS")))
        with open(os.path.join(out, "manifest.json")) as fh:
            self.assertEqual(json.load(fh)["status"], "FAILED")
        self.assertEqual(self.compare(out).returncode, 2)

    def test_a_real_diff_error_fails_the_replay(self):
        helpers.executable(os.path.join(self.bin, "diff"), "#!/usr/bin/env bash\necho 'diff: trouble' >&2\nexit 2\n")
        p, status, stages, out = self.replay()
        self.assertEqual((p.returncode, status, stages), (1, "FAILED", self.OK_STAGES[:-1]))
        self.assertIn("diff exited 2", p.stderr)

    def test_a_config_without_a_checkpoint_line_fails_the_replay(self):
        with open(os.path.join(self.root, SPARK_CONFIG)) as fh:
            conf = [x for x in fh if not x.strip().startswith("checkpointDir")]
        self.put(SPARK_CONFIG, "".join(conf))
        self.write_suite()
        self.commit()
        p, status, stages, out = self.replay()
        self.assertEqual((p.returncode, status, stages), (1, "FAILED", self.OK_STAGES[:-1]))
        self.assertIn("diff exited 0", p.stderr)

    def test_a_failing_stage_is_recorded_and_labelled(self):
        for main, done in (("PipelineDriver", 2), ("LocalRun", 4)):
            p, status, stages, out = self.replay(FAKE_FAIL=main)
            self.assertEqual((p.returncode, status), (1, "FAILED"), main)
            self.assertEqual(stages, self.OK_STAGES[:done] + [(self.OK_STAGES[done][0], 3)])
            c = self.compare(out)
            self.assertEqual(c.returncode, 2, c.stdout)
            self.assertIn("FAILED", c.stderr)
            self.assertFalse(os.path.exists(os.path.join(self.root, "target", "cmp")))
            helpers.make_writable(out)
            shutil.rmtree(out)

    def replays_only(self, **env):
        with open(os.path.join(helpers.SUITE, "p16-replay.manifest.json")) as fh:
            m = json.load(fh)
        cmd = list(m["command"])
        cmd[cmd.index("--suite-sha256") + 1] = L.sha256_file(os.path.join(self.suite, "suite.json"))
        out = os.path.join(self.root, m["outputDir"])
        os.makedirs(out)
        p = subprocess.run([os.path.join(self.root, cmd[0])] + cmd[1:], cwd=self.root, capture_output=True, text=True,
                           env=self.env(SC_EXPERIMENT_OUTPUT_DIR=out, SC_EXPERIMENT_ID=m["id"], AWS_REGION="us-east-1", **env))
        with open(os.path.join(out, "run.json")) as fh:
            run = json.load(fh)
        return p, run, {x["step"]: x["exit"] for x in L.load_jsonl(os.path.join(out, "steps.jsonl"))}, out

    def test_the_replay_manifest_command_runs_only_the_replays(self):
        p, run, steps, out = self.replays_only()
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        self.assertEqual(steps, dict.fromkeys(("replay-1", "determinism-replay-1", "replay-2", "determinism-replay-2"), 0))
        self.assertEqual((run["status"], run["only"], run["freshClone"]), ("SUCCEEDED", "replays", "not run"))
        with open(os.path.join(out, "counters.json")) as fh:
            self.assertEqual(json.load(fh)["totalQueries"], 0)
        for n in ("1", "2"):
            with open(os.path.join(out, "determinism-replay-" + n, "determinism-replay.json")) as fh:
                d = json.load(fh)
            # F1, the known limit: the Spark run ID, every record digest, the Parquet bytes and their .crc
            # differ by construction; counts and normalized plain-text tables can be equal
            sp = "spark/b-local-checkpoint/"
            self.assertFalse(d["sparkLogicalEqual"])
            self.assertFalse(d["runIds"][sp]["equal"])
            rid = d["runIds"][sp]["p0"][0]
            self.assertNotEqual(d["runIds"][sp]["replay"], [rid])
            t = d["sparkTableDigests"]["works"]
            self.assertEqual((t["recordCountEqual"], t["recordDigestEqual"], t["contentHashEqual"]), (True, False, False))
            self.assertEqual(d["different"], [sp + rid + x for x in ("/_table-digests.json", "/works/.part-00000.c000.snappy.parquet.crc",
                                                                     "/works/part-00000.c000.snappy.parquet")])
            self.assertEqual(d["equalOnlyAfterNormalization"], [sp + rid + "/jsonl/works/part-00000.jsonl"])
            self.assertEqual(d["equalOnlyAfterMask"], ["hadoop/out/snapshot-2026-11-20/run-00000000000000000000000000000001/_run-manifest.json"])
            self.assertEqual((d["missingInReplay"], d["extraInReplay"]), ([], []))
        self.assertEqual(sorted(os.listdir(os.path.join(self.root, "target"))), ["experiments", "p16-local-preflight", "spark-config"])
        # the later freeze of this layout (freeze_stage_b.py)
        frz = os.path.join(self.root, "target", "frz")
        f = subprocess.run([sys.executable, "-I", os.path.join(self.suite, "freeze_stage_b.py"), "--root", self.root, "--out", frz,
                            "--run", "p16-replay=" + out] + [x for n in ("1", "2") for d in ("hadoop/", "er/", "spark/b-local-checkpoint/", "spark/checkpoints/")
                                                             for x in ("--local-only", "p16-replay:replay-%s/%s" % (n, d))],
                           capture_output=True, text=True)
        self.assertEqual(f.returncode, 0, f.stderr)
        self.assertTrue(os.path.isfile(os.path.join(frz, "p16-replay/raw/determinism-replay-1/determinism-replay.json")))
        self.assertTrue(os.path.isfile(os.path.join(frz, "p16-replay/raw/replay-1/logs/stages.jsonl")))
        self.assertFalse(os.path.exists(os.path.join(frz, "p16-replay/raw/replay-1/spark/b-local-checkpoint")))

    def test_failed_replays_fail_every_comparison_step(self):
        p, run, steps, out = self.replays_only(FAKE_FAIL="LocalRun")
        self.assertEqual((p.returncode, run["status"]), (1, "FAILED"))
        self.assertEqual(steps, {"replay-1": 1, "determinism-replay-1": 2, "replay-2": 1, "determinism-replay-2": 2})

    def test_a_failing_shasum_fails_the_wrapper(self):
        helpers.executable(os.path.join(self.bin, "shasum"),
                           '#!/usr/bin/env bash\n[[ "${!#}" == ./counters.json ]] && exit 1\nexec %s "$@"\n' % shutil.which("shasum"))
        p, run, steps, out = self.replays_only()
        self.assertEqual((p.returncode, set(steps.values())), (1, {0}))
        self.assertIn("NOT sealed", p.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "SHA256SUMS")))

    def test_an_unknown_only_value_is_refused(self):
        p = subprocess.run([os.path.join(self.suite, "run_p16_evaluation.sh"), "--suite", "x", "--suite-sha256", "0" * 64, "--only", "suite"],
                           capture_output=True, text=True, env=self.env(SC_EXPERIMENT_OUTPUT_DIR=self.root))
        self.assertEqual(p.returncode, 2)
        self.assertIn("--only", p.stderr)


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
