#!/usr/bin/env python3
"""Group 2, graph correctness (D3) on the local 10k Spark output of P16-WO-P0, the Phase 15 Spark
run manifests, the existing Spark module tests and a seeded provenance-audit sample of 20 frozen
E-r2 evidence items (owner: experiment-engineer; rule p16-graph/1). Offline, read-only.

Definitions (written in the manifest before any run):
  * Referential integrity, per edge label of the loader CSV (AUTHORED Researcher->Work,
    COAUTHORED_WITH Researcher->Researcher, PUBLISHED_IN Work->Venue, HAS_TOPIC Work->Topic,
    AFFILIATED_WITH Researcher->Institution): edges whose :START_ID and :END_ID are both nodes of
    the expected labels / edges. Edge-support rows: rows whose edgeId is a COAUTHORED_WITH edge,
    whose workId is a Work node and whose researcherA/B are Researcher nodes / rows.
  * Duplicate rate: repeated :ID values / rows, per node and edge label; COAUTHORED_WITH also
    counts repeated unordered endpoint pairs within one window; Work also reports groups of
    distinct :IDs sharing (normalizedTitle, year) as an indicator of possible duplicates (not a rate
    of errors: different editions can share a title).
  * Orphan rate: nodes with no incident edge of their label's defining relation / nodes:
    Researcher without AUTHORED, Work without AUTHORED, Venue without PUBLISHED_IN, Topic without
    HAS_TOPIC, Institution without AFFILIATED_WITH.
  * Coauthor-edge support rate: COAUTHORED_WITH edges for which (a) edge-support rows exist,
    (b) the distinct support works equal jointPublicationCount, (c) both endpoints AUTHORED every
    support work, (d) every support work's year lies in the edge's window / edges. Each condition
    is also reported alone.
  * Phase 15 counters: invariantsChecked and invariantFailures of the A3-r5 and B3 Spark
    `_run-manifest.json` (frozen redacted copies) and the P0 run; P0 versus A3-r5 equality rows of
    the frozen P0 compare-phase15.json.
  * Known small-graph tests: every test(...) name in modules/spark/src/test/scala whose name
    matches a category keyword (degree, component, path, community, bridge, k-core); cited by
    file, line and name, not copied. Their pass/fail is the fresh-clone `sbt clean check` of WO-03.
  * Provenance audit: the 20 distinct evidence items of the answered E-r2 bundles with the smallest
    sha256("p16-provenance-sample/1|" + evidenceId); each traced to its local graph rows, its work
    IDs, the DBLP keys of those works and the pinned DBLP extract (record exists; the named
    researchers' display names, without a DBLP homonym suffix, are among the record's authors;
    the record year equals the Work year). The human audits the trace (column `humanVerdict`).
"""

import argparse
import hashlib
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402
import p16graph as G  # noqa: E402
import evidence_checks as EC  # noqa: E402

RULE = "p16-graph/1"
SAMPLE_RULE = "p16-provenance-sample/1"
SAMPLE_SIZE = 20
CATEGORIES = {
    "degree": r"degree|\bW_r\b|\bC_r\b|weighted|pair weights",
    "components": r"component",
    "paths": r"\bpath|distance|bfs|hop",
    "communities": r"communit|label propagation",
    "bridges": r"bridge|betweenness|participation|\bPC\b",
    "k-core": r"k-core|kcore|coreness",
}
TEST_RE = re.compile(r'\btest\(\s*"((?:[^"\\]|\\.)*)"', re.S)


def integrity(g):
    out = {}
    for label, (s_label, e_label) in G.EDGE_LABELS.items():
        rows = g.edges[label]
        ok = sum(1 for r in rows if r[":START_ID"] in g.nodes[s_label] and r[":END_ID"] in g.nodes[e_label])
        out[label] = L.proportion(ok, len(rows))
        out[label]["expected"] = "%s->%s" % (s_label, e_label)
    es = g.edge_support
    ok = sum(1 for s in es if s["edgeId"] in g.coedge and s["workId"] in g.nodes["Work"]
             and s["researcherA"] in g.nodes["Researcher"] and s["researcherB"] in g.nodes["Researcher"])
    out["edge-support"] = L.proportion(ok, len(es))
    return out


