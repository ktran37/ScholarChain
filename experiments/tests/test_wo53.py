"""P15-WO-53 follow-ups (after Experiments A to F; the stack is torn down, so the stage_run chain rule no longer
constrains experiments/**). No committed evidence or manifest is changed; these tests read them.

1. stage_run's input-checksum check (experiment-pipeline/4): a head-object read that FAILS (exit code != 0, or
   output that is not a JSON object) is refused as "N staged input(s) could not be read (first: <key>; <stderr
   head>); refusing" and listed under "unreadable" in stages/<stage>/input-checksum-check.json; a checksum that
   differs is still refused as "changed" and listed under "differences". Before, B4-r1's 16 reads that failed on
   an expired session (exit 255) were reported as "16 staged input(s) changed since the earlier stages"
   (docs/agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r1/raw-run-01; reviews P15-WO-46, WO-47).
2. The vector ledger (experiment-vector-ledger/3) reads B's NESTED redacted copies
   (verification/experiments/<id>/raw-run-NN/) as well as the FLAT ones of A, C, D, E and F
   (verification/experiments/<id>/), counts a raw dir and its redacted copy once, and excuses a run record's missing
   raw dir only with THAT raw dir's copy (P15-WO-46 review finding 3).
3. The source-line citations of the B4 retry manifests (p15-b4-loader-50k-r1, -r2, -r3; P15-WO-47 review finding 2)
   are checked twice: at the commit that added each manifest (what the citation meant when it was written), and in
   the working tree (as they stand). Stale citations, documented here and in CITATIONS (the manifests are frozen
   and not edited):
     LoadModel.scala:511 (r1)        wrong when written: at 2fc9483 line 511 is "@param leaseSeconds"; the cited
                                     text was at 517. At 45b644d it is at 556.
     LoadModel.scala:517 (r2, r3)    right when written; moved by the WO-48/WO-50 storage edits (556 at 45b644d).
     LoadModel.scala:582-583 (r3)    right when written; moved (statusPolls/statusPollMillis at 628-629 at 45b644d).
     RunLoader.scala:1571-1588 (r3)  right when written; the FAILED branch was rewritten by WO-48 (storage-loader/13:
                                     the failure is recorded in its own step first); now `failed(s)` (1614 at
                                     45b644d) and its RESUME resubmission (1736 at 45b644d).
     RunLoader.scala:1571-1623 (r3)  right when written; moved with the poll and resume code.
     RunLoader.scala:1617 (r3)       right when written; moved (1749 at 45b644d).
     RunLoader.scala:2404-2416 (r3)  right when written; moved (register, 2554-2566 at 45b644d).
     stage_run.py:513-516 (r2, r3)   right when written; the behaviour it describes (a failed read counted as a
                                     difference) is REMOVED by this work order (item 1).
   Still current: RunOrder.scala:45-64 and :51 (r1, r2, r3), scripts/run-experiment.sh:141 (r2, r3).
   The working-tree check of a stale citation asserts that the cited lines no longer hold the cited text and that
   the text (or, where WO-48 rewrote it, its successor) still exists exactly once in the file, found by content, so
   a later line move does not break it; a CURRENT citation that moves fails here and must be reclassified.

Offline: fakes only, no AWS. Item 3 runs `git show <commit>:<path>` (read-only) on this repository.
"""

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import types
import unittest

import helpers
from test_stages import StageBase

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402
import sc_experiment as E  # noqa: E402
import sc_vectors  # noqa: E402

VERIFICATION = os.path.join("docs", "agent-runs", "phase-15", "verification", "experiments")
R1_EVIDENCE = os.path.join(helpers.REPO, VERIFICATION, "p15-b4-loader-50k-r1", "raw-run-01")
EXPIRED = "Your session has expired. Please reauthenticate using 'aws login'."
B_SPARK_RUN = "run-6754312695924b7e3721448d02a21ed1"
A_SPARK_RUN = "run-f0ef773361c316dad065439b2b9875f1"


def r1_evidence(name):
    with open(os.path.join(R1_EVIDENCE, *name.split("/")), "r", encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()] if name.endswith(".jsonl") else json.load(f)


def fail_head(sb, key, rc, stderr):
    sb.aws(os.path.join("head", key.replace("/", "__") + ".error.json"), {"exitCode": rc, "stderr": stderr})


