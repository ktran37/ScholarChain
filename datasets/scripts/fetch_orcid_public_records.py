#!/usr/bin/env python3
"""Bounded real ORCID subset: public records from the ORCID Public API v3.0, CACHE ONLY.

Work orders P17-LATE-04a (design), 04d (resume option) and 04g (one run per record, caps bound to
the record). History: ONE network run was made on 2026-11-28 by the human, under
docs/agent-runs/phase-17/human-gate-orcid-real-subset.md, with an earlier version of this file
(sha256 b9b1ff64c4bff910f62b68b145220a21b4803a08336b14ae4e86473bc6ca1e64, never committed); it
stopped S-CAP at request 64 with 63 records kept (committed counts:
docs/agent-runs/phase-17/verification/p17-late-04/orcid-fetch-summary-counts.json). This version
adds --resume-from, raises the per-response hard ceiling from 8 MiB to 16 MiB, refuses a second run
under the same record and binds the caps to the record, so it does not replay that run's exact code.

A fetch runs only with --approval-record naming an existing human-written record (the first record
for a normal run, the r2 record for a resume run); its sha256 is copied into the provenance and
summary-counts.json, and a start marker (attempt.json) is written before the first request. Gate
(rule 04g): the run is refused when any datasets/.cache/orcid/real-*/ directory already carries the
same approval-record sha256 in its provenance.json or attempt.json (one run per record), and when
a cap exceeds the record's approved value (RECORD_CAPS). Without a valid record the script refuses
before any request.

Selection rule `orcid-real-by-sample-ids/1` (offline, deterministic):
  The ORCID iDs ALREADY PUBLISHED in the committed samples that feed the local pipeline:
    DBLP       samples/dblp/dblp-2026-11-01-sample.xml           author/editor @orcid
    OpenAlex   samples/openalex/openalex-works-sample.jsonl      authorships[].author.orcid
               samples/openalex/openalex-authors-sample.jsonl    orcid
    Crossref   samples/crossref/crossref-works-sample.jsonl      author[].ORCID
  Each value is normalised (an http(s)://orcid.org/ prefix is removed, X upper-cased) and kept
  only if it has the 0000-0000-0000-000X shape and a valid ISO 7064 MOD 11-2 check digit.
  Order: number of source families holding the iD (dblp, openalex, crossref), descending, then the
  iD ascending. The first --max-records iDs are selected. The iD list is personal-identifier
  data: it is written ONLY under datasets/.cache/ (git-ignored), never printed and never committed.

Fetch (one anonymous GET per selected iD, sequential):
  GET https://pub.orcid.org/v3.0/<iD>/record   Accept: application/vnd.orcid+xml
  * no token, no client credentials, no contact address; User-Agent is sc.user_agent();
  * redirects are refused (a 3xx is a stop); no retry of any kind;
  * HTTP 429 or 503 stops the run at once (ORCID: "If you exceed the burst, you will get a 503");
  * 404, 409 and 410 (unknown, deprecated or locked record) are counted and the run continues;
  * any other status, a network error, a body over --max-response-bytes, a cumulative total over
    --max-total-bytes, a DOCTYPE or ENTITY declaration, a root that is not record:record, or an
    orcid-identifier/path different from the requested iD stops the run;
  * every request is appended to the run's request-ledger.jsonl BEFORE its stop is evaluated;
  * a pause of PAUSE_SECONDS between requests (1 request per second, under the documented
    anonymous rate of 12 per second and 25,000 reads per day per IP address).

What is kept (data minimisation; rule `orcid-record-minimise/1`). The raw response body is hashed
(sha256 in the ledger) and NOT stored. Only a minimised record-3.0-shaped XML file is written, with
the original element names and namespaces, holding exactly what the Hadoop ORCID parser
(modules/hadoop OrcidXmlLogic) reads:
  record:record/@path; common:orcid-identifier (uri, path, host);
  person:person/person:name: given-names, family-name, credit-name (text only);
  employment-summary/@put-code with organization/name and organization/address/country;
  work-summary/@put-code with title/title, publication-date/year, journal-title, and DOI
  external-ids whose relationship is `self` (or absent).
Everything else is dropped: e-mails, addresses, keywords, biography, researcher URLs, other names,
external identifiers of the person, education, funding, peer review, research resources, services,
memberships, qualifications, distinctions, invited positions, role titles, departments, dates of
employment, sources, URLs, non-DOI work identifiers and part-of DOIs.

Outputs (all under datasets/.cache/orcid/real-<run-date>/, a NEW directory per run):
  records/orcid-real-<iD>.xml    minimised records (personal data; cache only)
  selection.json                 the selected iDs and the input sample sha256 values (cache only)
  request-ledger.jsonl           one row per request (cache only)
  attempt.json                   start marker with the approval-record sha256, written before the
                                 first request (one-run-per-record gate; cache only)
  provenance.json                source, version, inputs, rules, approval sha256, per-file sha256,
                                 counters (cache only: it names iDs)
  summary-counts.json            counters and digests only, no iD, name or organisation; the one
                                 file that is designed to be safe to commit after human review

Resume (P17-LATE-04d): --resume-from datasets/.cache/orcid/real-<date> reads a prior run directory
(never writes it), checks that its selection.json equals the recomputed selection (same rule, same
--max-records) and that every record file matches its provenance sha256, and requests only the
selected iDs that have no record file there, in selection order (an iD whose body was truncated has
no file, so it is requested again). Output goes to a NEW directory <prior name>-r2 (refused if it
exists) with its own ledger, provenance (naming the prior directory and its provenance sha256) and
summary-counts.json. A resume run needs --approval-record
docs/agent-runs/phase-17/human-gate-orcid-real-subset-r2.md; the first record is refused for it, and
the r2 record is refused for a normal run. The per-response hard ceiling is 16 MiB.

Commands:
  --dry-run   OFFLINE: prints counts and the plan; sends no request and writes no file
  --select    OFFLINE: writes selection.json under datasets/.cache/orcid/selection/
  (default)   NETWORK: the bounded fetch; needs --approval-record

Run:  python3 -I datasets/scripts/fetch_orcid_public_records.py --dry-run
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any, Callable, Dict, Iterable, List, Optional, Tuple

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

RULE_VERSION = "orcid-real-public-record/1"
SELECTION_RULE = "orcid-real-by-sample-ids/1"
MINIMISE_RULE = "orcid-record-minimise/1"
SOURCE_DATASET = "orcid"
SOURCE_VERSION_PREFIX = "ORCID Public API v3.0 (pub.orcid.org), live public data retrieved on "
API_BASE = "https://pub.orcid.org/v3.0/"
ACCEPT = "application/vnd.orcid+xml"
APPROVAL_RECORD = "docs/agent-runs/phase-17/human-gate-orcid-real-subset.md"
# A resume run (--resume-from) needs its own, separate human-written record (P17-LATE-04d).
APPROVAL_RECORD_RESUME = "docs/agent-runs/phase-17/human-gate-orcid-real-subset-r2.md"
RESUME_SUFFIX = "-r2"
# Caps bound to each record (rule 04g). The first record approved exactly these values; the r2
# record was never signed (the human chose to skip it on 2026-11-28), so its values are the
# proposal of P17-LATE-04d.
RECORD_CAPS = {
    APPROVAL_RECORD: {"max_records": 138, "max_response_bytes": 4194304, "max_total_bytes": 50331648},
    APPROVAL_RECORD_RESUME: {"max_records": 138, "max_response_bytes": 16777216, "max_total_bytes": 67108864},
}
ATTEMPT_MARKER = "attempt.json"
PRIOR_RUN_NAME = re.compile(r"^real-\d{4}-\d{2}-\d{2}$")
NETWORK_LABEL = "NETWORK"

PAUSE_SECONDS = 1.0
REQUEST_TIMEOUT = 60
DEFAULT_MAX_RECORDS = 100
HARD_MAX_RECORDS = 150
DEFAULT_MAX_RESPONSE_BYTES = 4 * 1024 * 1024
# Raised from 8 MiB to 16 MiB (P17-LATE-04d) so the one record over 4 MiB in the first run fits.
HARD_MAX_RESPONSE_BYTES = 16 * 1024 * 1024
DEFAULT_MAX_TOTAL_BYTES = 16 * 1024 * 1024
HARD_MAX_TOTAL_BYTES = 64 * 1024 * 1024

UNAVAILABLE_STATUSES = (404, 409, 410)
THROTTLE_STATUSES = (429, 503)

CACHE_ROOT = sc.CACHE_DIR / "orcid"
SAMPLES = sc.SAMPLES_DIR
INPUTS = {
    "dblp": ["dblp/dblp-2026-11-01-sample.xml"],
    "openalex": ["openalex/openalex-works-sample.jsonl", "openalex/openalex-authors-sample.jsonl"],
    "crossref": ["crossref/crossref-works-sample.jsonl"],
}
FAMILY_ORDER = ("dblp", "openalex", "crossref")

NS = {
    "record": "http://www.orcid.org/ns/record",
    "common": "http://www.orcid.org/ns/common",
    "person": "http://www.orcid.org/ns/person",
    "personal-details": "http://www.orcid.org/ns/personal-details",
    "activities": "http://www.orcid.org/ns/activities",
    "employment": "http://www.orcid.org/ns/employment",
    "work": "http://www.orcid.org/ns/work",
}
for _prefix, _uri in NS.items():
    ET.register_namespace(_prefix, _uri)

ORCID_SHAPE = re.compile(r"^\d{4}-\d{4}-\d{4}-\d{3}[\dX]$")
ORCID_PREFIX = re.compile(r"^https?://(www\.)?orcid\.org/", re.IGNORECASE)
DBLP_ORCID_ATTR = re.compile(r'\borcid="([^"]*)"')
FORBIDDEN_MARKUP = re.compile(rb"<!\s*(DOCTYPE|ENTITY)", re.IGNORECASE)


class Stop(RuntimeError):
    """A stop condition: the run ends at once, nothing is retried."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(f"{code}: {message}")
        self.code = code
        self.message = message


