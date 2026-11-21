"""Offline tests of the summarisers on recorded sample inputs (no AWS).

Recorded inputs: fixtures/run-manifest-local-20261120.json is the real `_run-manifest.json` of the
2026-11-20 local PipelineDriver run on the committed samples (target/local-pipeline/20261120T175603Z/,
source sha256 3aaf40ae...98a4), with only the absolute checkout path replaced by "<repo>/" (sed).
It predates P15-WO-01, so it has NO variable.frameworkCounters: the genuine "not recorded" case.
Synthetic inputs are built in the tests and labelled as such.
"""

import copy
import json
import os
import unittest

import helpers
import sc_summarize as S
from sc_experiment import NOT_RECORDED

FIX = helpers.FIXTURES


def recorded_manifest():
    with open(os.path.join(FIX, "run-manifest-local-20261120.json")) as f:
        return json.load(f)


class HadoopSummaryTest(unittest.TestCase):
    def test_missing_framework_counters_are_not_recorded_never_zero(self):
        s = S.hadoop_summary(recorded_manifest())
        self.assertEqual(s["frameworkTotals"], NOT_RECORDED)
        self.assertTrue(s["frameworkCountersPerJob"])
        for job, fw in s["frameworkCountersPerJob"].items():
            self.assertEqual(fw, NOT_RECORDED, job)
        self.assertEqual(sorted(s["frameworkNotRecordedForJobs"]),
                         sorted(j["job"] for j in recorded_manifest()["jobGraph"]))
        self.assertNotIn(0, [v for v in s["frameworkCountersPerJob"].values()])

    def test_actual_work_counts_come_from_the_job_counters(self):
        m = recorded_manifest()
        s = S.hadoop_summary(m)
        extract = next(j for j in m["jobGraph"] if j["job"] == "dblp-extract")
        self.assertEqual(s["workCounters"]["WORKS_EMITTED"]["dblp-extract"], extract["counters"]["WORKS_EMITTED"])
        self.assertIsInstance(s["workCounters"]["SELECTED_WORKS_EMITTED"], dict)

    def test_one_job_without_framework_counters_is_listed_and_left_out_of_totals(self):
        m = copy.deepcopy(recorded_manifest())  # synthetic: framework counters added for all but one job
        jobs = [j["job"] for j in m["jobGraph"]]
        m["variable"]["frameworkCounters"] = {j: {"TOTAL_LAUNCHED_MAPS": 2, "REDUCE_SHUFFLE_BYTES": 100,
                                                  "NUM_FAILED_MAPS": 0} for j in jobs[1:]}
        s = S.hadoop_summary(m)
        self.assertEqual(s["frameworkCountersPerJob"][jobs[0]], NOT_RECORDED)
        self.assertEqual(s["frameworkNotRecordedForJobs"], [jobs[0]])
        self.assertEqual(s["frameworkTotals"]["TOTAL_LAUNCHED_MAPS"], 2 * (len(jobs) - 1))
        self.assertEqual(s["frameworkCountersPerJob"][jobs[1]]["MILLIS_MAPS"], NOT_RECORDED)
        self.assertEqual(s["frameworkCountersPerJob"][jobs[1]]["NUM_FAILED_MAPS"], 0)


STDOUT = """-XX:InitialHeapSize=264241152 -XX:MaxHeapSize=3221225472 -XX:+PrintCommandLineFlags
jsonl selected-works.jsonl lines=10 sha256=%s
jsonl export: s3://fake-curated/curated/hadoop/snapshot-2026-11-20/run-x/phase4-jsonl/
complete: s3://fake-artifact/bounded-run/course/out/attempt-1/snapshot-2026-11-20/run-x/_run-manifest.json
""" % ("a" * 64)


