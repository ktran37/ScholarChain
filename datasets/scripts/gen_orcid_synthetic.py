#!/usr/bin/env python3
"""Generate the SYNTHETIC ORCID sample (no network, no real personal data).

Why synthetic: the ORCID Public Data File is dedicated to the public domain under CC0 1.0, but
the Public Data File Use Policy states that the waiver does not cover the privacy and publicity
rights of the individuals in the records, and asks users to respect them. ScholarChain therefore
commits NO real ORCID record. These three records are invented; they follow the ORCID record 3.0
summary XML shape and are validated against the official XSD pinned in
datasets/schemas/orcid/xsd-pins.json.

Synthetic markers (deliberate, so a synthetic value can never be mistaken for real data):
  * ORCID iDs start with 9999- and carry a valid ISO 7064 11,2 check digit, so they pass format
    checks. NOT-OBSERVED: ORCID does not document a reserved range; 9999-... is outside every
    iD observed in the OpenAlex and Crossref samples. Treat as an assumption.
  * Names are placeholders (Synthetica, Placeholder, Example); organizations are "Synthetic ...".
  * DOIs use the non-numeric prefix `10.SYNTHETIC`, which can never be registered; they exist to
    exercise DOI normalisation and rejection paths, NOT to link to any real work.
  * The records intentionally do not reference any real DBLP, OpenAlex or Crossref work, so a
    synthetic person can never be matched to a real paper.

Shape coverage: current and ended employment, credit name and other names, a work shared by two
iDs (same DOI), a work without any external identifier (title-only linkage), a work whose DOI is
non-resolvable.

Run:  python3 -I datasets/scripts/gen_orcid_synthetic.py [--validate] [--dry-run]
  --validate  restores the pinned XSDs (fetch_orcid_xsd.py logic) and runs xmllint --schema.
"""

from __future__ import annotations

import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path
from xml.sax.saxutils import escape

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

RULE_VERSION = "orcid-synthetic/2"
OUT_DIR = sc.SAMPLES_DIR / "orcid"
PROV_PATH = OUT_DIR / "orcid-synthetic-sample.provenance.json"
STAMP = "2026-01-01T00:00:00.000Z"
NS = (
    'xmlns:record="http://www.orcid.org/ns/record" '
    'xmlns:common="http://www.orcid.org/ns/common" '
    'xmlns:person="http://www.orcid.org/ns/person" '
    'xmlns:personal-details="http://www.orcid.org/ns/personal-details" '
    'xmlns:other-name="http://www.orcid.org/ns/other-name" '
    'xmlns:activities="http://www.orcid.org/ns/activities" '
    'xmlns:employment="http://www.orcid.org/ns/employment" '
    'xmlns:work="http://www.orcid.org/ns/work" '
    'xmlns:email="http://www.orcid.org/ns/email"'
)

ORGS = {
    "A": {"name": "Synthetic University A", "city": "Chicago", "region": "IL", "country": "US"},
    "B": {"name": "Synthetic Institute B", "city": "Berlin", "region": None, "country": "DE"},
}
W_GRAPH = {"code": 201, "title": "Synthetic Graph Partitioning for Example Workloads",
           "type": "conference-paper", "year": 2019, "venue": "Proceedings of a Synthetic Conference",
           "doi": "10.SYNTHETIC/scholarchain-orcid-0001"}
W_WINDOWS = {"code": 202, "title": "A Synthetic Study of Coauthorship Windows",
             "type": "journal-article", "year": 2022, "venue": "Journal of Synthetic Examples",
             "doi": "10.SYNTHETIC/scholarchain-orcid-0002"}
W_VARIANTS = {"code": 203, "title": "Synthetic Name Variants in Bibliographic Records",
              "type": "preprint", "year": 2025, "venue": None,
              "doi": "10.SYNTHETIC/scholarchain-orcid-0003"}
W_NOID = {"code": 204, "title": "A Synthetic Title Without Any Identifier",
          "type": "journal-article", "year": 2021, "venue": "Journal of Synthetic Examples",
          "doi": None}