# ---------------------------------------------------------------- identifiers and selection

def normalise_orcid(value: Any) -> Optional[str]:
    if not isinstance(value, str):
        return None
    text = ORCID_PREFIX.sub("", value.strip()).strip().upper()
    return text or None


def valid_orcid(orcid: Optional[str]) -> bool:
    """Shape check plus the ISO 7064 MOD 11-2 check character."""
    if not orcid or not ORCID_SHAPE.match(orcid):
        return False
    digits = orcid.replace("-", "")
    total = 0
    for ch in digits[:-1]:
        total = (total + int(ch)) * 2
    result = (12 - total % 11) % 11
    return digits[-1] == ("X" if result == 10 else str(result))


def _jsonl(path: Path) -> Iterable[Dict[str, Any]]:
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip():
            yield json.loads(line)


def raw_ids_by_input(samples_dir: Path) -> Dict[str, List[str]]:
    """Raw ORCID values per input file (not yet normalised), in file order."""
    out: Dict[str, List[str]] = {}
    dblp = samples_dir / INPUTS["dblp"][0]
    out[INPUTS["dblp"][0]] = DBLP_ORCID_ATTR.findall(dblp.read_text(encoding="utf-8"))
    works: List[str] = []
    for rec in _jsonl(samples_dir / INPUTS["openalex"][0]):
        for authorship in rec.get("authorships") or []:
            value = (authorship.get("author") or {}).get("orcid")
            if value:
                works.append(value)
    out[INPUTS["openalex"][0]] = works
    out[INPUTS["openalex"][1]] = [r["orcid"] for r in _jsonl(samples_dir / INPUTS["openalex"][1]) if r.get("orcid")]
    crossref: List[str] = []
    for rec in _jsonl(samples_dir / INPUTS["crossref"][0]):
        for author in rec.get("author") or []:
            if author.get("ORCID"):
                crossref.append(author["ORCID"])
    out[INPUTS["crossref"][0]] = crossref
    return out


