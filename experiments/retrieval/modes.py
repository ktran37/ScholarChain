#!/usr/bin/env python3
"""Experiment E: graph-only vs S3-Vectors-only vs fused retrieval on the frozen, labeled query set,
plus the raw capture Phase 16 needs offline (owner: experiment-engineer; rule
experiment-retrieval-modes/5). Run ONLY by scripts/run-experiment.sh.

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

Served-run check (review finding 5c): every explain record's versions.graphRunId must be the Spark
run of the loader stage named by --served-run-from (B's in the original manifest; A's attempt-5
resume pass in p15-e-retrieval-modes-r1). The first answered question with another run stops E
(label SERVED_RUN_MISMATCH); every record carries servedRunMatches.

Vector subset (/4, P15-WO-37): a capped load holds a deterministic SUBSET of the run's semantic
summaries (storage vector-cap-v1: the first n candidates in manifest order). With
--vector-cap-from (the loader pass that wrote the vectors) E records the cap, the vectors put, the
vectors withheld by the cap and the loaded share (summary.json "vectorSubset"), lists every
configured vector index read-only (served-run vectors per index), reports text-style metrics apart
for questions whose target work has a vector (targetLoaded true) and for those without, and states
the limitation in summary.json "limitations": vectors-only and fused scores measure retrieval over
the loaded subset, not over all summaries. Rows carry the question form (coauthors, connection,
title) and the controls (the smoke-test questions) are aggregated apart as well.

/5 (P15-WO-37a): the cost gate settles a query at the worst case unless every model call succeeded in
one attempt (sc_query experiment-query/2; audit tokens are not billed tokens, prompts/models/
models-v4.md "Cost ledger"), and after the run the model_call log lines of the API log group are
added up (summary.json modelCostUsdFromCallLog, a list-price estimate from the call log, next to the counter estimate).
--vector-cap-from must name a pass of the SAME Spark run as --served-run-from (its
stage-result.json ids.sparkRunId), and the served-run vectors listed over every index are compared
with the vectors put (vectorSubset.listedMatchesPut); a share that is not recorded is reported, not
formatted.
P15-WO-37b: the call-log figure follows sc_summarize experiment-model-call-cost/2 (a list-price
estimate; "not recorded" when workflows ran but no line was found; flagged a lower bound when a line
has no cost), read after --log-settle-seconds (default 60), with the re-collection note.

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
                           main_wrapper, sha256_file, sleep, write_counters, NOT_RECORDED)
from sc_tools import Api, Tools, head_sha, tf_output, REPO_ROOT  # noqa: E402
import sc_query  # noqa: E402

VERSION = "experiment-retrieval-modes/5"  # 4: vector subset, forms, controls (P15-WO-37); 5: P15-WO-37a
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


def served_vectors(tools, run_id):
    """({index: served-run vector count or "not recorded"}, paper-abstract work IDs or None): one
    read-only list-vectors per configured index (raw kept); None/"not recorded" when unreadable."""
    try:
        bucket = tf_output("vector_bucket_name")
        names = tf_output("vector_index_names") or {}
    except ExperimentError:
        return {}, None
    if not bucket or not isinstance(names, dict):
        return {}, None
    counts, works = {}, None
    for key in sorted(names):
        rc, doc = tools.aws_read("s3vectors", "list-vectors", ["--vector-bucket-name", bucket, "--index-name", names[key],
                                                               "--return-metadata"],
                                 raw_rel="aws/%s-vectors.json" % (key.replace("-v1", "") if key == PAPER_INDEX else key))
        if rc != 0 or not isinstance(doc, dict):
            counts[key] = NOT_RECORDED
            continue
        mine = [v for v in doc.get("vectors", []) or [] if (v.get("metadata") or {}).get("runId") == run_id]
        counts[key] = len(mine)
        if key == PAPER_INDEX:
            works = {(v.get("metadata") or {}).get("workId") for v in mine}
    return counts, works


def loaded_work_ids(tools, tf, run_id):
    """Work IDs with a vector of run_id in the paper-abstract index, or None when not readable."""
    return served_vectors(tools, run_id)[1]


def vector_subset(rel, expected_run=None):
    """The cap counters of the loader pass that wrote the vectors (--vector-cap-from), verified
    against its SHA256SUMS: {cap, vectorsPut, withheldByCap, summaryCandidates, loadedShare, source}.
    The pass must belong to expected_run (its stage-result.json ids.sparkRunId)."""
    import stage_run
    root = os.path.join(stage_run.previous_root(), rel)
    stage_run.verify_sums(root)
    if expected_run is not None:
        try:
            with open(os.path.join(root, "stage-result.json"), "r", encoding="utf-8") as f:
                run = ((json.load(f) or {}).get("ids") or {}).get("sparkRunId")
        except (OSError, ValueError):
            run = None
        if run != expected_run:
            raise ExperimentError("--vector-cap-from belongs to Spark run %s, not the served run %s" % (run, expected_run), 3)
    with open(os.path.join(root, "collected-summary.json"), "r", encoding="utf-8") as f:
        ld = (json.load(f) or {}).get("loader") or {}
    cap, withheld = ld.get("vectorCap"), ld.get("vectorsWithheldByCap")
    put = (ld.get("counters") or {}).get("portVectorsPut")
    if not all(isinstance(v, int) and not isinstance(v, bool) for v in (cap, withheld, put)) or not ld.get("passWroteVectors"):
        raise ExperimentError("--vector-cap-from is not the loader pass that wrote the vectors (no cap counters)", 3)
    total = put + withheld
    return {"cap": cap, "vectorsPut": put, "withheldByCap": withheld, "summaryCandidates": total,
            "loadedShare": (put / total) if total else NOT_RECORDED, "source": rel, "sparkRunId": expected_run,
            "rule": "storage vector-cap-v1: the first n vector candidates in manifest order (deterministic subset)"}


API_LOG_GROUP = "/scholarchain-course/services"


def collect_call_log(tools, start, end, workflows=None):
    """The model_call lines of the API log group over [start - 5 min, end + 5 min] (read-only, raw
    kept), summed by sc_summarize.model_call_costs."""
    import datetime
    import sc_summarize as S

    def ms(ts, m):
        t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=datetime.timezone.utc)
        return str(int((t + datetime.timedelta(minutes=m)).timestamp() * 1000))
    rc, doc = tools.aws_read("logs", "filter-log-events", ["--log-group-name", API_LOG_GROUP, "--start-time", ms(start, -5),
                                                           "--end-time", ms(end, 5), "--filter-pattern", '"model_call"'],
                             raw_rel="aws/api-log-model_call.json")
    return S.model_call_costs((doc or {}).get("events", []), workflows=workflows) if rc == 0 else NOT_RECORDED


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
    p.add_argument("--served-run-from", required=True, help="outputDir of the SUCCEEDED loader stage whose Spark run is served")
    p.add_argument("--vector-cap-from", default=None,
                   help="outputDir of the loader pass that wrote the vectors (records the capped subset)")
    p.add_argument("--read-profile", required=True)
    p.add_argument("--max-source-fetches-per-query", type=int, default=20)
    p.add_argument("--max-source-fetches", type=int, default=400)
    p.add_argument("--log-settle-seconds", type=int, default=60,
                   help="wait after the last query before reading the model_call lines (ingestion delay)")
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
    subset = vector_subset(a.vector_cap_from, expected) if a.vector_cap_from else NOT_RECORDED
    tf = {"bucket_names": tf_output("bucket_names"), "cloudfront_url": tf_output("cloudfront_url")}
    api = Api(tf["cloudfront_url"], os.environ.get("SC_API_AUTH_HEADER_FILE", ""))
    ctx.record_start(sys.argv, {"version": VERSION, "headSha": head_sha(), "expectedServedRun": expected,
                                "vectorSubset": subset,
                                "queryset": {"path": a.queryset, "sha256": a.queryset_sha256, "queries": len(queries),
                                             "rule": qs.get("rule"), "firewall": qs.get("firewall")}})
    store = ctx.store
    tools = Tools(store, ctx.region, read_profile=a.read_profile)
    budget = QueryBudget(ctx.max_total_queries)
    raw = store.journal("queries.jsonl")
    lists_j = store.journal("retrieval-lists.jsonl")
    retrieval = {"graphLimit": a.graph_limit, "vectorLimit": a.vector_limit, "maxPathDepth": a.max_path_depth}
    spent, rows, stop, fetched, sources = 0.0, [], None, 0, {}
    loaded, by_index = None, {}
    try:
        by_index, loaded = served_vectors(tools, expected)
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
            row = {"id": q["id"], "kind": q["kind"], "form": q.get("form", NOT_RECORDED), "control": bool(q.get("control")),
                   "answer": answer_behaviour(rec), "servedRun": got, "modelCostUsd": usd, "modelCostBasis": basis,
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
                stop = "SERVED_RUN_MISMATCH: the API serves %s, not the expected Spark run %s" % (got, expected)
                break
    finally:
        raw.close()
        lists_j.close()
        agg, answered = {}, {}
        groups = [("graph-style", lambda r: r["kind"] == "graph-style"), ("text-style", lambda r: r["kind"] == "text-style"),
                  ("answerable", lambda r: True)]
        forms = sorted({r["form"] for r in rows if r["kind"] != "unsupported" and r["form"] != NOT_RECORDED})
        groups += [("form:%s" % f, (lambda f: lambda r: r["form"] == f)(f)) for f in forms]
        if any(r["control"] for r in rows):
            groups += [("controls", lambda r: r["control"]), ("non-controls", lambda r: not r["control"])]
        if any(r["kind"] == "text-style" for r in rows):
            groups += [("text-style:targetLoaded", lambda r: r["kind"] == "text-style" and r.get("targetLoaded") is True),
                       ("text-style:targetNotLoaded", lambda r: r["kind"] == "text-style" and r.get("targetLoaded") is False)]
        for kind, keep in groups:
            sel = [r for r in rows if r["kind"] != "unsupported" and keep(r)]
            agg[kind] = {}
            for mode, _ in MODES:
                vals = [r["metrics"][mode] for r in sel]
                agg[kind][mode] = {"queries": len(vals)}
                for key in ["recall", "mrr"] + ["%s@%d" % (m, k) for m in ("recall", "precision", "ndcg") for k in KS]:
                    xs = [v[key] for v in vals if isinstance(v[key], (int, float)) and not isinstance(v[key], bool)]
                    agg[kind][mode][key] = (sum(xs) / len(xs)) if xs else NOT_RECORDED
                agg[kind][mode]["hitRate"] = (sum(1 for v in vals if v["hit"]) / len(vals)) if vals else NOT_RECORDED
            answered[kind] = {"queries": len(sel), "answered": sum(1 for r in sel if r["answer"]["abstained"] is False),
                              "abstained": sum(1 for r in sel if r["answer"]["abstained"] is True)}
        uns = [r for r in rows if r["kind"] == "unsupported"]
        agg["unsupported"] = {"queries": len(uns),
                              "abstained": sum(1 for r in uns if r["answer"]["abstained"] is True),
                              "withClaims": sum(1 for r in uns if isinstance(r["answer"]["claims"], int) and r["answer"]["claims"] > 0),
                              "abstentionNotRecorded": sum(1 for r in uns if r["answer"]["abstained"] == NOT_RECORDED)}
        mismatch = [r["id"] for r in rows if r["servedRun"] not in (expected, NOT_RECORDED)]
        limits = ["ablation of ONE fused retrieval per question: graph-only and vectors-only are views of the fused "
                  "evidence, not independent runs"]
        if isinstance(subset, dict):
            share = subset.get("loadedShare")
            share_text = ("%.2f%%" % (100.0 * share)) if isinstance(share, (int, float)) else "share not recorded"
            listed = [v for v in by_index.values()]
            total = sum(listed) if listed and all(isinstance(v, int) for v in listed) else NOT_RECORDED
            subset["servedRunVectorsListed"] = total
            subset["listedMatchesPut"] = (total == subset["vectorsPut"]) if isinstance(total, int) else NOT_RECORDED
            subset["paperAbstractVectorsListed"] = by_index.get(PAPER_INDEX, NOT_RECORDED)
            limits.append("vectors-only and fused scores measure retrieval over a capped SUBSET of the run's semantic "
                          "summaries: %d of %d vectors loaded (%s), %d withheld by the cap (%s); a relevant summary "
                          "that was withheld cannot be retrieved, so the vector channel is understated against a full "
                          "load; text-style scores are also reported apart by targetLoaded"
                          % (subset["vectorsPut"], subset["summaryCandidates"], share_text,
                             subset["withheldByCap"], subset["rule"]))
            if subset["listedMatchesPut"] is False:
                limits.append("the served-run vectors listed over every index (%d) differ from the vectors put (%d)"
                              % (total, subset["vectorsPut"]))
        calllog = NOT_RECORDED
        ended = iso()
        sleep(a.log_settle_seconds)
        try:
            calllog = collect_call_log(tools, ctx.started_at, ended,
                                       workflows=sum(1 for r in rows if r["answer"]["postStatus"] in (200, 202)))
        except ExperimentError as e:
            calllog = {"collectorError": str(e)}
        if isinstance(calllog, dict):
            calllog["logSettleSeconds"] = a.log_settle_seconds
            calllog["logCollectionNote"] = "log lines ingested after the settle delay are not in the collection; re-collect read-only with aws logs filter-log-events --log-group-name /scholarchain-course/services --filter-pattern \"model_call\" over the recorded window"
        store.write_json("summary.json", {
            "schema": "experiment-e-summary-v3", "version": VERSION,
            "method": "ablation of one fused retrieval per question (no mode switch exists)",
            "label": "SERVED_RUN_MISMATCH" if mismatch else "served run is the expected Spark run",
            "expectedServedRun": expected, "servedRunFrom": a.served_run_from, "servedRunMismatches": mismatch,
            "vectorSubset": subset, "servedRunVectorsByIndex": by_index, "limitations": limits,
            "targetLoadedKnown": loaded is not None, "sourcesFetched": fetched,
            "queriesRun": budget.issued, "stoppedBy": stop or "all queries run",
            "modelCostUsdEstimate": round(spent, 6),
            "modelCostBasis": "explain counters only for queries whose model calls all succeeded in one attempt, "
                              "else the worst case (experiment-query/2); a counter estimate, not billed tokens",
            "modelCostUsdFromCallLog": (calllog.get("estimatedCostUsd", NOT_RECORDED) if isinstance(calllog, dict)
                                        else NOT_RECORDED),
            "modelCallCosts": calllog,
            "queriesSettledAtWorstCase": sum(1 for r in rows if str(r.get("modelCostBasis", "")).startswith("worst case")),
            "perQuery": rows, "aggregate": agg, "answeredByGroup": answered,
            "phase16Capture": "queries.jsonl (raw: answer, explain, evidence); sources/ (fetched source documents); "
                              "retrieval-lists.jsonl (derived per-source lists)", "endedAt": iso()})
        write_counters(store, budget.issued, {"unit": "POST /v1/query", "modelCostUsdEstimate": round(spent, 6),
                                              "sourceReads": fetched})
        tools.close()
        store.seal()
    return 3 if mismatch else 0


if __name__ == "__main__":
    main_wrapper(main)
