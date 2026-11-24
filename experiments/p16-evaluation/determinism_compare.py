#!/usr/bin/env python3
"""Group 7, reproducibility (D8): determinism of the local 10k replays against P16-WO-P0, and
byte-for-byte comparison of two directory trees (owner: experiment-engineer; rule
p16-determinism/1). Read-only on both sides; writes only its new output directory.

Mode `replay` (P0 root versus one replay root made by replay_local_10k.sh, same layout):
  * Both roots are verified against their own SHA256SUMS first (P0's sha256 is pinned in the
    manifest); a file that fails its own sum stops the comparison (exit 2).
  * Compared subtrees: hadoop/out, hadoop/export, er/raw, spark/b-local-checkpoint. Not compared,
    with the reason recorded: spark/checkpoints (Spark scratch state), logs, smoke-local,
    classpath, tools, manifest.json, stage-times.json, SHA256SUMS.
  * Per file, in order: EQUAL_RAW (same sha256); EQUAL_NORMALIZED (same sha256 after each root's
    absolute path is replaced by <OUTROOT> and the repository path by <REPO>, rule
    p16-path-normalize/2); EQUAL_MASKED (JSON files only: equal after removing the manifest's
    volatile keys, `variable` (the Hadoop manifest's timing section, "excluded from determinism
    checks" by its own note), `elapsedMillisTotal`, `elapsedMillisPerJob`); else DIFFERENT.
    MISSING_IN_REPLAY and EXTRA_IN_REPLAY are listed by path.
  * Run IDs: the run directory names under each compared subtree, compared as values.
  * Spark logical equality: `_table-digests.json` per table, recordCount and recordDigest
    (order-independent record digests, msum-v1); this is the Spark job's own determinism
    criterion (Parquet bytes may differ between JVMs).
  * A replay that did not complete is refused (exit 2, nothing written; P16-WO-03b): its manifest.json
    status must be SUCCEEDED, its logs/stages.jsonl must hold one spark-b stage with exit 0 (both
    verified against its SHA256SUMS), and it must hold one Spark `_table-digests.json`.
  A difference is a RESULT (exit 0), never hidden; exit 2 is an input or integrity error.

Mode `tree` (for example `derive_all.py` regenerated output versus the committed derived set):
  every regular file under A and B by relative path and sha256; EQUAL, DIFFERENT, ONLY_IN_A,
  ONLY_IN_B.
"""

import argparse
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-determinism/1"
COMPARED = ("hadoop/out/", "hadoop/export/", "er/raw/", "spark/b-local-checkpoint/")
NOT_COMPARED = {
    "spark/checkpoints/": "Spark scratch checkpoint state (local-only deviation of P0)",
    "logs/": "process logs (timestamps, pids)", "smoke-local/": "service smoke (ports, tokens' file names)",
    "classpath/": "machine-specific classpath files", "tools/": "comparison tools, not outputs",
    "manifest.json": "run manifest of the replay itself", "stage-times.json": "wall times",
    "SHA256SUMS": "the sums themselves", "spark/config/": "derived config (compared through configHash in _run-manifest.json)",
    "spark/a-verbatim/": "P0's failed verbatim-config attempt (empty)", "spark/a2-verbatim/": "P0's failed verbatim-config attempt (empty)",
    "hadoop/compare-phase15.json": "P0 comparison output", "spark/compare-phase15.json": "P0 comparison output",
    "hadoop/path-normalized-sha256.json": "P0 comparison output",
}
VOLATILE_KEYS = ("variable", "elapsedMillisTotal", "elapsedMillisPerJob")


def compared(rel):
    return any(rel.startswith(p) for p in COMPARED)


def verify_tree(root, sums):
    bad = []
    for rel, h in sums.items():
        p = os.path.join(root, rel)
        if not os.path.isfile(p) or L.sha256_file(p) != h:
            bad.append(rel)
    return bad


def normalized_sha(path, mapping):
    import hashlib
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for line in fh:
            for a, b in mapping:
                if a in line:
                    line = line.replace(a, b)
            h.update(line)
    return h.hexdigest()


def masked(obj):
    if isinstance(obj, dict):
        return {k: masked(v) for k, v in obj.items() if k not in VOLATILE_KEYS}
    if isinstance(obj, list):
        return [masked(v) for v in obj]
    return obj


def normalized_json(path, mapping):
    with open(path, "rb") as fh:
        data = fh.read()
    for a, b in mapping:
        data = data.replace(a, b)
    return json.loads(data.decode("utf-8"))


