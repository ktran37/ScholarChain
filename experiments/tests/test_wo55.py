"""P15-WO-55: redaction of a raw directory the runner left unsealed (--no-raw-sums), derived tables
and plots experiment-derive/2 (E modes.csv, D/E/capacity plots, UTC timestamps), account-ID
masking with a fail-closed check in every derived output (derived_output.py, combine_stages.py
experiment-combine/2), and the one-command reproducible derived set (derive_all.py). Offline;
synthetic raw inputs only (the account ID below is not a real one)."""

import hashlib
import importlib
import json
import os
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest

import helpers

DERIVE = os.path.join(helpers.SCRIPTS_EXPERIMENTS, "derive")
REDACT = os.path.join(DERIVE, "redact_raw.py")
TABLES = os.path.join(DERIVE, "derive_tables.py")
ALL = os.path.join(DERIVE, "derive_all.py")
COMBINE = os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py")
ACCT = "123456789012"   # synthetic account ID
ACCT2 = "210987654321"  # a second synthetic account ID (cross-run sweep)
METRIC = 987654321098   # a 12-digit metric value that must stay
NOTE = "raw SHA256SUMS absent (runner cut off); sums computed at redaction time"


def derive_module(name):
    if DERIVE not in sys.path:
        sys.path.insert(0, DERIVE)
    sys.modules.pop(name, None)
    return importlib.import_module(name)


def write(root, rel, data):
    p = os.path.join(root, *rel.split("/"))
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w" if isinstance(data, str) else "wb") as f:
        f.write(data)
    return p


def write_json(root, rel, obj):
    return write(root, rel, json.dumps(obj, indent=2) + "\n")


def seal(root):
    """A SHA256SUMS over every file under root, as the runner writes it."""
    lines = []
    for d, dirs, files in os.walk(root):
        dirs.sort()
        for n in sorted(files):
            p = os.path.join(d, n)
            with open(p, "rb") as f:
                lines.append("%s  %s\n" % (hashlib.sha256(f.read()).hexdigest(), os.path.relpath(p, root)))
    write(root, "SHA256SUMS", "".join(sorted(lines, key=lambda x: x.split("  ", 1)[1])))


def snapshot(root):
    out = {}
    for d, dirs, files in os.walk(root):
        for n in dirs + files:
            p = os.path.join(d, n)
            st = os.lstat(p)
            data = b""
            if stat.S_ISREG(st.st_mode):
                with open(p, "rb") as f:
                    data = f.read()
            out[os.path.relpath(p, root)] = (st.st_mode, st.st_mtime_ns, st.st_size, hashlib.sha256(data).hexdigest())
    return out


def tree_bytes(root):
    out = {}
    for d, dirs, files in os.walk(root):
        for n in files:
            p = os.path.join(d, n)
            with open(p, "rb") as f:
                out[os.path.relpath(p, root)] = f.read()
    return out


def capacity_doc(group="if-CORE1"):
    tl = [{"at": "2026-11-21T20:30:00.500000-06:00", "event": "requested", "group": group, "market": "ON_DEMAND",
           "instancesRequestedOrRunning": 1, "instancesRunning": 0},
          {"at": "2026-11-21T20:33:10.250000-06:00", "event": "provisioned", "group": group, "market": "ON_DEMAND",
           "instancesRequestedOrRunning": 1, "instancesRunning": 1},
          {"at": "2026-11-22T02:40:00Z", "event": "released", "group": group, "market": "ON_DEMAND",
           "instancesRequestedOrRunning": 0, "instancesRunning": 0}]
    return {"hadoopCluster": {"capacity": {"timeline": tl, "instances": [], "peakInstancesRunning": 1}},
            "hadoop": {"workCounters": {"MB_MILLIS_MAPS": METRIC}}}


D_SUMMARY = {"schema": "experiment-d-summary-v1", "perLevel": {
    str(c): {"queries": 10 * c, "answered": 10 * c, "errorRate": 0.0,
             "endToEndMs": {"p50": 1000 * c, "p95": 1500 * c, "p99": 2000 * c},
             "throughputQueriesPerSecond": 0.1 * c, "llmSynthesisMs": {"p95": 900}, "vectorQueryMs": {"p95": 300},
             "neptuneGraphCallsMs": {"p95": 400}} for c in (1, 3, 5)}}


def e_mode(r, h):
    return {"queries": 4, "recall": r, "hitRate": h, "mrr": h, "recall@5": r, "recall@10": r, "precision@5": 0.2,
            "precision@10": 0.1, "ndcg@5": 0.5, "ndcg@10": 0.5}


