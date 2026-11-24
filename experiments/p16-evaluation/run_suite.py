#!/usr/bin/env python3
"""The Phase 16 evaluation suite runner (owner: experiment-engineer; P16-WO-01; rule p16-suite/1).

  verify-inputs  hash every manifest input, the P0 SHA256SUMS, the benchmark pins and the factory
                 scan set; parse each JSON and JSON-lines input. Computes NO metric and writes
                 nothing (stdout only). Safe before the human's record.
  run            WO-03 only, as one step of the approved experiment p16-evaluation
                 (experiments/p16-evaluation/p16-evaluation.manifest.json, run by
                 scripts/run-experiment.sh, which checks the human record
                 docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md): every offline
                 group script, each into its own new subdirectory of --out, then RUN-SHA256SUMS.
                 Refuses unless --suite-sha256 equals the suite definitions file's sha256, so the
                 approved experiment manifest (which quotes it) binds the definitions.

No AWS, no model call, no network. `evaluate-held-out` is NOT called from here: it runs once in
WO-03 by its own command (manifest `groups.1-entity-resolution.wo03Commands`), and its report is
passed in with --held-out-report.
"""

import argparse
import json
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-suite/1"
HERE = os.path.dirname(os.path.abspath(__file__))
GROUP_SCRIPTS = (
    ("2-graph-correctness", "graph_correctness.py"),
    ("3-retrieval", "retrieval_metrics.py"),
    ("4-answer-quality", "answer_quality.py"),
    ("5-performance-elasticity", "performance.py"),
    ("6-agentic-factory", "factory_metrics.py"),
)


def verify(m, root):
    inp = L.Inputs(m, root)
    rows, bad = [], []
    for name in sorted(m["inputs"]):
        try:
            p = inp.path(name)
            note = ""
            if p.endswith(".jsonl"):
                note = "%d rows" % len(L.load_jsonl(p))
            elif p.endswith(".json"):
                L.load_json(p)
                note = "json"
            rows.append((name, "OK", note))
        except (L.SuiteError, ValueError, OSError) as e:
            rows.append((name, "FAIL", str(e)))
            bad.append(name)
    try:
        sums = inp.p0_sums()
        for rel in (m["p0"]["erManifest"], m["p0"]["sparkRunDir"] + "/_run-manifest.json", "spark/compare-phase15.json"):
            inp.p0_file(rel)
        rows.append(("p0:SHA256SUMS", "OK", "%d files listed; 3 spot files verified" % len(sums)))
    except L.SuiteError as e:
        rows.append(("p0:SHA256SUMS", "FAIL", str(e)))
        bad.append("p0")
    b = m["benchmark"]
    for key in ("splitManifest", "labels", "rule2Labels", "queue", "approvalRecord"):
        spec = b["erGoldSet"][key]
        try:
            p = L.resolve(root, spec["path"])
            got = L.sha256_file(p)
            ok = got == spec["sha256"]
            rows.append(("benchmark.erGoldSet." + key, "OK" if ok else "FAIL", "" if ok else "sha256 %s" % got))
            if not ok:
                bad.append(key)
        except (L.SuiteError, OSError) as e:
            rows.append(("benchmark.erGoldSet." + key, "FAIL", str(e)))
            bad.append(key)
    sm = L.load_json(L.resolve(root, b["erGoldSet"]["splitManifest"]["path"]))
    for k, want in (("status", "FROZEN"), ("splitVersion", b["erGoldSet"]["splitVersion"]),
                    ("manifestSha256", b["erGoldSet"]["splitManifest"]["manifestSha256Field"]),
                    ("heldOutPairs", b["erGoldSet"]["heldOutPairs"]), ("labelledPairs", b["erGoldSet"]["labelledPairs"])):
        ok = sm.get(k) == want
        rows.append(("splitManifest." + k, "OK" if ok else "FAIL", "" if ok else repr(sm.get(k))))
        if not ok:
            bad.append("split." + k)
    import factory_metrics as F
    try:
        files = F.scan_files(root, m["factoryCountingRules"]["phases"])
        dg = F.tree_digest(files)
        ok = dg == m["factoryCountingRules"]["scanDigestSha256"]
        rows.append(("factory.scanDigest", "OK" if ok else "FAIL", "%d files%s" % (len(files), "" if ok else "; digest " + dg)))
        if not ok:
            bad.append("factory")
    except L.SuiteError as e:
        rows.append(("factory.scanDigest", "FAIL", str(e)))
        bad.append("factory")
    return rows, bad


