"""Shared helpers of the Phase 16 evaluation suite (owner: experiment-engineer; P16-WO-01).

Python 3.9 standard library only. No network, no AWS, no model call, no credential. Every script
of the suite reads its inputs from the suite manifest (path + sha256), refuses an input whose
sha256 differs, writes into a NEW output directory only (create-only files, read-only after the
run), and ends with a SHA256SUMS of everything it wrote.

Rules defined here (cited by the manifest):
  * p16-percentile/1   nearest rank: the p-th percentile of n sorted values is value[ceil(p/100*n)-1].
  * p16-bootstrap/1    percentile bootstrap over the unit named by the caller (queries), B
                       resamples, a splitmix64 PRNG seeded with the manifest seed (no dependency on
                       Python's random module), indices drawn by rejection sampling, the interval
                       [q(alpha/2), q(1-alpha/2)] of the B statistics by p16-percentile/1.
  * p16-wilson/1       Wilson score interval, z = 1.959963984540054 (the same z and formula as
                       modules/entity-resolution HeldOutReport): centre = (p + z^2/2n)/(1 + z^2/n),
                       half = z/(1 + z^2/n) * sqrt(p(1-p)/n + z^2/4n^2), clamped to [0, 1], None for n = 0.
  * p16-redact/1       see redact() below.
"""

import hashlib
import json
import math
import os
import re
import stat
import sys

NOT_RECORDED = "not recorded"
NOT_APPLICABLE = "not applicable"
MISSING = "missing"
Z95 = 1.959963984540054

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))

LIB_VERSION = "p16lib/1"


class SuiteError(Exception):
    """An input, binding or output problem: the script exits 2 and writes nothing more."""


# --------------------------------------------------------------------------- hashing and inputs

def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def load_manifest(path):
    with open(path, "r", encoding="utf-8") as fh:
        m = json.load(fh)
    if m.get("schema") != "p16-evaluation-manifest/1":
        raise SuiteError("manifest %s: schema is not p16-evaluation-manifest/1" % path)
    return m


def resolve(root, rel):
    if os.path.isabs(rel):
        raise SuiteError("manifest paths are repository-relative; got an absolute path")
    p = os.path.normpath(os.path.join(root, rel))
    if not (p == root or p.startswith(root + os.sep)):
        raise SuiteError("path leaves the root: %s" % rel)
    return p


def read_sums(path):
    """{relative path without leading ./: sha256} of a `shasum -a 256` style file."""
    out = {}
    with open(path, "r", encoding="utf-8") as fh:
        for n, line in enumerate(fh, 1):
            line = line.rstrip("\n")
            if not line:
                continue
            m = re.match(r"^([0-9a-f]{64})  (.+)$", line)
            if not m:
                raise SuiteError("%s line %d is not '<sha256>  <path>'" % (path, n))
            rel = m.group(2)
            if rel.startswith("./"):
                rel = rel[2:]
            out[rel] = m.group(1)
    return out


class Inputs:
    """Resolves and verifies manifest inputs. Each use is recorded for provenance."""

    def __init__(self, manifest, root):
        self.m = manifest
        self.root = root
        self.used = {}
        self._p0_sums = None

    def path(self, name):
        spec = self.m["inputs"].get(name)
        if spec is None:
            raise SuiteError("input %s is not in the manifest" % name)
        p = resolve(self.root, spec["path"])
        if not os.path.isfile(p) or os.path.islink(p):
            raise SuiteError("input %s: %s is not a regular file" % (name, spec["path"]))
        got = sha256_file(p)
        if got != spec["sha256"]:
            raise SuiteError("input %s: sha256 %s differs from the manifest's %s" % (name, got, spec["sha256"]))
        self.used[name] = {"path": spec["path"], "sha256": got, "bytes": os.path.getsize(p)}
        return p

    def p0_root(self):
        spec = self.m["p0"]
        return resolve(self.root, spec["root"])

    def p0_sums(self):
        if self._p0_sums is None:
            spec = self.m["p0"]
            sums_path = os.path.join(self.p0_root(), "SHA256SUMS")
            got = sha256_file(sums_path)
            if got != spec["sha256sumsSha256"]:
                raise SuiteError("P0 SHA256SUMS sha256 %s differs from the manifest's %s" % (got, spec["sha256sumsSha256"]))
            self._p0_sums = read_sums(sums_path)
            self.used["p0:SHA256SUMS"] = {"path": spec["root"] + "/SHA256SUMS", "sha256": got}
        return self._p0_sums

    def p0_file(self, rel):
        """A file of the P0 tree, verified against the P0 SHA256SUMS line for it."""
        sums = self.p0_sums()
        if rel not in sums:
            raise SuiteError("P0 file %s is not listed in the P0 SHA256SUMS" % rel)
        p = resolve(self.p0_root(), rel)
        got = sha256_file(p)
        if got != sums[rel]:
            raise SuiteError("P0 file %s: sha256 %s differs from the P0 SHA256SUMS %s" % (rel, got, sums[rel]))
        self.used["p0:" + rel] = {"path": self.m["p0"]["root"] + "/" + rel, "sha256": got}
        return p

    def p0_glob(self, prefix, suffix):
        """Sorted P0 files whose relative path starts with prefix and ends with suffix."""
        return sorted(r for r in self.p0_sums() if r.startswith(prefix) and r.endswith(suffix))


