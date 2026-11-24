#!/usr/bin/env python3
"""Field-level comparison of the ER output of P0 and the two local replays (owner:
experiment-engineer; P16-WO-03c; rule p16-er-fields/1). POST HOC: defined after the p16-replay
comparison was seen; not part of suite.json; it changes no definition of the suite. Read-only on
its inputs; offline (Python standard library; `git rev-parse` for the commit); writes one new directory.

Rule p16-er-fields/1:
  1. The SHA256SUMS of P0 and of the replay run must have the sha256 given on the command line, and
     EVERY file they list must match; every file on disk under er/raw must be listed. Else exit 2 and
     nothing is written.
  2. Pairs (A/B): P0/replay-1, P0/replay-2, replay-1/replay-2. Files are paired by their path below
     the one er/raw/run-* directory of each side. A file on one side only is listed, not compared.
  3. A .jsonl file is compared line by line, in order (bytes, split at newline). Lines that are not
     equal raw are parsed (a duplicate JSON key or a non-object is refused; numbers are compared by
     their text, so 1, 1.0 and true are three values) and their leaf fields compared; a list index is
     written [] in a field name. fieldDifferences[f] = lines in which f differs at least once.
  4. FIELD_LIST differences are "inside the list" only where both values are strings; a missing or
     retyped listed field, any other field, and a line present on one side only are outside.
  5. Order: the sequence of record keys (KEYS, by the first path component; the whole line without
     the listed fields for any other file) is equal. sameKeysIgnoringOrder and
     sameLinesIgnoringOrderAndFieldList compare the multisets (the listed string values blanked).
  6. runIdNotOwnRunDirectory counts, in the lines that are not equal raw, the lines whose runId or
     provenance.runId is not the name of that side's own run directory. distinctValues counts the
     distinct values of each listed field in those lines.
  7. manifest.json: the fields that differ, with the number of differing occurrences.
Field names and counts only are written, never a value. A difference is a result (exit 0)."""

import argparse
import collections
import json
import os
import re
import subprocess
import sys
from itertools import zip_longest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-er-fields/1"
NOTE = ("defined after the p16-replay comparison was seen; not part of suite.json; "
        "it changes no definition of the suite")
RUN_ID_FIELDS = ("runId", "provenance.runId")
FIELD_LIST = RUN_ID_FIELDS + ("provenance.sourceVersion", "provenance.inputPath")
KEYS = {"decisions": ("decisionId",), "links": ("linkId",), "review": ("reviewItemId",),
        "invalid": ("file", "line", "pairId"), "overflow": ("task", "pairId")}
PAIRS = (("P0", "replay-1"), ("P0", "replay-2"), ("replay-1", "replay-2"))
ABSENT = object()
MAX_OUTPUT_BYTES = 200000
TWELVE_DIGITS = re.compile(r"(?<![0-9A-Za-z])\d{12}(?![0-9A-Za-z])")


# ------------------------------------------------------------------------- inputs

def verified_sums(root, rel, expected):
    base = L.resolve(root, rel)
    path = os.path.join(base, "SHA256SUMS")
    if not os.path.isfile(path):
        raise L.SuiteError("%s has no SHA256SUMS" % rel)
    got = L.sha256_file(path)
    if got != expected:
        raise L.SuiteError("%s/SHA256SUMS: sha256 %s differs from the expected %s" % (rel, got, expected))
    sums = L.read_sums(path)
    for r, h in sorted(sums.items()):
        p = L.resolve(base, r)
        if os.path.islink(p) or not os.path.isfile(p) or L.sha256_file(p) != h:
            raise L.SuiteError("%s/%s is missing or fails its SHA256SUMS" % (rel, r))
    return sums


