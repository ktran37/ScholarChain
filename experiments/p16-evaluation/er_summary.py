#!/usr/bin/env python3
"""Group 1, entity resolution (D2, D2b): tables from the ONE held-out report (er-held-out-report/3)
that the experiment p16-er-held-out writes, plus coverage and unresolved rates from the Phase 15
A2-r5 and B2 counters and the local P16-WO-P0 replay (owner: experiment-engineer; rule p16-er/2).

This script NEVER runs the resolver or `evaluate-held-out`, never reads a label file and never
computes a pairwise metric itself: precision, recall, F1, confusion, Wilson intervals, the
leak-free subset, the by-path metrics (with the LLM row) and heldOutErrors are COPIED from the
held-out report, which is bound by its sha256 and refused unless it is /3 and names the frozen split. Without `--held-out-report` the
held-out part is reported as not yet run.

Definitions (written in the manifest before any run), per task, from run counters:
  * decided pairs = accepted + rejected + unresolved + conflict (= input - invalid - overflow);
  * coverage = (accepted + rejected) / decided pairs;
  * unresolved rate = unresolved / decided pairs; conflict rate = conflict / decided pairs;
  * invalid share = invalid / input; overflow share = overflow / input;
  * decisions by path (production data, not gold): the P0 manifest's byPathOutcome counters.
  * LLM adjudication counts (A2-r5, B2): llmDecided, llmFailedClosed, llmSkipped and the reasons.
  * Abstention tests: test(...) names in the entity-resolution and services test trees that match
    abstain, fail-closed or failed closed; their pass/fail is the fresh-clone `sbt clean check`.
"""

import argparse
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-er/2"
TEST_RE = re.compile(r'\btest\(\s*"((?:[^"\\]|\\.)*)"', re.S)
ABSTAIN_RE = re.compile(r"(?i)abstain|fail[- ]?closed|failed closed|FAILED_CLOSED")


def rates(c):
    if not isinstance(c, dict):
        return L.NOT_RECORDED
    acc, rej, unr, con = (c.get(k) for k in ("accepted", "rejected", "unresolved", "conflict"))
    if not all(isinstance(x, int) for x in (acc, rej, unr, con)):
        return L.NOT_RECORDED
    decided = acc + rej + unr + con
    inp, inv, ovf = c.get("input"), c.get("invalid"), c.get("overflow")
    out = {"counters": {k: c.get(k) for k in ("input", "accepted", "rejected", "unresolved", "conflict", "overflow", "invalid")},
           "decidedPairs": decided,
           "decidedEqualsInputMinusInvalidMinusOverflow": (decided == inp - inv - ovf) if all(isinstance(x, int) for x in (inp, inv, ovf)) else L.NOT_RECORDED,
           "coverage": L.proportion(acc + rej, decided), "unresolvedRate": L.proportion(unr, decided),
           "conflictRate": L.proportion(con, decided)}
    if isinstance(inp, int) and inp:
        out["invalidShare"] = L.proportion(inv, inp) if isinstance(inv, int) else L.NOT_RECORDED
        out["overflowShare"] = L.proportion(ovf, inp) if isinstance(ovf, int) else L.NOT_RECORDED
    return out


def from_collected(path):
    d = L.load_json(path)
    er = d.get("er") or {}
    per = er.get("decisionsPerTask") or {}
    return {"erRunId": er.get("erRunId", L.NOT_RECORDED), "outcome": er.get("outcome", L.NOT_RECORDED),
            "tasks": {t: rates(per.get(t)) for t in ("RESEARCHER_IDENTITY", "WORK")},
            "llm": per.get("llm", L.NOT_RECORDED)}


REPORT_TOOL = "er-held-out-report/3"
REPORT_SCHEMA = "held-out-report-v3"


def string_leaves(obj):
    if isinstance(obj, str):
        yield obj
    elif isinstance(obj, dict):
        for v in obj.values():
            for x in string_leaves(v):
                yield x
    elif isinstance(obj, list):
        for v in obj:
            for x in string_leaves(v):
                yield x


