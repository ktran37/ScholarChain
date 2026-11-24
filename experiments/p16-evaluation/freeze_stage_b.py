#!/usr/bin/env python3
"""Stage the freeze of P16-WO-03 stage B (owner: experiment-engineer; rule p16-freeze-b/3).
Read-only on every raw directory. Writes one NEW staging directory (create-only, read-only after).

Inputs, per run (repeatable):
  --run <label>=<raw outputDir>[@<runner dir>]   the raw outputDir holds the runner's SHA256SUMS;
                                                 the runner dir holds run-record.json, manifest.json
                                                 and command.log (scripts/run-experiment.sh); every
                                                 entry of it is staged
  --local-only <label>:<relative prefix>         raw files under this prefix are NOT staged; they
                                                 stay local and are listed by sha256 (D8)
  --extra <label>:<repository-relative file>     one more committed file (for example a run claim)
  --max-bytes N                                  a raw file larger than N bytes stays local (default 1 MiB)

Rules:
  * Every raw file is verified against its run's SHA256SUMS before it is read, and every regular
    file under the raw directory must be listed or be named SHA256SUMS (the runner excludes that
    name); otherwise exit 2 and nothing is written. A nested SHA256SUMS has no line in the run's
    SHA256SUMS: its sha256 is taken at staging time and the file is named in the index.
  * A raw file is staged when it is not under a --local-only prefix, is at most --max-bytes, has no
    NUL byte, has no compressed or archive suffix and decodes as UTF-8. Every other raw file stays
    local and is listed in <label>/LOCAL-ONLY-SHA256SUMS (`shasum -a 256 -c` from the raw directory)
    and, with its size and the reason, in REDACTION-INDEX.json (localOnlyFiles).
  * A runner or extra file must be a regular file (no symlink) of UTF-8 text without a NUL byte; a run
    label and a staged path must be unique. Otherwise exit 2 and nothing is written.
    The raw SHA256SUMS itself is staged as <label>/raw/SHA256SUMS.
  * No staged file is trimmed or filtered; redaction is the only change.
  * Redaction p16-freeze-b/3 = p16-redact/1 (p16lib.redact: repository root, home directory,
    scratch and temp paths, login name, *.local hosts, private IPv4, ARN account IDs) followed by
    the identifier patterns of Phase 15 experiment-redact/3 (experiments/derive/redact_raw.py):
    account IDs in AWS URLs, ECR hosts and account keys, every other run of a known account ID,
    CloudFront, ALB, Neptune and EC2 host names, AWS access-key IDs, bearer tokens, e-mail
    addresses; then (rule /3) the login name followed by digits and IPv6 link-local addresses; then
    (rule /2, account-prose) a standalone 12-digit number that follows the word
    "account(s)" within 24 non-digit characters on its line, for example a public AWS-owned account
    number in prose; such a number is then a known account ID, so every other standalone run of it is
    replaced too. Other numbers, hashes and timestamps are kept. An account-prose number that is a
    bare JSON number makes the JSON unparsable: the value check fails (fail closed).
  * Value check per staged file: every timestamp equal; for JSON and JSON lines, the redacted copy
    parses, has the same number of documents, every number, boolean and null is equal, and every
    string that is a whole number is equal (except the value of an account key or a known account
    ID; as experiment-redact/3). For other text, the redacted copy is the raw text with only the
    placeholders' spans replaced: every other byte is equal and in order (so every number too).
  * NOT covered: public IPv4 (kept, counted as ipv4LikeKept), IPv6 other than link-local, host names
    outside the listed patterns, the login name inside a longer word, 12-digit numbers inside a
    longer identifier; a private-IPv4-like number is replaced without an address-context check
    (experiment-redact/3 has one); the text check does not bound what a placeholder replaced.
  * Credential scan (p16lib.CREDENTIAL_PATTERNS) on every staged text BEFORE redaction: any hit
    stops the freeze (exit 3), naming the file and the count, never the value.
  * Leftover scan after redaction (staged files and REDACTION-INDEX.json): home directory, repository root, login name, "/Users/",
    private IPv4, ARN account ID, known account IDs, access-key IDs, AWS host names, (rule /3) the login
    name followed by digits, IPv6 link-local and (rule /2) any
    standalone 12-digit number must not remain (exit 3 otherwise). Standalone: not next to a letter,
    digit or "_" (so not part of a hash or ID) and not part of a decimal number. In JSON, keys and
    string values are scanned; a bare JSON number is a measured value and is kept.
  * Output: <out>/REDACTION-INDEX.json (per file: source path, raw sha256 and bytes, staged sha256,
    replacements by kind, value check); <out>/FROZEN-SHA256SUMS over every other staged file.
Exit: 0 staged; 1 a value check failed (files still written and listed); 2 an input check failed;
3 a credential or leftover hit (nothing written).
"""