RECORDS = [
    {"orcid": "9999-0000-0000-0000", "given": "Ada", "family": "Synthetica",
     "credit": "A. Synthetica", "others": ["Ada B. Synthetica"],
     "employments": [{"code": 101, "org": "A", "role": "Professor",
                      "dept": "Department of Computer Science", "start": 2015, "end": None}],
     "works": [dict(W_GRAPH), dict(W_WINDOWS, code=202)]},
    {"orcid": "9999-0000-0000-0019", "given": "Bao", "family": "Placeholder",
     "credit": None, "others": [],
     "employments": [{"code": 101, "org": "B", "role": "Research Scientist", "dept": None,
                      "start": 2018, "end": 2023},
                     {"code": 102, "org": "A", "role": "Assistant Professor",
                      "dept": "Department of Computer Science", "start": 2023, "end": None}],
     "works": [dict(W_WINDOWS, code=201)]},
    {"orcid": "9999-0000-0000-0027", "given": "Chidi", "family": "Example",
     "credit": None, "others": ["C. Example", "Chidi E. Example"],
     "employments": [],
     "works": [dict(W_VARIANTS, code=201), dict(W_NOID, code=202)]},
]


def check_digit(base15: str) -> str:
    """ISO 7064 MOD 11-2 over the first 15 digits of an ORCID iD."""
    total = 0
    for ch in base15:
        total = (total + int(ch)) * 2
    result = (12 - total % 11) % 11
    return "X" if result == 10 else str(result)


def assert_valid_orcid(orcid: str) -> None:
    digits = orcid.replace("-", "")
    if len(digits) != 16 or check_digit(digits[:15]) != digits[15]:
        raise sc.DatasetScriptError(f"invalid ORCID check digit: {orcid}")


def source_block(orcid: str, indent: str) -> str:
    return (
        f"{indent}<common:source>\n"
        f"{indent}  <common:source-orcid>\n"
        f"{indent}    <common:uri>https://orcid.org/{orcid}</common:uri>\n"
        f"{indent}    <common:path>{orcid}</common:path>\n"
        f"{indent}    <common:host>orcid.org</common:host>\n"
        f"{indent}  </common:source-orcid>\n"
        f"{indent}  <common:source-name>SYNTHETIC</common:source-name>\n"
        f"{indent}</common:source>\n"
    )


def external_ids(doi, indent: str) -> str:
    if not doi:
        return f"{indent}<common:external-ids/>\n"
    return (
        f"{indent}<common:external-ids>\n"
        f"{indent}  <common:external-id>\n"
        f"{indent}    <common:external-id-type>doi</common:external-id-type>\n"
        f"{indent}    <common:external-id-value>{escape(doi)}</common:external-id-value>\n"
        f"{indent}    <common:external-id-relationship>self</common:external-id-relationship>\n"
        f"{indent}  </common:external-id>\n"
        f"{indent}</common:external-ids>\n"
    )