def collect(samples_dir: Path) -> Dict[str, Any]:
    """Distinct valid iDs per input file and per family, plus counts (the iDs stay in memory)."""
    raw = raw_ids_by_input(samples_dir)
    per_input: Dict[str, set] = {}
    counts: Dict[str, Any] = {"per_input": {}, "per_family": {}}
    for rel_path, values in raw.items():
        normalised = [normalise_orcid(v) for v in values]
        distinct = {v for v in normalised if v}
        valid = {v for v in distinct if valid_orcid(v)}
        per_input[rel_path] = valid
        counts["per_input"][rel_path] = {
            "values": len(values),
            "distinct": len(distinct),
            "invalid_check_digit_or_shape": len(distinct - valid),
            "distinct_valid": len(valid),
        }
    families: Dict[str, set] = {}
    for fam in FAMILY_ORDER:
        families[fam] = set().union(*(per_input[p] for p in INPUTS[fam]))
        counts["per_family"][fam] = len(families[fam])
    membership: Dict[str, int] = {}
    for fam in FAMILY_ORDER:
        for orcid in families[fam]:
            membership[orcid] = membership.get(orcid, 0) + 1
    counts["union_distinct_valid"] = len(membership)
    counts["in_at_least_2_families"] = sum(1 for n in membership.values() if n >= 2)
    counts["in_all_3_families"] = sum(1 for n in membership.values() if n == 3)
    counts["dblp_and_in_at_least_2_families"] = sum(1 for o in families["dblp"] if membership[o] >= 2)
    return {"families": families, "membership": membership, "counts": counts}


def select(samples_dir: Path, max_records: int) -> Tuple[List[str], Dict[str, Any]]:
    info = collect(samples_dir)
    membership = info["membership"]
    ordered = sorted(membership, key=lambda o: (-membership[o], o))
    chosen = ordered[:max_records]
    counts = dict(info["counts"])
    counts["selected"] = len(chosen)
    counts["selected_in_at_least_2_families"] = sum(1 for o in chosen if membership[o] >= 2)
    return chosen, counts


def input_hashes(samples_dir: Path) -> Dict[str, str]:
    return {
        "datasets/samples/" + p: sc.sha256_file(samples_dir / p)
        for fam in FAMILY_ORDER for p in INPUTS[fam]
    }


# ---------------------------------------------------------------- minimisation

def _local(tag: str) -> str:
    return tag.rsplit("}", 1)[-1] if isinstance(tag, str) else ""


def _child(el: ET.Element, name: str) -> Optional[ET.Element]:
    for c in el:
        if _local(c.tag) == name:
            return c
    return None


