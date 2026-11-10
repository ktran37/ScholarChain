#!/usr/bin/env python3
"""Bounded, ledgered anonymous fetcher for the Phase 5 entity-resolution data expansion.

Governed by docs/agent-runs/phase-05/human-gate-data-expansion.md (the authority). The limits
below are copied from that record and must not be raised here without a new human record:

* DOWNLOAD_CAP_BYTES = 10,000,000: the sum of the body bytes of EVERY response made through
  get(), including error responses, retries and discarded responses. A request is cut at the
  remaining budget; bytes read still count; the ledger never exceeds the cap.
* One request at a time with a pause between requests; generic User-Agent; no contact address
  (the optional contact-address parameter of sc_common is never used here: get() does not call http_get).
* HTTP 429 or 403 stops the run (BudgetStop). Nothing is retried on those codes.
* The network read itself is sc_common.ledgered_request (no retries, explicit byte cap).
* Raw bodies of successful and error responses go to datasets/.cache/expansion/raw/ (untracked).
* Every request is appended to datasets/.cache/expansion/request-ledger.jsonl.

Commands (for manual use; fetch_expansion_sample.py calls get() directly):
  status                         print ledger totals
  get --label L --stratum S --url U [--pause 1.0]
  add-external --label L --url U --status N --bytes B --note T
                                 record a request made before this module existed (the three
                                 curl probes); the body was not stored
"""

from __future__ import annotations

import argparse
import datetime
import hashlib
import json
import sys
import time
from pathlib import Path
from typing import Tuple

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

DOWNLOAD_CAP_BYTES = 10_000_000
PER_REQUEST_CAP_BYTES = 8 * 1024 * 1024
EXP_DIR = sc.CACHE_DIR / "expansion"
RAW_DIR = EXP_DIR / "raw"
LEDGER = EXP_DIR / "request-ledger.jsonl"
STOP_CODES = (429, 403)


class BudgetStop(RuntimeError):
    pass


def ledger_rows():
    if not LEDGER.exists():
        return []
    return [json.loads(line) for line in LEDGER.read_text(encoding="utf-8").splitlines() if line.strip()]


def ledger_total() -> int:
    return sum(int(r["bytes"]) for r in ledger_rows())


def utc() -> str:
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def append(row: dict) -> None:
    EXP_DIR.mkdir(parents=True, exist_ok=True)
    with open(LEDGER, "a", encoding="utf-8") as fh:
        fh.write(json.dumps(row, sort_keys=True, ensure_ascii=False) + "\n")


def get(url: str, label: str, stratum: str, pause: float = 1.0) -> Tuple[dict, bytes]:
    """One ledgered GET. Returns (ledger_row, body). Raises BudgetStop when the cap would be
    exceeded, when the response was cut at the budget, or on HTTP 429/403."""
    rows = ledger_rows()
    total = sum(int(r["bytes"]) for r in rows)
    remaining = DOWNLOAD_CAP_BYTES - total
    if remaining <= 0:
        raise BudgetStop(f"download cap {DOWNLOAD_CAP_BYTES} reached; no further request")
    cap = min(PER_REQUEST_CAP_BYTES, remaining)
    seq = len(rows) + 1
    ts = utc()
    status, body, err, truncated = sc.ledgered_request(url, cap_bytes=cap)
    nbytes = len(body)
    raw_path = None
    if nbytes > 0 and not truncated:
        digest = hashlib.sha256(body).hexdigest()
        RAW_DIR.mkdir(parents=True, exist_ok=True)
        tag = "" if status == 200 else f"http{status}-"
        raw = RAW_DIR / f"{seq:04d}-{tag}{digest[:16]}.bin"
        raw.write_bytes(body)
        raw_path = raw.relative_to(sc.REPO_ROOT).as_posix()
    row = {
        "seq": seq,
        "retrieved_at_utc": ts,
        "label": label,
        "stratum": stratum,
        "url": url,
        "status": status,
        "error": err,
        "bytes": nbytes,
        "sha256": hashlib.sha256(body).hexdigest() if nbytes else None,
        "raw_path": raw_path,
        "truncated_at_budget": truncated,
        "ledger_total_after": total + nbytes,
    }
    append(row)
    if total + nbytes > DOWNLOAD_CAP_BYTES:
        raise BudgetStop("ledger would exceed the download cap")
    if truncated:
        raise BudgetStop(f"response exceeded the remaining budget ({remaining} bytes); stopped")
    if status in STOP_CODES:
        raise BudgetStop(f"HTTP {status} from {url}; stopped, not retried (record rule 6)")
    time.sleep(pause)
    return row, body


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("status")
    g = sub.add_parser("get")
    g.add_argument("--label", required=True)
    g.add_argument("--stratum", required=True)
    g.add_argument("--url", required=True)
    g.add_argument("--pause", type=float, default=1.0)
    e = sub.add_parser("add-external")
    e.add_argument("--label", required=True)
    e.add_argument("--url", required=True)
    e.add_argument("--status", type=int, required=True)
    e.add_argument("--bytes", type=int, required=True)
    e.add_argument("--note", required=True)
    args = ap.parse_args(argv)
    if args.cmd == "status":
        rows = ledger_rows()
        print(f"requests={len(rows)} ledger_total_bytes={sum(int(r['bytes']) for r in rows)} "
              f"cap_bytes={DOWNLOAD_CAP_BYTES}")
        return 0
    if args.cmd == "add-external":
        total = ledger_total()
        if total + args.bytes > DOWNLOAD_CAP_BYTES:
            print("refused: would exceed cap", file=sys.stderr)
            return 4
        append({
            "seq": len(ledger_rows()) + 1, "retrieved_at_utc": utc(), "label": args.label,
            "stratum": "probe", "url": args.url, "status": args.status, "error": None,
            "bytes": args.bytes, "sha256": None, "raw_path": None, "truncated_at_budget": False,
            "ledger_total_after": total + args.bytes, "note": args.note,
        })
        print(f"recorded external request bytes={args.bytes}")
        return 0
    try:
        row, _ = get(args.url, args.label, args.stratum, args.pause)
    except BudgetStop as stop:
        print(f"STOP: {stop}", file=sys.stderr)
        return 3
    print(f"status={row['status']} bytes={row['bytes']} seq={row['seq']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
