#!/usr/bin/env python3
"""Offline: the committed, redacted form of ONE raw experiment output (owner:
experiment-engineer; rule experiment-redact/2). README D15 requires the raw metrics in the
experiment package; the raw files hold identifiers that must not be committed (account IDs in
ARNs and URLs, hostnames, IP addresses, access-key IDs, bearer tokens, e-mail addresses).

Only identifiers are redacted, and only IN CONTEXT: a 12-digit number is replaced only inside an
ARN, an AWS URL path or ECR host, or as the string value of an account key. A bare number is never
touched, so every metric value and every timestamp is kept byte for byte (unlike a bare
`\\b[0-9]{12}\\b` rule, which also rewrites 12-digit metric values such as MB_MILLIS_MAPS).

Usage: python3 -I experiments/derive/redact_raw.py --raw <outputDir> --out <new dir>
       [--runner-dir target/experiments/<id>/<UTC>]   (run-record.json, command.log, manifest.json)

Writes into --out (create-only; refuses a non-empty --out):
  <same relative paths>       redacted copies of every text file (gzip and binary files are NOT
                              copied; they are listed with their sha256, and the collectors' own
                              *.decompressed.txt copies of the step logs are included);
  UNREDACTED-SHA256SUMS       the sha256 of every UNREDACTED raw file (the raw SHA256SUMS, checked
                              against the files first; plus the runner directory's files);
  REDACTION-INDEX.json        per file: raw sha256, redacted sha256, replacements by kind, and the
                              value check (JSON: every number, boolean and null and every
                              timestamp string equal; text: every timestamp and every number outside
                              a redacted identifier equal);
  REDACTED-SHA256SUMS         sha256 of every file written here.
Exit: 0 written and every value check passed; 1 a check failed (the file is listed, nothing hidden).
"""

import argparse
import hashlib
import json
import os
import re
import sys

