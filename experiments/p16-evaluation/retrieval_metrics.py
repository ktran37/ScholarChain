#!/usr/bin/env python3
"""Group 3, retrieval (D4): Recall@K, precision@K and MRR per retrieval mode from the frozen
Phase 15 E-r2 ranked lists, with bootstrap intervals over queries (owner: experiment-engineer;
rule p16-retrieval/2). Offline; reads only the files the manifest pins.

Units and denominators (written in the manifest before any run):
  * Scored queries: the queries of the frozen query set whose `labels` list is non-empty
    (graph-style and text-style; 34 of 42 in experiment-queryset/5). The 8 unsupported questions
    have no labels and are scored in group 4 (abstention), not here.
  * A query with an EMPTY list for a mode is scored, with recall 0, precision 0 and RR 0.
  * Recall@K (label recall, as experiment-retrieval-modes/5): |union of labelsMatched over the
    top K items| / |labels|.
  * Precision@K: relevant items in the top K / K (K is the denominator even when fewer than K
    items were retrieved).
  * RR: 1 / rank of the first relevant item, 0 when none; MRR is the mean over scored queries.
  * Binary nDCG@K (a LABELLED EXTRA, not the README's graded nDCG): DCG = sum over the top K of
    rel_i / log2(i + 1); IDCG over min(K, relevant items in the retrieved list); 0 when IDCG = 0.
  * Graded nDCG: not applicable (the labels are binary; no graded label exists).
  * Relevance is the frozen per-item `relevant` flag of retrieval-lists.jsonl (rule
    experiment-retrieval-modes/5). A consistency check re-derives each flag from queries.jsonl,
    the fetched sources and the query-set labels with the same rule and reports disagreements;
    the frozen flag is what is scored.
  * Strata (p16-retrieval/2, review B finding 2): the connection questions' labels are the two
    subjects named in the question and relevance is a substring match, so they are near-true by
    construction. They are reported apart ("the subjects' evidence was retrieved") and kept out of
    the headline strata: headline-all (labelled questions without the connection form),
    graph-style-coauthors, coauthors-without-controls, text-style; plus connection; and the pooled
    figures with them, labelled POOLED.
  * Intervals: p16-bootstrap/1 over scored queries (seed and resamples from the manifest).
"""

import argparse
import json
import math
import os
import re
import sys
import unicodedata

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-retrieval/2"
HEADLINE = "labelled questions without the connection form (the headline)"
CONNECTION = ("connection questions (p01-p08 and the control c02): their labels are the two subjects named in the question "
              "(experiments/retrieval/build_queryset.py), so a hit means the subjects' evidence was retrieved, not that a "
              "connection was found; near-true by construction and kept out of the headline")
MODES = ("graph-only", "vectors-only", "fused")
MODE_CHANNELS = {"graph-only": {"graph"}, "vectors-only": {"semantic"}, "fused": {"graph", "semantic"}}
KS = (1, 3, 5, 10)


def norm(name):
    """experiment-retrieval-modes/5 norm()."""
    s = unicodedata.normalize("NFKC", name or "").lower()
    s = re.sub(r"\s+\d{4}$", "", s.strip())
    return re.sub(r"\s+", " ", s)


def per_query(lst, labels, k_values=KS):
    n = len(labels)
    rel = [bool(x.get("relevant")) for x in lst]
    m = {"items": len(lst), "relevantItems": sum(rel)}
    for k in k_values:
        top = lst[:k]
        found = set()
        for x in top:
            found.update(x.get("labelsMatched") or [])
        m["recall@%d" % k] = len(found & set(labels)) / float(n)
        m["precision@%d" % k] = sum(1 for x in top if x.get("relevant")) / float(k)
        dcg = sum(1.0 / math.log2(i + 2) for i, r in enumerate(rel[:k]) if r)
        ideal = sum(1.0 / math.log2(i + 2) for i in range(min(k, sum(rel))))
        m["binaryNdcg@%d" % k] = (dcg / ideal) if ideal > 0 else 0.0
    first = next((i for i, r in enumerate(rel) if r), None)
    m["rr"] = 1.0 / (first + 1) if first is not None else 0.0
    found_all = set()
    for x in lst:
        found_all.update(x.get("labelsMatched") or [])
    m["recallAll"] = len(found_all & set(labels)) / float(n)
    return m


def metric_names():
    out = ["rr", "recallAll"]
    for k in KS:
        out += ["recall@%d" % k, "precision@%d" % k, "binaryNdcg@%d" % k]
    return out


