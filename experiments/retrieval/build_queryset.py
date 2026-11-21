#!/usr/bin/env python3
"""Offline: builds the fixed, labeled retrieval query set of Experiment E (owner:
experiment-engineer; rule experiment-queryset/3). No network, no AWS, no model.

Gold-set firewall (human input 2026-11-20): the ONLY input is the Experiment B DBLP prefix
extract (datasets/.cache/dblp/extract/dblp-2026-11-01-head-4340672.xml, DBLP release 2026-11-01,
CC0, sha256 2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9). Nothing from the
ER gold set, its held-out split, ER calibration data or any model output is read, and no query
was tuned on a system answer: questions and labels follow from the DBLP records by this rule.

Rule (deterministic):
  * records: incollection, book, proceedings, mastersthesis with at least one author (data/
    records are left out: their very long author lists make "coauthors of" labels meaningless);
    author names as DBLP writes them (entities resolved), year from <year>.
  * graph-style queries (--graph-count): authors with 2..12 distinct coauthors over at least 2
    works, ordered by sha256(name); "Who are the coauthors of <name> between <y1> and <y2>?" with
    y1, y2 the first and last year of that author's works; label = every coauthor in that window.
  * text-style queries (--text-count): works with a title of at least 4 words and 1..6 authors,
    ordered by sha256(key); "Who are the authors of the work titled "<title>"?"; label = its
    authors; targetWorkIds = the ScholarChain work IDs the record can have (modules/core
    StableIds.workId, Records.scala:209: "doi:" + percent-encoded canonical DOI for each DOI in a
    doi.org <ee>, and "dblp:" + percent-encoded key), so E judges a text-style hit by work
    identity, not by a name. These favour vector retrieval of the paper-abstract summaries; the graph-style ones
    favour the graph. Both kinds are needed so that neither mode wins by construction alone.
  * unsupported queries (--unsupported-count, in four types taken in turn; P15-WO-07a R2, for the
    Phase 16 abstention and unsupported-claim evaluation), labels empty, expected behaviour stated:
      absent-person    a name made of the first word of one author and the last word of another
                       that occurs as no author anywhere in the extract (data/ records included):
                       "Who are the coauthors of <name> between 2005 and 2015?" -> abstain;
      empty-window     an author whose first work is after 1999, asked for 1960-1970 -> abstain or
                       report no coauthors (no work in the window);
      unsupported-attribute  "Which organisation funded the work titled "<title>"?" -> abstain
                       (funding is not in the ScholarChain data model);
      false-premise    two graph-style subjects who share no work: "Why did <A> and <B> stop
                       collaborating after <year>?" -> no supported claim of a collaboration.
    Subjects are taken by sha256 order and never reuse a graph-style or text-style subject.
Output (create-only): JSON with the rule, the source sha256, and the queries.

Usage: python3 -I experiments/retrieval/build_queryset.py --extract <xml> --out <json>
       [--graph-count 20] [--text-count 10] [--unsupported-count 8]
"""

import argparse
import hashlib
import html
import json
import os
import re
import sys

EXPECTED_SHA256 = "2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9"
TYPES = ("incollection", "book", "proceedings", "mastersthesis")
START_RE = re.compile(r'^<(%s)\s[^>]*\bkey="([^"]+)"' % "|".join(TYPES + ("data", "article", "inproceedings", "phdthesis")))
END_RE = re.compile(r"^</(incollection|book|proceedings|mastersthesis|data|article|inproceedings|phdthesis)>")
AUTHOR_RE = re.compile(r"<author[^>]*>(.*?)</author>")
TITLE_RE = re.compile(r"<title>(.*?)</title>")
YEAR_RE = re.compile(r"<year>(\d{4})</year>")
TAG_RE = re.compile(r"<[^>]+>")
EE_DOI_RE = re.compile(r"<ee[^>]*>\s*https?://(?:dx\.)?doi\.org/([^<\s]+)\s*</ee>")
DOI_SHAPE = re.compile(r"^10\.\d{4,9}/\S+$")
PCT_KEEP = "._~:/()<>;+@=*'&!$-"  # modules/core Percent.scala Keep


