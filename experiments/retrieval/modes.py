#!/usr/bin/env python3
"""Experiment E: graph-only vs S3-Vectors-only vs fused retrieval on the frozen, labeled query set,
plus the raw capture Phase 16 needs offline (owner: experiment-engineer; rule
experiment-retrieval-modes/3). Run ONLY by scripts/run-experiment.sh.

The deployed API has NO retrieval-mode switch (docs/rest-api.md section 6). Human decision
2026-11-20: the ablation. Each question runs ONCE in the deployed fused workflow (with synthesis),
and three views of the SAME retrieved evidence are scored separately: graph-only (explain fusion
items of channel "graph"), vectors-only (channel "semantic", the S3 Vectors hits), fused (all, in
fused order). It is an ablation of one fused retrieval, not three independent runs.

What the evidence holds (settled by reading the code, review finding 5d):
  * graph items carry their text and, when about one work, its workId
    (modules/rag runtime/EvidenceFacts.scala:474-486: text = Some(text), textS3Uri = None);
  * semantic items are POINTERS: no text and no workId; sourceRecordId is the summary ID and
    textS3Uri the summary's semantic-context/ document (modules/rag runtime/EvidenceBuilder.scala:
    148-168: textS3Uri = Some(h.textRef));
  * GET /v1/evidence/{id} returns the same stored item, so it adds no text (modules/services
    app/ReadServices.scala:111-130 resolve: the item of the stored bundle, Contracts.write(i)).
So the source text of every semantic item is fetched from S3 itself (read-only s3api get-object of
its textS3Uri, under the read-only profile; bounded per question and in all; deduplicated). These
reads are not queries.

Relevance (review finding 5a): graph-style questions: a label name occurs in the item's text or in
its fetched source document; text-style questions: by WORK IDENTITY: the item's workId, or its
source document, names one of the question's targetWorkIds (StableIds.workId form); never a name.
Per text-style question, targetLoaded says whether a vector of its work exists in the served run
(read-only s3vectors list-vectors of the paper-abstract index, metadata workId and runId; review
finding 5b; "not recorded" when the listing is not readable).

Served-run check (review finding 5c): every explain record's versions.graphRunId must be B's Spark
run (--served-run-from: B's loader stage output). The first answered question with another run
stops E (label SERVED_RUN_MISMATCH); every record carries servedRunMatches.

Metrics (derived; recomputable from the raw files): Recall@5/10, precision@5/10, MRR, nDCG@5/10
(binary gain; ideal over the retrieved list), label recall; unsupported questions: abstained,
claims, claim statuses. Raw and frozen for Phase 16: queries.jsonl (answer, explain, evidence,
statuses), sources/ (the fetched source documents), retrieval-lists.jsonl.

Stops itself before the wall-clock bound (reserve) and on SIGTERM (sealed either way; finding 8).
Gold-set firewall: the query file is checked against the sha256 in the manifest; it was built by
experiments/retrieval/build_queryset.py from DBLP records only.
"""

import argparse
import hashlib
import json
import math
import os
import re
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "lib"))
sys.path.insert(0, os.path.join(HERE, "..", "pipeline"))

from sc_experiment import (Context, ExperimentError, QueryBudget, iso, log,  # noqa: E402
                           main_wrapper, sha256_file, write_counters, NOT_RECORDED)
from sc_tools import Api, Tools, head_sha, tf_output, REPO_ROOT  # noqa: E402
import sc_query  # noqa: E402

VERSION = "experiment-retrieval-modes/3"
MODES = (("graph-only", {"graph"}), ("vectors-only", {"semantic"}), ("fused", {"graph", "semantic"}))
KS = (5, 10)
PAPER_INDEX = "paper-abstract-v1"


def norm(name):
    s = unicodedata.normalize("NFKC", name or "").lower()
    s = re.sub(r"\s+\d{4}$", "", s.strip())
    return re.sub(r"\s+", " ", s)


def evidence_items(rec):
    """{evidenceId: item dict} of the evidence bundle (graphEvidence and semanticContext)."""
    ev = rec.get("evidence")
    out = {}
    if isinstance(ev, dict):
        for key in ("graphEvidence", "semanticContext"):
            for it in ev.get(key, []) or []:
                if isinstance(it, dict) and it.get("evidenceId"):
                    out[it["evidenceId"]] = dict(it, _list=key)
    return out


