"""Shared helpers for the ScholarChain dataset scripts (stdlib only, Python 3.9+).

Every fetcher in datasets/scripts is built on these rules:

* Every network read has an explicit byte cap. A response larger than its cap is an error,
  never silently truncated (a Range request is the one deliberate exception and is checked).
* Fetches are anonymous. No credential of any kind is read or sent. An optional contact
  address may be supplied through the environment variable SCHOLARCHAIN_CONTACT_EMAIL. It is
  sent ONLY to api.crossref.org (as the documented `mailto` query parameter, added inside
  http_get by with_polite_mailto), never to any other host, never in the User-Agent, and it is
  redacted from every error message and log line. It is never written to a file.
* Output files are written atomically and only when their bytes change, so a rerun with
  unchanged inputs leaves every file (and its mtime) untouched.
* Every output has a sibling `.provenance.json` (source dataset and version, input path,
  rule version, output path, sha256, counters).

Run scripts with `python3 -I` (isolated mode) so downloaded content can never shadow a module.
"""

from __future__ import annotations

import datetime
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Tuple

LIB_DIR = Path(__file__).resolve().parent
DATASETS_DIR = LIB_DIR.parent.parent
REPO_ROOT = DATASETS_DIR.parent
SAMPLES_DIR = DATASETS_DIR / "samples"
SCHEMAS_DIR = DATASETS_DIR / "schemas"
CACHE_DIR = DATASETS_DIR / ".cache"

# Hard ceiling for any single HTTP response body read by these scripts.
ABSOLUTE_MAX_RESPONSE_BYTES = 64 * 1024 * 1024
DEFAULT_TIMEOUT_SECONDS = 60
CONTACT_ENV = "SCHOLARCHAIN_CONTACT_EMAIL"
CROSSREF_HOST = "api.crossref.org"


class DatasetScriptError(RuntimeError):
    """Raised for any violated bound, mismatch or unexpected response."""


