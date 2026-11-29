#!/usr/bin/env python3
"""Builds the real-question set of Experiment G (p17-g-elasticity) from the loaded Phase 7 sample
run (owner: experiment-engineer; rule experiment-queryset-p17g/1). Offline: reads two committed
files, writes one JSON document to stdout (or --out, create-only). Deterministic: the same input
bytes give the same output bytes.

Input (the Neptune bulk-load CSVs of the only run loaded in the course stack,
run-9e35908d2405e70f02d7e11b7fb56137, snapshot-2026-11-05; byte copies, see
modules/storage/src/test/resources/fixtures/SOURCE.txt):
  <fixture>/neptune/Researcher/part-00000.csv       :ID, displayName, normalizedName, ...
  <fixture>/neptune/COAUTHORED_WITH/part-00000.csv  :START_ID, :END_ID, windowLabel, ...

Rule experiment-queryset-p17g/1:
  1. The first question is the known answerable smoke question (Randal E. Bryant,
     orcid:0000-0001-5024-6613, 1996-2009, no topic; scripts/test/smoke-local.sh, docs/demo-script.md D1).
  2. Then researchers whose normalizedName is unique among all Researcher rows (so the name names
     one node) and who have at least --min-coauthors distinct coauthors on COAUTHORED_WITH edges of
     window 1996-2009, ordered by that count (descending), then by node ID (ascending).
  3. Take the first --count questions in that order (Bryant included). Each question is
     "Who are the coauthors of <displayName> between 1996 and 2009?", yearFrom 1996, yearTo 2009,
     no topic constraint.
The output names the input paths and their sha256, so the set is pinned by its own sha256 in the
manifest and its inputs by theirs.
"""

import argparse
import csv
import hashlib
import json
import os
import sys

RULE = "experiment-queryset-p17g/1"
RUN_ID = "run-9e35908d2405e70f02d7e11b7fb56137"
FIXTURE = "modules/storage/src/test/resources/fixtures/p7-wo-02b/" + RUN_ID
KNOWN_NODE = "orcid:0000-0001-5024-6613"
WINDOW = "1996-2009"
YEAR_FROM, YEAR_TO = 1996, 2009
REPO = os.path.realpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        h.update(f.read())
    return h.hexdigest()


def read_csv(path):
    with open(path, "r", encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def build(researchers_csv, coauthors_csv, count=12, min_coauthors=4, known=KNOWN_NODE):
    people = read_csv(researchers_csv)
    edges = read_csv(coauthors_csv)
    by_id = {}
    names = {}
    for r in people:
        by_id[r[":ID"]] = r
        names[r["normalizedName:String"]] = names.get(r["normalizedName:String"], 0) + 1
    co = {}
    for e in edges:
        if e["windowLabel:String"] != WINDOW:
            continue
        a, b = e[":START_ID"], e[":END_ID"]
        if a == b:
            continue
        co.setdefault(a, set()).add(b)
        co.setdefault(b, set()).add(a)
    if known not in by_id:
        raise SystemExit("the known node %s is not a Researcher row" % known)
    ranked = sorted((rid for rid in by_id
                     if rid != known and names[by_id[rid]["normalizedName:String"]] == 1
                     and len(co.get(rid, ())) >= min_coauthors),
                    key=lambda rid: (-len(co.get(rid, ())), rid))
    chosen = [known] + ranked
    if len(chosen) < count:
        raise SystemExit("only %d researchers satisfy the rule; %d asked" % (len(chosen), count))
    queries = []
    for i, rid in enumerate(chosen[:count]):
        name = by_id[rid]["displayName:String"]
        queries.append({"id": "g-%02d" % (i + 1), "kind": "graph-style", "subject": name, "subjectId": rid,
                        "question": "Who are the coauthors of %s between %d and %d?" % (name, YEAR_FROM, YEAR_TO),
                        "yearFrom": YEAR_FROM, "yearTo": YEAR_TO,
                        "coauthors1996to2009": len(co.get(rid, ())),
                        "nameUniqueInRun": names[by_id[rid]["normalizedName:String"]] == 1})
    return {"schema": "experiment-queryset-v1", "rule": RULE, "servedRun": RUN_ID, "snapshot": "snapshot-2026-11-05",
            "selection": "known smoke question first; then researchers with a unique normalizedName and at least %d "
                         "distinct coauthors on COAUTHORED_WITH edges of window %s, by that count descending then node "
                         "ID; first %d" % (min_coauthors, WINDOW, count),
            "candidatesSatisfyingRule": len(chosen), "researcherRows": len(people),
            "queries": queries}


def main(argv):
    p = argparse.ArgumentParser()
    p.add_argument("--fixture", default=FIXTURE, help="repository-relative fixture run directory")
    p.add_argument("--count", type=int, default=12)
    p.add_argument("--min-coauthors", type=int, default=4)
    p.add_argument("--out", help="create-only output path (default stdout)")
    a = p.parse_args(argv)
    rel_r = a.fixture + "/neptune/Researcher/part-00000.csv"
    rel_c = a.fixture + "/neptune/COAUTHORED_WITH/part-00000.csv"
    path_r, path_c = os.path.join(REPO, rel_r), os.path.join(REPO, rel_c)
    doc = build(path_r, path_c, a.count, a.min_coauthors)
    doc["source"] = {"researchers": {"path": rel_r, "sha256": sha256_file(path_r)},
                     "coauthoredWith": {"path": rel_c, "sha256": sha256_file(path_c)},
                     "builder": "experiments/p17-g-elasticity/build_queryset.py"}
    text = json.dumps(doc, indent=2, sort_keys=True, ensure_ascii=False) + "\n"
    if a.out:
        fd = os.open(a.out, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(text)
    else:
        sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
