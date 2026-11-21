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
        rec = {"postStatus": 200, "explain": {"counters": {"inputTokens": 1000000, "outputTokens": 0}}}
        self.assertAlmostEqual(sc_query.model_cost_usd(rec, 0.11)[0], 0.10)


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