class Side:
    """One ER run: {path below the run directory: sha256}, every file verified."""

    def __init__(self, name, root, top, sub, sums):
        prefix = (sub + "/" if sub else "") + "er/raw/"
        runs = sorted({r[len(prefix):].split("/")[0] for r in sums if r.startswith(prefix)})
        if len(runs) != 1 or not runs[0].startswith("run-"):
            raise L.SuiteError("%s: %d entries under er/raw, expected one run-* directory" % (name, len(runs)))
        self.run = runs[0]
        pre = prefix + self.run + "/"
        self.files = {r[len(pre):]: h for r, h in sums.items() if r.startswith(pre)}
        self.rel = "%s/%s%s" % (top, prefix, self.run)
        self.dir = L.resolve(root, self.rel)
        raw = os.path.dirname(self.dir)
        for dp, _, fns in os.walk(raw):
            for fn in fns:
                r = prefix + os.path.relpath(os.path.join(dp, fn), raw).replace(os.sep, "/")
                if r not in sums:
                    raise L.SuiteError("%s/%s is not listed in SHA256SUMS" % (top, r))

    def path(self, rel):
        return os.path.join(self.dir, rel)


# ------------------------------------------------------------------------- records

def no_duplicates(pairs):
    d = dict(pairs)
    if len(d) != len(pairs):
        raise ValueError("duplicate JSON key")
    return d


def parse(data, where):
    try:
        o = json.loads(data.decode("utf-8"), object_pairs_hook=no_duplicates,
                       parse_int=lambda s: ("int", s), parse_float=lambda s: ("float", s))
    except ValueError as e:
        raise L.SuiteError("%s: not valid JSON (%s)" % (where, e.__class__.__name__))
    if not isinstance(o, dict):
        raise L.SuiteError("%s: not a JSON object" % where)
    return o


def differences(a, b, path, out):
    """Append (field path, a leaf, b leaf) for every differing leaf."""
    if a is not ABSENT and b is not ABSENT and a == b:
        return
    if isinstance(a, (dict, list)) and type(a) is type(b):
        if isinstance(a, dict):
            for k in sorted(set(a) | set(b)):
                differences(a.get(k, ABSENT), b.get(k, ABSENT), path + "." + k if path else k, out)
        else:
            for x, y in zip_longest(a, b, fillvalue=ABSENT):
                differences(x, y, path + "[]", out)
        return
    out.append((path, a, b))


def field(o, dotted):
    for k in dotted.split("."):
        if not isinstance(o, dict) or k not in o:
            return ABSENT
        o = o[k]
    return o


def blanked(o):
    """The record with the string values of FIELD_LIST blanked."""
    o = dict(o)
    if isinstance(o.get("provenance"), dict):
        o["provenance"] = dict(o["provenance"])
    for f in FIELD_LIST:
        if isinstance(field(o, f), str):
            parent, leaf = (o, f) if "." not in f else (o[f.split(".")[0]], f.split(".")[1])
            parent[leaf] = "<listed>"
    return json.dumps(o, sort_keys=True)


def record_key(o, rel):
    ks = KEYS.get(rel.split("/")[0])
    if ks is None or any(k not in o for k in ks):
        return blanked(o)
    return json.dumps([o[k] for k in ks])