RULE = "experiment-redact/2"  # 2: numeric-string check keyed per JSON-lines document (P15-WO-27)
PATTERNS = [
    ("arn-account", re.compile(r"(arn:aws[a-z-]*:[a-z0-9-]*:[a-z0-9-]*:)(\d{12})(?=[:/])"), r"\1<ACCOUNT-ID>"),
    ("url-account", re.compile(r"(amazonaws\.com/)(\d{12})(?=/)"), r"\1<ACCOUNT-ID>"),
    ("ecr-host-account", re.compile(r"\b(\d{12})(\.dkr\.ecr\.)"), r"<ACCOUNT-ID>\2"),
    ("account-key", re.compile(r'("(?:Account|AccountId|accountId|OwnerId|ownerId|account|owner)"\s*:\s*")(\d{12})(")'),
     r"\1<ACCOUNT-ID>\3"),
    ("cloudfront-host", re.compile(r"\b[a-z0-9]{8,20}\.cloudfront\.net\b"), "<CLOUDFRONT-HOST>"),
    ("alb-host", re.compile(r"\b[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.elb\.amazonaws\.com\b"), "<ALB-HOST>"),
    ("neptune-host", re.compile(r"\b[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.neptune\.amazonaws\.com\b"), "<NEPTUNE-HOST>"),
    ("ec2-host", re.compile(r"\bip-\d{1,3}-\d{1,3}-\d{1,3}-\d{1,3}(?:\.[a-z0-9-]+)*\.(?:ec2|compute)\.internal\b|\bip-\d{1,3}-\d{1,3}-\d{1,3}-\d{1,3}\b"),
     "<EC2-HOST>"),
    ("ipv4", re.compile(r"(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?![\d.])"), "<IPV4>"),
    ("aws-key-id", re.compile(r"\b(AKIA|ASIA|AROA|AIDA)[A-Z0-9]{12,20}\b"), r"\1<REDACTED>"),
    ("bearer", re.compile(r"(Bearer\s+)[A-Za-z0-9._~+/=-]{8,}"), r"\1<TOKEN>"),
    ("email", re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"), "<EMAIL>"),
]
TS_RE = re.compile(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:?\d{2})?")
NUM_RE = re.compile(r"(?<![A-Za-z0-9_.-])-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?(?![A-Za-z0-9_])")
SKIP_SUFFIX = (".gz", ".tgz", ".zip", ".bz2", ".xz", ".zst", ".jar", ".tar")
REPO = os.path.realpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def sha(b):
    return hashlib.sha256(b).hexdigest()


ADDRESS_HINT = re.compile(r"(?i)(ip|addr|address|host|from|peer|client|remote|src|dst|endpoint|server)")
ACCOUNT_KEYS = ("Account", "AccountId", "accountId", "OwnerId", "ownerId", "account", "owner")
NUMBER_STR = re.compile(r"^-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?$")
UNCLEAR_IPV4 = "ipv4-outside-address-context"


def redact_text(text):
    """Returns (redacted text, {kind: count}, [raw spans replaced]). An IPv4-looking value is always
    replaced, but one with no address word in the 40 characters before it is also counted as
    UNCLEAR_IPV4, which fails the value check so a human looks at it (review finding 9)."""
    counts, spans = {}, []
    for kind, rx, rep in PATTERNS:
        def sub(m, kind=kind, rep=rep):
            counts[kind] = counts.get(kind, 0) + 1
            spans.append(m.group(0))
            if kind == "ipv4" and not ADDRESS_HINT.search(m.string[max(0, m.start() - 40):m.start()]):
                counts[UNCLEAR_IPV4] = counts.get(UNCLEAR_IPV4, 0) + 1
            return m.expand(rep)
        text = rx.sub(sub, text)
    return text, counts, spans


def _leaves(o, path=""):
    if isinstance(o, dict):
        for k in sorted(o):
            yield from _leaves(o[k], path + "/" + k)
    elif isinstance(o, list):
        for i, v in enumerate(o):
            yield from _leaves(v, "%s[%d]" % (path, i))
    else:
        yield path, o


def parse_json_docs(text):
    """A JSON document, or JSON lines, as a list of values; None when it is neither."""
    try:
        return [json.loads(text)]
    except ValueError:
        pass
    try:
        return [json.loads(x) for x in text.splitlines() if x.strip()]
    except ValueError:
        return None


def value_check(raw, red, is_json, counts=None):
    """True when every timestamp is equal, no IPv4-like value outside an address context was
    replaced, and: for JSON, every non-string leaf and every numeric string leaf (other than the
    value of an account key) is equal; for text, every number that is not part of a redacted
    identifier is equal."""
    if TS_RE.findall(raw) != TS_RE.findall(red):
        return False, "timestamps differ"
    if (counts or {}).get(UNCLEAR_IPV4):
        return False, "an IPv4-like value outside an address context was replaced (%d); check it" % counts[UNCLEAR_IPV4]
    if is_json:
        ra, rb = parse_json_docs(raw), parse_json_docs(red)
        if ra is not None:
            if rb is None:
                return False, "redacted JSON does not parse"
            if len(ra) != len(rb):
                return False, "the number of JSON documents differs"
            la = [(p, v) for d in ra for p, v in _leaves(d) if not isinstance(v, str)]
            lb = [(p, v) for d in rb for p, v in _leaves(d) if not isinstance(v, str)]
            if la != lb:
                return False, "a number, boolean or null differs"
            # keyed by (document, path): in JSON lines the same path (for example /args[7]) holds a
            # number in one line and text in another (experiment-redact/1 reported a byte-identical copy)
            sa = {(i, p): v for i, d in enumerate(ra) for p, v in _leaves(d) if isinstance(v, str) and NUMBER_STR.match(v)}
            sb = {(i, p): v for i, d in enumerate(rb) for p, v in _leaves(d)}
            for (i, p), v in sa.items():
                if p.rsplit("/", 1)[-1] in ACCOUNT_KEYS:
                    continue
                if sb.get((i, p)) != v:
                    return False, "a numeric string differs at %s (document %d)" % (p, i + 1)
            return True, "json values equal"
    _, _, spans = redact_text(raw)
    stripped = raw
    for s in spans:
        stripped = stripped.replace(s, " ", 1)
    if NUM_RE.findall(stripped) != NUM_RE.findall(re.sub(r"<[A-Z0-9-]+>", " ", red)):
        return False, "a number outside the redacted identifiers differs"
    return True, "text values equal"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--runner-dir")
    ap.add_argument("--allow-offline-test-run", action="store_true",
                    help="write the copy of an offline test run anyway (it is still flagged in REDACTION-INDEX.json)")
    a = ap.parse_args()
    if os.path.exists(a.out) and os.listdir(a.out):
        sys.exit("--out exists and is not empty; redacted output is written to a new directory")
    sums_path = os.path.join(a.raw, "SHA256SUMS")
    raw_sums = {}
    with open(sums_path) as f:
        for line in f:
            h, _, rel = line.rstrip("\n").partition("  ")
            raw_sums[rel] = h
    sources = []
    for rel, h in sorted(raw_sums.items()):
        p = os.path.join(a.raw, rel)
        with open(p, "rb") as f:
            data = f.read()
        if sha(data) != h:
            sys.exit("raw file %s differs from SHA256SUMS: refusing" % rel)
        sources.append((rel, data))
    with open(sums_path, "rb") as f:
        sources.append(("SHA256SUMS", f.read()))
    if a.runner_dir:
        for name in sorted(os.listdir(a.runner_dir)):
            p = os.path.join(a.runner_dir, name)
            if os.path.isfile(p) and not os.path.islink(p):
                with open(p, "rb") as f:
                    sources.append(("runner/" + name, f.read()))
    ctxdoc = {}
    if os.path.isfile(os.path.join(a.raw, "run-context.json")):
        with open(os.path.join(a.raw, "run-context.json")) as f:
            ctxdoc = json.load(f)
    overrides = list(ctxdoc.get("toolOverridesPresent") or [])
    offline = bool(ctxdoc.get("offlineTestRun"))
    os.makedirs(a.out, exist_ok=True)
    index, failed, written = {}, 0, {}

    def write(rel, data):
        p = os.path.join(a.out, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        fd = os.open(p, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
        with os.fdopen(fd, "wb") as f:
            f.write(data)
        written[rel] = sha(data)

    for rel, data in sources:
        entry = {"rawSha256": sha(data)}
        if rel.endswith(SKIP_SUFFIX) or b"\0" in data:
            entry.update({"copied": False, "reason": "compressed or binary: not redactable as text; its sha256 is kept"})
            index[rel] = entry
            continue
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError:
            entry.update({"copied": False, "reason": "not UTF-8 text"})
            index[rel] = entry
            continue
        red, counts, _ = redact_text(text)
        ok, why = value_check(text, red, rel.endswith((".json", ".jsonl")), counts)
        failed += not ok
        out = red.encode("utf-8")
        write(rel, out)
        entry.update({"copied": True, "redactedSha256": sha(out), "replacements": counts, "valueCheck": why, "valueCheckPassed": ok})
        index[rel] = entry
    unredacted = "".join("%s  %s\n" % (index[r]["rawSha256"], r) for r in sorted(index))
    write("UNREDACTED-SHA256SUMS", unredacted.encode())
    raw_real = os.path.realpath(a.raw)
    raw_dir = (os.path.relpath(raw_real, REPO) if raw_real.startswith(REPO + os.sep)
               else "<outside the repository>/" + os.path.basename(raw_real))
    write("REDACTION-INDEX.json", (json.dumps({"rule": RULE, "rawDirectory": raw_dir, "files": index,
                                               "offlineTestRun": offline, "toolOverridesPresent": overrides},
                                              indent=2, sort_keys=True) + "\n").encode())
    write("REDACTED-SHA256SUMS", "".join("%s  %s\n" % (written[r], r) for r in sorted(written)).encode())
    print("files %d; copied %d; value checks failed %d" % (len(index), sum(1 for e in index.values() if e.get("copied")), failed))
    if offline or overrides:
        print("FLAG: this raw output comes from an OFFLINE TEST run (overrides: %s); it is not experiment evidence"
              % (", ".join(overrides) or "none"))
        if not a.allow_offline_test_run:
            return 1
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
