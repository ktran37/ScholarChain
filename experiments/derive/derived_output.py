"""Shared rules for DERIVED experiment output (owner: experiment-engineer; rule
experiment-derived-output/1, P15-WO-55). Standard library only. Used by derive_tables.py,
pipeline/combine_stages.py and derive_all.py.

1. Account-ID masking. The AWS account ID is masked the way redact_raw.py (experiment-redact/3)
   masks it: inside an ARN, an AWS URL path, an ECR host or as the string value of an account key
   (redact_raw.ACCOUNT_PATTERNS), plus any ARN whose account field is 12 digits (any partition or
   service), plus every other run of exactly the 12 digits of a KNOWN account ID (one found in
   context in the raw run or in the text itself; a longer digit run is kept). The replacement is
   `<ACCOUNT-ID>`. Only identifiers are touched; a bare 12-digit metric value stays.
   The check fails closed: after masking, no account pattern and no known account ID may remain
   (AccountIdLeak). The exception names the kind of match, never the value.
2. UTC timestamps. A full ISO-8601 timestamp with a zone (`Z`, `+hh:mm`, `-hhmm`) is rewritten to
   UTC with a `Z` suffix, keeping the raw fractional digits. A timestamp without a zone is
   ambiguous and raises ValueError (fail closed).
"""

import datetime
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)
import redact_raw as R  # noqa: E402  (the same directory; the rule experiment-redact/3 patterns)

RULE = "experiment-derived-output/1"
MASK = "<ACCOUNT-ID>"
# any ARN with a 12-digit account field (broader than redact_raw's arn-account, which needs : or / after it)
ARN_ANY = re.compile(r"(arn:[A-Za-z0-9-]+:[A-Za-z0-9-]*:[A-Za-z0-9-]*:)(?P<id>\d{12})(?!\d)")
MASK_PATTERNS = R.ACCOUNT_PATTERNS + [("arn-account-any", ARN_ANY, r"\1" + MASK)]
TS_FULL = re.compile(r"^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})(\.\d+)?(Z|[+-]\d{2}:?\d{2})?$")


class AccountIdLeak(Exception):
    pass


def _text_files(root):
    for d, dirs, files in os.walk(root):
        dirs.sort()
        for n in sorted(files):
            p = os.path.join(d, n)
            if os.path.islink(p) or not os.path.isfile(p) or n.endswith(R.SKIP_SUFFIX):
                continue
            with open(p, "rb") as f:
                data = f.read()
            if b"\0" not in data:
                yield data.decode("utf-8", "replace")


def known_accounts_in_dirs(dirs):
    """Every account ID found IN CONTEXT in any text file under the directories (redact rule 3)."""
    found = set()
    for d in dirs:
        texts = list(_text_files(d))
        found |= set(R.known_accounts(texts))
        for t in texts:
            found.update(m.group("id") for m in ARN_ANY.finditer(t))
    return found


def _known_re(a):
    return re.compile(r"(?<!\d)%s(?!\d)" % re.escape(a))


def leaks(text, known=()):
    """The kinds of account-ID matches left in the text (never the values); [] when masked."""
    kinds = [kind for kind, rx, _ in MASK_PATTERNS if rx.search(text)]
    if any(_known_re(a).search(text) for a in sorted(known)):
        kinds.append("known-account-id")
    return kinds


def assert_masked(text, known=(), where="derived output"):
    k = leaks(text, known)
    if k:
        raise AccountIdLeak("%s: an unmasked AWS account ID remains (%s)" % (where, ", ".join(k)))


def mask_accounts(text, known=(), where="derived output"):
    """Returns (masked text, replacements, known IDs used). Raises AccountIdLeak when the check fails."""
    known = set(known) | set(R.known_accounts([text])) | {m.group("id") for m in ARN_ANY.finditer(text)}
    n = 0
    for _, rx, rep in MASK_PATTERNS:
        text, c = rx.subn(rep, text)
        n += c
    for a in sorted(known):
        text, c = _known_re(a).subn(MASK, text)
        n += c
    assert_masked(text, known, where)
    return text, n, known


def is_timestamp(s):
    return isinstance(s, str) and TS_FULL.match(s) is not None


def _parse(s):
    m = TS_FULL.match(s) if isinstance(s, str) else None
    if not m:
        raise ValueError("not an ISO-8601 timestamp: %r" % (s,))
    if not m.group(4):
        raise ValueError("timestamp without a zone (ambiguous; not converted): %r" % (s,))
    base = datetime.datetime.strptime(m.group(1) + "T" + m.group(2), "%Y-%m-%dT%H:%M:%S")
    z = m.group(4)
    if z != "Z":
        sign = 1 if z[0] == "+" else -1
        base -= sign * datetime.timedelta(hours=int(z[1:3]), minutes=int(z[-2:]))
    return base, m.group(3) or ""


def to_utc(s):
    """The UTC form of a zoned ISO timestamp: same instant, `Z` suffix, raw fractional digits kept."""
    base, frac = _parse(s)
    return base.strftime("%Y-%m-%dT%H:%M:%S") + frac + "Z"


def utc_seconds(s):
    """Seconds since 1970-01-01T00:00:00Z of a zoned ISO timestamp (for plot axes)."""
    base, frac = _parse(s)
    return (base - datetime.datetime(1970, 1, 1)).total_seconds() + (float(frac) if frac else 0.0)


def normalize_json(o):
    """(copy of o with every full zoned timestamp string in UTC, number of strings changed).
    Raises ValueError for a full timestamp string without a zone."""
    if isinstance(o, dict):
        out, n = {}, 0
        for k, v in o.items():
            out[k], c = normalize_json(v)
            n += c
        return out, n
    if isinstance(o, list):
        out, n = [], 0
        for v in o:
            x, c = normalize_json(v)
            out.append(x)
            n += c
        return out, n
    if is_timestamp(o):
        u = to_utc(o)
        return u, int(u != o)
    return o, 0


def non_utc_in_json(o, path=""):
    """Paths of full timestamp strings that are not UTC `...Z` (for the final check)."""
    if isinstance(o, dict):
        return [p for k in sorted(o) for p in non_utc_in_json(o[k], path + "/" + k)]
    if isinstance(o, list):
        return [p for i, v in enumerate(o) for p in non_utc_in_json(v, "%s[%d]" % (path, i))]
    if is_timestamp(o) and not o.endswith("Z"):
        return [path]
    return []