def render(rec) -> str:
    o = rec["orcid"]
    out = [
        '<?xml version="1.0" encoding="UTF-8"?>\n',
        "<!-- SYNTHETIC ORCID record for ScholarChain tests. Not a real person, iD, organization, "
        "or DOI. -->\n",
        f'<record:record path="/{o}" {NS}>\n',
        "  <common:orcid-identifier>\n"
        f"    <common:uri>https://orcid.org/{o}</common:uri>\n"
        f"    <common:path>{o}</common:path>\n"
        "    <common:host>orcid.org</common:host>\n"
        "  </common:orcid-identifier>\n",
        f'  <person:person path="/{o}/person">\n',
        f"    <common:last-modified-date>{STAMP}</common:last-modified-date>\n",
        f'    <person:name visibility="public" path="/{o}/personal-details">\n',
        f"      <common:created-date>{STAMP}</common:created-date>\n",
        f"      <common:last-modified-date>{STAMP}</common:last-modified-date>\n",
        f"      <personal-details:given-names>{escape(rec['given'])}</personal-details:given-names>\n",
        f"      <personal-details:family-name>{escape(rec['family'])}</personal-details:family-name>\n",
    ]
    if rec["credit"]:
        out.append(f"      <personal-details:credit-name>{escape(rec['credit'])}</personal-details:credit-name>\n")
    out.append("    </person:name>\n")
    out.append(f'    <other-name:other-names path="/{o}/other-names">\n')
    for i, name in enumerate(rec["others"], start=1):
        out.append(f'      <other-name:other-name visibility="public" put-code="{i}" display-index="{i}">\n')
        out.append(f"        <common:created-date>{STAMP}</common:created-date>\n")
        out.append(f"        <common:last-modified-date>{STAMP}</common:last-modified-date>\n")
        out.append(source_block(o, "        ").rstrip("\n") + "\n")
        out.append(f"        <other-name:content>{escape(name)}</other-name:content>\n")
        out.append("      </other-name:other-name>\n")
    out.append("    </other-name:other-names>\n")
    # The record 3.0 XSD requires an <emails> element; synthetic records publish no address.
    out.append(f'    <email:emails path="/{o}/email"/>\n')
    out.append("  </person:person>\n")
    out.append(f'  <activities:activities-summary path="/{o}/activities">\n')
    out.append(f'    <activities:employments path="/{o}/employments">\n')
    for i, emp in enumerate(rec["employments"], start=1):
        org = ORGS[emp["org"]]
        out.append("      <activities:affiliation-group>\n")
        out.append("        <common:external-ids/>\n")
        out.append(f'        <employment:employment-summary put-code="{emp["code"]}" visibility="public" display-index="{i}">\n')
        out.append(f"          <common:created-date>{STAMP}</common:created-date>\n")
        out.append(f"          <common:last-modified-date>{STAMP}</common:last-modified-date>\n")
        out.append(source_block(o, "          "))
        if emp["dept"]:
            out.append(f"          <common:department-name>{escape(emp['dept'])}</common:department-name>\n")
        out.append(f"          <common:role-title>{escape(emp['role'])}</common:role-title>\n")
        out.append(f"          <common:start-date><common:year>{emp['start']}</common:year></common:start-date>\n")
        if emp["end"]:
            out.append(f"          <common:end-date><common:year>{emp['end']}</common:year></common:end-date>\n")
        out.append("          <common:organization>\n")
        out.append(f"            <common:name>{escape(org['name'])}</common:name>\n")
        out.append("            <common:address>\n")
        out.append(f"              <common:city>{escape(org['city'])}</common:city>\n")
        if org["region"]:
            out.append(f"              <common:region>{escape(org['region'])}</common:region>\n")
        out.append(f"              <common:country>{org['country']}</common:country>\n")
        out.append("            </common:address>\n")
        out.append("          </common:organization>\n")
        out.append("        </employment:employment-summary>\n")
        out.append("      </activities:affiliation-group>\n")
    out.append("    </activities:employments>\n")
    out.append(f'    <activities:works path="/{o}/works">\n')
    for i, w in enumerate(rec["works"], start=1):
        out.append("      <activities:group>\n")
        out.append(external_ids(w["doi"], "        "))
        out.append(f'        <work:work-summary put-code="{w["code"]}" path="/{o}/work/{w["code"]}" visibility="public" display-index="{i}">\n')
        out.append(f"          <common:created-date>{STAMP}</common:created-date>\n")
        out.append(f"          <common:last-modified-date>{STAMP}</common:last-modified-date>\n")
        out.append(source_block(o, "          "))
        out.append(f"          <work:title><common:title>{escape(w['title'])}</common:title></work:title>\n")
        out.append(external_ids(w["doi"], "          "))
        out.append(f"          <work:type>{w['type']}</work:type>\n")
        out.append(f"          <common:publication-date><common:year>{w['year']}</common:year></common:publication-date>\n")
        if w["venue"]:
            out.append(f"          <work:journal-title>{escape(w['venue'])}</work:journal-title>\n")
        out.append("        </work:work-summary>\n")
        out.append("      </activities:group>\n")
    out.append("    </activities:works>\n")
    out.append("  </activities:activities-summary>\n")
    out.append("</record:record>\n")
    return "".join(out)


