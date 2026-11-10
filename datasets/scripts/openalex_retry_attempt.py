#!/usr/bin/env python3
"""Single, ledgered, non-retrying OpenAlex request for the Phase 5 bounded retry (P5-WO-34).

Authority: docs/agent-runs/phase-05/human-gate-data-expansion.md (sections 2 and 6, rule 6) and
docs/agent-runs/phase-05/human-decisions-2026-11-07.md (expansion decision (b)). The scope is
written to datasets/.cache/expansion/retry-scope.json before this script is run.

This script makes exactly ONE GET per invocation. It never sleeps, never loops, never retries,
never follows an alternate host, and never sends a credential or API key. Every outcome,
including HTTP 429 with its Retry-After value, is appended to the shared request ledger
(datasets/.cache/expansion/request-ledger.jsonl) with the same schema as expansion_ledger.py,
plus retry_after_header and retry_after_body.

Byte budget: the cap is the remaining budget (10,000,000 minus the ledger total); a response
cut at that cap is a stop.

Run: python3 -I datasets/scripts/openalex_retry_attempt.py probe --stratum A
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import sc_common as sc  # noqa: E402
import expansion_ledger as led  # noqa: E402

SCOPE = led.EXP_DIR / "retry-scope.json"
PROBE_CAP_BYTES = 64 * 1024
# Probe query per stratum, exactly as written in retry-scope.json.
PROBES = {
    "A": "https://api.openalex.org/works?filter=authorships.author.display_name.search:%E7%8E%8B,"
         "has_doi:true&select=id,doi&per_page=1",
    "C": "https://api.openalex.org/works?filter=authorships.author.display_name.search:Zhang,"
         "has_doi:true&select=id,doi&per_page=1",
}


def _get_once(url: str, cap: int):
    """One GET through the shared helper (no retry). Returns (status, headers_lower, body, error, truncated)."""
    return sc.ledgered_request_with_headers(url, cap_bytes=cap, timeout=60)


def _retry_after_body(body: bytes):
    try:
        obj = json.loads(body.decode("utf-8"))
        return obj.get("retryAfter") if isinstance(obj, dict) else None
    except (UnicodeDecodeError, json.JSONDecodeError):
        return None


def probe(stratum: str) -> int:
    if not SCOPE.exists():
        print("STOP: retry-scope.json missing; write the scope before any request", file=sys.stderr)
        return 3
    url = PROBES[stratum]
    rows = led.ledger_rows()
    total = sum(int(r["bytes"]) for r in rows)
    remaining = led.DOWNLOAD_CAP_BYTES - total
    if remaining <= 0:
        print("STOP: download cap reached", file=sys.stderr)
        return 3
    cap = min(PROBE_CAP_BYTES, remaining)
    seq = len(rows) + 1
    ts = led.utc()
    status, hdrs, body, err, truncated = _get_once(url, cap)
    nbytes = len(body)
    raw_path = None
    if nbytes and not truncated:
        digest = hashlib.sha256(body).hexdigest()
        led.RAW_DIR.mkdir(parents=True, exist_ok=True)
        tag = "" if status == 200 else f"http{status}-"
        raw = led.RAW_DIR / f"{seq:04d}-{tag}{digest[:16]}.bin"
        raw.write_bytes(body)
        raw_path = raw.relative_to(sc.REPO_ROOT).as_posix()
    row = {
        "seq": seq,
        "retrieved_at_utc": ts,
        "label": f"oa-retry-P5-WO-34-probe-stratum-{stratum}",
        "stratum": stratum,
        "url": url,
        "status": status,
        "error": err,
        "bytes": nbytes,
        "sha256": hashlib.sha256(body).hexdigest() if nbytes else None,
        "raw_path": raw_path,
        "truncated_at_budget": truncated,
        "ledger_total_after": total + nbytes,
        "retry_after_header": hdrs.get("retry-after"),
        "retry_after_body": _retry_after_body(body) if status != 200 else None,
        "content_type": hdrs.get("content-type"),
        "attempt": "P5-WO-34 single probe, no retry",
    }
    led.append(row)
    print(json.dumps({k: row[k] for k in ("seq", "status", "bytes", "retry_after_header",
                                           "retry_after_body", "content_type", "error",
                                           "ledger_total_after", "raw_path")}, indent=2, sort_keys=True))
    if truncated or total + nbytes > led.DOWNLOAD_CAP_BYTES:
        print("STOP: response cut at budget or cap exceeded", file=sys.stderr)
        return 3
    if status != 200:
        print(f"STOP: HTTP {status}; recorded; no retry in this work order", file=sys.stderr)
        return 3
    if "json" not in (hdrs.get("content-type") or "").lower():
        print("STOP: 200 response is not JSON (possible access challenge); recorded", file=sys.stderr)
        return 3
    return 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("probe")
    p.add_argument("--stratum", choices=sorted(PROBES), required=True)
    args = ap.parse_args(argv)
    if args.cmd == "probe":
        return probe(args.stratum)
    return 2


if __name__ == "__main__":
    sys.exit(main())
