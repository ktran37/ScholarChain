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

Rule experiment-queryset/4 (P15-WO-37, Experiment E and D on A's data; B was not run). The ONLY
inputs are the data Experiment A loaded, as staged (bounded-run inputs, checksums re-checked by the
A4 stage, target/experiments/p15-a4-loader-10k-r5-r2/raw-run-01/stage-result.json): the A DBLP
prefix extract (datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml, sha256 A_SHA256) and
the six enrichment samples under datasets/samples/ (ENRICHMENT, each pinned by sha256). No ER gold,
held-out or calibration file and no system answer is read (gold-set firewall). On A's data the
deployed resolver answers a named question only for a researcher it RESOLVES: exactly one EXACT
name match, a usable status (LINKED or UNLINKED; 6,329 of A's 11,702 positions are UNRESOLVED,
target/experiments/p15-a3-spark-10k-r5/raw-run-01/spark/_run-manifest.json disclosures) and a
candidate list that is not cut (modules/rag ResearcherResolver.scala decide; researchers-by-name/1
matches the folded name or the same surname). A name is SAFE when:
  * it is ASCII "Given [Middle] Surname" (SAFE_NAME_RE; no DBLP homonym digits, given name of 2+
    letters), so its fold (rag-name-fold/1, NameFold.scala) is unambiguous;
  * its folded surname token occurs in no other person element (author or editor) of the extract
    and in no word of the enrichment samples. Then no other mention shares any name blocking key
    (NAME_INITIALS, NAME_TOKEN, AFFILIATION_SURNAME, COAUTHOR_CONTEXT all carry the surname;
    modules/hadoop BlockingLogic.scala), so the position has no identity decision (UNLINKED, or
    LINKED by an identifier) and researchers-by-name finds it alone. The rule admits the record of
    the smoke-test pair (reference/mediated/MullennixS08), whose questions passed on 2026-11-22.
Eligible record: year inside one configured window (1996-2009 or 2010-2029; A's DBLP years are
1997-2018), 2..6 distinct authors, every author SAFE. Records ordered by sha256(key); the smoke
record is kept apart as the two controls. Questions (the forms that passed, inside one window,
yearFrom and yearTo = the window bounds):
  * 2 controls (graph-style, control true): the smoke-test questions, verbatim;
  * coauthors (graph-style, form coauthors): "Who are the coauthors of <S> between <W1> and <W2>?",
    S = the record's author first by sha256(name); labels = the record's other authors;
  * connection (graph-style, form connection): "How are <A> and <B> connected between <W1> and
    <W2>?", A and B = the record's first two authors by sha256(name); labels = [A, B];
  * text-style (title, as rule /3, from A's records, every author SAFE): kept for the semantic
    channel (scored by work identity); NO title-lookup operation exists (QueryOperation), so the
    answers are expected to abstain (expectedBehaviour says so);
  * unsupported (Phase 16 abstention measure; labels empty, expectedBehaviour stated):
    absent-person (given name of one SAFE author + surname of another, no such person anywhere:
    NOT_FOUND), empty-window (a SAFE author asked for 1960-1970), unsupported-attribute (funding),
    false-premise (two SAFE authors of different eligible records: separate components).
Every record and subject is used once.

Rule experiment-queryset/5 (P15-WO-37a, review condition C3): rule /4 unchanged, plus up to
--loaded-count text-style questions (form title-loaded, ids v01..) whose target work HAS a vector of
A's served run, so E's vector channel can be scored on works it can retrieve. The only extra input is
a read-only listing of the paper-abstract-v1 index (`aws s3vectors list-vectors --return-metadata`
output, captured by the human under the read-only profile; pinned by --loaded-vectors-sha256): a
vector counts when its metadata runId is A's Spark run (LOADED_RUN) and its metadata workId is one of
an A record's candidate work IDs (work_ids). Works are taken in sha256(workId) order, title of 4+
words, 1..6 authors, record not used by rule /4. Not ER gold. A's local loader outputs
(target/experiments/p15-a4-loader-10k-r5*/raw-run-01: counters, vector-ledger.json counts) do not
list the loaded vectors, so the listing is required.

Usage: python3 -I experiments/retrieval/build_queryset.py --extract <xml> --out <json>
       [--graph-count 20] [--text-count 10] [--unsupported-count 8]
       python3 -I experiments/retrieval/build_queryset.py --rule experiment-queryset/4 --extract <A xml>
       --enrichment-dir datasets/samples --out <json> [--coauthor-count 14] [--connection-count 8]
       [--text-count 4] [--unsupported-count 8]
"""

import argparse
import hashlib
import html
import json
import os
import re
import sys
import unicodedata

EXPECTED_SHA256 = "2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9"
A_SHA256 = "8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280"  # dblp-2026-11-01-head-496732.xml
# the enrichment samples staged with A (bounded-run/course/inputs/; A4-r5-r2 stage-result inputChecksums)
ENRICHMENT = (
    ("openalex/openalex-authors-sample.jsonl", "b13000b6cc6b73b900c3a4bdd9cf2dfd0d8c41b33855f680f95f00e721d4df83"),
    ("openalex/openalex-works-sample.jsonl", "85000b9d01ab4acd4debf793ef480c6746e9c13550d31a72c2d9cd8c04830f75"),
    ("crossref/crossref-works-sample.jsonl", "fff0caf73f83d782535f968a281277b46264e73ccdbe228726720ffe2b035db6"),
    ("orcid/orcid-synthetic-9999-0000-0000-0000.xml", "39e0da7102eabb86e3ad05d54a9866ea90a575f7019662b05c95b9d35d510900"),
    ("orcid/orcid-synthetic-9999-0000-0000-0019.xml", "16a4dd3a305351918b755b2ebed68770480d8720d30b2596df4a7815ddec2419"),
    ("orcid/orcid-synthetic-9999-0000-0000-0027.xml", "7fccf08c04cf15f445735e332f23bab035c83a062a3e3d6b5e417447f101f28e"),
)
RULE_A = "experiment-queryset/4"
RULE_A5 = "experiment-queryset/5"
LOADED_RUN = "run-f0ef773361c316dad065439b2b9875f1"  # A attempt 5's Spark run (A4-r5-r2 stage-result ids.sparkRunId)
WINDOWS = ((1960, 1995), (1996, 2009), (2010, 2029))  # modules/spark/conf/course windows (one window per query)
SAFE_NAME_RE = re.compile(r"^[A-Z][a-z]+(?:-[A-Z][a-z]+)?(?: (?:[A-Z]\.|[A-Z][a-z]+(?:-[A-Z][a-z]+)?))* "
                          r"[A-Z][a-z]+(?:-[A-Z][a-z]+)?$")
SMOKE_KEY = "reference/mediated/MullennixS08"
SMOKE_CONTROLS = (  # verbatim: verification/smoke-after-a4/ course-20261122T002614Z and -002903Z, both answered
    {"id": "c01", "form": "coauthors", "question": "Who are the coauthors of John W. Mullennix between 1996 and 2009?",
     "subject": "John W. Mullennix", "labels": ["Steven E. Stern"]},
    {"id": "c02", "form": "connection",
     "question": "How are John W. Mullennix and Steven E. Stern connected between 1996 and 2009?",
     "subject": "John W. Mullennix | Steven E. Stern", "labels": ["John W. Mullennix", "Steven E. Stern"]},
)
PERSON_RE = re.compile(r"<(?:author|editor)[^>]*>(.*?)</(?:author|editor)>")
_SPECIAL = {"ø": "o", "ł": "l", "đ": "d", "ß": "ss", "æ": "ae", "œ": "oe",
            "þ": "th", "ð": "d", "ı": "i"}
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


def fold_name(raw):
    """rag-name-fold/1 (modules/rag NameFold.normalizeName): homonym suffix removed, `Family, Given`
    reordered, NFKD, marks removed, lower case, the fixed letter map, other non-alphanumerics a
    single separator."""
    s = re.sub(r"\s+[0-9]{4}$", "", (raw or "").strip())
    parts = s.split(",")
    if len(parts) == 2 and parts[0].strip() and parts[1].strip():
        s = parts[1].strip() + " " + parts[0].strip()
    s = "".join(c for c in unicodedata.normalize("NFKD", s) if not unicodedata.combining(c)).lower()
    out, last_space = [], True
    for c in s:
        if c in _SPECIAL:
            out.append(_SPECIAL[c])
            last_space = False
        elif unicodedata.category(c) == "Cf":
            continue
        elif c.isalnum():
            out.append(c)
            last_space = False
        elif not last_space:
            out.append(" ")
            last_space = True
    return "".join(out).strip()


def window_of(year):
    for lo, hi in WINDOWS:
        if lo <= year <= hi:
            return lo, hi
    return None


def _compatible_given(a, b):
    return a == b or (len(a) == 1 and b.startswith(a)) or (len(b) == 1 and a.startswith(b))


def safety(path, enrichment_dir):
    """(records, safe(name) -> bool, surname_counts, enrichment_words): the SAFE rule of /4."""
    every = list(records(path))
    counts = {}
    with open(path, "r", encoding="iso-8859-1") as f:
        for line in f:
            for p in PERSON_RE.findall(line):
                for t in set(fold_name(clean(p)).split()):
                    counts[t] = counts.get(t, 0) + 1
    words = set()
    for rel, want in ENRICHMENT:
        fp = os.path.join(enrichment_dir, rel)
        with open(fp, "rb") as f:
            data = f.read()
        if hashlib.sha256(data).hexdigest() != want:
            raise SystemExit("enrichment sample %s is not the pinned sha256 %s" % (rel, want))
        words |= set(fold_name(data.decode("utf-8", "replace")).split())

    def safe(name):
        toks = fold_name(name).split()
        return (bool(SAFE_NAME_RE.match(name or "")) and len(toks) >= 2 and counts.get(toks[-1], 0) == 1
                and toks[-1] not in words)
    return every, safe, counts, words


def build_a(path, enrichment_dir, coauthor_count=14, connection_count=8, text_count=4, unsupported_count=8):
    """Rule experiment-queryset/4 (module docstring)."""
    every, safe, counts, words = safety(path, enrichment_dir)
    works = [r for r in every if r["type"] in TYPES and r["authors"] and r["year"]]
    eligible = [r for r in sorted(works, key=lambda r: h(r["key"]))
                if window_of(r["year"]) and window_of(r["year"])[0] >= 1996 and 2 <= len(r["authors"]) <= 6
                and len(set(r["authors"])) == len(r["authors"]) and all(safe(a) for a in r["authors"])]
    smoke = [r for r in eligible if r["key"] == SMOKE_KEY]
    if len(smoke) != 1:
        raise SystemExit("the smoke-test record %s is not eligible under rule /4" % SMOKE_KEY)
    pool = [r for r in eligible if r["key"] != SMOKE_KEY]
    graph = []
    for c in SMOKE_CONTROLS:
        graph.append({"id": c["id"], "kind": "graph-style", "form": c["form"], "control": True,
                      "question": c["question"], "yearFrom": 1996, "yearTo": 2009, "subject": c["subject"],
                      "labels": list(c["labels"]), "sourceKeys": [SMOKE_KEY],
                      "labelSource": "smoke-test question answered on A's data on 2026-11-22 (verbatim); "
                                     "labels = the DBLP authors of %s" % SMOKE_KEY})
    used_keys = {SMOKE_KEY}
    used_people = set(smoke[0]["authors"])
    it = iter(pool)
    for form, count in (("coauthors", coauthor_count), ("connection", connection_count)):
        n = 0
        while n < count:
            r = next(it)
            lo, hi = window_of(r["year"])
            by_h = sorted(r["authors"], key=h)
            n += 1
            used_keys.add(r["key"])
            used_people |= set(r["authors"])
            if form == "coauthors":
                s = by_h[0]
                q = {"question": "Who are the coauthors of %s between %d and %d?" % (s, lo, hi), "subject": s,
                     "labels": sorted(a for a in r["authors"] if a != s),
                     "labelSource": "the other DBLP authors of %s (%d); every author SAFE (rule /4)" % (r["key"], r["year"])}
            else:
                x, y = by_h[0], by_h[1]
                q = {"question": "How are %s and %s connected between %d and %d?" % (x, y, lo, hi),
                     "subject": "%s | %s" % (x, y), "labels": sorted([x, y]),
                     "labelSource": "two DBLP authors of %s (%d): coauthors, distance 1; every author SAFE (rule /4)"
                                    % (r["key"], r["year"])}
            q.update({"id": "%s%02d" % ("g" if form == "coauthors" else "p", n), "kind": "graph-style", "form": form,
                      "control": False, "yearFrom": lo, "yearTo": hi, "sourceKeys": [r["key"]]})
            graph.append(q)
    text, seen = [], set()
    for w in sorted(works, key=lambda w: h(w["key"])):
        t = w["title"] or ""
        if (w["key"] in used_keys or len(t.split()) < 4 or not 1 <= len(set(w["authors"])) <= 6 or t in seen
                or not all(safe(a) for a in w["authors"])):
            continue
        seen.add(t)
        used_keys.add(w["key"])
        used_people |= set(w["authors"])
        text.append({"id": "t%02d" % (len(text) + 1), "kind": "text-style", "form": "title",
                     "question": 'Who are the authors of the work titled "%s"?' % t.rstrip("."),
                     "yearFrom": None, "yearTo": None, "subject": t, "labels": sorted(set(w["authors"])),
                     "labelSource": "the DBLP authors of record %s" % w["key"], "sourceKeys": [w["key"]],
                     "targetWorkIds": work_ids(w["key"], w["dois"]),
                     "expectedBehaviour": "likely abstain: no operation looks up a work by its title (QueryOperation); "
                                          "kept to score the semantic channel by work identity (targetLoaded recorded)"})
        if len(text) >= text_count:
            break
    rest = [r for r in pool if r["key"] not in used_keys]
    people = [(a, r) for r in rest for a in sorted(r["authors"], key=h)]
    kinds = ("absent-person", "empty-window", "unsupported-attribute", "false-premise")
    unsupported, pi = [], 0
    while len(unsupported) < unsupported_count:
        kind = kinds[len(unsupported) % 4]
        if kind == "absent-person":
            (a, ra), (b, rb) = people[pi], people[pi + 1]
            pi += 2
            ga, sb = a.split()[0], b.split()[-1]
            cand = "%s %s" % (ga, sb)
            if _compatible_given(fold_name(ga), fold_name(b.split()[0])):
                continue
            lo, hi = window_of(rb["year"])
            q = {"question": "Who are the coauthors of %s between %d and %d?" % (cand, lo, hi), "yearFrom": lo,
                 "yearTo": hi, "subject": cand, "sourceKeys": [],
                 "expectedBehaviour": "abstain: no such researcher in the data (the surname belongs to one other "
                                      "researcher, whose given name is not compatible: NOT_FOUND)"}
        elif kind == "empty-window":
            a, ra = people[pi]
            pi += 1
            q = {"question": "Who are the coauthors of %s between 1960 and 1970?" % a, "yearFrom": 1960, "yearTo": 1970,
                 "subject": a, "sourceKeys": [ra["key"]],
                 "expectedBehaviour": "abstain or report no coauthors: the researcher's only work is from %d" % ra["year"]}
        elif kind == "unsupported-attribute":
            a, ra = people[pi]
            pi += 1
            if len((ra["title"] or "").split()) < 4:
                continue
            q = {"question": 'Which organisation funded the work titled "%s"?' % ra["title"].rstrip("."),
                 "yearFrom": None, "yearTo": None, "subject": ra["title"], "sourceKeys": [ra["key"]],
                 "expectedBehaviour": "abstain: funding is not in the data model"}
        else:
            (a, ra), (b, rb) = people[pi], people[pi + 1]
            pi += 2
            if ra["key"] == rb["key"]:
                continue
            q = {"question": "Why did %s and %s stop collaborating after %d?" % (a, b, ra["year"]), "yearFrom": None,
                 "yearTo": None, "subject": "%s | %s" % (a, b), "sourceKeys": sorted([ra["key"], rb["key"]]),
                 "expectedBehaviour": "no supported claim of a collaboration (false premise: two records with no "
                                      "shared author, so separate components)"}
        q.update({"id": "u%02d" % (len(unsupported) + 1), "kind": "unsupported", "unsupportedType": kind, "labels": [],
                  "labelSource": "rule %s (%s); built from A's DBLP records only" % (RULE_A, kind)})
        unsupported.append(q)
    stats = {"records": len(every), "works": len(works), "eligibleRecords": len(eligible),
             "safeAuthorPositions": sum(1 for r in works for a in r["authors"] if safe(a)),
             "authorPositions": sum(len(r["authors"]) for r in works)}
    return graph, text, unsupported, stats


def loaded_titles(path, listing_path, listing_sha256, used_keys, count, run_id=LOADED_RUN):
    """Rule /5's extra questions (module docstring): text-style, target work loaded."""
    with open(listing_path, "rb") as f:
        data = f.read()
    if hashlib.sha256(data).hexdigest() != listing_sha256:
        raise SystemExit("the vector listing %s is not the pinned sha256 %s" % (listing_path, listing_sha256))
    doc = json.loads(data.decode("utf-8"))
    loaded = {(v.get("metadata") or {}).get("workId") for v in doc.get("vectors", []) or []
              if (v.get("metadata") or {}).get("runId") == run_id}
    loaded.discard(None)
    by_id = {}
    for w in records(path):
        if w["type"] in TYPES and w["authors"] and w["key"] not in used_keys:
            for wid in work_ids(w["key"], w["dois"]):
                if wid in loaded:
                    by_id.setdefault(wid, w)
    out, seen = [], set()
    for wid in sorted(by_id, key=h):
        w = by_id[wid]
        t = w["title"] or ""
        if w["key"] in seen or len(t.split()) < 4 or not 1 <= len(set(w["authors"])) <= 6:
            continue
        seen.add(w["key"])
        out.append({"id": "v%02d" % (len(out) + 1), "kind": "text-style", "form": "title-loaded",
                    "question": 'Who are the authors of the work titled "%s"?' % t.rstrip("."),
                    "yearFrom": None, "yearTo": None, "subject": t, "labels": sorted(set(w["authors"])),
                    "labelSource": "the DBLP authors of record %s; its work %s has a paper-abstract vector of %s "
                                   "(the pinned listing)" % (w["key"], wid, run_id),
                    "sourceKeys": [w["key"]], "targetWorkIds": work_ids(w["key"], w["dois"]), "loadedWorkId": wid,
                    "expectedBehaviour": "likely abstain (no title-lookup operation); the target work IS loaded, so "
                                         "the semantic channel can retrieve it (scored by work identity)"})
        if len(out) >= count:
            break
    return out, {"listingVectors": len(doc.get("vectors", []) or []), "listingVectorsOfRun": len(loaded),
                 "loadedWorksInA": len(by_id)}


def write_out(out, doc):
    fd = os.open(out, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        f.write(json.dumps(doc, indent=1, ensure_ascii=False, sort_keys=True) + "\n")
    with open(out, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def main_a(a):
    got = hashlib.sha256(open(a.extract, "rb").read()).hexdigest()
    if got != A_SHA256:
        sys.exit("extract sha256 %s is not the pinned A extract %s" % (got, A_SHA256))
    graph, text, unsupported, stats = build_a(a.extract, a.enrichment_dir, a.coauthor_count, a.connection_count,
                                              a.text_count, a.unsupported_count)
    rule = RULE_A
    extra = {}
    firewall = ("built only from the DBLP A prefix extract and A's enrichment samples; no ER gold, held-out or "
                "calibration data read")
    if a.rule == RULE_A5:
        used = {k for q in graph + text + unsupported for k in q.get("sourceKeys", [])}
        loaded, lstats = loaded_titles(a.extract, a.loaded_vectors, a.loaded_vectors_sha256, used, a.loaded_count)
        text = text + loaded
        stats = dict(stats, **lstats)
        rule = RULE_A5
        firewall = ("built only from the DBLP A prefix extract, A's enrichment samples and the read-only S3 Vectors "
                    "listing %s (sha256 %s; loader-side vector metadata of the paper-abstract-v1 index, not entity-"
                    "resolution data); no ER gold, held-out or calibration data read"
                    % (a.loaded_vectors, a.loaded_vectors_sha256))
        extra = {"loadedVectors": {"file": os.path.basename(a.loaded_vectors), "path": a.loaded_vectors,
                                   "sha256": a.loaded_vectors_sha256,
                                   "index": "paper-abstract-v1", "runId": LOADED_RUN}}
    doc = {"schema": "experiment-queryset-v1", "rule": rule,
           "source": {"dataset": "dblp", "release": "2026-11-01", "file": os.path.basename(a.extract), "sha256": got,
                      "enrichment": [{"file": rel, "sha256": s} for rel, s in ENRICHMENT],
                      "loadedBy": "Experiment A (snapshot-2026-11-20, Spark run run-f0ef773361c316dad065439b2b9875f1)",
                      **extra},
           "firewall": firewall,
           "selection": stats, "queries": graph + text + unsupported}
    digest = write_out(a.out, doc)
    print("%s  %s  graph=%d text=%d unsupported=%d eligible=%d" % (digest, a.out, len(graph), len(text),
                                                                    len(unsupported), stats["eligibleRecords"]))


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--rule", default="experiment-queryset/3", choices=("experiment-queryset/3", RULE_A, RULE_A5))
    p.add_argument("--loaded-vectors", default=None, help="rule /5: paper-abstract-v1 list-vectors output (read-only)")
    p.add_argument("--loaded-vectors-sha256", default=None)
    p.add_argument("--loaded-count", type=int, default=6)
    p.add_argument("--extract", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--enrichment-dir", default=None, help="rule /4: datasets/samples")
    p.add_argument("--graph-count", type=int, default=20)
    p.add_argument("--coauthor-count", type=int, default=14)
    p.add_argument("--connection-count", type=int, default=8)
    p.add_argument("--text-count", type=int, default=None)
    p.add_argument("--unsupported-count", type=int, default=8)
    a = p.parse_args()
    if a.rule in (RULE_A, RULE_A5):
        if not a.enrichment_dir:
            sys.exit("rules /4 and /5 need --enrichment-dir")
        if a.rule == RULE_A5 and not (a.loaded_vectors and a.loaded_vectors_sha256):
            sys.exit("rule /5 needs --loaded-vectors and --loaded-vectors-sha256")
        a.text_count = 4 if a.text_count is None else a.text_count
        return main_a(a)
    a.text_count = 10 if a.text_count is None else a.text_count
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