def run_dirs(sums, prefix):
    out = set()
    for rel in sums:
        if rel.startswith(prefix):
            for part in rel[len(prefix):].split("/"):
                if part.startswith("run-"):
                    out.add(part)
                    break
    return sorted(out)


def complete_replay_sums(rp_root):
    """The SHA256SUMS of a COMPLETED replay; refuses any other (see the module text)."""
    name = os.path.basename(rp_root)
    rp_sums_path = os.path.join(rp_root, "SHA256SUMS")
    if not os.path.isfile(rp_sums_path):
        raise L.SuiteError("replay root has no SHA256SUMS (the replay did not seal)")
    sums = L.read_sums(rp_sums_path)
    marks = ("manifest.json", "logs/stages.jsonl")
    for rel in marks:
        if rel not in sums or verify_tree(rp_root, {rel: sums[rel]}):
            raise L.SuiteError("replay %s: %s is missing or fails its SHA256SUMS; not compared" % (name, rel))
    status = L.load_json(os.path.join(rp_root, marks[0])).get("status")
    if status != "SUCCEEDED":
        raise L.SuiteError("replay %s: manifest status is %s, not SUCCEEDED; not compared" % (name, status))
    spark = [s.get("exit") for s in L.load_jsonl(os.path.join(rp_root, marks[1])) if s.get("stage") == "spark-b"]
    if spark != [0]:
        raise L.SuiteError("replay %s: no completed Spark stage (spark-b exits: %s); not compared" % (name, spark))
    digests = [r for r in sums if r.startswith("spark/b-local-checkpoint/") and r.endswith("/_table-digests.json")]
    if len(digests) != 1:
        raise L.SuiteError("replay %s: %d Spark _table-digests.json, expected 1; not compared" % (name, len(digests)))
    return sums


def replay_compare(m, root, p0_root, rp_root, repo):
    inp = L.Inputs(m, root)
    p0_sums = inp.p0_sums()
    rp_sums = complete_replay_sums(rp_root)
    a = {r: h for r, h in p0_sums.items() if compared(r)}
    b_raw = {r: h for r, h in rp_sums.items() if compared(r)}
    bad = verify_tree(p0_root, a) + ["replay:" + x for x in verify_tree(rp_root, b_raw)]
    if bad:
        raise L.SuiteError("%d file(s) fail their own SHA256SUMS (first: %s)" % (len(bad), bad[0]))
    runs = {p: {"p0": run_dirs(a, p), "replay": run_dirs(b_raw, p)} for p in COMPARED}
    rename = {}
    for v in runs.values():
        v["equal"] = v["p0"] == v["replay"]
        if not v["equal"] and len(v["p0"]) == 1 and len(v["replay"]) == 1:
            rename[v["replay"][0]] = v["p0"][0]
            v["pairedBy"] = "the single run directory on each side (run IDs differ; content compared with the replay ID mapped to P0's)"
    b, b_path = {}, {}
    for r, h in b_raw.items():
        r2 = "/".join(rename.get(x, x) for x in r.split("/"))
        b[r2], b_path[r2] = h, r
    map_a = sorted([(p0_root.encode(), b"<OUTROOT>"), (repo.encode(), b"<REPO>")], key=lambda x: -len(x[0]))
    map_b = sorted([(rp_root.encode(), b"<OUTROOT>"), (repo.encode(), b"<REPO>")]
                   + [(k.encode(), v.encode()) for k, v in rename.items()], key=lambda x: -len(x[0]))
    res = {"EQUAL_RAW": 0, "EQUAL_NORMALIZED": 0, "EQUAL_MASKED": 0, "DIFFERENT": 0}
    diffs, masked_files, norm_files = [], [], []
    for rel in sorted(set(a) & set(b)):
        if a[rel] == b[rel]:
            res["EQUAL_RAW"] += 1
            continue
        pa, pb = os.path.join(p0_root, rel), os.path.join(rp_root, b_path[rel])
        if normalized_sha(pa, map_a) == normalized_sha(pb, map_b):
            res["EQUAL_NORMALIZED"] += 1
            norm_files.append(rel)
            continue
        if rel.endswith(".json"):
            try:
                if masked(normalized_json(pa, map_a)) == masked(normalized_json(pb, map_b)):
                    res["EQUAL_MASKED"] += 1
                    masked_files.append(rel)
                    continue
            except ValueError:
                pass
        res["DIFFERENT"] += 1
        diffs.append(rel)
    digests = {}
    for side, r, s in (("p0", p0_root, a), ("replay", rp_root, b_raw)):
        td = [x for x in s if x.startswith("spark/b-local-checkpoint/") and x.endswith("/_table-digests.json")]
        digests[side] = L.load_json(os.path.join(r, td[0]))["tables"] if len(td) == 1 else None
    tables = {}
    if digests["p0"] is not None and digests["replay"] is not None:
        for t in sorted(set(digests["p0"]) | set(digests["replay"])):
            x, y = digests["p0"].get(t) or {}, digests["replay"].get(t) or {}
            tables[t] = {"recordCountEqual": x.get("recordCount") == y.get("recordCount"),
                         "recordDigestEqual": x.get("recordDigest") == y.get("recordDigest"),
                         "contentHashEqual": x.get("contentHash") == y.get("contentHash"),
                         "p0": x.get("recordDigest"), "replay": y.get("recordDigest")}
    return {
        "rule": RULE, "mode": "replay", "compared": list(COMPARED), "notCompared": NOT_COMPARED,
        "volatileKeysMasked": list(VOLATILE_KEYS), "pathNormalization": "p16-path-normalize/2: <OUTROOT>, <REPO>",
        "filesInP0": len(a), "filesInReplay": len(b), "results": res,
        "missingInReplay": sorted(set(a) - set(b)), "extraInReplay": sorted(b_path[x] for x in set(b) - set(a)),
        "equalOnlyAfterNormalization": norm_files, "equalOnlyAfterMask": masked_files, "different": diffs,
        "runIds": runs, "sparkTableDigests": tables,
        "sparkLogicalEqual": bool(tables) and all(t["recordCountEqual"] and t["recordDigestEqual"] for t in tables.values()),
    }, inp.used