import argparse
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "derive"))
import p16lib as L  # noqa: E402
import redact_raw as R  # noqa: E402

RULE = "p16-freeze-b/3"
# the Phase 15 experiment-redact/3 patterns that p16-redact/1 does not already cover
EXTRA_KINDS = ("url-account", "ecr-host-account", "account-key", "cloudfront-host", "alb-host", "neptune-host",
               "ec2-host", "aws-key-id", "bearer", "email")
EXTRA = [(k, rx, rep) for k, rx, rep in R.PATTERNS if k in EXTRA_KINDS]
TWELVE = r"(?<![A-Za-z0-9_])(?<!\d\.)%s(?![A-Za-z0-9_]|\.\d)"
TWELVE_RE = re.compile(TWELVE % r"\d{12}")
ACCOUNT_PROSE = re.compile(r"((?i:\baccounts?\b)[^0-9\n]{0,24})" + TWELVE % r"(?P<id>\d{12})")
LINK_LOCAL_IPV6 = re.compile(r"(?i)(?<![0-9a-f:])fe[89ab][0-9a-f](?::{1,2}[0-9a-f]{1,4}){1,7}(?:%[a-z0-9]+)?(?![0-9a-z:])")
LEFTOVER = {
    "linkLocalIpv6": LINK_LOCAL_IPV6,
    "usersPath": re.compile(r"/Users/[A-Za-z0-9._-]+"),
    "awsKeyId": re.compile(r"\b(AKIA|ASIA|AROA|AIDA)[A-Z0-9]{12,20}\b"),
    "awsHost": re.compile(r"\b[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.(?:elb|neptune)\.amazonaws\.com\b|"
                          r"\b[a-z0-9]{8,20}\.cloudfront\.net\b|\bip-\d{1,3}-\d{1,3}-\d{1,3}-\d{1,3}\b"),
}


class Refused(Exception):
    def __init__(self, code, msg):
        super().__init__(msg)
        self.code = code


def known_patterns(texts):
    """(patterns, the in-context account IDs, the account-prose ones) over all texts."""
    texts = list(texts)
    context = R.known_accounts(texts)
    prose = {m.group("id") for t in texts for m in ACCOUNT_PROSE.finditer(t)} - context
    return ([re.compile(r"(?<!\d)%s(?!\d)" % a) for a in sorted(context)] + [re.compile(TWELVE % a) for a in sorted(prose)],
            context, prose)


def user_digits(ctx):
    """The login name followed by digits (for example an account name made from it), as a whole word."""
    u = ctx.get("user") or ""
    return re.compile(r"(?<![A-Za-z0-9_])%s\d+(?![A-Za-z0-9_])" % re.escape(u)) if len(u) >= 3 else None


def redact(text, ctx, known):
    red, counts = L.redact(text, ctx)
    names = [("user-digits", user_digits(ctx), "<USER>")] if user_digits(ctx) else []
    for kind, rx, rep in EXTRA + names + [("link-local-ipv6", LINK_LOCAL_IPV6, "<LINK-LOCAL-IPV6>"), ("account-prose", ACCOUNT_PROSE, r"\1<ACCOUNT-ID>")] \
            + [("known-account-id", rx, "<ACCOUNT-ID>") for rx in known]:
        red, c = rx.subn(rep, red)
        if c:
            counts[kind] = counts.get(kind, 0) + c
    return red, counts


PLACEHOLDER = re.compile(r"<(?:REPO|HOME|SCRATCH|TMPDIR|USER|HOST|PRIVATE-IPV4|ACCOUNT-ID|CLOUDFRONT-HOST|ALB-HOST|NEPTUNE-HOST|EC2-HOST|"
                         r"REDACTED|TOKEN|EMAIL|LINK-LOCAL-IPV6)>")


def same_outside_placeholders(raw, red):
    """True when red is raw with each placeholder in place of some span (leftmost match of the literal
    parts, which finds an alignment whenever one exists; the first and last part are anchored)."""
    parts = PLACEHOLDER.split(red)
    if len(parts) == 1:
        return raw == red
    pos, end = len(parts[0]), len(raw) - len(parts[-1])
    if not raw.startswith(parts[0]) or not raw.endswith(parts[-1]) or end < pos:
        return False
    for part in parts[1:-1]:
        i = raw.find(part, pos, end)
        if i < 0:
            return False
        pos = i + len(part)
    return True


