"""Groups 1-5 on the fixture world; every expected value is computed by hand from fixtures.py."""

import json
import os

import helpers
import fixtures as FX


class Retrieval(helpers.World):
    def test_metrics_by_mode(self):
        _, out = self.run_script("retrieval_metrics.py")
        r = self.load(os.path.join(out, "retrieval-metrics.json"))
        self.assertEqual(r["scoredQueries"], 4)
        self.assertEqual([u["id"] for u in r["unscoredQueries"]], ["u01"])
        allm = r["metrics"]["headline-all"]["modes"]
        self.assertAlmostEqual(allm["graph-only"]["rr"]["mean"], 0.5)
        self.assertAlmostEqual(allm["fused"]["rr"]["mean"], 0.666667)
        self.assertAlmostEqual(allm["graph-only"]["recall@1"]["mean"], 0.166667)
        self.assertAlmostEqual(allm["graph-only"]["recall@3"]["mean"], 0.5)
        self.assertAlmostEqual(allm["graph-only"]["precision@3"]["mean"], round((1 / 3.0 + 1 / 3.0) / 3, 6))
        self.assertEqual(allm["vectors-only"]["rr"]["mean"], 0.0)
        self.assertEqual(allm["vectors-only"]["queriesWithEmptyList"], 3)
        self.assertEqual(r["metrics"]["coauthors-without-controls"]["queries"], 1)
        self.assertEqual(r["gradedNdcg"]["value"], "not applicable")
        self.assertEqual(r["openSearchComparison"]["value"], "missing")
        b = allm["fused"]["rr"]["bootstrap95"]
        self.assertLessEqual(b["lower"], 0.666667)
        self.assertGreaterEqual(b["upper"], 0.666667)

    def test_relevance_flags_are_rechecked(self):
        _, out = self.run_script("retrieval_metrics.py")
        r = self.load(os.path.join(out, "retrieval-metrics.json"))
        # g02's frozen flags say relevant, but the evidence text names no label (graph-only and fused)
        self.assertEqual(r["relevanceConsistency"]["disagreements"], 2)

    def test_a_changed_input_is_refused_and_nothing_is_written(self):
        with open(os.path.join(self.root, self.m["inputs"]["e.retrievalLists"]["path"]), "a") as fh:
            fh.write("\n")
        p, out = self.run_script("retrieval_metrics.py", check=False)
        self.assertEqual(p.returncode, 2)
        self.assertIn("differs from the manifest", p.stderr)
        self.assertFalse(os.path.exists(out))

    def test_existing_output_is_refused(self):
        os.mkdir(os.path.join(self.root, "out"))
        p, _ = self.run_script("retrieval_metrics.py", check=False)
        self.assertEqual(p.returncode, 2)


class AnswerQuality(helpers.World):
    def test_mechanical_checks(self):
        _, out = self.run_script("answer_quality.py")
        r = self.load(os.path.join(out, "answer-quality.json"))
        self.assertEqual((r["questions"], r["answered"], r["abstained"]), (5, 2, 3))
        self.assertEqual(r["claimSupportReturned"]["value"], 0.75)
        self.assertEqual(r["claimSupportVerifier"]["value"], 0.6)
        self.assertEqual(r["contradictionRate"]["value"], 0.2)
        edges = r["coauthorEdgeValidity"]["citedByVerifiedClaims"]
        self.assertEqual(edges["valid"]["numerator"], 1)
        self.assertEqual(edges["valid"]["denominator"], 2)
        self.assertEqual(edges["invalidEvidenceIds"], ["ev-coauthor-edge-" + "2" * 32])
        self.assertEqual(r["graphPathValidity"]["citedByVerifiedClaims"]["valid"]["value"], 1.0)
        self.assertEqual(r["supportingPublicationValidity"]["value"], 0.5)
        self.assertEqual(r["identifierAccuracy"]["inCitedEvidence"]["value"], 1.0)
        self.assertEqual(r["numericalAccuracy"]["numerator"], 4)
        self.assertEqual(r["numericalAccuracy"]["denominator"], 5)
        self.assertEqual(r["abstention"]["correctAbstentions"]["value"], 1.0)
        self.assertEqual(r["abstention"]["falseAbstentions"]["numerator"], 1)
        self.assertEqual(r["abstention"]["falseAbstentions"]["denominator"], 3)
        with open(os.path.join(out, "human-rating-sheet.csv")) as fh:
            rows = fh.read().strip().split("\n")
        self.assertEqual(len(rows), 3)
        self.assertTrue(rows[0].startswith("queryRef,kind,question"))