def tree_files(root):
    out = {}
    for dp, dns, fns in os.walk(root):
        dns.sort()
        for fn in sorted(fns):
            p = os.path.join(dp, fn)
            if os.path.islink(p):
                raise L.SuiteError("symbolic link in a compared tree: %s" % p)
            out[os.path.relpath(p, root).replace(os.sep, "/")] = L.sha256_file(p)
    return out


def tree_compare(a_root, b_root):
    a, b = tree_files(a_root), tree_files(b_root)
    common = sorted(set(a) & set(b))
    diff = [r for r in common if a[r] != b[r]]
    return {"rule": RULE, "mode": "tree", "filesA": len(a), "filesB": len(b), "equal": len(common) - len(diff),
            "different": diff, "onlyInA": sorted(set(a) - set(b)), "onlyInB": sorted(set(b) - set(a)),
            "identical": not diff and set(a) == set(b)}


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("mode", choices=("replay", "tree"))
    ap.add_argument("--manifest")
    ap.add_argument("--root", default=L.REPO_ROOT)
    ap.add_argument("--replay", help="replay root (mode replay)")
    ap.add_argument("--a")
    ap.add_argument("--b")
    ap.add_argument("--out", required=True)
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    if a.mode == "replay":
        if not a.manifest or not a.replay:
            raise L.SuiteError("mode replay needs --manifest and --replay")
        m = L.load_manifest(a.manifest)
        p0_root = L.resolve(root, m["p0"]["root"])
        rp_root = os.path.abspath(a.replay)
        if rp_root == p0_root:
            raise L.SuiteError("the replay root is the P0 root")
        res, used = replay_compare(m, root, p0_root, rp_root, root)
        res["replayRoot"] = os.path.relpath(rp_root, root)
        prov = {"inputs": used, "replaySums": L.sha256_file(os.path.join(rp_root, "SHA256SUMS"))}
    else:
        if not a.a or not a.b:
            raise L.SuiteError("mode tree needs --a and --b")
        res = tree_compare(os.path.abspath(a.a), os.path.abspath(a.b))
        res["a"], res["b"] = os.path.relpath(os.path.abspath(a.a), root), os.path.relpath(os.path.abspath(a.b), root)
        prov = {}
    out = L.Output(a.out)
    out.json("determinism-%s.json" % a.mode, res)
    prov.update({"rule": RULE, "lib": L.LIB_VERSION,
                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__))})
    out.json("provenance.json", prov)
    out.close()
    if a.mode == "replay":
        print("::ok:: replay comparison: %s; spark logical equal %s; %s" % (json.dumps(res["results"]), res["sparkLogicalEqual"], a.out))
    else:
        print("::ok:: tree comparison: identical %s (%d equal, %d different); %s" % (res["identical"], res["equal"], len(res["different"]), a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
