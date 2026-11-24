#!/usr/bin/env python3
"""Group 6, agentic software factory (D7): the eight README metrics counted by fixed text rules
over the factory history `docs/agent-runs/phase-00` to `phase-15` (owner: experiment-engineer;
rule p16-factory/2). Read-only; the counting rules below are the manifest's
`factoryCountingRules` and were written before any count.

These are TEXT RULES over heterogeneous Markdown, not ground truth. Every counted line is written
to `factory-matches.jsonl` (file, line, metric, redacted text) so the human can spot-check each
count at the gate; metric 8 cannot be read from the record and is supplied by the human.

Scanned files: Markdown files of each phase directory listed in the manifest, EXCLUDING the
`verification/`, `drafts/` and `work-orders/` subtrees (logs, prepared drafts and instructions,
not events). The set is pinned by a tree digest (sha256 over sorted "path NUL sha256 LF" lines);
a different set is refused.

Rules:
  R0 report units. Report files: `agent-reports/**/*.md` and top-level `*report*.md` of a phase.
     A unit starts at each line holding a STATUS field (`STATUS:` after markup, value DONE,
     PARTIAL, BLOCKED, DECLINED, COMPLETE or FAILED) and ends before the next one. Owner: the
     first known agent name in the unit's first OWNER field (searched from the STATUS line to the
     end of the unit), else the first known agent name in the file name, else `unattributed`.
     A unit is a REPAIR when its file name, with every agent name removed, matches R_REPAIR
     (repair, rework, fix, correction, follow, pass2-9, roundN, attempt-2..9, review2) or its WORK ORDER field matches
     R_REPAIR_WO; a FOLLOW-UP when it is not a repair and its file name names a lettered work order
     (wo-12b, WO-04a); else FIRST-PASS.
  M1 first-pass acceptance by agent. A first-pass unit of agent A in phase P is NOT accepted when
     a repair or follow-up unit of A in P names the same work-order number, or names no work-order
     number at all (phase-level fallback, conservative). strictRate = accepted / first-pass units.
     linkedOnlyRate drops the fallback. Review verdicts are counted apart per review file (first
     VERDICT line: REQUEST CHANGES / CHANGES REQUIRED / REJECT, APPROVE WITH CONDITIONS, APPROVE).
  M2 BLOCKED-ON events: report units (agent reports and reviews) whose first BLOCKED-ON OWNER or
     BLOCKED-ON EVIDENCE field value does not start with none, n/a, nothing or a dash.
  M3 ownership violations caught: distinct lines matching R_OWN and R_CATCH, plus report units
     with STATUS DECLINED.
  M4 reviewer findings: in `reviews/**/*.md` and top-level `review*.md`, a line whose text after
     leading markup is an optional finding ID containing a digit followed by a severity token
     (CRITICAL, BLOCKER, HIGH, MAJOR, MEDIUM, LOW, MINOR, NIT, INFO) as its first word; the first
     severity token counts; a repeated (ID, severity) in one file counts once. Normalised:
     critical (CRITICAL, BLOCKER), high (HIGH, MAJOR), medium, low (LOW, MINOR), info (NIT, INFO).
  M5 repair iterations per phase: repair units, follow-up units, review files, and the highest
     review round number in review file names (round-NN, roundNN, rN).
  M6 manual interventions: guarded human-written records (human-gate*.md, ratification*.md,
     commit.txt, anywhere in the phase directory) plus run-status.md bullet lines matching R_HUMAN.
  M7 tests or hooks that prevented an unsafe action: distinct lines matching R_HOOK (hook) or
     R_TEST (test).
  M8 agent-generated artifacts that required substantial human rewrite: NOT derivable from the
     record; an empty sheet for the human.
"""

import argparse
import hashlib
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-factory/2"

AGENTS = ("factory-engineer", "build-engineer", "domain-engineer", "dataset-engineer", "hadoop-engineer",
          "entity-resolution-engineer", "spark-engineer", "storage-engineer", "rag-engineer", "service-engineer",
          "test-engineer", "code-reviewer", "infra-engineer", "deploy-engineer", "experiment-engineer",
          "documentation-engineer", "incident-responder", "dependency-updater")