E_SUMMARY = {"schema": "experiment-e-summary-v3", "version": "experiment-retrieval-modes/5",
             "aggregate": {"graph-style": {"fused": e_mode(1.0, 1.0), "vectors-only": e_mode(0.25, 0.5),
                                           "graph-only": e_mode(0.75, 1.0)},
                           "text-style": {"graph-only": e_mode(0.0, 0.0), "vectors-only": e_mode("not recorded", 0.0),
                                          "fused": e_mode(0.0, 0.0)},
                           "unsupported": {"queries": 3, "abstained": 2, "withClaims": 1, "abstentionNotRecorded": 0}},
             "answeredByGroup": {"graph-style": {"queries": 4, "answered": 3, "abstained": 1},
                                 "text-style": {"queries": 4, "answered": 0, "abstained": 4}}}


class Tmp(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="sc-exp-wo55-")

    def tearDown(self):
        for d, dirs, files in os.walk(self.tmp):
            for n in dirs + files:
                try:
                    os.chmod(os.path.join(d, n), 0o755)
                except OSError:
                    pass
        shutil.rmtree(self.tmp, ignore_errors=True)


# ------------------------------------------------------------------ 1. redact_raw.py --no-raw-sums
class RedactNoRawSumsTest(Tmp):
    def setUp(self):
        super().setUp()
        self.raw = os.path.join(self.tmp, "raw")
        write_json(self.raw, "run-context.json", {"experimentId": "p15-c-embedding-backlog"})
        write(self.raw, "samples.jsonl", "".join(json.dumps({"at": "2026-11-21T18:0%d:00Z" % i, "visible": METRIC + i,
                                                             "queue": "arn:aws:sqs:us-east-1:%s:q" % ACCT}) + "\n"
                                                 for i in range(3)))
        write(self.raw, "aws-calls.jsonl", json.dumps({"args": ["--queue-url", "https://sqs.us-east-1.amazonaws.com/%s/q"
                                                                % ACCT], "privateIp": "10.0.1.2"}) + "\n")
        write(self.raw, "sub/sent.jsonl", json.dumps({"n": 1, "owner": ACCT}) + "\n")
        self.runner = os.path.join(self.tmp, "runner")
        write(self.runner, "command.log", "2026-11-21T17:56:56Z started for account %s\n" % ACCT)
        self.out = os.path.join(self.tmp, "out")

    def run_redact(self, *extra, out=None):
        return subprocess.run([sys.executable, "-I", REDACT, "--raw", self.raw, "--out", out or self.out] + list(extra),
                              capture_output=True, text=True)

    def test_unsealed_raw_is_redacted_with_the_note_and_the_raw_dir_is_unchanged(self):
        before = snapshot(self.raw)
        r = self.run_redact("--runner-dir", self.runner, "--no-raw-sums")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("NOTE: " + NOTE, r.stdout)
        self.assertEqual(snapshot(self.raw), before)
        idx = json.loads(helpers.read_bytes(os.path.join(self.out, "REDACTION-INDEX.json")))
        self.assertEqual(idx["rawSha256Sums"], NOTE)
        self.assertEqual(sorted(idx["files"]), ["aws-calls.jsonl", "run-context.json", "runner/command.log",
                                                "samples.jsonl", "sub/sent.jsonl"])
        self.assertTrue(all(e["valueCheckPassed"] for e in idx["files"].values()))
        unred = helpers.read_bytes(os.path.join(self.out, "UNREDACTED-SHA256SUMS")).decode()
        h = hashlib.sha256(helpers.read_bytes(os.path.join(self.raw, "samples.jsonl"))).hexdigest()
        self.assertIn("%s  samples.jsonl\n" % h, unred)
        for rel, data in tree_bytes(self.out).items():
            self.assertNotIn(ACCT.encode(), data, rel)
        samples = [json.loads(x) for x in helpers.read_bytes(os.path.join(self.out, "samples.jsonl")).decode().splitlines()]
        self.assertEqual([s["visible"] for s in samples], [METRIC, METRIC + 1, METRIC + 2])

    def test_default_mode_without_sums_still_stops_and_writes_nothing(self):
        r = self.run_redact()
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("FileNotFoundError", r.stderr)
        self.assertFalse(os.path.exists(self.out))

    def test_default_mode_index_has_no_note(self):
        seal(self.raw)
        r = self.run_redact()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertNotIn("rawSha256Sums", json.loads(helpers.read_bytes(os.path.join(self.out, "REDACTION-INDEX.json"))))
        self.assertNotIn("NOTE:", r.stdout)

    def test_flag_refuses_a_sealed_raw_dir(self):
        seal(self.raw)
        r = self.run_redact("--no-raw-sums")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("use the default mode", r.stderr)
        self.assertFalse(os.path.exists(self.out))

    def test_flag_refuses_an_out_inside_the_raw_dir(self):
        before = snapshot(self.raw)
        r = self.run_redact("--no-raw-sums", out=os.path.join(self.raw, "redacted"))
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("inside --raw", r.stderr)
        self.assertEqual(snapshot(self.raw), before)

    def test_flag_refuses_a_symlink(self):
        os.symlink(os.path.join(self.runner, "command.log"), os.path.join(self.raw, "link.log"))
        r = self.run_redact("--no-raw-sums")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("not a regular file", r.stderr)

    def test_value_checks_still_fail_closed_in_the_flag_mode(self):
        write(self.raw, "versions.json", json.dumps({"version": "1.2.3.4"}))
        r = self.run_redact("--no-raw-sums")
        self.assertEqual(r.returncode, 1)
        idx = json.loads(helpers.read_bytes(os.path.join(self.out, "REDACTION-INDEX.json")))
        self.assertFalse(idx["files"]["versions.json"]["valueCheckPassed"])

    def test_a_raw_file_that_changes_during_redaction_is_refused_before_the_index(self):
        R = derive_module("redact_raw")
        orig, hit = R.redact_text, []

        def changing(text, accounts=()):
            if not hit:
                hit.append(1)
                with open(os.path.join(self.raw, "samples.jsonl"), "a") as f:
                    f.write("{}\n")
            return orig(text, accounts)

        R.redact_text = changing
        argv = sys.argv
        sys.argv = ["redact_raw.py", "--raw", self.raw, "--out", self.out, "--no-raw-sums"]
        try:
            with self.assertRaises(SystemExit) as cm:
                R.main()
        finally:
            sys.argv = argv
            R.redact_text = orig
        self.assertIn("changed while it was redacted", str(cm.exception.code))
        self.assertFalse(os.path.exists(os.path.join(self.out, "REDACTION-INDEX.json")))


