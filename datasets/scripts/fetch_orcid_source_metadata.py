#!/usr/bin/env python3
"""Record the official ORCID Public Data File release metadata (one small JSON, no data files).

The ORCID Public Data File 2026 is ~291 GB compressed (Figshare record 34697766) and is NEVER
downloaded by ScholarChain scripts. This script performs ONE anonymous GET against the public
Figshare API for the article record (response capped at 1 MiB) and stores it unmodified. The
record is the primary evidence for the release date, license (CC0), file names, byte sizes and
per-file md5 values quoted in dataset-manifest.yaml.

Idempotent: if the committed file matches its provenance, nothing is fetched. --refresh refetches
(Figshare may update `modified_date`, so a refresh can change the hash).

Run:  python3 -I datasets/scripts/fetch_orcid_source_metadata.py [--refresh|--dry-run]
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

ARTICLE_ID = 34697766
URL = f"https://api.figshare.com/v2/articles/{ARTICLE_ID}"
OUT_PATH = sc.SAMPLES_DIR / "orcid" / "source-record" / f"figshare-article-{ARTICLE_ID}.json"
PROV_PATH = OUT_PATH.with_suffix(".provenance.json")
MAX_BYTES = 1024 * 1024
RULE_VERSION = "figshare-article-metadata/1"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--refresh", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--retrieval-date", default=None)
    args = ap.parse_args(argv)
    sc.log(f"[orcid-source] bounded: 1 GET, <= {MAX_BYTES} bytes; data files are never fetched")
    if args.dry_run:
        sc.log(f"[orcid-source] dry-run: would GET {URL} and write {sc.rel(OUT_PATH)}")
        return 0
    if not args.refresh and sc.outputs_match_provenance(PROV_PATH, [OUT_PATH]):
        sc.log("[orcid-source] committed record matches provenance; nothing to do (offline)")
        return 0
    try:
        status, _, body = sc.http_get(URL, max_bytes=MAX_BYTES)
        article = json.loads(body.decode("utf-8"))
    except (sc.DatasetScriptError, ValueError) as err:
        sc.fail(str(err))
    if status != 200 or article.get("id") != ARTICLE_ID:
        sc.fail("unexpected Figshare response")
    changed = sc.write_bytes_if_changed(OUT_PATH, body)
    files = article.get("files", [])
    prov = {
        "source_dataset": "orcid",
        "source_version": f"{article.get('title')} (Figshare article {ARTICLE_ID} v{article.get('version')}, "
                          f"published {article.get('published_date')})",
        "input_path": URL,
        "rule_version": RULE_VERSION,
        "selection_rule": "Figshare article record stored byte-for-byte as received.",
        "retrieval_date": args.retrieval_date or sc.today_local(),
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_orcid_source_metadata.py",
        "output_paths": [sc.rel(OUT_PATH)],
        "output_sha256": {sc.rel(OUT_PATH): sc.sha256_bytes(body)},
        "counters": {
            "bytes_written": len(body),
            "files_listed": len(files),
            "total_bytes_listed": sum(f.get("size", 0) for f in files),
        },
    }
    pchanged = sc.write_provenance(PROV_PATH, prov)
    sc.log(f"[orcid-source] wrote file={changed} provenance={pchanged}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