# ----------------------------------------------------------------------------------------------- item 1
class UnreadableInputTest(StageBase):
    """The er stage re-reads the hadoop stage's two staged inputs (test_stages.StageBase)."""

    def er(self):
        self.chain(1)
        n = len(self.scripts())
        r, d = self.stage(1)
        chk = os.path.join(d, "stages", "er", "input-checksum-check.json")
        return r, d, (helpers.load_json(chk) if os.path.exists(chk) else None), n

    def keys(self):
        return sorted(self.hadoop_inputs)

    def test_failed_reads_are_refused_as_unreadable_not_as_changed(self):
        stderr = r1_evidence("aws-calls.jsonl")[0]["stderrHead"]  # B4-r1's own stderr, exit 255
        self.assertIn(EXPIRED, stderr)
        for k in self.keys():
            fail_head(self.sb, k, 255, stderr)
        r, d, chk, n = self.er()
        out = r.stdout + r.stderr
        self.assertEqual(r.returncode, 3, out)
        self.assertIn("2 staged input(s) could not be read (first: %s; aws: [ERROR]: %s); refusing" % (self.keys()[0], EXPIRED),
                      out)
        self.assertNotIn("changed since the earlier stages", out)
        self.assertEqual(chk, {"compared": 2, "read": 0, "differences": [],
                               "unreadable": [{"key": k, "recorded": self.hadoop_inputs[k], "exitCode": 255,
                                               "stderrHead": stderr} for k in self.keys()]})
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("could not be read", res["failure"])
        self.assertEqual(res["inputChecksumCheck"], "not recorded")
        self.assertEqual(res["pipelineVersion"], "experiment-pipeline/4")
        self.assertEqual(len(self.scripts()), n)  # refused before any script ran

    def test_a_not_found_read_is_unreadable_with_its_exit_code(self):
        os.remove(os.path.join(self.sb.aws_dir, "head", self.keys()[1].replace("/", "__") + ".json"))
        r, d, chk, n = self.er()
        self.assertEqual(r.returncode, 3)
        self.assertIn("1 staged input(s) could not be read (first: %s; An error occurred (404)" % self.keys()[1],
                      r.stdout + r.stderr)
        self.assertEqual((chk["read"], chk["differences"]), (1, []))
        self.assertEqual([(u["key"], u["exitCode"]) for u in chk["unreadable"]], [(self.keys()[1], 254)])

    def test_output_that_is_not_json_is_unreadable(self):
        with open(os.path.join(self.sb.aws_dir, "head", self.keys()[0].replace("/", "__") + ".json"), "w") as f:
            f.write("not json")
        r, d, chk, n = self.er()
        self.assertEqual(r.returncode, 3)
        self.assertIn("1 staged input(s) could not be read", r.stdout + r.stderr)
        self.assertEqual(chk["unreadable"], [{"key": self.keys()[0], "recorded": self.hadoop_inputs[self.keys()[0]],
                                              "exitCode": 0, "stderrHead": "head-object output is not a JSON object"}])

    def test_one_unreadable_and_one_changed_are_both_reported_apart(self):
        bad, changed = self.keys()
        fail_head(self.sb, bad, 255, "\naws: [ERROR]: %s\n" % EXPIRED)
        self.sb.aws(os.path.join("head", changed.replace("/", "__") + ".json"), {"ContentLength": 1, "ChecksumSHA256": "X" * 43 + "="})
        r, d, chk, n = self.er()
        out = r.stdout + r.stderr
        self.assertEqual(r.returncode, 3)
        self.assertIn("1 staged input(s) could not be read (first: %s;" % bad, out)
        self.assertIn("1 staged input(s) changed since the earlier stages (first: %s)" % changed, out)
        self.assertEqual(chk["read"], 1)
        self.assertEqual(chk["differences"], [{"key": changed, "recorded": self.hadoop_inputs[changed], "now": "X" * 43 + "="}])
        self.assertEqual([u["key"] for u in chk["unreadable"]], [bad])
        self.assertEqual(len(self.scripts()), n)

    def test_a_changed_input_is_still_a_difference_and_nothing_is_unreadable(self):
        k = self.keys()[1]
        self.sb.aws(os.path.join("head", k.replace("/", "__") + ".json"), {"ContentLength": 1, "ChecksumSHA256": "X" * 43 + "="})
        r, d, chk, n = self.er()
        out = r.stdout + r.stderr
        self.assertEqual(r.returncode, 3)
        self.assertIn("1 staged input(s) changed since the earlier stages (first: %s)" % k, out)
        self.assertNotIn("could not be read", out)
        self.assertEqual((chk["compared"], chk["read"], len(chk["differences"]), chk["unreadable"]), (2, 2, 1, []))

    def test_equal_inputs_pass_with_nothing_unreadable(self):
        r, d, chk, n = self.er()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(chk, {"compared": 2, "read": 2, "differences": [], "unreadable": []})
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["inputChecksumCheck"], "equal (2 inputs)")


