#!/usr/bin/env python3
"""Bounded, reproducible DBLP sample from a pinned monthly release.

What it does (and does not do)
------------------------------
* Reads ONLY the first --max-bytes compressed bytes (default 8 MiB, hard ceiling 64 MiB) of the
  pinned release file with an HTTP Range request. The full ~1.04 GiB file is never downloaded.
  The Content-Range total is checked against the pinned size, so a replaced file fails loudly.
* Streams the gzip prefix through zlib and keeps COMPLETE records only, byte-for-byte, in stream
  order, under the rule `dblp-head-sample/1` (see SELECTION_RULE).
* Writes the sample XML, a DOI order list (input for the OpenAlex and Crossref samplers), the
  pinned DTD, and provenance. With the pinned release and the same --max-bytes the output is
  byte-identical on every run.

Default mode is offline when the committed outputs already match their provenance (idempotent).
Use --refresh to re-derive from the network, --verify to re-derive and compare WITHOUT writing,
--dry-run to print the plan without any network access.

Run:  python3 -I datasets/scripts/fetch_dblp_sample.py [--verify|--refresh|--dry-run]
"""

from __future__ import annotations

import argparse
import hashlib
import html
import re
import sys
import urllib.error
import urllib.request
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

RULE_VERSION = "dblp-head-sample/1"
PIN = {
    "release": "2026-11-01",
    "url": "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz",
    "md5_url": "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz.md5",
    "expected_total_bytes": 1116142729,
    "official_md5": "18ad5db59592406ec74289975c4b44cb",
    "dtd_name": "dblp-2023-06-28.dtd",
    "dtd_url": "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2023/dblp-2023-06-28.dtd",
    "dtd_official_md5": "96e4283e71886dec2173718957293648",
}
DEFAULT_MAX_BYTES = 8 * 1024 * 1024
CEILING_MAX_BYTES = 64 * 1024 * 1024
PER_GROUP = 3
LINKED_CONF = 40
RECORD_TAGS = (
    "article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data"
)
START_RE = re.compile(rb"^<(" + RECORD_TAGS.encode() + rb")[ >]")
KEY_RE = re.compile(rb'\skey="([^"]*)"')
AUTHOR_RE = re.compile(rb"<author[ >]")
DOI_EE_RE = re.compile(rb"<ee[^>]*>https://doi\.org/([^<]+)</ee>")

SELECTION_RULE = (
    "Within the first {n} compressed bytes of the pinned release file: keep the first {g} complete "
    "records of every (record element, first key segment) group, plus the first {c} complete "
    "'inproceedings' records whose key starts with 'conf/' that have at least two <author> "
    "elements and an <ee> link starting with 'https://doi.org/'. Records are kept in stream order "
    "with their content unmodified; the only normalisation is that the source writes "
    "'</rec><nextrec ...>' on one physical line and the sample puts each record's closing tag "
    "and the next opening tag on separate lines. The DOI list holds the DOI of each of those {c} "
    "conf records, in order."
)

SAMPLE_DIR = sc.SAMPLES_DIR / "dblp"
DTD_DIR = sc.SCHEMAS_DIR / "dblp"
STEM = f"dblp-{PIN['release']}-sample"


def fetch_range(max_bytes: int):
    """Yield (chunk) of the first max_bytes bytes; verify 206 and the Content-Range total."""
    req = urllib.request.Request(
        PIN["url"],
        headers={
            "User-Agent": sc.user_agent(),
            "Range": f"bytes=0-{max_bytes - 1}",
            "Accept-Encoding": "identity",
        },
    )
    try:
        resp = urllib.request.urlopen(req, timeout=sc.DEFAULT_TIMEOUT_SECONDS)
    except urllib.error.URLError as err:
        raise sc.DatasetScriptError(f"range request failed: {err}")
    with resp:
        if resp.status != 206:
            # A 200 would mean the server ignored Range and would stream the whole file.
            raise sc.DatasetScriptError(
                f"server answered HTTP {resp.status}, not 206; refusing to stream a full file"
            )
        content_range = resp.headers.get("Content-Range", "")
        m = re.fullmatch(r"bytes 0-(\d+)/(\d+)", content_range)
        if not m:
            raise sc.DatasetScriptError(f"unexpected Content-Range {content_range!r}")
        total = int(m.group(2))
        if total != PIN["expected_total_bytes"]:
            raise sc.DatasetScriptError(
                f"release size {total} != pinned {PIN['expected_total_bytes']}; "
                "the pinned file changed, stop and re-pin"
            )
        remaining = max_bytes
        while remaining > 0:
            chunk = resp.read(min(1 << 20, remaining))
            if not chunk:
                break
            remaining -= len(chunk)
            yield chunk


