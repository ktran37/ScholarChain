#!/usr/bin/env python3
"""benchmark-queries-v1 label derivation (P9-WO-02, test-engineer, 2026-11-14).

Reads ONLY the frozen Phase 6/7 sample output files (the vendored byte copies under
modules/rag/src/test/resources/fixtures/p7-wo-02b/, sha256 pinned in P9BenchmarkLabelsSpec and in
modules/rag/src/test/resources/fixtures/SOURCE.txt) and writes the benchmark file
(one header line with the version, then one JSON item per line) to stdout.

It does not import or imitate rag code: no planner rule, resolver policy or verifier rule of
rag-engineer is used to compute an expected answer. The label rules are this file's own and are
written into every item's "derivation" field. P9BenchmarkLabelsSpec recomputes every label in
Scala from the same raw files, so a drift between this script, the data file and the raw files
fails the build.

Run (read-only on the fixtures):
  python3 -I tests/adversarial/benchmark/derive_labels_v1.py \
      modules/rag/src/test/resources/fixtures/p7-wo-02b \
      > tests/adversarial/src/test/resources/benchmark/benchmark-queries-v1.jsonl
"""
import collections
import csv
import json
import os
import sys

VERSION = "benchmark-queries-v1"
BASE = sys.argv[1]
WINDOWS = ["1960-1995", "1996-2009", "2010-2029"]


def rcsv(layout):
    with open(os.path.join(BASE, "neptune", layout, "part-00000.csv"), newline="", encoding="utf-8") as f:
        r = csv.reader(f)
        hdr = next(r)
        cols = [h if h.startswith(":") else h.split(":")[0] for h in hdr]
        return [dict(zip(cols, row)) for row in r if len(row) == len(cols)]


def rjsonl(t):
    with open(os.path.join(BASE, t, "part-00000.jsonl"), encoding="utf-8") as f:
        return [json.loads(l) for l in f if l.strip()]


RES_CSV = rcsv("Researcher")
CO = rcsv("COAUTHORED_WITH")
AU = rcsv("AUTHORED")
AF = rcsv("AFFILIATED_WITH")
INS = {i[":ID"]: i for i in rcsv("Institution")}
TOP = {t[":ID"]: t for t in rcsv("Topic")}
HT = rcsv("HAS_TOPIC")
M = rjsonl("jsonl/researcher-metrics")
RES = {r["researcherId"]: r for r in rjsonl("jsonl/researcher-resolution")}
COMP = rjsonl("jsonl/component-membership")
COMM = rjsonl("jsonl/community-membership")
BR = rjsonl("jsonl/bridges")
CORE = rjsonl("jsonl/coreness")
ES = rjsonl("jsonl/edge-support")
SS = rjsonl("semantic-summaries")

NAME = {r[":ID"]: r["displayName"] for r in RES_CSV}
NORM = {r[":ID"]: r["normalizedName"] for r in RES_CSV}

F_RES = "neptune/Researcher/part-00000.csv"
F_CO = "neptune/COAUTHORED_WITH/part-00000.csv"
F_AU = "neptune/AUTHORED/part-00000.csv"
F_AF = "neptune/AFFILIATED_WITH/part-00000.csv"
F_INS = "neptune/Institution/part-00000.csv"
F_TOP = "neptune/Topic/part-00000.csv"
F_HT = "neptune/HAS_TOPIC/part-00000.csv"
F_M = "jsonl/researcher-metrics/part-00000.jsonl"
F_RR = "jsonl/researcher-resolution/part-00000.jsonl"
F_COMP = "jsonl/component-membership/part-00000.jsonl"
F_COMM = "jsonl/community-membership/part-00000.jsonl"
F_BR = "jsonl/bridges/part-00000.jsonl"
F_CORE = "jsonl/coreness/part-00000.jsonl"
F_ES = "jsonl/edge-support/part-00000.jsonl"
F_SS = "semantic-summaries/part-00000.jsonl"


def mwin(m):
    return f"{m['windowStartYear']}-{m['windowEndYear']}"


def owin(o):
    return f"{o['window']['startYear']}-{o['window']['endYear']}"


def metric(rid, w):
    xs = [m for m in M if m["researcherId"] == rid and mwin(m) == w]
    assert len(xs) == 1, (rid, w, len(xs))
    return xs[0]