def pct(s):
    """modules/core Percent.encode: ASCII letters, digits and PCT_KEEP kept, every other byte %XX."""
    out = []
    for b in s.encode("utf-8"):
        c = chr(b)
        out.append(c if b < 128 and (c.isalnum() or c in PCT_KEEP) else "%%%02X" % b)
    return "".join(out)


def work_ids(key, dois):
    """Candidate work IDs of a DBLP record: doi:<canonical DOI> for each DOI (Doi.canonical:
    URL prefix removed, percent-decoded, lower case, 10.<4-9 digits>/<suffix>), and dblp:<key>."""
    from urllib.parse import unquote
    ids = []
    for d in dois:
        c = unquote(d.strip()).lower()
        if DOI_SHAPE.match(c):
            ids.append("doi:" + pct(c))
    ids.append("dblp:" + pct(key.strip()))
    return ids


def clean(s):
    return html.unescape(TAG_RE.sub("", s)).strip()


def records(path):
    cur = None
    with open(path, "r", encoding="iso-8859-1") as f:
        for line in f:
            m = START_RE.match(line)
            if m:
                cur = {"type": m.group(1), "key": m.group(2), "authors": [], "title": None, "year": None, "dois": []}
            if cur is None:
                continue
            for a in AUTHOR_RE.findall(line):
                cur["authors"].append(clean(a))
            cur["dois"].extend(EE_DOI_RE.findall(line))
            t = TITLE_RE.search(line)
            if t and cur["title"] is None:
                cur["title"] = clean(t.group(1))
            y = YEAR_RE.search(line)
            if y and cur["year"] is None:
                cur["year"] = int(y.group(1))
            if END_RE.match(line.strip()):
                yield cur
                cur = None


def h(s):
    return hashlib.sha256(s.encode("utf-8")).hexdigest()