# ------------------------------------------------------------------ 2/3. derived_output.py
class DerivedOutputUnitTest(unittest.TestCase):
    def setUp(self):
        self.D = derive_module("derived_output")

    def test_utc_conversion_keeps_the_instant_and_the_fraction(self):
        D = self.D
        self.assertEqual(D.to_utc("2026-11-21T20:30:00.500000-06:00"), "2026-11-22T02:30:00.500000Z")
        self.assertEqual(D.to_utc("2026-11-22T01:00:00+0130"), "2026-11-21T23:30:00Z")
        self.assertEqual(D.to_utc("2026-11-22T02:30:00.5Z"), "2026-11-22T02:30:00.5Z")
        self.assertEqual(D.utc_seconds("2026-11-21T20:30:00.5-06:00") - D.utc_seconds("2026-11-22T02:30:00Z"), 0.5)
        with self.assertRaises(ValueError):
            D.to_utc("2026-11-22T02:30:00")
        doc, n = D.normalize_json({"a": ["2026-11-21T20:30:00-06:00", "x 2026-11-21T20:30:00-06:00"], "b": 5})
        self.assertEqual(doc, {"a": ["2026-11-22T02:30:00Z", "x 2026-11-21T20:30:00-06:00"], "b": 5})
        self.assertEqual(n, 1)

    def test_masking_replaces_account_ids_in_context_and_known_ids_only(self):
        D = self.D
        text = json.dumps({"arn": "arn:aws:states:us-east-1:%s:execution:x" % ACCT, "end": "arn:aws:iam::%s" % ACCT,
                           "bare": "%s" % ACCT, "metric": METRIC, "longer": "1%s9" % ACCT})
        red, n, known = D.mask_accounts(text)
        self.assertNotIn('"%s"' % ACCT, red)
        self.assertNotIn(":%s" % ACCT, red)
        self.assertIn(str(METRIC), red)
        self.assertIn("1%s9" % ACCT, red)  # a longer digit run is kept
        self.assertIn("arn:aws:states:us-east-1:<ACCOUNT-ID>:execution:x", red)
        self.assertEqual(n, 3)
        self.assertEqual(known, {ACCT})

    def test_the_check_fails_closed_and_never_prints_the_value(self):
        D = self.D
        with self.assertRaises(D.AccountIdLeak) as cm:
            D.assert_masked("plain %s here" % ACCT2, {ACCT2}, "x.csv")
        self.assertNotIn(ACCT2, str(cm.exception))
        with self.assertRaises(D.AccountIdLeak):
            D.assert_masked("arn:aws:sqs:us-east-1:%s:q" % ACCT, (), "x.json")
        D.assert_masked("MB_MILLIS_MAPS=%d" % METRIC, (), "x.txt")  # a bare metric is not an account