def rel(path: Path) -> str:
    """Repo-relative POSIX path for provenance records."""
    try:
        return path.resolve().relative_to(REPO_ROOT).as_posix()
    except ValueError:
        return str(path)


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for block in iter(lambda: fh.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def today_local() -> str:
    return datetime.date.today().isoformat()


def utc_now() -> str:
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def user_agent() -> str:
    """Identical for every host. It never contains the contact address."""
    return "ScholarChain-dataset-sampler/1 (course project; anonymous bounded sampling)"


def contact_email() -> Optional[str]:
    """The optional contact address. Only with_polite_mailto and redact may call this."""
    value = os.environ.get(CONTACT_ENV, "").strip()
    return value or None


def with_polite_mailto(url: str) -> str:
    """Append `mailto=<address>` to `url` only if its host is exactly CROSSREF_HOST and the
    environment variable is set. For every other host the URL is returned unchanged."""
    parts = urllib.parse.urlsplit(url)
    if parts.scheme != "https" or (parts.hostname or "").lower() != CROSSREF_HOST:
        return url
    address = contact_email()
    if not address:
        return url
    sep = "&" if parts.query else "?"
    return url + sep + urllib.parse.urlencode({"mailto": address})


_MAILTO_PARAM_RE = re.compile(r"(mailto=)[^&\s\"']*", re.IGNORECASE)


def redact(text: str) -> str:
    """Remove the contact address (raw, URL-encoded, or as a mailto parameter) from `text`."""
    out = _MAILTO_PARAM_RE.sub(r"\1<redacted>", str(text))
    address = contact_email()
    if address:
        for variant in {address, urllib.parse.quote(address, safe=""), urllib.parse.quote_plus(address)}:
            out = out.replace(variant, "<redacted>")
    return out


def _request(url: str, headers: Optional[Dict[str, str]]) -> urllib.request.Request:
    hdrs = {"User-Agent": user_agent(), "Accept-Encoding": "identity"}
    if headers:
        hdrs.update(headers)
    return urllib.request.Request(url, headers=hdrs)


def http_get(
    url: str,
    *,
    max_bytes: int,
    headers: Optional[Dict[str, str]] = None,
    timeout: int = DEFAULT_TIMEOUT_SECONDS,
    retries: int = 3,
    allow_404: bool = False,
) -> Tuple[int, Dict[str, str], bytes]:
    """GET `url` and return (status, lower-cased headers, body). The body is capped.

    Reads at most max_bytes + 1 bytes; if the server sends more, the call fails instead of
    truncating. Retries only on transient errors (HTTP 429/5xx and network errors).
    """
    if max_bytes <= 0 or max_bytes > ABSOLUTE_MAX_RESPONSE_BYTES:
        raise DatasetScriptError(
            f"max_bytes {max_bytes} outside 1..{ABSOLUTE_MAX_RESPONSE_BYTES}"
        )
    last_error: Optional[BaseException] = None
    for attempt in range(1, retries + 1):
        try:
            with urllib.request.urlopen(_request(with_polite_mailto(url), headers), timeout=timeout) as resp:
                body = resp.read(max_bytes + 1)
                if len(body) > max_bytes:
                    raise DatasetScriptError(
                        f"response from {url} exceeds the {max_bytes}-byte cap"
                    )
                hdrs = {k.lower(): v for k, v in resp.headers.items()}
                return resp.status, hdrs, body
        except urllib.error.HTTPError as err:
            if err.code == 404 and allow_404:
                return 404, {k.lower(): v for k, v in err.headers.items()}, b""
            last_error = err
            if err.code not in (429, 500, 502, 503, 504):
                break
        except (urllib.error.URLError, TimeoutError, ConnectionError) as err:
            last_error = err
        if attempt < retries:
            time.sleep(2.0 * attempt)
    raise DatasetScriptError(redact(f"GET {url} failed: {last_error}"))


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    """Return the 3xx answer itself instead of following it (used to capture a redirect)."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        return None


def _header_text(status: int, reason: str, items) -> str:
    lines = [f"STATUS: {status} {reason}".rstrip()]
    lines += [f"{name}: {value}" for name, value in items]
    return "\n".join(lines) + "\n"


def http_head(url: str, *, follow_redirects: bool = True, timeout: int = DEFAULT_TIMEOUT_SECONDS):
    """HEAD request. Returns (status, header_text). No body is ever read.

    With follow_redirects=False a 3xx answer is returned as-is, so its Location header can be
    captured. The header text lists the response headers in the order the server sent them."""
    req = urllib.request.Request(with_polite_mailto(url), method="HEAD",
                                 headers={"User-Agent": user_agent(), "Accept-Encoding": "identity"})
    opener = urllib.request.build_opener() if follow_redirects else urllib.request.build_opener(_NoRedirect)
    try:
        with opener.open(req, timeout=timeout) as resp:
            return resp.status, _header_text(resp.status, resp.reason, resp.headers.items())
    except urllib.error.HTTPError as err:
        return err.code, _header_text(err.code, str(err.reason), err.headers.items())
    except (urllib.error.URLError, TimeoutError, ConnectionError) as err:
        raise DatasetScriptError(redact(f"HEAD {url} failed: {err}"))


def http_range_probe(url: str, start: int, end: int, *, timeout: int = DEFAULT_TIMEOUT_SECONDS):
    """GET with a Range header, reading at most 16 body bytes. Returns (status, header_text).

    Used to capture the Content-Range answer (status 206 and the total size) of a ranged read
    without downloading the range."""
    if not (0 <= start <= end and end - start < 16):
        raise DatasetScriptError("http_range_probe reads at most 16 bytes")
    req = urllib.request.Request(
        with_polite_mailto(url),
        headers={"User-Agent": user_agent(), "Accept-Encoding": "identity",
                 "Range": f"bytes={start}-{end}"},
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            resp.read(16)
            return resp.status, _header_text(resp.status, resp.reason, resp.headers.items())
    except urllib.error.HTTPError as err:
        return err.code, _header_text(err.code, str(err.reason), err.headers.items())
    except (urllib.error.URLError, TimeoutError, ConnectionError) as err:
        raise DatasetScriptError(redact(f"GET {url} (Range) failed: {err}"))


def ledgered_request_with_headers(url: str, *, cap_bytes: int, timeout: int = DEFAULT_TIMEOUT_SECONDS):
    """One GET with NO retries and an explicit byte cap. Returns (status, lower-cased headers,
    body, error_text, truncated). Same contract as ledgered_request, plus the response headers
    (needed to record Retry-After). Reads at most cap_bytes bytes. Used only by expansion_ledger.py
    (through ledgered_request) and openalex_retry_attempt.py, which own the byte ledger and the
    stop rules (HTTP 429 and 403 stop the run)."""
    if cap_bytes <= 0 or cap_bytes > ABSOLUTE_MAX_RESPONSE_BYTES:
        raise DatasetScriptError(f"cap_bytes {cap_bytes} outside 1..{ABSOLUTE_MAX_RESPONSE_BYTES}")
    req = urllib.request.Request(
        url,
        headers={"User-Agent": user_agent(), "Accept": "application/json", "Accept-Encoding": "identity"},
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read(cap_bytes + 1)
            hdrs = {k.lower(): v for k, v in resp.headers.items()}
            return resp.status, hdrs, body[:cap_bytes], None, len(body) > cap_bytes
    except urllib.error.HTTPError as err:
        body = err.read(cap_bytes + 1)
        hdrs = {k.lower(): v for k, v in err.headers.items()} if err.headers else {}
        return err.code, hdrs, body[:cap_bytes], str(err.reason), len(body) > cap_bytes
    except (urllib.error.URLError, TimeoutError, ConnectionError) as err:
        return None, {}, b"", type(err).__name__, False


def ledgered_request(url: str, *, cap_bytes: int, timeout: int = DEFAULT_TIMEOUT_SECONDS):
    """One GET with NO retries and an explicit byte cap. Returns (status, body, error_text,
    truncated). Reads at most cap_bytes bytes: the body of a success, an error response or a
    cut-off response is returned as read, so the caller can count every byte it received.
    truncated is True when the server had more bytes than cap_bytes. Used only by
    expansion_ledger.py, which owns the byte ledger and the stop rules (HTTP 429 and 403 stop the run)."""
    status, _hdrs, body, err, truncated = ledgered_request_with_headers(url, cap_bytes=cap_bytes, timeout=timeout)
    return status, body, err, truncated


def write_bytes_if_changed(path: Path, data: bytes) -> bool:
    """Atomically write `data`; return True only if the file content changed."""
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and path.read_bytes() == data:
        return False
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_bytes(data)
    os.replace(tmp, path)
    return True


def canonical_json_bytes(obj: Any) -> bytes:
    return (json.dumps(obj, indent=2, sort_keys=True, ensure_ascii=False) + "\n").encode("utf-8")


def jsonl_bytes(records: Iterable[Dict[str, Any]]) -> bytes:
    """One compact JSON object per line, keys sorted, UTF-8, trailing newline."""
    lines = [
        json.dumps(r, sort_keys=True, ensure_ascii=False, separators=(",", ":")) for r in records
    ]
    return ("\n".join(lines) + "\n").encode("utf-8") if lines else b""


def load_provenance(path: Path) -> Optional[Dict[str, Any]]:
    if not path.exists():
        return None
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def outputs_match_provenance(prov_path: Path, outputs: List[Path]) -> bool:
    """True when the provenance file exists and every recorded output hash matches the file."""
    prov = load_provenance(prov_path)
    if not prov:
        return False
    recorded = prov.get("output_sha256", {})
    for out in outputs:
        if not out.exists() or recorded.get(rel(out)) != sha256_file(out):
            return False
    return True


def write_provenance(prov_path: Path, record: Dict[str, Any]) -> bool:
    """Write provenance, keeping the previous file byte-for-byte when only the retrieval
    timestamp would change (so a refresh that reproduces the same bytes is a no-op)."""
    existing = load_provenance(prov_path)
    if existing is not None:
        stable_old = {k: v for k, v in existing.items() if k != "retrieved_at_utc"}
        stable_new = {k: v for k, v in record.items() if k != "retrieved_at_utc"}
        if stable_old == stable_new:
            return False
    return write_bytes_if_changed(prov_path, canonical_json_bytes(record))


def log(message: str) -> None:
    print(redact(message), flush=True)


def fail(message: str) -> "None":
    print(f"ERROR: {redact(message)}", file=sys.stderr, flush=True)
    sys.exit(2)


def require_within(value: int, low: int, high: int, name: str) -> int:
    if not (low <= value <= high):
        raise DatasetScriptError(f"{name}={value} outside the allowed range {low}..{high}")
    return value
