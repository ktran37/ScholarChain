#!/usr/bin/env python3
"""Group 4, answer quality (D5): mechanical checks of the 42 frozen Phase 15 E-r2 answers
(owner: experiment-engineer; rule p16-answer-quality/2). No LLM judge, no network.

Definitions (written in the manifest before any run):
  * Answered question: explain.verification.abstained is false. Abstained: true.
  * Claim support rate (returned): returned answer claims with verificationStatus VERIFIED /
    returned answer claims. (verifier): explain.verification.claims with status VERIFIED / all
    verifier claims (abstained answers included; their claims are not returned). Wilson 95 %
    intervals; claims cluster within questions, so the intervals are optimistic.
  * Contradiction rate: verifier claims with status CONFLICTING / verifier claims.
  * Coauthor-edge validity: COAUTHOR_EDGE items cited by VERIFIED returned claims, valid by
    p16-evidence-check/2 against the local 10k graph / such items with a verdict (items whose
    endpoints are not in the local graph are counted apart as notInLocalGraph). Also over every
    COAUTHOR_EDGE item of the answered bundles.
  * Graph-path validity: the same for GRAPH_PATH items.
  * Supporting-publication validity: distinct (question, work, people) triples cited by the edge,
    path and metric items of VERIFIED claims where the work is a local Work node and every named
    researcher AUTHORED it / all such triples.
  * Identifier accuracy: identifiers in VERIFIED returned claim texts (rule p16-evidence-check/2
    ID_RE) that occur in the text of an evidence item the claim cites / all such identifiers;
    and the share of researcher, work and edge identifiers that exist in the local graph.
  * Numerical accuracy: numbers in VERIFIED returned claim texts (identifiers removed first) that
    equal, or round at the claim's decimals to, a number of the cited evidence items / all such
    numbers.
  * Abstention quality: of the 8 designed-unsupported questions, those that abstained or returned
    no VERIFIED claim. False abstentions (headline): labelled graph-style questions that are not
    expected to abstain and abstained; the designed "likely abstain" title questions are reported
    apart, and the figure over all labelled questions is given as a labelled extra.
  * Human rating sheet: one row per answered question, usefulness and clarity 1-5, left empty
    for the human (D5).
"""

import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402
import p16graph  # noqa: E402
import evidence_checks as EC  # noqa: E402

RULE = "p16-answer-quality/2"


def bundle_items(rec):
    ev = rec.get("evidence")
    out = {}
    if isinstance(ev, dict):
        for key in ("graphEvidence", "semanticContext"):
            for it in ev.get(key) or []:
                if isinstance(it, dict) and it.get("evidenceId"):
                    out[it["evidenceId"]] = it
    return out


def verification(rec):
    ex = rec.get("explain") if isinstance(rec.get("explain"), dict) else {}
    return ex.get("verification") or {}


def returned_claims(rec):
    a = rec.get("answer") if isinstance(rec.get("answer"), dict) else {}
    return a.get("claims") or []