def duplicates(g):
    out = {}
    for label in G.NODE_LABELS:
        out[label] = L.proportion(g.node_dupes[label], len(g.node_rows[label]) + g.node_dupes[label])
    for label in G.EDGE_LABELS:
        out[label] = L.proportion(g.edge_dupes[label], len(g.edges[label]))
    pairs, dup = set(), 0
    for r in g.edges["COAUTHORED_WITH"]:
        k = (g.window_label(r),) + tuple(sorted((r[":START_ID"], r[":END_ID"])))
        if k in pairs:
            dup += 1
        pairs.add(k)
    out["COAUTHORED_WITH.endpointPairPerWindow"] = L.proportion(dup, len(g.edges["COAUTHORED_WITH"]))
    groups = {}
    for i, r in g.node_rows["Work"].items():
        groups.setdefault((r.get("normalizedTitle:String"), r.get("year:Int")), []).append(i)
    multi = sorted((k, v) for k, v in groups.items() if len(v) > 1 and k[0])
    out["Work.sameTitleAndYearGroups"] = {"groups": len(multi), "works": sum(len(v) for _, v in multi),
                                          "note": "indicator only: distinct IDs sharing normalizedTitle and year",
                                          "examples": [{"normalizedTitle": k[0], "year": k[1], "ids": sorted(v)} for k, v in multi[:20]]}
    return out


def orphans(g):
    has = {
        "Researcher": {r[":START_ID"] for r in g.edges["AUTHORED"]},
        "Work": {r[":END_ID"] for r in g.edges["AUTHORED"]},
        "Venue": {r[":END_ID"] for r in g.edges["PUBLISHED_IN"]},
        "Topic": {r[":END_ID"] for r in g.edges["HAS_TOPIC"]},
        "Institution": {r[":END_ID"] for r in g.edges["AFFILIATED_WITH"]},
    }
    rel = {"Researcher": "AUTHORED", "Work": "AUTHORED", "Venue": "PUBLISHED_IN", "Topic": "HAS_TOPIC",
           "Institution": "AFFILIATED_WITH"}
    out = {}
    for label in G.NODE_LABELS:
        ids = g.nodes[label]
        n = len(ids - has[label])
        out[label] = L.proportion(n, len(ids))
        out[label]["relation"] = rel[label]
    zero = sum(1 for r in g.node_rows["Work"].values() if r.get("authorCount:Int") in ("0", 0))
    out["Work"]["worksWithAuthorCount0"] = zero
    return out


def edge_support(g):
    n = len(g.edges["COAUTHORED_WITH"])
    a = b = c = d = alls = 0
    failing = []
    for r in g.edges["COAUTHORED_WITH"]:
        eid = r[":ID"]
        sup = g.support_by_edge.get(eid, [])
        works = sorted({s["workId"] for s in sup})
        lo, hi = int(r["windowStartYear:Int"]), int(r["windowEndYear:Int"])
        ca = bool(sup)
        try:
            cb = len(works) == int(r["jointPublicationCount:Long"])
        except ValueError:
            cb = False
        ends = {r[":START_ID"], r[":END_ID"]}
        cc = bool(works) and all(ends <= g.authors_of.get(w, set()) for w in works)
        yrs = [g.node_rows["Work"].get(w, {}).get("year:Int") for w in works]
        cd = bool(works) and all(y and lo <= int(y) <= hi for y in yrs)
        a, b, c, d = a + ca, b + cb, c + cc, d + cd
        if ca and cb and cc and cd:
            alls += 1
        elif len(failing) < 50:
            failing.append({"edgeId": eid, "supportRows": ca, "countMatches": cb, "bothAuthored": cc, "yearsInWindow": cd})
    return {"edges": n, "allConditions": L.proportion(alls, n), "supportRowsExist": L.proportion(a, n),
            "supportCountEqualsJointPublicationCount": L.proportion(b, n), "bothEndpointsAuthoredEverySupportWork": L.proportion(c, n),
            "supportWorkYearsInWindow": L.proportion(d, n), "firstFailingEdges": failing}