def items_by_channel(rec, sources=None):
    """[(evidenceId, channel, score, identityText)] in fused order: explain's fusion items, then any
    bundle item explain does not list. identityText = the item JSON plus its fetched source document."""
    sources = sources or {}
    ex = rec.get("explain")
    items = evidence_items(rec)
    order, channel = [], {}
    if isinstance(ex, dict):
        for i in ((ex.get("scoreComponents") or {}).get("items") or []):
            channel[i.get("evidenceId")] = (i.get("channel"), i.get("score"))
            order.append(i.get("evidenceId"))
    for eid, it in items.items():
        if eid not in channel:
            channel[eid] = ("graph" if it["_list"] == "graphEvidence" else "semantic", it.get("score"))
            order.append(eid)
    out = []
    for eid in order:
        it = items.get(eid, {})
        text = json.dumps({k: v for k, v in it.items() if k != "_list"}, ensure_ascii=False)
        uri = it.get("textS3Uri")
        if uri and uri in sources:
            text += "\n" + sources[uri]
        out.append((eid, channel[eid][0], channel[eid][1], text))
    return out


def retrieval_lists(rec, q, sources=None):
    """Per-source ranked lists with relevance per item (names for graph-style, work identity for
    text-style)."""
    labels = q.get("labels") or []
    work = q.get("targetWorkIds") or []
    want = [norm(l) for l in labels]
    out = {}
    for mode, keep in MODES:
        lst = []
        for eid, ch, sc, text in items_by_channel(rec, sources):
            if ch not in keep:
                continue
            if q.get("kind") == "text-style":
                hits = sorted(w for w in work if w in text)
                matched = list(labels) if hits else []
            else:
                low = norm(text)
                hits = []
                matched = sorted({l for l, k in zip(labels, want) if k and k in low})
            lst.append({"rank": len(lst) + 1, "evidenceId": eid, "channel": ch, "score": sc,
                        "relevant": bool(matched), "labelsMatched": matched, "workIdsMatched": hits})
        out[mode] = lst
    return out


def metrics(lst, labels):
    n = len(labels)
    rel = [x["relevant"] for x in lst]
    m = {"items": len(lst)}
    for k in KS:
        top = lst[:k]
        found = {l for x in top for l in x["labelsMatched"]}
        m["recall@%d" % k] = (len(found) / n) if n else NOT_RECORDED
        m["precision@%d" % k] = sum(1 for x in top if x["relevant"]) / k
        dcg = sum(1.0 / math.log2(i + 2) for i, r in enumerate(rel[:k]) if r)
        ideal = sum(1.0 / math.log2(i + 2) for i in range(min(k, max(sum(rel), 0))))
        m["ndcg@%d" % k] = (dcg / ideal) if ideal > 0 else 0.0
    first = next((i for i, r in enumerate(rel) if r), None)
    m["mrr"] = 1.0 / (first + 1) if first is not None else 0.0
    found_all = {l for x in lst for l in x["labelsMatched"]}
    m["recall"] = (len(found_all) / n) if n else NOT_RECORDED
    m["hit"] = bool(found_all)
    return m


def answer_behaviour(rec):
    ex = rec.get("explain") if isinstance(rec.get("explain"), dict) else {}
    ver = ex.get("verification") or {}
    claims = ver.get("claims") or []
    return {"postStatus": rec.get("postStatus"), "claims": rec.get("claims", NOT_RECORDED),
            "abstained": ver.get("abstained", NOT_RECORDED), "abstentionReason": ver.get("abstentionReason", NOT_RECORDED),
            "claimStatuses": sorted({c.get("status") for c in claims}) if claims else [],
            "verificationCounts": ver.get("counts", NOT_RECORDED)}


def served_run(rec):
    ex = rec.get("explain")
    return ((ex.get("versions") or {}).get("graphRunId") if isinstance(ex, dict) else None) or NOT_RECORDED


def parse_s3(uri, default_bucket):
    if uri.startswith("s3://"):
        b, _, k = uri[5:].partition("/")
        return b, k
    return default_bucket, uri.lstrip("/")


def expected_served_run(rel):
    import stage_run
    root = os.path.join(stage_run.previous_root(), rel)
    stage_run.verify_sums(root)
    with open(os.path.join(root, "stage-result.json"), "r", encoding="utf-8") as f:
        res = json.load(f)
    if res.get("stage") != "loader" or res.get("status") != "SUCCEEDED" or not (res.get("ids") or {}).get("sparkRunId"):
        raise ExperimentError("--served-run-from is not a SUCCEEDED loader stage with a Spark run ID", 3)
    return res["ids"]["sparkRunId"]