class R1ReplayTest(unittest.TestCase):
    """B4-r1's 16 reads, replayed from its committed redacted evidence through verify_inputs_unchanged (in-process,
    fake tools and store): today they are 16 unreadable inputs and 0 differences. The committed file is not changed."""

    def test_the_r1_reads_are_unreadable_not_changed(self):
        old = r1_evidence("stages/loader/input-checksum-check.json")
        self.assertEqual((old["compared"], len(old["differences"])), (16, 16))  # as the old rule wrote it, kept
        recorded = {x["key"]: x["recorded"] for x in old["differences"]}
        calls = {c["args"][c["args"].index("--key") + 1]: c for c in r1_evidence("aws-calls.jsonl")}
        self.assertEqual(sorted(calls), sorted(recorded))
        written = {}

        class Tools:
            last_call = None

            def aws_read(self, service, op, args):
                c = calls[args[args.index("--key") + 1]]
                self.last_call = {"exitCode": c["exitCode"], "stderrHead": c["stderrHead"]}
                return c["exitCode"], None

        st = types.SimpleNamespace(input_checksums=recorded, ctx=types.SimpleNamespace(offline_test=False),
                                   tf={"bucket_names": {"artifact": "artifact"}}, tools=Tools(),
                                   store=types.SimpleNamespace(write_json=written.__setitem__),
                                   a=types.SimpleNamespace(stage="loader"), checksum_check="not recorded")
        with self.assertRaises(E.ExperimentError) as cm:
            stage_run.Stage.verify_inputs_unchanged(st)
        msg = str(cm.exception)
        self.assertEqual(msg, "16 staged input(s) could not be read (first: bounded-run/course/inputs/bootstrap/fetch-dtd.sh; "
                              "aws: [ERROR]: %s); refusing: an unread checksum is not a comparison" % EXPIRED)
        doc = written["stages/loader/input-checksum-check.json"]
        self.assertEqual((doc["compared"], doc["read"], doc["differences"]), (16, 0, []))
        self.assertEqual(sorted(u["key"] for u in doc["unreadable"]), sorted(recorded))
        self.assertEqual({u["exitCode"] for u in doc["unreadable"]}, {255})
        self.assertEqual(st.checksum_check, "not recorded")