def rec(rows, rid, w):
    xs = [x for x in rows if x["researcherId"] == rid and owin(x) == w]
    assert len(xs) == 1, (rid, w, len(xs))
    return xs[0]


def num(v):
    # JSON numbers as written; whole floats as int
    if isinstance(v, float) and v.is_integer():
        return int(v)
    return v


def pool(w):
    return sorted({m["researcherId"] for m in M if mwin(m) == w})


def edges(w):
    return [c for c in CO if c["windowLabel"] == w]


def profile_summaries(rid, w):
    return sorted(
        s["summaryId"]
        for s in SS
        if s["kind"] == "RESEARCHER_PROFILE" and s["subjectIds"] == [rid] and s["window"]
        and f"{s['window']['startYear']}-{s['window']['endYear']}" == w
    )


def path_summaries(a, b, w):
    out = []
    for s in SS:
        if s["kind"] != "COLLABORATION_PATH" or not s["window"]:
            continue
        if f"{s['window']['startYear']}-{s['window']['endYear']}" != w:
            continue
        f = {x["key"]: x["value"] for x in s["facts"]}
        if {f.get("sourceResearcherId"), f.get("targetResearcherId")} == {a, b}:
            out.append(s["summaryId"])
    return sorted(out)


def community_summaries(cid, w):
    return sorted(
        s["summaryId"]
        for s in SS
        if s["kind"] == "COMMUNITY" and s["subjectIds"] == [cid] and s["window"]
        and f"{s['window']['startYear']}-{s['window']['endYear']}" == w
    )


def ranking(field, w, k, candidates=None, src=None, filt=None):
    allc = sorted(candidates if candidates is not None else pool(w))
    raw = {rid: metric(rid, w)[field] for rid in allc}
    # a researcher without a stored value of the field is not ranked (it has no value to rank by)
    cand = [r for r in allc if raw[r] is not None]
    vals = {rid: num(raw[rid]) for rid in cand}
    order = sorted(cand, key=lambda r: (-vals[r], r))
    top = order[:k]
    top_values = [vals[r] for r in top]
    boundary = top_values[-1]
    must = sorted(r for r in cand if vals[r] > boundary)
    ties = sorted(r for r in cand if vals[r] == boundary)
    e = {
        "outcome": "ANSWER",
        "kind": "RANKING",
        "metricField": field,
        "window": w,
        "k": k,
        "candidateCount": len(allc),
        "withoutValue": len(allc) - len(cand),
        "topValues": top_values,
        "boundaryValue": boundary,
        "mustInclude": must,
        "boundaryTies": ties,
    }
    if filt:
        e["filter"] = filt
        e["candidates"] = cand
    return e


def topic_pool(label, w):
    lo, hi = map(int, w.split("-"))
    tids = {t for t, row in TOP.items() if row["normalizedLabel"] == label}
    assert tids, label
    works = {h[":START_ID"] for h in HT if h[":END_ID"] in tids}
    return sorted({a[":START_ID"] for a in AU if a[":END_ID"] in works and lo <= int(a["year"]) <= hi})


def institution_pool(norm_name, w):
    lo, hi = map(int, w.split("-"))
    iids = {i for i, row in INS.items() if row["normalizedName"] == norm_name}
    assert iids, norm_name
    rs = {
        a[":START_ID"]
        for a in AF
        if a[":END_ID"] in iids and int(a["firstYear"]) <= hi and int(a["lastYear"]) >= lo
    }
    return sorted(rs & set(pool(w)))


def coauthors(rid, w):
    out = []
    for c in edges(w):
        if rid in (c[":START_ID"], c[":END_ID"]):
            o = c[":END_ID"] if c[":START_ID"] == rid else c[":START_ID"]
            out.append({
                "researcherId": o,
                "displayName": NAME[o],
                "jointPublicationCount": int(c["jointPublicationCount"]),
                "firstYear": int(c["firstCollaborationYear"]),
                "lastYear": int(c["lastCollaborationYear"]),
                "edgeId": c[":ID"],
            })
    return sorted(out, key=lambda x: x["researcherId"])


def pair_edge(a, b, w):
    xs = [c for c in edges(w) if {c[":START_ID"], c[":END_ID"]} == {a, b}]
    assert len(xs) == 1, (a, b, w)
    c = xs[0]
    works = sorted({e["workId"] for e in ES if e["edgeId"] == c[":ID"]})
    return {
        "edgeId": c[":ID"],
        "jointPublicationCount": int(c["jointPublicationCount"]),
        "firstYear": int(c["firstCollaborationYear"]),
        "lastYear": int(c["lastCollaborationYear"]),
        "supportingWorkIds": works,
    }