def loaded_work_ids(tools, tf, run_id):
    """Work IDs with a vector of run_id in the paper-abstract index, or None when not readable."""
    try:
        bucket = tf_output("vector_bucket_name")
        index = (tf_output("vector_index_names") or {}).get(PAPER_INDEX)
    except ExperimentError:
        return None
    if not bucket or not index:
        return None
    rc, doc = tools.aws_read("s3vectors", "list-vectors", ["--vector-bucket-name", bucket, "--index-name", index,
                                                           "--return-metadata"], raw_rel="aws/paper-abstract-vectors.json")
    if rc != 0 or not isinstance(doc, dict):
        return None
    return {(v.get("metadata") or {}).get("workId") for v in doc.get("vectors", []) or []
            if (v.get("metadata") or {}).get("runId") == run_id}


def parse(argv):
    p = argparse.ArgumentParser()
    p.add_argument("--queryset", required=True)
    p.add_argument("--queryset-sha256", required=True)
    p.add_argument("--graph-limit", type=int, required=True)
    p.add_argument("--vector-limit", type=int, required=True)
    p.add_argument("--max-path-depth", type=int, required=True)
    p.add_argument("--worst-case-usd-per-query", type=float, required=True)
    p.add_argument("--model-budget-usd", type=float, required=True)
    p.add_argument("--job-max-seconds", type=int, default=420)
    p.add_argument("--served-run-from", required=True, help="outputDir of B's loader stage")
    p.add_argument("--read-profile", required=True)
    p.add_argument("--max-source-fetches-per-query", type=int, default=20)
    p.add_argument("--max-source-fetches", type=int, default=400)
    return p.parse_args(argv)


