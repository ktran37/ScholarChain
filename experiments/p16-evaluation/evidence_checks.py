"""Mechanical checks of one frozen E-r2 evidence item against the local 10k graph of P16-WO-P0
(and, for the provenance audit, the pinned DBLP extract). Rule p16-evidence-check/2 (owner:
experiment-engineer; P16-WO-01). A check is True, False, or None (not applicable). An item is
valid when no check is False and at least one is True.

Why the local graph is a fair reference: P16-WO-P0 reproduced Phase 15 A3-r5's Spark work and edge
tables from the same input (its compare-phase15.json). Its researcher-identity resolution differs
from A2-r5 only in the 9 model-adjudicated pairs (local runs make no model call), so an item that
names an identifier those pairs changed is reported as `notInLocalGraph`, not as invalid.
"""

import json
import re

RULE = "p16-evidence-check/2"

ID_RE = re.compile(
    r"(?:scid-v1|coedge-v1|comp-v1|comm-v1|path-v1|sum-v1|eb|qry|job)[:-][0-9a-f]{16,}"
    r"|run-[0-9a-f]{32}"
    r"|ev-[a-z-]+-[0-9a-f]{32}"
    r"|dblp:[^\s,;()\[\]\"']+"
    r"|doi:[^\s,;()\[\]\"']+"
    r"|openalex:[A-Z]\d+"
    r"|orcid:\d{4}-\d{4}-\d{4}-\d{3}[\dX]"
)
NUM_RE = re.compile(r"(?<![\w.])\d+(?:\.\d+)?(?![\w])")


def identifiers(text):
    out = []
    for m in ID_RE.finditer(text or ""):
        tok = m.group(0).rstrip(".,;:")
        out.append(tok)
    return out


def numbers(text):
    """Numbers of a text after every identifier is removed (so hex digits inside IDs never count)."""
    t = ID_RE.sub(" ", text or "")
    return NUM_RE.findall(t)


def numeric_values(obj, acc=None):
    """Every number of a JSON value: numeric leaves, plus numbers inside string leaves."""
    if acc is None:
        acc = []
    if isinstance(obj, bool):
        return acc
    if isinstance(obj, (int, float)):
        acc.append(float(obj))
    elif isinstance(obj, str):
        acc.extend(float(x) for x in numbers(obj))
    elif isinstance(obj, dict):
        for v in obj.values():
            numeric_values(v, acc)
    elif isinstance(obj, list):
        for v in obj:
            numeric_values(v, acc)
    return acc


def number_matches(token, values):
    """A claim number matches when an evidence value equals it, or rounds to it at the claim's
    number of decimals."""
    x = float(token)
    dec = len(token.split(".", 1)[1]) if "." in token else 0
    for v in values:
        if abs(v - x) < 1e-9 or round(v, dec) == x:
            return True
    return False


def fact_of(item):
    t = item.get("text")
    if not isinstance(t, str):
        return None
    try:
        f = json.loads(t)
    except ValueError:
        return None
    return f if isinstance(f, dict) else None


def window_bounds(w):
    m = re.match(r"^(\d{4})-(\d{4})$", w or "")
    return (int(m.group(1)), int(m.group(2))) if m else (None, None)


def _work_checks(g, work_ids, people, window):
    """Each work exists, every named person AUTHORED it, and its year lies in the window."""
    lo, hi = window_bounds(window)
    exists, authored, in_window = [], [], []
    for w in work_ids:
        row = g.node_rows["Work"].get(w)
        exists.append(row is not None)
        authored.append(set(people) <= g.authors_of.get(w, set()))
        y = row.get("year:Int") if row else None
        in_window.append(bool(y) and lo is not None and lo <= int(y) <= hi)
    return all(exists) if work_ids else None, all(authored) if work_ids else None, all(in_window) if work_ids else None


def check_coauthor_edge(f, g):
    c, notes = {}, []
    eid, a, b, w = f.get("edgeId"), f.get("researcherId"), f.get("coauthorId"), f.get("window")
    row = g.coedge.get(eid)
    c["edgeInLocalGraph"] = row is not None
    if row is None:
        notes.append("edge %s not in the local COAUTHORED_WITH table" % eid)
        c["endpointsNotInLocalGraph"] = not (a in g.nodes["Researcher"] and b in g.nodes["Researcher"])
        return c, notes
    c["endpointsMatch"] = {row[":START_ID"], row[":END_ID"]} == {a, b}
    c["windowMatch"] = g.window_label(row) == w
    try:
        c["jointPublicationCountMatch"] = int(row.get("jointPublicationCount:Long")) == int(f.get("jointPublicationCount"))
    except (TypeError, ValueError):
        c["jointPublicationCountMatch"] = False
    sup = {s["workId"] for s in g.support_by_edge.get(eid, [])}
    fw = set(f.get("supportingWorkIds") or [])
    c["supportSetMatch"] = (sup == fw) if f.get("supportComplete") else (fw <= sup)
    ex, au, yw = _work_checks(g, sorted(fw), [a, b], w)
    c["supportingWorksExist"], c["supportingWorksAuthoredByBoth"], c["supportingWorkYearsInWindow"] = ex, au, yw
    return c, notes