# ------------------------------------------------------------------ 2. derive_tables.py experiment-derive/2
class DeriveTablesV2Test(Tmp):
    def derive(self, raw, out, cwd=None):
        return subprocess.run([sys.executable, "-I", TABLES, "--raw", raw, "--out", out], capture_output=True, text=True,
                              cwd=cwd)

    def raw_with(self, files, sealed=True, name="raw"):
        raw = os.path.join(self.tmp, name)
        for rel, obj in files.items():
            if isinstance(obj, str):
                write(raw, rel, obj)
            else:
                write_json(raw, rel, obj)
        if sealed:
            seal(raw)
        return raw

    def read(self, out, rel):
        return helpers.read_bytes(os.path.join(out, rel)).decode()

    def test_capacity_times_are_utc_with_the_raw_value_kept_and_plotted(self):
        raw = self.raw_with({"collected-summary.json": capacity_doc()})
        out = os.path.join(self.tmp, "out")
        r = self.derive(raw, out)
        self.assertEqual(r.returncode, 0, r.stderr)
        rows = self.read(out, "capacity.csv").splitlines()
        self.assertEqual(rows[0], "cluster,at,atRaw,event,group,market,requestedOrRunning,running,provisionedCumulative")
        self.assertEqual(rows[1], "hadoopCluster,2026-11-22T02:30:00.500000Z,2026-11-21T20:30:00.500000-06:00,requested,"
                                  "if-CORE1,ON_DEMAND,1,0,0")
        self.assertEqual(rows[2].split(",")[1], "2026-11-22T02:33:10.250000Z")
        self.assertEqual(rows[2].split(",")[-1], "1")
        self.assertEqual(rows[3].split(",")[1:3], ["2026-11-22T02:40:00Z", "2026-11-22T02:40:00Z"])
        svg = self.read(out, "capacity.svg")
        self.assertIn("requested or running", svg)
        self.assertIn("provisioned (cumulative)", svg)
        self.assertIn("running (provisioned, not released)", svg)
        self.assertIn("seconds after 2026-11-22T02:30:00.500000Z", svg)
        self.assertNotIn("-06:00", svg)
        prov = json.loads(self.read(out, "provenance.json"))
        self.assertEqual(prov["deriveVersion"], "experiment-derive/4")  # raised by P15-WO-57 and P15-WO-59 (emr-cpu.csv/.svg)
        self.assertEqual(prov["timestampsConvertedToUtc"], {"capacity.csv": 2})
        self.assertEqual(prov["rawSha256Sums"], "verified for every input used")

    def test_timeline_times_are_utc(self):
        samples = "".join(json.dumps({"at": at, "visible": v, "inFlight": 0, "dlqVisible": 0, "desired": d, "running": d,
                                      "pending": 0}) + "\n"
                          for at, v, d in (("2026-11-21T23:10:00.100+01:00", 0, 0), ("2026-11-21T22:11:00.100Z", 300, 1)))
        raw = self.raw_with({"samples.jsonl": samples})
        out = os.path.join(self.tmp, "out")
        self.assertEqual(self.derive(raw, out).returncode, 0)
        rows = self.read(out, "timeline.csv").splitlines()
        self.assertEqual([x.split(",")[0] for x in rows[1:]], ["2026-11-21T22:10:00.100Z", "2026-11-21T22:11:00.100Z"])
        svg = self.read(out, "timeline.svg")
        self.assertIn("workers desired", svg)
        self.assertIn("seconds after 2026-11-21T22:10:00.100Z", svg)

    def test_account_ids_are_masked_in_every_output_and_a_metric_stays(self):
        raw = self.raw_with({"collected-summary.json": capacity_doc("arn:aws:elasticmapreduce:us-east-1:%s:fleet/if-1"
                                                                    % ACCT),
                             "aws/describe.json": {"ClusterArn": "arn:aws:elasticmapreduce:us-east-1:%s:cluster/j-1" % ACCT}})
        out = os.path.join(self.tmp, "out")
        r = self.derive(raw, out)
        self.assertEqual(r.returncode, 0, r.stderr)
        for rel, data in tree_bytes(out).items():
            self.assertNotIn(ACCT.encode(), data, rel)
        self.assertIn("arn:aws:elasticmapreduce:us-east-1:<ACCOUNT-ID>:fleet/if-1", self.read(out, "capacity.csv"))
        prov = json.loads(self.read(out, "provenance.json"))
        self.assertEqual(prov["accountIdsMasked"]["capacity.csv"], 3)
        self.assertEqual(prov["knownAccountIdCount"], 1)

    def test_a_timestamp_without_a_zone_is_refused(self):
        doc = capacity_doc()
        doc["hadoopCluster"]["capacity"]["timeline"][0]["at"] = "2026-11-21T20:30:00"
        raw = self.raw_with({"collected-summary.json": doc})
        out = os.path.join(self.tmp, "out")
        r = self.derive(raw, out)
        self.assertEqual(r.returncode, 2)
        self.assertIn("without a zone", r.stderr)
        self.assertFalse(os.path.exists(out))

    def test_a_raw_input_that_differs_from_the_raw_sums_is_refused(self):
        raw = self.raw_with({"collected-summary.json": capacity_doc()})
        with open(os.path.join(raw, "collected-summary.json"), "a") as f:
            f.write(" ")
        r = self.derive(raw, os.path.join(self.tmp, "out"))
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("differs from the raw SHA256SUMS", r.stderr)

    def test_d_latency_and_throughput_plots_by_clients(self):
        raw = self.raw_with({"summary.json": D_SUMMARY})
        out = os.path.join(self.tmp, "out")
        self.assertEqual(self.derive(raw, out).returncode, 0)
        self.assertEqual(sorted(os.listdir(out)), ["levels-latency.svg", "levels-throughput.svg", "levels.csv",
                                                   "provenance.json"])
        lat = self.read(out, "levels-latency.svg")
        self.assertEqual(lat.count("<polyline"), 3)
        self.assertEqual(lat.count("<circle"), 9)
        for label in (">p50<", ">p95<", ">p99<", "concurrent clients", "end-to-end latency (ms)"):
            self.assertIn(label, lat)
        thr = self.read(out, "levels-throughput.svg")
        self.assertEqual(thr.count("<circle"), 3)
        self.assertIn("throughput (queries per second)", thr)

    def test_e_v3_modes_csv_answers_csv_and_plot(self):
        raw = self.raw_with({"summary.json": E_SUMMARY})
        out = os.path.join(self.tmp, "out")
        r = self.derive(raw, out)
        self.assertEqual(r.returncode, 0, r.stderr)
        rows = self.read(out, "modes.csv").splitlines()
        self.assertEqual(rows[0], "queryKind,mode,queries,meanRecall,hitRate,mrr,recall@5,recall@10,precision@5,"
                                  "precision@10,ndcg@5,ndcg@10")
        self.assertEqual([x.split(",")[:2] for x in rows[1:]],
                         [["graph-style", "graph-only"], ["graph-style", "vectors-only"], ["graph-style", "fused"],
                          ["text-style", "graph-only"], ["text-style", "vectors-only"], ["text-style", "fused"]])
        self.assertEqual(rows[2].split(",")[2:5], ["4", "0.25", "0.5"])
        self.assertEqual(rows[5].split(",")[3], "not recorded")
        answers = self.read(out, "answers.csv").splitlines()
        self.assertEqual(answers[0], "queryGroup,queries,answered,abstained,withClaims,abstentionNotRecorded")
        self.assertIn("graph-style,4,3,1,,", answers)
        self.assertIn("unsupported,3,,2,1,0", answers)
        svg = self.read(out, "modes.svg")
        for s in ("graph-only", "vectors-only", "fused", "mean recall", "hit rate", "not recorded"):
            self.assertIn(s, svg)

    def test_the_run_record_status_is_in_provenance_and_must_name_this_raw(self):
        self.raw_with({"summary.json": D_SUMMARY})
        write_json(self.tmp, "runner/run-record.json", {"status": "FAILED", "exitCode": 3, "outputDir": "raw"})
        write_json(self.tmp, "other/run-record.json", {"status": "SUCCEEDED", "exitCode": 0, "outputDir": "raw-run-02"})
        r = subprocess.run([sys.executable, "-I", TABLES, "--raw", "raw", "--out", "o1", "--run-record",
                            "runner/run-record.json"], capture_output=True, text=True, cwd=self.tmp)
        self.assertEqual(r.returncode, 0, r.stderr)
        rec = json.loads(self.read(os.path.join(self.tmp, "o1"), "provenance.json"))["runRecord"]
        self.assertEqual((rec["status"], rec["exitCode"], rec["from"]), ("FAILED", 3, "runner/run-record.json"))
        r = subprocess.run([sys.executable, "-I", TABLES, "--raw", "raw", "--out", "o2", "--run-record",
                            "other/run-record.json"], capture_output=True, text=True, cwd=self.tmp)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("not --raw", r.stderr)
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "o2")))
        self.assertEqual(self.derive("raw", "o3", cwd=self.tmp).returncode, 0)
        self.assertEqual(json.loads(self.read(os.path.join(self.tmp, "o3"), "provenance.json"))["runRecord"]["status"],
                         "not recorded")

    def test_the_same_raw_gives_the_same_bytes_and_a_relative_raw_directory(self):
        self.raw_with({"collected-summary.json": capacity_doc(), "summary.json": E_SUMMARY})
        r1 = self.derive("raw", "o1", cwd=self.tmp)
        r2 = self.derive("raw", "o2", cwd=self.tmp)
        self.assertEqual((r1.returncode, r2.returncode), (0, 0), r1.stderr + r2.stderr)
        self.assertEqual(tree_bytes(os.path.join(self.tmp, "o1")), tree_bytes(os.path.join(self.tmp, "o2")))
        self.assertEqual(json.loads(self.read(os.path.join(self.tmp, "o1"), "provenance.json"))["rawDirectory"], "raw")