def derive(max_bytes: int, sink=None):
    """Return (header_bytes, selected_records[list of bytes], dois, counters, range_sha256).

    `sink`, when given, is called as sink("header", bytes) once and sink("record", (tag, bytes))
    for EVERY complete record in stream order (used by --extract; nothing else is retained)."""
    decomp = zlib.decompressobj(16 + zlib.MAX_WBITS)
    range_hash = hashlib.sha256()
    bytes_read = 0
    pending = b""
    header_lines = []
    in_dblp = False
    cur_lines = None
    cur_tag = None
    cur_key = b""
    group_counts = {}
    conf_selected = 0
    selected = []
    dois = []
    seen_dois = set()
    counters = {
        "complete_records_scanned": 0,
        "records_selected": 0,
        "linked_conf_records_selected": 0,
        "groups": 0,
        "dois_written": 0,
        "stream_decompress_error": False,
    }

    def finish_record(lines, tag, key):
        nonlocal conf_selected
        counters["complete_records_scanned"] += 1
        record = b"\n".join(lines) + b"\n"
        if sink is not None:
            sink("record", (tag, record))
        first_seg = key.split(b"/", 1)[0]
        group = (tag, first_seg)
        keep = False
        if group_counts.get(group, 0) < PER_GROUP:
            group_counts[group] = group_counts.get(group, 0) + 1
            keep = True
        doi = None
        if (
            conf_selected < LINKED_CONF
            and tag == b"inproceedings"
            and key.startswith(b"conf/")
            and len(AUTHOR_RE.findall(record)) >= 2
        ):
            m = DOI_EE_RE.search(record)
            if m:
                conf_selected += 1
                keep = True
                doi = html.unescape(m.group(1).decode("latin-1"))
        if keep:
            selected.append(record)
            if doi is not None and doi.lower() not in seen_dois:
                seen_dois.add(doi.lower())
                dois.append(doi)

    def handle_line(line: bytes):
        """Process one physical line. The real file writes `</rec><nextrec ...>` on ONE line, so
        a line that closes the open record may also carry the start of the next record."""
        nonlocal in_dblp, cur_lines, cur_tag, cur_key
        if not in_dblp:
            if line.rstrip() == b"<dblp>":
                in_dblp = True
                if sink is not None:
                    sink("header", b"\n".join(header_lines) + b"\n")
            else:
                header_lines.append(line)
            return
        if cur_lines is None:
            m = START_RE.match(line)
            if not m:
                return  # `</dblp>` or anything outside a record
            cur_tag = m.group(1)
            km = KEY_RE.search(line)
            cur_key = km.group(1) if km else b""
            close = b"</" + cur_tag + b">"
            idx = line.find(close)
            if idx == -1:
                cur_lines = [line]
                return
            # Whole record on one physical line (not seen in DBLP, handled for safety).
            finish_record([line[: idx + len(close)]], cur_tag, cur_key)
            rest = line[idx + len(close):]
            if rest.strip():
                handle_line(rest)
            return
        close = b"</" + cur_tag + b">"
        if line.startswith(close):
            cur_lines.append(close)
            finished, tag, key = cur_lines, cur_tag, cur_key
            cur_lines = None
            finish_record(finished, tag, key)
            rest = line[len(close):]
            if rest.strip():
                handle_line(rest)
            return
        cur_lines.append(line)

    def consume(data: bytes, final: bool):
        nonlocal pending
        pending += data
        lines = pending.split(b"\n")
        pending = lines.pop()  # trailing partial line stays pending (dropped at stream end)
        for line in lines:
            handle_line(line)

    for chunk in fetch_range(max_bytes):
        bytes_read += len(chunk)
        range_hash.update(chunk)
        try:
            consume(decomp.decompress(chunk), False)
        except zlib.error as err:
            counters["stream_decompress_error"] = True
            raise sc.DatasetScriptError(f"gzip stream error inside the range: {err}")
    # The range ends mid-stream by design: any record still open is incomplete and dropped.
    counters["groups"] = len(group_counts)
    counters["records_selected"] = len(selected)
    counters["linked_conf_records_selected"] = conf_selected
    counters["dois_written"] = len(dois)
    counters["compressed_bytes_read"] = bytes_read
    return (
        b"\n".join(header_lines) + b"\n",
        selected,
        dois,
        counters,
        range_hash.hexdigest(),
    )