def evidence_text_index(rec, sources):
    """{evidenceId: (channel, identityText)} as experiment-retrieval-modes/5 items_by_channel()."""
    ev = rec.get("evidence")
    items = {}
    if isinstance(ev, dict):
        for key in ("graphEvidence", "semanticContext"):
            for it in ev.get(key) or []:
                if isinstance(it, dict) and it.get("evidenceId"):
                    items[it["evidenceId"]] = (key, it)
    ex = rec.get("explain") if isinstance(rec.get("explain"), dict) else {}
    chan = {}
    for i in ((ex.get("scoreComponents") or {}).get("items") or []):
        chan[i.get("evidenceId")] = i.get("channel")
    out = {}
    for eid, (key, it) in items.items():
        c = chan.get(eid) or ("graph" if key == "graphEvidence" else "semantic")
        text = json.dumps({k: v for k, v in it.items()}, ensure_ascii=False)
        uri = it.get("textS3Uri")
        if uri and source_stem(uri) in sources:
            text += "\n" + sources[source_stem(uri)]
        out[eid] = (c, text)
    return out


def recompute_relevance(lst_rec, q, rec, sources):
    """Re-derive each frozen item's relevance; returns [(mode, rank, frozen, recomputed)] disagreements
    and the number of items checked."""
    labels = q.get("labels") or []
    want = [norm(x) for x in labels]
    work = q.get("targetWorkIds") or []
    idx = evidence_text_index(rec, sources) if rec else {}
    bad, checked = [], 0
    for mode in MODES:
        for it in lst_rec["lists"].get(mode) or []:
            checked += 1
            got = idx.get(it.get("evidenceId"))
            if got is None:
                bad.append({"mode": mode, "rank": it.get("rank"), "evidenceId": it.get("evidenceId"),
                            "reason": "evidence item not found in queries.jsonl"})
                continue
            text = got[1]
            if q.get("kind") == "text-style":
                matched = bool([w for w in work if w in text])
            else:
                low = norm(text)
                matched = bool([l for l, k in zip(labels, want) if k and k in low])
            if matched != bool(it.get("relevant")):
                bad.append({"mode": mode, "rank": it.get("rank"), "evidenceId": it.get("evidenceId"),
                            "frozen": bool(it.get("relevant")), "recomputed": matched})
    return bad, checked


def source_stem(uri):
    """experiment-retrieval-modes/5 file name of a fetched source: sha256(uri)[:24]."""
    import hashlib
    return hashlib.sha256(uri.encode()).hexdigest()[:24]


def load_sources(src_paths):
    """{file stem: text}; the text is re-serialised as modes.py did (json.dumps, ensure_ascii False)."""
    out = {}
    for p in src_paths:
        with open(p, "r", encoding="utf-8", errors="replace") as fh:
            txt = fh.read()
        try:
            txt = json.dumps(json.loads(txt), ensure_ascii=False)
        except ValueError:
            pass
        out[os.path.splitext(os.path.basename(p))[0]] = txt
    return out