def compare_jsonl(a, b, rel):
    n = {"A": 0, "B": 0}
    equal = outside = parsed_equal = 0
    only = {"A": 0, "B": 0}
    fields, outside_fields = collections.Counter(), collections.Counter()
    keys, lines = collections.Counter(), collections.Counter()
    order = True
    bad_run = {"a": 0, "b": 0}
    distinct = {f: {"a": set(), "b": set()} for f in FIELD_LIST}
    with open(a.path(rel), "rb") as fa, open(b.path(rel), "rb") as fb:
        for i, (x, y) in enumerate(zip_longest(fa, fb), 1):
            n["A"] += x is not None
            n["B"] += y is not None
            if x == y:
                equal += 1
                continue
            objs = []
            for tag, side, data in (("a", a, x), ("b", b, y)):
                o = None if data is None else parse(data, "%s line %d" % (rel, i))
                objs.append(o)
                if o is None:
                    continue
                ids = [field(o, f) for f in RUN_ID_FIELDS]
                bad_run[tag] += any(v is not ABSENT and v != side.run for v in ids)
                for f in FIELD_LIST:
                    v = field(o, f)
                    if v is not ABSENT:
                        distinct[f][tag].add(json.dumps(v))
            oa, ob = objs
            if oa is None or ob is None:
                only["B" if oa is None else "A"] += 1
                outside += 1
                order = False
                o, sign = (ob, -1) if oa is None else (oa, 1)
                keys[record_key(o, rel)] += sign
                lines[blanked(o)] += sign
                continue
            diff = []
            differences(oa, ob, "", diff)
            if not diff:
                parsed_equal += 1
                continue
            fields.update({p for p, _, _ in diff})
            out = {p for p, u, v in diff if not (p in FIELD_LIST and isinstance(u, str) and isinstance(v, str))}
            if out:
                outside += 1
                outside_fields.update(out)
                ka, kb = record_key(oa, rel), record_key(ob, rel)
                order = order and ka == kb
                keys[ka] += 1
                keys[kb] -= 1
                lines[blanked(oa)] += 1
                lines[blanked(ob)] -= 1
    return {
        "equalRaw": a.files[rel] == b.files[rel], "linesA": n["A"], "linesB": n["B"], "linesEqualRaw": equal,
        "linesDifferentRaw": max(n["A"], n["B"]) - equal, "linesDifferentRawEqualParsed": parsed_equal,
        "linesOnlyInA": only["A"], "linesOnlyInB": only["B"], "fieldDifferences": dict(fields),
        "linesDifferOutsideFieldList": outside, "fieldDifferencesOutsideFieldList": dict(outside_fields),
        "orderSame": order, "orderKey": list(KEYS.get(rel.split("/")[0], ("the line without the listed fields",))),
        "sameKeysIgnoringOrder": not any(keys.values()), "sameLinesIgnoringOrderAndFieldList": not any(lines.values()),
        "runIdNotOwnRunDirectory": bad_run,
        "distinctValues": {f: {t: len(s) for t, s in d.items()} for f, d in distinct.items()},
    }


def compare_manifest(a, b):
    objs = []
    for s in (a, b):
        with open(s.path("manifest.json"), "rb") as fh:
            objs.append(parse(fh.read(), "manifest.json"))
    diff = []
    differences(objs[0], objs[1], "", diff)
    return {"equalRaw": a.files["manifest.json"] == b.files["manifest.json"],
            "fieldsDiffer": dict(collections.Counter(p for p, _, _ in diff))}


def compare_pair(a, b):
    res = {"missingInA": sorted(set(b.files) - set(a.files)), "missingInB": sorted(set(a.files) - set(b.files)),
           "files": {}, "manifest": None, "otherFilesEqualRaw": {}}
    for rel in sorted(set(a.files) & set(b.files)):
        if rel == "manifest.json":
            res["manifest"] = compare_manifest(a, b)
        elif rel.endswith(".jsonl"):
            res["files"][rel] = compare_jsonl(a, b, rel)
        else:
            res["otherFilesEqualRaw"][rel] = a.files[rel] == b.files[rel]
    fs = res["files"].values()
    total = {k: sum(f[k] for f in fs) for k in ("linesA", "linesB", "linesEqualRaw", "linesDifferentRaw",
                                                "linesDifferentRawEqualParsed", "linesDifferOutsideFieldList")}
    total.update({"filesCompared": len(fs), "filesEqualRaw": sum(f["equalRaw"] for f in fs),
                  "filesDifferentRaw": sum(not f["equalRaw"] for f in fs),
                  "filesOrderSame": sum(f["orderSame"] for f in fs),
                  "filesMissing": len(res["missingInA"]) + len(res["missingInB"]),
                  "fieldDifferences": dict(sum((collections.Counter(f["fieldDifferences"]) for f in fs), collections.Counter())),
                  "runIdNotOwnRunDirectory": {t: sum(f["runIdNotOwnRunDirectory"][t] for f in fs) for t in ("a", "b")}})
    res["totals"] = total
    return res