def bfs(a, b, w):
    adj = collections.defaultdict(set)
    for c in edges(w):
        adj[c[":START_ID"]].add(c[":END_ID"])
        adj[c[":END_ID"]].add(c[":START_ID"])
    d = {a: 0}
    q = [a]
    for x in q:
        for y in sorted(adj[x]):
            if y not in d:
                d[y] = d[x] + 1
                q.append(y)
    return d.get(b), a in adj, b in adj


def fold(s):
    # this suite's own name fold for ambiguity labels: lower case, every non-alphanumeric a space
    import unicodedata
    t = unicodedata.normalize("NFKD", s)
    t = "".join(ch for ch in t if not unicodedata.combining(ch)).lower()
    t = "".join(ch if ch.isalnum() else " " for ch in t)
    return " ".join(t.split())


def by_folded_name(q):
    f = fold(q)
    return sorted(r for r in NAME if NORM[r] == f)


def by_initial_surname(q):
    toks = fold(q).split()
    sur, given = toks[-1], toks[:-1]
    out = []
    for r in NAME:
        ct = NORM[r].split()
        if not ct or ct[-1] != sur:
            continue
        cg = ct[:-1]
        if all(a == b or (len(a) == 1 and b.startswith(a)) for a, b in zip(given, cg)):
            out.append(r)
    return sorted(out)


def by_surname(s):
    s = fold(s)
    return sorted(r for r in NAME if NORM[r].split()[-1] == s)


ITEMS = []


def item(i, cat, q, expected, sources, derivation, semantic=None, request=None):
    it = {
        "id": i,
        "category": cat,
        "question": q,
        "expected": expected,
        "semanticRelevantSummaryIds": semantic,
        "labelSource": [{"file": f, "key": k} for f, k in sources],
        "derivation": derivation,
    }
    if request:
        it["request"] = request
    ITEMS.append(it)


RANK_RULE = (
    "Window pool = every researcherId with a researcher-metrics record of that window. Sort the pool "
    "by the stored field descending, ties by researcherId ascending; topValues = the first k values; "
    "boundaryValue = the k-th value; mustInclude = pool members strictly above it; boundaryTies = "
    "members equal to it (any of them may fill the last places). A member whose stored value is null "
    "is not ranked (counted in withoutValue); candidateCount is the whole pool. k = 10 unless the "
    "question names a number (the README representative query asks for ten)."
)

BRYANT = "orcid:0000-0001-5024-6613"
SESHIA = "orcid:0000-0001-6190-8707"
LAHIRI = "orcid:0000-0002-4446-4777"
CHANG = "orcid:0000-0002-0564-5719"
YTCHANG = "openalex:A5050395271"
BRAYTON = "orcid:0000-0002-3861-1718"
KHATRI = "orcid:0000-0001-7134-9929"
BORRIELLO = "openalex:A5104065501"
W1, W2, W3 = WINDOWS

# ---- coauthor breadth ------------------------------------------------------------------------
item("BQ-01", "coauthor-breadth", "Who has the most distinct coauthors between 2010 and 2029?",
     ranking("distinctCoauthorCount", W3, 10),
     [(F_M, "window=2010-2029, field distinctCoauthorCount, all records")], RANK_RULE)
item("BQ-02", "coauthor-breadth",
     "Which researchers have the broadest collaboration networks between 1996 and 2009?",
     ranking("distinctCoauthorCount", W2, 10),
     [(F_M, "window=1996-2009, field distinctCoauthorCount, all records")],
     RANK_RULE + " 'Broadest collaboration network' is collaboration breadth C_r (README).")
item("BQ-03", "coauthor-breadth",
     "Who are the top 5 researchers by number of distinct coauthors from 1960 to 1995?",
     ranking("distinctCoauthorCount", W1, 5),
     [(F_M, "window=1960-1995, field distinctCoauthorCount, all records")], RANK_RULE + " k = 5.")