def run_manifest_counters(path):
    d = L.load_json(path)
    inv = d.get("invariantFailures")
    return {"runId": d.get("runId"), "invariantsChecked": d.get("invariantsChecked", L.NOT_RECORDED),
            "invariantFailures": inv if inv is not None else L.NOT_RECORDED,
            "invariantFailureCount": len(inv) if isinstance(inv, list) else L.NOT_RECORDED}


def spark_tests(root, rel_dir):
    base = L.resolve(root, rel_dir)
    out, files = [], {}
    for dp, _, fns in sorted(os.walk(base)):
        for fn in sorted(fns):
            if not fn.endswith(".scala"):
                continue
            p = os.path.join(dp, fn)
            rel = os.path.relpath(p, root)
            with open(p, "r", encoding="utf-8") as fh:
                src = fh.read()
            files[rel] = L.sha256_file(p)
            for mt in TEST_RE.finditer(src):
                name = mt.group(1)
                cats = sorted(c for c, pat in CATEGORIES.items() if re.search(pat, name, re.I))
                if cats:
                    out.append({"file": rel, "line": src.count("\n", 0, mt.start()) + 1, "name": name, "categories": cats})
    per = {c: sum(1 for t in out if c in t["categories"]) for c in CATEGORIES}
    return {"tests": out, "perCategory": per, "categoryPatterns": CATEGORIES, "filesRead": files,
            "passEvidence": "the fresh-clone `sbt clean check` log of WO-03 (spark module test report); not run by this script"}


def sample_items(recs):
    pool = {}
    for rec in recs:
        ex = rec.get("explain") if isinstance(rec.get("explain"), dict) else {}
        if (ex.get("verification") or {}).get("abstained") is not False:
            continue
        ev = rec.get("evidence")
        if not isinstance(ev, dict):
            continue
        for key in ("graphEvidence", "semanticContext"):
            for it in ev.get(key) or []:
                if it.get("evidenceId") and it["evidenceId"] not in pool:
                    pool[it["evidenceId"]] = (rec.get("queryRef"), it)
    order = sorted(pool, key=lambda e: hashlib.sha256((SAMPLE_RULE + "|" + e).encode()).hexdigest())
    return [(e, pool[e][0], pool[e][1]) for e in order[:SAMPLE_SIZE]], len(pool)


def people_of(item):
    f = EC.fact_of(item) or {}
    t = item.get("evidenceType")
    if t == "COAUTHOR_EDGE":
        return [f.get("researcherId"), f.get("coauthorId")]
    if t == "GRAPH_PATH":
        ids = []
        for h in f.get("hops") or []:
            ids += [h.get("fromId"), h.get("toId")]
        return sorted(set(i for i in ids if i))
    if t in ("METRIC_RECORD", "IDENTITY_RESOLUTION"):
        return [f.get("researcherId")]
    return []


def audit(sample, g, dblp_path):
    traces, keys = [], set()
    for eid, qid, it in sample:
        for (w, _, _) in EC.work_ids_of(it):
            k = g.dblp_key_of_work(w)
            if k:
                keys.add(k)
    dblp = G.load_dblp(dblp_path, keys)
    for eid, qid, it in sample:
        chk = EC.check_item(it, g)
        works = []
        for (w, people, win) in EC.work_ids_of(it):
            k = g.dblp_key_of_work(w)
            rec = dblp.get(k) if k else None
            row = g.node_rows["Work"].get(w)
            names = [G.strip_dblp_suffix(g.node_rows["Researcher"].get(p, {}).get("displayName:String")) for p in people if p]
            authors = [G.strip_dblp_suffix(a) for a in (rec["authors"] if rec else [])]
            works.append({"workId": w, "dblpKey": k, "dblpRecordFound": rec is not None,
                          "namesInDblpAuthors": (all(n in authors for n in names) if rec and names and all(names) else None),
                          "researcherDisplayNames": names,
                          "dblpYearEqualsWorkYear": (rec["year"] == int(row["year:Int"]) if rec and row and row.get("year:Int") else None)})
        people = [p for p in people_of(it) if p]
        traces.append({"evidenceId": eid, "queryRef": qid, "evidenceType": it.get("evidenceType"),
                       "sourceRecordId": it.get("sourceRecordId"), "provenanceInputPath": (it.get("provenance") or {}).get("inputPath"),
                       "graphCheck": chk, "researchers": [{"id": p, "inLocalGraph": p in g.nodes["Researcher"],
                                                            "displayName": g.node_rows["Researcher"].get(p, {}).get("displayName:String")} for p in people],
                       "works": works, "humanVerdict": ""})
    return traces