# ----------------------------------------------------------------------------------------------- item 2
class NestedRedactedCopyLedgerTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-wo53-ledger-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def run_dir(self, rel, files):
        d = os.path.join(self.root, *rel.split("/"))
        os.makedirs(d)
        for name, doc in files.items():
            with open(os.path.join(d, name), "w") as f:
                json.dump(doc, f)
        return d

    def loader_pass(self, rel, eid, spark_run, cap, put, started):
        return self.run_dir(rel, {
            "run-context.json": {"experimentId": eid, "startedAt": started},
            "stage-result.json": {"stage": "loader", "ids": {"sparkRunId": spark_run} if spark_run else {},
                                  "window": {"start": started}, "effectiveVectorCap": cap, "finishedAt": started},
            "collected-summary.json": {"loader": {"counters": {"portVectorsPut": put, "vectorCap": cap,
                                                               "vectorsWithheldByCap": 0}}}})

    def b4(self, raw=True, copy=True, run="raw-run-01"):
        args = ("p15-b4-loader-50k", B_SPARK_RUN, 8397, 8397, "2026-11-22T15:48:08.895Z")
        if raw:
            self.loader_pass("target/experiments/p15-b4-loader-50k/%s" % run, *args)
        if copy:
            self.loader_pass("%s/p15-b4-loader-50k/%s" % (VERIFICATION.replace(os.sep, "/"), run), *args)

    def f_run(self, raw=True, copy=True):
        files = {"run-context.json": {"experimentId": "p15-f-failure-recovery", "startedAt": "2026-11-21T23:26:16.522Z"},
                 "summary.json": {"schema": "experiment-f-summary-v1", "observedWorkerTotals": {"written": 3}}}
        if raw:
            self.run_dir("target/experiments/p15-f-failure-recovery/raw-run-01", files)
        if copy:
            self.run_dir("%s/p15-f-failure-recovery" % VERIFICATION.replace(os.sep, "/"), files)

    def record(self, eid, out_rel, stamp="20261122T154808Z"):
        d = os.path.join(self.root, "target", "experiments", eid, stamp)
        os.makedirs(d)
        with open(os.path.join(d, "run-record.json"), "w") as f:
            json.dump({"experimentId": eid, "outputDir": out_rel}, f)

    def test_a_nested_copy_is_counted_when_its_raw_dir_is_gone(self):
        self.b4(raw=False)
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 8397)
        self.assertEqual(led["ledgerVersion"], "experiment-vector-ledger/3")
        self.assertEqual([(r["dir"], r["run"]) for r in led["runs"]],
                         [(os.path.join(VERIFICATION, "p15-b4-loader-50k", "raw-run-01"), ["loader-run", B_SPARK_RUN])])
        self.assertEqual(sc_vectors.pinned_cap(self.root, B_SPARK_RUN), 8397)
        self.assertEqual(sc_vectors.writing_pass(self.root, B_SPARK_RUN)["portVectorsPut"], 8397)

    def test_a_raw_dir_and_its_nested_copy_count_once(self):
        self.b4()
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 8397)
        self.assertEqual(len(led["runs"]), 1)

    def test_flat_and_nested_copies_are_both_read_and_each_run_counts_once(self):
        self.b4()
        self.f_run()
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 8400)
        shutil.rmtree(os.path.join(self.root, "target"))  # an `sbt clean`: only the committed copies are left
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 8400)
        self.assertEqual(sorted(r["dir"] for r in led["runs"]),
                         sorted([os.path.join(VERIFICATION, "p15-b4-loader-50k", "raw-run-01"),
                                 os.path.join(VERIFICATION, "p15-f-failure-recovery")]))

    def test_a_container_of_nested_copies_is_not_itself_a_run(self):
        self.b4(raw=False)
        dirs = [os.path.relpath(d, self.root) for d in sc_vectors.run_dirs(self.root)]
        self.assertEqual(dirs, [os.path.join(VERIFICATION, "p15-b4-loader-50k", "raw-run-01")])

    def test_a_missing_raw_dir_is_excused_only_by_its_own_nested_copy(self):
        self.b4(raw=False, run="raw-run-02")  # a copy of ANOTHER raw run of the same experiment
        self.record("p15-b4-loader-50k", "target/experiments/p15-b4-loader-50k/raw-run-01")
        self.assertEqual(sc_vectors.missing_raw_dirs(self.root), ["target/experiments/p15-b4-loader-50k/raw-run-01"])
        with self.assertRaises(E.ExperimentError) as cm:
            sc_vectors.ledger(self.root)
        self.assertIn("target/experiments/p15-b4-loader-50k/raw-run-01", str(cm.exception))
        self.b4(raw=False, copy=True)  # its own copy, raw-run-01
        self.assertEqual(sc_vectors.missing_raw_dirs(self.root), [])
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 8397)

    def test_a_flat_copy_still_excuses_its_experiment(self):
        self.f_run(raw=False)
        self.record("p15-f-failure-recovery", "target/experiments/p15-f-failure-recovery/raw-run-01")
        self.assertEqual(sc_vectors.missing_raw_dirs(self.root), [])
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 3)

    def test_a_loader_pass_without_a_spark_run_and_its_copy_count_once(self):
        args = ("p15-x-loader", None, 500, 500, "2026-11-22T10:00:00.000Z")
        self.loader_pass("target/experiments/p15-x-loader/raw-run-01", *args)
        self.loader_pass("%s/p15-x-loader" % VERIFICATION.replace(os.sep, "/"), *args)
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 500)
        self.assertEqual([r["run"] for r in led["runs"]], [["loader-pass", "p15-x-loader", "2026-11-22T10:00:00.000Z"]])

    def test_the_committed_copies_alone_count_b4(self):
        """The repository's committed redacted copies only (as after a full `sbt clean`), linked into a sandbox:
        B4's nested copy is counted at its cap 8,397. 9,700 = A 1,000 + B 8,397 + C-r3 300 + F 3; C-r2's 300 counts
        only when its redacted copy exists (P15-WO-55: the orchestrator wrote it under verification/, not yet
        committed when this was written), so the sum is 9,700 without it and 10,000 with it."""
        os.makedirs(os.path.join(self.root, "docs", "agent-runs", "phase-15", "verification"))
        os.symlink(os.path.join(helpers.REPO, VERIFICATION), os.path.join(self.root, VERIFICATION))
        led = sc_vectors.ledger(self.root)
        by_run = {tuple(r["run"]): r for r in led["runs"]}
        self.assertEqual(by_run[("loader-run", B_SPARK_RUN)]["vectors"], 8397)
        self.assertTrue(by_run[("loader-run", B_SPARK_RUN)]["dir"].startswith(
            os.path.join(VERIFICATION, "p15-b4-loader-50k")) and "raw-run-" in by_run[("loader-run", B_SPARK_RUN)]["dir"])
        self.assertEqual(by_run[("loader-run", A_SPARK_RUN)]["vectors"], 1000)
        c_r2 = os.path.isdir(os.path.join(helpers.REPO, VERIFICATION, "p15-c-embedding-backlog-r2"))
        self.assertEqual(led["used"], 9700 + (300 if c_r2 else 0))


