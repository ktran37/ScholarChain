#!/usr/bin/env python3
"""Bounded OpenAlex sample linked to the DBLP sample (works by DOI, then their authors).

OpenAlex is CC0 (bucket LICENSE.txt and the OpenAlex documentation say so). The full snapshot is
~745 GB compressed JSON Lines and is NEVER fetched here. This script makes exactly two anonymous
API calls (one for works, one for authors), each capped at 8 MiB, and writes at most
--max-output-bytes per file.

Selection rule `openalex-api-by-dblp-doi/1`:
  works   = records returned for the first --max-works DOIs of the DBLP DOI order file, emitted
            in DOI-file order. A requested DOI is matched to a record by its primary `doi`
            first, then by an alias DOI in `locations[].id` (OpenAlex merges duplicate works,
            so the primary DOI of the record can differ from the DOI DBLP gives). Requested
            DOIs with no record are counted, never invented;
  authors = records for the first --max-authors distinct author IDs, in order of first
            appearance across the emitted works.
  redaction: `abstract_inverted_index` is set to null (abstract text can carry publisher
            copyright; ScholarChain does not need it in the repository).
Output is one JSON object per line, keys sorted. Live API data drifts between runs, so the sha256
recorded in the manifest pins the committed bytes; a --refresh may legitimately change them.

Run:  python3 -I datasets/scripts/fetch_openalex_sample.py [--refresh|--verify|--dry-run]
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

RULE_VERSION = "openalex-api-by-dblp-doi/1"
API = "https://api.openalex.org"
DOI_ORDER_FILE = sc.SAMPLES_DIR / "dblp" / "dblp-2026-11-01-sample-dois.txt"
OUT_DIR = sc.SAMPLES_DIR / "openalex"
WORKS_PATH = OUT_DIR / "openalex-works-sample.jsonl"
AUTHORS_PATH = OUT_DIR / "openalex-authors-sample.jsonl"
PROV_PATHS = {
    "works": OUT_DIR / "openalex-works-sample.provenance.json",
    "authors": OUT_DIR / "openalex-authors-sample.provenance.json",
}
REDACTED_FIELDS = ("abstract_inverted_index",)
MAX_RESPONSE_BYTES = 8 * 1024 * 1024
SOURCE_VERSION = (
    "OpenAlex REST API, live data as retrieved on the retrieval date "
    "(not a frozen snapshot; the quarterly S3 snapshot is not used for samples)"
)


def short_id(url_or_id: str) -> str:
    return url_or_id.rsplit("/", 1)[-1]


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


def api_list(entity: str, filter_expr: str, per_page: int):
    query = urllib.parse.urlencode(
        {"filter": filter_expr, "per_page": str(per_page)}, safe=":|/,"
    )
    url = f"{API}/{entity}?{query}"
    status, _, body = sc.http_get(url, max_bytes=MAX_RESPONSE_BYTES)
    if status != 200:
        raise sc.DatasetScriptError(f"{url} -> HTTP {status}")
    payload = json.loads(body.decode("utf-8"))
    return url, payload


def cap_records(records, max_bytes):
    """Keep records in order while the serialized output stays within max_bytes."""
    kept, dropped, total = [], 0, 0
    for rec in records:
        size = len(sc.jsonl_bytes([rec]))
        if total + size > max_bytes:
            dropped += 1
            continue
        kept.append(rec)
        total += size
    return kept, dropped


def build(max_works, max_authors, max_output_bytes):
    dois = read_dois(max_works)
    filter_dois = "|".join(f"https://doi.org/{d}" for d in dois)
    works_url, payload = api_list("works", f"doi:{filter_dois}", 100)
    results = payload.get("results", [])
    meta_count = payload.get("meta", {}).get("count")
    # A requested DOI can be answered by a work whose PRIMARY doi differs (OpenAlex merges
    # duplicate records, e.g. an ACM DOI and an IEEE DOI for one paper). The requested DOI then
    # survives only in locations[].id as "doi:<doi>". Match primary DOI first, alias second.
    by_primary, by_alias = {}, {}
    for rec in results:
        primary = (rec.get("doi") or "").lower().replace("https://doi.org/", "")
        if primary:
            by_primary[primary] = rec
        for loc in rec.get("locations") or []:
            loc_id = (loc.get("id") or "")
            if loc_id.lower().startswith("doi:"):
                by_alias.setdefault(loc_id[4:].lower(), rec)
    ordered, emitted_ids = [], set()
    matched_primary = matched_alias = 0
    for d in dois:
        rec = by_primary.get(d.lower())
        if rec is not None:
            matched_primary += 1
        else:
            rec = by_alias.get(d.lower())
            if rec is not None:
                matched_alias += 1
        if rec is not None and rec["id"] not in emitted_ids:
            emitted_ids.add(rec["id"])
            ordered.append(rec)
    not_returned = len(dois) - matched_primary - matched_alias
    redacted = 0
    for rec in ordered:
        for field in REDACTED_FIELDS:
            if rec.get(field) is not None:
                rec[field] = None
                redacted += 1
    works, works_dropped = cap_records(ordered, max_output_bytes)

    author_ids, seen = [], set()
    for rec in works:
        for authorship in rec.get("authorships", []):
            aid = short_id((authorship.get("author") or {}).get("id") or "")
            if aid and aid not in seen:
                seen.add(aid)
                author_ids.append(aid)
    author_ids = author_ids[:max_authors]
    time.sleep(0.5)
    authors_url, apayload = api_list("authors", "openalex:" + "|".join(author_ids), 100)
    by_id = {short_id(a.get("id", "")): a for a in apayload.get("results", [])}
    a_ordered = [by_id[i] for i in author_ids if i in by_id]
    authors, authors_dropped = cap_records(a_ordered, max_output_bytes)

    works_bytes = sc.jsonl_bytes(works)
    authors_bytes = sc.jsonl_bytes(authors)
    return {
        "works": {
            "bytes": works_bytes,
            "input": works_url.replace(
                urllib.parse.quote(filter_dois, safe=":|/,"), "<DOIs from the DBLP DOI order file>"
            ),
            "counters": {
                "dois_requested": len(dois),
                "api_meta_count": meta_count,
                "api_records_received": len(results),
                "requested_dois_matched_by_primary_doi": matched_primary,
                "requested_dois_matched_by_alias_in_locations": matched_alias,
                "requested_dois_unmatched": not_returned,
                "records_written": len(works),
                "records_dropped_by_byte_cap": works_dropped,
                "records_redacted": redacted,
                "bytes_written": len(works_bytes),
            },
        },
        "authors": {
            "bytes": authors_bytes,
            "input": f"{API}/authors?filter=openalex:<first {len(author_ids)} distinct author IDs of the works sample>&per_page=100",
            "counters": {
                "author_ids_requested": len(author_ids),
                "api_records_received": len(apayload.get("results", [])),
                "records_not_returned_for_requested_ids": len(author_ids) - len(a_ordered),
                "records_written": len(authors),
                "records_dropped_by_byte_cap": authors_dropped,
                "records_redacted": 0,
                "bytes_written": len(authors_bytes),
            },
        },
    }


def provenance(kind, built, out_path, args, retrieval_date, max_works, max_authors, cap):
    return {
        "source_dataset": "openalex",
        "source_version": SOURCE_VERSION,
        "input_path": built[kind]["input"],
        "input_order_file": sc.rel(DOI_ORDER_FILE),
        "input_order_file_sha256": sc.sha256_file(DOI_ORDER_FILE),
        "rule_version": RULE_VERSION,
        "selection_rule": (
            f"works: first {max_works} DOIs of the DBLP order file, emitted in file order; "
            f"authors: first {max_authors} distinct author IDs by first appearance in the works "
            f"sample; one compact JSON object per line, keys sorted, capped at {cap} bytes; "
            f"redacted fields set to null: {list(REDACTED_FIELDS)}"
        ),
        "redactions": list(REDACTED_FIELDS) if kind == "works" else [],
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_openalex_sample.py",
        "output_paths": [sc.rel(out_path)],
        "output_sha256": {sc.rel(out_path): sc.sha256_bytes(built[kind]["bytes"])},
        "counters": built[kind]["counters"],
    }


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--max-works", type=int, default=40, help="DOIs to request (1..100, default 40)")
    ap.add_argument("--max-authors", type=int, default=30, help="author IDs to request (1..100, default 30)")
    ap.add_argument("--max-output-bytes", type=int, default=900_000,
                    help="cap per output file (default 900000, ceiling 5000000)")
    ap.add_argument("--refresh", action="store_true", help="re-fetch and rewrite")
    ap.add_argument("--verify", action="store_true", help="re-fetch and compare; write nothing")
    ap.add_argument("--dry-run", action="store_true", help="print the plan; no network, no writes")
    ap.add_argument("--retrieval-date", default=None, help="YYYY-MM-DD (default: today, local)")
    args = ap.parse_args(argv)
    try:
        max_works = sc.require_within(args.max_works, 1, 100, "--max-works")
        max_authors = sc.require_within(args.max_authors, 1, 100, "--max-authors")
        cap = sc.require_within(args.max_output_bytes, 1, 5_000_000, "--max-output-bytes")
    except sc.DatasetScriptError as err:
        sc.fail(str(err))

    sc.log(f"[openalex] bounded: 2 API calls, <= {max_works} works, <= {max_authors} authors, "
           f"<= {cap} bytes per output file")
    if args.dry_run:
        sc.log(f"[openalex] dry-run: would GET {API}/works?filter=doi:<{max_works} DOIs>&per_page=100")
        sc.log(f"[openalex] dry-run: would GET {API}/authors?filter=openalex:<{max_authors} IDs>&per_page=100")
        sc.log(f"[openalex] dry-run: would write {sc.rel(WORKS_PATH)}, {sc.rel(AUTHORS_PATH)} + provenance")
        return 0

    outputs = [WORKS_PATH, AUTHORS_PATH]
    if not (args.refresh or args.verify) and all(
        sc.outputs_match_provenance(PROV_PATHS[k], [p]) for k, p in zip(("works", "authors"), outputs)
    ):
        sc.log("[openalex] committed outputs match provenance; nothing to do (offline)")
        return 0
    try:
        built = build(max_works, max_authors, cap)
    except (sc.DatasetScriptError, ValueError) as err:
        sc.fail(str(err))
    for kind in ("works", "authors"):
        sc.log(f"[openalex] {kind}: sha256={sc.sha256_bytes(built[kind]['bytes'])} "
               f"counters={built[kind]['counters']}")
    if args.verify:
        same = all(
            p.exists() and p.read_bytes() == built[k]["bytes"]
            for k, p in (("works", WORKS_PATH), ("authors", AUTHORS_PATH))
        )
        sc.log(f"[openalex] verify: identical to committed files = {same} "
               "(live API data can drift; a difference is not necessarily an error)")
        return 0 if same else 1

    retrieval_date = args.retrieval_date or sc.today_local()
    for kind, path in (("works", WORKS_PATH), ("authors", AUTHORS_PATH)):
        changed = sc.write_bytes_if_changed(path, built[kind]["bytes"])
        prov = provenance(kind, built, path, args, retrieval_date, max_works, max_authors, cap)
        pchanged = sc.write_provenance(PROV_PATHS[kind], prov)
        sc.log(f"[openalex] {kind}: wrote file={changed} provenance={pchanged}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