def compute(m, inp):
    stats = m["statistics"]["bootstrap"]
    qs = L.load_json(inp.path("e.querySet"))
    lists = L.load_jsonl(inp.path("e.retrievalLists"))
    recs = L.load_jsonl(inp.path("e.queries"))
    src_names = sorted(k for k in m["inputs"] if k.startswith("e.source."))
    sources = load_sources([inp.path(k) for k in src_names])
    qmap = {q["id"]: q for q in qs["queries"]}
    rmap = {r.get("queryRef"): r for r in recs}
    if qs.get("rule") != m["benchmark"]["eQuerySet"]["rule"]:
        raise L.SuiteError("query set rule %s is not the manifest's %s" % (qs.get("rule"), m["benchmark"]["eQuerySet"]["rule"]))
    ids_lists = [r["id"] for r in lists]
    if sorted(ids_lists) != sorted(qmap) or len(set(ids_lists)) != len(ids_lists):
        raise L.SuiteError("retrieval lists and query set name different questions")
    scored, unscored, consistency = [], [], []
    for r in lists:
        q = qmap[r["id"]]
        labels = q.get("labels") or []
        bad, checked = recompute_relevance(r, q, rmap.get(r["id"]), sources)
        consistency.append({"id": r["id"], "itemsChecked": checked, "disagreements": bad})
        if not labels:
            unscored.append({"id": r["id"], "kind": q.get("kind"), "reason": "no labels (unsupported by design)"})
            continue
        row = {"id": r["id"], "kind": q.get("kind"), "form": q.get("form"), "control": bool(q.get("control")),
               "labels": len(labels), "modes": {}}
        for mode in MODES:
            row["modes"][mode] = per_query(r["lists"].get(mode) or [], labels)
        scored.append(row)
    conn = lambda x: x.get("form") == "connection"  # noqa: E731
    strata = {
        "headline-all": (lambda x: not conn(x), HEADLINE),
        "graph-style-coauthors": (lambda x: x["kind"] == "graph-style" and not conn(x), "graph-style coauthors questions (headline)"),
        "coauthors-without-controls": (lambda x: x["kind"] == "graph-style" and not conn(x) and not x["control"],
                                       "graph-style coauthors questions without the smoke-test control"),
        "text-style": (lambda x: x["kind"] == "text-style", "text-style (title) questions"),
        "connection": (conn, CONNECTION),
        "pooled-all-including-connection": (lambda x: True, "POOLED, including the connection questions (near-true by construction; not a headline figure)"),
        "pooled-graph-style-including-connection": (lambda x: x["kind"] == "graph-style",
                                                    "POOLED graph-style, including the connection questions (near-true by construction; not a headline figure)"),
    }
    table = {}
    for sname, (pred, label) in strata.items():
        units = [x for x in scored if pred(x)]
        table[sname] = {"queries": len(units), "label": label, "modes": {}}
        for mode in MODES:
            cell = {}
            for metric in metric_names():
                stat = (lambda us, mo=mode, me=metric: L.mean([u["modes"][mo][me] for u in us]))
                b = L.bootstrap(units, stat, stats["seed"], stats["resamples"], stats["confidence"])
                cell[metric] = {"mean": L.r6(b["estimate"]), "bootstrap95": {"lower": L.r6(b["lower"]),
                                "upper": L.r6(b["upper"])}, "n": b["n"]}
            cell["queriesWithEmptyList"] = sum(1 for u in units if u["modes"][mode]["items"] == 0)
            table[sname]["modes"][mode] = cell
    disagreements = sum(len(c["disagreements"]) for c in consistency)
    result = {
        "rule": RULE,
        "group": "3-retrieval",
        "queriesInSet": len(qmap),
        "scoredQueries": len(scored),
        "unscoredQueries": unscored,
        "metrics": table,
        "gradedNdcg": {"value": L.NOT_APPLICABLE, "reason": "the E labels are binary relevance (a label name or target work ID matched); no graded relevance label exists"},
        "binaryNdcgNote": "binaryNdcg@K is a LABELLED EXTRA with binary gain and the ideal ranking over the retrieved list; it is not the README's graded nDCG",
        "openSearchComparison": {"value": L.MISSING, "reason": "OpenSearch was not built (optional in the README); no comparison exists"},
        "connectionNote": CONNECTION,
        "ablationNote": "the three modes are views of ONE fused retrieval per question (experiment-retrieval-modes/5 ablation), not three independent retrieval runs",
        "relevanceConsistency": {"itemsChecked": sum(c["itemsChecked"] for c in consistency),
                                 "disagreements": disagreements, "perQuery": consistency,
                                 "rule": "relevance re-derived from queries.jsonl evidence, the fetched sources and the query-set labels by the experiment-retrieval-modes/5 rule; the frozen flag is scored"},
        "perQuery": scored,
        "recordedByPhase15": L.load_json(inp.path("e.summary")).get("metrics", L.NOT_RECORDED),
    }
    return result


def main(argv):
    ap = L.common_args(argparse.ArgumentParser(description=__doc__.split("\n")[0]))
    a = ap.parse_args(argv)
    m = L.load_manifest(a.manifest)
    inp = L.Inputs(m, os.path.abspath(a.root))
    result = compute(m, inp)
    out = L.Output(a.out)
    out.json("retrieval-metrics.json", result)
    rows = []
    for sname, s in sorted(result["metrics"].items()):
        for mode in MODES:
            c = s["modes"][mode]
            for metric in metric_names():
                v = c[metric]
                rows.append([sname, mode, metric, s["queries"], v["mean"], v["bootstrap95"]["lower"], v["bootstrap95"]["upper"]])
    out.csv("retrieval-metrics.csv", ["stratum", "mode", "metric", "queries", "mean", "bootstrap95Lower", "bootstrap95Upper"], rows)
    out.json("provenance.json", {"rule": RULE, "lib": L.LIB_VERSION, "inputs": inp.used,
                                 "statistics": m["statistics"],
                                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__))})
    out.close()
    print("::ok:: retrieval metrics: %d scored queries, %d relevance disagreements; %s" % (
        result["scoredQueries"], result["relevanceConsistency"]["disagreements"], a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