def value_check(raw, red, is_json, ids=()):
    if L_TS.findall(raw) != L_TS.findall(red):
        return False, "timestamps differ"
    if is_json:
        ra, rb = R.parse_json_docs(raw), R.parse_json_docs(red)
        if ra is not None:
            if rb is None:
                return False, "redacted JSON does not parse"
            if len(ra) != len(rb):
                return False, "the number of JSON documents differs"
            la = [(p, v) for d in ra for p, v in R._leaves(d) if not isinstance(v, str)]
            lb = [(p, v) for d in rb for p, v in R._leaves(d) if not isinstance(v, str)]
            if la != lb:
                return False, "a number, boolean or null differs"
            sb = {(i, p): v for i, d in enumerate(rb) for p, v in R._leaves(d)}
            for i, d in enumerate(ra):
                for p, v in R._leaves(d):
                    if isinstance(v, str) and R.NUMBER_STR.match(v) and p.rsplit("/", 1)[-1] not in R.ACCOUNT_KEYS \
                            and v not in ids and sb.get((i, p)) != v:
                        return False, "a numeric string differs"
            return True, "json values equal"
    if not same_outside_placeholders(raw, red):
        return False, "text outside the placeholders differs"
    return True, "text outside the placeholders equal"


L_TS = R.TS_RE


def leftovers(text, ctx, known, is_json=False):
    found = []
    for k, v in (("homeDir", ctx["home"]), ("repoRoot", ctx["repo"])):
        if v and v in text:
            found.append(k)
    u = ctx.get("user") or ""
    if len(u) >= 3 and re.search(r"(?<![A-Za-z0-9_])" + re.escape(u) + r"(?![A-Za-z0-9_])", text):
        found.append("userName")
    if L.PRIVATE_IPV4.search(text):
        found.append("privateIpv4")
    if L.ARN_ACCOUNT.search(text):
        found.append("arnAccountId")
    if user_digits(ctx) and user_digits(ctx).search(text):
        found.append("userNameDigits")
    if any(rx.search(text) for rx in known):
        found.append("knownAccountId")
    docs = R.parse_json_docs(text) if is_json else None
    words = text if docs is None else "\n".join("%s %s" % (p, v if isinstance(v, str) else "") for d in docs for p, v in R._leaves(d))
    if TWELVE_RE.search(words):
        found.append("twelveDigits")
    for k, rx in LEFTOVER.items():
        if rx.search(text):
            found.append(k)
    return found


def read_verified_run(raw_dir):
    """({rel: sha256} of every listed file, each verified; [nested SHA256SUMS, unlisted])."""
    sums_path = os.path.join(raw_dir, "SHA256SUMS")
    if not os.path.isfile(sums_path):
        raise Refused(2, "%s has no SHA256SUMS" % raw_dir)
    sums = L.read_sums(sums_path)
    on_disk = set()
    for d, dirs, files in os.walk(raw_dir):
        for n in dirs:
            if os.path.islink(os.path.join(d, n)):
                raise Refused(2, "%s is a symlink" % os.path.join(d, n))
        dirs.sort()
        for n in files:
            p = os.path.join(d, n)
            if os.path.islink(p) or not os.path.isfile(p):
                raise Refused(2, "%s is not a regular file" % p)
            on_disk.add(os.path.relpath(p, raw_dir).replace(os.sep, "/"))
    extra = on_disk - set(sums)
    nested = sorted(r for r in extra if r.endswith("/SHA256SUMS"))
    unlisted = sorted(extra - set(nested) - {"SHA256SUMS"})
    missing = sorted(set(sums) - on_disk)
    if unlisted or missing:
        raise Refused(2, "%s: %d unlisted and %d missing file(s) (first: %s)"
                      % (raw_dir, len(unlisted), len(missing), (unlisted + missing)[0]))
    for rel in sorted(sums):
        if L.sha256_file(os.path.join(raw_dir, rel)) != sums[rel]:
            raise Refused(2, "%s: %s differs from SHA256SUMS" % (raw_dir, rel))
    return sums, nested


def stageable(rel, path, local_prefixes, max_bytes):
    """(bytes, None) when the file is staged; (None, reason) when it stays local."""
    for pre in local_prefixes:
        if rel.startswith(pre):
            return None, "under local-only prefix %s" % pre
    if os.path.getsize(path) > max_bytes:
        return None, "larger than %d bytes" % max_bytes
    with open(path, "rb") as fh:
        data = fh.read()
    if rel.endswith(R.SKIP_SUFFIX) or b"\0" in data:
        return None, "compressed or binary"
    try:
        data.decode("utf-8")
    except UnicodeDecodeError:
        return None, "not UTF-8 text"
    return data, None


