#!/usr/bin/env python3
"""Compares exported classpath files with P16-WO-P0's (owner: experiment-engineer; P16-WO-01 round 4;
rule p16-classpath/1). Read-only on both sides; prints one JSON object; writes nothing unless --out.

Each file holds one `:`-separated classpath line (sbt `export <project>/<Config>/fullClasspath`).
Entries are compared path-normalized (the repository root becomes <REPO>, the home directory
<HOME>) and order-insensitive; the order is reported too. Pairs: --pair NAME=P0_FILE,OTHER_FILE.
With --p0-sums the P0 files are verified against P0's SHA256SUMS first.

Exit: 0 every pair has the same entry set; 1 a pair differs; 2 an input error.
"""

import argparse
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-classpath/1"


def entries(path, repo, home):
    with open(path, "r", encoding="utf-8") as fh:
        line = fh.read().strip()
    out = []
    for e in line.split(":") if line else []:
        e = e.replace(repo, "<REPO>")
        if home:
            e = e.replace(home, "<HOME>")
        out.append(e)
    return out


def compare(p0_file, other_file, repo=L.REPO_ROOT, home=None):
    home = home if home is not None else os.path.expanduser("~")
    a, b = entries(p0_file, repo, home), entries(other_file, repo, home)
    sa, sb = set(a), set(b)
    return {"p0Entries": len(a), "otherEntries": len(b), "sameSet": sa == sb, "sameOrder": a == b,
            "onlyInP0": sorted(sa - sb), "onlyInOther": sorted(sb - sa)}


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--pair", action="append", required=True, help="NAME=P0_FILE,OTHER_FILE")
    ap.add_argument("--p0-sums", help="P0 SHA256SUMS; the P0 files are verified against it first")
    ap.add_argument("--p0-root", help="the root the --p0-sums paths are relative to")
    ap.add_argument("--out", help="write the JSON result to this NEW file")
    a = ap.parse_args(argv)
    sums = L.read_sums(a.p0_sums) if a.p0_sums else None
    res = {"rule": RULE, "pairs": {}}
    for p in a.pair:
        name, _, files = p.partition("=")
        p0f, _, other = files.partition(",")
        if not (name and p0f and other):
            raise L.SuiteError("--pair must be NAME=P0_FILE,OTHER_FILE")
        for f in (p0f, other):
            if not os.path.isfile(f):
                raise L.SuiteError("%s is not a file" % f)
        if sums is not None:
            rel = os.path.relpath(os.path.abspath(p0f), os.path.abspath(a.p0_root or os.path.dirname(a.p0_sums)))
            if sums.get(rel) != L.sha256_file(p0f):
                raise L.SuiteError("P0 file %s does not match P0's SHA256SUMS" % rel)
        res["pairs"][name] = compare(p0f, other)
    res["allSameSet"] = all(v["sameSet"] for v in res["pairs"].values())
    text = json.dumps(res, indent=1, sort_keys=True) + "\n"
    if a.out:
        with open(a.out, "x", encoding="utf-8") as fh:
            fh.write(text)
    sys.stdout.write(text)
    return 0 if res["allSameSet"] else 1


if __name__ == "__main__":
    L.run_main(main)