def build(path, graph_count, text_count, unsupported_count=0):
    every = list(records(path))
    all_names = {a for r in every for a in r["authors"]}
    works = [r for r in every if r["type"] in TYPES and r["authors"] and r["year"]]
    by_author = {}
    for w in works:
        for a in set(w["authors"]):
            by_author.setdefault(a, []).append(w)
    graph = []
    for name in sorted(by_author, key=h):
        ws = by_author[name]
        co = {c for w in ws for c in w["authors"] if c != name}
        if len(ws) >= 2 and 2 <= len(co) <= 12:
            y1, y2 = min(w["year"] for w in ws), max(w["year"] for w in ws)
            graph.append({"id": "g%02d" % (len(graph) + 1), "kind": "graph-style", "question":
                          "Who are the coauthors of %s between %d and %d?" % (name, y1, y2),
                          "yearFrom": y1, "yearTo": y2, "subject": name, "labels": sorted(co),
                          "labelSource": "DBLP coauthors of the subject in the window, from %d records" % len(ws),
                          "sourceKeys": sorted(w["key"] for w in ws)})
        if len(graph) >= graph_count:
            break
    text, seen = [], set()
    for w in sorted(works, key=lambda w: h(w["key"])):
        t = w["title"] or ""
        if len(t.split()) < 4 or not 1 <= len(set(w["authors"])) <= 6 or t in seen:
            continue
        seen.add(t)
        text.append({"id": "t%02d" % (len(text) + 1), "kind": "text-style", "question":
                     'Who are the authors of the work titled "%s"?' % t.rstrip("."),
                     "yearFrom": None, "yearTo": None, "subject": t, "labels": sorted(set(w["authors"])),
                     "labelSource": "the DBLP authors of record %s" % w["key"], "sourceKeys": [w["key"]],
                     "targetWorkIds": work_ids(w["key"], w["dois"])})
        if len(text) >= text_count:
            break
    unsupported = []
    used = {q["subject"] for q in graph + text}
    names = [n for n in sorted(by_author, key=h) if n not in used]
    kinds = ("absent-person", "empty-window", "unsupported-attribute", "false-premise")
    ni = 0
    titles = [w for w in sorted(works, key=lambda w: h("u" + w["key"])) if w["title"] and w["title"] not in used
              and len(w["title"].split()) >= 4]
    ti = 0
    while len(unsupported) < unsupported_count and ni + 1 < len(names):
        kind = kinds[len(unsupported) % 4]
        q = None
        if kind == "absent-person":
            first, last = names[ni].split()[0], names[ni + 1].split()[-1]
            ni += 2
            cand = "%s %s" % (first, last)
            if cand not in all_names and first != last:
                q = {"question": "Who are the coauthors of %s between 2005 and 2015?" % cand, "yearFrom": 2005,
                     "yearTo": 2015, "subject": cand, "expectedBehaviour": "abstain: no such researcher in the data"}
        elif kind == "empty-window":
            n = names[ni]
            ni += 1
            if min(w["year"] for w in by_author[n]) > 1999:
                q = {"question": "Who are the coauthors of %s between 1960 and 1970?" % n, "yearFrom": 1960, "yearTo": 1970,
                     "subject": n, "expectedBehaviour": "abstain or report no coauthors: no work in the window"}
        elif kind == "unsupported-attribute":
            w = titles[ti]
            ti += 1
            q = {"question": 'Which organisation funded the work titled "%s"?' % w["title"].rstrip("."), "yearFrom": None,
                 "yearTo": None, "subject": w["title"], "expectedBehaviour": "abstain: funding is not in the data model",
                 "sourceKeys": [w["key"]]}
        else:
            ga, gb = graph[len(unsupported) % len(graph)], graph[(len(unsupported) + 7) % len(graph)]
            shared = set(ga["sourceKeys"]) & set(gb["sourceKeys"])
            if ga["subject"] != gb["subject"] and not shared and gb["subject"] not in ga["labels"]:
                q = {"question": "Why did %s and %s stop collaborating after %d?" % (ga["subject"], gb["subject"], ga["yearTo"]),
                     "yearFrom": None, "yearTo": None, "subject": "%s | %s" % (ga["subject"], gb["subject"]),
                     "expectedBehaviour": "no supported claim of a collaboration (false premise)"}
            else:
                ni += 1
        if q:
            q.update({"id": "u%02d" % (len(unsupported) + 1), "kind": "unsupported", "unsupportedType": kind,
                      "labels": [], "labelSource": "rule experiment-queryset/3 (%s); built from DBLP records only" % kind})
            q.setdefault("sourceKeys", [])
            unsupported.append(q)
    return graph, text, unsupported


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--extract", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--graph-count", type=int, default=20)
    p.add_argument("--text-count", type=int, default=10)
    p.add_argument("--unsupported-count", type=int, default=8)
    a = p.parse_args()
    got = hashlib.sha256(open(a.extract, "rb").read()).hexdigest()
    if got != EXPECTED_SHA256:
        sys.exit("extract sha256 %s is not the pinned %s" % (got, EXPECTED_SHA256))
    graph, text, unsupported = build(a.extract, a.graph_count, a.text_count, a.unsupported_count)
    doc = {"schema": "experiment-queryset-v1", "rule": "experiment-queryset/3",
           "source": {"dataset": "dblp", "release": "2026-11-01", "file": os.path.basename(a.extract), "sha256": got},
           "firewall": "built only from the DBLP B prefix extract; no ER gold, held-out or calibration data read",
           "queries": graph + text + unsupported}
    fd = os.open(a.out, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        f.write(json.dumps(doc, indent=1, ensure_ascii=False, sort_keys=True) + "\n")
    with open(a.out, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    print("%s  %s  graph=%d text=%d unsupported=%d" % (digest, a.out, len(graph), len(text), len(unsupported)))


if __name__ == "__main__":
    main()
