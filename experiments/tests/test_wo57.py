"""P15-WO-57: EMR pending work in the derived set (derive_tables.py experiment-derive/3,
derive_all.py experiment-derive-all/2). emr-metrics.csv holds every CloudWatch EMR metric of
emr/<cluster>/cloudwatch-emr-metrics.json (one row per label and timestamp, UTC with the raw value
kept), provenance.json lists every label with its point count (0 included), and emr-metrics.svg
draws pending work, capacity and YARN memory on one shared UTC time axis. The outputs of
experiment-derive/2 stay byte-identical. Offline; synthetic raw inputs only."""

import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import unittest

import helpers
from test_wo55 import ALL, D_SUMMARY, DERIVE, E_SUMMARY, TABLES, Tmp, capacity_doc, seal, tree_bytes, write, write_json

# experiment-derive/2 (HEAD 4e3e902) outputs for the synthetic raw directories of
# test_experiment_derive_2_outputs_keep_their_bytes; provenance.json with "experiment-derive/2" read as /3
# (P15-WO-59 raised the rule to experiment-derive/4; the test reads any deriveVersion as /3)
GOLDEN_V2 = {
    "raw-cap/capacity.csv": "31b8861b951b45922265cd41dbb0d4fb7ca03376fa5bba90101368749543a825",
    "raw-cap/capacity.svg": "0d6312d71cd61c5369eec6d5b16c93bb221a207589cfcb3835287e7dc90c10c4",
    "raw-cap/provenance.json": "7b928c364fbf4cbb0b5006c681f0912d4b3428477259a33cdf3ed0648e6bb6d7",
    "raw-cap/timeline.csv": "e6da844f4d873bd03c888dfafb31e596d87fb1914c2bed7482a765295810622a",
    "raw-cap/timeline.svg": "cd5cd0a6ed7027c2c631c77e240ae9ab22c6d6f1a08f336b06f3296ab986fd87",
    "raw-d/levels-latency.svg": "c5750d61db4d0ab1648ec6d72b5184e186983bc07c03c3fea2e7b501ca30da43",
    "raw-d/levels-throughput.svg": "9e88f27a271eb8ec2a14e9179bc8f15db751fa705e358d04e896e2d0515a5b97",
    "raw-d/levels.csv": "dddd80a860c002a0e35601834bd90c2bfc0b09bebd340230fed8af79ead58445",
    "raw-d/provenance.json": "987fb126d5ba2f049184fdb973d130cacecb453823039e75c135848792c358e9",
    "raw-e/answers.csv": "bbdcd65add998df5d3221b8b69acd6f3c318e0a37df0973f634838be28fbb92c",
    "raw-e/modes.csv": "65af24c917834907587d74b693803c0828a5f29ecb8cb63fb31920f7f4f0abcc",
    "raw-e/modes.svg": "3b066b0fd5bd61d453a18d3ee846591d427977c513b4eecb41aaf71164d0d89e",
    "raw-e/provenance.json": "5ce69e047c4f42cd1114c439562fcb79fa0a714aa6ef970e227aeeabc87bc14c",
}

LABELS = ["TotalUnitsRequested", "TotalNodesRequested", "TotalUnitsRunning", "TotalNodesRunning", "CoreNodesRunning",
          "CoreNodesPending", "TaskNodesRunning", "TaskNodesPending", "ContainerPending", "ContainerAllocated",
          "AppsRunning", "AppsPending", "YARNMemoryAvailablePercentage", "IsIdle"]
NO_POINTS = ["TotalNodesRequested", "TotalNodesRunning", "TaskNodesRunning", "TaskNodesPending"]
OLD_TZ = "every timestamp in these outputs is UTC (...Z); capacity.csv atRaw holds the raw value"
V2_PROVENANCE_KEYS = ["accountIdsMasked", "deriveVersion", "derivedOutputRule", "knownAccountIdCount", "outputs",
                      "rawDirectory", "rawInputsSha256", "rawSha256Sums", "runRecord", "timestampsConvertedToUtc",
                      "timezone"]


def local(minute):
    """A raw CloudWatch timestamp, local -06:00 as in the raw files; minute 0 = 08:46:00Z."""
    return "2026-11-22T02:%02d:00-06:00" % (46 + minute)