def compute(m, inp, root):
    g = G.Graph(inp, m["p0"]["sparkRunDir"])
    recs = L.load_jsonl(inp.path("e.queries"))
    sample, pool = sample_items(recs)
    res = {
        "rule": RULE,
        "group": "2-graph-correctness",
        "graphSource": {"p0Root": m["p0"]["root"], "sparkRunDir": m["p0"]["sparkRunDir"],
                        "note": "loader-ready text outputs (neptune CSV, jsonl) of the local 10k Spark run; Parquet not read"},
        "counts": {"nodes": {k: len(v) for k, v in g.nodes.items()}, "edges": {k: len(v) for k, v in g.edges.items()},
                   "edgeSupportRows": len(g.edge_support)},
        "referentialIntegrity": integrity(g),
        "duplicateRate": duplicates(g),
        "orphanRate": orphans(g),
        "coauthorEdgeSupport": edge_support(g),
        "phase15Counters": {
            "a3r5": run_manifest_counters(inp.path("a3r5.runManifest")),
            "b3": run_manifest_counters(inp.path("b3.runManifest")),
            "p0": run_manifest_counters(inp.p0_file(m["p0"]["sparkRunDir"] + "/_run-manifest.json")),
        },
        "p0VersusA3r5": {},
        "knownSmallGraphTests": spark_tests(root, m["groups"]["2-graph-correctness"]["sparkTestDir"]),
        "provenanceAudit": {"rule": SAMPLE_RULE, "poolSize": pool, "sampleSize": len(sample),
                            "items": audit(sample, g, inp.path("dblp.extract"))},
    }
    cmp_rows = L.load_json(inp.p0_file("spark/compare-phase15.json"))
    res["p0VersusA3r5"] = {"rows": len(cmp_rows), "equal": sum(1 for r in cmp_rows if r.get("result") == "EQUAL"),
                           "different": [r.get("item") for r in cmp_rows if r.get("result") != "EQUAL"]}
    return res, g


def main(argv):
    ap = L.common_args(argparse.ArgumentParser(description=__doc__.split("\n")[0]))
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    m = L.load_manifest(a.manifest)
    inp = L.Inputs(m, root)
    res, g = compute(m, inp, root)
    out = L.Output(a.out)
    out.json("graph-correctness.json", res)
    rows = []
    for t in res["provenanceAudit"]["items"]:
        rows.append([t["evidenceId"], t["queryRef"], t["evidenceType"], t["graphCheck"]["valid"],
                     ";".join("%s=%s" % (w["dblpKey"], w["namesInDblpAuthors"]) for w in t["works"]), ""])
    out.csv("provenance-audit-sheet.csv", ["evidenceId", "queryRef", "evidenceType", "graphCheckValid",
                                          "dblpKey=namesInAuthors", "humanVerdict"], rows)
    out.json("provenance.json", {"rule": RULE, "lib": L.LIB_VERSION, "inputs": inp.used, "graphFiles": g.files,
                                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__),
                                                           os.path.abspath(G.__file__), os.path.abspath(EC.__file__))})
    out.close()
    print("::ok:: graph correctness: %d researchers, %d coauthor edges, %d audit items; %s" % (
        res["counts"]["nodes"]["Researcher"], res["counts"]["edges"]["COAUTHORED_WITH"],
        res["provenanceAudit"]["sampleSize"], a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