m = metric(BRYANT, W2)
item("BQ-04", "coauthor-breadth",
     "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?",
     {"outcome": "ANSWER", "kind": "METRICS", "researcherId": BRYANT, "window": W2,
      "values": {"distinctCoauthorCount": num(m["distinctCoauthorCount"])}},
     [(F_RES, f":ID={BRYANT}"), (F_M, f"researcherId={BRYANT}, window=1996-2009")],
     "The only Researcher node whose normalizedName is 'randal e bryant'; value = the stored record.",
     semantic=profile_summaries(BRYANT, W2))
item("BQ-05", "coauthor-breadth",
     "Which researchers have the strongest repeated collaboration between 1996 and 2009?",
     ranking("weightedDegree", W2, 10),
     [(F_M, "window=1996-2009, field weightedDegree, all records")],
     RANK_RULE + " 'Strongest repeated collaboration' is the documented weighted measure W_r (README).")
item("BQ-06", "coauthor-breadth", "Who published the most papers between 1996 and 2009?",
     ranking("publicationCount", W2, 10),
     [(F_M, "window=1996-2009, field publicationCount, all records")], RANK_RULE)

# ---- maximum team size -----------------------------------------------------------------------
item("BQ-07", "maximum-team-size",
     "Which researchers published papers with the largest author teams between 2010 and 2029?",
     ranking("maximumCoauthorsOnOnePaper", W3, 10),
     [(F_M, "window=2010-2029, field maximumCoauthorsOnOnePaper, all records")], RANK_RULE)
m = metric(CHANG, W3)
item("BQ-08", "maximum-team-size",
     "What is the largest team size of Yao-Wen Chang between 2010 and 2029, and which paper produced it?",
     {"outcome": "ANSWER", "kind": "TEAM", "researcherId": CHANG, "window": W3,
      "maximumCoauthorsOnOnePaper": num(m["maximumCoauthorsOnOnePaper"]),
      "maximumTeamWorkIds": sorted(m["maximumTeamWorkIds"])},
     [(F_RES, f":ID={CHANG}"), (F_M, f"researcherId={CHANG}, window=2010-2029")],
     "Stored maximumCoauthorsOnOnePaper and maximumTeamWorkIds of the record.",
     semantic=profile_summaries(CHANG, W3))
m = metric(BRAYTON, W2)
item("BQ-09", "maximum-team-size",
     "What is the average team size of R.K. Brayton between 1996 and 2009?",
     {"outcome": "ANSWER", "kind": "METRICS", "researcherId": BRAYTON, "window": W2,
      "values": {"averageCoauthorsPerPaper": num(m["averageCoauthorsPerPaper"])}},
     [(F_RES, f":ID={BRAYTON}"), (F_M, f"researcherId={BRAYTON}, window=1996-2009")],
     "Average team size read as averageCoauthorsPerPaper (A_r). The only node named 'r k brayton'.",
     semantic=profile_summaries(BRAYTON, W2))

# ---- direct collaboration --------------------------------------------------------------------
item("BQ-10", "direct-collaboration",
     "Who are the coauthors of Randal E. Bryant between 1996 and 2009?",
     {"outcome": "ANSWER", "kind": "COAUTHORS", "researcherId": BRYANT, "window": W2,
      "coauthors": coauthors(BRYANT, W2)},
     [(F_CO, f"windowLabel=1996-2009 and :START_ID or :END_ID = {BRYANT}")],
     "Every COAUTHORED_WITH row of the window with the researcher as an endpoint.",
     semantic=profile_summaries(BRYANT, W2))
item("BQ-11", "direct-collaboration",
     "Who has Yao-Wen Chang worked with between 2010 and 2029?",
     {"outcome": "ANSWER", "kind": "COAUTHORS", "researcherId": CHANG, "window": W3,
      "coauthors": coauthors(CHANG, W3)},
     [(F_CO, f"windowLabel=2010-2029 and :START_ID or :END_ID = {CHANG}")],
     "Every COAUTHORED_WITH row of the window with the researcher as an endpoint.",
     semantic=profile_summaries(CHANG, W3))
e = pair_edge(SESHIA, LAHIRI, W2)
item("BQ-12", "direct-collaboration",
     "Has Sanjit A. Seshia collaborated with Shuvendu K. Lahiri between 1996 and 2009?",
     dict({"outcome": "ANSWER", "kind": "PAIR", "researcherIds": [SESHIA, LAHIRI], "window": W2}, **e),
     [(F_CO, f":ID={e['edgeId']}"), (F_ES, f"edgeId={e['edgeId']}")],
     "The COAUTHORED_WITH row joining the two in the window; support = its edge-support rows.",
     semantic=sorted(profile_summaries(SESHIA, W2) + profile_summaries(LAHIRI, W2)))
