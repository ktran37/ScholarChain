#!/usr/bin/env python3
"""Freeze the small files of the local 10k preflight P16-WO-P0 into the committed evidence tree
(owner: experiment-engineer; P16-WO-01 item 4; rule p16-freeze-p0/1). Read-only on P0.

What is frozen (manifest `p0.freeze`): manifest.json, hadoop/compare-phase15.json,
spark/compare-phase15.json, stage-times.json, spark/config/derivation.diff, the logs/ stdout and
stderr files (smoke.out is the smoke stage's stdout), trimmed, and P0's own SHA256SUMS of the
full 1.7 GB tree, copied byte for byte after it is checked against the manifest's sha256 and every
listed file is re-hashed (the raw tree stays in target/).

Rules:
  * Every P0 file is verified against P0's SHA256SUMS before it is read.
  * Redaction p16-redact/1 (p16lib.redact): repository root, home directory, scratch and temp
    paths, the login name, *.local host names, private IPv4 addresses, ARN account IDs. Numbers,
    hashes and timestamps are kept. The copied SHA256SUMS holds relative paths only and is
    checked to need no redaction.
  * Trim p16-trim/1: a log of more than 400 lines keeps its first 200 and last 200 lines with one
    marker line between them that states the lines omitted and the raw file's sha256 and bytes.
  * Credential scan: AWS access-key IDs, PEM private-key headers, bearer tokens and Anthropic
    keys. Any hit stops the freeze (exit 3) naming the file and the count, never the value.
  * After redaction no output may still contain the home directory, the repository root, the
    login name, a private IPv4 address or an ARN account ID (exit 3 otherwise).
  * Output: a NEW directory; REDACTION-INDEX.json records per file the raw sha256 and bytes, the
    frozen sha256, the replacement counts per kind and the trim; FROZEN-SHA256SUMS covers every
    frozen file. Files are read-only afterwards.
"""

import argparse
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-freeze-p0/1"
TRIM_RULE = "p16-trim/1"
KEEP = 200


def decode_errors(raw):
    try:
        raw.decode("utf-8")
        return "none"
    except UnicodeDecodeError:
        return "invalid UTF-8 replaced by U+FFFD"


def trim(text, raw_sha, raw_bytes):
    lines = text.split("\n")
    trailing = text.endswith("\n")
    if trailing:
        lines = lines[:-1]
    if len(lines) <= 2 * KEEP:
        return text, None
    omitted = len(lines) - 2 * KEEP
    marker = "[... %d lines omitted by %s; raw file sha256 %s, %d bytes ...]" % (omitted, TRIM_RULE, raw_sha, raw_bytes)
    out = "\n".join(lines[:KEEP] + [marker] + lines[-KEEP:]) + ("\n" if trailing else "")
    return out, {"rule": TRIM_RULE, "linesTotal": len(lines), "linesKept": 2 * KEEP, "linesOmitted": omitted}


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--root", default=L.REPO_ROOT)
    ap.add_argument("--home", default=None, help="tests only: the home directory to redact")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    m = L.load_manifest(a.manifest)
    inp = L.Inputs(m, root)
    spec = m["p0"]["freeze"]
    p0_root = inp.p0_root()
    sums = inp.p0_sums()
    bad = [r for r, h in sums.items() if not os.path.isfile(os.path.join(p0_root, r)) or L.sha256_file(os.path.join(p0_root, r)) != h]
    if bad:
        raise L.SuiteError("%d P0 file(s) fail P0's SHA256SUMS (first: %s)" % (len(bad), bad[0]))
    ctx = L.redaction_context(root, home=a.home)
    files = list(spec["files"]) + sorted(r for r in sums if r.startswith("logs/") and
                                         (r.endswith(".stdout") or r.endswith(".stderr") or r in spec.get("extraLogs", [])))
    frozen, index, problems = {}, {}, []
    for rel in files:
        p = inp.p0_file(rel)
        with open(p, "rb") as fh:
            raw = fh.read()
        text = raw.decode("utf-8", errors="replace")
        hits = L.credential_hits(text)
        if hits:
            problems.append("%s: credential pattern(s) %s" % (rel, ", ".join("%s x%d" % kv for kv in sorted(hits.items()))))
            continue
        red, counts = L.redact(text, ctx)
        tr = None
        if rel.startswith("logs/"):
            red, tr = trim(red, L.sha256_bytes(raw), len(raw))
        leftover = [k for k, v in (("homeDir", ctx["home"]), ("repoRoot", ctx["repo"])) if v and v in red]
        u = ctx.get("user") or ""
        if len(u) >= 3 and re.search(r"(?<![A-Za-z0-9_])" + re.escape(u) + r"(?![A-Za-z0-9_])", red):
            leftover.append("userName")
        if L.PRIVATE_IPV4.search(red):
            leftover.append("privateIpv4")
        if L.ARN_ACCOUNT.search(red):
            leftover.append("arnAccountId")
        if leftover:
            problems.append("%s: still holds %s after redaction" % (rel, ", ".join(leftover)))
            continue
        frozen[rel] = red.encode("utf-8")
        index[rel] = {"rawSha256": L.sha256_bytes(raw), "rawBytes": len(raw), "redactions": counts, "trim": tr,
                      "decodeErrors": decode_errors(raw)}
    with open(os.path.join(p0_root, "SHA256SUMS"), "rb") as fh:
        sums_raw = fh.read()
    red_sums, c = L.redact(sums_raw.decode("utf-8"), ctx)
    if red_sums.encode("utf-8") != sums_raw:
        problems.append("SHA256SUMS: would need redaction (%s); not copied byte for byte" % c)
    if problems:
        sys.stderr.write("::error:: freeze refused:\n  " + "\n  ".join(problems) + "\n")
        return 3
    out = L.Output(a.out)
    for rel in files:
        out.text(rel, frozen[rel].decode("utf-8"))
        index[rel]["frozenSha256"] = L.sha256_bytes(frozen[rel])
    out.text("SHA256SUMS", sums_raw.decode("utf-8"))
    out.json("REDACTION-INDEX.json", {
        "rule": RULE, "redactionRule": "p16-redact/1 (experiments/p16-evaluation/p16lib.py redact())", "trimRule": TRIM_RULE,
        "source": {"p0Root": m["p0"]["root"], "sha256sumsSha256": m["p0"]["sha256sumsSha256"],
                   "filesInP0": len(sums), "allP0FilesVerified": True},
        "sha256sumsCopiedByteForByte": True,
        "credentialScan": {"patterns": sorted(L.CREDENTIAL_PATTERNS), "hits": 0},
        "files": index,
        "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__)),
    })
    lines = []
    for rel in sorted(out.files):
        lines.append("%s  %s\n" % (L.sha256_file(os.path.join(out.path, rel)), rel))
    out.text("FROZEN-SHA256SUMS", "".join(lines))
    out.files.remove("SHA256SUMS")
    # The copied SHA256SUMS keeps its P0 name; the closing sums of this output go to FROZEN-SHA256SUMS
    # (written above), so Output.close() must not write a second SHA256SUMS.
    for rel in out.files + ["SHA256SUMS"]:
        os.chmod(os.path.join(out.path, rel), 0o444)
    print("::ok:: froze %d P0 files (+ SHA256SUMS of %d files) into %s" % (len(files), len(sums), a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