class GraphCorrectness(helpers.World):
    def test_rates_tests_and_audit(self):
        _, out = self.run_script("graph_correctness.py")
        r = self.load(os.path.join(out, "graph-correctness.json"))
        ri = r["referentialIntegrity"]
        self.assertEqual((ri["AUTHORED"]["numerator"], ri["AUTHORED"]["denominator"]), (3, 4))
        self.assertEqual(ri["COAUTHORED_WITH"]["value"], 1.0)
        self.assertIsNone(ri["AFFILIATED_WITH"]["value"])
        self.assertEqual(ri["edge-support"]["value"], 1.0)
        self.assertEqual(r["duplicateRate"]["Researcher"]["numerator"], 0)
        self.assertEqual(r["duplicateRate"]["Work.sameTitleAndYearGroups"]["groups"], 1)
        orph = r["orphanRate"]
        self.assertEqual((orph["Researcher"]["numerator"], orph["Work"]["numerator"], orph["Venue"]["numerator"],
                          orph["Institution"]["numerator"]), (0, 1, 1, 1))
        self.assertEqual(orph["Work"]["worksWithAuthorCount0"], 1)
        es = r["coauthorEdgeSupport"]
        self.assertEqual(es["allConditions"]["value"], 0.5)
        self.assertEqual(es["supportRowsExist"]["value"], 1.0)
        self.assertEqual(es["supportCountEqualsJointPublicationCount"]["value"], 0.5)
        self.assertEqual(es["firstFailingEdges"][0]["edgeId"], FX.E2)
        t = r["knownSmallGraphTests"]
        self.assertEqual(len(t["tests"]), 2)
        star = [x for x in t["tests"] if x["name"].startswith("star")][0]
        self.assertEqual(star["line"], 3)
        self.assertEqual(star["categories"], ["bridges", "communities", "k-core"])
        self.assertEqual(r["phase15Counters"]["b3"]["invariantFailureCount"], 1)
        self.assertEqual(r["p0VersusA3r5"]["different"], ["runId"])
        audit = {x["evidenceId"]: x for x in r["provenanceAudit"]["items"]}
        self.assertEqual(r["provenanceAudit"]["poolSize"], 4)
        ok = audit["ev-coauthor-edge-" + "1" * 32]["works"][0]
        self.assertEqual((ok["dblpKey"], ok["dblpRecordFound"], ok["namesInDblpAuthors"], ok["dblpYearEqualsWorkYear"]),
                         ("reference/x/AB08", True, True, True))
        bad = audit["ev-coauthor-edge-" + "2" * 32]["works"][0]
        self.assertFalse(bad["namesInDblpAuthors"])

    def test_sample_order_is_seeded_and_stable(self):
        _, a = self.run_script("graph_correctness.py", out="a")
        _, b = self.run_script("graph_correctness.py", out="b")
        ia = [x["evidenceId"] for x in self.load(os.path.join(a, "graph-correctness.json"))["provenanceAudit"]["items"]]
        ib = [x["evidenceId"] for x in self.load(os.path.join(b, "graph-correctness.json"))["provenanceAudit"]["items"]]
        self.assertEqual(ia, ib)

    def test_a_p0_file_that_fails_its_sum_is_refused(self):
        p = os.path.join(self.root, self.m["p0"]["root"], FX.RUN, "jsonl/edge-support/part-00000.jsonl")
        with open(p, "a") as fh:
            fh.write("{}\n")
        proc, out = self.run_script("graph_correctness.py", check=False)
        self.assertEqual(proc.returncode, 2)
        self.assertIn("P0 SHA256SUMS", proc.stderr)
        self.assertFalse(os.path.exists(out))