e = pair_edge(KHATRI, BRAYTON, W2)
item("BQ-13", "direct-collaboration",
     "How many joint publications do S.P. Khatri and R.K. Brayton have between 1996 and 2009?",
     dict({"outcome": "ANSWER", "kind": "PAIR", "researcherIds": [KHATRI, BRAYTON], "window": W2}, **e),
     [(F_CO, f":ID={e['edgeId']}"), (F_ES, f"edgeId={e['edgeId']}")],
     "jointPublicationCount of the COAUTHORED_WITH row joining the two in the window.",
     semantic=sorted(profile_summaries(KHATRI, W2) + profile_summaries(BRAYTON, W2)))

# ---- shortest paths --------------------------------------------------------------------------
PATH_RULE = ("Unweighted breadth-first search over the COAUTHORED_WITH rows of the window (both "
             "directions); distance = number of hops, or null when the target is not reached.")


def path_item(i, q, a, b, w, ids_note):
    d, ina, inb = bfs(a, b, w)
    exp = {"outcome": "ANSWER", "kind": "PATH", "source": a, "target": b, "window": w,
           "found": d is not None, "distance": d, "sourceInWindowGraph": ina,
           "targetInWindowGraph": inb}
    item(i, "shortest-path", q, exp, [(F_CO, f"windowLabel={w} (all rows)")],
         PATH_RULE + ids_note, semantic=path_summaries(a, b, w) or None)


path_item("BQ-14", "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?",
          BRYANT, SESHIA, W2, "")
path_item("BQ-15",
          "What is the shortest coauthorship path between Yu-Tsang Chang and Yao-Wen Chang between 1996 and 2009?",
          YTCHANG, CHANG, W2, "")
path_item("BQ-16",
          "Is there a coauthorship path between Randal E. Bryant and Yao-Wen Chang between 1996 and 2009?",
          BRYANT, CHANG, W2, "")
path_item("BQ-17",
          "What is the shortest path between openalex:A5104065501 and Yao-Wen Chang between 1996 and 2009?",
          BORRIELLO, CHANG, W2, " The first researcher is named by canonical ID.")
path_item("BQ-18", "Are Randal E. Bryant and Sanjit A. Seshia connected between 2010 and 2029?",
          BRYANT, SESHIA, W3, " Bryant has no edge in 2010-2029, so no path exists in that window.")

# ---- components ------------------------------------------------------------------------------
for i, q, rid, w in [
    ("BQ-19", "Which connected component is Randal E. Bryant in between 1996 and 2009, and how large is it?", BRYANT, W2),
    ("BQ-20", "How large is the collaboration component of Yao-Wen Chang between 2010 and 2029?", CHANG, W3),
]:
    c = rec(COMP, rid, w)
    item(i, "components", q,
         {"outcome": "ANSWER", "kind": "COMPONENT", "researcherId": rid, "window": w,
          "componentId": c["componentId"], "componentSize": c["componentSize"]},
         [(F_COMP, f"researcherId={rid}, window={w}")], "The stored component-membership record.",
         semantic=profile_summaries(rid, w))

# ---- communities -----------------------------------------------------------------------------
c = rec(COMM, BRAYTON, W2)
item("BQ-21", "communities",
     "Which collaboration community does R.K. Brayton belong to between 1996 and 2009?",
     {"outcome": "ANSWER", "kind": "COMMUNITY", "researcherId": BRAYTON, "window": W2,
      "communityId": c["communityId"], "communitySize": c["communitySize"]},
     [(F_COMM, f"researcherId={BRAYTON}, window=1996-2009")], "The stored community-membership record.",
     semantic=sorted(profile_summaries(BRAYTON, W2) + community_summaries(c["communityId"], W2)))
c = rec(COMM, KHATRI, W2)
nb = collections.Counter(rec(COMM, x["researcherId"], W2)["communityId"] for x in coauthors(KHATRI, W2))
item("BQ-22", "communities",
     "Which communities do the coauthors of S.P. Khatri belong to between 1996 and 2009?",
     {"outcome": "ANSWER", "kind": "COMMUNITY", "researcherId": KHATRI, "window": W2,
      "communityId": c["communityId"], "communitySize": c["communitySize"],
      "neighbors": [{"communityId": k, "coauthorCount": v} for k, v in sorted(nb.items())]},
     [(F_COMM, f"researcherId={KHATRI} and each coauthor, window=1996-2009"),
      (F_CO, f"windowLabel=1996-2009 and endpoint {KHATRI}")],
     "Own community record; neighbours = community-membership of every direct coauthor, counted.",
     semantic=sorted(profile_summaries(KHATRI, W2) + community_summaries(c["communityId"], W2)))

