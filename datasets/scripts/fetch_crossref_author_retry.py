#!/usr/bin/env python3
"""Phase 5 work order P5-WO-36: bounded Crossref author-name retry (strata A and C).

Authority (human-written): docs/agent-runs/phase-05/human-gate-crossref-author-retry.md, which
accepts the packet defaults D1 to D10. Scope (approved packet, read in full):
datasets/.cache/expansion/crossref-author-retry-scope.json. The limits below are copied from that
scope; `check_scope` refuses to run if the scope file disagrees with them. No limit is raised here.

Behaviour:
* Anonymous Crossref public pool only: GET https://api.crossref.org/works with query.author,
  rows=25 and cursor (* first, then message.next-cursor). No mailto, no key, no account, no other
  host. User-Agent is sc.user_agent(). Sequential, one request at a time, 1.0 s pause between requests.
* No retry of any kind. Redirects are not followed. Any stop condition of the scope (S1 to S12) ends
  the run at once; the ledger row of the request is appended before the stop is evaluated.
* Every request is appended to datasets/.cache/expansion/request-ledger.jsonl (append only, seq
  continues from 49). Before each request: ledger_total + 100000 must be <= 10000000.
* Body read cap 100000 bytes. A longer body is stop S7; its bytes are counted, it is not stored.
* Candidate pairs reuse the heuristic code of fetch_expansion_sample.py unchanged (PREFIX_RE,
  normalised_tokens, jaccard, TITLE_JACCARD_MIN, MIN_TITLE_TOKENS). They are candidate-selection
  output only, not NON_MATCH labels.
* Committed files are written only when the run completes without a stop condition. Cap reach
  (S8) is a normal end of paging, not a stop.

Commands:
  selftest   offline checks of the filters and the pair rule (no network)
  run        the bounded run (network; ledgered); commits only on a complete run
  --dry-run  offline plan: prints scope, limits and first-page URLs; sends no request, writes no file
"""

from __future__ import annotations

import datetime
import hashlib
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import sc_common as sc  # noqa: E402
import expansion_ledger as led  # noqa: E402
import fetch_expansion_sample as fes  # noqa: E402  (heuristic code, used unchanged)

RULE_VERSION = "phase5-expansion-A-C-crossref-author-retry/1"
WORKS_URL = "https://api.crossref.org/works"
ROWS = 25
PAGES_MAX = 4
PER_REQUEST_CAP = 100_000
DOWNLOAD_CAP = 10_000_000
PAUSE_SECONDS = 1.0
REQUEST_TIMEOUT = 60
REQUESTS_MAX = 44
PRELOAD_LEDGER_ROWS = 48
PRELOAD_LEDGER_TOTAL = 260_590
RETRIEVED_CAP = {"A": 200, "C": 150}
RETRIEVED_CAP_COMBINED = 300
KEPT_CAP = {"A": 150, "C": 100}
COMMIT_MAX_WORKS = 99
CROSSREF_MAX_TOTAL = 900_000
CROSSREF_COMMITTED_BEFORE = 365_501
CROSSREF_HEADROOM = CROSSREF_MAX_TOTAL - CROSSREF_COMMITTED_BEFORE  # 534499
TERMS = {
    "A": ["王", "李", "张", "刘", "陈", "김", "이"],
    "C": ["Wang", "Li", "Zhang", "Liu"],
}
HAN_RANGES = [
    (0x3040, 0x30FF), (0x31F0, 0x31FF), (0x3400, 0x4DBF), (0x4E00, 0x9FFF),
    (0xF900, 0xFAFF), (0xAC00, 0xD7AF), (0x1100, 0x11FF),
]
EXP = led.EXP_DIR
SCOPE_PATH = EXP / "crossref-author-retry-scope.json"
RUN_STATE = EXP / "crossref-author-retry-run-P5-WO-36.json"
OUT_DIR = sc.SAMPLES_DIR / "expansion"
OUT_JSONL = OUT_DIR / "crossref-works-author-retry.jsonl"
OUT_PROV = OUT_DIR / "crossref-works-author-retry.provenance.json"
APPROVAL_RECORD = "docs/agent-runs/phase-05/human-gate-crossref-author-retry.md"
OPENER = urllib.request.build_opener(type("_NoRedirect", (urllib.request.HTTPRedirectHandler,), {
    "redirect_request": lambda self, req, fp, code, msg, headers, newurl: None,
}))