class StepLogTest(unittest.TestCase):
    def test_heap_export_and_clean_stderr(self):
        r = S.scan_step_logs(STDOUT, "INFO all fine\nspill dir java.io.tmpdir=/tmp\n")
        self.assertEqual(r["stdout"]["maxHeapSizeBytes"], 3221225472)
        self.assertEqual(r["stdout"]["jsonlFiles"][0]["lines"], 10)
        self.assertTrue(r["stdout"]["jsonlExportUri"].endswith("phase4-jsonl/"))
        self.assertEqual(r["temporaryFilesRemain"], {"found": False, "lines": []})
        self.assertFalse(r["accessDenied"]["curatedHadoopDenied"])
        self.assertIn("java.io.tmpdir=/tmp", r["tempOrSpillPathsMentioned"])

    def test_temporary_files_remain_found_in_stderr(self):
        err = "x\nTEMPORARY FILES REMAIN: /tmp/jsonl-spill-1/run-0.bin\ny\n"
        r = S.scan_step_logs(STDOUT, err)
        self.assertEqual(r["temporaryFilesRemain"], {"found": True, "lines": [2]})

    def test_marker_in_stdout_only_is_not_counted_as_stderr(self):
        r = S.scan_step_logs(STDOUT + "TEMPORARY FILES REMAIN: x\n", "")
        self.assertFalse(r["temporaryFilesRemain"]["found"])

    def test_access_denied_under_curated_hadoop(self):
        err = "com.amazonaws: Access Denied (Service: Amazon S3; Status Code: 403) s3://c/curated/hadoop/S/R/x\n"
        r = S.scan_step_logs(STDOUT, err)
        self.assertTrue(r["accessDenied"]["curatedHadoopDenied"])

    def test_logs_not_fetched_are_not_recorded(self):
        r = S.scan_step_logs(None, None)
        self.assertEqual(r["stdout"], NOT_RECORDED)
        self.assertEqual(r["temporaryFilesRemain"], NOT_RECORDED)
        self.assertEqual(r["tempOrSpillPathsMentioned"], NOT_RECORDED)

    def test_missing_heap_line_is_not_recorded(self):
        r = S.scan_step_logs("no flags here\n", "")
        self.assertEqual(r["stdout"]["maxHeapSizeBytes"], NOT_RECORDED)


class ErSummaryTest(unittest.TestCase):
    # recorded sizes: the 2026-11-20 local export (target/local-pipeline/20261120T175603Z/phase4-jsonl/)
    SIZES = {"selected-works.jsonl": 223585, "match-candidates.jsonl": 133537, "pair-candidates.jsonl": 325798}

    def test_input_mix_and_decisions_per_task(self):
        run = {"event": "batch_run", "family": "entity-resolution", "outcome": "COMPLETED", "exitCode": 0,
               "provenance": {"erRunId": "run-" + "b" * 32},
               "counters": {"decisions": 120, "RESEARCHER_IDENTITY.input": 100, "RESEARCHER_IDENTITY.accepted": 40,
                            "WORK.input": 20, "inputBytesRead": 682920, "inputLimitBytes": 805306368}}
        s = S.er_summary(run, self.SIZES)
        self.assertEqual(s["inputBytesTotal"], 682920)
        self.assertAlmostEqual(s["inputShare"]["match-candidates.jsonl"], 133537 / 682920, places=5)
        self.assertEqual(s["decisions"], 120)
        self.assertEqual(s["decisionsPerTask"]["RESEARCHER_IDENTITY"]["accepted"], 40)
        self.assertEqual(s["peakHeapBytes"], NOT_RECORDED)  # the summary has no peak-heap counter today
        self.assertEqual(s["erRunId"], "run-" + "b" * 32)

    def test_no_batch_run_and_missing_size(self):
        sizes = dict(self.SIZES)
        sizes["pair-candidates.jsonl"] = NOT_RECORDED
        s = S.er_summary(None, sizes)
        self.assertEqual(s["inputBytesTotal"], NOT_RECORDED)
        self.assertEqual(s["decisions"], NOT_RECORDED)