def run(m, root, manifest_path, out_dir, suite_sha, held_out):
    msha = L.sha256_file(manifest_path)
    if msha != suite_sha:
        raise L.SuiteError("suite definitions sha256 %s differs from --suite-sha256 %s (the approved experiment manifest quotes the latter)" % (msha, suite_sha))
    rows, bad = verify(m, root)
    if bad:
        raise L.SuiteError("input verification failed: %s" % ", ".join(bad))
    if os.path.lexists(out_dir):
        raise L.SuiteError("output %s exists" % out_dir)
    os.mkdir(out_dir)
    steps = []
    py = [sys.executable, "-I"]

    def norm(t):
        """Review B finding 5: no absolute or run-specific path in run.json, so two runs of the same
        suite into different directories give identical bytes (D8 rerun comparison)."""
        return t.replace(out_dir, "<OUT>").replace(root + "/", "").replace(root, "<REPO>")
    plan = [(g, [os.path.join(HERE, s), "--manifest", manifest_path, "--root", root, "--out", os.path.join(out_dir, g)])
            for g, s in GROUP_SCRIPTS]
    er = [os.path.join(HERE, "er_summary.py"), "--manifest", manifest_path, "--root", root, "--out", os.path.join(out_dir, "1-entity-resolution")]
    if held_out:
        er += ["--held-out-report", held_out]
    plan.insert(0, ("1-entity-resolution", er))
    for g, args in plan:
        p = subprocess.run(py + args, capture_output=True, text=True)
        steps.append({"group": g, "command": norm(" ".join(["python3", "-I"] + args)),
                      "exit": p.returncode, "stdout": norm(p.stdout[-2000:]), "stderr": norm(p.stderr[-2000:])})
    status = "SUCCEEDED" if all(s["exit"] == 0 for s in steps) else "FAILED"
    # the suite's own record; the run-experiment.sh run record holds the start and end times
    git = subprocess.run(["git", "-C", root, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    with open(os.path.join(out_dir, "run.json"), "x", encoding="utf-8") as fh:
        json.dump({"rule": RULE, "status": status, "suiteDefinitions": os.path.relpath(manifest_path, root),
                   "experimentId": os.environ.get("SC_EXPERIMENT_ID", L.NOT_RECORDED),
                   "commitSha": git, "suiteSha256": msha, "steps": steps, "costUsd": 0, "awsCalls": "none", "modelCalls": "none"},
                  fh, indent=1, sort_keys=True)
        fh.write("\n")
    lines = []
    for dp, dns, fns in os.walk(out_dir):
        dns.sort()
        for fn in sorted(fns):
            p = os.path.join(dp, fn)
            lines.append("%s  %s\n" % (L.sha256_file(p), os.path.relpath(p, out_dir)))
    with open(os.path.join(out_dir, "RUN-SHA256SUMS"), "x", encoding="utf-8") as fh:
        fh.write("".join(sorted(lines, key=lambda x: x.split("  ", 1)[1])))
    print("::done:: suite run %s: %s" % (status, out_dir))
    return 0 if status == "SUCCEEDED" else 1


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("command", choices=("verify-inputs", "run"))
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--root", default=L.REPO_ROOT)
    ap.add_argument("--out")
    ap.add_argument("--suite-sha256")
    ap.add_argument("--held-out-report")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    mp = os.path.abspath(a.manifest)
    m = L.load_manifest(mp)
    if a.command == "verify-inputs":
        rows, bad = verify(m, root)
        for r in rows:
            print("%-40s %-4s %s" % r)
        print("::%s:: %d checks, %d failed" % ("ok" if not bad else "error", len(rows), len(bad)))
        return 0 if not bad else 2
    if not a.out or not a.suite_sha256:
        raise L.SuiteError("run needs --out and --suite-sha256")
    return run(m, root, mp, os.path.abspath(a.out), a.suite_sha256, a.held_out_report)


if __name__ == "__main__":
    L.run_main(main)
