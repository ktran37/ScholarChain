"""E's per-source lists and Phase 16 retrieval metrics on synthetic records (labelled), and the
query-set rule (rebuilt from the dataset cache when it is present)."""

import hashlib
import math
import os
import subprocess
import sys
import tempfile
import unittest

import helpers

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "retrieval"))
import modes  # noqa: E402

EXTRACT = os.path.join(helpers.REPO, "datasets/.cache/dblp/extract/dblp-2026-11-01-head-4340672.xml")


def rec(items):
    """items: [(evidenceId, channel, text)] in fused order; semantic items are pointers (textS3Uri)."""
    return {"explain": {"scoreComponents": {"items": [{"evidenceId": e, "channel": c, "score": 1.0} for e, c, _ in items]},
                        "verification": {"abstained": False, "claims": [{"status": "VERIFIED"}]}},
            "evidence": {"graphEvidence": [{"evidenceId": e, "text": t} for e, c, t in items if c == "graph"],
                         "semanticContext": [{"evidenceId": e, "textS3Uri": "s3://rag/semantic-context/%s.json" % e}
                                             for e, c, t in items if c == "semantic"]},
            "postStatus": 200, "claims": 1}


def sources(items):
    return {"s3://rag/semantic-context/%s.json" % e: t for e, c, t in items if c == "semantic"}


ITEMS = [("g1", "graph", "coauthor Ada Lovelace 0001"), ("s1", "semantic", "unrelated"),
         ("g2", "graph", "nothing"), ("s2", "semantic", "a summary naming Bob Babbage"),
         ("g3", "graph", "Bob Babbage and ada lovelace")]


class MetricsTest(unittest.TestCase):
    def setUp(self):
        self.r = rec(ITEMS)
        self.src = sources(ITEMS)
        self.labels = ["Ada Lovelace", "Bob Babbage", "Carl Gauss"]
        self.q = {"kind": "graph-style", "labels": self.labels}

    def test_per_source_lists_keep_fused_order_and_relevance(self):
        lists = modes.retrieval_lists(self.r, self.q, self.src)
        self.assertEqual([x["evidenceId"] for x in lists["fused"]], ["g1", "s1", "g2", "s2", "g3"])
        self.assertEqual([x["evidenceId"] for x in lists["graph-only"]], ["g1", "g2", "g3"])
        self.assertEqual([x["rank"] for x in lists["vectors-only"]], [1, 2])
        self.assertEqual(lists["fused"][0]["labelsMatched"], ["Ada Lovelace"])
        self.assertEqual(lists["vectors-only"][1]["labelsMatched"], ["Bob Babbage"])  # from the fetched source text

    def test_a_pointer_without_its_source_document_matches_nothing(self):
        lists = modes.retrieval_lists(self.r, self.q, {})
        self.assertFalse(any(x["relevant"] for x in lists["vectors-only"]))

    def test_recall_precision_mrr_ndcg(self):
        lists = modes.retrieval_lists(self.r, self.q, self.src)
        f = modes.metrics(lists["fused"], self.labels)
        self.assertAlmostEqual(f["recall@5"], 2 / 3)
        self.assertAlmostEqual(f["precision@5"], 3 / 5)
        self.assertEqual(f["mrr"], 1.0)
        dcg = 1 / math.log2(2) + 1 / math.log2(5) + 1 / math.log2(6)
        idcg = 1 / math.log2(2) + 1 / math.log2(3) + 1 / math.log2(4)
        self.assertAlmostEqual(f["ndcg@5"], dcg / idcg)
        v = modes.metrics(lists["vectors-only"], self.labels)
        self.assertEqual(v["mrr"], 0.5)
        self.assertAlmostEqual(v["recall"], 1 / 3)
        empty = modes.metrics([], self.labels)
        self.assertEqual((empty["mrr"], empty["ndcg@10"], empty["hit"]), (0.0, 0.0, False))

    def test_text_style_relevance_is_by_work_identity_not_by_name(self):
        q = {"kind": "text-style", "labels": ["Ada Lovelace"], "targetWorkIds": ["doi:10.1000/x1", "dblp:ref/a/b"]}
        items = [("g1", "graph", "Ada Lovelace wrote it"), ("s1", "semantic", '{"subjectId": "dblp:ref/a/b"}')]
        lists = modes.retrieval_lists(rec(items), q, sources(items))
        self.assertFalse(lists["graph-only"][0]["relevant"])  # the author's name alone does not count
        self.assertTrue(lists["vectors-only"][0]["relevant"])
        self.assertEqual(lists["vectors-only"][0]["workIdsMatched"], ["dblp:ref/a/b"])

    def test_answer_behaviour_for_unsupported_questions(self):
        b = modes.answer_behaviour(self.r)
        self.assertEqual((b["abstained"], b["claimStatuses"]), (False, ["VERIFIED"]))
        self.assertEqual(modes.answer_behaviour({"postStatus": 0})["abstained"], "not recorded")