def main():
    ctx = Context()
    a = parse(sys.argv[1:])
    qpath = os.path.join(REPO_ROOT, a.queryset)
    if sha256_file(qpath) != a.queryset_sha256:
        raise ExperimentError("the query set differs from the frozen sha256 in the manifest", 3)
    with open(qpath, "r", encoding="utf-8") as f:
        qs = json.load(f)
    queries = qs["queries"]
    if len(queries) > ctx.max_total_queries:
        raise ExperimentError("the query set has %d questions, more than maxTotalQueries %d" % (
            len(queries), ctx.max_total_queries), 2)
    if a.model_budget_usd > ctx.cost_bound_usd:
        raise ExperimentError("--model-budget-usd is above costBoundUsd", 2)
    expected = expected_served_run(a.served_run_from)
    tf = {"bucket_names": tf_output("bucket_names"), "cloudfront_url": tf_output("cloudfront_url")}
    api = Api(tf["cloudfront_url"], os.environ.get("SC_API_AUTH_HEADER_FILE", ""))
    ctx.record_start(sys.argv, {"version": VERSION, "headSha": head_sha(), "expectedServedRun": expected,
                                "queryset": {"path": a.queryset, "sha256": a.queryset_sha256, "queries": len(queries),
                                             "rule": qs.get("rule"), "firewall": qs.get("firewall")}})
    store = ctx.store
    tools = Tools(store, ctx.region, read_profile=a.read_profile)
    budget = QueryBudget(ctx.max_total_queries)
    raw = store.journal("queries.jsonl")
    lists_j = store.journal("retrieval-lists.jsonl")
    retrieval = {"graphLimit": a.graph_limit, "vectorLimit": a.vector_limit, "maxPathDepth": a.max_path_depth}
    spent, rows, stop, fetched, sources = 0.0, [], None, 0, {}
    loaded = None
    try:
        loaded = loaded_work_ids(tools, tf, expected)
        for i, q in enumerate(queries, 1):
            if ctx.seconds_left(reserve=a.job_max_seconds + 300) <= 0:
                stop = "wall-clock reserve"
                break
            if spent + a.worst_case_usd_per_query > a.model_budget_usd:
                stop = "model budget: the next query could pass --model-budget-usd"
                break
            if not budget.acquire():
                stop = "maxTotalQueries reached"
                break
            rec = sc_query.run_query(api, q, retrieval, "p15e-%s" % ctx.experiment_id[-8:],
                                     "p15e-%s-%02d" % (q["id"], i), job_max_seconds=a.job_max_seconds)
            usd, basis = sc_query.model_cost_usd(rec, a.worst_case_usd_per_query)
            spent += usd
            got = served_run(rec)
            rec.update({"modelCostUsd": usd, "modelCostBasis": basis, "kind": q["kind"], "servedRun": got,
                        "servedRunMatches": got == expected if got != NOT_RECORDED else NOT_RECORDED,
                        "expectedBehaviour": q.get("expectedBehaviour"), "labels": q["labels"]})
            # source documents of the semantic items (pointers only), bounded
            n_q = 0
            for it in evidence_items(rec).values():
                uri = it.get("textS3Uri")
                if not uri or uri in sources or n_q >= a.max_source_fetches_per_query or fetched >= a.max_source_fetches:
                    continue
                b, k = parse_s3(uri, tf["bucket_names"].get("rag"))
                rel = "sources/%s.json" % hashlib.sha256(uri.encode()).hexdigest()[:24]
                n_q += 1
                fetched += 1
                if tools.s3_get_object(b, k, rel) == 0:
                    with open(store.path(rel), "r", encoding="utf-8", errors="replace") as f:
                        txt = f.read()
                    try:  # decode JSON escapes (\uXXXX) so names and IDs match as written
                        txt = json.dumps(json.loads(txt), ensure_ascii=False)
                    except ValueError:
                        pass
                    sources[uri] = txt
                else:
                    sources[uri] = ""
            rec["sourcesFetched"] = n_q
            raw.append(rec)
            lists = retrieval_lists(rec, q, sources)
            lists_j.append({"id": q["id"], "kind": q["kind"], "lists": lists})
            row = {"id": q["id"], "kind": q["kind"], "answer": answer_behaviour(rec), "servedRun": got,
                   "stageLatencyMs": sc_query.stage_latencies(rec), "channelsRecorded": any(lists.values())}
            if q["kind"] == "text-style":
                row["targetLoaded"] = (bool(set(q.get("targetWorkIds") or []) & loaded) if loaded is not None
                                       else NOT_RECORDED)
            if q["kind"] != "unsupported":
                row["metrics"] = {mode: metrics(lists[mode], q["labels"]) for mode, _ in MODES}
            else:
                row["unsupportedType"] = q.get("unsupportedType")
            rows.append(row)
            log("%s status=%s served=%s" % (q["id"], rec.get("postStatus"), got))
            if got != NOT_RECORDED and got != expected:
                stop = "SERVED_RUN_MISMATCH: the API serves %s, not B's Spark run %s" % (got, expected)
                break
    finally:
        raw.close()
        lists_j.close()
        agg = {}
        for kind in ("graph-style", "text-style", "answerable"):
            sel = [r for r in rows if r["kind"] != "unsupported" and (kind == "answerable" or r["kind"] == kind)]
            agg[kind] = {}
            for mode, _ in MODES:
                vals = [r["metrics"][mode] for r in sel]
                agg[kind][mode] = {"queries": len(vals)}
                for key in ["recall", "mrr"] + ["%s@%d" % (m, k) for m in ("recall", "precision", "ndcg") for k in KS]:
                    xs = [v[key] for v in vals if isinstance(v[key], (int, float)) and not isinstance(v[key], bool)]
                    agg[kind][mode][key] = (sum(xs) / len(xs)) if xs else NOT_RECORDED
                agg[kind][mode]["hitRate"] = (sum(1 for v in vals if v["hit"]) / len(vals)) if vals else NOT_RECORDED
        uns = [r for r in rows if r["kind"] == "unsupported"]
        agg["unsupported"] = {"queries": len(uns),
                              "abstained": sum(1 for r in uns if r["answer"]["abstained"] is True),
                              "withClaims": sum(1 for r in uns if isinstance(r["answer"]["claims"], int) and r["answer"]["claims"] > 0),
                              "abstentionNotRecorded": sum(1 for r in uns if r["answer"]["abstained"] == NOT_RECORDED)}
        mismatch = [r["id"] for r in rows if r["servedRun"] not in (expected, NOT_RECORDED)]
        store.write_json("summary.json", {
            "schema": "experiment-e-summary-v3", "version": VERSION,
            "method": "ablation of one fused retrieval per question (no mode switch exists)",
            "label": "SERVED_RUN_MISMATCH" if mismatch else "served run is B's Spark run",
            "expectedServedRun": expected, "servedRunMismatches": mismatch,
            "targetLoadedKnown": loaded is not None, "sourcesFetched": fetched,
            "queriesRun": budget.issued, "stoppedBy": stop or "all queries run",
            "modelCostUsdEstimate": round(spent, 6), "perQuery": rows, "aggregate": agg,
            "phase16Capture": "queries.jsonl (raw: answer, explain, evidence); sources/ (fetched source documents); "
                              "retrieval-lists.jsonl (derived per-source lists)", "endedAt": iso()})
        write_counters(store, budget.issued, {"unit": "POST /v1/query", "modelCostUsdEstimate": round(spent, 6),
                                              "sourceReads": fetched})
        tools.close()
        store.seal()
    return 3 if mismatch else 0


if __name__ == "__main__":
    main_wrapper(main)