def _children(el: ET.Element, name: str) -> List[ET.Element]:
    return [c for c in el if _local(c.tag) == name]


def _descendants(el: ET.Element, name: str) -> List[ET.Element]:
    return [d for d in el.iter() if d is not el and _local(d.tag) == name]


def _text_copy(src: Optional[ET.Element], parent: ET.Element) -> Optional[ET.Element]:
    """Copy `src` as a text-only element (no attributes, no children) under parent."""
    if src is None:
        return None
    text = (src.text or "").strip()
    if not text:
        return None
    out = ET.SubElement(parent, src.tag)
    out.text = text
    return out


def parse_record(body: bytes, expected_orcid: str) -> ET.Element:
    if FORBIDDEN_MARKUP.search(body):
        raise Stop("S-XML", "response contains a DOCTYPE or ENTITY declaration")
    try:
        root = ET.fromstring(body)
    except ET.ParseError as err:
        raise Stop("S-XML", f"response is not well-formed XML ({err})")
    if root.tag != "{%s}record" % NS["record"]:
        raise Stop("S-SHAPE", f"root element is {_local(root.tag)!r}, not record:record")
    ident = _child(root, "orcid-identifier")
    path_el = _child(ident, "path") if ident is not None else None
    got = (path_el.text or "").strip() if path_el is not None else ""
    if got != expected_orcid:
        raise Stop("S-SHAPE", "orcid-identifier/path differs from the requested iD")
    return root


def minimise(root: ET.Element, counters: Dict[str, int]) -> bytes:
    """Build the minimised record (see module docstring). Returns UTF-8 XML bytes."""
    out = ET.Element(root.tag)
    if root.get("path"):
        out.set("path", root.get("path"))
    ident = _child(root, "orcid-identifier")
    if ident is not None:
        new_ident = ET.SubElement(out, ident.tag)
        for name in ("uri", "path", "host"):
            _text_copy(_child(ident, name), new_ident)

    person = _child(root, "person")
    if person is not None:
        new_person = ET.SubElement(out, person.tag)
        if person.get("path"):
            new_person.set("path", person.get("path"))
        name = _child(person, "name")
        if name is not None:
            new_name = ET.SubElement(new_person, name.tag)
            kept = [_text_copy(_child(name, n), new_name) for n in ("given-names", "family-name", "credit-name")]
            if any(k is not None for k in kept):
                counters["records_with_name"] += 1
        for section in person:
            if _local(section.tag) != "name":
                counters["person_sections_dropped"] += 1

    summary = _child(root, "activities-summary")
    if summary is not None:
        new_summary = ET.SubElement(out, summary.tag)
        for section in summary:
            local = _local(section.tag)
            if local == "employments":
                _minimise_employments(section, new_summary, counters)
            elif local == "works":
                _minimise_works(section, new_summary, counters)
            else:
                counters["activity_sections_dropped"] += 1
    ET.indent(out, space="  ")
    return ET.tostring(out, encoding="utf-8", xml_declaration=True) + b"\n"


def _minimise_employments(section: ET.Element, parent: ET.Element, counters: Dict[str, int]) -> None:
    new_section = ET.SubElement(parent, section.tag)
    for group in _children(section, "affiliation-group"):
        new_group = ET.SubElement(new_section, group.tag)
        for summ in _children(group, "employment-summary"):
            org = _child(summ, "organization")
            org_name = _child(org, "name") if org is not None else None
            if org_name is None or not (org_name.text or "").strip():
                counters["employments_without_org_name"] += 1
                continue
            new_summ = ET.SubElement(new_group, summ.tag)
            if summ.get("put-code"):
                new_summ.set("put-code", summ.get("put-code"))
            new_org = ET.SubElement(new_summ, org.tag)
            _text_copy(org_name, new_org)
            address = _child(org, "address")
            country = _child(address, "country") if address is not None else None
            if country is not None and (country.text or "").strip():
                new_addr = ET.SubElement(new_org, address.tag)
                _text_copy(country, new_addr)
            counters["employments_kept"] += 1