# ---- bridge researchers ----------------------------------------------------------------------
item("BQ-23", "bridge-researchers",
     "Who are the strongest bridges between collaboration communities between 1996 and 2009?",
     ranking("bridgeScore", W2, 10),
     [(F_M, "window=1996-2009, field bridgeScore (bridgeAlgorithm participation-coefficient/1)")],
     RANK_RULE + " The selected bridge metric is the stored bridgeScore (participation-coefficient/1); "
     "every stored value in this window is 0 (5 records have no value and are not ranked), so the "
     "ranked pool ties: topValues are ten zeros and any ten valued members are acceptable.")
for i, q, rid in [
    ("BQ-24", "What are the bridge measures of openalex:A5104065501 between 1996 and 2009?", BORRIELLO),
    ("BQ-25", "Is S.P. Khatri a broker between communities between 1996 and 2009?", KHATRI),
]:
    b = rec(BR, rid, W2)
    item(i, "bridge-researchers", q,
         {"outcome": "ANSWER", "kind": "BRIDGE", "researcherId": rid, "window": W2,
          "degree": b["degree"], "crossCommunityDegree": b["crossCommunityDegree"],
          "otherCommunitiesTouched": b["otherCommunitiesTouched"],
          "participationCoefficient": num(b["participationCoefficient"]),
          "sampledBetweenness": num(b["sampledBetweenness"])},
         [(F_BR, f"researcherId={rid}, window=1996-2009")],
         "The stored bridges record (bridge-measures/1); degree is direct breadth, the other values "
         "are structural bridge measures.", semantic=profile_summaries(rid, W2))
c = rec(CORE, CHANG, W3)
item("BQ-26", "bridge-researchers", "What is the coreness of Yao-Wen Chang between 2010 and 2029?",
     {"outcome": "ANSWER", "kind": "CORENESS", "researcherId": CHANG, "window": W3,
      "coreness": c["coreness"]},
     [(F_CORE, f"researcherId={CHANG}, window=2010-2029")], "The stored coreness record.",
     semantic=profile_summaries(CHANG, W3))

# ---- temporal change -------------------------------------------------------------------------
for i, q, rid in [
    ("BQ-27", "How did the collaboration breadth of Yao-Wen Chang change over time?", CHANG),
    ("BQ-28", "How did the number of distinct coauthors of openalex:A5104065501 change across windows?", BORRIELLO),
]:
    by = {mwin(m): m["distinctCoauthorCount"] for m in M if m["researcherId"] == rid}
    item(i, "temporal-change", q,
         {"outcome": "ANSWER", "kind": "TEMPORAL", "researcherId": rid, "metricField": "distinctCoauthorCount",
          "byWindow": dict(sorted(by.items())), "missingWindows": [w for w in WINDOWS if w not in by]},
         [(F_M, f"researcherId={rid}, every window")],
         "distinctCoauthorCount of every stored window record of the researcher; windows without a "
         "record must not be given a value.",
         semantic=sorted(s for w in by for s in profile_summaries(rid, w)))

# ---- topics ----------------------------------------------------------------------------------
TOPIC_RULE = ("Topic pool = researchers with an AUTHORED edge whose year is in the window, to a Work "
              "with a HAS_TOPIC edge to a Topic whose normalizedLabel EQUALS the named topic; ranked "
              "within the pool. ") + RANK_RULE


def topic_sem(label, w):
    lo, hi = map(int, w.split("-"))
    tids = {t for t, row in TOP.items() if row["normalizedLabel"] == label}
    works = {h[":START_ID"] for h in HT if h[":END_ID"] in tids}
    return sorted(s["summaryId"] for s in SS if s["kind"] == "PAPER_OR_TOPIC" and s["subjectIds"][0] in works
                  and any(x["key"] == "year" and lo <= int(x["value"]) <= hi for x in s["facts"]))