def read_text(path):
    """The bytes of a runner or extra file; refuses anything but a regular file of UTF-8 text."""
    if os.path.islink(path) or not os.path.isfile(path):
        raise Refused(2, "%s is not a regular file" % path)
    with open(path, "rb") as fh:
        data = fh.read()
    try:
        data.decode("utf-8")
    except UnicodeDecodeError:
        data = b"\0"
    if b"\0" in data:
        raise Refused(2, "%s is not UTF-8 text" % path)
    return data


def rel_to_repo(p, root):
    rp = os.path.realpath(p)
    return os.path.relpath(rp, root) if rp.startswith(root + os.sep) else "<outside the repository>/" + os.path.basename(rp)


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--run", action="append", required=True)
    ap.add_argument("--local-only", action="append", default=[])
    ap.add_argument("--extra", action="append", default=[])
    ap.add_argument("--max-bytes", type=int, default=1048576)
    ap.add_argument("--out", required=True)
    ap.add_argument("--root", default=L.REPO_ROOT)
    ap.add_argument("--home", default=None, help="tests only: the home directory to redact")
    a = ap.parse_args(argv)
    root = os.path.realpath(a.root)
    ctx = L.redaction_context(root, home=a.home)
    if os.path.lexists(a.out):
        raise Refused(2, "--out %s exists; the freeze writes a new directory" % a.out)

    runs, local = [], {}
    for spec in a.run:
        label, _, rest = spec.partition("=")
        raw, _, runner = rest.partition("@")
        if not label or not raw or not re.match(r"^[A-Za-z0-9._-]+$", label):
            raise Refused(2, "bad --run %s" % spec)
        if label in (r[0] for r in runs):
            raise Refused(2, "duplicate --run label %s" % label)
        runs.append((label, raw, runner or None))
    labels = {r[0] for r in runs}
    for spec in a.local_only:
        label, _, pre = spec.partition(":")
        if label not in labels or not pre:
            raise Refused(2, "bad --local-only %s" % spec)
        local.setdefault(label, []).append(pre)
    extras = {}
    for spec in a.extra:
        label, _, path = spec.partition(":")
        if label not in labels or not path:
            raise Refused(2, "bad --extra %s" % spec)
        extras.setdefault(label, []).append(path)

    # 1. read and verify everything
    items, run_index = [], {}   # items: (staged rel, source path, bytes, kind)
    for label, raw, runner in runs:
        sums, nested = read_verified_run(raw)
        staged, local_only = 0, []
        for rel in sorted(sums) + nested + ["SHA256SUMS"]:
            path = os.path.join(raw, rel)
            data, why = stageable(rel, path, local.get(label, []), a.max_bytes)
            if data is None:
                local_only.append((rel, L.sha256_file(path), os.path.getsize(path), why))
                continue
            if rel in sums and L.sha256_bytes(data) != sums[rel]:
                raise Refused(2, "%s: %s changed while it was read" % (raw, rel))
            items.append(("%s/raw/%s" % (label, rel), path, data, "raw"))
            staged += 1
        runner_files = []
        if runner:
            if not os.path.isdir(runner):
                raise Refused(2, "%s is not a directory" % runner)
            for n in sorted(os.listdir(runner)):
                p = os.path.join(runner, n)
                items.append(("%s/runner/%s" % (label, n), p, read_text(p), "runner"))
                runner_files.append(n)
        for path in extras.get(label, []):
            p = os.path.join(root, path)
            rel = "%s/extra/%s" % (label, os.path.basename(path))
            if rel in (i[0] for i in items):
                raise Refused(2, "%s would be staged twice" % rel)
            items.append((rel, p, read_text(p), "extra"))
        run_index[label] = {
            "rawDirectory": rel_to_repo(raw, root),
            "rawSha256sumsSha256": L.sha256_file(os.path.join(raw, "SHA256SUMS")),
            "rawFilesListed": len(sums), "allListedRawFilesVerified": True,
            "nestedSumsNotInRunSums": nested,
            "rawFilesStaged": staged, "rawFilesLocalOnly": len(local_only),
            "rawBytesLocalOnly": sum(x[2] for x in local_only),
            "localOnlyPrefixes": local.get(label, []),
            "localOnlyFiles": [{"path": rel, "sha256": h, "bytes": n, "reason": why} for rel, h, n, why in sorted(local_only)],
            "runnerDirectory": rel_to_repo(runner, root) if runner else None, "runnerFiles": runner_files,
            "extras": [rel_to_repo(os.path.join(root, x), root) for x in extras.get(label, [])],
        }
        run_index[label]["_local"] = local_only

    # 2. credential scan, redaction, value check, leftover scan (in memory)
    known, context_ids, prose_ids = known_patterns(d.decode("utf-8", "replace") for _, _, d, _ in items)
    problems, staged, index, failed = [], {}, {}, 0
    for rel, src, data, kind in items:
        text = data.decode("utf-8")
        hits = L.credential_hits(text)
        if hits:
            problems.append("%s: credential pattern(s) %s" % (rel, ", ".join("%s x%d" % kv for kv in sorted(hits.items()))))
            continue
        red, counts = redact(text, ctx, known)
        is_json = rel.endswith((".json", ".jsonl"))
        ok, why = value_check(text, red, is_json, context_ids | prose_ids)
        failed += not ok
        left = leftovers(red, ctx, known, is_json)
        if left:
            problems.append("%s: still holds %s after redaction" % (rel, ", ".join(left)))
            continue
        staged[rel] = red.encode("utf-8")
        index[rel] = {"source": rel_to_repo(src, root), "kind": kind, "rawSha256": L.sha256_bytes(data),
                      "rawBytes": len(data), "stagedSha256": L.sha256_bytes(staged[rel]), "replacements": counts,
                      "valueCheck": why, "valueCheckPassed": ok}
    local_lists = {}
    for label, info in run_index.items():
        body = "".join("%s  %s\n" % (h, rel) for rel, h, _, _ in sorted(info.pop("_local")))
        red, counts = redact(body, ctx, known)
        left = leftovers(red, ctx, known)
        if counts or left:
            problems.append("%s/LOCAL-ONLY-SHA256SUMS: would need redaction (%s %s)" % (label, counts, left))
        local_lists[label] = body
    if problems:
        raise Refused(3, "freeze refused:\n  " + "\n  ".join(problems))

    doc = {
        "rule": RULE, "redactionRule": "p16-redact/1 (p16lib.redact) + experiment-redact/3 kinds %s + user-digits, link-local-ipv6, account-prose" % ", ".join(EXTRA_KINDS),
        "trim": "none", "maxBytes": a.max_bytes, "knownAccountIdCount": len(context_ids), "proseAccountIdCount": len(prose_ids),
        "credentialScan": {"patterns": sorted(L.CREDENTIAL_PATTERNS), "hits": 0},
        "leftoverScan": {"checks": ["homeDir", "repoRoot", "userName", "privateIpv4", "arnAccountId", "knownAccountId", "twelveDigits", "userNameDigits"]
                         + sorted(LEFTOVER), "hits": 0},
        "runs": run_index, "files": index, "valueChecksFailed": failed,
        "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__), os.path.abspath(R.__file__)),
    }
    left = leftovers(json.dumps(doc, ensure_ascii=False), ctx, known, True)
    if left:
        raise Refused(3, "REDACTION-INDEX.json would hold %s" % ", ".join(left))

    # 3. write
    out = L.Output(a.out)
    for rel in sorted(staged):
        out.text(rel, staged[rel].decode("utf-8"))
    for label in sorted(local_lists):
        out.text("%s/LOCAL-ONLY-SHA256SUMS" % label, local_lists[label])
    out.json("REDACTION-INDEX.json", doc)
    lines = "".join("%s  %s\n" % (L.sha256_file(os.path.join(out.path, r)), r) for r in sorted(out.files))
    with open(os.path.join(out.path, "FROZEN-SHA256SUMS"), "x", encoding="utf-8", newline="\n") as fh:
        fh.write(lines)
    for rel in out.files + ["FROZEN-SHA256SUMS"]:
        os.chmod(os.path.join(out.path, rel), 0o444)
    print("::ok:: staged %d files (%d runs) into %s; value checks failed %d; known account IDs %d, in prose %d"
          % (len(out.files) + 1, len(runs), a.out, failed, len(context_ids), len(prose_ids)))
    for label, info in sorted(run_index.items()):
        print("  %s: raw listed %d, nested sums %d, staged %d, local-only %d (%d bytes), runner %d, extra %d"
              % (label, info["rawFilesListed"], len(info["nestedSumsNotInRunSums"]), info["rawFilesStaged"], info["rawFilesLocalOnly"],
                 info["rawBytesLocalOnly"], len(info["runnerFiles"]), len(info["extras"])))
    return 1 if failed else 0


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except Refused as e:
        sys.stderr.write("::error:: %s\n" % e)
        sys.exit(e.code)
    except L.SuiteError as e:
        sys.stderr.write("::error:: %s\n" % e)
        sys.exit(2)
