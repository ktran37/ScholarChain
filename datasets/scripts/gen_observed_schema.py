#!/usr/bin/env python3
"""Derive an observed-field inventory from the committed samples (offline, deterministic).

Writes datasets/schemas/<dataset>/observed-fields.json:
  * dblp      : per record element (article, inproceedings, ...) the attributes and child
                elements seen, with the number of records containing each and total occurrences;
  * openalex  : JSON path inventory (works and authors), `[]` marks array items, depth <= 3;
  * crossref  : JSON path inventory, depth <= 3;
  * orcid     : element path inventory over the synthetic XML records.
Counts describe the SAMPLE only; they are field-availability evidence for parser authors, not
dataset-wide statistics. The inventory records the sha256 of every input so it can be checked.

Run:  python3 -I datasets/scripts/gen_observed_schema.py [--dry-run]
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

RULE_VERSION = "observed-fields/1"
MAX_DEPTH = 3
START_RE = re.compile(
    rb"^<(article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data)([ >].*)$"
)
CHILD_RE = re.compile(rb"^<([A-Za-z][\w-]*)((?:\s+[\w-]+=\"[^\"]*\")*)\s*/?>")
ATTR_RE = re.compile(rb"([\w-]+)=\"")


def json_type(value) -> str:
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "boolean"
    if isinstance(value, int):
        return "integer"
    if isinstance(value, float):
        return "number"
    if isinstance(value, str):
        return "string"
    if isinstance(value, list):
        return "array"
    return "object"


def walk_json(value, path, depth, seen_types, record_paths):
    t = json_type(value)
    seen_types[path].add(t)
    record_paths.add(path)
    if depth >= MAX_DEPTH:
        return
    if isinstance(value, dict):
        for k, v in value.items():
            walk_json(v, f"{path}.{k}" if path else k, depth + 1, seen_types, record_paths)
    elif isinstance(value, list):
        for item in value:
            walk_json(item, f"{path}[]", depth + 1, seen_types, record_paths)


def json_inventory(path: Path):
    types = defaultdict(set)
    present = Counter()
    n = 0
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        n += 1
        record_paths = set()
        obj = json.loads(line)
        for k, v in obj.items():
            walk_json(v, k, 1, types, record_paths)
        present.update(record_paths)
    return {
        "input": sc.rel(path),
        "input_sha256": sc.sha256_file(path),
        "records": n,
        "max_depth": MAX_DEPTH,
        "paths": {
            p: {"records_with_path": present[p], "json_types": sorted(types[p])}
            for p in sorted(present)
        },
    }


def dblp_inventory(path: Path):
    data = path.read_bytes()
    records = defaultdict(lambda: {"records": 0, "attributes": Counter(), "children": defaultdict(
        lambda: {"records_with": 0, "occurrences": 0, "attributes": Counter()})})
    cur_tag, cur_children = None, None
    for raw in data.split(b"\n"):
        m = START_RE.match(raw)
        if m and cur_tag is None:
            cur_tag = m.group(1).decode()
            info = records[cur_tag]
            info["records"] += 1
            for a in ATTR_RE.findall(m.group(2)):
                info["attributes"][a.decode()] += 1
            cur_children = Counter()
            continue
        if cur_tag is None:
            continue
        if raw.startswith(b"</" + cur_tag.encode() + b">"):
            info = records[cur_tag]
            for child, count in cur_children.items():
                info["children"][child]["records_with"] += 1
                info["children"][child]["occurrences"] += count
            cur_tag = None
            continue
        c = CHILD_RE.match(raw)
        if c:
            name = c.group(1).decode()
            cur_children[name] += 1
            for a in ATTR_RE.findall(c.group(2)):
                records[cur_tag]["children"][name]["attributes"][a.decode()] += 1
    out = {}
    for tag in sorted(records):
        info = records[tag]
        out[tag] = {
            "records": info["records"],
            "attributes": dict(sorted(info["attributes"].items())),
            "children": {
                c: {
                    "records_with": v["records_with"],
                    "occurrences": v["occurrences"],
                    "attributes_seen": dict(sorted(v["attributes"].items())),
                }
                for c, v in sorted(info["children"].items())
            },
        }
    return {"input": sc.rel(path), "input_sha256": sc.sha256_file(path), "record_elements": out}


def orcid_inventory(paths):
    counts = Counter()
    files = []

    def local(tag):
        return tag.rsplit("}", 1)[-1]

    def walk(el, prefix):
        here = f"{prefix}/{local(el.tag)}"
        counts[here] += 1
        for a in sorted(el.attrib):
            counts[f"{here}@{local(a)}"] += 1
        for child in el:
            walk(child, here)

    for p in paths:
        walk(ET.parse(p).getroot(), "")
        files.append({"input": sc.rel(p), "input_sha256": sc.sha256_file(p)})
    return {"inputs": files, "element_paths": dict(sorted(counts.items()))}


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args(argv)
    S = sc.SAMPLES_DIR
    jobs = {
        "dblp": lambda: dblp_inventory(S / "dblp" / "dblp-2026-11-01-sample.xml"),
        "openalex": lambda: {
            "works": json_inventory(S / "openalex" / "openalex-works-sample.jsonl"),
            "authors": json_inventory(S / "openalex" / "openalex-authors-sample.jsonl"),
        },
        "crossref": lambda: {"works": json_inventory(S / "crossref" / "crossref-works-sample.jsonl")},
        "orcid": lambda: orcid_inventory(sorted((S / "orcid").glob("orcid-synthetic-*.xml"))),
    }
    for name, job in jobs.items():
        out = sc.SCHEMAS_DIR / name / "observed-fields.json"
        sc.log(f"[observed-schema] {name} -> {sc.rel(out)}")
        if args.dry_run:
            continue
        doc = {"dataset": name, "rule_version": RULE_VERSION,
               "scope": "fields observed in the committed SAMPLE only; not dataset-wide statistics",
               "inventory": job()}
        sc.write_bytes_if_changed(out, sc.canonical_json_bytes(doc))
    return 0


if __name__ == "__main__":
    sys.exit(main())
