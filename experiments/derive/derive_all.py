#!/usr/bin/env python3
"""The whole derived set of the final experiment runs, from raw data, in ONE command (owner:
experiment-engineer; rule experiment-derive-all/3, P15-WO-55, P15-WO-57 and P15-WO-59). Offline; standard library only; no
AWS call. The runs come from a committed list file (default experiments/derive/final-runs.json),
not from paths in prose.

Usage (from the repository root):
  python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out <NEW dir>

Writes into --out (create-only; a non-empty --out is refused):
  combined/<name>/experiment-summary.json   pipeline/combine_stages.py (experiment-combine/2) per
                                            combined entry, with the entry's extra arguments
  runs/<name>/...                           derive/derive_tables.py (experiment-derive/4) per run;
                                            for an EMR run this includes emr-metrics.csv and .svg, and
                                            with postRunDir emr-cpu.csv and .svg
  INDEX.json                                every file with its sha256, size, source run(s) and run
                                            status (runStatus: the run record's status; for a combined
                                            summary, per stage directory); per step the command, exit
                                            code, stdout and the manifest quotes behind its arguments;
                                            the list's runSelection (the attempts NOT in the set and
                                            where each is recorded); the sha256 of the list file and of
                                            every tool used
  SHA256SUMS                                sha256 of every file above (INDEX.json included)

Checks (fail closed: exit 2 or 3 and no INDEX.json, so an output without INDEX.json is incomplete):
list paths are relative and inside the repository; a tool exits with an unexpected code (exit 2);
an AWS account ID found in context in any listed raw directory, or any account pattern, appears in
any output file (exit 3); a full timestamp that is not UTC appears in any JSON or CSV output
(the atRaw column of capacity.csv, emr-metrics.csv and emr-cpu.csv excepted; exit 2); a run's expectOutputs
(optional in the list) names an output derive_tables.py did not write, or a provenance.json has a
deriveVersion other than rules.derive (exit 2). Exit 1: written, but a combined chain reported problems
(combine_stages exit 1; the summary lists them). Exit 0: written and clean.

experiment-derive-all/2 (P15-WO-57): rules.derive is experiment-derive/3, the run entries may name
expectOutputs (checked, and copied into the step), and "timezone" names emr-metrics.csv atRaw.

experiment-derive-all/3 (P15-WO-59): rules.derive is experiment-derive/4. A run entry may name
postRunDir, a run directory of a post-run collection (<collection>/<run name>; the last part must
be the entry's name), passed to derive_tables.py as --post-run. The run's provenance.json must then
carry emrCpu with collectedAfterRun true and a UTC collectedAtUtc (else exit 2). In INDEX.json the
step gains a second source (the post-run directory with collectedAfterRun, collectedAtUtc and the
sha256 of the collection's SHA256SUMS), every file derived from it (emr-cpu.csv, emr-cpu.svg and the
run's provenance.json) lists both sources and a postRunSource marked collectedAfterRun, and
postRunCollections lists each collection. --out inside a post-run collection is refused, and the
account sweep includes every post-run collection. Every other entry is unchanged.

Reproducible: the same list, tools and raw data give the same bytes (no clock, no absolute path,
no host name; every listing is sorted). Compare two outputs with `diff -r`.
"""

import argparse
import csv
import hashlib
import io
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)
import derived_output as D  # noqa: E402

RULE = "experiment-derive-all/3"
DERIVE_RULE = "experiment-derive/4"  # the rule of derive_tables.py (DERIVE_VERSION there)
EXPERIMENTS = os.path.dirname(HERE)
REPO = os.path.realpath(os.path.dirname(EXPERIMENTS))
TOOLS = {"experiments/derive/derive_all.py": os.path.join(HERE, "derive_all.py"),
         "experiments/derive/derive_tables.py": os.path.join(HERE, "derive_tables.py"),
         "experiments/derive/derived_output.py": os.path.join(HERE, "derived_output.py"),
         "experiments/derive/redact_raw.py": os.path.join(HERE, "redact_raw.py"),
         "experiments/pipeline/combine_stages.py": os.path.join(EXPERIMENTS, "pipeline", "combine_stages.py")}
