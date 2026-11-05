#!/usr/bin/env python3
"""Fetch the ORCID record 3.0 XSD closure at a PINNED upstream commit into the local cache.

The XSDs are the reference for the XML shape of ORCID records and Public Data File summaries.
They carry an "MIT-Style License" header (the GitHub repository reports no SPDX license), so they
are NOT committed. What is committed is `datasets/schemas/orcid/xsd-pins.json`: upstream commit,
file list, byte counts and sha256 of every file. This script restores the files into
datasets/.cache/orcid/xsd-<commit8>/ and verifies every hash against the pins.

Bounds: at most 60 files, each at most 1 MiB; ~100 KiB per file in practice.

Modes:
  (default)  restore from pins; offline if the cache already matches the pins;
  --pin      re-derive the closure from record-3.0.xsd at --commit and rewrite the pins file
             (use only when deliberately moving the pin);
  --dry-run  print the plan.

Run:  python3 -I datasets/scripts/fetch_orcid_xsd.py [--pin --commit <40-hex>] [--dry-run]
"""

from __future__ import annotations

import argparse
import json
import posixpath
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

REPO = "ORCID/orcid-model"
BASE_PATH = "src/main/resources"
ROOT_XSD = "record_3.0/record-3.0.xsd"
DEFAULT_COMMIT = "cc7e9f18b72307a7861c8e0e6f641d83aaa01a63"
PINS_PATH = sc.SCHEMAS_DIR / "orcid" / "xsd-pins.json"
MAX_FILES = 60
MAX_FILE_BYTES = 1024 * 1024
SCHEMA_LOCATION_RE = re.compile(rb'schemaLocation\s*=\s*"([^"]+)"')


def raw_url(commit: str, rel_path: str) -> str:
    return f"https://raw.githubusercontent.com/{REPO}/{commit}/{BASE_PATH}/{rel_path}"


def cache_dir(commit: str) -> Path:
    return sc.CACHE_DIR / "orcid" / f"xsd-{commit[:8]}"


def derive_closure(commit: str):
    """Breadth-first crawl of schemaLocation imports/includes, bounded by MAX_FILES."""
    queue, seen, files = [ROOT_XSD], set(), {}
    while queue:
        rel_path = queue.pop(0)
        if rel_path in seen:
            continue
        if len(seen) >= MAX_FILES:
            raise sc.DatasetScriptError(f"more than {MAX_FILES} XSD files; refusing to continue")
        seen.add(rel_path)
        _, _, body = sc.http_get(raw_url(commit, rel_path), max_bytes=MAX_FILE_BYTES)
        files[rel_path] = body
        for m in SCHEMA_LOCATION_RE.finditer(body):
            loc = m.group(1).decode("ascii")
            if loc.startswith(("http://", "https://")):
                continue  # external namespaces are not fetched
            target = posixpath.normpath(posixpath.join(posixpath.dirname(rel_path), loc))
            if target.startswith(".."):
                raise sc.DatasetScriptError(f"schemaLocation escapes the schema root: {loc}")
            queue.append(target)
    return files


def write_pins(commit: str, files) -> None:
    pins = {
        "source_dataset": "orcid",
        "artifact": "ORCID record 3.0 XSD closure (reference schema, not committed)",
        "upstream_repository": f"https://github.com/{REPO}",
        "upstream_commit": commit,
        "upstream_path_prefix": BASE_PATH,
        "root_schema": ROOT_XSD,
        "license_note": "Each XSD carries an 'MIT-Style License (MIT)' header; "
                        "the GitHub API reports license 'other' (NOASSERTION) for the repository.",
        "files": [
            {"path": p, "bytes": len(b), "sha256": sc.sha256_bytes(b)} for p, b in sorted(files.items())
        ],
    }
    sc.write_bytes_if_changed(PINS_PATH, sc.canonical_json_bytes(pins))


def restore(pins) -> int:
    commit = pins["upstream_commit"]
    target = cache_dir(commit)
    fetched = 0
    for entry in pins["files"]:
        dest = target / entry["path"]
        if dest.exists() and sc.sha256_file(dest) == entry["sha256"]:
            continue
        _, _, body = sc.http_get(raw_url(commit, entry["path"]), max_bytes=MAX_FILE_BYTES)
        if sc.sha256_bytes(body) != entry["sha256"] or len(body) != entry["bytes"]:
            raise sc.DatasetScriptError(f"{entry['path']} does not match the pinned sha256")
        sc.write_bytes_if_changed(dest, body)
        fetched += 1
    return fetched


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--pin", action="store_true", help="re-derive closure and rewrite the pins file")
    ap.add_argument("--commit", default=DEFAULT_COMMIT, help="40-hex upstream commit (with --pin)")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args(argv)
    if not re.fullmatch(r"[0-9a-f]{40}", args.commit):
        sc.fail("--commit must be a full 40-hex commit id (no branch names)")

    if args.pin:
        sc.log(f"[orcid-xsd] pin mode: crawl <= {MAX_FILES} files at {args.commit}")
        if args.dry_run:
            return 0
        try:
            files = derive_closure(args.commit)
        except sc.DatasetScriptError as err:
            sc.fail(str(err))
        write_pins(args.commit, files)
        sc.log(f"[orcid-xsd] wrote {sc.rel(PINS_PATH)} with {len(files)} files")
        return 0

    if not PINS_PATH.exists():
        sc.fail(f"{sc.rel(PINS_PATH)} missing; run with --pin first")
    pins = json.loads(PINS_PATH.read_text(encoding="utf-8"))
    sc.log(f"[orcid-xsd] restore {len(pins['files'])} files at {pins['upstream_commit'][:8]} "
           f"into {sc.rel(cache_dir(pins['upstream_commit']))}")
    if args.dry_run:
        return 0
    try:
        fetched = restore(pins)
    except sc.DatasetScriptError as err:
        sc.fail(str(err))
    sc.log(f"[orcid-xsd] ok: {fetched} fetched, {len(pins['files']) - fetched} already verified")
    return 0


if __name__ == "__main__":
    sys.exit(main())