AGENT_RE = re.compile(r"(?<![a-z-])(" + "|".join(sorted(AGENTS, key=len, reverse=True)) + r")(?![a-z])")
EXCLUDED_DIRS = ("verification", "drafts", "work-orders")

STATUS_RE = re.compile(r"\bSTATUS\W{0,3}:\W{0,3}(DONE|PARTIAL|BLOCKED|DECLINED|COMPLETE|FAILED)\b")
OWNER_RE = re.compile(r"\bOWNER\W{0,3}:\W{0,3}(.*)")
WO_FIELD_RE = re.compile(r"\bWORK ORDER\W{0,3}:\W{0,3}(.*)")
BLOCKED_RE = re.compile(r"\bBLOCKED-ON (OWNER|EVIDENCE)\W{0,3}:\W{0,3}(.*)")
NONE_RE = re.compile(r"^\W*(none|n/a|nothing|-|—)", re.I)
# p16-factory/2 (review B finding 1): agent names are removed from the file name before R_REPAIR is
# matched, and `update` is no marker (dependency-updater, "-update-report", "pin-updates" are not repairs).
R_REPAIR = re.compile(r"(?i)(repair|rework|fix|correction|follow|pass[-_]?[2-9]|round[-_]?\d|attempt-[2-9]|review2)")
R_REPAIR_WO = re.compile(r"(?i)\b(repair|rework|re-?run|fix(es)? (for|of)|review finding|finding \d|round \d)")
R_LETTERED = re.compile(r"(?i)wo-?\d+[a-z](?![a-z])")
R_WONUM = re.compile(r"(?i)\bwo-?0*(\d+)")
R_OWN = re.compile(r"(?i)(ownership|territory|one[- ]writer|outside (its|my|their|the agent's|her|his) (territory|paths|ownership|scope)"
                   r"|not (its|my|their) (artifact|path|file|territory)|owner(ship)? (violation|fence|boundary)|cross[- ]boundary"
                   r"|path fence|write[- ]territory)")
R_CATCH = re.compile(r"(?i)(declin|block|refus|violat|denied|\bdeny|caught|flagged|stopp|rejected)")
R_HOOK = re.compile(r"(?i)(guard-dangerous|PreToolUse|hook error|BLOCKED by \.claude/hooks|stop hook|verify-tests-ran"
                    r"|guard (blocked|denied|refused)|blocked by the guard|the guard blocked|hook blocked)")
R_TEST = re.compile(r"(?i)((tests?|specs?|sbt check)\s+(caught|prevented|refused|blocked)|fail-before\b.*\b(caught|prevent))")
R_HUMAN = re.compile(r"(?i)(\bhuman:|\b(the )?human\b[^.]{0,60}\b(said|chose|decided|approved|accepted|ratified|signed|wrote|asked|"
                     r"answered|confirmed|ruled|applied|ran|put|added|recorded|committed|rejected|requested)\b)")
R_HUMAN_FILE = re.compile(r"(?i)^(human-gate.*\.md|ratification.*\.md|commit\.txt)$")
SEVERITIES = {"CRITICAL": "critical", "BLOCKER": "critical", "HIGH": "high", "MAJOR": "high", "MEDIUM": "medium",
              "LOW": "low", "MINOR": "low", "NIT": "info", "INFO": "info"}
FINDING_RE = re.compile(r"^(?:\(?(?P<id>[A-Za-z0-9-]*\d[A-Za-z0-9.'-]*)\)?[.:)]?\s+)?\**\(?(?P<sev>CRITICAL|BLOCKER|HIGH|MAJOR|MEDIUM|LOW|MINOR|NIT|INFO)\b")
LEAD_RE = re.compile(r"^[\s>*#|`_-]*")
VERDICT_RE = re.compile(r"(?i)\bverdict\W{0,3}:?\W{0,3}(.*)")
ROUND_RE = re.compile(r"(?i)(?:round[-_]?0*(\d+)|(?<![a-z0-9])r0*(\d+)(?![0-9]))")