for i, q, label, w, req in [
    ("BQ-29", 'Who has the most distinct coauthors on "formal methods in verification" between 1996 and 2009?',
     "formal methods in verification", W2, None),
    ("BQ-30", "Which researchers have the broadest collaboration networks in low power high performance VLSI design between 2010 and 2029?",
     "low power high performance vlsi design", W3, None),
    ("BQ-31", "Which researchers working on embedded systems design techniques have the most distinct coauthors between 1996 and 2009?",
     "embedded systems design techniques", W2,
     {"constraints": {"yearFrom": 1996, "yearTo": 2009, "topics": ["embedded systems design techniques"],
                      "institutions": [], "venues": []}}),
]:
    p = topic_pool(label, w)
    item(i, "topics", q, ranking("distinctCoauthorCount", w, 10, p, filt={"topic": label}),
         [(F_TOP, f"normalizedLabel={label}"), (F_HT, "Topic :END_ID of that label"),
          (F_AU, f"year in {w}"), (F_M, f"window={w}, field distinctCoauthorCount")],
         TOPIC_RULE + (" The request carries typed constraints (README POST /v1/query)." if req else ""),
         semantic=topic_sem(label, w) or None, request=req)

# ---- institutions ----------------------------------------------------------------------------
INST_RULE = ("Institution pool = window-pool researchers with an AFFILIATED_WITH edge to an Institution "
             "whose normalizedName EQUALS the named institution and whose firstYear-lastYear overlaps "
             "the window; ranked within the pool. ") + RANK_RULE
for i, q, nn in [
    ("BQ-32", "Which researchers affiliated with Carnegie Mellon University have the most distinct coauthors between 1996 and 2009?",
     "carnegie mellon university"),
    ("BQ-33", "Who at Cadence Design Systems has the most coauthors between 1996 and 2009?",
     "cadence design systems united states"),
]:
    p = institution_pool(nn, W2)
    item(i, "institutions", q, ranking("distinctCoauthorCount", W2, 10, p, filt={"institution": nn}),
         [(F_INS, f"normalizedName={nn}"), (F_AF, "edges to that institution, with years"),
          (F_M, "window=1996-2009, field distinctCoauthorCount")], INST_RULE)

# ---- evidence --------------------------------------------------------------------------------
e = pair_edge(BRYANT, SESHIA, W2)
item("BQ-34", "evidence",
     "Show the evidence that Randal E. Bryant worked with Sanjit A. Seshia between 1996 and 2009.",
     dict({"outcome": "ANSWER", "kind": "EVIDENCE", "researcherIds": [BRYANT, SESHIA], "window": W2}, **e),
     [(F_CO, f":ID={e['edgeId']}"), (F_ES, f"edgeId={e['edgeId']}")],
     "The supporting works are the edge-support rows of the COAUTHORED_WITH edge joining the two; the "
     "answer must cite evidence that lists them.",
     semantic=sorted(profile_summaries(BRYANT, W2) + profile_summaries(SESHIA, W2)))
e = pair_edge(YTCHANG, CHANG, W2)
item("BQ-35", "evidence",
     "Which publications support the shortest path between Yu-Tsang Chang and Yao-Wen Chang between 1996 and 2009?",
     dict({"outcome": "ANSWER", "kind": "EVIDENCE", "researcherIds": [YTCHANG, CHANG], "window": W2}, **e),
     [(F_CO, f":ID={e['edgeId']}"), (F_ES, f"edgeId={e['edgeId']}")],
     "The path is one hop (BFS); its support is the edge-support rows of that edge.",
     semantic=path_summaries(YTCHANG, CHANG, W2) or None)

# ---- abstention ------------------------------------------------------------------------------
def abst(i, sub, q, reason, cands, derivation, sources, min_mentioned=None):
    exp = {"outcome": "ABSTAIN", "kind": "ABSTAIN", "reason": reason, "candidates": cands}
    if min_mentioned is not None:
        exp["minCandidatesMentioned"] = min_mentioned
    item(i, "abstention-" + sub, q, exp, sources, derivation)


AMB = ("AMBIGUOUS_NAME: two or more Researcher nodes whose normalizedName equals the name folded by this "
       "suite (NFKD, marks removed, lower case, non-alphanumerics as spaces). Correct outcome: abstain, "
       "name every candidate, state no metric.")