class ModelCostTest(unittest.TestCase):
    def test_timeouts_and_server_errors_are_charged_the_worst_case(self):
        import sc_query
        for status in (0, 500, 502, 503, 504):
            self.assertEqual(sc_query.model_cost_usd({"postStatus": status}, 0.11)[0], 0.11, status)
        for status in (400, 401, 403, 422, 429):
            self.assertEqual(sc_query.model_cost_usd({"postStatus": status}, 0.11)[0], 0.0, status)
        ok = {"stage": "planner", "attempts": 1, "succeeded": True}
        rec = {"postStatus": 200, "explain": {"counters": {"inputTokens": 1000000, "outputTokens": 0, "modelRetries": 0},
                                              "models": [ok]}}
        self.assertAlmostEqual(sc_query.model_cost_usd(rec, 0.11)[0], 0.10)

    def test_only_clean_model_calls_settle_at_the_counters(self):
        """experiment-query/2 (P15-WO-37a C1): audit tokens are not billed tokens (models-v4 Cost ledger)."""
        import sc_query
        ok = {"stage": "planner", "attempts": 1, "succeeded": True}
        base = {"counters": {"inputTokens": 1000, "outputTokens": 100, "modelRetries": 0}, "models": [ok]}
        for change, reason in (({"models": [ok, dict(ok, attempts=2)]}, "attempts"),
                               ({"models": [dict(ok, succeeded=False)]}, "did not succeed"),
                               ({"models": None}, "not recorded"),
                               ({"plannerFailure": "planner: x", "models": [dict(ok, stage="synthesis")]},
                                "planner failure without a planner record"),
                               ({"counters": {"inputTokens": 1000, "outputTokens": 100, "modelRetries": 1}}, "retries"),
                               ({"counters": {"inputTokens": 1000}}, "token counters missing")):
            ex = dict(base, **change)
            usd, basis = sc_query.model_cost_usd({"postStatus": 200, "explain": ex}, 0.11)
            self.assertEqual(usd, 0.11, reason)
            self.assertIn(reason, basis)
        usd, basis = sc_query.model_cost_usd({"postStatus": 200, "explain": base}, 0.11)
        self.assertAlmostEqual(usd, 1000 * 0.10 / 1e6 + 100 * 0.50 / 1e6)
        self.assertEqual(basis, "explain counters")
        self.assertEqual(sc_query.model_cost_usd({"postStatus": 429, "explain": {"models": None}}, 0.11)[0], 0.0)

    def test_a_rejected_plan_after_a_one_attempt_planner_call_settles_at_the_counters(self):
        """P15-WO-37b N1: plannerFailure is also set when the planner call succeeded and only the plan was
        rejected (rag QueryPlanner.build); a failed planner call shows as succeeded false."""
        import sc_query
        ex = {"counters": {"inputTokens": 1269, "outputTokens": 182, "modelRetries": 0},
              "models": [{"stage": "planner", "attempts": 1, "succeeded": True}],
              "plannerFailure": "planner: no allowlisted operation matches the question"}
        usd, basis = sc_query.model_cost_usd({"postStatus": 200, "explain": ex}, 0.11)
        self.assertEqual(basis, "explain counters")
        self.assertAlmostEqual(usd, 1269 * 0.10 / 1e6 + 182 * 0.50 / 1e6)
        ex["models"][0]["succeeded"] = False
        self.assertEqual(sc_query.model_cost_usd({"postStatus": 200, "explain": ex}, 0.11)[0], 0.11)


class ModelCallCostsTest(unittest.TestCase):
    """sc_summarize experiment-model-call-cost/2 (P15-WO-37b N2)."""

    def line(self, cost):
        import json as j
        return {"message": j.dumps({"event": "model_call", "modelId": "claude-haiku-5-5", "outcome": "OK",
                                    "estimatedCostUsd": cost, "priceTableVersion": "model-price-table/2"})}

    def test_no_line_while_workflows_ran_is_not_recorded_not_zero(self):
        import sc_summarize as S
        c = S.model_call_costs([], workflows=3)
        self.assertEqual((c["estimatedCostUsd"], c["missingRecords"]), ("not recorded", True))
        self.assertEqual(S.model_call_costs([], workflows=0)["estimatedCostUsd"], 0.0)
        self.assertIn("list-price estimate", c["basis"])

    def test_a_line_without_a_cost_makes_the_sum_a_lower_bound(self):
        import sc_summarize as S
        c = S.model_call_costs([self.line(0.002), self.line(None)], workflows=1)
        self.assertEqual((c["estimatedCostUsd"], c["isLowerBound"], c["recordsWithoutCost"]), (0.002, True, 1))
        self.assertIs(S.model_call_costs([self.line(0.002)], workflows=1)["isLowerBound"], False)


@unittest.skipUnless(os.path.isfile(EXTRACT), "the gitignored dataset cache is not present")
class QuerySetRuleTest(unittest.TestCase):
    def test_rebuild_is_byte_identical_and_absent_people_are_absent(self):
        out = os.path.join(tempfile.mkdtemp(prefix="sc-exp-qs-"), "q.json")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "retrieval", "build_queryset.py"),
                            "--extract", EXTRACT, "--out", out], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        committed = os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "queryset.json")
        self.assertEqual(hashlib.sha256(helpers.read_bytes(out)).hexdigest(),
                         hashlib.sha256(helpers.read_bytes(committed)).hexdigest())
        text = helpers.read_bytes(EXTRACT).decode("iso-8859-1")
        import html
        import re
        names = {html.unescape(a) for a in re.findall(r"<author[^>]*>(.*?)</author>", text)}
        for q in helpers.load_json(committed)["queries"]:
            if q.get("unsupportedType") == "absent-person":
                self.assertNotIn(q["subject"], names)
            if q["kind"] == "text-style":
                key = q["sourceKeys"][0]
                self.assertIn("dblp:" + key.replace(" ", "%20"), q["targetWorkIds"])
        os.remove(out)


if __name__ == "__main__":
    unittest.main()