def metrics_doc():
    """A GetMetricData output shaped like B1 raw-run-04: 14 labels in the raw order, 4 with 0 points.
    The capacity labels end at minute 3 and the pending labels at minute 5 (the shared axis test);
    ContainerPending holds its maximum twice (the first time counts) and is in descending time order
    (GetMetricData's default order); AppsPending has one point with a +01:00 zone and one in UTC."""
    pts = {"TotalUnitsRequested": ([0, 1, 2, 3], [1.0, 1.0, 2.0, 2.0]),
           "TotalUnitsRunning": ([0, 1, 2, 3], [1.0, 1.0, 1.0, 2.0]),
           "CoreNodesRunning": ([0, 3], [1.0, 2.0]),
           "CoreNodesPending": ([0, 3], [0.0, 1.0]),
           "ContainerPending": ([5, 4, 3, 2, 1, 0], [0.0, 12.0, 3.0, 12.0, 8.0, 0.0]),
           "ContainerAllocated": ([0, 1, 2, 3, 4, 5], [0.0, 2.0, 3.0, 3.0, 3.0, 0.0]),
           "AppsRunning": ([0, 1, 2, 3, 4, 5], [0.0, 1.0, 1.0, 1.0, 1.0, 0.0]),
           "YARNMemoryAvailablePercentage": ([0, 1, 2, 3, 4, 5], [100.0, 50.0, 25.0, 50.0, 75.0, 100.0]),
           "IsIdle": ([0, 1, 2, 3, 4, 5], [1.0, 0.0, 0.0, 0.0, 0.0, 1.0])}
    results = []
    for i, label in enumerate(LABELS):
        minutes, values = pts.get(label, ([], []))
        ts = [local(m) for m in minutes]
        if label == "AppsPending":
            ts, values = ["2026-11-22T09:48:00+01:00", "2026-11-22T08:49:00Z"], [1.0, 0.0]
        results.append({"Id": "m%d" % i, "Label": label, "Timestamps": ts, "Values": values, "StatusCode": "Complete"})
    return {"MetricDataResults": results, "Messages": []}


POINTS = {"TotalUnitsRequested": 4, "TotalUnitsRunning": 4, "CoreNodesRunning": 2, "CoreNodesPending": 2,
          "ContainerPending": 6, "ContainerAllocated": 6, "AppsRunning": 6, "AppsPending": 2,
          "YARNMemoryAvailablePercentage": 6, "IsIdle": 6}


def panels(svg):
    """{panel name: SVG text of that panel}, split at the panel titles."""
    parts = re.split(r'<text x="64" y="\d+" font-weight="bold">EMR ', svg)[1:]
    return {p.split(",", 1)[0]: p for p in parts}


def circles_x(text):
    return [float(x) for x in re.findall(r'<circle cx="([0-9.]+)"', text)]