def compute(m, inp, graph):
    recs = L.load_jsonl(inp.path("e.queries"))
    qs = {q["id"]: q for q in L.load_json(inp.path("e.querySet"))["queries"]}
    if sorted(r.get("queryRef") for r in recs) != sorted(qs):
        raise L.SuiteError("queries.jsonl and the query set name different questions")
    per_q, sheet = [], []
    tot = {"returned": 0, "returnedVerified": 0, "verifier": 0, "verifierVerified": 0, "conflicting": 0,
           "partial": 0, "unsupported": 0}
    edge_cited, edge_all, path_cited, path_all = [], [], [], []
    pubs, ids_in_ev, ids_total, ids_local, ids_local_total, nums_ok, nums_total = set(), 0, 0, 0, 0, 0, 0
    pub_ok = {}
    ids_absent, works_missing = [], []
    for rec in sorted(recs, key=lambda r: r.get("queryRef")):
        qid = rec["queryRef"]
        q = qs[qid]
        ver = verification(rec)
        abst = ver.get("abstained")
        items = bundle_items(rec)
        rc = returned_claims(rec)
        vc = ver.get("claims") or []
        tot["returned"] += len(rc)
        tot["returnedVerified"] += sum(1 for c in rc if c.get("verificationStatus") == "VERIFIED")
        tot["verifier"] += len(vc)
        tot["verifierVerified"] += sum(1 for c in vc if c.get("status") == "VERIFIED")
        tot["conflicting"] += sum(1 for c in vc if c.get("status") == "CONFLICTING")
        tot["partial"] += sum(1 for c in vc if c.get("status") == "PARTIALLY_SUPPORTED")
        tot["unsupported"] += sum(1 for c in vc if c.get("status") == "UNSUPPORTED")
        checks = {eid: EC.check_item(it, graph) for eid, it in items.items()} if abst is False else {}
        cited = set()
        claim_rows = []
        for c in rc:
            if c.get("verificationStatus") != "VERIFIED":
                continue
            cev = [e for e in (c.get("evidenceIds") or []) if e in items]
            cited.update(cev)
            ev_text = "\n".join(items[e].get("text") or "" for e in cev)
            ev_nums = []
            for e in cev:
                f = EC.fact_of(items[e])
                EC.numeric_values(f if f is not None else items[e], ev_nums)
            cid = EC.identifiers(c.get("text"))
            found = [i for i in cid if i in ev_text]
            ids_total += len(cid)
            ids_in_ev += len(found)
            for i in cid:
                kind = i.split(":", 1)[0]
                if kind in ("scid-v1", "coedge-v1") or i.startswith(("dblp:", "doi:")):
                    ids_local_total += 1
                    if (i in graph.nodes["Researcher"] or i in graph.coedge or i in graph.nodes["Work"]):
                        ids_local += 1
                    elif kind in ("scid-v1", "coedge-v1"):
                        ids_absent.append(i)
                    else:
                        works_missing.append(i)
            cn = EC.numbers(c.get("text"))
            ok = [x for x in cn if EC.number_matches(x, ev_nums)]
            nums_total += len(cn)
            nums_ok += len(ok)
            for e in cev:
                for (w, people, win) in EC.work_ids_of(items[e]):
                    key = (qid, w, tuple(sorted(p for p in people if p)))
                    if key in pub_ok:
                        continue
                    row = graph.node_rows["Work"].get(w)
                    pub_ok[key] = bool(row) and set(key[2]) <= graph.authors_of.get(w, set())
            claim_rows.append({"claimId": c.get("claimId"), "identifiers": len(cid), "identifiersInCitedEvidence": len(found),
                               "identifiersNotFound": [i for i in cid if i not in ev_text],
                               "numbers": len(cn), "numbersMatched": len(ok),
                               "numbersNotMatched": [x for x in cn if x not in ok]})
        for eid, res in checks.items():
            t = res["evidenceType"]
            if t == "COAUTHOR_EDGE":
                edge_all.append(res)
                if eid in cited:
                    edge_cited.append(res)
            elif t == "GRAPH_PATH":
                path_all.append(res)
                if eid in cited:
                    path_cited.append(res)
        verified_returned = sum(1 for c in rc if c.get("verificationStatus") == "VERIFIED")
        row = {"id": qid, "kind": q.get("kind"), "form": q.get("form"), "abstained": abst,
               "abstentionReason": ver.get("abstentionReason"), "returnedClaims": len(rc),
               "returnedVerified": verified_returned, "verifierClaims": len(vc),
               "verifierStatuses": sorted({c.get("status") for c in vc}), "evidenceItems": len(items),
               "evidenceChecks": sorted(checks.values(), key=lambda x: x["evidenceId"]), "claims": claim_rows}
        row["expectedAbstain"] = q.get("kind") != "unsupported" and "abstain" in (q.get("expectedBehaviour") or "").lower()
        if q.get("kind") == "unsupported":
            row["expectedBehaviour"] = q.get("expectedBehaviour")
            row["unsupportedType"] = q.get("unsupportedType")
            row["correctAbstention"] = bool(abst is True or verified_returned == 0)
        per_q.append(row)
        if abst is False:
            a = rec.get("answer") if isinstance(rec.get("answer"), dict) else {}
            summ = ((a.get("answer") or {}).get("summary")) if isinstance(a.get("answer"), dict) else None
            sheet.append([qid, q.get("kind"), q.get("question"), summ or "",
                          " | ".join(c.get("text") or "" for c in rc if c.get("verificationStatus") == "VERIFIED"),
                          "", "", "", ""])

    def validity(rs):
        verdict = [r for r in rs if r["valid"] is not None]
        return {"items": len(rs), "withVerdict": len(verdict), "notInLocalGraph": sum(1 for r in rs if r["notInLocalGraph"]),
                "valid": L.proportion(sum(1 for r in verdict if r["valid"]), len(verdict)),
                "invalidEvidenceIds": [r["evidenceId"] for r in verdict if not r["valid"]]}

    uns = [r for r in per_q if r["kind"] == "unsupported"]
    lab = [r for r in per_q if r["kind"] != "unsupported"]
    head = [r for r in lab if r["kind"] == "graph-style" and not r["expectedAbstain"]]
    exp_ab = [r for r in lab if r["expectedAbstain"]]
    by_kind = {}
    for r in lab:
        k = by_kind.setdefault(r["kind"], {"questions": 0, "abstained": 0})
        k["questions"] += 1
        k["abstained"] += 1 if r["abstained"] is True else 0
    return {
        "rule": RULE,
        "evidenceCheckRule": EC.RULE,
        "group": "4-answer-quality",
        "questions": len(per_q),
        "answered": sum(1 for r in per_q if r["abstained"] is False),
        "abstained": sum(1 for r in per_q if r["abstained"] is True),
        "claimSupportReturned": L.proportion(tot["returnedVerified"], tot["returned"]),
        "claimSupportVerifier": L.proportion(tot["verifierVerified"], tot["verifier"]),
        "contradictionRate": L.proportion(tot["conflicting"], tot["verifier"]),
        "verifierStatusCounts": {"VERIFIED": tot["verifierVerified"], "PARTIALLY_SUPPORTED": tot["partial"],
                                 "UNSUPPORTED": tot["unsupported"], "CONFLICTING": tot["conflicting"]},
        "coauthorEdgeValidity": {"citedByVerifiedClaims": validity(edge_cited), "allInAnsweredBundles": validity(edge_all)},
        "graphPathValidity": {"citedByVerifiedClaims": validity(path_cited), "allInAnsweredBundles": validity(path_all)},
        "supportingPublicationValidity": L.proportion(sum(1 for v in pub_ok.values() if v), len(pub_ok)),
        "identifierAccuracy": {"inCitedEvidence": L.proportion(ids_in_ev, ids_total),
                               "existInLocalGraph": {
                                   "checked": ids_local_total, "found": ids_local,
                                   "absentLocally": len(ids_absent), "absentIds": sorted(set(ids_absent)),
                                   "workIdsNotFound": sorted(set(works_missing)),
                                   "foundOfCheckedExcludingAbsent": L.proportion(ids_local, ids_local_total - len(ids_absent)),
                                   "rule": "researcher and coauthor-edge IDs absent from the local graph are counted apart (the 9 model-adjudicated pairs change researcher IDs locally), not as errors; a work ID not found is a miss (the local work table equals A3-r5's); review B finding 8"}},
        "numericalAccuracy": L.proportion(nums_ok, nums_total),
        "abstention": {
            "unsupportedQuestions": len(uns),
            "correctAbstentions": L.proportion(sum(1 for r in uns if r["correctAbstention"]), len(uns)),
            "unsupportedDetail": [{k: r[k] for k in ("id", "unsupportedType", "abstained", "abstentionReason",
                                                       "returnedVerified", "correctAbstention")} for r in uns],
            "labelledQuestions": len(lab),
            "falseAbstentions": L.proportion(sum(1 for r in head if r["abstained"] is True), len(head)),
            "falseAbstentionsRule": "headline: labelled graph-style questions whose expectedBehaviour does not say abstain (review B finding 4); the designed 'likely abstain' title questions are reported apart",
            "expectedAbstainQuestions": {"questions": len(exp_ab), "abstained": sum(1 for r in exp_ab if r["abstained"] is True),
                                         "ids": [r["id"] for r in exp_ab]},
            "allLabelledIncludingExpectedAbstain": L.proportion(sum(1 for r in lab if r["abstained"] is True), len(lab)),
            "byKind": by_kind,
        },
        "llmJudge": "none (D5)",
        "humanRatingSheet": {"rows": len(sheet), "file": "human-rating-sheet.csv",
                             "scale": "usefulness 1-5 and clarity 1-5, filled by the human; left empty by the suite"},
        "perQuestion": per_q,
    }, sheet


def main(argv):
    ap = L.common_args(argparse.ArgumentParser(description=__doc__.split("\n")[0]))
    a = ap.parse_args(argv)
    m = L.load_manifest(a.manifest)
    inp = L.Inputs(m, os.path.abspath(a.root))
    graph = p16graph.Graph(inp, m["p0"]["sparkRunDir"])
    result, sheet = compute(m, inp, graph)
    out = L.Output(a.out)
    out.json("answer-quality.json", result)
    out.csv("human-rating-sheet.csv", ["queryRef", "kind", "question", "answerSummary", "verifiedClaims",
                                       "usefulness_1to5", "clarity_1to5", "rater", "notes"], sheet)
    out.json("provenance.json", {"rule": RULE, "lib": L.LIB_VERSION, "inputs": inp.used, "graphFiles": graph.files,
                                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__),
                                                           os.path.abspath(p16graph.__file__), os.path.abspath(EC.__file__))})
    out.close()
    print("::ok:: answer quality: %d questions, %d answered, %d rating rows; %s" % (
        result["questions"], result["answered"], len(sheet), a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