# ----------------------------------------------------------------------------------------------- item 3
LOAD = "modules/storage/src/main/scala/org/scholarchain/storage/load/"
PATHS = {"LoadModel.scala": LOAD + "LoadModel.scala", "RunLoader.scala": LOAD + "RunLoader.scala",
         "RunOrder.scala": LOAD + "RunOrder.scala", "stage_run.py": "experiments/pipeline/stage_run.py",
         "run-experiment.sh": "scripts/run-experiment.sh"}
# the commit that added each frozen manifest (git log --diff-filter=A); the manifest is unchanged since
ADDED = {"p15-b4-loader-50k-r1": "2fc9483", "p15-b4-loader-50k-r2": "e10a978", "p15-b4-loader-50k-r3": "0dc8b94"}
PENDING = "a pending load leaves the run PARTIAL; the next pass asks again"
SUBMITTED_POLL = 'case RunLedger.Submitted => poll(e.loadId.get, resubmitted = false, "")'
OLD_READ = 'got = (h or {}).get("ChecksumSHA256") if rc == 0 else None'
# citation -> (text the cited lines held when written, status in the working tree, text found there by content)
#   current: the cited lines still hold the text; stale: they do not, and each "now" text occurs once in the file;
#   removed: the "now" texts occur nowhere in the file (the cited behaviour is gone)
CITATIONS = {
    "LoadModel.scala:511": ([PENDING], "stale", [PENDING]),
    "LoadModel.scala:517": ([PENDING], "stale", [PENDING]),
    "LoadModel.scala:582-583": (["statusPolls: Int = 1,", "statusPollMillis: Long = 10000,"], "stale",
                                ["statusPolls: Int = 1,", "statusPollMillis: Long = 10000,"]),
    "RunLoader.scala:1571-1588": (["case GraphLoadState.FAILED =>", 'Neptune FAILED: $errors',
                                   'else submit(LoadMode.RESUME, s"resubmitted after load $id FAILED: $errors")'], "stale",
                                  ["case GraphLoadState.FAILED => outcome = Some(failed(s))",
                                   'submit(LoadMode.RESUME, s"resubmitted after load $id FAILED (RunLedger $fstep)")']),
    "RunLoader.scala:1571-1623": (["case GraphLoadState.FAILED =>", SUBMITTED_POLL, 'case Right(_) => submit(LoadMode.NEW, "")'],
                                  "stale", ["case GraphLoadState.FAILED => outcome = Some(failed(s))", SUBMITTED_POLL]),
    "RunLoader.scala:1617": ([SUBMITTED_POLL], "stale", [SUBMITTED_POLL]),
    "RunLoader.scala:2404-2416": (["completed load, both retried on transient errors",
                                   "private def register(m: RunManifests, result: LoadReport)", "S3Layout.loadReport("],
                                  "stale", ["private def register(m: RunManifests, result: LoadReport)"]),
    "RunOrder.scala:45-64": (["def mayLoad(", "if (candidateRunId == currentRunId) Right(())", "is older than run"],
                             "current", None),
    "RunOrder.scala:51": (["if (candidateRunId == currentRunId) Right(())"], "current", None),
    "stage_run.py:513-516": (['self.tools.aws_read("s3api", "head-object"', OLD_READ, "if got != want:",
                              'diffs.append({"key": key, "recorded": want, "now": got or NOT_RECORDED})'], "removed",
                             [OLD_READ]),
    "run-experiment.sh:141": (["is not empty; raw results are never overwritten"], "current", None),
}
# r1's :511 was already wrong when written: the text was at 517 at 2fc9483
WRONG_WHEN_WRITTEN = {("p15-b4-loader-50k-r1", "LoadModel.scala:511"): 517}
EXPECTED = {
    "p15-b4-loader-50k-r1": {"LoadModel.scala:511", "RunOrder.scala:45-64", "RunOrder.scala:51"},
    "p15-b4-loader-50k-r2": {"LoadModel.scala:517", "RunOrder.scala:45-64", "RunOrder.scala:51", "stage_run.py:513-516",
                             "run-experiment.sh:141"},
    "p15-b4-loader-50k-r3": {"LoadModel.scala:517", "LoadModel.scala:582-583", "RunLoader.scala:1571-1588",
                             "RunLoader.scala:1571-1623", "RunLoader.scala:1617", "RunLoader.scala:2404-2416",
                             "RunOrder.scala:45-64", "RunOrder.scala:51", "stage_run.py:513-516", "run-experiment.sh:141"},
}
CITE_RE = re.compile(r"\b([A-Za-z_][A-Za-z0-9_\-]*\.(?:scala|py|sh)):([0-9]+)(?:-([0-9]+))?")