def build_outputs(max_bytes: int):
    header, records, dois, counters, range_sha = derive(max_bytes)
    xml = header + b"<dblp>\n" + b"".join(records) + b"</dblp>\n"
    doi_bytes = ("\n".join(dois) + "\n").encode("ascii")
    return xml, doi_bytes, counters, range_sha


def provenance_for(max_bytes, xml, doi_bytes, counters, range_sha, retrieval_date, outputs):
    return {
        "source_dataset": "dblp",
        "source_version": PIN["release"],
        "input_path": PIN["url"],
        "input_byte_range": f"0-{max_bytes - 1}",
        "input_range_sha256": range_sha,
        "input_total_bytes": PIN["expected_total_bytes"],
        "input_official_md5": PIN["official_md5"],
        "rule_version": RULE_VERSION,
        "selection_rule": SELECTION_RULE.format(n=max_bytes, g=PER_GROUP, c=LINKED_CONF),
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_dblp_sample.py",
        "output_paths": [sc.rel(p) for p in outputs],
        "output_sha256": {
            sc.rel(outputs[0]): sc.sha256_bytes(xml),
            sc.rel(outputs[1]): sc.sha256_bytes(doi_bytes),
        },
        "counters": counters,
    }


EXTRACT_RULE_VERSION = "dblp-head-extract/1"
EXTRACT_DIR = sc.CACHE_DIR / "dblp" / "extract"


def run_extract(max_bytes: int, retrieval_date: str, refresh: bool) -> int:
    """Write EVERY complete record of the first max_bytes compressed bytes (not committed).

    Intended for the integrated functional run (README minimum: 100,000 DBLP works). The output
    lives under datasets/.cache/ and is uploaded to S3 by storage tooling, never to git."""
    stem = f"dblp-{PIN['release']}-head-{max_bytes}"
    out = EXTRACT_DIR / f"{stem}.xml"
    prov_path = EXTRACT_DIR / f"{stem}.provenance.json"
    if not refresh and sc.outputs_match_provenance(prov_path, [out]):
        sc.log("[dblp-extract] output matches provenance; nothing to do (offline)")
        return 0
    EXTRACT_DIR.mkdir(parents=True, exist_ok=True)
    tmp = out.with_name(out.name + ".tmp")
    digest = hashlib.sha256()
    per_tag = {}
    written = {"bytes": 0}
    with open(tmp, "wb") as fh:
        def emit(data: bytes):
            fh.write(data)
            digest.update(data)
            written["bytes"] += len(data)

        def sink(event, payload):
            if event == "header":
                emit(payload + b"<dblp>\n")
            else:
                tag, record = payload
                per_tag[tag.decode()] = per_tag.get(tag.decode(), 0) + 1
                emit(record)
        try:
            _, _, _, counters, range_sha = derive(max_bytes, sink=sink)
        except sc.DatasetScriptError as err:
            fh.close()
            tmp.unlink()
            sc.fail(str(err))
        emit(b"</dblp>\n")
    import os
    os.replace(tmp, out)
    works_types = ("article", "inproceedings", "proceedings", "book", "incollection",
                   "phdthesis", "mastersthesis")
    counters["records_by_element"] = dict(sorted(per_tag.items()))
    counters["publication_records"] = sum(per_tag.get(t, 0) for t in works_types)
    counters["bytes_written"] = written["bytes"]
    prov = {
        "source_dataset": "dblp",
        "source_version": PIN["release"],
        "input_path": PIN["url"],
        "input_byte_range": f"0-{max_bytes - 1}",
        "input_range_sha256": range_sha,
        "input_total_bytes": PIN["expected_total_bytes"],
        "input_official_md5": PIN["official_md5"],
        "rule_version": EXTRACT_RULE_VERSION,
        "selection_rule": f"Every complete record in the first {max_bytes} compressed bytes of the "
                          "pinned release, stream order, same line normalisation as dblp-head-sample/1. "
                          "publication_records counts article, inproceedings, proceedings, book, "
                          "incollection, phdthesis, mastersthesis.",
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_dblp_sample.py --extract",
        "output_paths": [sc.rel(out)],
        "output_sha256": {sc.rel(out): digest.hexdigest()},
        "counters": counters,
    }
    sc.write_provenance(prov_path, prov)
    sc.log(f"[dblp-extract] wrote {sc.rel(out)} sha256={digest.hexdigest()} counters={counters}")
    return 0