def scan_files(root, phases):
    out = []
    for ph in phases:
        base = L.resolve(root, "docs/agent-runs/" + ph)
        if not os.path.isdir(base):
            raise L.SuiteError("phase directory docs/agent-runs/%s is missing" % ph)
        for dp, dns, fns in os.walk(base):
            rel_dir = os.path.relpath(dp, base)
            parts = [] if rel_dir == "." else rel_dir.split(os.sep)
            dns[:] = sorted(d for d in dns if not (len(parts) == 0 and d in EXCLUDED_DIRS))
            for fn in sorted(fns):
                p = os.path.join(dp, fn)
                if os.path.islink(p):
                    continue
                rel = os.path.relpath(p, root).replace(os.sep, "/")
                if fn.endswith(".md") or R_HUMAN_FILE.match(fn):
                    out.append((ph, rel, p))
    return sorted(out, key=lambda x: x[1])


def tree_digest(files):
    h = hashlib.sha256()
    for _, rel, p in files:
        h.update(("%s\0%s\n" % (rel, L.sha256_file(p))).encode())
    return h.hexdigest()


def classify(rel):
    fn = rel.rsplit("/", 1)[-1]
    parts = rel.split("/")
    in_reports = "agent-reports" in parts
    in_reviews = "reviews" in parts
    top = len(parts) == 4  # docs/agent-runs/<phase>/<file>
    return {
        "report": fn.endswith(".md") and (in_reports or (top and "report" in fn.lower() and fn.lower() != "readme.md")),
        "review": fn.endswith(".md") and (in_reviews or (top and fn.lower().startswith("review"))),
        "runStatus": fn == "run-status.md",
        "human": bool(R_HUMAN_FILE.match(fn)),
    }


def agent_in(text):
    m = AGENT_RE.search(text or "")
    return m.group(1) if m else None


def units_of(rel, lines):
    starts = [i for i, ln in enumerate(lines) if STATUS_RE.search(ln)]
    fn = rel.rsplit("/", 1)[-1]
    out = []
    for n, s in enumerate(starts):
        e = starts[n + 1] if n + 1 < len(starts) else len(lines)
        block = lines[s:e]
        owner = None
        for ln in block:
            mo = OWNER_RE.search(ln)
            if mo:
                owner = agent_in(mo.group(1))
                break
        owner = owner or agent_in(fn) or "unattributed"
        wo = ""
        for ln in block:
            mw = WO_FIELD_RE.search(ln)
            if mw:
                wo = mw.group(1)
                break
        blocked = {}
        for ln in block:
            mb = BLOCKED_RE.search(ln)
            if mb and mb.group(1) not in blocked:
                blocked[mb.group(1)] = mb.group(2).strip()
        status = STATUS_RE.search(lines[s]).group(1)
        if R_REPAIR.search(AGENT_RE.sub("", fn)) or R_REPAIR_WO.search(wo):
            kind = "repair"
        elif R_LETTERED.search(fn):
            kind = "follow-up"
        else:
            kind = "first-pass"
        num = R_WONUM.search(fn)
        out.append({"file": rel, "line": s + 1, "owner": owner, "status": status, "kind": kind,
                    "woNumber": int(num.group(1)) if num else None,
                    "blockedOn": {k: v for k, v in blocked.items() if not NONE_RE.match(v or "-")}})
    return out