def load_json(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def load_jsonl(path):
    out = []
    with open(path, "r", encoding="utf-8") as fh:
        for n, line in enumerate(fh, 1):
            if line.strip():
                try:
                    out.append(json.loads(line))
                except ValueError as e:
                    raise SuiteError("%s line %d: %s" % (path, n, e))
    return out


# --------------------------------------------------------------------------- output (create-only)

class Output:
    """A NEW directory; every file create-only; read-only after close(); SHA256SUMS last."""

    def __init__(self, path):
        if os.path.lexists(path):
            raise SuiteError("output %s exists; the suite writes new directories only" % path)
        parent = os.path.dirname(os.path.abspath(path))
        if not os.path.isdir(parent):
            raise SuiteError("output parent %s does not exist" % parent)
        os.mkdir(path)
        self.path = path
        self.files = []

    def _open(self, rel):
        if rel.startswith("/") or ".." in rel.split("/"):
            raise SuiteError("bad output name %s" % rel)
        p = os.path.join(self.path, rel)
        d = os.path.dirname(p)
        if not os.path.isdir(d):
            os.makedirs(d)
        self.files.append(rel)
        return open(p, "x", encoding="utf-8", newline="\n")

    def json(self, rel, obj):
        with self._open(rel) as fh:
            json.dump(obj, fh, indent=1, sort_keys=True, ensure_ascii=False)
            fh.write("\n")

    def text(self, rel, s):
        with self._open(rel) as fh:
            fh.write(s)

    def csv(self, rel, header, rows):
        import csv
        with self._open(rel) as fh:
            w = csv.writer(fh, lineterminator="\n")
            w.writerow(header)
            for r in rows:
                w.writerow(r)

    def close(self):
        lines = []
        for rel in sorted(self.files):
            lines.append("%s  %s\n" % (sha256_file(os.path.join(self.path, rel)), rel))
        with open(os.path.join(self.path, "SHA256SUMS"), "x", encoding="utf-8", newline="\n") as fh:
            fh.write("".join(lines))
        for rel in self.files + ["SHA256SUMS"]:
            p = os.path.join(self.path, rel)
            os.chmod(p, stat.S_IRUSR | stat.S_IRGRP | stat.S_IROTH)


def code_provenance(*paths):
    return {os.path.relpath(p, REPO_ROOT): sha256_file(p) for p in paths}


# --------------------------------------------------------------------------- statistics

def percentile(values, p):
    """p16-percentile/1 (nearest rank). None for an empty list."""
    if not values:
        return None
    s = sorted(values)
    k = int(math.ceil(p / 100.0 * len(s))) - 1
    return s[max(0, min(k, len(s) - 1))]


class SplitMix64:
    MASK = (1 << 64) - 1

    def __init__(self, seed):
        self.state = int(seed) & self.MASK

    def next(self):
        self.state = (self.state + 0x9E3779B97F4A7C15) & self.MASK
        z = self.state
        z = ((z ^ (z >> 30)) * 0xBF58476D1CE4E5B9) & self.MASK
        z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & self.MASK
        return z ^ (z >> 31)

    def below(self, n):
        """Uniform integer in [0, n) by rejection (no modulo bias)."""
        if n <= 0:
            raise ValueError("n must be positive")
        limit = (1 << 64) - ((1 << 64) % n)
        while True:
            x = self.next()
            if x < limit:
                return x % n


def bootstrap(units, statistic, seed, resamples, confidence=0.95):
    """p16-bootstrap/1. units: list; statistic(list_of_units) -> float or None.
    Returns {"estimate", "lower", "upper", "resamples", "seed", "n", "undefinedResamples"}."""
    n = len(units)
    est = statistic(units) if n else None
    if n == 0:
        return {"estimate": None, "lower": None, "upper": None, "n": 0, "resamples": resamples, "seed": seed,
                "undefinedResamples": 0}
    rng = SplitMix64(seed)
    stats, undefined = [], 0
    for _ in range(resamples):
        sample = [units[rng.below(n)] for _ in range(n)]
        v = statistic(sample)
        if v is None:
            undefined += 1
        else:
            stats.append(v)
    alpha = 1.0 - confidence
    lo = percentile(stats, 100.0 * alpha / 2.0)
    hi = percentile(stats, 100.0 * (1.0 - alpha / 2.0))
    return {"estimate": est, "lower": lo, "upper": hi, "n": n, "resamples": resamples, "seed": seed,
            "undefinedResamples": undefined}


def wilson(k, n, z=Z95):
    """p16-wilson/1. None for n = 0."""
    if n == 0:
        return None
    p = k / float(n)
    denom = 1.0 + z * z / n
    centre = (p + z * z / (2.0 * n)) / denom
    half = z / denom * math.sqrt(p * (1.0 - p) / n + z * z / (4.0 * n * n))
    return {"lower": max(0.0, centre - half), "upper": min(1.0, centre + half)}


def proportion(k, n):
    return {"numerator": k, "denominator": n, "value": (k / float(n)) if n else None, "wilson95": wilson(k, n)}


def mean(xs):
    return (sum(xs) / float(len(xs))) if xs else None


def r6(x):
    return None if x is None else round(x, 6)


# --------------------------------------------------------------------------- redaction p16-redact/1

PRIVATE_IPV4 = re.compile(r"(?<![0-9.])(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|"
                          r"172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}|169\.254\.\d{1,3}\.\d{1,3})(?![0-9])")
ANY_IPV4 = re.compile(r"(?<![0-9.])(\d{1,3}\.){3}\d{1,3}(?![0-9.])")
ARN_ACCOUNT = re.compile(r"(arn:aws[a-z-]*:[a-z0-9-]*:[a-z0-9-]*:)(\d{12})(:)")
# a host name ends at .local: not followed by a name character, "-" or "." (so a file name such as
# spark-analytics.local-checkpoint.conf is not a host name)
HOSTNAME_LOCAL = re.compile(r"\b[A-Za-z0-9][A-Za-z0-9-]*\.local(?![A-Za-z0-9_.-])")
MAC_TMP = re.compile(r"/var/folders/[A-Za-z0-9_+-]+/[A-Za-z0-9_+-]+/")
CLAUDE_TMP = re.compile(r"/private/tmp/claude-\d+/[^\s\"']*")
# Credential material: matched for counting only; a match FAILS the freeze, the value is never printed.
CREDENTIAL_PATTERNS = {
    "awsAccessKeyId": re.compile(r"\b(AKIA|ASIA)[0-9A-Z]{16}\b"),
    "pemPrivateKey": re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    "bearerToken": re.compile(r"(?i)\bbearer\s+[A-Za-z0-9._~+/-]{20,}=*"),
    "anthropicKey": re.compile(r"\bsk-ant-[A-Za-z0-9_-]{10,}"),
}


def redaction_context(repo_root=REPO_ROOT, home=None, user=None):
    home = home if home is not None else os.path.expanduser("~")
    if user is None:
        user = os.path.basename(home.rstrip("/")) if home else ""
    return {"repo": repo_root.rstrip("/"), "home": home.rstrip("/"), "user": user}


def redact(text, ctx):
    """p16-redact/1, applied in this order:
       1. the repository root path            -> <REPO>
       2. the home directory path             -> <HOME>
       3. /private/tmp/claude-<uid>/...       -> <SCRATCH>
       4. /var/folders/<a>/<b>/               -> <TMPDIR>/
       5. the login name as a whole word      -> <USER>   (only when at least 3 characters)
       6. <name>.local host names             -> <HOST>
       7. private and link-local IPv4         -> <PRIVATE-IPV4>  (loopback and other dotted numbers kept,
                                                 e.g. Java version 17.0.20.1; they are counted as kept)
       8. the account ID inside an ARN        -> <ACCOUNT-ID>
       Returns (text, counts)."""
    counts = {}

    def sub(name, pattern, repl, s, literal=False):
        if literal:
            c = s.count(pattern)
            if c:
                s = s.replace(pattern, repl)
        else:
            s, c = pattern.subn(repl, s)
        if c:
            counts[name] = counts.get(name, 0) + c
        return s

    if ctx.get("repo"):
        text = sub("repoRoot", ctx["repo"], "<REPO>", text, literal=True)
    if ctx.get("home"):
        text = sub("homeDir", ctx["home"], "<HOME>", text, literal=True)
    text = sub("scratchPath", CLAUDE_TMP, "<SCRATCH>", text)
    text = sub("tmpDir", MAC_TMP, "<TMPDIR>/", text)
    u = ctx.get("user") or ""
    if len(u) >= 3:
        text = sub("userName", re.compile(r"(?<![A-Za-z0-9_])" + re.escape(u) + r"(?![A-Za-z0-9_])"), "<USER>", text)
    text = sub("hostName", HOSTNAME_LOCAL, "<HOST>", text)
    text = sub("privateIpv4", PRIVATE_IPV4, "<PRIVATE-IPV4>", text)
    text = sub("arnAccountId", ARN_ACCOUNT, r"\1<ACCOUNT-ID>\3", text)
    kept = len(ANY_IPV4.findall(text))
    if kept:
        counts["ipv4LikeKept"] = kept
    return text, counts


def credential_hits(text):
    return {k: len(p.findall(text)) for k, p in CREDENTIAL_PATTERNS.items() if p.search(text)}


# --------------------------------------------------------------------------- CLI helpers

def common_args(parser):
    parser.add_argument("--manifest", required=True, help="the suite manifest (repository-relative or absolute)")
    parser.add_argument("--out", required=True, help="a NEW output directory")
    parser.add_argument("--root", default=REPO_ROOT, help="root that manifest paths are relative to (tests only)")
    return parser


def run_main(fn):
    try:
        rc = fn(sys.argv[1:])
    except SuiteError as e:
        sys.stderr.write("::error:: %s\n" % e)
        rc = 2
    sys.exit(rc)