class DeriveTablesV3Test(Tmp):
    def derive(self, raw, out, cwd=None):
        return subprocess.run([sys.executable, "-I", TABLES, "--raw", raw, "--out", out], capture_output=True, text=True,
                              cwd=cwd)

    def raw_with(self, files, name="raw", sealed=True):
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

    def derive_emr(self, doc=None, extra=None):
        files = {"collected-summary.json": capacity_doc(), "emr/hadoop/cloudwatch-emr-metrics.json": doc or metrics_doc()}
        files.update(extra or {})
        raw = self.raw_with(files)
        out = os.path.join(self.tmp, "out")
        return self.derive(raw, out), out

    def test_emr_metrics_csv_times_are_utc_with_the_raw_value_kept(self):
        r, out = self.derive_emr()
        self.assertEqual(r.returncode, 0, r.stderr)
        rows = self.read(out, "emr-metrics.csv").splitlines()
        self.assertEqual(rows[0], "cluster,label,at,atRaw,value")
        self.assertEqual(rows[1], "hadoopCluster,TotalUnitsRequested,2026-11-22T08:46:00Z,2026-11-22T02:46:00-06:00,1.0")
        cp = [x.split(",") for x in rows if x.startswith("hadoopCluster,ContainerPending,")]
        self.assertEqual([x[2] for x in cp], ["2026-11-22T08:%02d:00Z" % (46 + m) for m in range(6)])  # in time order
        self.assertEqual([x[3] for x in cp], [local(m) for m in range(6)])
        self.assertEqual([x[4] for x in cp], ["0.0", "8.0", "12.0", "3.0", "12.0", "0.0"])
        ap = [x.split(",")[2:4] for x in rows if x.startswith("hadoopCluster,AppsPending,")]
        self.assertEqual(ap, [["2026-11-22T08:48:00Z", "2026-11-22T09:48:00+01:00"],
                              ["2026-11-22T08:49:00Z", "2026-11-22T08:49:00Z"]])
        prov = json.loads(self.read(out, "provenance.json"))
        self.assertEqual(prov["timestampsConvertedToUtc"]["emr-metrics.csv"], sum(POINTS.values()) - 1)
        self.assertEqual(prov["deriveVersion"], "experiment-derive/4")  # raised by P15-WO-59
        self.assertIn("emr-metrics.csv atRaw", prov["timezone"])

    def test_every_label_is_written_and_every_label_is_in_provenance_with_its_count(self):
        r, out = self.derive_emr()
        self.assertEqual(r.returncode, 0, r.stderr)
        rows = [x.split(",") for x in self.read(out, "emr-metrics.csv").splitlines()[1:]]
        self.assertEqual(len(rows), sum(POINTS.values()))
        self.assertEqual({lb: sum(1 for x in rows if x[1] == lb) for lb in POINTS}, POINTS)
        self.assertEqual({x[1] for x in rows}, set(POINTS))
        self.assertEqual({x[0] for x in rows}, {"hadoopCluster"})
        prov = json.loads(self.read(out, "provenance.json"))
        emr = prov["emrMetrics"]["hadoopCluster"]
        self.assertEqual(emr["source"], "emr/hadoop/cloudwatch-emr-metrics.json")
        self.assertEqual(sorted(emr["labels"]), sorted(LABELS))
        self.assertEqual((emr["labelCount"], emr["pointCount"]), (14, sum(POINTS.values())))
        for lb in LABELS:
            self.assertEqual(emr["labels"][lb]["points"], POINTS.get(lb, 0), lb)
            self.assertEqual(emr["labels"][lb]["statusCode"], "Complete", lb)
        self.assertEqual(emr["messages"], [])
        self.assertIn("emr/hadoop/cloudwatch-emr-metrics.json", prov["rawInputsSha256"])
        self.assertEqual(prov["rawSha256Sums"], "verified for every input used")
        self.assertEqual(sorted(os.listdir(out)), ["capacity.csv", "capacity.svg", "emr-metrics.csv", "emr-metrics.svg",
                                                   "provenance.json"])
        self.assertEqual(prov["outputs"], sorted(os.listdir(out)))

    def test_a_label_with_no_points_is_recorded_not_dropped(self):
        r, out = self.derive_emr()
        self.assertEqual(r.returncode, 0, r.stderr)
        emr = json.loads(self.read(out, "provenance.json"))["emrMetrics"]["hadoopCluster"]
        self.assertEqual(emr["labelsWithNoPoints"], NO_POINTS)  # in the raw file's order
        for lb in NO_POINTS:
            self.assertEqual(emr["labels"][lb], {"points": 0, "statusCode": "Complete", "max": "not recorded",
                                                 "firstMaxAt": "not recorded"})
        self.assertIn(">TaskNodesPending (0 points)<", self.read(out, "emr-metrics.svg"))

    def test_peak_is_the_maximum_at_its_first_utc_time(self):
        r, out = self.derive_emr()
        self.assertEqual(r.returncode, 0, r.stderr)
        labels = json.loads(self.read(out, "provenance.json"))["emrMetrics"]["hadoopCluster"]["labels"]
        self.assertEqual((labels["ContainerPending"]["max"], labels["ContainerPending"]["firstMaxAt"]),
                         (12.0, "2026-11-22T08:48:00Z"))
        self.assertEqual((labels["AppsPending"]["max"], labels["AppsPending"]["firstMaxAt"]), (1.0, "2026-11-22T08:48:00Z"))

    def test_the_pending_panel_is_present_on_a_time_axis_shared_with_capacity(self):
        r, out = self.derive_emr()
        self.assertEqual(r.returncode, 0, r.stderr)
        svg = self.read(out, "emr-metrics.svg")
        self.assertNotIn("-06:00", svg)
        p = panels(svg)
        self.assertEqual(list(p), ["pending work", "capacity", "YARN memory"])
        pend = p["pending work"]
        self.assertIn("hadoopCluster (x: seconds after 2026-11-22T08:46:00Z)", pend)
        for legend in (">ContainerPending<", ">AppsPending<", ">CoreNodesPending<", ">TaskNodesPending (0 points)<"):
            self.assertIn(legend, pend)
        self.assertEqual(pend.count("<polyline"), 3)  # TaskNodesPending has no point to draw
        self.assertEqual(len(circles_x(pend)), 6 + 2 + 2)
        for legend in (">TotalUnitsRequested<", ">TotalUnitsRunning<", ">CoreNodesRunning<"):
            self.assertIn(legend, p["capacity"])
        self.assertIn(">YARNMemoryAvailablePercentage<", p["YARN memory"])
        # one shared axis: the capacity labels end at minute 3, yet minute 3 sits where it sits in the
        # pending panel (whose labels run to minute 5)
        cap_x, pend_x = set(circles_x(p["capacity"])), set(circles_x(pend))
        self.assertTrue(cap_x <= pend_x, (sorted(cap_x), sorted(pend_x)))
        self.assertLess(max(cap_x), max(pend_x))
        self.assertTrue(svg.startswith('<svg xmlns="http://www.w3.org/2000/svg" width="760" height="1020"'))

    def test_existing_outputs_are_byte_identical_and_a_raw_without_emr_metrics_keeps_its_provenance(self):
        with_emr, _ = self.derive_emr()
        self.assertEqual(with_emr.returncode, 0, with_emr.stderr)
        raw = self.raw_with({"collected-summary.json": capacity_doc()}, name="raw-no-emr")
        r = self.derive(raw, os.path.join(self.tmp, "out-no-emr"))
        self.assertEqual(r.returncode, 0, r.stderr)
        a, b = tree_bytes(os.path.join(self.tmp, "out")), tree_bytes(os.path.join(self.tmp, "out-no-emr"))
        self.assertEqual(sorted(b), ["capacity.csv", "capacity.svg", "provenance.json"])
        for rel in ("capacity.csv", "capacity.svg"):
            self.assertEqual(a[rel], b[rel], rel)
        prov = json.loads(b["provenance.json"])
        self.assertEqual(sorted(prov), V2_PROVENANCE_KEYS)
        self.assertEqual(prov["timezone"], OLD_TZ)
        self.assertEqual(prov["timestampsConvertedToUtc"], {"capacity.csv": 2})

    def test_experiment_derive_2_outputs_keep_their_bytes(self):
        """GOLDEN_V2: the sha256 of every output that experiment-derive/2 (HEAD 4e3e902,
        derive_tables.py) writes for these synthetic raw directories, its provenance.json with
        deriveVersion read as experiment-derive/3. Every byte other than the version string is the same."""
        samples = "".join(json.dumps({"at": at, "visible": v, "inFlight": 0, "dlqVisible": 0, "desired": d, "running": d,
                                      "pending": 0}) + "\n"
                          for at, v, d in (("2026-11-21T23:10:00.100+01:00", 0, 0), ("2026-11-21T22:11:00.100Z", 300, 1)))
        got = {}
        for name, files in (("raw-cap", {"collected-summary.json": capacity_doc(), "samples.jsonl": samples}),
                            ("raw-d", {"summary.json": D_SUMMARY}), ("raw-e", {"summary.json": E_SUMMARY})):
            self.raw_with(files, name=name)
            r = self.derive(name, "o-" + name, cwd=self.tmp)
            self.assertEqual(r.returncode, 0, r.stderr)
            for rel, data in tree_bytes(os.path.join(self.tmp, "o-" + name)).items():
                if rel == "provenance.json":  # P15-WO-59: the version string alone is read as /3
                    data = re.sub(rb'"deriveVersion": "experiment-derive/\d+"', b'"deriveVersion": "experiment-derive/3"',
                                  data)
                got["%s/%s" % (name, rel)] = hashlib.sha256(data).hexdigest()
        self.assertEqual(got, GOLDEN_V2)

    def test_metrics_that_do_not_pair_or_repeat_a_label_or_lack_a_zone_are_refused(self):
        bad_len = metrics_doc()
        bad_len["MetricDataResults"][8]["Values"].pop()
        repeated = metrics_doc()
        repeated["MetricDataResults"][13]["Label"] = "AppsPending"
        no_zone = metrics_doc()
        no_zone["MetricDataResults"][11]["Timestamps"][1] = "2026-11-22T08:49:00"
        not_number = metrics_doc()
        not_number["MetricDataResults"][8]["Values"][0] = "0"
        for name, doc, msg in (("len", bad_len, "not equal-length lists of numbers"),
                               ("rep", repeated, "missing or repeated"), ("zone", no_zone, "without a zone"),
                               ("num", not_number, "not equal-length lists of numbers")):
            raw = self.raw_with({"emr/spark/cloudwatch-emr-metrics.json": doc}, name="raw-" + name)
            out = os.path.join(self.tmp, "out-" + name)
            r = self.derive(raw, out)
            self.assertEqual(r.returncode, 2, name + r.stderr)
            self.assertIn(msg, r.stderr, name)
            self.assertFalse(os.path.exists(out), name)

    def test_a_metrics_file_that_differs_from_the_raw_sums_is_refused(self):
        raw = self.raw_with({"emr/spark/cloudwatch-emr-metrics.json": metrics_doc()})
        with open(os.path.join(raw, "emr", "spark", "cloudwatch-emr-metrics.json"), "a") as f:
            f.write(" ")
        out = os.path.join(self.tmp, "out")
        r = self.derive(raw, out)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("differs from the raw SHA256SUMS", r.stderr)
        self.assertFalse(os.path.exists(out))

    def test_a_spark_cluster_and_the_same_raw_gives_the_same_bytes(self):
        self.raw_with({"emr/spark/cloudwatch-emr-metrics.json": metrics_doc()})
        r1, r2 = self.derive("raw", "o1", cwd=self.tmp), self.derive("raw", "o2", cwd=self.tmp)
        self.assertEqual((r1.returncode, r2.returncode), (0, 0), r1.stderr + r2.stderr)
        t1 = tree_bytes(os.path.join(self.tmp, "o1"))
        self.assertEqual(t1, tree_bytes(os.path.join(self.tmp, "o2")))
        self.assertEqual(t1["emr-metrics.csv"].decode().splitlines()[1].split(",")[0], "sparkCluster")
        self.assertIn("EMR pending work, sparkCluster", t1["emr-metrics.svg"].decode())