def check_path(f, g):
    c, notes = {}, []
    if f.get("status") != "FOUND":
        c["pathFound"] = None
        notes.append("path status %s: no hop to check" % f.get("status"))
        return c, notes
    hops = f.get("hops") or []
    ok_edges, ok_ends, ok_window, ok_works = [], [], [], []
    for h in hops:
        row = g.coedge.get(h.get("edgeId"))
        ok_edges.append(row is not None)
        if row is None:
            continue
        ok_ends.append({row[":START_ID"], row[":END_ID"]} == {h.get("fromId"), h.get("toId")})
        ok_window.append(g.window_label(row) == f.get("window"))
        ex, au, _ = _work_checks(g, sorted(set(h.get("supportingWorkIds") or [])), [h.get("fromId"), h.get("toId")], f.get("window"))
        ok_works.append(bool(ex) and bool(au) if ex is not None else True)
    chain = bool(hops) and hops[0].get("fromId") == f.get("sourceId") and hops[-1].get("toId") == f.get("targetId") and all(
        hops[i].get("toId") == hops[i + 1].get("fromId") for i in range(len(hops) - 1))
    c["hopsInLocalGraph"] = all(ok_edges) if hops else False
    c["hopEndpointsMatch"] = all(ok_ends) if ok_ends else None
    c["hopWindowsMatch"] = all(ok_window) if ok_window else None
    c["hopChainContinuous"] = chain
    c["distanceEqualsHops"] = f.get("distance") == len(hops)
    c["hopSupportingWorksValid"] = all(ok_works) if ok_works else None
    if not c["hopsInLocalGraph"] and hops:
        ends = {x for h in hops for x in (h.get("fromId"), h.get("toId")) if x}
        c["hopEndpointsNotInLocalGraph"] = any(x not in g.nodes["Researcher"] for x in ends)
    return c, notes


def check_metric(f, g):
    c, notes = {}, []
    r = f.get("researcherId")
    c["researcherInLocalGraph"] = r in g.nodes["Researcher"]
    ex, au, yw = _work_checks(g, sorted(set(f.get("maximumTeamWorkIds") or [])), [r], f.get("window"))
    c["maximumTeamWorksExist"], c["maximumTeamWorksAuthored"] = ex, au
    local = g.metrics.get((r, f.get("window")))
    if local is None:
        c["metricRecordMatchesLocal"] = None if not c["researcherInLocalGraph"] else False
        notes.append("no local researcher-metrics record for %s %s" % (r, f.get("window")))
    else:
        keys = ("publicationCount", "distinctCoauthorCount", "totalCoauthorOccurrences", "averageCoauthorsPerPaper",
                "maximumCoauthorsOnOnePaper", "weightedDegree", "componentId", "componentSize", "communityId",
                "bridgeScore", "coreness")
        diff = [k for k in keys if k in f and local.get(k) != f.get(k)]
        c["metricRecordMatchesLocal"] = not diff
        if diff:
            notes.append("fields differ from the local record: %s" % ", ".join(diff))
    return c, notes


def check_identity(f, g):
    c, notes = {}, []
    r = f.get("researcherId")
    row = g.node_rows["Researcher"].get(r)
    c["researcherInLocalGraph"] = row is not None
    if row is not None:
        c["displayNameMatches"] = row.get("displayName:String") == f.get("displayName")
    adj = set()
    for e in g.edges["COAUTHORED_WITH"]:
        if e[":START_ID"] == r:
            adj.add(e[":END_ID"])
        elif e[":END_ID"] == r:
            adj.add(e[":START_ID"])
    tops = [t.get("researcherId") for t in (f.get("topCoauthors") or [])]
    c["topCoauthorsAdjacent"] = all(t in adj for t in tops) if tops and row is not None else None
    return c, notes


def check_summary(item, g):
    sid = item.get("sourceRecordId")
    return {"summaryInLocalRun": sid in g.semantic_ids}, []


def check_item(item, g):
    t = item.get("evidenceType")
    f = fact_of(item)
    if t == "PROFILE_SUMMARY" or t in ("COMMUNITY_SUMMARY", "PATH_SUMMARY", "PAPER_SUMMARY"):
        c, notes = check_summary(item, g)
    elif f is None:
        c, notes = {}, ["no parsable fact text"]
    elif t == "COAUTHOR_EDGE":
        c, notes = check_coauthor_edge(f, g)
    elif t == "GRAPH_PATH":
        c, notes = check_path(f, g)
    elif t == "METRIC_RECORD":
        c, notes = check_metric(f, g)
    elif t == "IDENTITY_RESOLUTION":
        c, notes = check_identity(f, g)
    else:
        c, notes = {}, ["evidence type %s has no check" % t]
    vals = [v for v in c.values() if v is not None]
    # p16-evidence-check/2 (review B finding 8): an item that names a researcher absent from the local
    # graph (the 9 model-adjudicated pairs change researcher IDs locally) is counted apart, not as
    # invalid: a coauthor edge or path hop that is missing locally with an endpoint absent, or an
    # identity or metric record of an absent researcher.
    not_local = ((c.get("edgeInLocalGraph") is False and c.get("endpointsNotInLocalGraph") is True)
                 or (c.get("hopsInLocalGraph") is False and c.get("hopEndpointsNotInLocalGraph") is True)
                 or c.get("researcherInLocalGraph") is False)
    valid = None if (not vals or not_local) else all(vals)
    return {"evidenceId": item.get("evidenceId"), "evidenceType": t, "checks": c, "valid": valid,
            "notInLocalGraph": bool(not_local), "notes": notes}


def work_ids_of(item):
    """Every work ID an evidence item cites (for the publication-validity metric)."""
    f = fact_of(item) or {}
    t = item.get("evidenceType")
    people_works = []
    if t == "COAUTHOR_EDGE":
        for w in f.get("supportingWorkIds") or []:
            people_works.append((w, [f.get("researcherId"), f.get("coauthorId")], f.get("window")))
    elif t == "GRAPH_PATH":
        for h in f.get("hops") or []:
            for w in h.get("supportingWorkIds") or []:
                people_works.append((w, [h.get("fromId"), h.get("toId")], f.get("window")))
    elif t == "METRIC_RECORD":
        for w in f.get("maximumTeamWorkIds") or []:
            people_works.append((w, [f.get("researcherId")], f.get("window")))
    return people_works