# ------------------------------------------------------------------------- output

def git_head(root):
    try:
        p = subprocess.run(["git", "-C", root, "rev-parse", "HEAD"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    except OSError:
        return L.NOT_RECORDED
    return p.stdout.decode().strip() if p.returncode == 0 else L.NOT_RECORDED


def refuse_private(text, root):
    ctxs = (L.redaction_context(), L.redaction_context(repo_root=root))
    hits = sorted({k for c in ctxs for k in L.redact(text, c)[1]} | set(L.credential_hits(text)))
    if TWELVE_DIGITS.search(text):
        hits.append("twelveDigits")
    if "arn:aws" in text:
        hits.append("arn")
    if hits:
        raise L.SuiteError("the output holds private text (%s); nothing written" % ", ".join(hits))
    if len(text.encode("utf-8")) >= MAX_OUTPUT_BYTES:
        raise L.SuiteError("the output is not under %d bytes; nothing written" % MAX_OUTPUT_BYTES)


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--p0", required=True, help="P0 root, repository-relative")
    ap.add_argument("--p0-sums-sha256", required=True)
    ap.add_argument("--replay-run", required=True, help="replay run root (holds replay-1, replay-2), repository-relative")
    ap.add_argument("--replay-sums-sha256", required=True)
    ap.add_argument("--out", required=True, help="a NEW output directory, repository-relative")
    ap.add_argument("--root", default=L.REPO_ROOT, help="root of the relative paths (tests only)")
    a = ap.parse_args(argv)
    root = os.path.realpath(a.root)
    out_path = L.resolve(root, a.out)
    if os.path.lexists(out_path):
        raise L.SuiteError("output %s exists; a new directory only" % a.out)
    p0 = verified_sums(root, a.p0, a.p0_sums_sha256)
    rp = verified_sums(root, a.replay_run, a.replay_sums_sha256)
    sides = {"P0": Side("P0", root, a.p0, "", p0)}
    for n in ("replay-1", "replay-2"):
        sides[n] = Side(n, root, a.replay_run, n, rp)
    res = {
        "rule": RULE, "postHoc": True, "note": NOTE, "owner": "experiment-engineer", "workOrder": "P16-WO-03c",
        "fieldList": list(FIELD_LIST), "orderKeys": {k: list(v) for k, v in KEYS.items()},
        "values": "field names and counts only; no field value is written",
        "inputs": {
            "sums": {a.p0 + "/SHA256SUMS": {"sha256": a.p0_sums_sha256, "filesVerified": len(p0)},
                     a.replay_run + "/SHA256SUMS": {"sha256": a.replay_sums_sha256, "filesVerified": len(rp)}},
            "sides": {n: {"root": s.rel, "files": s.files} for n, s in sides.items()}},
        "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__)),
        "gitHead": git_head(root),
        "command": "python3 -I -B experiments/p16-evaluation/er_field_compare.py --p0 %s --p0-sums-sha256 %s "
                   "--replay-run %s --replay-sums-sha256 %s --out %s"
                   % (a.p0, a.p0_sums_sha256, a.replay_run, a.replay_sums_sha256, a.out),
        "pairs": {"%s/%s" % (x, y): compare_pair(sides[x], sides[y]) for x, y in PAIRS},
    }
    refuse_private(json.dumps(res, sort_keys=True, ensure_ascii=False, indent=1), root)
    out = L.Output(out_path)
    out.json("er-field-compare.json", res)
    out.close()
    for n, p in res["pairs"].items():
        print("::ok:: %s: %s" % (n, json.dumps(p["totals"], sort_keys=True)))
    return 0


if __name__ == "__main__":
    L.run_main(main)
