#!/usr/bin/env python3
"""Stratified, seeded, bounded expansion of the Phase 5 entity-resolution evaluation samples.

Authority: docs/agent-runs/phase-05/human-gate-data-expansion.md. Limits are copied from it.

Strata implemented here:
  B  work hard negatives (Crossref only). Notice/original pairs from the Crossref relation
     `update-to` (a correction, erratum or corrigendum notice and the work it updates). A pair is
     accepted only when the two DOIs differ, both records are retrieved (HTTP 200), the venue
     (container-title) is the same, and the normalised titles have Jaccard similarity >= 0.5.
     Target: 15 pairs = 30 works (record section 3, "about 30").
  A  CJK author names (OpenAlex). NOT RUN in this pass: the anonymous OpenAlex search returned
     HTTP 503 (paused) and then HTTP 429 (rate limit, retryAfter 34 s). Record rule 6 requires a
     stop and report on 429, so no retry and no API key were used. See the report.
  C  common surnames (OpenAlex plus Crossref). NOT RUN for the same reason.

Selection rule (fixed seed SEED): candidates are ordered by sha256(SEED + "|" + key), and the
first candidates that pass the acceptance checks are taken. No label, resolver output or
entity-resolution output is read.

Every request goes through expansion_ledger.get(), so the byte ledger is complete. Records are
cached in datasets/.cache/expansion/records/ (untracked), so a rerun never downloads a record twice.

Subcommands:
  stratum-b   discover, check and cache the Crossref pairs (network; ledgered)
  commit      write the committed sample files and provenance from the cache (no network)
  commit --out-dir DIR
              rehearsal: the same commit, with both output files written to DIR instead of the
              repository (the sidecar still names the canonical repository paths)
  summary     print the selection counters

Run: python3 -I datasets/scripts/fetch_expansion_sample.py stratum-b
     python3 -I datasets/scripts/fetch_expansion_sample.py commit
     python3 -I datasets/scripts/fetch_expansion_sample.py commit --out-dir <empty scratch dir>
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import urllib.parse
from pathlib import Path
from typing import Dict, List, Optional, Tuple

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import sc_common as sc  # noqa: E402
import expansion_ledger as led  # noqa: E402

SEED = "scholarchain-phase5-expansion/2026-11-07"
RULE_B = "phase5-expansion-B-crossref-update-to/1"
CROSSREF_WORKS = "https://api.crossref.org/works"
B_PAIRS_TARGET = 15
B_POOL_PAGES = 2
B_ROWS = 50
TITLE_JACCARD_MIN = 0.5
MIN_TITLE_TOKENS = 3
CROSSREF_SOURCE_VERSION = (
    "Crossref REST API (api.crossref.org), live data as retrieved; anonymous public pool; "
    "generic User-Agent; no contact-address parameter"
)
EXP_OUT = sc.SAMPLES_DIR / "expansion"
CROSSREF_OUT = EXP_OUT / "crossref-works-expansion.jsonl"
CROSSREF_PROV = EXP_OUT / "crossref-works-expansion.provenance.json"
RECORDS_DIR = led.EXP_DIR / "records"
SELECTION_LOG = led.EXP_DIR / "selection-log.json"
RETRY_503_WAITS = (45, 90, 180)

PREFIX_RE = re.compile(
    r"^\s*(erratum|corrigendum|correction|retraction|addendum|comment|reply|publisher'?s note)\b"
    r"\s*(to|on|of)?\s*[:\-–—]?\s*",
    re.IGNORECASE,
)


class RunStop(RuntimeError):
    pass


def seed_key(value: str) -> str:
    return hashlib.sha256(f"{SEED}|{value}".encode("utf-8")).hexdigest()


def _cache_paths(kind: str, ident: str) -> Tuple[Path, Path]:
    key = hashlib.sha256(f"{kind}|{ident}".encode("utf-8")).hexdigest()[:24]
    return RECORDS_DIR / f"{kind}-{key}.body", RECORDS_DIR / f"{kind}-{key}.meta.json"


def _verify_cached_body(kind: str, ident: str, meta: dict) -> bytes:
    """Read a cached 200 body and re-hash it against the ledger meta (sha256 and byte count).
    A mismatch means the cache no longer holds the bytes the ledger recorded: stop with exit 2."""
    body_p, _ = _cache_paths(kind, ident)
    if not body_p.exists():
        sc.fail(f"cached body missing for {kind} {ident}; stopped")
    body = body_p.read_bytes()
    if sc.sha256_bytes(body) != meta["sha256"] or len(body) != meta["bytes"]:
        sc.fail(f"cached body for {kind} {ident} does not match its ledger meta (sha256 or bytes); stopped")
    return body


def cached_get(kind: str, ident: str, url: str, stratum: str, label: str) -> Tuple[Optional[int], bytes, dict]:
    """Return (status, body, meta). A 200 body and a 404 are cached; other codes are not.
    A 503 is retried after the waits in RETRY_503_WAITS; any 429 or 403 stops the run.
    A cached 200 body is re-hashed against its meta before it is returned (exit 2 on mismatch)."""
    body_p, meta_p = _cache_paths(kind, ident)
    if body_p.exists() and meta_p.exists():
        meta = json.loads(meta_p.read_text(encoding="utf-8"))
        return 200, _verify_cached_body(kind, ident, meta), meta
    if meta_p.exists() and not body_p.exists():
        meta = json.loads(meta_p.read_text(encoding="utf-8"))
        if meta["status"] == 200:
            sc.fail(f"cached meta for {kind} {ident} records HTTP 200 but its body is missing; stopped")
        return meta["status"], b"", meta
    import time
    for attempt in range(len(RETRY_503_WAITS) + 1):
        row, body = led.get(url, label, stratum)
        if row["status"] != 503 or attempt == len(RETRY_503_WAITS):
            break
        time.sleep(RETRY_503_WAITS[attempt])
    status = row["status"]
    if status == 200:
        RECORDS_DIR.mkdir(parents=True, exist_ok=True)
        body_p.write_bytes(body)
        meta_p.write_text(json.dumps(row, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        return 200, body, row
    if status == 404 and kind.startswith("crossref"):
        RECORDS_DIR.mkdir(parents=True, exist_ok=True)
        meta_p.write_text(json.dumps(row, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        return 404, b"", row
    raise RunStop(f"unexpected HTTP {status} for {label}; not cached; stopped")


def crossref_work(doi: str, stratum: str) -> Tuple[Optional[int], Optional[dict], dict]:
    url = f"{CROSSREF_WORKS}/{urllib.parse.quote(doi, safe='/')}"
    status, body, meta = cached_get("crossref-work", doi.lower(), url, stratum, f"crossref-work {doi}")
    if status != 200:
        return status, None, meta
    return status, json.loads(body.decode("utf-8"))["message"], meta


def crossref_list_page(cursor: str, stratum: str) -> Tuple[dict, dict]:
    params = {
        "filter": "update-type:correction,type:journal-article",
        "select": "DOI,title,type,update-to,container-title",
        "rows": str(B_ROWS),
        "cursor": cursor,
    }
    url = f"{CROSSREF_WORKS}?{urllib.parse.urlencode(params)}"
    status, body, meta = cached_get("crossref-list", cursor, url, stratum, f"crossref-list cursor={cursor[:12]}")
    if status != 200:
        raise RunStop(f"crossref list HTTP {status}")
    return json.loads(body.decode("utf-8"))["message"], meta


def normalised_tokens(title: str) -> set:
    stripped = PREFIX_RE.sub("", title or "", count=1)
    return set(re.findall(r"[a-z0-9]+", stripped.lower()))


def jaccard(a: set, b: set) -> float:
    return len(a & b) / len(a | b) if a | b else 0.0


def first(lst) -> str:
    return (lst or [""])[0] if isinstance(lst, list) else ""


def stratum_b() -> dict:
    cursor, pages, pool, page_meta = "*", 0, [], []
    for _ in range(B_POOL_PAGES):
        msg, meta = crossref_list_page(cursor, "B")
        page_meta.append({"seq": meta["seq"], "retrieved_at_utc": meta["retrieved_at_utc"],
                          "sha256": meta["sha256"], "bytes": meta["bytes"]})
        pages += 1
        for item in msg.get("items", []):
            if item.get("update-to"):
                pool.append(item)
        cursor = msg.get("next-cursor") or ""
        if not cursor:
            break
    pool.sort(key=lambda it: seed_key(it["DOI"].lower()))
    accepted: List[dict] = []
    log: List[dict] = []
    seen = set()
    for notice in pool:
        if len(accepted) >= B_PAIRS_TARGET:
            break
        n_doi = notice["DOI"]
        o_doi = (notice["update-to"][0] or {}).get("DOI", "")
        entry = {"notice_doi": n_doi, "original_doi": o_doi, "accepted": False, "reason": None}
        if not o_doi or o_doi.lower() == n_doi.lower():
            entry["reason"] = "no distinct original DOI"
            log.append(entry)
            continue
        if n_doi.lower() in seen or o_doi.lower() in seen:
            entry["reason"] = "DOI already selected"
            log.append(entry)
            continue
        s_o, msg_o, meta_o = crossref_work(o_doi, "B")
        if s_o != 200:
            entry["reason"] = f"original not retrieved (HTTP {s_o})"
            log.append(entry)
            continue
        s_n, msg_n, meta_n = crossref_work(n_doi, "B")
        if s_n != 200:
            entry["reason"] = f"notice not retrieved (HTTP {s_n})"
            log.append(entry)
            continue
        venue_o, venue_n = first(msg_o.get("container-title")), first(msg_n.get("container-title"))
        if not venue_o or venue_o.lower() != venue_n.lower():
            entry["reason"] = f"venue differs or empty ({venue_o!r} vs {venue_n!r})"
            log.append(entry)
            continue
        tok_o, tok_n = normalised_tokens(first(msg_o.get("title"))), normalised_tokens(first(msg_n.get("title")))
        sim = round(jaccard(tok_o, tok_n), 4)
        entry["title_jaccard"] = sim
        entry["venue"] = venue_o
        if min(len(tok_o), len(tok_n)) < MIN_TITLE_TOKENS or sim < TITLE_JACCARD_MIN:
            entry["reason"] = f"title similarity {sim} below {TITLE_JACCARD_MIN} or too short"
            log.append(entry)
            continue
        entry["accepted"] = True
        entry["reason"] = "accepted"
        log.append(entry)
        seen.update({n_doi.lower(), o_doi.lower()})
        accepted.append({
            "pair_id": f"B-{n_doi.lower()}",
            "notice": {"doi": n_doi, "meta": meta_n, "message": msg_n},
            "original": {"doi": o_doi, "meta": meta_o, "message": msg_o},
            "title_jaccard": sim,
            "venue": venue_o,
        })
    summary = {
        "stratum": "B",
        "rule": RULE_B,
        "seed": SEED,
        "list_pages_requested": pages,
        "pool_notices_with_update_to": len(pool),
        "pairs_target": B_PAIRS_TARGET,
        "pairs_accepted": len(accepted),
        "candidates_examined": len(log),
        "list_page_meta": page_meta,
        "decisions": log,
        "accepted": accepted,
    }
    SELECTION_LOG.parent.mkdir(parents=True, exist_ok=True)
    SELECTION_LOG.write_text(json.dumps(summary, sort_keys=True, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return summary


def _strip_abstract(message: dict) -> dict:
    out = dict(message)
    out.pop("abstract", None)
    return out


ISO_UTC_Z_RE = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$")


def _verify_ledger(sel: dict, per_record: List[dict]) -> Tuple[str, str, List[int], List[int]]:
    """Check every request the committed sample depends on against the request ledger, and return
    (window_min, window_max, list_page_seqs, committed_record_seqs). The dependencies are the list
    pages (the candidate pool) and the committed records. For each one the ledger row must agree
    with the cached meta used by the selection on retrieved_at_utc, the raw response sha256, the
    raw response byte count and the request URL. Any disagreement stops the run with exit 2
    (sc.fail), and this is called before any output file is written."""
    by_seq = {row["seq"]: row for row in led.ledger_rows()}

    def check(seq: int, cached: dict, url_expected: Optional[str]) -> dict:
        row = by_seq.get(seq)
        if row is None:
            sc.fail(f"request ledger has no row seq {seq}")
        if row["retrieved_at_utc"] != cached["retrieved_at_utc"]:
            sc.fail(f"ledger seq {seq} retrieved_at_utc {row['retrieved_at_utc']} != cached {cached['retrieved_at_utc']}")
        if not ISO_UTC_Z_RE.match(row["retrieved_at_utc"]):
            sc.fail(f"ledger seq {seq} retrieved_at_utc is not UTC with Z: {row['retrieved_at_utc']}")
        if row["sha256"] != cached["sha256"]:
            sc.fail(f"ledger seq {seq} sha256 {row['sha256']} != cached {cached['sha256']}")
        if row["bytes"] != cached["bytes"]:
            sc.fail(f"ledger seq {seq} bytes {row['bytes']} != cached {cached['bytes']}")
        if url_expected is not None and row["url"] != url_expected:
            sc.fail(f"ledger seq {seq} url differs from the committed request_url")
        return row

    stamps: List[str] = []
    list_seqs: List[int] = []
    for page in sel["list_page_meta"]:
        check(page["seq"], page, None)
        list_seqs.append(page["seq"])
        stamps.append(page["retrieved_at_utc"])
    record_seqs = set()
    for r in per_record:
        check(r["source_request_seq"], {
            "retrieved_at_utc": r["retrieved_at_utc"],
            "sha256": r["raw_response_sha256"],
            "bytes": r["raw_response_bytes"],
        }, r["request_url"])
        record_seqs.add(r["source_request_seq"])
        stamps.append(r["retrieved_at_utc"])
    if set(list_seqs) & record_seqs:
        sc.fail("a list page and a committed record share one ledger seq")
    return min(stamps), max(stamps), sorted(list_seqs), sorted(record_seqs)


def _replace_bytes(path: Path, data: bytes) -> None:
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_bytes(data)
    os.replace(tmp, path)


def _write_pair(data_path: Path, data: bytes, prov_path: Path, prov_bytes: bytes) -> None:
    """Write the committed data file and then its sidecar, both staged as temporary files first.
    If the sidecar replace raises an exception, the data file is restored to its previous bytes (or
    removed if it did not exist) and the exception is re-raised.
    NOT COVERED: a hard kill (power loss, SIGKILL) between the two os.replace calls. No journal
    exists, so the data file can be new while the sidecar still pins the old hash. Re-running
    commit repairs that state, because commit rewrites both files."""
    old_data = data_path.read_bytes() if data_path.exists() else None
    data_path.parent.mkdir(parents=True, exist_ok=True)
    data_tmp = data_path.with_name(data_path.name + ".tmp")
    prov_tmp = prov_path.with_name(prov_path.name + ".tmp")
    try:
        data_tmp.write_bytes(data)
        prov_tmp.write_bytes(prov_bytes)
        os.replace(data_tmp, data_path)
        try:
            os.replace(prov_tmp, prov_path)
        except BaseException:
            if old_data is None:
                data_path.unlink(missing_ok=True)
            else:
                _replace_bytes(data_path, old_data)
            raise
    finally:
        for tmp in (data_tmp, prov_tmp):
            if tmp.exists():
                tmp.unlink()


def commit(out_dir: Optional[Path] = None) -> int:
    """Write the committed sample and its provenance from the cache and the request ledger.
    out_dir (rehearsal only) redirects both output files; provenance still names the canonical
    repository paths, so a rehearsal can be diffed against the committed sidecar."""
    if not SELECTION_LOG.exists():
        sc.fail("selection log missing; run stratum-b first")
    log_bytes = SELECTION_LOG.read_bytes()
    log_sha = sc.sha256_bytes(log_bytes)
    # The expected selection-log hash is the one already pinned in the committed sidecar (kept in
    # git). Any change to the selection log therefore stops the commit until the pin is updated
    # deliberately.
    if not CROSSREF_PROV.exists():
        sc.fail(f"committed sidecar {sc.rel(CROSSREF_PROV)} missing: cannot verify the selection log pin; stopped")
    pinned = json.loads(CROSSREF_PROV.read_text(encoding="utf-8")).get("selection_log_sha256")
    if pinned != log_sha:
        sc.fail(f"selection log sha256 {log_sha} != pinned {pinned}; stopped")
    sel = json.loads(log_bytes.decode("utf-8"))
    records: List[Tuple[str, dict]] = []
    per_record = []
    for pair in sel["accepted"]:
        for role in ("notice", "original"):
            rec = pair[role]
            # Record content comes from the verified cached body (the raw Crossref response),
            # never from the selection log.
            body = _verify_cached_body("crossref-work", rec["doi"].lower(), rec["meta"])
            raw_message = json.loads(body.decode("utf-8"))["message"]
            if str(raw_message.get("DOI", "")).lower() != rec["doi"].lower():
                sc.fail(f"cached body DOI {raw_message.get('DOI')} != selected {rec['doi']}; stopped")
            msg = _strip_abstract(raw_message)
            records.append((rec["doi"].lower(), msg))
            meta = rec["meta"]
            per_record.append({
                "record_id": f"doi:{rec['doi'].lower()}",
                "stratum": "B",
                "pair_id": pair["pair_id"],
                "role": role,
                "source_request_seq": meta["seq"],
                "retrieved_at_utc": meta["retrieved_at_utc"],
                "request_url": meta["url"],
                "raw_response_bytes": meta["bytes"],
                "raw_response_sha256": meta["sha256"],
                "committed_record_sha256": sc.sha256_bytes(sc.jsonl_bytes([msg])),
            })
    records.sort(key=lambda kv: kv[0])
    data = sc.jsonl_bytes([m for _, m in records])
    if len(data) > 1_000_000:
        sc.fail("committed file would exceed 1000000 bytes")
    target_out = CROSSREF_OUT if out_dir is None else out_dir / CROSSREF_OUT.name
    target_prov = CROSSREF_PROV if out_dir is None else out_dir / CROSSREF_PROV.name
    # Every check runs before any output is written: a failure leaves both files untouched.
    window_min, window_max, list_seqs, record_seqs = _verify_ledger(sel, per_record)
    counters = {
        "stratum_B_pairs_target": sel["pairs_target"],
        "stratum_B_pairs_selected": sel["pairs_accepted"],
        "stratum_B_works_committed": len(records),
        "candidates_examined": sel["candidates_examined"],
        "pool_notices_with_update_to": sel["pool_notices_with_update_to"],
        "list_pages_requested": sel["list_pages_requested"],
        "records_written": len(records),
        "bytes_written": len(data),
        "rejections_by_reason": _count_reasons(sel["decisions"]),
    }
    prov = {
        "source_dataset": "crossref",
        "source_version": CROSSREF_SOURCE_VERSION,
        "retrieval_date": window_max[:10],
        "retrieval_date_timezone": "UTC",
        "retrieval_window_utc": [window_min, window_max],
        "retrieval_time_source": "request ledger retrieved_at_utc (machine clock; not externally verified)",
        "retrieval_date_derivation": ("UTC calendar date of the latest retrieved_at_utc within the retrieval window "
                                      "basis (the list-page and committed-record ledger rows; the maximum is "
                                      "retrieval_window_utc[1]) (datasets/scripts/fetch_expansion_sample.py)"),
        "input_path": "https://api.crossref.org/works?filter=update-type:correction,type:journal-article "
                      "(cursor pages) and https://api.crossref.org/works/{doi} for each pair member",
        "rule_version": RULE_B,
        "selection_rule": (
            "Stratum B (work hard negatives). Notices from the Crossref update-to relation; candidates "
            f"ordered by sha256(seed|notice DOI) with seed {SEED!r}; a pair is accepted when the DOIs "
            "differ, both records return HTTP 200, the container-title is equal and non-empty, and the "
            f"normalised title token Jaccard similarity is >= {TITLE_JACCARD_MIN} with >= {MIN_TITLE_TOKENS} "
            "tokens each. The first pairs that pass are taken until the target is met."
        ),
        "seed": SEED,
        "redactions": ["abstract"],
        "output_paths": [sc.rel(CROSSREF_OUT)],
        "output_sha256": {sc.rel(CROSSREF_OUT): sc.sha256_bytes(data)},
        "script": "datasets/scripts/fetch_expansion_sample.py",
        "selection_log": sc.rel(SELECTION_LOG),
        "selection_log_sha256": sc.sha256_file(SELECTION_LOG),
        "request_ledger": sc.rel(led.LEDGER),
        "counters": counters,
        "retrieval_window_basis": {
            "rule": ("min and max retrieved_at_utc over the request-ledger rows of the two candidate-pool list "
                     "pages and of the committed records; each row is checked against the cached meta on "
                     "retrieved_at_utc, raw sha256, raw bytes and request URL before any write"),
            "list_page_ledger_seqs": list_seqs,
            "committed_record_ledger_seqs": record_seqs,
        },
        "records": per_record,
    }
    # All checks have passed; only now are the two files written.
    _write_pair(target_out, data, target_prov, sc.canonical_json_bytes(prov))
    print(json.dumps({"file": sc.rel(CROSSREF_OUT), "bytes": len(data),
                      "sha256": sc.sha256_bytes(data), "counters": counters}, indent=2, sort_keys=True))
    return 0


REASON_CLASSES = (
    ("no distinct original DOI", "no distinct original DOI"),
    ("DOI already selected", "DOI already selected"),
    ("original not retrieved", "original not retrieved"),
    ("notice not retrieved", "notice not retrieved"),
    ("venue differs", "venue differs or empty"),
    ("title similarity", "title similarity below threshold"),
)


def _reason_class(reason: str) -> str:
    """Fixed reason classes, so counters do not depend on numeric values in the text."""
    for prefix, label in REASON_CLASSES:
        if reason.startswith(prefix):
            return label
    return "other"


def _count_reasons(decisions: List[dict]) -> Dict[str, int]:
    out: Dict[str, int] = {}
    for d in decisions:
        if not d["accepted"]:
            key = _reason_class(d["reason"])
            out[key] = out.get(key, 0) + 1
    return out


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("stratum-b")
    cm = sub.add_parser("commit")
    cm.add_argument("--out-dir", type=Path, default=None,
                    help="rehearsal only: write both output files here instead of the repository")
    sub.add_parser("summary")
    args = ap.parse_args(argv)
    try:
        if args.cmd == "stratum-b":
            s = stratum_b()
            print(json.dumps({k: s[k] for k in ("pairs_accepted", "pairs_target", "candidates_examined",
                                                 "pool_notices_with_update_to", "list_pages_requested")},
                             indent=2, sort_keys=True))
            return 0
        if args.cmd == "commit":
            if args.out_dir is not None:
                args.out_dir.mkdir(parents=True, exist_ok=True)
            return commit(args.out_dir)
        if args.cmd == "summary":
            s = json.loads(SELECTION_LOG.read_text(encoding="utf-8"))
            print(json.dumps({k: v for k, v in s.items() if k not in ("decisions", "accepted")},
                             indent=2, sort_keys=True))
            return 0
    except (led.BudgetStop, RunStop) as stop:
        print(f"STOP: {stop}", file=sys.stderr)
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
