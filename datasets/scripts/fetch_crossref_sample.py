#!/usr/bin/env python3
"""Bounded Crossref sample linked to the DBLP sample (one REST API call per DOI).

Crossref publishes its metadata as facts that are not copyrightable (public domain, CC0 per the
Crossref documentation), EXCEPT abstracts, which stay with the publisher or author. This script
therefore removes the `abstract` field from every record it writes. The Crossref annual public
data file (~208 GiB, 180 million records) is NEVER fetched here.

Bounds: at most --max-dois requests (default 40, ceiling 100), each response capped at 2 MiB,
requests are sequential with a pause (public pool: rate 5, concurrency 1 per the Crossref
documentation), output capped at --max-output-bytes (default 900000).

Selection rule `crossref-api-by-dblp-doi/1`: for the first --max-dois DOIs of the DBLP DOI order
file, the `message` object of GET https://api.crossref.org/works/{doi}, in DOI-file order,
deduplicated, one compact JSON object per line, keys sorted. A DOI that Crossref does not know
(HTTP 404; it may belong to another registration agency) is counted, not invented.

Optional polite pool: if the environment variable SCHOLARCHAIN_CONTACT_EMAIL is set, sc_common.http_get
adds it as the `mailto` parameter to requests whose host is exactly api.crossref.org, and to no other
host. This script never reads, builds or logs the address, and it is redacted from error text.

Run:  python3 -I datasets/scripts/fetch_crossref_sample.py [--refresh|--verify|--dry-run]
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.parse
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

RULE_VERSION = "crossref-api-by-dblp-doi/1"
API = "https://api.crossref.org/works/"
DOI_ORDER_FILE = sc.SAMPLES_DIR / "dblp" / "dblp-2026-11-01-sample-dois.txt"
OUT_PATH = sc.SAMPLES_DIR / "crossref" / "crossref-works-sample.jsonl"
PROV_PATH = sc.SAMPLES_DIR / "crossref" / "crossref-works-sample.provenance.json"
REDACTED_FIELDS = ("abstract",)
MAX_RESPONSE_BYTES = 2 * 1024 * 1024
PAUSE_SECONDS = 0.3
SOURCE_VERSION = (
    "Crossref REST API, live data as retrieved on the retrieval date "
    "(not the March 2026 public data file)"
)


def read_dois(limit: int):
    if not DOI_ORDER_FILE.exists():
        raise sc.DatasetScriptError(
            f"{sc.rel(DOI_ORDER_FILE)} missing; run fetch_dblp_sample.py first"
        )
    seen, out = set(), []
    for line in DOI_ORDER_FILE.read_text(encoding="ascii").splitlines():
        doi = line.strip()
        if doi and doi.lower() not in seen:
            seen.add(doi.lower())
            out.append(doi)
    return out[:limit]


def build(max_dois: int, cap: int):
    dois = read_dois(max_dois)
    records, not_found, redacted, received = [], 0, 0, 0
    for i, doi in enumerate(dois):
        url = API + urllib.parse.quote(doi, safe="/()-._~:")
        status, _, body = sc.http_get(url, max_bytes=MAX_RESPONSE_BYTES, allow_404=True)
        if status == 404:
            not_found += 1
        else:
            payload = json.loads(body.decode("utf-8"))
            if payload.get("status") != "ok" or payload.get("message-type") != "work":
                raise sc.DatasetScriptError(f"unexpected Crossref payload for {doi}")
            message = payload["message"]
            received += 1
            for field in REDACTED_FIELDS:
                if field in message:
                    del message[field]
                    redacted += 1
            records.append(message)
        if i + 1 < len(dois):
            time.sleep(PAUSE_SECONDS)
    kept, dropped, total = [], 0, 0
    for rec in records:
        size = len(sc.jsonl_bytes([rec]))
        if total + size > cap:
            dropped += 1
            continue
        kept.append(rec)
        total += size
    data = sc.jsonl_bytes(kept)
    counters = {
        "dois_requested": len(dois),
        "api_records_received": received,
        "dois_not_found_http_404": not_found,
        "records_written": len(kept),
        "records_dropped_by_byte_cap": dropped,
        "records_redacted": redacted,
        "bytes_written": len(data),
    }
    return data, counters


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--max-dois", type=int, default=40, help="DOIs to request (1..100, default 40)")
    ap.add_argument("--max-output-bytes", type=int, default=900_000,
                    help="output cap (default 900000, ceiling 5000000)")
    ap.add_argument("--refresh", action="store_true", help="re-fetch and rewrite")
    ap.add_argument("--verify", action="store_true", help="re-fetch and compare; write nothing")
    ap.add_argument("--dry-run", action="store_true", help="print the plan; no network, no writes")
    ap.add_argument("--retrieval-date", default=None, help="YYYY-MM-DD (default: today, local)")
    args = ap.parse_args(argv)
    try:
        max_dois = sc.require_within(args.max_dois, 1, 100, "--max-dois")
        cap = sc.require_within(args.max_output_bytes, 1, 5_000_000, "--max-output-bytes")
    except sc.DatasetScriptError as err:
        sc.fail(str(err))

    sc.log(f"[crossref] bounded: <= {max_dois} sequential API calls, <= {cap} bytes output")
    if args.dry_run:
        sc.log(f"[crossref] dry-run: would GET {API}{{doi}} for the first {max_dois} DOIs of "
               f"{sc.rel(DOI_ORDER_FILE)}")
        sc.log(f"[crossref] dry-run: would write {sc.rel(OUT_PATH)} + provenance")
        return 0
    if not (args.refresh or args.verify) and sc.outputs_match_provenance(PROV_PATH, [OUT_PATH]):
        sc.log("[crossref] committed output matches provenance; nothing to do (offline)")
        return 0
    try:
        data, counters = build(max_dois, cap)
    except (sc.DatasetScriptError, ValueError) as err:
        sc.fail(str(err))
    sc.log(f"[crossref] sha256={sc.sha256_bytes(data)} counters={counters}")
    if args.verify:
        same = OUT_PATH.exists() and OUT_PATH.read_bytes() == data
        sc.log(f"[crossref] verify: identical to committed file = {same} "
               "(live API data can drift; a difference is not necessarily an error)")
        return 0 if same else 1

    retrieval_date = args.retrieval_date or sc.today_local()
    changed = sc.write_bytes_if_changed(OUT_PATH, data)
    prov = {
        "source_dataset": "crossref",
        "source_version": SOURCE_VERSION,
        "input_path": f"{API}{{doi}} for each of the first {max_dois} DOIs in {sc.rel(DOI_ORDER_FILE)}",
        "input_order_file": sc.rel(DOI_ORDER_FILE),
        "input_order_file_sha256": sc.sha256_file(DOI_ORDER_FILE),
        "rule_version": RULE_VERSION,
        "selection_rule": (
            f"message object for each DOI in DBLP order-file order, deduplicated, one compact JSON "
            f"object per line, keys sorted, capped at {cap} bytes; removed fields: "
            f"{list(REDACTED_FIELDS)}"
        ),
        "redactions": list(REDACTED_FIELDS),
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_crossref_sample.py",
        "output_paths": [sc.rel(OUT_PATH)],
        "output_sha256": {sc.rel(OUT_PATH): sc.sha256_bytes(data)},
        "counters": counters,
    }
    pchanged = sc.write_provenance(PROV_PATH, prov)
    sc.log(f"[crossref] wrote file={changed} provenance={pchanged}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