def _minimise_works(section: ET.Element, parent: ET.Element, counters: Dict[str, int]) -> None:
    new_section = ET.SubElement(parent, section.tag)
    for group in _children(section, "group"):
        new_group = ET.SubElement(new_section, group.tag)
        for summ in _children(group, "work-summary"):
            new_summ = ET.SubElement(new_group, summ.tag)
            if summ.get("put-code"):
                new_summ.set("put-code", summ.get("put-code"))
            title = _child(summ, "title")
            if title is not None and _child(title, "title") is not None:
                new_title = ET.SubElement(new_summ, title.tag)
                _text_copy(_child(title, "title"), new_title)
            ids = _child(summ, "external-ids")
            kept_doi = False
            if ids is not None:
                new_ids = None
                for ext in _children(ids, "external-id"):
                    id_type = (_child(ext, "external-id-type").text or "").strip().lower() \
                        if _child(ext, "external-id-type") is not None else ""
                    if id_type != "doi":
                        continue
                    rel_el = _child(ext, "external-id-relationship")
                    relation = (rel_el.text or "").strip().lower() if rel_el is not None else ""
                    if relation not in ("", "self"):
                        counters["dois_dropped_not_self"] += 1
                        continue
                    if new_ids is None:
                        new_ids = ET.SubElement(new_summ, ids.tag)
                    new_ext = ET.SubElement(new_ids, ext.tag)
                    for n in ("external-id-type", "external-id-value", "external-id-relationship"):
                        _text_copy(_child(ext, n), new_ext)
                    kept_doi = True
            pub = _child(summ, "publication-date")
            year = _child(pub, "year") if pub is not None else None
            if year is not None and (year.text or "").strip():
                new_pub = ET.SubElement(new_summ, pub.tag)
                _text_copy(year, new_pub)
            _text_copy(_child(summ, "journal-title"), new_summ)
            counters["work_summaries_kept"] += 1
            if kept_doi:
                counters["work_summaries_with_self_doi"] += 1


# ---------------------------------------------------------------- transport