def compute(m, root):
    rules = m["factoryCountingRules"]
    phases = rules["phases"]
    files = scan_files(root, phases)
    digest = tree_digest(files)
    if digest != rules["scanDigestSha256"]:
        raise L.SuiteError("factory scan set digest %s differs from the manifest's %s (files changed since the rules were pinned)"
                           % (digest, rules["scanDigestSha256"]))
    ctx = L.redaction_context(root)
    matches, units, reviews, human_files = [], [], [], {}

    def match(metric, ph, rel, i, text, extra=None):
        t, _ = L.redact(text.strip(), ctx)
        rec = {"metric": metric, "phase": ph, "file": rel, "line": i + 1, "text": t[:400]}
        if extra:
            rec.update(extra)
        matches.append(rec)

    for ph, rel, p in files:
        cls = classify(rel)
        if cls["human"]:
            human_files.setdefault(ph, []).append(rel)
            if not rel.endswith(".md"):
                continue
        with open(p, "r", encoding="utf-8", errors="replace") as fh:
            lines = fh.read().split("\n")
        if cls["report"] or cls["review"]:
            for u in units_of(rel, lines):
                u["phase"] = ph
                u["source"] = "review" if cls["review"] else "report"
                units.append(u)
        if cls["review"]:
            sev, seen = [], set()
            verdict = None
            for i, ln in enumerate(lines):
                if verdict is None:
                    mv = VERDICT_RE.search(ln)
                    if mv and mv.group(1).strip():
                        v = mv.group(1).upper()
                        verdict = ("request-changes" if re.search(r"REQUEST[ _]CHANGES|CHANGES REQUIRED|REJECT", v)
                                   else "approve-with-conditions" if "APPROVE WITH CONDITIONS" in v
                                   else "approve" if "APPROVE" in v else None)
                        if verdict:
                            match("M1-review-verdict", ph, rel, i, ln, {"verdict": verdict})
                stripped = LEAD_RE.sub("", ln).lstrip("*")
                mf = FINDING_RE.match(stripped)
                if mf:
                    key = (mf.group("id"), mf.group("sev"))
                    if mf.group("id") and key in seen:
                        continue
                    seen.add(key)
                    sev.append(SEVERITIES[mf.group("sev")])
                    match("M4-finding", ph, rel, i, ln, {"severity": SEVERITIES[mf.group("sev")], "token": mf.group("sev")})
            rnd = [int(a or b) for a, b in ROUND_RE.findall(rel.rsplit("/", 1)[-1])]
            reviews.append({"phase": ph, "file": rel, "verdict": verdict or L.NOT_RECORDED, "findings": len(sev),
                            "bySeverity": {s: sev.count(s) for s in sorted(set(SEVERITIES.values()))},
                            "roundInName": max(rnd) if rnd else None})
        for i, ln in enumerate(lines):
            if R_OWN.search(ln) and R_CATCH.search(ln):
                match("M3-ownership", ph, rel, i, ln)
            if R_HOOK.search(ln):
                match("M7-hook", ph, rel, i, ln)
            elif R_TEST.search(ln):
                match("M7-test", ph, rel, i, ln)
            if cls["runStatus"] and ln.lstrip().startswith("- ") and R_HUMAN.search(ln):
                match("M6-run-status-human", ph, rel, i, ln)
    for u in units:
        if u["status"] == "DECLINED":
            matches.append({"metric": "M3-declined-unit", "phase": u["phase"], "file": u["file"], "line": u["line"],
                            "text": "STATUS: DECLINED (%s)" % u["owner"]})
        for k, v in u["blockedOn"].items():
            t, _ = L.redact(v, ctx)
            matches.append({"metric": "M2-blocked-on-" + k.lower(), "phase": u["phase"], "file": u["file"], "line": u["line"],
                            "owner": u["owner"], "text": t[:400]})

    # M1
    rep = [u for u in units if u["source"] == "report"]
    by_agent = {}
    for u in rep:
        if u["kind"] != "first-pass":
            continue
        later = [v for v in rep if v["phase"] == u["phase"] and v["owner"] == u["owner"] and v["kind"] in ("repair", "follow-up")]
        linked = [v for v in later if v["woNumber"] is not None and v["woNumber"] == u["woNumber"]]
        fallback = [v for v in later if v["woNumber"] is None]
        a = by_agent.setdefault(u["owner"], {"firstPass": 0, "acceptedStrict": 0, "acceptedLinkedOnly": 0})
        a["firstPass"] += 1
        a["acceptedStrict"] += 0 if (linked or fallback) else 1
        a["acceptedLinkedOnly"] += 0 if linked else 1
    for a in by_agent.values():
        a["strictRate"] = L.r6(a["acceptedStrict"] / float(a["firstPass"])) if a["firstPass"] else None
        a["linkedOnlyRate"] = L.r6(a["acceptedLinkedOnly"] / float(a["firstPass"])) if a["firstPass"] else None
    kinds = {}
    for u in rep:
        k = kinds.setdefault(u["owner"], {"first-pass": 0, "repair": 0, "follow-up": 0, "statuses": {}})
        k[u["kind"]] += 1
        k["statuses"][u["status"]] = k["statuses"].get(u["status"], 0) + 1
    per_phase = {}
    for ph in phases:
        pr = [u for u in rep if u["phase"] == ph]
        rv = [r for r in reviews if r["phase"] == ph]
        rounds = [r["roundInName"] for r in rv if r["roundInName"] is not None]
        per_phase[ph] = {
            "reportUnits": len(pr), "repairUnits": sum(1 for u in pr if u["kind"] == "repair"),
            "followUpUnits": sum(1 for u in pr if u["kind"] == "follow-up"), "reviewFiles": len(rv),
            "highestReviewRoundInNames": max(rounds) if rounds else L.NOT_RECORDED,
            "humanRecords": len(human_files.get(ph, [])),
            "runStatusHumanLines": sum(1 for x in matches if x["metric"] == "M6-run-status-human" and x["phase"] == ph),
            "blockedOnEvents": sum(1 for x in matches if x["metric"].startswith("M2-") and x["phase"] == ph),
            "findings": sum(r["findings"] for r in rv),
        }
    sev_tot = {}
    for r in reviews:
        for s, n in r["bySeverity"].items():
            sev_tot[s] = sev_tot.get(s, 0) + n
    verdicts = {}
    for r in reviews:
        verdicts[r["verdict"]] = verdicts.get(r["verdict"], 0) + 1

    def cnt(prefix):
        return sum(1 for x in matches if x["metric"].startswith(prefix))

    def by(prefix, key):
        out = {}
        for x in matches:
            if x["metric"].startswith(prefix):
                out[x.get(key) or "unattributed"] = out.get(x.get(key) or "unattributed", 0) + 1
        return out

    result = {
        "rule": RULE, "group": "6-agentic-factory", "phases": phases, "filesScanned": len(files), "scanDigestSha256": digest,
        "caveat": "text rules over Markdown, not ground truth; every counted line is in factory-matches.jsonl for the human's spot-check",
        "M1_firstPassAcceptanceByAgent": by_agent, "reportUnitsByAgent": kinds, "reviewVerdicts": verdicts,
        "M2_blockedOnEvents": {"total": cnt("M2-"), "owner": cnt("M2-blocked-on-owner"), "evidence": cnt("M2-blocked-on-evidence"),
                               "byAgent": by("M2-", "owner"), "byPhase": by("M2-", "phase")},
        "M3_ownershipViolationsCaught": {"total": cnt("M3-"), "lines": cnt("M3-ownership"), "declinedUnits": cnt("M3-declined-unit"),
                                         "byPhase": by("M3-", "phase")},
        "M4_reviewerFindings": {"reviewFiles": len(reviews), "total": sum(r["findings"] for r in reviews), "bySeverity": sev_tot,
                                "byPhase": by("M4-", "phase"), "perReviewFile": reviews},
        "M5_repairIterationsPerPhase": per_phase,
        "M6_manualInterventions": {"humanRecords": sum(len(v) for v in human_files.values()), "humanRecordFiles": human_files,
                                   "runStatusHumanLines": cnt("M6-")},
        "M7_preventedUnsafeActions": {"hookLines": cnt("M7-hook"), "testLines": cnt("M7-test"), "byPhase": by("M7-", "phase")},
        "M8_substantialHumanRewrite": {"value": "supplied by the human at the gate", "sheet": "human-rewrite-sheet.csv",
                                       "reason": "the record does not show which agent output a human rewrote"},
        "unitCount": len(units),
    }
    return result, matches, units


def main(argv):
    ap = L.common_args(argparse.ArgumentParser(description=__doc__.split("\n")[0]))
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    m = L.load_manifest(a.manifest)
    result, matches, units = compute(m, root)
    out = L.Output(a.out)
    out.json("factory-metrics.json", result)
    out.text("factory-matches.jsonl", "".join(json.dumps(x, sort_keys=True, ensure_ascii=False) + "\n" for x in matches))
    out.text("factory-units.jsonl", "".join(json.dumps(x, sort_keys=True, ensure_ascii=False) + "\n" for x in units))
    out.csv("human-rewrite-sheet.csv", ["phase", "artifactPath", "agent", "whatWasRewritten", "extent", "recordedBy"], [])
    out.json("provenance.json", {"rule": RULE, "lib": L.LIB_VERSION, "scanDigestSha256": result["scanDigestSha256"],
                                 "filesScanned": result["filesScanned"],
                                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__))})
    out.close()
    print("::ok:: factory metrics: %d files, %d report units, %d review files; %s" % (
        result["filesScanned"], result["unitCount"], result["M4_reviewerFindings"]["reviewFiles"], a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
