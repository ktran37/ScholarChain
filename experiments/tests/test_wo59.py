"""P15-WO-59: EC2 CPU of the EMR instances in the derived set (derive_tables.py experiment-derive/4
--post-run, derive_all.py experiment-derive-all/3). emr-cpu.csv holds every point of a post-run
collection's GetMetricData output (one Average and one Maximum CPUUtilization series per instance;
UTC with the raw value kept), each instance's role comes from the raw list-instances.json and
list-instance-fleets.json, provenance.json (emrCpu) carries collectedAfterRun and collectedAtUtc from
collection.json with the input sha256 checked against the collection's SHA256SUMS, and INDEX.json
marks the new files as derived from a source collected after the run. The outputs of
experiment-derive/3 stay byte-identical. Offline; synthetic raw inputs only."""

import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import unittest

import helpers
from test_wo55 import ACCT, ALL, D_SUMMARY, DERIVE, E_SUMMARY, TABLES, Tmp, capacity_doc, seal, tree_bytes, write, write_json
from test_wo57 import metrics_doc

RUN = "p15-x-hadoop_raw-run-01"
MASTER, CORE1, CORE2 = "i-0aaaaaaaaaaaaaaa1", "i-0bbbbbbbbbbbbbbb2", "i-0ccccccccccccccc3"
AT_UTC = "2026-11-23T20:27:28Z"
NOTE = "basic monitoring: 5-minute points although Period 60 was requested"
PERIOD = ("CloudWatch timestamps are period starts: a point or peak time covers the period that begins then "
          "(points 300 s apart here, 5-minute periods)")
COLOURS = ["#1f77b4", "#d62728", "#2ca02c"]

# experiment-derive/3 (HEAD 17b63be, derive_tables.py sha256 10a99f5f...) outputs for the synthetic raw
# directories of golden_raws (no --post-run), computed with golden_hashes against that HEAD file;
# provenance.json with deriveVersion read as experiment-derive/3
GOLDEN_V3 = {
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
    "raw-emr/capacity.csv": "31b8861b951b45922265cd41dbb0d4fb7ca03376fa5bba90101368749543a825",
    "raw-emr/capacity.svg": "0d6312d71cd61c5369eec6d5b16c93bb221a207589cfcb3835287e7dc90c10c4",
    "raw-emr/emr-metrics.csv": "0efd20fa9a3f1fd89e81fc5635791a77bb583ccabb1f69d16b78c5fddeded31c",
    "raw-emr/emr-metrics.svg": "d5d8ba2b17798b3d622161a60cc87af86c51d9a263c4e690889893dff44288dd",
    "raw-emr/provenance.json": "3dac09759462ade5e50534cfb982067e1881b64e1b6ac73cc0ba46acdc61c2e0",
}


def local(m):
    """A raw CloudWatch timestamp, local -06:00 as in the raw files; m = 0 is 08:40:00Z, 5 minutes apart."""
    return "2026-11-22T02:%02d:00-06:00" % (40 + 5 * m)


def series():
    """{(instance, stat): (timestamps, values)}: CORE1 Average in descending time order (GetMetricData's
    default), MASTER Maximum holding its maximum twice (the first time counts), CORE2 Maximum with one
    point already in UTC."""
    return {(MASTER, "Average"): ([local(m) for m in range(4)], [10.0, 20.5, 15.0, 5.0]),
            (MASTER, "Maximum"): ([local(m) for m in range(4)], [30.0, 45.25, 45.25, 9.0]),
            (CORE1, "Average"): ([local(m) for m in (3, 2, 1, 0)], [40.0, 60.0, 55.5, 1.0]),
            (CORE1, "Maximum"): ([local(m) for m in range(4)], [2.0, 70.0, 88.75, 50.0]),
            (CORE2, "Average"): ([local(2), local(3)], [0.5, 12.0]),
            (CORE2, "Maximum"): (["2026-11-22T08:50:00Z", local(3)], [0.5, 25.0])}


POINTS = 20  # every point of series()


