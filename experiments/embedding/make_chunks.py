#!/usr/bin/env python3
"""Offline: writes the committed text-chunk files for Experiments C and F from the Experiment A
DBLP prefix extract (owner: experiment-engineer; rule experiment-chunks/1). No network, no AWS.

Source: datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml (gitignored; DBLP release
2026-11-01, CC0; sha256 8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280, the
value in datasets/dataset-manifest.yaml subset_rule.phase_15_prefixes). Rule: records in file
order; a record's text is "<title> (<year>)" with the title's markup removed and entities
resolved (html.unescape); records with no title, a duplicate text or a duplicate key are skipped.
The first --c-count texts go to C, the next --f-count to F (disjoint). Only the DBLP key, year and
title are written: no author name, no ORCID.

Usage: python3 experiments/embedding/make_chunks.py --extract <xml> --c-out <jsonl> --f-out <jsonl>
       [--c-count 300] [--f-count 3]
Each output is create-only (refuses an existing file).
"""

import argparse
import hashlib
import html
import json
import os
import re
import sys

EXPECTED_SHA256 = "8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280"
WORK_TYPES = ("article", "inproceedings", "proceedings", "book", "incollection", "phdthesis", "mastersthesis", "data")
START_RE = re.compile(r'^<(%s)\s[^>]*\bkey="([^"]+)"' % "|".join(WORK_TYPES))
END_RE = re.compile(r"^</(%s)>" % "|".join(WORK_TYPES))
TITLE_RE = re.compile(r"<title>(.*?)</title>")
YEAR_RE = re.compile(r"<year>(\d{4})</year>")
TAG_RE = re.compile(r"<[^>]+>")


def records(path):
    cur = None
    with open(path, "r", encoding="iso-8859-1") as f:
        for line in f:
            m = START_RE.match(line)
            if m:
                cur = {"type": m.group(1), "key": m.group(2), "title": None, "year": None}
            if cur is not None:
                t = TITLE_RE.search(line)
                if t and cur["title"] is None:
                    cur["title"] = html.unescape(TAG_RE.sub("", t.group(1))).strip()
                y = YEAR_RE.search(line)
                if y and cur["year"] is None:
                    cur["year"] = int(y.group(1))
                if END_RE.match(line.strip()):
                    yield cur
                    cur = None


def build(path, c_count, f_count):
    seen_keys, seen_texts, out = set(), set(), []
    for r in records(path):
        if not r["title"] or r["key"] in seen_keys:
            continue
        text = "%s (%s)" % (r["title"], r["year"]) if r["year"] else r["title"]
        if text in seen_texts or len(text) > 8192:
            continue
        seen_keys.add(r["key"])
        seen_texts.add(text)
        out.append({"dblpKey": r["key"], "recordType": r["type"], "year": r["year"], "text": text})
        if len(out) >= c_count + f_count:
            break
    if len(out) < c_count + f_count:
        raise SystemExit("only %d usable records" % len(out))
    return out[:c_count], out[c_count:c_count + f_count]


def write_new(path, rows, prefix):
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        for i, r in enumerate(rows, 1):
            doc = {"chunkId": "%s%04d" % (prefix, i), "dblpKey": r["dblpKey"], "recordType": r["recordType"],
                   "year": r["year"], "text": r["text"], "rule": "experiment-chunks/1",
                   "source": "dblp 2026-11-01 head-496732 extract"}
            f.write(json.dumps(doc, sort_keys=True, ensure_ascii=False) + "\n")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--extract", required=True)
    p.add_argument("--c-out", required=True)
    p.add_argument("--f-out", required=True)
    p.add_argument("--c-count", type=int, default=300)
    p.add_argument("--f-count", type=int, default=3)
    a = p.parse_args()
    h = hashlib.sha256(open(a.extract, "rb").read()).hexdigest()
    if h != EXPECTED_SHA256:
        sys.exit("extract sha256 %s is not the pinned %s" % (h, EXPECTED_SHA256))
    c, f = build(a.extract, a.c_count, a.f_count)
    write_new(a.c_out, c, "c")
    write_new(a.f_out, f, "f")
    for path in (a.c_out, a.f_out):
        print("%s  %s  lines=%d" % (hashlib.sha256(open(path, "rb").read()).hexdigest(), path,
                                    sum(1 for _ in open(path, encoding="utf-8"))))


if __name__ == "__main__":
    main()