class Stop(RuntimeError):
    def __init__(self, sid: str, message: str) -> None:
        super().__init__(f"{sid}: {message}")
        self.sid = sid
        self.message = message


def utc() -> str:
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


# ---------------------------------------------------------------- filters (stratum rules)

def is_han_kana_hangul(text: Any) -> bool:
    if not isinstance(text, str):
        return False
    return any(lo <= ord(ch) <= hi for ch in text for lo, hi in HAN_RANGES)


def person_authors(msg: Dict[str, Any]) -> List[Dict[str, Any]]:
    """A person author carries a given or family field. Name-only (organisation) entries are excluded."""
    out = []
    for author in msg.get("author") or []:
        if isinstance(author, dict) and (author.get("given") or author.get("family")):
            out.append(author)
    return out


def passes_stratum_a(msg: Dict[str, Any]) -> bool:
    return any(
        is_han_kana_hangul(a.get(field))
        for a in person_authors(msg)
        for field in ("given", "family", "name")
    )


def passes_stratum_c(msg: Dict[str, Any], term: str) -> bool:
    return any(
        isinstance(a.get("family"), str) and a["family"].lower() == term.lower()
        for a in person_authors(msg)
    )


def passes(stratum: str, term: str, msg: Dict[str, Any]) -> bool:
    return passes_stratum_a(msg) if stratum == "A" else passes_stratum_c(msg, term)


# ---------------------------------------------------------------- request and ledger

def build_url(term: str, cursor: str) -> str:
    return (f"{WORKS_URL}?query.author={urllib.parse.quote(term, safe='')}&rows={ROWS}"
            f"&cursor={urllib.parse.quote(cursor, safe='*')}")


def http_get(url: str, max_bytes: int = PER_REQUEST_CAP + 1) -> Tuple[Optional[int], Dict[str, str], bytes, Optional[str]]:
    """One GET, no retry, no redirect, body read capped at max_bytes (PER_REQUEST_CAP + 1 at the only call site)."""
    req = urllib.request.Request(url, headers={
        "User-Agent": sc.user_agent(),
        "Accept": "application/json",
        "Accept-Encoding": "identity",
    })
    try:
        with OPENER.open(req, timeout=REQUEST_TIMEOUT) as resp:
            body = resp.read(max_bytes)
            return resp.status, {k.lower(): v for k, v in resp.headers.items()}, body, None
    except urllib.error.HTTPError as err:
        try:
            body = err.read(max_bytes)
        except Exception:  # noqa: BLE001 - recorded as an empty body
            body = b""
        hdrs = {k.lower(): v for k, v in err.headers.items()} if err.headers else {}
        return err.code, hdrs, body, str(err.reason)
    except (urllib.error.URLError, TimeoutError, ConnectionError) as err:
        return None, {}, b"", type(err).__name__


