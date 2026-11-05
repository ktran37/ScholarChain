#!/usr/bin/env python3
"""Capture small raw evidence for the observed facts quoted in dataset-manifest.yaml.

Each capture is an anonymous, bounded request to an official URL. The response (or only its
headers) is saved under datasets/evidence/<dataset>/ and described in datasets/evidence/index.json
with its URL, method, HTTP status, UTC retrieval time, byte count and sha256. The manifest cites
entries as [ev:<id>] and validate_manifest.py checks that each cited file exists and still
matches its recorded sha256.

What is NOT stored, on purpose:
  * the 672 KB OpenAlex snapshot manifest.json: an index entry (stored: false) records its URL,
    exact refetch command, byte count and sha256, and a small derived summary file keeps the
    figures the manifest quotes;
  * GitHub API JSON for orcid-model: it contains committer e-mail addresses, so only a derived
    summary (sha, date, first message line, license fields) is stored;
  * third-party web pages that were read only through WebFetch (their facts are listed in the
    manifest under evidence.webfetch_summary_only and are not presented as captured files).

Header captures keep an allowlist of headers (browser-telemetry headers such as Report-To are
dropped). Idempotent: an entry whose stored file still matches its sha256 is skipped, so a rerun
is offline and leaves every file and the index byte-identical. --refresh refetches everything.

Run:  python3 -I datasets/scripts/capture_evidence.py [--refresh|--dry-run|--only <id>]
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

EVIDENCE_DIR = sc.DATASETS_DIR / "evidence"
INDEX_PATH = EVIDENCE_DIR / "index.json"
RULE_VERSION = "evidence-capture/1"
KEEP_HEADERS = {"status", "date", "content-type", "content-length", "content-range", "last-modified",
                "etag", "accept-ranges", "location", "server", "expires", "cache-control"}
BODY_HEADERS = ("etag", "last-modified", "content-length", "content-type")

DBLP_REL = "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz"
OPENALEX_MANIFEST_URL = "https://openalex.s3.amazonaws.com/data/jsonl/manifest.json"
OPENALEX_MANIFEST_SHA256 = "2b3d611b3ec93912b7b655ee139310936048a689c0f3508052a73af03a6c453f"
OPENALEX_MANIFEST_MAX = 2 * 1024 * 1024
GH_COMMITS = "https://api.github.com/repos/ORCID/orcid-model/commits?path=src/main/resources/record_3.0&per_page=1"
GH_REPO = "https://api.github.com/repos/ORCID/orcid-model"

# kind: head | range0 | body | derived-openalex | derived-gh-commit | derived-gh-repo | existing
TARGETS = [
    dict(id="dblp-release-head", dataset="dblp", kind="head", url=DBLP_REL, file="dblp/release-head.headers.txt",
         purpose="Content-Length 1116142729, Last-Modified and ETag of the pinned DBLP release file"),
    dict(id="dblp-release-range0", dataset="dblp", kind="range0", url=DBLP_REL, file="dblp/release-range-0-0.headers.txt",
         purpose="Range request answers 206 with Content-Range total 1116142729 (1-byte probe; the sampler's own 8 MiB range request enforces the same total)"),
    dict(id="dblp-release-md5", dataset="dblp", kind="body", url=DBLP_REL + ".md5", file="dblp/dblp-2026-11-01.xml.gz.md5", max_bytes=4096,
         purpose="Official MD5 of the pinned release file"),
    dict(id="dblp-dtd-md5", dataset="dblp", kind="body",
         url="https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2023/dblp-2023-06-28.dtd.md5",
         file="dblp/dblp-2023-06-28.dtd.md5", max_bytes=4096, purpose="Official MD5 of the pinned DTD"),
    dict(id="dblp-readme", dataset="dblp", kind="body", url="https://dblp.org/xml/README.txt", file="dblp/README.txt",
         max_bytes=65536, purpose="dblp XML README: license statement (CC0 1.0, ODC-By 1.0 secondary)"),
    dict(id="openalex-license", dataset="openalex", kind="body", url="https://openalex.s3.amazonaws.com/LICENSE.txt",
         file="openalex/LICENSE.txt", max_bytes=65536, purpose="Bucket LICENSE.txt: CC0 1.0 Universal legal text"),
    dict(id="openalex-s3-listing", dataset="openalex", kind="body",
         url="https://openalex.s3.amazonaws.com/?list-type=2&prefix=data/jsonl/&delimiter=/&max-keys=30",
         file="openalex/s3-listing-data-jsonl.xml", max_bytes=65536,
         purpose="Anonymous S3 listing: data/jsonl/manifest.json LastModified 2026-10-14T18:27:44Z (snapshot date)"),
    dict(id="openalex-manifest-summary", dataset="openalex", kind="derived-openalex", url=OPENALEX_MANIFEST_URL,
         file="openalex/manifest-summary.json",
         purpose="Totals and per-entity figures derived from the snapshot manifest.json (source not stored)"),
    dict(id="orcid-figshare-record", dataset="orcid", kind="existing",
         file="samples/orcid/source-record/figshare-article-34697766.json",
         provenance="samples/orcid/source-record/figshare-article-34697766.provenance.json",
         purpose="Figshare article record: release date, CC0 license, file names, byte sizes, md5 values"),
    dict(id="orcid-model-commit-summary", dataset="orcid", kind="derived-gh-commit", url=GH_COMMITS,
         file="orcid/orcid-model-commit-summary.json",
         purpose="Latest commit touching record_3.0 when the XSD pin was made (derived; raw JSON holds committer e-mails)"),
    dict(id="orcid-model-license-summary", dataset="orcid", kind="derived-gh-repo", url=GH_REPO,
         file="orcid/orcid-model-license-summary.json",
         purpose="GitHub-reported license of ORCID/orcid-model: other / NOASSERTION (derived)"),
    dict(id="crossref-pdf-doi-redirect", dataset="crossref", kind="head-noredirect", url="https://doi.org/10.13003/nggf-vt1j",
         file="crossref/public-data-file-doi-redirect.headers.txt",
         purpose="DOI 10.13003/nggf-vt1j redirects (302) to the AcademicTorrents page whose path holds the infohash"),
]


def filtered(header_text: str) -> str:
    out = []
    for line in header_text.splitlines():
        name = line.split(":", 1)[0].strip().lower()
        if name in KEEP_HEADERS:
            out.append(line)
    return "\n".join(out) + "\n"


def load_index():
    if INDEX_PATH.exists():
        return json.loads(INDEX_PATH.read_text(encoding="utf-8"))
    return {"entries": []}


def entry_ok(entry, base: Path) -> bool:
    if entry is None:
        return False
    if not entry.get("stored", True):
        return True
    path = base / entry["file"]
    return path.is_file() and sc.sha256_file(path) == entry.get("sha256")


def body_headers(headers_by_name):
    return {k: headers_by_name[k] for k in BODY_HEADERS if k in headers_by_name}


def fetch_body(target):
    status, headers, body = sc.http_get(target["url"], max_bytes=target["max_bytes"])
    return status, body, body_headers(headers)


def build_entry(target, data: bytes, status, extra=None):
    entry = {
        "id": target["id"], "dataset": target["dataset"], "purpose": target["purpose"],
        "url": target.get("url"), "method": {"head": "HEAD", "head-noredirect": "HEAD (redirect not followed)",
                                             "range0": "GET Range: bytes=0-0"}.get(target["kind"], "GET"),
        "stored": True, "file": target["file"].replace("\\", "/"),
        "http_status": status, "bytes": len(data), "sha256": sc.sha256_bytes(data),
        "retrieved_at_utc": sc.utc_now(),
    }
    if extra:
        entry.update(extra)
    return entry


def capture(target):
    """Return (list_of_entries, {relative_path: bytes}) for one target."""
    kind = target["kind"]
    if kind in ("head", "head-noredirect"):
        status, text = sc.http_head(target["url"], follow_redirects=(kind == "head"))
        data = filtered(text).encode("utf-8")
        return [build_entry(target, data, status, {"headers_kept": sorted(KEEP_HEADERS)})], {target["file"]: data}
    if kind == "range0":
        status, text = sc.http_range_probe(target["url"], 0, 0)
        data = filtered(text).encode("utf-8")
        return [build_entry(target, data, status, {"headers_kept": sorted(KEEP_HEADERS)})], {target["file"]: data}
    if kind == "body":
        status, body, hdrs = fetch_body(target)
        return [build_entry(target, body, status, {"response_headers": hdrs})], {target["file"]: body}
    if kind == "derived-openalex":
        status, headers, body = sc.http_get(target["url"], max_bytes=OPENALEX_MANIFEST_MAX)
        src_sha = sc.sha256_bytes(body)
        m = json.loads(body.decode("utf-8"))
        summary = {
            "derived_from": {"url": OPENALEX_MANIFEST_URL, "bytes": len(body), "sha256": src_sha,
                             "sha256_cited_in_manifest": OPENALEX_MANIFEST_SHA256,
                             "matches_cited_sha256": src_sha == OPENALEX_MANIFEST_SHA256,
                             "stored_in_repository": False},
            "refetch_command": f"curl -sS {OPENALEX_MANIFEST_URL} | shasum -a 256",
            "note": "The source file is not stored. OpenAlex may replace it when it publishes a newer snapshot, in which case the refetched hash differs and this summary preserves the figures that were used.",
            "date": m["date"], "format": m["format"], "meta": m["meta"],
            "entities": [
                {"entity": e["entity"], "record_count": e["record_count"], "content_length": e["content_length"],
                 "files": len(e["files"])} for e in sorted(m["entities"], key=lambda e: e["entity"])
            ],
        }
        data = sc.canonical_json_bytes(summary)
        e_sum = build_entry(target, data, status, {"derived": True, "source_sha256": src_sha, "source_bytes": len(body),
                                                   "response_headers": body_headers(headers)})
        e_full = {
            "id": "openalex-manifest-full", "dataset": "openalex", "stored": False, "method": "GET",
            "purpose": "Snapshot manifest.json itself (672 KB): kept out of the repository",
            "url": OPENALEX_MANIFEST_URL, "http_status": status, "bytes": len(body), "sha256": src_sha,
            "retrieved_at_utc": e_sum["retrieved_at_utc"],
            "refetch_command": f"curl -sS {OPENALEX_MANIFEST_URL} | shasum -a 256",
            "derived_summary_id": "openalex-manifest-summary",
        }
        return [e_sum, e_full], {target["file"]: data}
    if kind == "derived-gh-commit":
        status, headers, body = sc.http_get(target["url"], max_bytes=200_000)
        c = json.loads(body.decode("utf-8"))[0]
        summary = {"derived_from": {"url": target["url"], "bytes": len(body), "sha256": sc.sha256_bytes(body),
                                    "stored_in_repository": False,
                                    "reason_not_stored": "raw JSON contains committer e-mail addresses"},
                   "commit_sha": c["sha"], "committer_date": c["commit"]["committer"]["date"],
                   "message_first_line": c["commit"]["message"].splitlines()[0]}
        data = sc.canonical_json_bytes(summary)
        return [build_entry(target, data, status, {"derived": True, "source_sha256": sc.sha256_bytes(body)})], {target["file"]: data}
    if kind == "derived-gh-repo":
        status, headers, body = sc.http_get(target["url"], max_bytes=200_000)
        r = json.loads(body.decode("utf-8"))
        lic = r.get("license") or {}
        summary = {"derived_from": {"url": target["url"], "bytes": len(body), "sha256": sc.sha256_bytes(body),
                                    "stored_in_repository": False, "reason_not_stored": "bulky and not needed"},
                   "full_name": r.get("full_name"), "default_branch": r.get("default_branch"),
                   "pushed_at": r.get("pushed_at"),
                   "license": {"key": lic.get("key"), "name": lic.get("name"), "spdx_id": lic.get("spdx_id")}}
        data = sc.canonical_json_bytes(summary)
        return [build_entry(target, data, status, {"derived": True, "source_sha256": sc.sha256_bytes(body)})], {target["file"]: data}
    raise sc.DatasetScriptError(f"unknown kind {kind}")


def existing_entry(target):
    path = sc.DATASETS_DIR / target["file"]
    prov = json.loads((sc.DATASETS_DIR / target["provenance"]).read_text(encoding="utf-8"))
    if not path.is_file():
        raise sc.DatasetScriptError(f"{target['file']} missing; run fetch_orcid_source_metadata.py first")
    return {
        "id": target["id"], "dataset": target["dataset"], "purpose": target["purpose"], "url": prov["input_path"],
        "method": "GET", "stored": True, "file": target["file"], "http_status": 200,
        "bytes": path.stat().st_size, "sha256": sc.sha256_file(path),
        "retrieved_at_utc": prov["retrieved_at_utc"], "captured_by": "datasets/scripts/fetch_orcid_source_metadata.py",
    }


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--refresh", action="store_true", help="refetch every target")
    ap.add_argument("--only", default=None, help="capture only this id")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args(argv)
    sc.log(f"[evidence] bounded: {len(TARGETS)} targets, anonymous, each response capped (largest 2 MiB, "
           "kept out of the repository)")
    if args.dry_run:
        for t in TARGETS:
            sc.log(f"[evidence] dry-run: {t['id']}: {t.get('url', t.get('file'))} -> evidence/{t['file']}")
        return 0
    index = load_index()
    by_id = {e["id"]: e for e in index.get("entries", [])}
    changed_files = 0
    for t in TARGETS:
        if args.only and t["id"] != args.only:
            continue
        if t["kind"] == "existing":
            by_id[t["id"]] = existing_entry(t)
            continue
        base = EVIDENCE_DIR
        cur = by_id.get(t["id"])
        extra_ok = t["kind"] != "derived-openalex" or by_id.get("openalex-manifest-full") is not None
        if not args.refresh and entry_ok(cur, base) and extra_ok:
            sc.log(f"[evidence] {t['id']}: stored file matches index; nothing to do (offline)")
            continue
        try:
            entries, files = capture(t)
        except (sc.DatasetScriptError, ValueError, KeyError, IndexError) as err:
            sc.fail(f"{t['id']}: {err}")
        for rel_path, data in files.items():
            changed_files += int(sc.write_bytes_if_changed(base / rel_path, data))
        for e in entries:
            by_id[e["id"]] = e
        sc.log(f"[evidence] {t['id']}: captured {sum(len(d) for d in files.values())} bytes")
    doc = {
        "index_version": 1, "rule_version": RULE_VERSION,
        "description": "Raw evidence for facts quoted in dataset-manifest.yaml. Paths are relative to datasets/evidence/ except entries whose file starts with samples/ (relative to datasets/).",
        "entries": [by_id[k] for k in sorted(by_id)],
    }
    wrote = sc.write_bytes_if_changed(INDEX_PATH, sc.canonical_json_bytes(doc))
    sc.log(f"[evidence] index {sc.rel(INDEX_PATH)}: {len(doc['entries'])} entries, rewritten={wrote}, files changed={changed_files}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