class DeriveAllV2Test(Tmp):
    def setUp(self):
        super().setUp()
        root = self.root = os.path.join(self.tmp, "repo")
        self.runs = []
        for name, files in (("emr", {"collected-summary.json": capacity_doc(),
                                     "emr/hadoop/cloudwatch-emr-metrics.json": metrics_doc()}),
                            ("cap", {"collected-summary.json": capacity_doc()})):
            rel = "target/experiments/p15-%s/raw-run-01" % name
            for f, obj in files.items():
                write_json(root, rel + "/" + f, obj)
            seal(os.path.join(root, *rel.split("/")))
            runner = "target/experiments/p15-%s/20261122T000000Z" % name
            write_json(root, runner + "/run-record.json", {"status": "SUCCEEDED", "exitCode": 0, "outputDir": rel})
            self.runs.append({"name": "p15-%s_raw-run-01" % name, "raw": rel, "runnerDir": runner})
        self.runs[0]["expectOutputs"] = ["capacity.csv", "capacity.svg", "emr-metrics.csv", "emr-metrics.svg",
                                         "provenance.json"]
        self.doc = {"schema": "experiment-derive-final-runs-v1", "combined": [], "runs": self.runs,
                    "runSelection": {"rule": "test", "notInDerivedSet": []}}

    def run_all(self, doc, out, root=None, tool=ALL):
        p = write_json(root or self.root, "experiments/derive/final-runs.json", doc)
        return subprocess.run([sys.executable, "-I", tool, "--list", p, "--out", out, "--root", root or self.root],
                              capture_output=True, text=True, cwd=root or self.root)

    def test_the_new_files_are_in_the_set_and_in_the_index_with_source_and_sha256(self):
        out = os.path.join(self.tmp, "o")
        r = self.run_all(self.doc, out)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        t = tree_bytes(out)
        idx = json.loads(t["INDEX.json"])
        listed = {f["path"]: f for f in idx["files"]}
        for rel in ("runs/p15-emr_raw-run-01/emr-metrics.csv", "runs/p15-emr_raw-run-01/emr-metrics.svg"):
            self.assertEqual(listed[rel]["sources"], ["target/experiments/p15-emr/raw-run-01"], rel)
            self.assertEqual(listed[rel]["sha256"], hashlib.sha256(t[rel]).hexdigest(), rel)
            self.assertEqual(listed[rel]["runStatus"], "SUCCEEDED", rel)
        self.assertNotIn("runs/p15-cap_raw-run-01/emr-metrics.csv", listed)
        self.assertEqual(idx["rule"], "experiment-derive-all/3")  # raised by P15-WO-59
        self.assertEqual(idx["rules"]["derive"], "experiment-derive/4")
        self.assertIn("emr-metrics.csv", idx["timezone"])
        steps = {s["name"]: s for s in idx["steps"]}
        self.assertEqual(steps["p15-emr_raw-run-01"]["expectOutputs"],
                         {"names": self.runs[0]["expectOutputs"], "result": "all written"})
        self.assertNotIn("expectOutputs", steps["p15-cap_raw-run-01"])
        for rel in ("runs/p15-emr_raw-run-01/provenance.json", "runs/p15-cap_raw-run-01/provenance.json"):
            self.assertEqual(json.loads(t[rel])["deriveVersion"], idx["rules"]["derive"], rel)
        sums = dict((x.split("  ", 1)[1], x.split("  ", 1)[0]) for x in t["SHA256SUMS"].decode().splitlines())
        self.assertEqual(sums["runs/p15-emr_raw-run-01/emr-metrics.csv"],
                         hashlib.sha256(t["runs/p15-emr_raw-run-01/emr-metrics.csv"]).hexdigest())

    def test_an_expected_output_that_is_not_written_is_refused(self):
        doc = json.loads(json.dumps(self.doc))
        doc["runs"][1]["expectOutputs"] = ["capacity.csv", "emr-metrics.csv"]
        out = os.path.join(self.tmp, "o")
        r = self.run_all(doc, out)
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("expected outputs not written by derive_tables.py: emr-metrics.csv", r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "INDEX.json")))
        doc["runs"][1]["expectOutputs"] = ["../emr-metrics.csv"]
        r = self.run_all(doc, os.path.join(self.tmp, "o2"))
        self.assertEqual(r.returncode, 2)
        self.assertIn("expectOutputs must be a list of output file names", r.stderr)

    def test_a_derive_version_other_than_the_index_rule_is_refused(self):
        """A copy of the tools whose derive_tables.py states another rule version."""
        root = os.path.join(self.tmp, "copy")
        shutil.copytree(os.path.join(self.root, "target"), os.path.join(root, "target"))
        for d in ("derive", "pipeline"):
            shutil.copytree(os.path.join(os.path.dirname(DERIVE), d), os.path.join(root, "experiments", d),
                            ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
        p = os.path.join(root, "experiments", "derive", "derive_tables.py")
        src = helpers.read_bytes(p).decode()
        self.assertEqual(src.count('DERIVE_VERSION = "experiment-derive/4"'), 1)  # raised by P15-WO-59
        write(root, "experiments/derive/derive_tables.py", src.replace('DERIVE_VERSION = "experiment-derive/4"',
                                                                       'DERIVE_VERSION = "experiment-derive/9"'))
        out = os.path.join(self.tmp, "o")
        r = self.run_all(self.doc, out, root=root, tool=os.path.join(root, "experiments", "derive", "derive_all.py"))
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("wrote deriveVersion 'experiment-derive/9', not experiment-derive/4", r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "INDEX.json")))