def body_retry_after(body: bytes, truncated: bool) -> Any:
    if truncated or not body:
        return None
    try:
        obj = json.loads(body.decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        return None
    if isinstance(obj, dict) and "retryAfter" in obj:
        return obj["retryAfter"]
    return None


def parse_interval_seconds(text: Optional[str]) -> Optional[float]:
    if text is None:
        return None
    m = re.fullmatch(r"\s*(\d+(?:\.\d+)?)\s*(?:s|sec|secs|seconds)?\s*", text, re.IGNORECASE)
    return float(m.group(1)) if m else None


def check_rate_headers(hdrs: Dict[str, str]) -> None:
    conc = hdrs.get("x-concurrency-limit")
    if conc is not None:
        try:
            value = float(conc.strip())
        except ValueError:
            raise Stop("S10", f"unparseable x-concurrency-limit {conc!r}")
        if value < 1:
            raise Stop("S10", f"x-concurrency-limit {conc!r} is below 1")
    lim = hdrs.get("x-rate-limit-limit")
    if lim is not None:
        interval = parse_interval_seconds(hdrs.get("x-rate-limit-interval"))
        try:
            limit = float(lim.strip())
        except ValueError:
            raise Stop("S10", f"unparseable x-rate-limit-limit {lim!r}")
        if interval is None or interval <= 0:
            raise Stop("S10", f"x-rate-limit-limit {lim!r} with unusable interval "
                              f"{hdrs.get('x-rate-limit-interval')!r}")
        if limit / interval < 1.0:
            raise Stop("S10", f"rate limit {lim!r} per {hdrs.get('x-rate-limit-interval')!r} is below "
                              "one request per second")


class Run:
    def __init__(self) -> None:
        self.requests = 0
        self.last_monotonic: Optional[float] = None
        self.request_rows: List[Dict[str, Any]] = []
        self.pages: List[Dict[str, Any]] = []
        self.retrieved: Dict[str, set] = {"A": set(), "C": set()}
        self.retrieved_all: set = set()
        self.kept: List[Dict[str, Any]] = []
        self.kept_keys: set = set()
        self.kept_count = {"A": 0, "C": 0}
        self.rejected_by_filter = {"A": 0, "C": 0}
        self.skipped_no_doi = 0
        self.caps: List[str] = []
        self.stratum_done = {"A": False, "C": False}


def fetch(run: Run, stratum: str, term: str, page: int, url: str, probe: bool) -> Tuple[Dict[str, Any], bytes, Dict[str, str]]:
    if run.requests >= REQUESTS_MAX:
        raise Stop("S9", f"request count would exceed {REQUESTS_MAX}")
    total = led.ledger_total()
    if total + PER_REQUEST_CAP > DOWNLOAD_CAP:
        raise Stop("S6", f"ledger_total {total} + {PER_REQUEST_CAP} > {DOWNLOAD_CAP}; not sent")
    if run.last_monotonic is not None:
        time.sleep(max(0.0, PAUSE_SECONDS - (time.monotonic() - run.last_monotonic)))
    seq = len(led.ledger_rows()) + 1
    ts = utc()
    run.requests += 1
    status, hdrs, body, err = http_get(url, max_bytes=PER_REQUEST_CAP + 1)
    run.last_monotonic = time.monotonic()
    truncated = len(body) > PER_REQUEST_CAP
    nbytes = len(body)
    digest = hashlib.sha256(body).hexdigest() if nbytes and not truncated else None
    raw_path = None
    if digest:
        led.RAW_DIR.mkdir(parents=True, exist_ok=True)
        tag = "" if status == 200 else f"http{status}-"
        raw = led.RAW_DIR / f"{seq:04d}-{tag}{digest[:16]}.bin"
        raw.write_bytes(body)
        raw_path = raw.relative_to(sc.REPO_ROOT).as_posix()
    row = {
        "seq": seq,
        "retrieved_at_utc": ts,
        "label": f"P5-WO-36 crossref author retry stratum {stratum} term {term} page {page}"
                 + (" (probe)" if probe else ""),
        "stratum": stratum,
        "term": term,
        "page_index": page,
        "url": url,
        "status": status,
        "error": err,
        "bytes": nbytes,
        "sha256": digest,
        "raw_path": raw_path,
        "truncated_at_budget": truncated,
        "content_type": hdrs.get("content-type"),
        "retry_after_header": hdrs.get("retry-after"),
        "retry_after_body": body_retry_after(body, truncated),
        "x_rate_limit_limit": hdrs.get("x-rate-limit-limit"),
        "x_rate_limit_interval": hdrs.get("x-rate-limit-interval"),
        "x_concurrency_limit": hdrs.get("x-concurrency-limit"),
        "ledger_total_after": total + nbytes,
        "attempt": "P5-WO-36 bounded retry; no retry on any status",
        "probe": probe,
    }
    led.append(row)  # the request is on the ledger before any stop is evaluated
    run.request_rows.append(row)
    if status == 429:
        raise Stop("S1", f"HTTP 429 at seq {seq}; Retry-After header {row['retry_after_header']!r}; "
                         f"retryAfter body {row['retry_after_body']!r}")
    if status == 403:
        raise Stop("S2", f"HTTP 403 at seq {seq}")
    if truncated:
        raise Stop("S7", f"body longer than {PER_REQUEST_CAP} bytes at seq {seq} (bytes read {nbytes})")
    if status != 200:
        if probe:
            raise Stop("S11", f"probe HTTP {status} ({err}) at seq {seq}")
        raise Stop("S4", f"HTTP {status} ({err}) at seq {seq}")
    return row, body, hdrs


def parse_page(row: Dict[str, Any], body: bytes, hdrs: Dict[str, str], probe: bool) -> Dict[str, Any]:
    check_rate_headers(hdrs)
    try:
        obj = json.loads(body.decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        if probe:
            raise Stop("S11", f"probe body is not JSON at seq {row['seq']}")
        raise Stop("S3", f"non-JSON body where JSON is expected at seq {row['seq']}")
    msg = obj.get("message") if isinstance(obj, dict) else None
    items = msg.get("items") if isinstance(msg, dict) else None
    if not isinstance(items, list):
        if probe:
            raise Stop("S11", f"probe JSON without message.items at seq {row['seq']}")
        raise Stop("S3", f"JSON without message.items at seq {row['seq']}")
    return msg


def process_page(run: Run, stratum: str, term: str, row: Dict[str, Any], msg: Dict[str, Any]) -> Optional[str]:
    """Apply the distinct-work caps and the stratum filter in stream order. Returns a cap label if a cap
    was reached on this page (items after it on the same page are not counted)."""
    cap_hit: Optional[str] = None
    for item in msg["items"]:
        if not isinstance(item, dict):
            continue
        doi = item.get("DOI") or ""
        if not doi:
            run.skipped_no_doi += 1
            continue
        key = doi.lower()
        if key not in run.retrieved_all and len(run.retrieved_all) >= RETRIEVED_CAP_COMBINED:
            cap_hit = "combined-300"
            break
        if key not in run.retrieved[stratum] and len(run.retrieved[stratum]) >= RETRIEVED_CAP[stratum]:
            cap_hit = f"retrieved-{stratum}"
            break
        run.retrieved_all.add(key)
        run.retrieved[stratum].add(key)
        if key in run.kept_keys:
            continue
        if not passes(stratum, term, item):
            run.rejected_by_filter[stratum] += 1
            continue
        run.kept.append({
            "doi": doi, "key": key, "stratum": stratum, "term": term,
            "page_index": row["page_index"], "source_request_seq": row["seq"],
            "request_url": row["url"], "retrieved_at_utc": row["retrieved_at_utc"],
            "raw_response_bytes": row["bytes"], "raw_response_sha256": row["sha256"],
            "message": item,
        })
        run.kept_keys.add(key)
        run.kept_count[stratum] += 1
        if run.kept_count[stratum] >= KEPT_CAP[stratum]:
            cap_hit = f"kept-{stratum}"
            break
    return cap_hit


def run_all(run: Run) -> None:
    for stratum in ("A", "C"):
        for term_index, term in enumerate(TERMS[stratum]):
            if run.stratum_done[stratum]:
                break
            cursor = "*"
            for page in range(1, PAGES_MAX + 1):
                probe = stratum == "A" and term_index == 0 and page == 1
                url = build_url(term, cursor)
                row, body, hdrs = fetch(run, stratum, term, page, url, probe)
                msg = parse_page(row, body, hdrs, probe)
                cap_hit = process_page(run, stratum, term, row, msg)
                run.pages.append({"seq": row["seq"], "stratum": stratum, "term": term,
                                  "page_index": page, "items": len(msg["items"])})
                if cap_hit:
                    run.caps.append(cap_hit)
                    if cap_hit == "combined-300":
                        return  # S8 for the whole run: normal end of paging
                    run.stratum_done[stratum] = True
                    break
                nxt = msg.get("next-cursor") or ""
                if not msg["items"] or not nxt:
                    break
                cursor = nxt


# ---------------------------------------------------------------- pairs and commit

def candidate_pairs(kept: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    out = []
    for i in range(len(kept)):
        for j in range(i + 1, len(kept)):
            a, b = kept[i], kept[j]
            if a["key"] == b["key"]:
                continue
            ma, mb = a["message"], b["message"]
            va, vb = fes.first(ma.get("container-title")), fes.first(mb.get("container-title"))
            if not va or va.lower() != vb.lower():
                continue
            ta = fes.normalised_tokens(fes.first(ma.get("title")))
            tb = fes.normalised_tokens(fes.first(mb.get("title")))
            if min(len(ta), len(tb)) < fes.MIN_TITLE_TOKENS:
                continue
            sim = round(fes.jaccard(ta, tb), 4)
            if sim < fes.TITLE_JACCARD_MIN:
                continue
            out.append({
                "doi_a": a["doi"], "doi_b": b["doi"],
                "stratum_a": a["stratum"], "stratum_b": b["stratum"],
                "venue": va, "title_jaccard": sim,
                "min_title_tokens": min(len(ta), len(tb)),
            })
    return out


def stratum_pair_label(p: Dict[str, Any]) -> str:
    return {"AA": "A", "CC": "C", "AC": "A-C"}["".join(sorted([p["stratum_a"], p["stratum_b"]]))]


def select_commit(kept: List[Dict[str, Any]]) -> List[Tuple[Dict[str, Any], bytes]]:
    committed: List[Tuple[Dict[str, Any], bytes]] = []
    total = 0
    for work in kept:
        if len(committed) >= COMMIT_MAX_WORKS:
            break
        msg = dict(work["message"])
        msg.pop("abstract", None)
        line = sc.jsonl_bytes([msg])
        if total + len(line) > CROSSREF_HEADROOM:
            break  # headroom stop: do not skip ahead to smaller records
        total += len(line)
        committed.append((dict(work, committed_message=msg), line))
    return committed


def summarise(run: Run, stop: Optional[Stop]) -> Dict[str, Any]:
    return {
        "work_order": "P5-WO-36",
        "rule_version": RULE_VERSION,
        "approval_record": APPROVAL_RECORD,
        "scope_sha256": sc.sha256_file(SCOPE_PATH),
        "completed": stop is None,
        "stop": None if stop is None else {"id": stop.sid, "message": stop.message},
        "requests_made": run.requests,
        "ledger_total_after": led.ledger_total(),
        "requests": [
            {k: r.get(k) for k in ("seq", "stratum", "term", "page_index", "url", "status", "bytes",
                                   "sha256", "retrieved_at_utc", "content_type", "retry_after_header",
                                   "retry_after_body", "x_rate_limit_limit", "x_rate_limit_interval",
                                   "x_concurrency_limit", "error", "truncated_at_budget", "ledger_total_after")}
            for r in run.request_rows
        ],
        "retrieved_distinct": {"A": len(run.retrieved["A"]), "C": len(run.retrieved["C"]),
                               "combined": len(run.retrieved_all)},
        "kept": dict(run.kept_count),
        "rejected_by_filter": dict(run.rejected_by_filter),
        "skipped_no_doi": run.skipped_no_doi,
        "caps_reached": run.caps,
        "pages": run.pages,
    }


def check_scope() -> None:
    scope = json.loads(SCOPE_PATH.read_text(encoding="utf-8"))
    budget, works, strata, cm = scope["budget"], scope["works_cap"], scope["strata"], scope["committed_limits"]
    checks = {
        "download_cap": budget["download_cap_bytes"] == DOWNLOAD_CAP,
        "per_response_cap": budget["per_response_byte_cap"] == PER_REQUEST_CAP,
        "requests_max": budget["planned_requests_max"] == REQUESTS_MAX,
        "ledger_total_before": budget["ledger_total_bytes_before_retry"] == PRELOAD_LEDGER_TOTAL,
        "last_seq_before": budget["last_seq_before_retry"] == PRELOAD_LEDGER_ROWS,
        "retrieved_A": works["retrieval_cap_distinct_works_A"] == RETRIEVED_CAP["A"],
        "retrieved_C": works["retrieval_cap_distinct_works_C"] == RETRIEVED_CAP["C"],
        "retrieved_combined": works["retrieval_cap_distinct_works_combined"] == RETRIEVED_CAP_COMBINED,
        "kept_A": strata["A"]["kept_cap_works"] == KEPT_CAP["A"],
        "kept_C": strata["C"]["kept_cap_works"] == KEPT_CAP["C"],
        "terms_A": [t["term"] for t in strata["A"]["query_terms_in_order"]] == TERMS["A"],
        "terms_C": strata["C"]["query_terms_in_order"] == TERMS["C"],
        "headroom": cm["crossref_headroom_bytes"] == CROSSREF_HEADROOM,
        "committed_before": cm["crossref_committed_before"] == CROSSREF_COMMITTED_BEFORE,
        "pages_A": strata["A"]["pages_per_term_max"] == PAGES_MAX,
        "pages_C": strata["C"]["pages_per_term_max"] == PAGES_MAX,
    }
    bad = [k for k, ok in checks.items() if not ok]
    if bad:
        raise SystemExit(f"scope file disagrees with script constants: {bad}")


def cmd_run() -> int:
    check_scope()
    rows = led.ledger_rows()
    total = led.ledger_total()
    if len(rows) != PRELOAD_LEDGER_ROWS or total != PRELOAD_LEDGER_TOTAL:
        print(f"preflight refused: ledger rows={len(rows)} total={total}", file=sys.stderr)
        return 2
    run = Run()
    try:
        run_all(run)
    except Stop as stop:
        state = summarise(run, stop)
        sc.write_bytes_if_changed(RUN_STATE, sc.canonical_json_bytes(state))
        print(f"STOP {stop.sid}: {stop.message}", file=sys.stderr)
        print(json.dumps({"completed": False, "stop": state["stop"], "requests_made": run.requests,
                          "ledger_total_after": state["ledger_total_after"]}, indent=2, sort_keys=True))
        return 3
    pairs = candidate_pairs(run.kept)
    committed = select_commit(run.kept)
    data = b"".join(line for _, line in committed)
    if len(data) > CROSSREF_HEADROOM or len(data) > MAX_FILE_BYTES:
        sc.fail("committed bytes exceed headroom or file cap")
    committed_keys = {w["key"] for w, _ in committed}
    for p in pairs:
        p["both_committed"] = p["doi_a"].lower() in committed_keys and p["doi_b"].lower() in committed_keys
        p["stratum_pair"] = stratum_pair_label(p)
    sc.write_bytes_if_changed(OUT_JSONL, data)
    counters = {
        "requests_made": run.requests,
        "ledger_total_after": led.ledger_total(),
        "retrieved_A": len(run.retrieved["A"]),
        "retrieved_C": len(run.retrieved["C"]),
        "retrieved_combined": len(run.retrieved_all),
        "kept_A": run.kept_count["A"],
        "kept_C": run.kept_count["C"],
        "kept_total": len(run.kept),
        "rejected_by_filter": dict(run.rejected_by_filter),
        "skipped_no_doi": run.skipped_no_doi,
        "committed_works": len(committed),
        "committed_bytes": len(data),
        "candidate_pairs_total": len(pairs),
        "candidate_pairs_by_stratum": {k: sum(1 for p in pairs if p["stratum_pair"] == k) for k in ("A", "C", "A-C")},
        "candidate_pairs_both_committed": sum(1 for p in pairs if p["both_committed"]),
        "caps_reached": run.caps,
    }
    records = []
    for work, line in committed:
        records.append({
            "record_id": f"doi:{work['key']}",
            "selection_stratum": work["stratum"],
            "term": work["term"],
            "page_index": work["page_index"],
            "source_request_seq": work["source_request_seq"],
            "retrieved_at_utc": work["retrieved_at_utc"],
            "request_url": work["request_url"],
            "raw_response_bytes": work["raw_response_bytes"],
            "raw_response_sha256": work["raw_response_sha256"],
            "committed_record_sha256": sc.sha256_bytes(line),
            "rule_version": RULE_VERSION,
        })
    prov = {
        "source_dataset": "crossref",
        "source_version": "Crossref REST API works list (api.crossref.org/works, query.author); public anonymous "
                          "pool; live data as retrieved; no contact-address parameter; User-Agent per sc_common.user_agent()",
        "retrieval_date": sorted({r["retrieved_at_utc"][:10] for r in run.request_rows})[-1],
        "input_path": "https://api.crossref.org/works?query.author=<term>&rows=25&cursor=<cursor>; "
                      "stratum A terms 王 李 张 刘 陈 김 이 then stratum C terms Wang Li Zhang Liu",
        "approval_record": APPROVAL_RECORD,
        "scope": sc.rel(SCOPE_PATH),
        "scope_sha256": sc.sha256_file(SCOPE_PATH),
        "rule_version": RULE_VERSION,
        "script": "datasets/scripts/fetch_crossref_author_retry.py",
        "selection_rule": (
            "Stratum A: a person author (given or family present) has a given, family or name field with a "
            "character in U+3040-30FF, U+31F0-31FF, U+3400-4DBF, U+4E00-9FFF, U+F900-FAFF, U+AC00-D7AF or "
            "U+1100-11FF. Stratum C: a person author's family equals the query surname (case-insensitive). "
            "Stream order (A terms, then C terms; page order; item order); the first occurrence of a DOI is kept. "
            "The first 99 kept works in stream order are committed, stopping at the 534499-byte headroom."
        ),
        "candidate_pair_rule": {
            "status": "candidate-selection heuristic only; NOT a NON_MATCH label; zero human-reviewed",
            "scope": "all kept works of strata A and C of this retry (pairs among kept works, not only committed works)",
            "conditions": [
                "DOIs differ (lower-cased comparison)",
                "both works have a non-empty container-title; the first element is the venue",
                "venue_a.lower() == venue_b.lower()",
                "min(len(tokens_a), len(tokens_b)) >= 3",
                "Jaccard(tokens_a, tokens_b) >= 0.5, on the value rounded to 4 decimals",
            ],
            "title_prefix_regex": fes.PREFIX_RE.pattern,
            "title_prefix_flags": "IGNORECASE; applied once (count=1) to the first title element",
            "tokens": "set(re.findall(r'[a-z0-9]+', stripped_title.lower()))",
            "code_reference": "datasets/scripts/fetch_expansion_sample.py: PREFIX_RE, normalised_tokens, jaccard, "
                              "TITLE_JACCARD_MIN=0.5, MIN_TITLE_TOKENS=3 (imported unchanged)",
            "seed": None,
            "randomness": "none; selection is deterministic (stream order)",
        },
        "redactions": ["abstract"],
        "output_paths": [sc.rel(OUT_JSONL)],
        "output_sha256": {sc.rel(OUT_JSONL): sc.sha256_bytes(data)},
        "output_bytes": {sc.rel(OUT_JSONL): len(data)},
        "request_ledger": sc.rel(led.LEDGER),
        "run_state": sc.rel(RUN_STATE),
        "counters": counters,
        "candidate_pairs": pairs,
        "records": records,
    }
    sc.write_provenance(OUT_PROV, prov)
    state = summarise(run, None)
    state["counters"] = counters
    sc.write_bytes_if_changed(RUN_STATE, sc.canonical_json_bytes(state))
    print(json.dumps({"completed": True, "counters": counters,
                      "committed_file": sc.rel(OUT_JSONL), "committed_sha256": sc.sha256_bytes(data)},
                     indent=2, sort_keys=True))
    return 0


MAX_FILE_BYTES = 1_000_000


# ---------------------------------------------------------------- offline self-test

def cmd_selftest() -> int:
    failures = []

    def check(name: str, cond: bool) -> None:
        if not cond:
            failures.append(name)
        print(f"{'PASS' if cond else 'FAIL'} {name}")

    check("han: 王 matches", is_han_kana_hangul("王"))
    check("han: kana ア matches", is_han_kana_hangul("ア"))
    check("han: hangul 김 matches", is_han_kana_hangul("김"))
    check("han: Latin does not match", not is_han_kana_hangul("Wang"))
    check("han: non-string does not match", not is_han_kana_hangul(None))
    check("A: given CJK person author passes",
          passes_stratum_a({"author": [{"given": "Wei", "family": "王"}]}))
    check("A: name-only organisation does not count as person",
          not passes_stratum_a({"author": [{"name": "王大学研究所"}]}))
    check("A: Latin-only authors fail", not passes_stratum_a({"author": [{"given": "Wei", "family": "Wang"}]}))
    check("C: family equal case-insensitively passes", passes_stratum_c({"author": [{"family": "li"}]}, "Li"))
    check("C: family Lin does not pass term Li", not passes_stratum_c({"author": [{"family": "Lin"}]}, "Li"))
    check("C: name-only does not pass", not passes_stratum_c({"author": [{"name": "Li"}]}, "Li"))
    base = {"DOI": "10.1/a", "container-title": ["J Test"], "title": ["Erratum: A study of graph kernels in practice"]}
    other = {"DOI": "10.1/b", "container-title": ["J Test"], "title": ["A study of graph kernels in practice"]}
    other_venue = {"DOI": "10.1/c", "container-title": ["J Other"], "title": ["A study of graph kernels in practice"]}
    cjk_only = {"DOI": "10.1/d", "container-title": ["J Test"], "title": ["王李张刘"]}
    kept = [
        {"doi": base["DOI"], "key": "10.1/a", "stratum": "A", "message": base},
        {"doi": other["DOI"], "key": "10.1/b", "stratum": "C", "message": other},
        {"doi": other_venue["DOI"], "key": "10.1/c", "stratum": "C", "message": other_venue},
        {"doi": cjk_only["DOI"], "key": "10.1/d", "stratum": "A", "message": cjk_only},
    ]
    pairs = candidate_pairs(kept)
    check("pair: erratum prefix removed, same venue, Jaccard 1.0", len(pairs) == 1 and pairs[0]["title_jaccard"] == 1.0)
    check("pair: venue must match exactly after lower-casing", all(p["doi_b"] != "10.1/c" for p in pairs))
    check("pair: CJK-only title has zero tokens and forms no pair", all("10.1/d" not in (p["doi_a"], p["doi_b"]) for p in pairs))
    check("pair: stratum label A-C", stratum_pair_label(pairs[0]) == "A-C")
    check("pair: stratum label A-A", stratum_pair_label({"stratum_a": "A", "stratum_b": "A"}) == "A")
    check("url: cursor star is literal", "cursor=*" in build_url("王", "*"))
    check("url: term percent-encoded", "query.author=%E7%8E%8B&" in build_url("王", "*"))
    check("rate: concurrency 0 stops", _raises_stop(lambda: check_rate_headers({"x-concurrency-limit": "0"}), "S10"))
    check("rate: 5 per 1s passes", _no_stop(lambda: check_rate_headers({"x-rate-limit-limit": "5",
                                                                        "x-rate-limit-interval": "1s"})))
    check("rate: 1 per 2s stops", _raises_stop(lambda: check_rate_headers({"x-rate-limit-limit": "1",
                                                                           "x-rate-limit-interval": "2s"}), "S10"))
    print("SELFTEST " + ("PASS" if not failures else f"FAIL {failures}"))
    return 0 if not failures else 1


def _raises_stop(fn, sid: str) -> bool:
    try:
        fn()
    except Stop as s:
        return s.sid == sid
    return False


def _no_stop(fn) -> bool:
    try:
        fn()
    except Stop:
        return False
    return True


def cmd_dry_run() -> int:
    """Offline plan. Sends no request and writes no file: it reads the scope file and the local ledger only.
    Pages 2 to PAGES_MAX use message.next-cursor from the previous response, which cannot be known offline,
    so only the first-page URL (cursor=*) of each term is listed."""
    check_scope()
    rows = led.ledger_rows()
    total = led.ledger_total()
    terms = [(s, t) for s in ("A", "C") for t in TERMS[s]]
    plan = {
        "dry_run": True,
        "network_requests_sent": 0,
        "files_written": 0,
        "work_order": "P5-WO-36",
        "rule_version": RULE_VERSION,
        "approval_record": APPROVAL_RECORD,
        "scope": sc.rel(SCOPE_PATH),
        "scope_sha256": sc.sha256_file(SCOPE_PATH),
        "limits": {
            "rows": ROWS,
            "pages_max_per_term": PAGES_MAX,
            "requests_max": REQUESTS_MAX,
            "per_response_byte_cap": PER_REQUEST_CAP,
            "download_cap_bytes": DOWNLOAD_CAP,
            "pause_seconds": PAUSE_SECONDS,
            "retrieved_cap": dict(RETRIEVED_CAP),
            "retrieved_cap_combined": RETRIEVED_CAP_COMBINED,
            "kept_cap": dict(KEPT_CAP),
            "commit_max_works": COMMIT_MAX_WORKS,
            "crossref_headroom_bytes": CROSSREF_HEADROOM,
        },
        "ledger_read_only": {
            "rows": len(rows),
            "total_bytes": total,
            "run_preflight_expects": {"rows": PRELOAD_LEDGER_ROWS, "total_bytes": PRELOAD_LEDGER_TOTAL},
            "run_preflight_would_pass": len(rows) == PRELOAD_LEDGER_ROWS and total == PRELOAD_LEDGER_TOTAL,
        },
        "planned_first_page_urls": [{"stratum": s, "term": t, "page_index": 1, "url": build_url(t, "*")}
                                    for s, t in terms],
    }
    print(json.dumps(plan, indent=2, sort_keys=True, ensure_ascii=False))
    return 0


def main(argv: Optional[List[str]] = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    if args == ["run"]:
        return cmd_run()
    if args == ["selftest"]:
        return cmd_selftest()
    if args == ["--dry-run"]:
        return cmd_dry_run()
    print("usage: fetch_crossref_author_retry.py {selftest|run|--dry-run}", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