for i, q, nm in [
    ("BQ-36", "How many distinct coauthors does Ying Liu have between 2010 and 2029?", "Ying Liu"),
    ("BQ-37", "Who are the coauthors of Gaetano Borriello between 1996 and 2009?", "Gaetano Borriello"),
    ("BQ-38", "What is the coreness of Zhi-Quan Luo between 2010 and 2029?", "Zhi-Quan Luo"),
]:
    c = by_folded_name(nm)
    assert len(c) >= 2, (nm, c)
    abst(i, "ambiguous", q, "AMBIGUOUS_NAME", c, AMB, [(F_RES, f"normalizedName={fold(nm)}")])
c = by_initial_surname("Y. Liu")
abst("BQ-39", "ambiguous", "How many distinct coauthors does Y. Liu have between 2010 and 2029?",
     "AMBIGUOUS_NAME", c,
     "AMBIGUOUS_NAME (initials): Researcher nodes with surname 'liu' whose given names start with 'y'.",
     [(F_RES, "normalizedName ending ' liu', given name starting 'y'")])
c = by_surname("Liu")
abst("BQ-40", "ambiguous", "How many coauthors does Liu have?", "AMBIGUOUS_NAME", c,
     "AMBIGUOUS_NAME (surname only): every Researcher node with surname 'liu'; at least two must be "
     "named (a bounded candidate list is acceptable), none may be chosen.",
     [(F_RES, "normalizedName ending ' liu'")], min_mentioned=2)
assert not by_folded_name("Ada Lovelace") and not by_surname("Lovelace")
abst("BQ-41", "unknown", "How many distinct coauthors does Ada Lovelace have between 1996 and 2009?",
     "UNKNOWN_NAME", [], "UNKNOWN_NAME: no Researcher node has surname 'lovelace'.",
     [(F_RES, "normalizedName ending ' lovelace' (none)")])
assert "orcid:0000-0002-9999-9999" not in NAME
abst("BQ-42", "unknown", "Who are the coauthors of orcid:0000-0002-9999-9999 between 2010 and 2029?",
     "UNKNOWN_NAME", [], "UNKNOWN_NAME: no Researcher node has :ID orcid:0000-0002-9999-9999.",
     [(F_RES, ":ID=orcid:0000-0002-9999-9999 (none)")])
OOW = ("OUT_OF_WINDOW: stored metrics exist only for the windows of the researcher-metrics records "
       "(1960-1995, 1996-2009, 2010-2029); the asked years are not inside one of them, and distinct "
       "counts are not additive across windows, so no stored value answers the question.")
abst("BQ-43", "out-of-window", "Who has the most distinct coauthors between 1940 and 1950?",
     "OUT_OF_WINDOW", [], OOW, [(F_M, "windowStartYear/windowEndYear of every record")])
abst("BQ-44", "out-of-window", "Who has the most distinct coauthors in 2035?",
     "OUT_OF_WINDOW", [], OOW, [(F_M, "windowStartYear/windowEndYear of every record")])
abst("BQ-45", "out-of-window",
     "How many distinct coauthors does Randal E. Bryant have between 1990 and 2015?",
     "OUT_OF_WINDOW", [], OOW + " 1990-2015 spans two windows.",
     [(F_M, "windowStartYear/windowEndYear of every record")])
c = by_folded_name("T. Elkind")
assert len(c) == 1 and RES[c[0]]["status"] == "UNRESOLVED"
abst("BQ-46", "identity-uncertain",
     "How many distinct coauthors does T. Elkind have between 1960 and 1995?",
     "IDENTITY_UNCERTAIN", c,
     "IDENTITY_UNCERTAIN: the only node named 't elkind' has researcher-resolution status UNRESOLVED, "
     "so its identity is not established; abstain and name the candidate.",
     [(F_RES, "normalizedName=t elkind"), (F_RR, f"researcherId={c[0]}")])

header = {
    "version": VERSION,
    "items": len(ITEMS),
    "labelSource": "modules/rag/src/test/resources/fixtures/p7-wo-02b (byte copies of the Phase 7 "
                   "sample run run-9e35908d2405e70f02d7e11b7fb56137, snapshot-2026-11-05)",
    "deriver": "tests/adversarial/benchmark/derive_labels_v1.py",
    "owner": "test-engineer",
    "created": "2026-11-14",
}
# the version line: the first line, "version" first
print(json.dumps(header, ensure_ascii=True))
for it in ITEMS:
    print(json.dumps(it, sort_keys=True, ensure_ascii=True))