def response_doc():
    results = []
    for i, ((iid, stat), (ts, vs)) in enumerate(series().items()):
        results.append({"Id": "m%d%s" % (i // 2, stat[0].lower()), "Label": "%s %s" % (iid, stat), "Timestamps": list(ts),
                        "Values": list(vs), "StatusCode": "Complete"})
    return {"MetricDataResults": results, "Messages": []}


def request_doc():
    qs = []
    for i, (iid, stat) in enumerate(series()):
        qs.append({"Id": "m%d%s" % (i // 2, stat[0].lower()), "Label": "%s %s" % (iid, stat),
                   "MetricStat": {"Metric": {"Namespace": "AWS/EC2", "MetricName": "CPUUtilization",
                                             "Dimensions": [{"Name": "InstanceId", "Value": iid}]},
                                  "Period": 60, "Stat": stat}})
    return {"MetricDataQueries": qs, "StartTime": "2026-11-22T08:35:00Z", "EndTime": "2026-11-22T09:05:00Z",
            "ScanBy": "TimestampAscending"}


def collection_doc():
    return {"schema": "post-run-collection-v1", "collectedAtUtc": AT_UTC, "collectedAfterRun": True,
            "resolutionNote": NOTE, "runs": [RUN]}


def instances_doc():
    return {"Instances": [{"Ec2InstanceId": CORE1, "InstanceFleetId": "if-CORE"},
                          {"Ec2InstanceId": MASTER, "InstanceFleetId": "if-MASTER"},
                          {"Ec2InstanceId": CORE2, "InstanceFleetId": "if-CORE"}]}


def fleets_doc():
    return {"InstanceFleets": [{"Id": "if-MASTER", "InstanceFleetType": "MASTER", "Name": "Primary"},
                               {"Id": "if-CORE", "InstanceFleetType": "CORE", "Name": "Core"}]}


def seal_collection(coll):
    """The collection's SHA256SUMS as the post-run collection writes it ('<sha256>  ./<path>')."""
    lines = []
    for d, dirs, files in os.walk(coll):
        dirs.sort()
        for n in sorted(files):
            p = os.path.join(d, n)
            lines.append("%s  ./%s\n" % (hashlib.sha256(helpers.read_bytes(p)).hexdigest(),
                                         os.path.relpath(p, coll).replace(os.sep, "/")))
    write(coll, "SHA256SUMS", "".join(sorted(lines, key=lambda x: x.split("  ", 1)[1])))


def build(root, raw_rel, coll_rel, run=RUN, response=None, request=None, collection=None, instances=None, fleets=None,
          metrics=False, response_text=None, stderr="", omit=(), extra=None):
    """A sealed raw directory with EMR roles and a sealed post-run collection holding one run directory.
    omit: raw files left out; extra: {collection-relative path: text} also written and listed (as
    build_requests.py is in the real collection). Returns (raw path, post-run run directory path)."""
    raw = os.path.join(root, *raw_rel.split("/"))
    files = {"collected-summary.json": capacity_doc(),
             "emr/hadoop/list-instances.json": instances if instances is not None else instances_doc(),
             "emr/hadoop/list-instance-fleets.json": fleets if fleets is not None else fleets_doc()}
    if metrics:
        files["emr/hadoop/cloudwatch-emr-metrics.json"] = metrics_doc()
    for rel, obj in files.items():
        if rel not in omit:
            write_json(raw, rel, obj)
    seal(raw)
    coll = os.path.join(root, *coll_rel.split("/"))
    c = collection_doc()
    c["runs"] = [run]
    write_json(coll, "collection.json", collection if collection is not None else c)
    write_json(coll, run + "/request.json", request or request_doc())
    write(coll, run + "/response.json", response_text if response_text is not None else
          json.dumps(response or response_doc(), indent=4) + "\n")
    write(coll, run + "/stderr.txt", stderr)
    for rel, text in (extra or {}).items():
        write(coll, rel, text)
    seal_collection(coll)
    return raw, os.path.join(coll, run)


def golden_raws(tmp):
    """The synthetic raw directories of the byte-identity test (relative names under tmp)."""
    samples = "".join(json.dumps({"at": at, "visible": v, "inFlight": 0, "dlqVisible": 0, "desired": d, "running": d,
                                  "pending": 0}) + "\n"
                      for at, v, d in (("2026-11-21T23:10:00.100+01:00", 0, 0), ("2026-11-21T22:11:00.100Z", 300, 1)))
    raws = {"raw-cap": {"collected-summary.json": capacity_doc(), "samples.jsonl": samples},
            "raw-d": {"summary.json": D_SUMMARY}, "raw-e": {"summary.json": E_SUMMARY},
            "raw-emr": {"collected-summary.json": capacity_doc(), "emr/hadoop/cloudwatch-emr-metrics.json": metrics_doc(),
                        "emr/hadoop/list-instances.json": instances_doc(),
                        "emr/hadoop/list-instance-fleets.json": fleets_doc()}}
    for name, files in raws.items():
        for rel, obj in files.items():
            if isinstance(obj, str):
                write(os.path.join(tmp, name), rel, obj)
            else:
                write_json(os.path.join(tmp, name), rel, obj)
        seal(os.path.join(tmp, name))
    return sorted(raws)


def golden_hashes(tool, tmp):
    """{raw/output: sha256} of tool's outputs (no --post-run), provenance.json read with deriveVersion /3."""
    got = {}
    for name in golden_raws(tmp):
        r = subprocess.run([sys.executable, "-I", tool, "--raw", name, "--out", "o-" + name], capture_output=True,
                           text=True, cwd=tmp)
        if r.returncode != 0:
            raise AssertionError(r.stderr)
        for rel, data in tree_bytes(os.path.join(tmp, "o-" + name)).items():
            if rel == "provenance.json":
                data = re.sub(rb'"deriveVersion": "experiment-derive/\d+"', b'"deriveVersion": "experiment-derive/3"', data)
            got["%s/%s" % (name, rel)] = hashlib.sha256(data).hexdigest()
    return got


class DeriveTablesV4Test(Tmp):
    def derive(self, raw, out, post=None, cwd=None):
        return subprocess.run([sys.executable, "-I", TABLES, "--raw", raw, "--out", out]
                              + (["--post-run", post] if post else []), capture_output=True, text=True, cwd=cwd)

    def case(self, **kw):
        raw, post = build(self.tmp, "raw", "post-run/emr-ec2-cpu", **kw)
        out = os.path.join(self.tmp, "out")
        return self.derive(raw, out, post), out

    def read(self, out, rel):
        return helpers.read_bytes(os.path.join(out, rel)).decode()

    def rows(self, out):
        return [x.split(",") for x in self.read(out, "emr-cpu.csv").splitlines()]

    def test_emr_cpu_csv_is_utc_with_the_raw_value_kept_and_every_point_written(self):
        r, out = self.case()
        self.assertEqual(r.returncode, 0, r.stderr)
        rows = self.rows(out)
        self.assertEqual(rows[0], ["cluster", "instanceId", "role", "stat", "at", "atRaw", "value"])
        self.assertEqual(len(rows) - 1, POINTS)
        self.assertEqual(rows[1], ["hadoopCluster", MASTER, "MASTER", "Average", "2026-11-22T08:40:00Z", local(0), "10.0"])
        for x in rows[1:]:
            self.assertTrue(x[4].endswith("Z"), x)
        for (iid, stat), (ts, vs) in series().items():
            got = [x for x in rows[1:] if x[1] == iid and x[3] == stat]
            pairs = sorted(zip(ts, vs), key=lambda p: p[0][11:16] if p[0].endswith("Z") else "%02d:%s" % (
                int(p[0][11:13]) + 6, p[0][14:16]))
            self.assertEqual([x[5] for x in got], [t for t, _ in pairs], (iid, stat))  # every point, in time order
            self.assertEqual([x[6] for x in got], [repr(v) for _, v in pairs], (iid, stat))
        c1 = [x for x in rows[1:] if x[1] == CORE1 and x[3] == "Average"]
        self.assertEqual([x[4] for x in c1], ["2026-11-22T08:%02d:00Z" % m for m in (40, 45, 50, 55)])
        self.assertEqual([x[6] for x in c1], ["1.0", "55.5", "60.0", "40.0"])
        c2 = [x[4:6] for x in rows[1:] if x[1] == CORE2 and x[3] == "Maximum"]
        self.assertEqual(c2, [["2026-11-22T08:50:00Z", "2026-11-22T08:50:00Z"], ["2026-11-22T08:55:00Z", local(3)]])
        prov = json.loads(self.read(out, "provenance.json"))
        self.assertEqual(prov["timestampsConvertedToUtc"]["emr-cpu.csv"], POINTS - 1)
        self.assertEqual(prov["emrCpu"]["pointCount"], POINTS)
        self.assertEqual(prov["deriveVersion"], "experiment-derive/4")
        self.assertIn("emr-cpu.csv atRaw", prov["timezone"])

    def test_roles_come_from_the_raw_fleets(self):
        r, out = self.case()
        self.assertEqual(r.returncode, 0, r.stderr)
        rows = self.rows(out)[1:]
        self.assertEqual({x[1]: x[2] for x in rows}, {MASTER: "MASTER", CORE1: "CORE", CORE2: "CORE"})
        order = [x[1] for x in rows]
        self.assertEqual(sorted(set(order), key=order.index), [MASTER, CORE1, CORE2])  # MASTER first, then CORE by id
        insts = json.loads(self.read(out, "provenance.json"))["emrCpu"]["instances"]
        self.assertEqual({i: (v["role"], v["instanceFleetId"], v["cluster"]) for i, v in insts.items()},
                         {MASTER: ("MASTER", "if-MASTER", "hadoopCluster"), CORE1: ("CORE", "if-CORE", "hadoopCluster"),
                          CORE2: ("CORE", "if-CORE", "hadoopCluster")})

    def test_provenance_carries_collected_after_the_run_and_the_checked_sums(self):
        r, out = self.case()
        self.assertEqual(r.returncode, 0, r.stderr)
        prov = json.loads(self.read(out, "provenance.json"))
        cpu = prov["emrCpu"]
        self.assertIs(cpu["collectedAfterRun"], True)
        self.assertEqual(cpu["collectedAtUtc"], AT_UTC)
        self.assertEqual(cpu["resolutionNote"], NOTE)
        coll = os.path.join(self.tmp, "post-run", "emr-ec2-cpu")
        want = {rel: hashlib.sha256(helpers.read_bytes(os.path.join(coll, *rel.split("/")))).hexdigest()
                for rel in ("collection.json", RUN + "/request.json", RUN + "/response.json", RUN + "/stderr.txt")}
        self.assertEqual(cpu["source"]["inputsSha256"], want)
        self.assertEqual(cpu["source"]["collectionSha256Sums"], "verified for every input used")
        self.assertEqual(cpu["source"]["run"], RUN)
        self.assertEqual(cpu["rolesFrom"], ["emr/hadoop/list-instances.json", "emr/hadoop/list-instance-fleets.json"])
        for rel in cpu["rolesFrom"]:
            self.assertIn(rel, prov["rawInputsSha256"])
        self.assertEqual(cpu["outputs"], ["emr-cpu.csv", "emr-cpu.svg"])
        self.assertEqual(cpu["instanceCount"], 3)
        self.assertEqual(cpu["requestedWindow"], {"start": "2026-11-22T08:35:00Z", "end": "2026-11-22T09:05:00Z"})
        self.assertEqual(cpu["timestamps"], PERIOD)  # repair 1: peak times are period starts
        self.assertEqual(cpu["observedPointSpacingSeconds"], 300)
        self.assertEqual(cpu["source"]["stderrBytes"], 0)
        self.assertEqual(prov["outputs"], sorted(os.listdir(out)))
        self.assertIn("emr-cpu.csv", prov["outputs"])
        self.assertIn("emr-cpu.svg", prov["outputs"])
        for iid, v in cpu["instances"].items():
            self.assertEqual(sorted(v["stats"]), ["Average", "Maximum"], iid)
            for stat, s in v["stats"].items():
                self.assertEqual(s["points"], len(series()[(iid, stat)][0]), (iid, stat))
                self.assertEqual((s["statusCode"], s["requestedPeriodSeconds"]), ("Complete", 60), (iid, stat))

    def test_peak_per_instance_and_stat_is_the_first_maximum_in_utc(self):
        r, out = self.case()
        self.assertEqual(r.returncode, 0, r.stderr)
        insts = json.loads(self.read(out, "provenance.json"))["emrCpu"]["instances"]
        got = {(i, s): (v["stats"][s]["max"], v["stats"][s]["firstMaxAt"]) for i, v in insts.items() for s in v["stats"]}
        self.assertEqual(got, {(MASTER, "Average"): (20.5, "2026-11-22T08:45:00Z"),
                               (MASTER, "Maximum"): (45.25, "2026-11-22T08:45:00Z"),
                               (CORE1, "Average"): (60.0, "2026-11-22T08:50:00Z"),
                               (CORE1, "Maximum"): (88.75, "2026-11-22T08:50:00Z"),
                               (CORE2, "Average"): (12.0, "2026-11-22T08:55:00Z"),
                               (CORE2, "Maximum"): (25.0, "2026-11-22T08:55:00Z")})

    def test_svg_names_the_role_and_draws_average_solid_and_maximum_dashed(self):
        r, out = self.case()
        self.assertEqual(r.returncode, 0, r.stderr)
        svg = self.read(out, "emr-cpu.svg")
        self.assertNotIn("-06:00", svg)
        self.assertIn("EMR EC2 CPUUtilization, hadoopCluster (x: seconds after 2026-11-22T08:40:00Z)", svg)
        legends = re.findall(r'<text x="\d+" y="\d+" fill="(#[0-9a-f]{6})">([^<]+)</text>', svg)
        self.assertEqual(legends, [(COLOURS[0], "MASTER %s Average" % MASTER), (COLOURS[0], "MASTER %s Maximum" % MASTER),
                                   (COLOURS[1], "CORE %s Average" % CORE1), (COLOURS[1], "CORE %s Maximum" % CORE1),
                                   (COLOURS[2], "CORE %s Average" % CORE2), (COLOURS[2], "CORE %s Maximum" % CORE2)])
        lines = re.findall(r'<polyline fill="none" stroke="(#[0-9a-f]{6})" stroke-width="([0-9.]+)"( stroke-dasharray="7,4")?',
                           svg)
        self.assertEqual(lines, [(COLOURS[i // 2], "2.4" if i % 2 == 0 else "1.4", "" if i % 2 == 0 else ' stroke-dasharray="7,4"')
                                 for i in range(6)])
        self.assertEqual(len(re.findall(r"<circle ", svg)), POINTS)
        self.assertIn("collected after the run: collectedAtUtc %s" % AT_UTC, svg)
        self.assertIn("resolution: " + NOTE, svg)
        self.assertIn(">%s<" % PERIOD, svg)
        self.assertTrue(svg.startswith('<svg xmlns="http://www.w3.org/2000/svg" width="900" height="405"'))

    def test_refusals_exit_2_and_write_nothing(self):
        def resp(f):
            d = response_doc()
            f(d)
            return d

        def label_value(label, i, v):
            def f(d):
                [x for x in d["MetricDataResults"] if x["Label"] == label][0]["Values"][i] = v
            return f

        no_after = collection_doc()
        no_after["collectedAfterRun"] = False
        local_at = collection_doc()
        local_at["collectedAtUtc"] = "2026-11-23T14:27:28-06:00"
        other_run = collection_doc()
        other_run["runs"] = ["p15-other_raw-run-01"]
        extra_inst = instances_doc()
        extra_inst["Instances"].append({"Ec2InstanceId": "i-0ddddddddddddddd4", "InstanceFleetId": "if-CORE"})
        less_inst = instances_doc()
        less_inst["Instances"] = less_inst["Instances"][:2]
        task = fleets_doc()
        task["InstanceFleets"][1]["InstanceFleetType"] = "SPOT-ONLY"
        task_fleet = fleets_doc()
        task_fleet["InstanceFleets"][1]["InstanceFleetType"] = "TASK"
        req_less = request_doc()
        req_less["MetricDataQueries"].pop()

        def req(f):
            d = request_doc()
            f(d)
            return d

        def metric(q, **kw):
            return lambda d: d["MetricDataQueries"][q]["MetricStat"]["Metric"].update(**kw)

        def status(i, v):
            def f(d):
                if v is None:
                    d["MetricDataResults"][i].pop("StatusCode")
                else:
                    d["MetricDataResults"][i]["StatusCode"] = v
            return f

        rep_inst = instances_doc()
        rep_inst["Instances"].append({"Ec2InstanceId": MASTER, "InstanceFleetId": "if-MASTER"})

        def bad_sums_line(raw, coll):
            with open(os.path.join(coll, "SHA256SUMS"), "a") as f:
                f.write("not-a-sha256  ./x\n")

        def drop_request(raw, coll):
            os.remove(os.path.join(coll, RUN, "request.json"))
        cases = [
            ("unpaired", {"response": resp(lambda d: d["MetricDataResults"][2]["Values"].pop())}, "are not paired lists"),
            ("nan", {"response": resp(label_value("%s Average" % CORE1, 1, float("nan")))}, "is not a finite number: nan"),
            ("inf", {"response": resp(label_value("%s Maximum" % MASTER, 0, float("inf")))}, "is not a finite number: inf"),
            ("ninf", {"response": resp(label_value("%s Maximum" % MASTER, 0, float("-inf")))}, "is not a finite number: -inf"),
            ("e400", {"response_text": json.dumps(response_doc(), indent=4).replace("55.5", "1e400")}, "not a finite number"),
            ("string", {"response": resp(label_value("%s Average" % MASTER, 0, "10.0"))}, "is not a finite number: '10.0'"),
            ("bool", {"response": resp(label_value("%s Average" % MASTER, 0, True))}, "is not a finite number: True"),
            ("null", {"response": resp(label_value("%s Average" % MASTER, 0, None))}, "is not a finite number: None"),
            ("absent-from-response", {"response": resp(lambda d: d["MetricDataResults"].pop(5) and d["MetricDataResults"].pop(4)),
                       "request": dict(request_doc(), MetricDataQueries=request_doc()["MetricDataQueries"][:4])},
             "in list-instances.json but not in the response: %s" % CORE2),
            ("absent-from-list", {"instances": less_inst}, "in the response but not in emr/hadoop/list-instances.json: %s" % CORE2),
            ("listed-more", {"instances": extra_inst}, "in list-instances.json but not in the response: i-0ddddddddddddddd4"),
            ("role", {"fleets": task}, "is not resolvable"),
            ("repeat-label", {"response": resp(lambda d: d["MetricDataResults"][3].update(Label="%s Average" % CORE1))},
             "missing, repeated or not"),
            ("bad-label", {"response": resp(lambda d: d["MetricDataResults"][0].update(Label="%s Minimum" % MASTER))},
             "missing, repeated or not"),
            ("one-stat", {"response": resp(lambda d: d["MetricDataResults"].pop(1)), "request": dict(
                request_doc(), MetricDataQueries=[q for i, q in enumerate(request_doc()["MetricDataQueries"]) if i != 1])},
             "%s has no Maximum series" % MASTER),
            ("request", {"request": req_less}, "do not hold the same labels"),
            ("repeat-ts", {"response": resp(lambda d: d["MetricDataResults"][0]["Timestamps"].__setitem__(1, local(0)))},
             "a timestamp is repeated"),
            ("no-zone", {"response": resp(lambda d: d["MetricDataResults"][0]["Timestamps"].__setitem__(1, "2026-11-22T08:45:00"))},
             "without a zone"),
            ("next-token", {"response": resp(lambda d: d.update(NextToken="abc"))}, "NextToken is set"),
            ("after-false", {"collection": no_after}, "does not state collectedAfterRun: true"),
            ("at-local", {"collection": local_at}, "is not a UTC timestamp"),
            ("other-run", {"collection": other_run}, "does not list the run %s" % RUN),
            # repair 1 (P15-WO-59 review findings 1 to 5 and 9)
            ("status-partial", {"response": resp(status(2, "PartialData"))}, "StatusCode 'PartialData' is not Complete"),
            ("status-forbidden", {"response": resp(status(5, "Forbidden"))}, "StatusCode 'Forbidden' is not Complete"),
            ("status-absent", {"response": resp(status(0, None))}, "StatusCode None is not Complete"),
            ("namespace", {"request": req(metric(1, Namespace="AWS/ElasticMapReduce"))},
             "Namespace 'AWS/ElasticMapReduce' is not AWS/EC2"),
            ("metric-name", {"request": req(metric(3, MetricName="NetworkIn"))}, "MetricName 'NetworkIn' is not CPUUtilization"),
            ("label-dimension", {"request": req(lambda d: d["MetricDataQueries"][0]["MetricStat"]["Metric"].update(
                Dimensions=[{"Name": "InstanceId", "Value": CORE1}]))}, "is not '<InstanceId dimension> <Stat>'"),
            ("request-repeat", {"request": req(lambda d: d["MetricDataQueries"].append(d["MetricDataQueries"][0]))},
             "is repeated"),
            ("huge-int", {"response_text": json.dumps(response_doc(), indent=4).replace("55.5", "1" * 400)},
             "is not a finite number: 'an integer of 400 digits'"),
            ("stderr", {"stderr": "An error occurred (ExpiredToken)\n"}, "stderr.txt is not empty (33 bytes)"),
            ("task-role", {"fleets": task_fleet}, "is not resolvable"),
            ("sums-line", {"after": bad_sums_line}, "SHA256SUMS: a line is not '<sha256>  <path>'"),
            ("run-file", {"after": drop_request}, "%s/request.json is missing" % RUN),
            ("no-fleets", {"omit": ("emr/hadoop/list-instance-fleets.json",)},
             "emr/hadoop/list-instances.json exists but emr/hadoop/list-instance-fleets.json does not"),
            ("no-instances-list", {"instances": {"Instances": {"x": 1}}}, "emr/hadoop/list-instances.json: no Instances list"),
            ("instances-top", {"instances": [instances_doc()]}, "emr/hadoop/list-instances.json: no Instances list"),
            ("fleets-top", {"fleets": [fleets_doc()]}, "emr/hadoop/list-instance-fleets.json: no InstanceFleets list"),
            ("repeat-instance", {"instances": rep_inst}, "an Ec2InstanceId is missing or repeated: '%s'" % MASTER),
            ("no-list-instances", {"omit": ("emr/hadoop/list-instances.json",)},
             "the raw directory has no emr/<cluster>/list-instances.json"),
            ("response-top", {"response_text": json.dumps([response_doc()])}, "no MetricDataResults list"),
            ("request-top", {"request": [request_doc()]}, "no MetricDataQueries list"),
            ("metricstat", {"request": req(lambda d: d["MetricDataQueries"][2].update(MetricStat=["Average"]))},
             "Namespace None is not AWS/EC2"),
        ]
        for name, kw, msg in cases:
            with self.subTest(name):
                after = kw.pop("after", None)
                raw, post = build(self.tmp, "raw-" + name, "post-" + name + "/emr-ec2-cpu", **kw)
                if after:
                    after(raw, os.path.dirname(post))
                out = os.path.join(self.tmp, "out-" + name)
                r = self.derive(raw, out, post)
                self.assertEqual(r.returncode, 2, name + r.stderr)
                self.assertIn(msg, r.stderr, name)
                self.assertFalse(os.path.exists(out), name)

    def test_a_post_run_input_that_differs_from_or_is_missing_in_the_sums_is_refused(self):
        for name, rel, how in (("changed", RUN + "/response.json", "differs from"),
                               ("collection", "collection.json", "differs from"),
                               ("stderr", RUN + "/stderr.txt", "differs from"),
                               ("unlisted", RUN + "/request.json", "is not listed in")):
            with self.subTest(name):
                raw, post = build(self.tmp, "raw-" + name, "post-" + name + "/emr-ec2-cpu")
                coll = os.path.dirname(post)
                if name == "unlisted":
                    sums = helpers.read_bytes(os.path.join(coll, "SHA256SUMS")).decode().splitlines(True)
                    write(coll, "SHA256SUMS", "".join(x for x in sums if not x.endswith("./" + rel + "\n")))
                else:
                    with open(os.path.join(coll, *rel.split("/")), "a") as f:
                        f.write(" ")
                out = os.path.join(self.tmp, "out-" + name)
                r = self.derive(raw, out, post)
                self.assertEqual(r.returncode, 2, name + r.stderr)
                self.assertIn("%s the collection's SHA256SUMS" % how, r.stderr, name)
                self.assertIn(rel, r.stderr, name)
                self.assertFalse(os.path.exists(out), name)

    def test_without_post_run_the_outputs_and_provenance_stay_as_before(self):
        raw, post = build(self.tmp, "raw", "post-run/emr-ec2-cpu", metrics=True)
        with_cpu, without = os.path.join(self.tmp, "o-cpu"), os.path.join(self.tmp, "o-plain")
        r1, r2 = self.derive(raw, with_cpu, post), self.derive(raw, without)
        self.assertEqual((r1.returncode, r2.returncode), (0, 0), r1.stderr + r2.stderr)
        a, b = tree_bytes(with_cpu), tree_bytes(without)
        self.assertEqual(sorted(set(a) - set(b)), ["emr-cpu.csv", "emr-cpu.svg"])
        for rel in b:
            if rel != "provenance.json":
                self.assertEqual(a[rel], b[rel], rel)
        pb = json.loads(b["provenance.json"])
        self.assertNotIn("emrCpu", pb)
        self.assertNotIn("emr/hadoop/list-instances.json", pb["rawInputsSha256"])
        self.assertEqual(pb["timezone"], "every timestamp in these outputs is UTC (...Z); capacity.csv and emr-metrics.csv "
                                         "atRaw hold the raw value")
        pa = json.loads(a["provenance.json"])
        self.assertEqual({k: v for k, v in pa.items() if k not in ("emrCpu", "outputs", "rawInputsSha256", "timezone",
                                                                     "timestampsConvertedToUtc", "accountIdsMasked")},
                         {k: v for k, v in pb.items() if k not in ("outputs", "rawInputsSha256", "timezone",
                                                                    "timestampsConvertedToUtc", "accountIdsMasked")})

    def test_experiment_derive_3_outputs_keep_their_bytes(self):
        """GOLDEN_V3: the sha256 of every output that experiment-derive/3 (HEAD 17b63be, derive_tables.py)
        writes for these synthetic raw directories, its provenance.json with deriveVersion read as
        experiment-derive/3. Every byte other than the version string is the same."""
        self.assertEqual(golden_hashes(TABLES, self.tmp), GOLDEN_V3)

    def test_an_extra_listed_file_in_the_collection_is_accepted_and_not_an_input(self):
        r, out = self.case(extra={"build_requests.py": "print('requests')\n"})
        self.assertEqual(r.returncode, 0, r.stderr)
        cpu = json.loads(self.read(out, "provenance.json"))["emrCpu"]
        self.assertEqual(sorted(cpu["source"]["inputsSha256"]),
                         ["collection.json", RUN + "/request.json", RUN + "/response.json", RUN + "/stderr.txt"])

    def test_an_account_id_known_from_the_collection_is_masked(self):
        c = collection_doc()
        c["access"] = "arn:aws:iam::%s:role/read-only" % ACCT
        c["resolutionNote"] = NOTE + " (account %s)" % ACCT
        r, out = self.case(collection=c)
        self.assertEqual(r.returncode, 0, r.stderr)
        t = tree_bytes(out)
        for rel, data in t.items():
            self.assertNotIn(ACCT.encode(), data, rel)
        self.assertIn(b"(account <ACCOUNT-ID>)", t["emr-cpu.svg"])
        prov = json.loads(t["provenance.json"])
        self.assertEqual(prov["emrCpu"]["resolutionNote"], NOTE + " (account <ACCOUNT-ID>)")
        self.assertEqual(prov["accountIdsMasked"]["emr-cpu.svg"], 1)

    def test_out_inside_the_post_run_collection_is_refused(self):
        raw, post = build(self.tmp, "raw", "post-run/emr-ec2-cpu")
        out = os.path.join(os.path.dirname(post), "derived")
        r = self.derive(raw, out, post)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("--out is inside the post-run collection", r.stderr)
        self.assertFalse(os.path.exists(out))


class DeriveAllV3Test(Tmp):
    COLL = "docs/agent-runs/phase-x/verification/post-run/emr-ec2-cpu"

    def setUp(self):
        super().setUp()
        root = self.root = os.path.join(self.tmp, "repo")
        self.runs = []
        for name in ("emr", "cap"):
            rel = "target/experiments/p15-%s/raw-run-01" % name
            run = "p15-%s_raw-run-01" % name
            if name == "emr":
                build(root, rel, self.COLL, run=run, metrics=True)
            else:
                write_json(root, rel + "/collected-summary.json", capacity_doc())
                seal(os.path.join(root, *rel.split("/")))
            runner = "target/experiments/p15-%s/20261122T000000Z" % name
            write_json(root, runner + "/run-record.json", {"status": "SUCCEEDED", "exitCode": 0, "outputDir": rel})
            self.runs.append({"name": run, "raw": rel, "runnerDir": runner})
        self.runs[0]["expectOutputs"] = ["capacity.csv", "capacity.svg", "emr-cpu.csv", "emr-cpu.svg", "emr-metrics.csv",
                                         "emr-metrics.svg", "provenance.json"]
        self.runs[0]["postRunDir"] = self.COLL + "/p15-emr_raw-run-01"
        self.doc = {"schema": "experiment-derive-final-runs-v1", "combined": [], "runs": self.runs,
                    "runSelection": {"rule": "test", "notInDerivedSet": []}}

    def run_all(self, doc, out, root=None, tool=ALL):
        p = write_json(root or self.root, "experiments/derive/final-runs.json", doc)
        return subprocess.run([sys.executable, "-I", tool, "--list", p, "--out", out, "--root", root or self.root],
                              capture_output=True, text=True, cwd=root or self.root)

    def test_post_run_files_are_in_the_index_marked_collected_after_the_run(self):
        out = os.path.join(self.tmp, "o")
        r = self.run_all(self.doc, out)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        t = tree_bytes(out)
        idx = json.loads(t["INDEX.json"])
        listed = {f["path"]: f for f in idx["files"]}
        raw, post = self.runs[0]["raw"], self.runs[0]["postRunDir"]
        mark = {"dir": post, "collectedAfterRun": True, "collectedAtUtc": AT_UTC}
        for rel in ("emr-cpu.csv", "emr-cpu.svg", "provenance.json"):
            f = listed["runs/p15-emr_raw-run-01/" + rel]
            self.assertEqual(f["sources"], [raw, post], rel)
            self.assertEqual(f["postRunSource"], mark, rel)
            self.assertEqual(f["sha256"], hashlib.sha256(t["runs/p15-emr_raw-run-01/" + rel]).hexdigest(), rel)
        for rel in ("capacity.csv", "emr-metrics.csv", "emr-metrics.svg"):
            f = listed["runs/p15-emr_raw-run-01/" + rel]
            self.assertEqual(f["sources"], [raw], rel)
            self.assertNotIn("postRunSource", f, rel)
        self.assertFalse([p for p, f in listed.items() if p.startswith("runs/p15-cap") and "postRunSource" in f])
        self.assertEqual(idx["rule"], "experiment-derive-all/3")
        self.assertEqual(idx["rules"]["derive"], "experiment-derive/4")
        self.assertIn("emr-cpu.csv", idx["timezone"])
        sha_sums = hashlib.sha256(helpers.read_bytes(os.path.join(self.root, *self.COLL.split("/"), "SHA256SUMS"))).hexdigest()
        self.assertEqual(idx["postRunCollections"], {self.COLL: {
            "collectedAfterRun": True, "collectedAtUtc": AT_UTC, "runs": ["p15-emr_raw-run-01"],
            "sha256SumsSha256": sha_sums,
            "collectionJsonSha256": hashlib.sha256(helpers.read_bytes(os.path.join(
                self.root, *self.COLL.split("/"), "collection.json"))).hexdigest()}})
        steps = {s["name"]: s for s in idx["steps"]}
        emr = steps["p15-emr_raw-run-01"]
        self.assertEqual(emr["command"][-2:], ["--post-run", post])
        self.assertEqual(emr["sources"][1], dict(mark, collectionSha256SumsSha256=sha_sums))
        self.assertEqual(len(steps["p15-cap_raw-run-01"]["sources"]), 1)
        self.assertNotIn("--post-run", steps["p15-cap_raw-run-01"]["command"])
        self.assertEqual(emr["expectOutputs"], {"names": self.runs[0]["expectOutputs"], "result": "all written"})
        prov = json.loads(t["runs/p15-emr_raw-run-01/provenance.json"])
        self.assertEqual((prov["emrCpu"]["collectedAfterRun"], prov["emrCpu"]["collectedAtUtc"]), (True, AT_UTC))
        self.assertEqual(json.loads(t["runs/p15-cap_raw-run-01/provenance.json"])["deriveVersion"], "experiment-derive/4")
        r2 = self.run_all(self.doc, os.path.join(self.tmp, "o2"))
        self.assertEqual(r2.returncode, 0, r2.stderr)
        self.assertEqual(tree_bytes(os.path.join(self.tmp, "o2")), t)  # reproducible

    def test_a_post_run_dir_not_named_for_the_run_or_an_out_inside_the_collection_is_refused(self):
        doc = json.loads(json.dumps(self.doc))
        os.makedirs(os.path.join(self.root, *self.COLL.split("/"), "p15-other_raw-run-01"))
        doc["runs"][0]["postRunDir"] = self.COLL + "/p15-other_raw-run-01"
        r = self.run_all(doc, os.path.join(self.tmp, "o"))
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("does not end in the run's name", r.stderr)
        doc["runs"][0]["postRunDir"] = "../outside/p15-emr_raw-run-01"
        r = self.run_all(doc, os.path.join(self.tmp, "o1"))
        self.assertEqual(r.returncode, 2)
        self.assertIn("a repository-relative path without '..' is required", r.stderr)
        out = os.path.join(self.root, *self.COLL.split("/"), "derived")
        r = self.run_all(self.doc, out)
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("--out is inside the post-run collection %s; no INDEX.json written" % self.COLL, r.stderr)
        self.assertFalse(os.path.exists(out))  # refused before anything is created

    def test_a_provenance_without_collected_after_the_run_is_refused(self):
        """A copy of the tools whose derive_tables.py does not write emrCpu into provenance.json."""
        root = os.path.join(self.tmp, "copy")
        for d in ("target", "docs"):
            shutil.copytree(os.path.join(self.root, d), os.path.join(root, d))
        for d in ("derive", "pipeline"):
            shutil.copytree(os.path.join(os.path.dirname(DERIVE), d), os.path.join(root, "experiments", d),
                            ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
        p = os.path.join(root, "experiments", "derive", "derive_tables.py")
        src = helpers.read_bytes(p).decode()
        self.assertEqual(src.count('            prov["emrCpu"] = cpu_prov\n'), 1)
        write(root, "experiments/derive/derive_tables.py", src.replace('            prov["emrCpu"] = cpu_prov\n', ""))
        out = os.path.join(self.tmp, "o")
        r = self.run_all(self.doc, out, root=root, tool=os.path.join(root, "experiments", "derive", "derive_all.py"))
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("provenance.json does not carry emrCpu with collectedAfterRun true", r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "INDEX.json")))


class CommittedListV3Test(unittest.TestCase):
    """The committed list names the post-run collection for every EMR run and requires emr-cpu outputs."""

    def test_every_emr_run_names_its_post_run_dir_and_expects_emr_cpu(self):
        doc = helpers.load_json(os.path.join(DERIVE, "final-runs.json"))
        emr = ["p15-a1-hadoop-10k-r5_raw-run-01", "p15-a3-spark-10k-r5_raw-run-01", "p15-b1-hadoop-50k_raw-run-03",
               "p15-b1-hadoop-50k_raw-run-04", "p15-b3-spark-50k_raw-run-01"]
        self.assertEqual([r["name"] for r in doc["runs"] if "postRunDir" in r], emr)
        for r in doc["runs"]:
            if r["name"] in emr:
                self.assertEqual(r["postRunDir"], "docs/agent-runs/phase-15/verification/post-run/emr-ec2-cpu/" + r["name"])
                self.assertEqual(r["expectOutputs"], ["capacity.csv", "capacity.svg", "emr-cpu.csv", "emr-cpu.svg",
                                                      "emr-metrics.csv", "emr-metrics.svg", "provenance.json"], r["name"])
        self.assertEqual(len(doc["runs"]), 10)
        self.assertEqual([c["name"] for c in doc["combined"]], ["combined-a", "combined-b"])


if __name__ == "__main__":
    unittest.main()