class Performance(helpers.World):
    def test_tables(self):
        _, out = self.run_script("performance.py")
        r = self.load(os.path.join(out, "performance.json"))
        lv = r["queryLoad"]["levels"]["1"]
        self.assertEqual((lv["queries"], lv["answered"], lv["errors"]), (6, 4, 2))
        self.assertEqual(lv["throughputAnsweredPerSecond"], 0.1)
        self.assertEqual((lv["endToEndMs"]["p50"], lv["endToEndMs"]["p95"], lv["endToEndMs"]["p99"]), (200, 400, 400))
        self.assertTrue(lv["endToEndMs"]["p99IsMax"])
        self.assertEqual(lv["stageLatencyMs"]["synthesis"]["p50"], 100)
        self.assertEqual(r["queryLoad"]["apiScaling"]["scaleOut"], 0)
        c3 = r["embeddingWorker"]["C-r3"]
        self.assertEqual(c3["scaleOutTriggerDelaySeconds"], 174.5)
        self.assertEqual(c3["scaleOutActivityDurationSeconds"], 30.0)
        self.assertEqual(c3["sendToFirstWorkerStartSeconds"], 210.0)
        self.assertEqual(c3["scaleInDelaySeconds"], 360.0)
        self.assertEqual(c3["status"]["status"], "FAILED")
        self.assertEqual(r["embeddingWorker"]["C-r3-recheckScaling"]["scaleOutTriggerDelaySeconds"], 174.5)
        self.assertEqual(r["embeddingWorker"]["C-attempt-1"]["entriesSuccessful"], 0)
        self.assertEqual(r["embeddingWorker"]["spreadAcrossC"]["drainSeconds"], {"runs": 2, "min": 270, "max": 290, "mean": 280.0, "label": "2 runs"})
        f = r["recovery"]
        self.assertEqual((f["poisonToDeadLetterSeconds"], f["recoveryTimeSeconds"], f["dlqDelta"]), (1300.0, 480.0, 1))
        self.assertEqual(f["scaleOutTriggerDelaySeconds"], "not recorded")
        b1 = r["emr"]["runs"]["B1-attempt-8"]
        self.assertEqual(b1["initialCapacityReadySeconds"], 210.0)
        self.assertEqual(b1["scaleOut"], [{"provisioningDelaySeconds": 120.0}])
        self.assertEqual(b1["stageWallSeconds"], 600.0)
        cost = r["estimatedCost"]
        self.assertEqual(cost["largestCostDrivers"][0], {"experiment": "E-r2", "component": "model calls (list-price estimate from the call log)", "usd": 0.5})
        self.assertAlmostEqual(cost["combinedB"]["components"][0]["usd"], 0.138574)
        self.assertEqual(cost["C-r2"]["estimate"], "not recorded")


class EntityResolution(helpers.World):
    def test_counters_without_a_report(self):
        _, out = self.run_script("er_summary.py")
        r = self.load(os.path.join(out, "er-summary.json"))
        self.assertTrue(r["heldOut"]["status"].startswith("NOT RUN"))
        ri = r["coverage"]["A2-r5"]["tasks"]["RESEARCHER_IDENTITY"]
        self.assertEqual(ri["decidedPairs"], 8)
        self.assertTrue(ri["decidedEqualsInputMinusInvalidMinusOverflow"])
        self.assertEqual(ri["coverage"]["value"], 0.625)
        self.assertEqual(ri["unresolvedRate"]["value"], 0.375)
        self.assertEqual(r["coverage"]["P0-local"]["tasks"]["RESEARCHER_IDENTITY"]["coverage"]["value"], 0.5)
        self.assertEqual(r["coverage"]["A2-r5"]["llm"]["llmFailedClosed"], 1)
        self.assertEqual(r["decisionsByPathProduction"]["RESEARCHER_IDENTITY"], {"EXACT_IDENTIFIER/ACCEPTED": 3})
        self.assertEqual(len(r["abstentionTests"]), 1)

    def test_a_v2_report_is_refused(self):
        rep = os.path.join(self.root, "report.json")
        split_sha = self.m["benchmark"]["erGoldSet"]["splitManifest"]["sha256"]
        with open(rep, "w") as fh:
            json.dump({"tool": "er-held-out-report/2", "reportSchemaVersion": "held-out-report-v2",
                       "inputs": {"splitManifestSha256": split_sha}, "results": {"HELD_OUT": {"x": 1}}}, fh)
        p, out = self.run_script("er_summary.py", "--held-out-report", rep, check=False)
        self.assertEqual(p.returncode, 2)
        self.assertIn("er-held-out-report/3", p.stderr)
        self.assertFalse(os.path.exists(out))


if __name__ == "__main__":
    import unittest
    unittest.main()