class NoRedirect(urllib.request.HTTPRedirectHandler):
    """A 3xx answer is returned as an HTTPError instead of being followed."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        return None


Transport = Callable[[str, Dict[str, str], int], Tuple[Optional[int], Dict[str, str], bytes, Optional[str], bool]]


def real_transport(url: str, headers: Dict[str, str], max_bytes: int):
    """One GET, no retry, no redirect. Reads at most max_bytes + 1 bytes.
    Returns (status, lower-cased headers, body[:max_bytes], error_text, truncated)."""
    opener = urllib.request.build_opener(NoRedirect)
    req = urllib.request.Request(url, headers=headers)
    try:
        with opener.open(req, timeout=REQUEST_TIMEOUT) as resp:
            body = resp.read(max_bytes + 1)
            return resp.status, {k.lower(): v for k, v in resp.headers.items()}, body[:max_bytes], None, len(body) > max_bytes
    except urllib.error.HTTPError as err:
        try:
            body = err.read(max_bytes + 1)
        except Exception:  # noqa: BLE001 - recorded as an empty body
            body = b""
        hdrs = {k.lower(): v for k, v in err.headers.items()} if err.headers else {}
        return err.code, hdrs, body[:max_bytes], str(err.reason), len(body) > max_bytes
    except (urllib.error.URLError, TimeoutError, ConnectionError) as err:
        return None, {}, b"", type(err).__name__, False


def request_headers() -> Dict[str, str]:
    return {"User-Agent": sc.user_agent(), "Accept": ACCEPT, "Accept-Encoding": "identity"}


# ---------------------------------------------------------------- run

def new_counters() -> Dict[str, int]:
    keys = ("requests_sent", "records_ok", "records_unavailable", "bytes_received", "bytes_written",
            "records_with_name", "employments_kept", "employments_without_org_name",
            "work_summaries_kept", "work_summaries_with_self_doi", "dois_dropped_not_self",
            "person_sections_dropped", "activity_sections_dropped")
    return {k: 0 for k in keys}


def check_approval(path_text: Optional[str], repo_root: Path, resume: bool = False) -> Tuple[str, str]:
    """A normal run needs APPROVAL_RECORD; a resume run needs APPROVAL_RECORD_RESUME. Neither
    record is accepted for the other kind of run."""
    want = APPROVAL_RECORD_RESUME if resume else APPROVAL_RECORD
    kind = "a resume run" if resume else "a network run"
    if not path_text:
        raise Stop("S-APPROVAL", f"--approval-record {want} is required for {kind}")
    if Path(path_text).as_posix() != want:
        raise Stop("S-APPROVAL", f"--approval-record must be exactly {want} for {kind}")
    record = repo_root / want
    if not record.is_file():
        raise Stop("S-APPROVAL", f"{want} does not exist; a human writes it")
    return want, sc.sha256_file(record)


def check_record_caps(record: str, max_records: int, max_response_bytes: int, max_total_bytes: int) -> None:
    caps = RECORD_CAPS[record]
    for name, value in (("max_records", max_records), ("max_response_bytes", max_response_bytes),
                        ("max_total_bytes", max_total_bytes)):
        if value > caps[name]:
            flag = "--" + name.replace("_", "-")
            raise Stop("S-APPROVAL", f"{flag} {value} exceeds the value {caps[name]} approved by {record}")


def check_record_unused(cache_root: Path, approval_sha256: str) -> None:
    """One run per record: refuse when any real-*/ run directory already names this record sha256."""
    if not cache_root.is_dir():
        return
    for run in sorted(cache_root.glob("real-*")):
        for name in ("provenance.json", ATTEMPT_MARKER):
            f = run / name
            if not f.is_file():
                continue
            try:
                used = json.loads(f.read_text(encoding="utf-8")).get("approval_record_sha256")
            except (OSError, ValueError):
                raise Stop("S-APPROVAL", f"{run.name}/{name} is unreadable; cannot prove the record is unused")
            if used == approval_sha256:
                raise Stop("S-APPROVAL", f"this approval record was already used by run directory {run.name}; "
                                         "a new run needs a new human-written record")


def load_prior_run(path_text: str, cache_root: Path, repo_root: Path, expected_ids: List[str]) -> Dict[str, Any]:
    """Read (never write) a prior run directory. Returns the iDs still to fetch, in selection order.

    The prior directory must sit directly under the cache root with a real-YYYY-MM-DD name, hold a
    selection.json of the same rule whose iD list equals the recomputed selection, and a
    provenance.json whose output_sha256 matches every record file present."""
    prior = Path(path_text)
    if not prior.is_absolute():
        prior = repo_root / prior
    if prior.resolve().parent != cache_root.resolve() or not PRIOR_RUN_NAME.match(prior.name) or not prior.is_dir():
        raise Stop("S-RESUME", "--resume-from must name an existing real-YYYY-MM-DD run directory under the ORCID cache")
    prior = cache_root / prior.name  # the same path form the prior run used for its provenance keys
    sel_path, prov_path, records = prior / "selection.json", prior / "provenance.json", prior / "records"
    if not sel_path.is_file() or not prov_path.is_file() or not records.is_dir():
        raise Stop("S-RESUME", "prior run directory lacks selection.json, provenance.json or records/")
    selection = json.loads(sel_path.read_text(encoding="utf-8"))
    if selection.get("rule_version") != SELECTION_RULE:
        raise Stop("S-RESUME", "prior selection rule differs")
    if selection.get("selected_orcids") != expected_ids:
        raise Stop("S-RESUME", "prior selection differs from the recomputed selection (same rule, same N)")
    provenance = json.loads(prov_path.read_text(encoding="utf-8"))
    recorded = provenance.get("output_sha256") or {}
    have = []
    for f in sorted(records.glob("orcid-real-*.xml")):
        orcid = f.name[len("orcid-real-"):-len(".xml")]
        if orcid not in expected_ids:
            raise Stop("S-RESUME", "prior records/ holds a file outside the selection")
        if recorded.get(sc.rel(f)) != sc.sha256_file(f):
            raise Stop("S-RESUME", "a prior record file does not match the prior provenance sha256")
        have.append(orcid)
    if len(have) != len(recorded):
        raise Stop("S-RESUME", "prior provenance lists a record file that is missing")
    done = set(have)
    return {
        "dir": prior,
        "provenance_sha256": sc.sha256_file(prov_path),
        "selection_sha256": sc.sha256_file(sel_path),
        "already_written": len(done),
        "remaining": [o for o in expected_ids if o not in done],
    }


def run_fetch(*, ids: List[str], run_dir: Path, approval: Tuple[str, str], max_response_bytes: int,
              max_total_bytes: int, transport: Transport, sleep: Callable[[float], None],
              selection_counts: Dict[str, Any], inputs_sha256: Dict[str, str], run_date: str,
              resume: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    if run_dir.exists():
        raise Stop("S-RUNDIR", f"{sc.rel(run_dir)} already exists; every run needs a new directory")
    records_dir = run_dir / "records"
    records_dir.mkdir(parents=True)
    ledger = run_dir / "request-ledger.jsonl"
    started = sc.utc_now()
    sc.write_bytes_if_changed(run_dir / ATTEMPT_MARKER, sc.canonical_json_bytes({
        "approval_record": approval[0], "approval_record_sha256": approval[1],
        "started_at_utc": started, "rule_version": RULE_VERSION}))
    selection_doc = {"rule_version": SELECTION_RULE, "selected_orcids": ids, "counts": selection_counts,
                     "inputs_sha256": inputs_sha256}
    resume_info = None
    if resume is not None:
        resume_info = {"prior_run_dir": sc.rel(resume["dir"]),
                       "prior_provenance_sha256": resume["provenance_sha256"],
                       "prior_selection_sha256": resume["selection_sha256"],
                       "prior_records_already_written": resume["already_written"],
                       "requested_in_this_run": len(ids)}
        selection_doc["resume"] = resume_info
    sc.write_bytes_if_changed(run_dir / "selection.json", sc.canonical_json_bytes(selection_doc))
    counters = new_counters()
    files: Dict[str, Dict[str, Any]] = {}
    stop: Optional[Stop] = None
    for seq, orcid in enumerate(ids, 1):
        if counters["bytes_received"] >= max_total_bytes:
            stop = Stop("S-TOTAL", f"cumulative bytes {counters['bytes_received']} reached --max-total-bytes {max_total_bytes}; not sent")
            break
        if seq > 1:
            sleep(PAUSE_SECONDS)
        url = f"{API_BASE}{orcid}/record"
        status, hdrs, body, err, truncated = transport(url, request_headers(), max_response_bytes)
        counters["requests_sent"] += 1
        counters["bytes_received"] += len(body)
        row = {"seq": seq, "utc": sc.utc_now(), "url": url, "status": status, "bytes": len(body),
               "truncated": truncated, "body_sha256": sc.sha256_bytes(body), "error": err,
               "content_type": hdrs.get("content-type"), "retry_after": hdrs.get("retry-after"),
               "label": NETWORK_LABEL}
        try:
            if status in THROTTLE_STATUSES:
                raise Stop("S-THROTTLE", f"HTTP {status}; stopped without retry")
            if status is not None and 300 <= status < 400:
                raise Stop("S-REDIRECT", f"HTTP {status} redirect refused")
            if status in UNAVAILABLE_STATUSES:
                counters["records_unavailable"] += 1
                row["outcome"] = "unavailable"
                continue
            if status != 200:
                raise Stop("S-STATUS", f"HTTP {status} ({err})")
            if truncated:
                raise Stop("S-CAP", f"body exceeds --max-response-bytes {max_response_bytes}")
            if "xml" not in (hdrs.get("content-type") or "").lower():
                raise Stop("S-SHAPE", f"content-type {hdrs.get('content-type')!r} is not XML")
            root = parse_record(body, orcid)
            data = minimise(root, counters)
            out = records_dir / f"orcid-real-{orcid}.xml"
            sc.write_bytes_if_changed(out, data)
            counters["records_ok"] += 1
            counters["bytes_written"] += len(data)
            files[sc.rel(out)] = {"sha256": sc.sha256_bytes(data), "bytes": len(data),
                                  "response_body_sha256": row["body_sha256"], "response_bytes": len(body)}
            row["outcome"] = "kept"
        except Stop as s:
            row["outcome"] = f"stop {s.code}"
            stop = s
        finally:
            with open(ledger, "a", encoding="utf-8") as fh:
                fh.write(json.dumps(row, sort_keys=True) + "\n")
        if stop is not None:
            break
        if counters["bytes_received"] > max_total_bytes:
            stop = Stop("S-TOTAL", f"cumulative bytes {counters['bytes_received']} exceed --max-total-bytes {max_total_bytes}")
            break
    status_text = "complete" if stop is None else f"stopped {stop.code}: {stop.message}"
    combined = sc.sha256_bytes("\n".join(f"{v['sha256']}" for _, v in sorted(files.items())).encode("ascii"))
    provenance = {
        "source_dataset": SOURCE_DATASET,
        "source_version": SOURCE_VERSION_PREFIX + run_date,
        "endpoint": API_BASE + "{orcid}/record",
        "accept": ACCEPT,
        "input_path": sorted(inputs_sha256),
        "inputs_sha256": inputs_sha256,
        "rule_version": RULE_VERSION,
        "selection_rule": SELECTION_RULE,
        "minimise_rule": MINIMISE_RULE,
        "script_sha256": sc.sha256_file(Path(__file__).resolve()),
        "approval_record": approval[0],
        "approval_record_sha256": approval[1],
        "output_path": sc.rel(records_dir),
        "output_sha256": {k: v["sha256"] for k, v in sorted(files.items())},
        "files": files,
        "counters": counters,
        "selection_counts": selection_counts,
        "started_at_utc": started,
        "finished_at_utc": sc.utc_now(),
        "status": status_text,
        "label": NETWORK_LABEL,
    }
    if resume_info is not None:
        provenance["resume"] = resume_info
    sc.write_bytes_if_changed(run_dir / "provenance.json", sc.canonical_json_bytes(provenance))
    summary = {k: provenance[k] for k in ("source_dataset", "source_version", "endpoint", "rule_version",
                                           "selection_rule", "minimise_rule", "script_sha256",
                                           "approval_record", "approval_record_sha256", "inputs_sha256",
                                           "counters", "selection_counts", "status", "started_at_utc",
                                           "finished_at_utc")}
    if resume_info is not None:
        summary["resume"] = {k: v for k, v in resume_info.items() if k != "prior_run_dir"}
        summary["resume"]["prior_run_dir_name"] = resume["dir"].name
    summary["records_dir_combined_sha256"] = combined
    summary["note"] = "Counts and digests only; no ORCID iD, name, organisation or work is listed."
    sc.write_bytes_if_changed(run_dir / "summary-counts.json", sc.canonical_json_bytes(summary))
    if stop is not None:
        raise stop
    return provenance


def main(argv: Optional[List[str]] = None, *, transport: Transport = real_transport,
         sleep: Callable[[float], None] = time.sleep, samples_dir: Path = SAMPLES,
         cache_root: Path = CACHE_ROOT, repo_root: Path = sc.REPO_ROOT) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n", 1)[0])
    mode = ap.add_mutually_exclusive_group()
    mode.add_argument("--dry-run", action="store_true", help="OFFLINE plan; no request, no file")
    mode.add_argument("--select", action="store_true", help="OFFLINE: write the selection to the cache only")
    ap.add_argument("--max-records", type=int, default=DEFAULT_MAX_RECORDS,
                    help=f"number of iDs to select (1..{HARD_MAX_RECORDS})")
    ap.add_argument("--max-response-bytes", type=int, default=DEFAULT_MAX_RESPONSE_BYTES,
                    help=f"cap per response body (1..{HARD_MAX_RESPONSE_BYTES})")
    ap.add_argument("--max-total-bytes", type=int, default=DEFAULT_MAX_TOTAL_BYTES,
                    help=f"cap on all response bytes of the run (1..{HARD_MAX_TOTAL_BYTES})")
    ap.add_argument("--approval-record", default=None,
                    help=f"must be {APPROVAL_RECORD} (or {APPROVAL_RECORD_RESUME} with --resume-from)")
    ap.add_argument("--resume-from", default=None,
                    help="prior run directory (read only); fetch only the selected iDs without a record file there")
    ap.add_argument("--run-date", default=None, help="run directory date (default: today, local)")
    args = ap.parse_args(argv)
    try:
        sc.require_within(args.max_records, 1, HARD_MAX_RECORDS, "--max-records")
        sc.require_within(args.max_response_bytes, 1, HARD_MAX_RESPONSE_BYTES, "--max-response-bytes")
        sc.require_within(args.max_total_bytes, 1, HARD_MAX_TOTAL_BYTES, "--max-total-bytes")
    except sc.DatasetScriptError as err:
        print(f"ERROR: {err}", file=sys.stderr)
        return 2
    run_date = args.run_date or sc.today_local()
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", run_date):
        print("ERROR: --run-date must be YYYY-MM-DD", file=sys.stderr)
        return 2
    ids, counts = select(samples_dir, args.max_records)
    hashes = input_hashes(samples_dir)
    run_dir = cache_root / f"real-{run_date}"
    resume = None
    if args.resume_from:
        try:
            resume = load_prior_run(args.resume_from, cache_root, repo_root, ids)
        except Stop as s:
            print(f"STOP {s.code}: {s.message}", file=sys.stderr)
            return 3
        run_dir = resume["dir"].parent / (resume["dir"].name + RESUME_SUFFIX)
        if args.dry_run:
            print("DRY RUN (OFFLINE): no request sent, no file written")
            print(f"resume plan: {resume['already_written']} of {len(ids)} selected iDs already written in "
                  f"{resume['dir'].name}; {len(resume['remaining'])} GET requests, selection order, "
                  f"{PAUSE_SECONDS} s apart; caps {args.max_response_bytes} bytes per response, "
                  f"{args.max_total_bytes} bytes in total; stop on 429/503/3xx without retry")
            print(f"output: {sc.rel(run_dir)}/ (cache only); requires --approval-record {APPROVAL_RECORD_RESUME}")
            return 0
    if args.dry_run:
        print("DRY RUN (OFFLINE): no request sent, no file written")
        print(json.dumps({"selection_rule": SELECTION_RULE, "counts": counts}, indent=2, sort_keys=True))
        print(f"plan: {len(ids)} GET requests to {API_BASE}<iD>/record (Accept {ACCEPT}), sequential, "
              f"{PAUSE_SECONDS} s apart; caps {args.max_response_bytes} bytes per response, "
              f"{args.max_total_bytes} bytes in total; stop on 429/503/3xx without retry")
        print(f"output: {sc.rel(run_dir)}/ (cache only); requires --approval-record {APPROVAL_RECORD}")
        return 0
    if args.select:
        out = cache_root / "selection" / f"selection-{SELECTION_RULE.replace('/', '-')}-max{args.max_records}.json"
        sc.write_bytes_if_changed(out, sc.canonical_json_bytes({
            "rule_version": SELECTION_RULE, "selected_orcids": ids, "counts": counts, "inputs_sha256": hashes}))
        print(f"OFFLINE: wrote the selection ({len(ids)} iDs) to {sc.rel(out)} (cache only; not printed)")
        print(json.dumps(counts, indent=2, sort_keys=True))
        return 0
    try:
        approval = check_approval(args.approval_record, repo_root, resume=resume is not None)
        check_record_caps(approval[0], args.max_records, args.max_response_bytes, args.max_total_bytes)
        check_record_unused(cache_root, approval[1])
        fetch_ids = resume["remaining"] if resume is not None else ids
        prov = run_fetch(ids=fetch_ids, run_dir=run_dir, approval=approval, resume=resume,
                         max_response_bytes=args.max_response_bytes, max_total_bytes=args.max_total_bytes,
                         transport=transport, sleep=sleep, selection_counts=counts, inputs_sha256=hashes,
                         run_date=run_date)
    except Stop as s:
        print(f"STOP {s.code}: {s.message}", file=sys.stderr)
        return 3
    print(f"{NETWORK_LABEL}: complete; counters {json.dumps(prov['counters'], sort_keys=True)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