def manifest_text(mid):
    with open(os.path.join(helpers.SCRIPTS_EXPERIMENTS, mid, "manifest.json"), "r", encoding="utf-8") as f:
        return f.read()


def citations(mid):
    return {m.group(0) for m in CITE_RE.finditer(manifest_text(mid))}


def span(cite):
    name, lines = cite.split(":")
    lo, _, hi = lines.partition("-")
    return name, int(lo), int(hi or lo)


def git_show(sha, rel):
    p = subprocess.run(["git", "-C", helpers.REPO, "show", "%s:%s" % (sha, rel)], capture_output=True, text=True,
                       stdin=subprocess.DEVNULL, timeout=60)
    if p.returncode != 0:
        raise AssertionError("git show %s:%s failed (exit %d): %s" % (sha, rel, p.returncode, p.stderr.strip()))
    return p.stdout


def tree_text(name):
    base = helpers.SCRIPTS_ROOT if PATHS[name].startswith("experiments/") else helpers.REPO
    with open(os.path.join(base, *PATHS[name].split("/")), "r", encoding="utf-8") as f:
        return f.read()


def lines_of(text, lo, hi):
    return "\n".join(text.split("\n")[lo - 1:hi])


class CitationTest(unittest.TestCase):
    def test_every_line_citation_of_the_b4_retry_manifests_is_in_the_table(self):
        for mid, want in EXPECTED.items():
            self.assertEqual(citations(mid), want, mid)
            self.assertIn("retryReason", json.loads(manifest_text(mid))["resourceLimits"])
        self.assertEqual(set(CITATIONS), set().union(*EXPECTED.values()))

    def test_the_manifests_are_the_ones_committed_by_their_adding_commit(self):
        for mid, sha in ADDED.items():
            self.assertEqual(git_show(sha, "experiments/%s/manifest.json" % mid), manifest_text(mid), mid)

    def test_each_citation_held_its_text_when_written(self):
        for mid, sha in ADDED.items():
            for cite in sorted(citations(mid)):
                name, lo, hi = span(cite)
                then, _, _ = CITATIONS[cite]
                text = git_show(sha, PATHS[name])
                wrong = WRONG_WHEN_WRITTEN.get((mid, cite))
                if wrong:
                    for t in then:
                        self.assertNotIn(t, lines_of(text, lo, hi), "%s %s" % (mid, cite))
                        self.assertIn(t, lines_of(text, wrong, wrong), "%s %s" % (mid, cite))
                    continue
                for t in then:
                    self.assertIn(t, lines_of(text, lo, hi), "%s %s at %s: %r" % (mid, cite, sha, t))

    def test_each_citation_as_it_stands_in_the_working_tree(self):
        for cite, (then, status, now) in sorted(CITATIONS.items()):
            name, lo, hi = span(cite)
            text = tree_text(name)
            cited = lines_of(text, lo, hi)
            if status == "current":
                for t in then:
                    self.assertIn(t, cited, "%s is no longer current: %r is not at those lines" % (cite, t))
                continue
            self.assertFalse(all(t in cited for t in then), "%s is listed %s but its lines hold the cited text" % (cite, status))
            for t in now:
                if status == "stale":
                    self.assertEqual(text.count(t), 1, "%s: %r should occur once in %s" % (cite, t, PATHS[name]))
                else:
                    self.assertEqual(text.count(t), 0, "%s: %r should be gone from %s" % (cite, t, PATHS[name]))


if __name__ == "__main__":
    unittest.main()