class CommittedListV2Test(unittest.TestCase):
    """The committed list keeps its runs and requires the EMR outputs of every EMR run."""

    def test_every_emr_run_expects_emr_metrics_and_no_run_is_added(self):
        doc = helpers.load_json(os.path.join(DERIVE, "final-runs.json"))
        emr = [r["name"] for r in doc["runs"] if "expectOutputs" in r]
        self.assertEqual(emr, ["p15-a1-hadoop-10k-r5_raw-run-01", "p15-a3-spark-10k-r5_raw-run-01",
                               "p15-b1-hadoop-50k_raw-run-03", "p15-b1-hadoop-50k_raw-run-04",
                               "p15-b3-spark-50k_raw-run-01"])
        for r in doc["runs"]:
            if "expectOutputs" in r:  # P15-WO-59 added emr-cpu.csv and emr-cpu.svg (test_wo59.CommittedListV3Test)
                self.assertTrue({"capacity.csv", "capacity.svg", "emr-metrics.csv", "emr-metrics.svg",
                                 "provenance.json"} <= set(r["expectOutputs"]), r["name"])
        self.assertEqual(len(doc["runs"]), 10)
        self.assertEqual([c["name"] for c in doc["combined"]], ["combined-a", "combined-b"])


if __name__ == "__main__":
    unittest.main()