def build():
    files = {}
    counters = {"records_written": 0, "employments_written": 0, "works_written": 0,
                "works_with_doi": 0, "works_without_external_id": 0}
    for rec in RECORDS:
        assert_valid_orcid(rec["orcid"])
        name = f"orcid-synthetic-{rec['orcid']}.xml"
        files[name] = render(rec).encode("utf-8")
        counters["records_written"] += 1
        counters["employments_written"] += len(rec["employments"])
        counters["works_written"] += len(rec["works"])
        counters["works_with_doi"] += sum(1 for w in rec["works"] if w["doi"])
        counters["works_without_external_id"] += sum(1 for w in rec["works"] if not w["doi"])
    return files, counters


def validate(paths) -> int:
    xmllint = shutil.which("xmllint")
    if not xmllint:
        sc.log("[orcid-synthetic] xmllint not found; schema validation SKIPPED (NOT-OBSERVED)")
        return 0
    pins = json.loads((sc.SCHEMAS_DIR / "orcid" / "xsd-pins.json").read_text(encoding="utf-8"))
    xsd_dir = sc.CACHE_DIR / "orcid" / f"xsd-{pins['upstream_commit'][:8]}"
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    import fetch_orcid_xsd  # noqa: E402  (our own trusted script, same directory)
    fetch_orcid_xsd.restore(pins)
    root = xsd_dir / pins["root_schema"]
    bad = 0
    for p in paths:
        res = subprocess.run([xmllint, "--noout", "--schema", str(root), str(p)],
                             capture_output=True, text=True)
        status = "valid" if res.returncode == 0 else "INVALID"
        sc.log(f"[orcid-synthetic] xsd {status}: {sc.rel(p)}")
        if res.returncode != 0:
            bad += 1
            sc.log((res.stdout + res.stderr)[:2000])
    return 1 if bad else 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--validate", action="store_true", help="validate against the pinned XSD (needs xmllint)")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--retrieval-date", default=None, help="accepted for symmetry; unused (no source)")
    args = ap.parse_args(argv)
    try:
        files, counters = build()
    except sc.DatasetScriptError as err:
        sc.fail(str(err))
    sc.log(f"[orcid-synthetic] bounded: offline, {len(files)} records, no network")
    paths = [OUT_DIR / name for name in sorted(files)]
    if args.dry_run:
        sc.log(f"[orcid-synthetic] dry-run: would write {[sc.rel(p) for p in paths]}")
        return 0
    changed = [sc.write_bytes_if_changed(OUT_DIR / n, files[n]) for n in sorted(files)]
    prov = {
        "source_dataset": "orcid",
        "source_version": "SYNTHETIC (no real ORCID data); shape follows ORCID record 3.0 XSDs "
                          "pinned in datasets/schemas/orcid/xsd-pins.json",
        "synthetic": True,
        "synthetic_reason": "The ORCID Public Data File Use Policy keeps the privacy and publicity "
                            "rights of individuals outside the CC0 waiver; no real record is committed.",
        "input_path": "none (generated offline by datasets/scripts/gen_orcid_synthetic.py)",
        "rule_version": RULE_VERSION,
        "selection_rule": "Fixed list of 3 invented researchers; deterministic output; "
                          "iDs 9999-0000-0000-0000/-0019/-0027 with valid ISO 7064 11,2 check digits.",
        "script": "datasets/scripts/gen_orcid_synthetic.py",
        "output_paths": [sc.rel(p) for p in paths],
        "output_sha256": {sc.rel(OUT_DIR / n): sc.sha256_bytes(files[n]) for n in sorted(files)},
        "counters": counters,
    }
    pchanged = sc.write_provenance(PROV_PATH, prov)
    sc.log(f"[orcid-synthetic] wrote files changed={changed} provenance changed={pchanged}")
    if args.validate:
        return validate(paths)
    return 0


if __name__ == "__main__":
    sys.exit(main())