def held_out(report_path, m):
    """p16-er/2 (review B finding 6): the report must be er-held-out-report/3 (held-out-report-v3),
    its `inputs` must name the frozen split manifest by one of its pinned sha256 values, and it must
    carry the top-level `byPath` and `heldOutErrors` sections; anything else is refused (exit 2)."""
    if report_path is None:
        return {"status": "NOT RUN (the experiment p16-er-held-out runs the held-out evaluation exactly once, after the human's record)"}
    rep = L.load_json(report_path)
    if not isinstance(rep, dict):
        raise L.SuiteError("the held-out report is not a JSON object")
    if rep.get("tool") != REPORT_TOOL or rep.get("reportSchemaVersion") != REPORT_SCHEMA:
        raise L.SuiteError("the held-out report is %s / %s, not %s / %s" % (rep.get("tool"), rep.get("reportSchemaVersion"),
                                                                           REPORT_TOOL, REPORT_SCHEMA))
    split = m["benchmark"]["erGoldSet"]["splitManifest"]
    pins = {split["sha256"], split["manifestSha256Field"]}
    named = {x.split(":", 1)[-1] for x in string_leaves(rep.get("inputs") or {})}
    if not (pins & named):
        raise L.SuiteError("the held-out report's inputs do not name the frozen split manifest (sha256 %s or manifestSha256 %s)"
                           % (split["sha256"], split["manifestSha256Field"]))
    for k in ("byPath", "heldOutErrors"):
        if k not in rep:
            raise L.SuiteError("the held-out report has no top-level %s section" % k)
    by_path = rep["byPath"]
    llm = any(isinstance(t, dict) and "LLM_ADJUDICATED" in t
              for sp in (by_path.values() if isinstance(by_path, dict) else []) if isinstance(sp, dict) for t in sp.values())
    return {
        "status": "COPIED from the held-out report",
        "reportSha256": L.sha256_file(report_path),
        "reportSchemaVersion": rep["reportSchemaVersion"], "tool": rep["tool"],
        "splitManifestBound": True,
        "inputs": rep.get("inputs"),
        "results": rep.get("results", L.MISSING),
        "leakFreeHeldOut": rep.get("leakFreeHeldOut", L.MISSING),
        "ambiguousJoins": rep.get("ambiguousJoins", L.MISSING),
        "limitations": rep.get("limitations", L.MISSING),
        "definitions": rep.get("definitions", L.MISSING),
        "byPath": by_path,
        "heldOutErrors": rep["heldOutErrors"],
        "llmRowPresent": llm,
    }


def abstention_tests(root, dirs):
    out = []
    for d in dirs:
        base = L.resolve(root, d)
        for dp, dns, fns in os.walk(base):
            dns.sort()
            for fn in sorted(fns):
                if not fn.endswith(".scala"):
                    continue
                p = os.path.join(dp, fn)
                with open(p, "r", encoding="utf-8") as fh:
                    src = fh.read()
                for mt in TEST_RE.finditer(src):
                    if ABSTAIN_RE.search(mt.group(1)):
                        out.append({"file": os.path.relpath(p, root), "line": src.count("\n", 0, mt.start()) + 1,
                                    "name": mt.group(1)})
    return out


def compute(m, inp, root, report_path):
    g = m["groups"]["1-entity-resolution"]
    p0m = L.load_json(inp.p0_file(m["p0"]["erManifest"]))
    p0c = p0m.get("counters") or {}
    return {
        "rule": RULE, "group": "1-entity-resolution",
        "heldOut": held_out(report_path, m),
        "coverage": {
            "A2-r5": from_collected(inp.path("a2r5.collected")),
            "B2": from_collected(inp.path("b2.collected")),
            "P0-local": {"erRunId": p0m.get("runId"), "tasks": {t: rates(p0c.get(t)) for t in ("RESEARCHER_IDENTITY", "WORK")},
                         "llm": (p0m.get("llm") or {}).get("provider", L.NOT_RECORDED),
                         "note": "local rule path only (no model call): differs from A2-r5 in the 9 model-adjudicated pairs"},
        },
        "decisionsByPathProduction": {t: (p0c.get(t) or {}).get("byPathOutcome", L.NOT_RECORDED) for t in ("RESEARCHER_IDENTITY", "WORK")},
        "decisionsByPathNote": "outcome counts by resolution path on the 10k production data (P0); NOT gold metrics",
        "abstentionTests": abstention_tests(root, g["abstentionTestDirs"]),
    }


def main(argv):
    ap = L.common_args(argparse.ArgumentParser(description=__doc__.split("\n")[0]))
    ap.add_argument("--held-out-report", help="held-out-evaluation-report.json written by the ONE evaluate-held-out run (WO-03)")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    m = L.load_manifest(a.manifest)
    inp = L.Inputs(m, root)
    rp = os.path.abspath(a.held_out_report) if a.held_out_report else None
    if rp is not None and not os.path.isfile(rp):
        raise L.SuiteError("held-out report %s is not a file" % a.held_out_report)
    res = compute(m, inp, root, rp)
    out = L.Output(a.out)
    out.json("er-summary.json", res)
    out.json("provenance.json", {"rule": RULE, "lib": L.LIB_VERSION, "inputs": inp.used,
                                 "heldOutReport": ({"path": os.path.relpath(rp, root), "sha256": res["heldOut"]["reportSha256"]} if rp else None),
                                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__))})
    out.close()
    print("::ok:: er summary: held-out %s; %s" % (res["heldOut"]["status"], a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