# ------------------------------------------------------------------ 3. combine_stages.py experiment-combine/2
STAGES = ("hadoop", "er", "spark", "loader")


def make_chain(root, prefix="target/experiments/p15-x", account=ACCT):
    dirs = []
    for i, st in enumerate(STAGES):
        rel = "%s%d/raw-run-01" % (prefix, i + 1)
        d = os.path.join(root, *rel.split("/"))
        res = {"stage": st, "status": "SUCCEEDED", "experiment": "x", "snapshot": "s", "attempt": 1, "capacity": "c",
               "ids": {"hadoopExecutionArn": "arn:aws:states:us-east-1:%s:execution:sm:x" % account},
               "window": {"start": "2026-11-21T20:00:00Z", "end": "2026-11-21T20:06:00Z"}}
        if i:
            res["previousStage"] = {"outputDir": dirs[-1]}
        write_json(d, "stage-result.json", res)
        if st == "hadoop":
            write_json(d, "collected-summary.json", capacity_doc())
        seal(d)
        dirs.append(rel)
    return dirs


class CombineV2Test(Tmp):
    def test_summary_is_masked_and_utc_with_counts(self):
        dirs = make_chain(self.tmp)
        out = os.path.join(self.tmp, "combined")
        r = subprocess.run([sys.executable, "-I", COMBINE] + sum([["--stage-dir", d] for d in dirs], []) + ["--out", out],
                           capture_output=True, text=True, cwd=self.tmp)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        text = helpers.read_bytes(os.path.join(out, "experiment-summary.json")).decode()
        self.assertNotIn(ACCT, text)
        s = json.loads(text)
        self.assertEqual(s["rule"], "experiment-combine/2")
        self.assertEqual(s["ids"]["hadoopExecutionArn"], "arn:aws:states:us-east-1:<ACCOUNT-ID>:execution:sm:x")
        self.assertEqual(s["capacity"]["hadoop"]["timeline"][0]["at"], "2026-11-22T02:30:00.500000Z")
        self.assertEqual(s["derivedOutput"], {"rule": "experiment-derived-output/1", "timestampsConvertedToUtc": 2,
                                              "accountIdsMasked": 1, "knownAccountIdCount": 1})
        self.assertEqual(s["chainProblems"], [])