class LoadManifestTest(unittest.TestCase):
    def test_recorded_spark_load_manifest(self):
        # recorded: the committed Phase 7 storage fixture (real local Spark output, read-only)
        p = os.path.join(helpers.REPO, "modules/storage/src/test/resources/fixtures/p7-wo-02b/"
                         "run-9e35908d2405e70f02d7e11b7fb56137/_load-manifest.json")
        with open(p) as f:
            m = json.load(f)
        s = S.load_manifest_summary(m, 1000)
        self.assertEqual(s["coauthoredWithEdges"], 360)
        self.assertEqual(s["semanticSummaries"], 368)
        self.assertTrue(s["loadCanCompleteWithinMaxVectors"])
        self.assertFalse(S.load_manifest_summary(m, 300)["loadCanCompleteWithinMaxVectors"])

    def test_missing_entries_are_not_recorded(self):
        s = S.load_manifest_summary({"entries": []}, 1000)
        self.assertEqual(s["coauthoredWithEdges"], NOT_RECORDED)
        self.assertEqual(s["loadCanCompleteWithinMaxVectors"], NOT_RECORDED)


class CapacityAndScalingTest(unittest.TestCase):
    def test_capacity_timeline_from_list_instances(self):
        insts = {"Instances": [
            {"Ec2InstanceId": "i-1", "InstanceFleetId": "if-p", "Market": "ON_DEMAND",
             "Status": {"Timeline": {"CreationDateTime": "2026-11-22T10:00:00Z", "ReadyDateTime": "2026-11-22T10:06:00Z",
                                     "EndDateTime": "2026-11-22T10:40:00Z"}}},
            {"Ec2InstanceId": "i-3", "InstanceFleetId": "if-t", "Market": "SPOT",
             "Status": {"Timeline": {"CreationDateTime": "2026-11-22T10:15:00Z", "ReadyDateTime": "2026-11-22T10:19:00Z",
                                     "EndDateTime": "2026-11-22T10:30:00Z"}}},
            {"Ec2InstanceId": "i-2", "InstanceFleetId": "if-c", "Market": "ON_DEMAND",
             "Status": {"Timeline": {"CreationDateTime": "2026-11-22T10:00:00Z", "ReadyDateTime": "2026-11-22T10:06:30Z"}}}]}
        fleets = {"InstanceFleets": [{"Id": "if-t", "InstanceFleetType": "TASK", "TargetSpotCapacity": 0,
                                      "ProvisionedSpotCapacity": 0}]}
        s = S.emr_capacity_timeline(insts, fleets)
        self.assertEqual(s["peakInstancesRunning"], 3)
        self.assertEqual([e["event"] for e in s["timeline"]][-1], "released")
        self.assertEqual(s["instances"][2]["endedAt"], NOT_RECORDED)
        self.assertEqual(s["requestedCapacityByFleet"][0]["TargetSpotCapacity"], 0)
        self.assertEqual(S.emr_capacity_timeline(insts)["requestedCapacityByFleet"], NOT_RECORDED)

    def test_scaling_events(self):
        # the real format (P15-WO-33): C-r2's describe-scaling-activities answer, byte for byte
        # ("Setting desired count to N.", no "from"; StartTime with a -06:00 offset; newest first)
        acts = helpers.load_json(os.path.join(FIX, "c-r2-scaling-activities.json"))
        s = S.scaling_events(acts, baseline_desired=0, window=("2026-11-21T20:20:09Z", "2026-11-21T20:42:54Z"))
        self.assertEqual((s["scaleOut"], s["scaleIn"]), (1, 1))
        self.assertEqual([e["kind"] for e in s["events"]], ["scale-out", "scale-in"])
        self.assertEqual(S.scaling_events(acts)["scaleOut"], 0)  # no baseline: the first "from" is not recorded

    def test_drain_time_and_worker_runs(self):
        samples = [{"at": "2026-11-22T10:00:30Z", "visible": 300, "inFlight": 0},
                   {"at": "2026-11-22T10:04:00Z", "visible": 0, "inFlight": 0}]
        self.assertEqual(S.drain_time(samples, "2026-11-22T10:00:00Z"), 240.0)
        self.assertEqual(S.drain_time(samples[:1], "2026-11-22T10:00:00Z"), NOT_RECORDED)
        # the real format (P15-WO-33): batch_run lines of family embedding (fixture provenance in
        # test_wo33_fixes) plus C-r2's real model_call lines, which are not run summaries
        events = (helpers.load_json(os.path.join(FIX, "embedding-batch-run-events.json"))["events"]
                  + helpers.load_json(os.path.join(FIX, "c-r2-worker-model-call-events.json"))["events"]
                  + [{"timestamp": 3, "message": "unrelated"}])
        w = S.worker_runs(events)
        self.assertEqual((w["runs"], w["runsCounted"], w["totals"]["written"]), (3, 2, 300))
        doc = json.loads(events[2]["message"])
        del doc["counters"]["alreadyStored"]
        w = S.worker_runs(events[:2] + [dict(events[2], message=json.dumps(doc))])
        self.assertEqual(w["totals"]["alreadyStored"], NOT_RECORDED)  # one counted run lacks it: never counted as 0
        self.assertEqual(S.worker_runs([])["totals"]["written"], NOT_RECORDED)

    def test_evidence_lookup_writes(self):
        line = {"event": "evidence_lookup_write", "rule": "services-evidence-lookup/2", "evidenceIds": 152, "created": 150,
                "unchanged": 0, "replaced": 2, "kept": 0, "invalid": 0, "failed": 0, "skipped": 0}
        ev = [{"message": json.dumps(line)}, {"message": json.dumps(dict(line, created=40, replaced=0, evidenceIds=40))}]
        s = S.evidence_lookup_writes(ev)
        self.assertEqual((s["answers"], s["rule"], s["rulesSeen"]), (2, "services-evidence-lookup/2", ["services-evidence-lookup/2"]))
        self.assertEqual(s["counters"]["created"]["sum"], 190)
        self.assertEqual(s["counters"]["replaced"]["sum"], 2)
        no_replaced = dict(line)
        del no_replaced["replaced"]
        self.assertEqual(S.evidence_lookup_writes([{"message": json.dumps(no_replaced)}])["counters"]["replaced"], NOT_RECORDED)
        self.assertEqual(S.evidence_lookup_writes([])["counters"], NOT_RECORDED)

    def test_chain_run_pickers(self):
        h, h2, e, e2 = "run-" + "1" * 32, "run-" + "2" * 32, "run-" + "3" * 32, "run-" + "4" * 32
        runs = [{"provenance": {"runId": h2, "erRunId": e2}}, {"provenance": {"runId": h, "erRunId": e}}]
        self.assertEqual(S.pick_er_run(runs, h), (e, "batch_run summary"))
        self.assertIsNone(S.pick_er_run(runs[:1], h)[0])
        self.assertIsNone(S.pick_er_run(runs + [{"provenance": {"runId": h, "erRunId": e2}}], h)[0])
        self.assertTrue(S.spark_run_matches({"inputs": [{"runId": h}, {"runId": e}]}, h, e))
        self.assertFalse(S.spark_run_matches({"inputs": [{"runId": h}, {"runId": e2}]}, h, e))

    def test_percentiles(self):
        xs = list(range(1, 101))
        self.assertEqual((S.percentile(xs, 50), S.percentile(xs, 95), S.percentile(xs, 99)), (50, 95, 99))
        self.assertEqual(S.percentile([], 50), NOT_RECORDED)
        self.assertEqual(S.latency_stats([None, "x"])["count"], 0)


if __name__ == "__main__":
    unittest.main()