def ensure_dtd(dry_run: bool) -> str:
    """Fetch the pinned DTD (13 KB, CC0) unless the committed copy already matches."""
    path = DTD_DIR / PIN["dtd_name"]
    if path.exists() and hashlib.md5(path.read_bytes()).hexdigest() == PIN["dtd_official_md5"]:
        return "unchanged"
    if dry_run:
        return f"would fetch {PIN['dtd_url']} (<= 65536 bytes)"
    _, _, body = sc.http_get(PIN["dtd_url"], max_bytes=65536)
    if hashlib.md5(body).hexdigest() != PIN["dtd_official_md5"]:
        raise sc.DatasetScriptError("DTD md5 differs from the md5 published by Dagstuhl")
    sc.write_bytes_if_changed(path, body)
    return "written"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--max-bytes", type=int, default=DEFAULT_MAX_BYTES,
                    help=f"compressed bytes to read (default {DEFAULT_MAX_BYTES}, ceiling {CEILING_MAX_BYTES})")
    ap.add_argument("--refresh", action="store_true", help="re-derive from the network and rewrite")
    ap.add_argument("--verify", action="store_true",
                    help="re-derive from the network and compare with committed files; write nothing")
    ap.add_argument("--extract", action="store_true",
                    help="write ALL complete records of the bounded prefix to datasets/.cache/dblp/extract/ "
                         "(not committed); for the integrated functional run")
    ap.add_argument("--dry-run", action="store_true", help="print the plan; no network, no writes")
    ap.add_argument("--retrieval-date", default=None, help="YYYY-MM-DD (default: today, local)")
    args = ap.parse_args(argv)

    try:
        max_bytes = sc.require_within(args.max_bytes, 1 << 20, CEILING_MAX_BYTES, "--max-bytes")
    except sc.DatasetScriptError as err:
        sc.fail(str(err))
    xml_path = SAMPLE_DIR / f"{STEM}.xml"
    doi_path = SAMPLE_DIR / f"{STEM}-dois.txt"
    prov_path = SAMPLE_DIR / f"{STEM}.provenance.json"
    outputs = [xml_path, doi_path]

    sc.log(f"[dblp] pinned release {PIN['release']} ({PIN['expected_total_bytes']} bytes); "
           f"bounded read: first {max_bytes} compressed bytes only")
    if args.extract and not args.dry_run:
        return run_extract(max_bytes, args.retrieval_date or sc.today_local(), args.refresh)
    if args.dry_run:
        mode = "extract (cache, not committed)" if args.extract else "sample"
        sc.log(f"[dblp] dry-run ({mode}): would GET {PIN['url']} with Range bytes=0-{max_bytes - 1}")
        sc.log(f"[dblp] dry-run: would write {[sc.rel(p) for p in outputs]} + {sc.rel(prov_path)}")
        sc.log(f"[dblp] dry-run: DTD {ensure_dtd(True)}")
        return 0

    try:
        if not (args.refresh or args.verify) and sc.outputs_match_provenance(prov_path, outputs):
            sc.log("[dblp] committed outputs match provenance; nothing to do (offline)")
            sc.log(f"[dblp] dtd: {ensure_dtd(False)}")
            return 0
        xml, doi_bytes, counters, range_sha = build_outputs(max_bytes)
    except sc.DatasetScriptError as err:
        sc.fail(str(err))

    sc.log(f"[dblp] derived xml sha256={sc.sha256_bytes(xml)} bytes={len(xml)}; "
           f"counters={counters}")
    if args.verify:
        same_xml = xml_path.exists() and xml_path.read_bytes() == xml
        same_doi = doi_path.exists() and doi_path.read_bytes() == doi_bytes
        sc.log(f"[dblp] verify: xml identical={same_xml} dois identical={same_doi}")
        return 0 if (same_xml and same_doi) else 1

    retrieval_date = args.retrieval_date or sc.today_local()
    changed = [sc.write_bytes_if_changed(xml_path, xml), sc.write_bytes_if_changed(doi_path, doi_bytes)]
    prov = provenance_for(max_bytes, xml, doi_bytes, counters, range_sha, retrieval_date, outputs)
    prov_changed = sc.write_provenance(prov_path, prov)
    sc.log(f"[dblp] wrote xml={changed[0]} dois={changed[1]} provenance={prov_changed}")
    sc.log(f"[dblp] dtd: {ensure_dtd(False)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