# ------------------------------------------------------------------ 4. derive_all.py
class DeriveAllTest(Tmp):
    def setUp(self):
        super().setUp()
        root = self.root = os.path.join(self.tmp, "repo")
        self.stages = make_chain(root)
        runs = []
        for name, files, status in (("cap", {"collected-summary.json": capacity_doc()}, "SUCCEEDED"),
                                    ("d", {"summary.json": D_SUMMARY}, "SUCCEEDED"),
                                    ("e", {"summary.json": E_SUMMARY}, "FAILED")):
            rel = "target/experiments/p15-%s/raw-run-01" % name
            for f, obj in files.items():
                write_json(root, rel + "/" + f, obj)
            seal(os.path.join(root, *rel.split("/")))
            runner = "target/experiments/p15-%s/20261122T000000Z" % name
            write_json(root, runner + "/run-record.json", {"status": status, "exitCode": 0 if status == "SUCCEEDED" else 3,
                                                           "outputDir": rel})
            runs.append({"name": "p15-%s_raw-run-01" % name, "raw": rel, "runnerDir": runner})
        for i, d in enumerate(self.stages):  # the stages' run records; the loader stage FAILED (as B4-r3)
            for stamp, od in (("20261122T000000Z", d), ("20261121T000000Z", d.replace("raw-run-01", "raw-run-00"))):
                write_json(root, os.path.dirname(d) + "/" + stamp + "/run-record.json",
                           {"status": "FAILED" if i == 3 or stamp.startswith("20261121") else "SUCCEEDED", "outputDir": od})
        self.list_doc = {"schema": "experiment-derive-final-runs-v1",
                         "combined": [{"name": "combined-x", "stageDirs": self.stages,
                                       "args": ["--er-task-usd-per-hour", "0.24132", "--loader-task-usd-per-hour", "0.12672"],
                                       "argsSources": [{"args": ["--er-task-usd-per-hour", "0.24132"], "quote": "er"},
                                                       {"args": ["--loader-task-usd-per-hour", "0.12672"], "quote": "ld"}]}],
                         "runs": runs,
                         "runSelection": {"rule": "test", "notInDerivedSet": [{"attempt": "x attempt 1",
                                                                               "recordedIn": ["run-status.md"]}]}}
        self.list_path = write_json(root, "experiments/derive/final-runs.json", self.list_doc)

    def run_all(self, out, list_path=None):
        return subprocess.run([sys.executable, "-I", ALL, "--list", list_path or self.list_path, "--out", out,
                               "--root", self.root], capture_output=True, text=True, cwd=self.root)

    def test_one_command_regenerates_identical_bytes_with_a_complete_index(self):
        o1, o2 = os.path.join(self.tmp, "o1"), os.path.join(self.tmp, "o2")
        r1, r2 = self.run_all(o1), self.run_all(o2)
        self.assertEqual((r1.returncode, r2.returncode), (0, 0), r1.stderr + r2.stderr)
        t1 = tree_bytes(o1)
        self.assertEqual(t1, tree_bytes(o2))
        idx = json.loads(t1["INDEX.json"])
        listed = {f["path"]: f for f in idx["files"]}
        self.assertEqual(set(listed), set(t1) - {"INDEX.json", "SHA256SUMS"})
        for p, f in listed.items():
            self.assertEqual(hashlib.sha256(t1[p]).hexdigest(), f["sha256"], p)
        self.assertEqual(listed["combined/combined-x/experiment-summary.json"]["sources"], self.stages)
        self.assertEqual(listed["runs/p15-d_raw-run-01/levels-latency.svg"]["sources"],
                         ["target/experiments/p15-d/raw-run-01"])
        for p in ("runs/p15-cap_raw-run-01/capacity.svg", "runs/p15-e_raw-run-01/modes.csv",
                  "runs/p15-e_raw-run-01/modes.svg", "runs/p15-d_raw-run-01/levels-throughput.svg"):
            self.assertIn(p, listed)
        steps = {s["name"]: s for s in idx["steps"]}
        self.assertEqual(steps["p15-e_raw-run-01"]["runRecord"]["status"], "FAILED")  # kept and labelled
        self.assertEqual(steps["combined-x"]["command"][-4:], ["--er-task-usd-per-hour", "0.24132",
                                                               "--loader-task-usd-per-hour", "0.12672"])
        self.assertEqual(steps["combined-x"]["argsSources"], self.list_doc["combined"][0]["argsSources"])
        # P15-WO-55 review: each file carries its run's status; a copied run folder shows it in provenance.json
        self.assertEqual(listed["runs/p15-e_raw-run-01/modes.csv"]["runStatus"], "FAILED")
        self.assertEqual(listed["runs/p15-d_raw-run-01/levels.csv"]["runStatus"], "SUCCEEDED")
        self.assertEqual(listed["combined/combined-x/experiment-summary.json"]["runStatus"],
                         dict(zip(self.stages, ["SUCCEEDED", "SUCCEEDED", "SUCCEEDED", "FAILED"])))
        prov = json.loads(t1["runs/p15-e_raw-run-01/provenance.json"])
        self.assertEqual(prov["runRecord"]["status"], "FAILED")
        self.assertEqual(prov["runRecord"]["from"], "target/experiments/p15-e/20261122T000000Z/run-record.json")
        self.assertEqual(idx["runSelection"], self.list_doc["runSelection"])
        self.assertEqual(idx["list"]["path"], "experiments/derive/final-runs.json")
        self.assertEqual(idx["accountCheck"]["result"], "passed")
        sums = dict((l.split("  ", 1)[1], l.split("  ", 1)[0]) for l in t1["SHA256SUMS"].decode().splitlines())
        self.assertEqual(set(sums), set(t1) - {"SHA256SUMS"})
        self.assertEqual(sums["INDEX.json"], hashlib.sha256(t1["INDEX.json"]).hexdigest())
        for p, data in t1.items():
            self.assertNotIn(ACCT.encode(), data, p)
            self.assertNotIn(self.tmp.encode(), data, p)

    def test_an_account_known_from_another_run_fails_closed(self):
        """Run cap holds ACCT2 bare (no context there); a stage directory holds it in an ARN. derive_tables
        on cap alone cannot know it; the set-wide sweep does, and nothing is indexed."""
        cap = os.path.join(self.root, "target", "experiments", "p15-cap", "raw-run-01")
        os.remove(os.path.join(cap, "SHA256SUMS"))
        write_json(cap, "collected-summary.json", capacity_doc("if-%s" % ACCT2))
        seal(cap)
        st = os.path.join(self.root, *self.stages[1].split("/"))
        os.remove(os.path.join(st, "SHA256SUMS"))
        write_json(st, "aws/role.json", {"Role": "arn:aws:iam::%s:role/r" % ACCT2})
        seal(st)
        out = os.path.join(self.tmp, "o")
        r = self.run_all(out)
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        self.assertIn("unmasked AWS account ID", r.stderr)
        self.assertNotIn(ACCT2, r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "INDEX.json")))

    def test_non_empty_out_and_paths_outside_the_root_are_refused(self):
        out = os.path.join(self.tmp, "full")
        write(out, "x", "x")
        r = self.run_all(out)
        self.assertEqual(r.returncode, 2)
        self.assertIn("--out exists and is not empty", r.stderr)
        for bad in ("/etc", "../outside", "target/../../outside"):
            doc = json.loads(json.dumps(self.list_doc))
            doc["runs"][0]["raw"] = bad
            p = write_json(self.root, "experiments/derive/bad.json", doc)
            o = os.path.join(self.tmp, "o-%d" % len(bad))
            r = self.run_all(o, p)
            self.assertEqual(r.returncode, 2, bad)
            self.assertIn("a repository-relative path without '..' is required", r.stderr)
            self.assertFalse(os.path.exists(os.path.join(o, "INDEX.json")))

    def test_args_that_are_not_the_quoted_args_are_refused(self):
        doc = json.loads(json.dumps(self.list_doc))
        doc["combined"][0]["args"][-1] = "0.0283"
        p = write_json(self.root, "experiments/derive/bad.json", doc)
        o = os.path.join(self.tmp, "o")
        r = self.run_all(o, p)
        self.assertEqual(r.returncode, 2)
        self.assertIn("are not exactly the args of argsSources", r.stderr)
        self.assertFalse(os.path.exists(os.path.join(o, "INDEX.json")))

    def test_raw_directories_are_not_modified(self):
        before = snapshot(os.path.join(self.root, "target"))
        self.assertEqual(self.run_all(os.path.join(self.tmp, "o")).returncode, 0)
        self.assertEqual(snapshot(os.path.join(self.root, "target")), before)