NAME_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*$")


class Refusal(Exception):
    pass


def sha_file(p):
    with open(p, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def rel_path(p, root, what):
    if not isinstance(p, str) or not p or os.path.isabs(p) or ".." in p.split("/") or "\\" in p:
        raise Refusal("%s %r: a repository-relative path without '..' is required" % (what, p))
    full = os.path.join(root, p)
    if not os.path.realpath(full).startswith(os.path.realpath(root) + os.sep):
        raise Refusal("%s %r resolves outside the root" % (what, p))
    if not os.path.isdir(full):
        raise Refusal("%s %r is not a directory" % (what, p))
    return p


def load_list(path, root):
    with open(path) as f:
        doc = json.load(f)
    if doc.get("schema") != "experiment-derive-final-runs-v1":
        raise Refusal("list file schema is %r, expected experiment-derive-final-runs-v1" % doc.get("schema"))
    names = set()
    for e in doc.get("combined", []) + doc.get("runs", []):
        n = e.get("name")
        if not isinstance(n, str) or not NAME_RE.match(n) or n in names:
            raise Refusal("entry name %r is missing, unsafe or repeated" % (n,))
        names.add(n)
    for c in doc.get("combined", []):
        if len(c.get("stageDirs") or []) != 4:
            raise Refusal("combined %s: four stage directories are required" % c["name"])
        for d in c["stageDirs"]:
            rel_path(d, root, "stage directory")
        if not all(isinstance(x, str) for x in c.get("args", [])):
            raise Refusal("combined %s: args must be strings" % c["name"])
        quoted = [x for src in c.get("argsSources", []) for x in src.get("args", [])]
        if list(c.get("args", [])) != quoted:
            raise Refusal("combined %s: args %s are not exactly the args of argsSources %s" % (c["name"], c.get("args"), quoted))
    for r in doc.get("runs", []):
        rel_path(r.get("raw"), root, "raw directory")
        if r.get("runnerDir") is not None:
            rel_path(r["runnerDir"], root, "runner directory")
        if r.get("postRunDir") is not None:
            rel_path(r["postRunDir"], root, "post-run directory")
            if r["postRunDir"].rstrip("/").split("/")[-1] != r["name"]:
                raise Refusal("run %s: postRunDir %r does not end in the run's name" % (r["name"], r["postRunDir"]))
        exp = r.get("expectOutputs", [])
        if not isinstance(exp, list) or not all(isinstance(x, str) and NAME_RE.match(x) for x in exp):
            raise Refusal("run %s: expectOutputs must be a list of output file names" % r.get("name"))
    return doc


def run_tool(argv, root):
    """Runs one tool with this interpreter in isolated mode, cwd = root. Returns (exit, stdout, stderr)."""
    env = {k: v for k, v in os.environ.items() if k in ("PATH", "LANG", "LC_ALL", "TMPDIR", "SYSTEMROOT")}
    env["PYTHONDONTWRITEBYTECODE"] = "1"
    env["TZ"] = "UTC"
    p = subprocess.run([sys.executable, "-I"] + argv, cwd=root, env=env, capture_output=True, text=True, timeout=900)
    return p.returncode, p.stdout, p.stderr


def run_status(root, r):
    if not r.get("runnerDir"):
        return {"status": "not recorded", "from": "no runner directory in the list"}
    p = os.path.join(root, r["runnerDir"], "run-record.json")
    if not os.path.isfile(p):
        return {"status": "not recorded", "from": r["runnerDir"] + "/run-record.json is absent"}
    with open(p) as f:
        rec = json.load(f)
    if rec.get("outputDir") not in (None, r["raw"]):
        raise Refusal("%s: run record outputDir %r is not the listed raw directory" % (r["name"], rec.get("outputDir")))
    return {"status": rec.get("status", "not recorded"), "exitCode": rec.get("exitCode", "not recorded"),
            "from": r["runnerDir"] + "/run-record.json", "runRecordSha256": sha_file(p)}


def stage_status(root, d):
    """The run record of a stage directory: the one run-record.json beside it whose outputDir is d."""
    parent = os.path.join(root, os.path.dirname(d))
    found = []
    for sub in sorted(os.listdir(parent)):
        p = os.path.join(parent, sub, "run-record.json")
        if os.path.isfile(p):
            with open(p) as f:
                rec = json.load(f)
            if rec.get("outputDir") == d:
                found.append((os.path.dirname(d) + "/" + sub + "/run-record.json", rec, sha_file(p)))
    if len(found) != 1:
        return {"status": "not recorded", "from": "%d run records name %s" % (len(found), d)}
    rel, rec, h = found[0]
    return {"status": rec.get("status", "not recorded"), "exitCode": rec.get("exitCode", "not recorded"), "from": rel,
            "runRecordSha256": h}


def raw_sums_sha(root, d):
    p = os.path.join(root, d, "SHA256SUMS")
    return sha_file(p) if os.path.isfile(p) else "absent"


def non_utc(path, data):
    """Paths or cells holding a full timestamp that is not UTC (JSON and CSV outputs)."""
    text = data.decode("utf-8")
    if path.endswith(".json"):
        return D.non_utc_in_json(json.loads(text))
    if path.endswith(".csv"):
        rows = list(csv.reader(io.StringIO(text)))
        head = rows[0] if rows else []
        return ["row %d column %s" % (i, head[j]) for i, row in enumerate(rows[1:], 2) for j, cell in enumerate(row)
                if j < len(head) and head[j] != "atRaw" and D.is_timestamp(cell) and not cell.endswith("Z")]
    return []


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--list", default="experiments/derive/final-runs.json")
    ap.add_argument("--out", required=True)
    ap.add_argument("--root", default=REPO, help="the directory the list paths are relative to (tests only)")
    a = ap.parse_args()
    root = os.path.realpath(a.root)
    out = os.path.realpath(a.out)
    if os.path.exists(out) and os.listdir(out):
        print("::fail:: --out exists and is not empty; the derived set is written to a new directory", file=sys.stderr)
        return 2
    try:
        lst = load_list(a.list, root)
        raw_dirs = sorted({d for c in lst.get("combined", []) for d in c["stageDirs"]}
                          | {r["raw"] for r in lst.get("runs", [])})
        for d in raw_dirs:
            full = os.path.realpath(os.path.join(root, d))
            if out == full or out.startswith(full + os.sep):
                raise Refusal("--out is inside the raw directory %s" % d)
        post_colls = sorted({os.path.dirname(r["postRunDir"].rstrip("/")) for r in lst.get("runs", []) if r.get("postRunDir")})
        for d in post_colls:
            full = os.path.realpath(os.path.join(root, d))
            if out == full or out.startswith(full + os.sep):
                raise Refusal("--out is inside the post-run collection %s" % d)
        os.makedirs(out, exist_ok=True)
        steps, sources, statuses, worst = [], {}, {}, 0
        post_files, collections = {}, {}
        for c in lst.get("combined", []):
            rel_out = "combined/%s" % c["name"]
            argv = ["experiments/pipeline/combine_stages.py"] + sum([["--stage-dir", d] for d in c["stageDirs"]], []) \
                + ["--out", "<out>/" + rel_out] + list(c.get("args", []))
            rc, so, se = run_tool([TOOLS["experiments/pipeline/combine_stages.py"]] + argv[1:argv.index("--out")]
                                  + ["--out", os.path.join(out, rel_out)] + list(c.get("args", [])), root)
            if rc not in (0, 1):
                raise Refusal("combine_stages.py for %s exited %d: %s" % (c["name"], rc, se.strip()[-400:]))
            worst = max(worst, rc)
            records = {d: stage_status(root, d) for d in c["stageDirs"]}
            steps.append({"name": c["name"], "kind": "combine", "experiment": c.get("experiment"),
                          "command": ["python3", "-I"] + argv, "argsSources": c.get("argsSources", []),
                          "defaultsUsed": c.get("defaultsUsed", "not stated"), "exitCode": rc,
                          "stdout": so.splitlines(),
                          "sources": [{"dir": d, "rawSha256SumsSha256": raw_sums_sha(root, d), "runRecord": records[d]}
                                      for d in c["stageDirs"]]})
            sources[rel_out] = list(c["stageDirs"])
            statuses[rel_out] = {d: records[d]["status"] for d in c["stageDirs"]}
        for r in lst.get("runs", []):
            rel_out = "runs/%s" % r["name"]
            status = run_status(root, r)
            rr = ["--run-record", r["runnerDir"] + "/run-record.json"] if "runRecordSha256" in status else []
            rr += ["--post-run", r["postRunDir"]] if r.get("postRunDir") else []
            argv = ["experiments/derive/derive_tables.py", "--raw", r["raw"], "--out", "<out>/" + rel_out] + rr
            rc, so, se = run_tool([TOOLS["experiments/derive/derive_tables.py"], "--raw", r["raw"], "--out",
                                   os.path.join(out, rel_out)] + rr, root)
            if rc != 0:
                raise Refusal("derive_tables.py for %s exited %d: %s" % (r["name"], rc, se.strip()[-400:]))
            with open(os.path.join(out, rel_out, "provenance.json")) as f:
                prov = json.load(f)
            got = prov.get("deriveVersion")
            if got != DERIVE_RULE:
                raise Refusal("%s: derive_tables.py wrote deriveVersion %r, not %s" % (r["name"], got, DERIVE_RULE))
            missing = [x for x in r.get("expectOutputs", []) if x not in so.splitlines()]
            if missing:
                raise Refusal("%s: expected outputs not written by derive_tables.py: %s" % (r["name"], ", ".join(missing)))
            step = {"name": r["name"], "kind": "derive", "command": ["python3", "-I"] + argv, "exitCode": rc,
                    "stdout": so.splitlines(), "runRecord": status,
                    "sources": [{"dir": r["raw"], "rawSha256SumsSha256": raw_sums_sha(root, r["raw"])}]}
            if "expectOutputs" in r:
                step["expectOutputs"] = {"names": list(r["expectOutputs"]), "result": "all written"}
            if r.get("postRunDir"):
                cpu = prov.get("emrCpu") if isinstance(prov.get("emrCpu"), dict) else {}
                at = cpu.get("collectedAtUtc")
                if cpu.get("collectedAfterRun") is not True or not D.is_timestamp(at) or not at.endswith("Z"):
                    raise Refusal("%s: provenance.json does not carry emrCpu with collectedAfterRun true and a UTC "
                                  "collectedAtUtc from %s" % (r["name"], r["postRunDir"]))
                coll = os.path.dirname(r["postRunDir"].rstrip("/"))
                post = {"dir": r["postRunDir"], "collectedAfterRun": True, "collectedAtUtc": at}
                step["sources"].append(dict(post, collectionSha256SumsSha256=raw_sums_sha(root, coll)))
                for name in list(cpu.get("outputs", [])) + ["provenance.json"]:
                    post_files["%s/%s" % (rel_out, name)] = post
                c = collections.setdefault(coll, {"collectedAfterRun": True, "collectedAtUtc": at, "runs": [],
                                                  "sha256SumsSha256": raw_sums_sha(root, coll),
                                                  "collectionJsonSha256": (cpu.get("source") or {}).get(
                                                      "inputsSha256", {}).get("collection.json", "not recorded")})
                c["runs"].append(r["name"])
            steps.append(step)
            sources[rel_out] = [r["raw"]]
            statuses[rel_out] = status["status"]
        known = D.known_accounts_in_dirs([os.path.join(root, d) for d in raw_dirs + post_colls])
        files = []
        for d, dirs, names in os.walk(out):
            dirs.sort()
            for n in sorted(names):
                p = os.path.join(d, n)
                rel = os.path.relpath(p, out).replace(os.sep, "/")
                with open(p, "rb") as f:
                    data = f.read()
                D.assert_masked(data.decode("utf-8", "replace"), known, rel)
                bad = non_utc(rel, data)
                if bad:
                    raise ValueError("%s: timestamps that are not UTC at %s" % (rel, ", ".join(bad[:5])))
                top = "/".join(rel.split("/")[:2])
                files.append({"path": rel, "sha256": hashlib.sha256(data).hexdigest(), "bytes": len(data),
                              "sources": sources.get(top, []), "runStatus": statuses.get(top, "not recorded")})
                if rel in post_files:  # derived (in part) from a post-run collection: both sources, marked
                    files[-1]["sources"] = sources.get(top, []) + [post_files[rel]["dir"]]
                    files[-1]["postRunSource"] = post_files[rel]
        files.sort(key=lambda f: f["path"])
        index = {"schema": "experiment-derived-set-index-v1", "rule": RULE,
                 "regenerate": "python3 -I experiments/derive/derive_all.py --list %s --out <new directory>"
                               % (os.path.relpath(os.path.realpath(a.list), root).replace(os.sep, "/")
                                  if os.path.realpath(a.list).startswith(root + os.sep) else a.list),
                 "list": {"path": (os.path.relpath(os.path.realpath(a.list), root).replace(os.sep, "/")
                                   if os.path.realpath(a.list).startswith(root + os.sep)
                                   else "<outside the root>/" + os.path.basename(a.list)),
                          "sha256": sha_file(a.list)},
                 "tools": {k: sha_file(v) for k, v in sorted(TOOLS.items())},
                 "rules": {"derive": DERIVE_RULE, "combine": "experiment-combine/2", "derivedOutput": D.RULE},
                 "timezone": "every timestamp in the derived files is UTC (...Z); the atRaw column of capacity.csv, "
                             "emr-metrics.csv and emr-cpu.csv holds the raw value",
                 "accountCheck": {"knownAccountIdCount": len(known), "filesChecked": len(files), "result": "passed"},
                 "runSelection": lst.get("runSelection", "not given in the list file"),
                 "steps": steps, "files": files}
        if collections:
            index["postRunCollections"] = collections
        text = json.dumps(index, indent=2, sort_keys=True) + "\n"
        D.assert_masked(text, known, "INDEX.json")
        with open(os.path.join(out, "INDEX.json"), "x") as f:
            f.write(text)
        sums = [(f["path"], f["sha256"]) for f in files] + [("INDEX.json", hashlib.sha256(text.encode()).hexdigest())]
        with open(os.path.join(out, "SHA256SUMS"), "x") as f:
            f.write("".join("%s  %s\n" % (h, p) for p, h in sorted(sums)))
    except Refusal as e:
        print("::fail:: %s; no INDEX.json written" % e, file=sys.stderr)
        return 2
    except ValueError as e:
        print("::fail:: %s; no INDEX.json written" % e, file=sys.stderr)
        return 2
    except D.AccountIdLeak as e:
        print("::fail:: %s; no INDEX.json written" % e, file=sys.stderr)
        return 3
    print("derived set: %d files, %d steps, combine chain problems: %s; INDEX.json and SHA256SUMS written"
          % (len(files), len(steps), "yes" if worst else "none"))
    return worst


if __name__ == "__main__":
    sys.exit(main())