class CommittedListTest(unittest.TestCase):
    """The committed list names the work order's final runs and cites its combine arguments."""

    def test_list_names_the_final_runs(self):
        doc = helpers.load_json(os.path.join(DERIVE, "final-runs.json"))
        self.assertEqual(doc["schema"], "experiment-derive-final-runs-v1")
        self.assertEqual([r["raw"] for r in doc["runs"]], [
            "target/experiments/p15-a1-hadoop-10k-r5/raw-run-01", "target/experiments/p15-a3-spark-10k-r5/raw-run-01",
            "target/experiments/p15-b1-hadoop-50k/raw-run-03", "target/experiments/p15-b1-hadoop-50k/raw-run-04",
            "target/experiments/p15-b3-spark-50k/raw-run-01", "target/experiments/p15-c-embedding-backlog-r3/raw-run-01",
            "target/experiments/p15-c-embedding-backlog-r2/raw-run-01", "target/experiments/p15-f-failure-recovery/raw-run-01",
            "target/experiments/p15-d-query-load-r1/raw-run-01", "target/experiments/p15-e-retrieval-modes-r2/raw-run-01"])
        self.assertEqual([c["name"] for c in doc["combined"]], ["combined-a", "combined-b"])
        b = doc["combined"][1]
        self.assertEqual(b["stageDirs"], ["target/experiments/p15-b1-hadoop-50k/raw-run-04",
                                          "target/experiments/p15-b2-er-50k/raw-run-02",
                                          "target/experiments/p15-b3-spark-50k/raw-run-01",
                                          "target/experiments/p15-b4-loader-50k-r3/raw-run-01"])
        for c in doc["combined"]:  # each passed price is quoted from the line of the manifest that states it
            self.assertEqual(c["args"], [x for src in c["argsSources"] for x in src["args"]], c["name"])
            for src in c["argsSources"]:
                lines = helpers.read_bytes(os.path.join(helpers.REPO, src["manifest"])).decode().splitlines()
                line = lines[src["line"] - 1]
                self.assertTrue(line.strip().startswith('"%s": ' % src["field"]), (src["manifest"], src["line"]))
                self.assertIn(src["quote"], line)
                self.assertIn(src["args"][1], src["quote"])
        quoted = {src["args"][0]: (src["args"][1], src["manifest"]) for src in b["argsSources"]}
        self.assertEqual(quoted["--er-task-usd-per-hour"], ("0.24132", "experiments/p15-b2-er-50k/manifest.json"))
        self.assertEqual(quoted["--loader-task-usd-per-hour"], ("0.12672", "experiments/p15-b4-loader-50k-r3/manifest.json"))
        self.assertIn("P15-WO-39a", [s for s in b["argsSources"] if s["args"][0] == "--loader-task-usd-per-hour"][0]["quote"])
        a = {src["args"][0]: src["args"][1] for src in doc["combined"][0]["argsSources"]}
        self.assertEqual(a, {"--emr-node-usd-per-hour": "0.193", "--er-task-usd-per-hour": "0.06586"})
        sel = doc["runSelection"]["notInDerivedSet"]
        names = " | ".join(e["attempt"] for e in sel)
        for want in ("C attempt 1", "A3-r3 and A3-r4", "B1 attempt 1", "B1 attempt 6", "B2 attempt 7",
                     "B4, B4-r1 and B4-r2", "B4 rerun passes"):
            self.assertIn(want, names)
        for e in sel:
            self.assertTrue(e["recordedIn"] and e["label"], e)
        recorded = " ".join(x for e in sel for x in e["recordedIn"])
        for path in ("docs/agent-runs/phase-15/run-status.md", "docs/agent-runs/phase-15/verification/b4-diagnose/",
                     "docs/agent-runs/phase-15/verification/b4-rerun/"):
            self.assertIn(path, recorded)
            self.assertTrue(os.path.exists(os.path.join(helpers.REPO, path)), path)
        for r in doc["runs"]:
            self.assertTrue(r["runnerDir"].startswith(r["raw"].rsplit("/", 1)[0] + "/"), r)


if __name__ == "__main__":
    unittest.main()
