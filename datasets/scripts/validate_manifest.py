#!/usr/bin/env python3
"""Validate datasets/dataset-manifest.yaml (stdlib only, offline, deterministic).

Checks, in order (each prints PASS or FAIL lines; exit status 0 only if nothing failed):
  1. parse        the manifest parses (restricted YAML subset, see parse_yaml);
  2. fields       every dataset entry has every field required by the README Dataset manifest
                  section plus the dataset-engineer law-10 fields (analytical role, linkage keys);
  3. selection    DBLP plus at least 3 enrichment datasets are selected and implemented;
  4. not-observed every NOT-OBSERVED marker carries a reason;
  5. samples      every referenced sample exists; sha256, byte size and record count match the
                  file; each size is within the stated per-file and per-dataset bound and within
                  the repository bound; provenance sidecars exist and agree; no unlisted file hides
                  under datasets/samples/; redaction invariants hold; synthetic-only is enforced;
  6. schema       schema notes, observed-field inventories and reference files exist, hashes match;
  7. commands     every script named in a manifest command exists and knows the flags used, and
                  every command carries a '# OFFLINE' or '# NETWORK' label;
  8. bounds       no script defaults to a full-corpus download (static AST/text checks);
  9. linkage      the OpenAlex and Crossref provenance point at the committed DBLP DOI order file.
Optional:  --xml-checks (xmllint DTD/XSD validation, needs xmllint and the cached XSDs),
           --cross-check-ruby (compare the parse with Ruby Psych), --self-test (mutation tests of
           this validator), --print-samples (print sha256/bytes/records for every sample file).

Run:  python3 -I datasets/scripts/validate_manifest.py
"""

from __future__ import annotations

import argparse
import ast
import copy
import json
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

SCRIPT_DIR = Path(__file__).resolve().parent
DATASETS_DIR = SCRIPT_DIR.parent
REPO_ROOT = DATASETS_DIR.parent
DEFAULT_MANIFEST = DATASETS_DIR / "dataset-manifest.yaml"

MAX_BYTES_DEFAULT_CEILING = 16 * 1024 * 1024   # a byte-bound option may not default above 16 MiB
MAX_COUNT_DEFAULT_CEILING = 100                # a count-bound option may not default above 100
# Modules allowed to call urlopen or build_opener directly. build_opener is detected since
# P15-WO-03a; fetch_crossref_author_retry.py (P5-WO-36, human-approved, its own no-redirect
# opener) already used it and was not visible to the urlopen-only rule before.
# fetch_orcid_public_records.py (P17-LATE-04a) needs its own no-redirect, no-retry opener because
# sc_common.http_get retries on 429 and 503; it refuses every network run without the
# human-written approval record docs/agent-runs/phase-17/human-gate-orcid-real-subset.md.
URLOPEN_ALLOWED_IN = {"sc_common.py", "fetch_dblp_sample.py", "fetch_crossref_author_retry.py",
                      "fetch_orcid_public_records.py"}
SUBPROCESS_ALLOWED_IN = {"gen_orcid_synthetic.py", "validate_manifest.py"}


# --------------------------------------------------------------------------------------
# Restricted YAML subset parser
# --------------------------------------------------------------------------------------
class YamlError(ValueError):
    pass


_KEY_RE = re.compile(r"^([A-Za-z_][\w.\-]*):(?:\s+(.*))?$")
_INT_RE = re.compile(r"^-?\d+$")


def _scan_double_quoted(text: str, line_no: int) -> Tuple[str, str]:
    """Return (decoded string, remainder) for a leading double-quoted scalar."""
    i = 1
    while i < len(text):
        if text[i] == "\\":
            i += 2
            continue
        if text[i] == '"':
            try:
                value = json.loads(text[: i + 1])
            except ValueError as err:
                raise YamlError(f"line {line_no}: bad escape in double-quoted string: {err}")
            return value, text[i + 1:]
        i += 1
    raise YamlError(f"line {line_no}: unterminated double-quoted string")


def _parse_scalar(text: str, line_no: int) -> Any:
    text = text.strip()
    if text.startswith('"'):
        value, rest = _scan_double_quoted(text, line_no)
        rest = rest.strip()
        if rest and not rest.startswith("#"):
            raise YamlError(f"line {line_no}: text after closing quote: {rest[:30]!r}")
        return value
    if text.startswith("'"):
        out, i = [], 1
        while i < len(text):
            if text[i] == "'":
                if i + 1 < len(text) and text[i + 1] == "'":
                    out.append("'")
                    i += 2
                    continue
                rest = text[i + 1:].strip()
                if rest and not rest.startswith("#"):
                    raise YamlError(f"line {line_no}: text after closing quote")
                return "".join(out)
            out.append(text[i])
            i += 1
        raise YamlError(f"line {line_no}: unterminated single-quoted string")
    if text in ("[]",):
        return []
    if text in ("{}",):
        return {}
    if text[:1] in "[{|>&*!%@`":
        raise YamlError(f"line {line_no}: unsupported YAML construct {text[:12]!r}")
    plain = re.split(r"\s#", text, maxsplit=1)[0].strip()
    if ": " in plain or plain.endswith(":"):
        raise YamlError(f"line {line_no}: plain scalar contains ': ' (quote it)")
    if plain in ("true", "false"):
        return plain == "true"
    if plain in ("null", "~", ""):
        return None
    if _INT_RE.match(plain):
        return int(plain)
    return plain


def parse_yaml(text: str) -> Any:
    lines: List[List[Any]] = []
    for no, raw in enumerate(text.split("\n"), start=1):
        lead = raw[: len(raw) - len(raw.lstrip())]
        if "\t" in lead:
            raise YamlError(f"line {no}: tab in indentation")
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        lines.append([indent, raw[indent:].rstrip(), no])
    pos = [0]

    def is_seq(content: str) -> bool:
        return content == "-" or content.startswith("- ")

    def parse_node(indent: int) -> Any:
        return parse_seq(indent) if is_seq(lines[pos[0]][1]) else parse_map(indent)

    def parse_map(indent: int) -> Dict[str, Any]:
        result: Dict[str, Any] = {}
        while pos[0] < len(lines):
            ind, content, no = lines[pos[0]]
            if ind < indent:
                break
            if ind > indent:
                raise YamlError(f"line {no}: unexpected indentation")
            if is_seq(content):
                break
            m = _KEY_RE.match(content)
            if not m:
                raise YamlError(f"line {no}: expected 'key: value', got {content[:40]!r}")
            key, rest = m.group(1), (m.group(2) or "")
            if key in result:
                raise YamlError(f"line {no}: duplicate key {key!r}")
            pos[0] += 1
            if rest.strip() == "" or rest.strip().startswith("#"):
                if pos[0] < len(lines) and lines[pos[0]][0] > indent:
                    result[key] = parse_node(lines[pos[0]][0])
                elif pos[0] < len(lines) and lines[pos[0]][0] == indent and is_seq(lines[pos[0]][1]):
                    result[key] = parse_seq(indent)
                else:
                    result[key] = None
            else:
                result[key] = _parse_scalar(rest, no)
        return result

    def parse_seq(indent: int) -> List[Any]:
        items: List[Any] = []
        while pos[0] < len(lines):
            ind, content, no = lines[pos[0]]
            if ind != indent or not is_seq(content):
                break
            rest = content[1:].lstrip(" ")
            if rest == "":
                pos[0] += 1
                if pos[0] < len(lines) and lines[pos[0]][0] > indent:
                    items.append(parse_node(lines[pos[0]][0]))
                else:
                    items.append(None)
            elif not rest.startswith(('"', "'")) and _KEY_RE.match(rest):
                offset = indent + (len(content) - len(rest))
                lines[pos[0]] = [offset, rest, no]
                items.append(parse_map(offset))
            else:
                pos[0] += 1
                items.append(_parse_scalar(rest, no))
        return items

    if not lines:
        raise YamlError("empty document")
    root = parse_node(lines[0][0])
    if pos[0] != len(lines):
        raise YamlError(f"line {lines[pos[0]][2]}: content not consumed (bad structure)")
    return root


def ruby_parse(path: Path) -> Any:
    ruby = shutil.which("ruby")
    if not ruby:
        raise RuntimeError("ruby not found")
    code = "require 'yaml'; require 'json'; puts JSON.generate(YAML.safe_load(File.read(ARGV[0])))"
    out = subprocess.run([ruby, "-e", code, str(path)], capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr[:500])
    return json.loads(out.stdout)


# --------------------------------------------------------------------------------------
# Validation
# --------------------------------------------------------------------------------------
class Report:
    """Collects check results. States: PASS, FAIL, SKIP (a requested check that could not run) and
    NOT-RUN (a check that was not requested). A SKIP is never a pass: finalize() turns skips into a
    failure unless --allow-skip is given."""

    def __init__(self) -> None:
        self.errors: List[str] = []
        self.lines: List[str] = []
        self.skips: List[str] = []
        self.not_run: List[str] = []
        self.events: List[str] = []
        self.current = ""

    def section(self, name: str) -> None:
        self.current = name

    def fail(self, message: str) -> None:
        text = f"[{self.current}] {message}"
        self.errors.append(text)
        self.events.append(f"FAIL {text}")

    def ok(self, message: str) -> None:
        text = f"PASS [{self.current}] {message}"
        self.lines.append(text)
        self.events.append(text)

    def skip(self, message: str) -> None:
        text = f"SKIP [{self.current}] {message}"
        self.skips.append(text)
        self.events.append(text)

    def note_not_run(self, message: str) -> None:
        text = f"NOT-RUN [{self.current}] {message}"
        self.not_run.append(text)
        self.events.append(text)

    def finalize(self, allow_skip: bool) -> None:
        if self.skips and not allow_skip:
            self.section("skipped")
            self.fail(f"{len(self.skips)} requested check(s) were SKIPPED, not passed; install the missing "
                      "tool or restore the cache, or pass --allow-skip to accept the gap explicitly")


def get_path(obj: Any, dotted: str) -> Any:
    cur = obj
    for part in dotted.split("."):
        if not isinstance(cur, dict) or part not in cur:
            return KeyError
        cur = cur[part]
    return cur


REQUIRED_SCALARS = [
    "name", "purpose", "analytical_role", "owning_agent", "source_type_id",
    "source.official_url", "license.name", "license.sample_redistribution",
    "snapshot.snapshot_date", "snapshot.retrieval_date", "snapshot.staleness",
    "retrieval.script", "retrieval.default_bound", "format.file_format", "format.compression",
    "size.expected_source_bytes", "size.expected_total_records", "size.observed_sample_bytes",
    "s3.raw_prefix", "integrity.policy", "schema.version", "schema.notes",
    "subset_rule.sample", "subset_rule.integrated_run", "update_strategy",
]
REQUIRED_LISTS = [
    "source.documentation_urls", "license.evidence_urls", "retrieval.commands",
    "linkage_fields", "privacy", "limitations", "validation.commands", "integrity.samples",
    "evidence.captured", "evidence.webfetch_summary_only",
]
REQUIRED_MAPS = ["integrity.upstream", "integrity.sample_limits"]
URL_FIELDS = ["source.official_url"]
SHA_RE = re.compile(r"^[0-9a-f]{64}$")
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
NOT_OBSERVED_OK = re.compile(r"NOT-OBSERVED:\s*\S[^\n]{9,}")


def walk_strings(obj: Any, path: str = ""):
    if isinstance(obj, str):
        yield path, obj
    elif isinstance(obj, dict):
        for k, v in obj.items():
            yield from walk_strings(v, f"{path}.{k}" if path else k)
    elif isinstance(obj, list):
        for i, v in enumerate(obj):
            yield from walk_strings(v, f"{path}[{i}]")


def sha256_file(path: Path) -> str:
    import hashlib
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for block in iter(lambda: fh.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


XML_START = re.compile(
    rb"^<(?:article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data)[ >]",
    re.M,
)


def count_records(path: Path, unit: str) -> int:
    data = path.read_bytes()
    if unit == "xml-record-element":
        return len(XML_START.findall(data))
    if unit == "jsonl-line":
        n = 0
        for line in data.decode("utf-8").splitlines():
            if line.strip():
                if not isinstance(json.loads(line), dict):
                    raise ValueError("JSONL line is not an object")
                n += 1
        return n
    if unit == "text-line":
        return sum(1 for line in data.decode("utf-8").splitlines() if line.strip())
    if unit == "xml-file":
        ET.fromstring(data)  # well-formedness
        return 1
    if unit == "json-document":
        json.loads(data.decode("utf-8"))
        return 1
    raise ValueError(f"unknown record_unit {unit!r}")


def check_fields(rep: Report, manifest: Dict[str, Any]) -> None:
    rep.section("fields")
    for top in ("manifest_version", "owning_agent", "s3", "selection", "datasets", "repository_sample_limits",
                "repository_evidence_limits", "evidence_index"):
        if top not in manifest:
            rep.fail(f"top-level field {top!r} missing")
    if manifest.get("manifest_version") != 1:
        rep.fail("manifest_version must be 1")
    datasets = manifest.get("datasets") or {}
    if not isinstance(datasets, dict) or not datasets:
        rep.fail("no datasets")
        return
    for key, entry in datasets.items():
        before = len(rep.errors)
        if not isinstance(entry, dict):
            rep.fail(f"{key}: entry is not a mapping")
            continue
        for dotted in REQUIRED_SCALARS:
            v = get_path(entry, dotted)
            if v is KeyError or v is None or (isinstance(v, str) and not v.strip()):
                rep.fail(f"{key}: required field {dotted!r} missing or empty")
        for dotted in REQUIRED_LISTS:
            v = get_path(entry, dotted)
            if v is KeyError or not isinstance(v, list) or not v:
                rep.fail(f"{key}: required list {dotted!r} missing or empty")
        for dotted in REQUIRED_MAPS:
            v = get_path(entry, dotted)
            if v is KeyError or not isinstance(v, dict) or not v:
                rep.fail(f"{key}: required mapping {dotted!r} missing or empty")
        for dotted in URL_FIELDS:
            v = get_path(entry, dotted)
            if isinstance(v, str) and not v.startswith(("http://", "https://", "s3://")):
                rep.fail(f"{key}: {dotted} is not a URL")
        for url in (get_path(entry, "source.documentation_urls") if isinstance(get_path(entry, "source.documentation_urls"), list) else []):
            if not isinstance(url, str) or not url.startswith(("http://", "https://")):
                rep.fail(f"{key}: documentation url not http(s): {url!r}")
        if entry.get("source_type_id") != key:
            rep.fail(f"{key}: source_type_id {entry.get('source_type_id')!r} != key")
        if entry.get("owning_agent") != "dataset-engineer":
            rep.fail(f"{key}: owning_agent must be dataset-engineer")
        rd = get_path(entry, "snapshot.retrieval_date")
        if isinstance(rd, str) and not DATE_RE.match(rd):
            rep.fail(f"{key}: snapshot.retrieval_date {rd!r} is not YYYY-MM-DD")
        if get_path(entry, "retrieval.full_corpus_default") is not False:
            rep.fail(f"{key}: retrieval.full_corpus_default must be false")
        rp = get_path(entry, "s3.raw_prefix")
        if isinstance(rp, str) and (rp.startswith("s3://") or not rp.endswith("/") or not rp.startswith(key + "/")):
            rep.fail(f"{key}: s3.raw_prefix must be '{key}/.../' with no bucket name, got {rp!r}")
        for i, lf in enumerate(entry.get("linkage_fields") or []):
            if not (isinstance(lf, dict) and lf.get("field") and lf.get("source_location")):
                rep.fail(f"{key}: linkage_fields[{i}] needs field and source_location")
        red = get_path(entry, "license.sample_redistribution")
        if isinstance(red, str) and not red.startswith(("permitted", "synthetic-only", "not-committed")):
            rep.fail(f"{key}: license.sample_redistribution must start with permitted, synthetic-only or not-committed")
        if len(rep.errors) == before:
            rep.ok(f"{key}: all required fields present")


def check_selection(rep: Report, manifest: Dict[str, Any]) -> None:
    rep.section("selection")
    sel = (manifest.get("selection") or {}).get("selected") or []
    datasets = manifest.get("datasets") or {}
    for s in sel:
        if s not in datasets:
            rep.fail(f"selected dataset {s!r} has no entry")
    if "dblp" not in sel:
        rep.fail("dblp (mandatory) is not selected")
    elif datasets.get("dblp", {}).get("required") is not True:
        rep.fail("dblp entry must have required: true")
    enrichment = [s for s in sel if s != "dblp"]
    if len(enrichment) < 3:
        rep.fail(f"only {len(enrichment)} enrichment datasets selected; need at least 3")
    for s in enrichment:
        e = datasets.get(s, {})
        if not (e.get("selected") is True and e.get("integrity", {}).get("samples")):
            rep.fail(f"{s}: selected but not implemented (needs selected: true and committed samples)")
    for key, e in datasets.items():
        if key not in sel:
            rep.fail(f"{key}: has an entry but is not in selection.selected")
    if not any("selection" in x for x in rep.errors):
        rep.ok(f"dblp + {len(enrichment)} enrichment datasets selected and implemented: {sel}")


def check_not_observed(rep: Report, manifest: Dict[str, Any]) -> None:
    rep.section("not-observed")
    total = 0
    for path, s in walk_strings(manifest):
        if "NOT-OBSERVED" in s:
            total += 1
            for part in re.split(r"(?=NOT-OBSERVED)", s):
                if part.startswith("NOT-OBSERVED") and not NOT_OBSERVED_OK.match(part):
                    rep.fail(f"{path}: NOT-OBSERVED without a reason")
    rep.ok(f"{total} NOT-OBSERVED markers, each with a reason" if not rep.errors else f"{total} markers scanned")


def check_samples(rep: Report, manifest: Dict[str, Any], root: Path) -> None:
    rep.section("samples")
    limits = manifest.get("repository_sample_limits") or {}
    repo_file = limits.get("max_file_bytes")
    repo_total = limits.get("max_total_sample_bytes")
    if not isinstance(repo_file, int) or not isinstance(repo_total, int):
        rep.fail("repository_sample_limits.max_file_bytes and max_total_sample_bytes must be integers")
        return
    listed: set = set()
    grand_total = 0
    for key, entry in (manifest.get("datasets") or {}).items():
        samples = (entry.get("integrity") or {}).get("samples") or []
        sl = (entry.get("integrity") or {}).get("sample_limits") or {}
        max_file, max_total = sl.get("max_file_bytes"), sl.get("max_total_bytes")
        if not isinstance(max_file, int) or not isinstance(max_total, int):
            rep.fail(f"{key}: sample_limits must hold integer max_file_bytes and max_total_bytes")
            continue
        if max_file > repo_file:
            rep.fail(f"{key}: max_file_bytes {max_file} exceeds the repository bound {repo_file}")
        total = 0
        before = len(rep.errors)
        redistribution = (entry.get("license") or {}).get("sample_redistribution", "")
        for s in samples:
            if not isinstance(s, dict):
                rep.fail(f"{key}: sample entry is not a mapping")
                continue
            rel_path = s.get("path", "")
            path = root / rel_path
            listed.add(Path(rel_path).as_posix())
            if not rel_path.startswith("samples/"):
                rep.fail(f"{key}: sample path {rel_path!r} must be under samples/")
            if not path.is_file():
                rep.fail(f"{key}: sample file missing: {rel_path}")
                continue
            sha = s.get("sha256")
            if not isinstance(sha, str) or not SHA_RE.match(sha):
                rep.fail(f"{key}: {rel_path}: sha256 must be 64 hex characters (NOT-OBSERVED is not allowed here)")
            elif sha256_file(path) != sha:
                rep.fail(f"{key}: {rel_path}: sha256 mismatch (manifest {sha[:12]}..., file {sha256_file(path)[:12]}...)")
            size = path.stat().st_size
            if s.get("bytes") != size:
                rep.fail(f"{key}: {rel_path}: bytes mismatch (manifest {s.get('bytes')}, file {size})")
            try:
                n = count_records(path, s.get("record_unit", ""))
                if s.get("records") != n:
                    rep.fail(f"{key}: {rel_path}: record count mismatch (manifest {s.get('records')}, file {n})")
            except (ValueError, ET.ParseError, UnicodeDecodeError) as err:
                rep.fail(f"{key}: {rel_path}: cannot count records: {err}")
            if size > max_file:
                rep.fail(f"{key}: {rel_path}: {size} bytes exceeds max_file_bytes {max_file}")
            if size > repo_file:
                rep.fail(f"{key}: {rel_path}: {size} bytes exceeds the repository bound {repo_file}")
            total += size
            prov_rel = s.get("provenance")
            prov_path = root / prov_rel if prov_rel else None
            if not prov_path or not prov_path.is_file():
                rep.fail(f"{key}: {rel_path}: provenance sidecar missing ({prov_rel})")
            else:
                listed.add(Path(prov_rel).as_posix())
                try:
                    prov = json.loads(prov_path.read_text(encoding="utf-8"))
                except ValueError:
                    rep.fail(f"{key}: {prov_rel}: not valid JSON")
                    continue
                for field in ("source_dataset", "rule_version", "output_sha256", "counters", "input_path", "source_version"):
                    if field not in prov:
                        rep.fail(f"{key}: {prov_rel}: provenance field {field!r} missing")
                if prov.get("source_dataset") != key:
                    rep.fail(f"{key}: {prov_rel}: source_dataset is {prov.get('source_dataset')!r}")
                recorded = (prov.get("output_sha256") or {}).get("datasets/" + rel_path)
                if recorded != sha:
                    rep.fail(f"{key}: {rel_path}: provenance output_sha256 ({str(recorded)[:12]}) != manifest sha256")
                if redistribution.startswith("synthetic-only"):
                    if s.get("kind") == "sample":
                        rep.fail(f"{key}: license is synthetic-only but {rel_path} is kind 'sample'")
                    if s.get("kind") == "synthetic-sample" and prov.get("synthetic") is not True:
                        rep.fail(f"{key}: {rel_path}: synthetic sample whose provenance lacks synthetic: true")
                for field in prov.get("redactions") or []:
                    if path.suffix == ".jsonl":
                        for line in path.read_text(encoding="utf-8").splitlines():
                            if line.strip() and json.loads(line).get(field) is not None:
                                rep.fail(f"{key}: {rel_path}: redacted field {field!r} is present")
                                break
        if total > max_total:
            rep.fail(f"{key}: sample bytes {total} exceed max_total_bytes {max_total}")
        if (entry.get("size") or {}).get("observed_sample_bytes") != total:
            rep.fail(f"{key}: size.observed_sample_bytes {(entry.get('size') or {}).get('observed_sample_bytes')} != sum of samples {total}")
        grand_total += total
        if len(rep.errors) == before:
            rep.ok(f"{key}: {len(samples)} sample files verified, {total} bytes (bound {max_total})")
    if grand_total > repo_total:
        rep.fail(f"all samples total {grand_total} bytes, over the repository bound {repo_total}")
    samples_dir = root / "samples"
    if samples_dir.is_dir():
        for p in sorted(samples_dir.rglob("*")):
            if p.is_file() and p.relative_to(root).as_posix() not in listed:
                rep.fail(f"unlisted file under samples/ (not validated): {p.relative_to(root).as_posix()}")
    if not rep.errors or all(not e.startswith("[samples]") for e in rep.errors):
        rep.ok(f"all dataset samples total {grand_total} bytes (repository bound {repo_total})")


def check_schema(rep: Report, manifest: Dict[str, Any], root: Path) -> None:
    rep.section("schema")
    for key, entry in (manifest.get("datasets") or {}).items():
        sch = entry.get("schema") or {}
        before = len(rep.errors)
        for field in ("notes", "observed_fields"):
            rel_path = sch.get(field)
            if rel_path and not (root / rel_path).is_file():
                rep.fail(f"{key}: schema.{field} file missing: {rel_path}")
        for ref in sch.get("reference_files") or []:
            p = root / ref.get("path", "")
            if not p.is_file():
                rep.fail(f"{key}: reference file missing: {ref.get('path')}")
            elif sha256_file(p) != ref.get("sha256"):
                rep.fail(f"{key}: reference file sha256 mismatch: {ref.get('path')}")
        if len(rep.errors) == before:
            rep.ok(f"{key}: schema notes, observed fields and {len(sch.get('reference_files') or [])} reference files verified")


# Every manifest command ends with a shell comment that says whether it can touch the network:
# '# OFFLINE ...' or '# NETWORK ...' (a NETWORK command needs a human approval to run).
COMMAND_LABEL_RE = re.compile(r"\s#\s(OFFLINE|NETWORK)\b")


def script_flags(text: str) -> set:
    return set(re.findall(r"""["'](--[a-z][a-z0-9-]*)["']""", text))


def check_commands(rep: Report, manifest: Dict[str, Any], scripts_dir: Path) -> None:
    rep.section("commands")
    for key, entry in (manifest.get("datasets") or {}).items():
        before = len(rep.errors)
        script = (entry.get("retrieval") or {}).get("script")
        if script and not (scripts_dir.parent / script).is_file():
            rep.fail(f"{key}: retrieval.script not found: {script}")
        cmds = list((entry.get("retrieval") or {}).get("commands") or []) + list((entry.get("validation") or {}).get("commands") or [])
        for cmd in cmds:
            if not isinstance(cmd, str):
                rep.fail(f"{key}: command is not a string")
                continue
            if not COMMAND_LABEL_RE.search(cmd):
                rep.fail(f"{key}: command has no '# OFFLINE' or '# NETWORK' label: {cmd}")
            for m in re.finditer(r"datasets/scripts/([A-Za-z0-9_]+\.py)((?:\s+--[a-z][a-z0-9-]*(?:\s+[0-9A-Za-z./_-]+)?)*)", cmd):
                sp = scripts_dir / m.group(1)
                if not sp.is_file():
                    rep.fail(f"{key}: command names a missing script: {m.group(1)}")
                    continue
                flags = set(re.findall(r"--[a-z][a-z0-9-]*", m.group(2)))
                known = script_flags(sp.read_text(encoding="utf-8"))
                for f in sorted(flags - known):
                    rep.fail(f"{key}: {m.group(1)} does not define {f} (used in: {cmd})")
        if len(rep.errors) == before:
            rep.ok(f"{key}: {len(cmds)} commands reference existing scripts and defined flags")


def _const_int(node: ast.AST, consts: Dict[str, int]) -> Optional[int]:
    try:
        if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
            return int(node.value)
        if isinstance(node, ast.Name):
            return consts.get(node.id)
        if isinstance(node, ast.BinOp):
            left, right = _const_int(node.left, consts), _const_int(node.right, consts)
            if left is None or right is None:
                return None
            if isinstance(node.op, ast.Mult):
                return left * right
            if isinstance(node.op, ast.Add):
                return left + right
            if isinstance(node.op, ast.Pow):
                return left ** right
            if isinstance(node.op, ast.LShift):
                return left << right
    except (TypeError, ValueError):
        return None
    return None


def check_bounds(rep: Report, manifest: Dict[str, Any], scripts_dir: Path) -> None:
    rep.section("bounds")
    scripts = sorted(scripts_dir.rglob("*.py"))
    fetchers = 0
    for sp in scripts:
        text = sp.read_text(encoding="utf-8")
        try:
            tree = ast.parse(text)
        except SyntaxError as err:
            rep.fail(f"{sp.name}: syntax error: {err}")
            continue
        consts: Dict[str, int] = {}
        for node in tree.body:
            if isinstance(node, ast.Assign) and len(node.targets) == 1 and isinstance(node.targets[0], ast.Name):
                v = _const_int(node.value, consts)
                if v is not None:
                    consts[node.targets[0].id] = v
        uses_network = False
        for node in ast.walk(tree):
            if isinstance(node, ast.Call):
                fname = node.func.attr if isinstance(node.func, ast.Attribute) else getattr(node.func, "id", "")
                if fname == "http_get":
                    uses_network = True
                    if not any(k.arg == "max_bytes" for k in node.keywords):
                        rep.fail(f"{sp.name}:{node.lineno}: http_get call without an explicit max_bytes")
                if fname in ("urlopen", "build_opener"):
                    uses_network = True
                    if sp.name not in URLOPEN_ALLOWED_IN:
                        rep.fail(f"{sp.name}:{node.lineno}: {fname} outside the allowed modules")
                if fname in ("urlretrieve", "system", "popen"):
                    rep.fail(f"{sp.name}:{node.lineno}: forbidden call {fname}")
                if fname == "add_argument" and node.args and isinstance(node.args[0], ast.Constant):
                    opt = str(node.args[0].value)
                    if opt.startswith("--max"):
                        default = next((k.value for k in node.keywords if k.arg == "default"), None)
                        if default is None:
                            rep.fail(f"{sp.name}:{node.lineno}: {opt} has no explicit default")
                            continue
                        val = _const_int(default, consts)
                        ceiling = MAX_BYTES_DEFAULT_CEILING if "bytes" in opt else MAX_COUNT_DEFAULT_CEILING
                        if val is None:
                            rep.fail(f"{sp.name}:{node.lineno}: cannot resolve the default of {opt}")
                        elif val > ceiling:
                            rep.fail(f"{sp.name}:{node.lineno}: {opt} default {val} exceeds {ceiling}")
        # Downloaders are not allowed: no subprocess outside the two trusted modules, and those
        # may never pass a downloader program name as a literal argument.
        imports_subprocess = any(
            (isinstance(n, ast.Import) and any(a.name == "subprocess" for a in n.names))
            or (isinstance(n, ast.ImportFrom) and n.module == "subprocess")
            for n in ast.walk(tree)
        )
        if imports_subprocess and sp.name not in SUBPROCESS_ALLOWED_IN:
            rep.fail(f"{sp.name}: imports subprocess (not allowed in this module)")
        for node in ast.walk(tree):
            if (isinstance(node, ast.Constant) and node.value in ("curl", "wget", "aws")
                    and sp.name != "validate_manifest.py"):  # the checker names them to forbid them
                rep.fail(f"{sp.name}:{node.lineno}: downloader program name {node.value!r} as a literal")
        if uses_network and sp.name not in ("sc_common.py",):
            fetchers += 1
            if "--dry-run" not in script_flags(text):
                rep.fail(f"{sp.name}: network script without a --dry-run flag")
        if sp.name == "fetch_dblp_sample.py":
            for needle in ('"Range"', "206", "CEILING_MAX_BYTES"):
                if needle not in text:
                    rep.fail(f"{sp.name}: missing safeguard text {needle}")
    for sh in sorted(scripts_dir.glob("*.sh")):
        for n, line in enumerate(sh.read_text(encoding="utf-8").splitlines(), 1):
            code = line.split("#", 1)[0]
            if re.search(r"--(refresh|extract)\b", code):
                rep.fail(f"{sh.name}:{n}: default shell workflow passes {re.search(r'--(refresh|extract)', code).group(0)}")
            if re.search(r"\b(curl|wget|aws)\b", code):
                rep.fail(f"{sh.name}:{n}: shell workflow calls a downloader directly")
    for key, entry in (manifest.get("datasets") or {}).items():
        if (entry.get("retrieval") or {}).get("full_corpus_default") is not False:
            rep.fail(f"{key}: full_corpus_default is not false")
    if not any(e.startswith("[bounds]") for e in rep.errors):
        rep.ok(f"{len(scripts)} python scripts checked statically: every http_get has max_bytes, "
               f"{fetchers} network scripts have --dry-run, every --max-* default is within bounds, "
               "no downloader call in shell, no full_corpus_default")


def check_linkage(rep: Report, root: Path) -> None:
    rep.section("linkage")
    order = root / "samples/dblp/dblp-2026-11-01-sample-dois.txt"
    if not order.is_file():
        rep.fail("DBLP DOI order file missing")
        return
    want = sha256_file(order)
    for rel_path in ("samples/openalex/openalex-works-sample.provenance.json", "samples/crossref/crossref-works-sample.provenance.json"):
        p = root / rel_path
        if not p.is_file():
            continue
        prov = json.loads(p.read_text(encoding="utf-8"))
        if prov.get("input_order_file_sha256") != want:
            rep.fail(f"{rel_path}: input_order_file_sha256 does not match the committed DBLP DOI order file")
    if not any(e.startswith("[linkage]") for e in rep.errors):
        rep.ok("OpenAlex and Crossref provenance reference the committed DBLP DOI order file by sha256")


_AUTO = object()


# Every xmllint call starts with these: --nonet forbids fetching a DTD or XSD over the network, so
# the XML checks are offline by construction (the schemas come from schemas/ and .cache/ only).
XMLLINT_BASE_ARGS = ("--nonet", "--noout")


def check_xml(rep: Report, root: Path, xmllint: Any = _AUTO, cache_root: Optional[Path] = None) -> None:
    """DTD check of the DBLP sample and XSD check of the synthetic ORCID records.

    `xmllint` and `cache_root` can be injected so the self-test can exercise the skip paths. A check
    that cannot run is reported as SKIP, never as PASS."""
    rep.section("xml")
    if xmllint is _AUTO:
        xmllint = shutil.which("xmllint")
    cache = cache_root if cache_root is not None else root / ".cache"
    if not xmllint:
        rep.skip("xmllint not found: the DBLP DTD validation was NOT performed")
        rep.skip("xmllint not found: the ORCID XSD validation was NOT performed")
        return
    r = subprocess.run([xmllint, *XMLLINT_BASE_ARGS, "--valid", "--path", str(root / "schemas/dblp"),
                        str(root / "samples/dblp/dblp-2026-11-01-sample.xml")], capture_output=True, text=True)
    if r.returncode == 0:
        rep.ok("DBLP sample is valid against dblp-2023-06-28.dtd")
    else:
        rep.fail("DBLP sample fails DTD validation: " + (r.stderr or r.stdout)[:300])
    pins = json.loads((root / "schemas/orcid/xsd-pins.json").read_text(encoding="utf-8"))
    xsd = cache / "orcid" / f"xsd-{pins['upstream_commit'][:8]}" / pins["root_schema"]
    if not xsd.is_file():
        rep.skip("pinned ORCID XSD is not in the cache: the XSD validation was NOT performed "
                 "(run: python3 -I datasets/scripts/fetch_orcid_xsd.py, which needs network, 25 files, about 140 KB)")
        return
    for p in sorted((root / "samples/orcid").glob("orcid-synthetic-*.xml")):
        r = subprocess.run([xmllint, *XMLLINT_BASE_ARGS, "--schema", str(xsd), str(p)], capture_output=True, text=True)
        if r.returncode == 0:
            rep.ok(f"{p.name} validates against the pinned ORCID record-3.0 XSD")
        else:
            rep.fail(f"{p.name} fails XSD validation: " + (r.stderr or r.stdout)[:300])



# --------------------------------------------------------------------------------------
# Evidence index, tree completeness, contact-address rules
# --------------------------------------------------------------------------------------
EV_TAG_RE = re.compile(r"\[ev:([a-z0-9-]+)\]")
UTC_RE = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$")
IGNORED_NAMES = {".DS_Store"}


def load_evidence_index(manifest: Dict[str, Any], root: Path):
    rel_path = manifest.get("evidence_index")
    if not isinstance(rel_path, str) or not (root / rel_path).is_file():
        return None, rel_path
    try:
        return json.loads((root / rel_path).read_text(encoding="utf-8")), rel_path
    except ValueError:
        return None, rel_path


def evidence_path(root: Path, entry: Dict[str, Any]) -> Path:
    f = entry.get("file", "")
    return root / f if f.startswith("samples/") else root / "evidence" / f


def check_evidence(rep: Report, manifest: Dict[str, Any], root: Path) -> None:
    rep.section("evidence")
    index, idx_rel = load_evidence_index(manifest, root)
    if index is None:
        rep.fail(f"evidence index {idx_rel!r} is missing or not valid JSON")
        return
    limits = manifest.get("repository_evidence_limits") or {}
    max_file, max_total = limits.get("max_file_bytes"), limits.get("max_total_bytes")
    if not isinstance(max_file, int) or not isinstance(max_total, int):
        rep.fail("repository_evidence_limits needs integer max_file_bytes and max_total_bytes")
        return
    ids: Dict[str, Dict[str, Any]] = {}
    total = (root / idx_rel).stat().st_size
    if total > max_file:
        rep.fail(f"{idx_rel}: {total} bytes exceeds max_file_bytes {max_file}")
    for e in index.get("entries") or []:
        eid = e.get("id", "")
        if not eid or eid in ids:
            rep.fail(f"evidence entry id missing or duplicated: {eid!r}")
            continue
        ids[eid] = e
        for field in ("dataset", "purpose", "url", "method", "retrieved_at_utc", "sha256", "bytes"):
            if field not in e:
                rep.fail(f"{eid}: field {field!r} missing")
        if not str(e.get("url", "")).startswith("https://"):
            rep.fail(f"{eid}: url must be https")
        if not UTC_RE.match(str(e.get("retrieved_at_utc", ""))):
            rep.fail(f"{eid}: retrieved_at_utc must be YYYY-MM-DDTHH:MM:SSZ")
        if not SHA_RE.match(str(e.get("sha256", ""))):
            rep.fail(f"{eid}: sha256 must be 64 hex characters")
        if e.get("stored", True):
            path = evidence_path(root, e)
            if not path.is_file():
                rep.fail(f"{eid}: evidence file missing: {e.get('file')}")
                continue
            size = path.stat().st_size
            if sha256_file(path) != e.get("sha256"):
                rep.fail(f"{eid}: sha256 mismatch for {e.get('file')}")
            if size != e.get("bytes"):
                rep.fail(f"{eid}: bytes mismatch for {e.get('file')} (index {e.get('bytes')}, file {size})")
            if not e.get("file", "").startswith("samples/"):
                total += size
                if size > max_file:
                    rep.fail(f"{eid}: {size} bytes exceeds max_file_bytes {max_file}")
        else:
            cmd = str(e.get("refetch_command", ""))
            if not cmd or e.get("url", "") not in cmd or "shasum" not in cmd:
                rep.fail(f"{eid}: a non-stored entry needs a refetch_command that names its URL and shasum")
    if total > max_total:
        rep.fail(f"evidence files total {total} bytes, over repository_evidence_limits.max_total_bytes {max_total}")
    cited: Dict[str, set] = {}
    for path, text in walk_strings(manifest):
        for tag in EV_TAG_RE.findall(text):
            if tag not in ids:
                rep.fail(f"{path}: cites unknown evidence id [ev:{tag}]")
            if path.startswith("datasets."):
                cited.setdefault(path.split(".")[1], set()).add(tag)
    datasets = manifest.get("datasets") or {}
    captured_all: set = set()
    for key, entry in datasets.items():
        ev = entry.get("evidence") or {}
        captured = ev.get("captured") or []
        for cid in captured:
            captured_all.add(cid)
            if cid not in ids:
                rep.fail(f"{key}: evidence.captured lists unknown id {cid!r}")
            elif ids[cid].get("dataset") != key:
                rep.fail(f"{key}: evidence {cid!r} belongs to dataset {ids[cid].get('dataset')!r}")
            if cid not in cited.get(key, set()):
                rep.fail(f"{key}: evidence {cid!r} is captured but never cited as [ev:{cid}] in the manifest")
        for tag in sorted(cited.get(key, set()) - set(captured)):
            rep.fail(f"{key}: cites [ev:{tag}] but it is not listed under evidence.captured")
        for i, w in enumerate(ev.get("webfetch_summary_only") or []):
            if not (isinstance(w, dict) and w.get("claim") and str(w.get("url", "")).startswith("https://")):
                rep.fail(f"{key}: evidence.webfetch_summary_only[{i}] needs claim and https url")
    for eid in ids:
        if eid not in captured_all:
            rep.fail(f"evidence entry {eid!r} is not captured by any dataset in the manifest")
    if not any(e.startswith("[evidence]") for e in rep.errors):
        rep.ok(f"{len(ids)} evidence entries verified (sha256, bytes, URL, UTC time); {sum(len(v) for v in cited.values())} "
               f"manifest citations resolve; evidence files total {total} bytes (bound {max_total})")


def check_tree(rep: Report, manifest: Dict[str, Any], root: Path) -> None:
    """No file may sit under datasets/ unaccounted for. samples/ is covered by check_samples; schemas/
    files must be referenced by a dataset's schema block; evidence/ files must be in the evidence
    index; scripts/ may hold .py and .sh only; .cache/ is untracked scratch and is not scanned;
    anything else is rejected."""
    rep.section("tree")
    refs: set = set()
    for entry in (manifest.get("datasets") or {}).values():
        sch = entry.get("schema") or {}
        for f in ("notes", "observed_fields"):
            if sch.get(f):
                refs.add(Path(sch[f]).as_posix())
        for r in sch.get("reference_files") or []:
            refs.add(Path(r.get("path", "")).as_posix())
    index, idx_rel = load_evidence_index(manifest, root)
    ev_files = {idx_rel} if idx_rel else set()
    for e in (index or {}).get("entries") or []:
        if e.get("stored", True) and not e.get("file", "").startswith("samples/"):
            ev_files.add("evidence/" + e.get("file", ""))
    ignored = 0
    for p in sorted(root.rglob("*")):
        if not p.is_file():
            continue
        rel_path = p.relative_to(root).as_posix()
        parts = rel_path.split("/")
        if parts[0] == ".cache":
            continue
        if p.name in IGNORED_NAMES or "__pycache__" in parts or p.suffix == ".pyc":
            ignored += 1
            continue
        top = parts[0]
        if rel_path == "dataset-manifest.yaml" or top == "samples":
            continue
        if top == "schemas":
            if rel_path not in refs:
                rep.fail(f"unlisted file under schemas/ (no dataset schema block references it): {rel_path}")
        elif top == "evidence":
            if rel_path not in ev_files:
                rep.fail(f"unlisted file under evidence/ (not in the evidence index): {rel_path}")
        elif top == "scripts":
            if p.suffix not in (".py", ".sh"):
                rep.fail(f"non-script file under scripts/: {rel_path}")
        else:
            rep.fail(f"unlisted file outside samples/, schemas/, evidence/, scripts/ and .cache/: {rel_path}")
    if not any(e.startswith("[tree]") for e in rep.errors):
        rep.ok(f"every file under datasets/ outside .cache is accounted for ({ignored} generated or OS files ignored)")


def _docstring_nodes(tree: ast.AST) -> set:
    ids = set()
    for node in ast.walk(tree):
        if isinstance(node, (ast.Module, ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
            body = node.body
            if body and isinstance(body[0], ast.Expr) and isinstance(body[0].value, ast.Constant) \
                    and isinstance(body[0].value.value, str):
                ids.add(id(body[0].value))
    return ids


def _called_name(call: ast.Call) -> str:
    f = call.func
    return f.attr if isinstance(f, ast.Attribute) else getattr(f, "id", "")


def check_contact_static(rep: Report, scripts_dir: Path) -> None:
    """The contact address may be read in exactly one module, used in exactly two functions, and
    must not reach User-Agent, scripts, logs or errors."""
    rep.section("contact-address")
    ENV = "SCHOLARCHAIN_CONTACT_EMAIL"
    before = len(rep.errors)
    for sp in sorted(scripts_dir.rglob("*.py")):
        if sp.name == "validate_manifest.py":
            continue
        tree = ast.parse(sp.read_text(encoding="utf-8"))
        docs = _docstring_nodes(tree)
        is_common = sp.name == "sc_common.py"

        class Visitor(ast.NodeVisitor):
            def __init__(self) -> None:
                self.stack: List[str] = []

            def visit_FunctionDef(self, node):  # noqa: N802
                self.stack.append(node.name)
                self.generic_visit(node)
                self.stack.pop()

            def visit_Call(self, node):  # noqa: N802
                if _called_name(node) == "contact_email":
                    inside = self.stack[-1] if self.stack else "<module>"
                    if not is_common or inside not in ("with_polite_mailto", "redact"):
                        rep.fail(f"{sp.name}:{node.lineno}: contact_email() called in {inside}; only sc_common.with_polite_mailto and sc_common.redact may")
                self.generic_visit(node)

            def visit_Name(self, node):  # noqa: N802
                if node.id == "CONTACT_ENV":
                    inside = self.stack[-1] if self.stack else "<module>"
                    if not is_common or (inside != "contact_email" and isinstance(node.ctx, ast.Load)):
                        rep.fail(f"{sp.name}:{node.lineno}: CONTACT_ENV used in {inside}; only sc_common.contact_email may read it")

            def visit_Constant(self, node):  # noqa: N802
                if isinstance(node.value, str) and id(node) not in docs:
                    if ENV in node.value and not is_common:
                        rep.fail(f"{sp.name}:{node.lineno}: reads {ENV} outside sc_common")
                    if "mailto" in node.value.lower() and not is_common:
                        rep.fail(f"{sp.name}:{node.lineno}: builds a mailto value outside sc_common")

        Visitor().visit(tree)
        if is_common:
            funcs = {n.name: n for n in ast.walk(tree) if isinstance(n, ast.FunctionDef)}
            ua = funcs.get("user_agent")
            if ua is None:
                rep.fail("sc_common.user_agent is missing")
            else:
                for n in ast.walk(ua):
                    names = {getattr(n, "id", None), getattr(n, "attr", None)}
                    if names & {"contact_email", "CONTACT_ENV", "environ", "getenv", "with_polite_mailto"}:
                        rep.fail("sc_common.user_agent must not touch the contact address or the environment")
            wp = funcs.get("with_polite_mailto")
            if wp is None or not any(getattr(n, "id", None) == "CROSSREF_HOST" for n in ast.walk(wp)):
                rep.fail("sc_common.with_polite_mailto must compare the host with CROSSREF_HOST")
            for fn in ("http_get", "http_head", "http_range_probe"):
                f = funcs.get(fn)
                if f is None or not any(isinstance(n, ast.Call) and _called_name(n) == "with_polite_mailto" for n in ast.walk(f)):
                    rep.fail(f"sc_common.{fn} must pass its URL through with_polite_mailto (single enforcement point)")
            for fn in ("log", "fail"):
                f = funcs.get(fn)
                if f is None or not any(isinstance(n, ast.Call) and _called_name(n) == "redact" for n in ast.walk(f)):
                    rep.fail(f"sc_common.{fn} must pass its message through redact")
            hg = funcs.get("http_get")
            if hg is not None and not any(isinstance(n, ast.Call) and _called_name(n) == "redact" for n in ast.walk(hg)):
                rep.fail("sc_common.http_get must redact its error text")
    if len(rep.errors) == before:
        rep.ok("contact address: read only in sc_common.contact_email, used only by with_polite_mailto and redact; "
               "user_agent, log, fail and http_get error text are clean; no other script builds a mailto value")


def check_contact_behavior(rep: Report, lib_dir: Path) -> None:
    """Run sc_common with a probe address in the environment and look at what leaves the process."""
    import http.server
    import importlib.util
    import os
    import threading
    rep.section("contact-address")
    probe = "probe-address@example.invalid"
    path = lib_dir / "sc_common.py"
    spec = importlib.util.spec_from_file_location("sc_common_probe", path)
    mod = importlib.util.module_from_spec(spec)
    saved = os.environ.get("SCHOLARCHAIN_CONTACT_EMAIL")
    os.environ["SCHOLARCHAIN_CONTACT_EMAIL"] = probe
    before = len(rep.errors)
    server = None
    try:
        spec.loader.exec_module(mod)
        if probe in mod.user_agent():
            rep.fail("User-Agent contains the contact address")
        for other in ("https://api.openalex.org/works?filter=x", "https://drops.dagstuhl.de/a.gz",
                      "https://api.figshare.com/v2/articles/1", "https://api.github.com/repos/o/r",
                      "https://doi.org/10.1/x", "https://openalex.s3.amazonaws.com/LICENSE.txt",
                      "https://api.crossref.org.evil.example/works/x", "https://evil.example/?h=api.crossref.org",
                      "http://api.crossref.org/works/x", "https://API.CROSSREF.ORG.evil.example/x"):
            if mod.with_polite_mailto(other) != other:
                rep.fail(f"with_polite_mailto changed a non-Crossref URL: {other}")
        cr = mod.with_polite_mailto("https://api.crossref.org/works/10.1/x")
        if cr != "https://api.crossref.org/works/10.1/x?mailto=probe-address%40example.invalid":
            rep.fail(f"Crossref URL not given the expected mailto parameter: {cr}")
        if not mod.with_polite_mailto("https://api.crossref.org/works?rows=1").endswith("&mailto=probe-address%40example.invalid"):
            rep.fail("Crossref URL with a query did not get &mailto=")
        leaked = mod.redact(f"GET {cr} failed: {probe} and probe-address%40example.invalid")
        if "probe-address" in leaked:
            rep.fail(f"redact left the address in error text: {leaked}")
        seen: Dict[str, str] = {}

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):  # noqa: N802
                seen["ua"] = self.headers.get("User-Agent", "")
                seen["path"] = self.path
                seen["headers"] = str(self.headers)
                self.send_response(200)
                self.send_header("Content-Length", "2")
                self.end_headers()
                self.wfile.write(b"ok")

            def log_message(self, *args):  # silence
                return

        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        mod.http_get(f"http://127.0.0.1:{server.server_address[1]}/works/x?y=1", max_bytes=100)
        if probe in seen.get("headers", "") or "probe-address" in seen.get("path", "") or "mailto" in seen.get("path", ""):
            rep.fail("a request to a non-Crossref host carried the contact address")
        os.environ.pop("SCHOLARCHAIN_CONTACT_EMAIL")
        if mod.with_polite_mailto("https://api.crossref.org/works/x") != "https://api.crossref.org/works/x":
            rep.fail("with_polite_mailto added a parameter although the variable is unset")
    except OSError as err:
        rep.skip(f"loopback request check could not run ({err}); the address rules were NOT tested end to end")
    except Exception as err:  # noqa: BLE001
        rep.fail(f"contact behavior check crashed: {err!r}")
    finally:
        if server is not None:
            server.shutdown()
            server.server_close()
        if saved is None:
            os.environ.pop("SCHOLARCHAIN_CONTACT_EMAIL", None)
        else:
            os.environ["SCHOLARCHAIN_CONTACT_EMAIL"] = saved
    if len(rep.errors) == before and not any("loopback" in x for x in rep.skips):
        rep.ok("contact address: never in the User-Agent; added only for https://api.crossref.org (10 lookalike or "
               "other hosts unchanged); redacted from error text; a real request to a loopback host carried none")


def validate(manifest: Dict[str, Any], root: Path, scripts_dir: Path, xml_checks: bool = False,
             allow_skip: bool = False, xmllint: Any = _AUTO, cache_root: Optional[Path] = None) -> Report:
    rep = Report()
    check_fields(rep, manifest)
    check_selection(rep, manifest)
    check_not_observed(rep, manifest)
    check_samples(rep, manifest, root)
    check_schema(rep, manifest, root)
    check_evidence(rep, manifest, root)
    check_tree(rep, manifest, root)
    check_commands(rep, manifest, scripts_dir)
    check_bounds(rep, manifest, scripts_dir)
    check_contact_static(rep, scripts_dir)
    check_contact_behavior(rep, scripts_dir / "lib")
    check_linkage(rep, root)
    if xml_checks:
        check_xml(rep, root, xmllint=xmllint, cache_root=cache_root)
    else:
        rep.section("xml")
        rep.note_not_run("XML validation (DBLP DTD, ORCID XSD) was NOT performed: --xml-checks was not given")
    rep.finalize(allow_skip)
    return rep


# --------------------------------------------------------------------------------------
# Self-test: the validator must FAIL on deliberately broken input
# --------------------------------------------------------------------------------------
def self_test(manifest: Dict[str, Any], root: Path, scripts_dir: Path) -> int:
    def mutate(fn):
        m = copy.deepcopy(manifest)
        fn(m)
        return m

    cases = [
        ("missing license block", lambda m: m["datasets"]["dblp"].pop("license"), "license.name"),
        ("missing linkage fields", lambda m: m["datasets"]["openalex"].pop("linkage_fields"), "linkage_fields"),
        ("wrong sample sha256", lambda m: m["datasets"]["crossref"]["integrity"]["samples"][0].__setitem__("sha256", "0" * 64), "sha256 mismatch"),
        ("NOT-OBSERVED as sample sha256", lambda m: m["datasets"]["crossref"]["integrity"]["samples"][0].__setitem__("sha256", "NOT-OBSERVED: nope nope nope"), "64 hex"),
        ("wrong record count", lambda m: m["datasets"]["openalex"]["integrity"]["samples"][0].__setitem__("records", 39), "record count mismatch"),
        ("wrong byte size", lambda m: m["datasets"]["dblp"]["integrity"]["samples"][0].__setitem__("bytes", 1), "bytes mismatch"),
        ("sample over per-file bound", lambda m: m["datasets"]["openalex"]["integrity"]["sample_limits"].__setitem__("max_file_bytes", 1000), "exceeds max_file_bytes"),
        ("dataset total over bound", lambda m: m["datasets"]["openalex"]["integrity"]["sample_limits"].__setitem__("max_total_bytes", 1000), "exceed max_total_bytes"),
        ("repository bound exceeded", lambda m: m["repository_sample_limits"].__setitem__("max_total_sample_bytes", 10), "repository bound"),
        ("missing sample file", lambda m: m["datasets"]["crossref"]["integrity"]["samples"][0].__setitem__("path", "samples/crossref/does-not-exist.jsonl"), "sample file missing"),
        ("NOT-OBSERVED without reason", lambda m: m["datasets"]["dblp"]["size"].__setitem__("expected_total_records", "NOT-OBSERVED"), "without a reason"),
        ("too few enrichment datasets", lambda m: m["selection"].__setitem__("selected", ["dblp", "openalex"]), "need at least 3"),
        ("full corpus default enabled", lambda m: m["datasets"]["dblp"]["retrieval"].__setitem__("full_corpus_default", True), "full_corpus_default"),
        ("bucket name in S3 prefix", lambda m: m["datasets"]["dblp"]["s3"].__setitem__("raw_prefix", "s3://some-bucket/dblp/"), "raw_prefix"),
        ("real sample under synthetic-only license", lambda m: m["datasets"]["orcid"]["integrity"]["samples"][0].__setitem__("kind", "sample"), "synthetic-only"),
        ("command with undefined flag", lambda m: m["datasets"]["dblp"]["retrieval"]["commands"].append("python3 -I datasets/scripts/fetch_dblp_sample.py --download-everything"), "does not define --download-everything"),
        ("reference file hash wrong", lambda m: m["datasets"]["dblp"]["schema"]["reference_files"][0].__setitem__("sha256", "1" * 64), "reference file sha256 mismatch"),
        ("command without a network label", lambda m: m["datasets"]["crossref"]["validation"]["commands"].append("python3 -I datasets/scripts/validate_manifest.py"), "no '# OFFLINE' or '# NETWORK' label"),
    ]
    failures = 0
    print("self-test: each mutation must make the validator report an error containing the keyword")
    for name, fn, keyword in cases:
        rep = validate(mutate(fn), root, scripts_dir)
        hit = any(keyword in e for e in rep.errors)
        print(f"  {'OK  ' if hit else 'MISS'} {name}: {len(rep.errors)} error(s), keyword {keyword!r} {'found' if hit else 'NOT found'}")
        failures += 0 if hit else 1
    # unmutated manifest must be clean (guards against a validator that rejects everything)
    base = validate(copy.deepcopy(manifest), root, scripts_dir)
    print(f"  {'OK  ' if not base.errors else 'MISS'} unmutated manifest: {len(base.errors)} error(s)")
    failures += 1 if base.errors else 0
    # static bound check against synthetic bad scripts
    with tempfile.TemporaryDirectory() as tmp:
        t = Path(tmp)
        (t / "bad_opener.py").write_text(
            "import urllib.request\nurllib.request.build_opener()\n", encoding="utf-8")
        (t / "bad_fetch.py").write_text(
            "import argparse\nimport sc_common as sc\nap=argparse.ArgumentParser()\n"
            "import subprocess\nap.add_argument('--max-bytes', type=int, default=10**12)\n"
            "sc.http_get('https://example.invalid/all.gz')\nsubprocess.run(['curl', 'x'])\n", encoding="utf-8")
        (t / "run.sh").write_text("#!/bin/sh\npython3 -I fetch.py --refresh\ncurl -O https://example.invalid/x\n", encoding="utf-8")
        rep = Report()
        check_bounds(rep, {"datasets": {}}, t)
        wanted = ["without an explicit max_bytes", "exceeds", "--dry-run", "--refresh", "downloader", "imports subprocess",
                  "build_opener outside the allowed modules"]
        for w in wanted:
            hit = any(w in e for e in rep.errors)
            print(f"  {'OK  ' if hit else 'MISS'} static bound check flags: {w}")
            failures += 0 if hit else 1
    failures += self_test_extra(manifest, root, scripts_dir)
    print(f"self-test result: {'PASS' if failures == 0 else 'FAIL'} ({failures} expectation(s) missed)")
    return 0 if failures == 0 else 1


def self_test_extra(manifest: Dict[str, Any], root: Path, scripts_dir: Path) -> int:
    """Cases for skipped checks, unlisted files, evidence integrity and the contact-address rules."""
    failures = 0

    def expect(name: str, hit: bool, detail: str = "") -> None:
        nonlocal failures
        print(f"  {'OK  ' if hit else 'MISS'} {name}{(': ' + detail) if detail else ''}")
        failures += 0 if hit else 1

    def tmp_root(mutator):
        t = Path(tempfile.mkdtemp(prefix="dsroot-"))
        dest = t / "datasets"
        shutil.copytree(root, dest, ignore=shutil.ignore_patterns(".cache", "__pycache__"))
        mutator(dest)
        return t, dest

    # ---- F13: skipped checks are not passes
    r = validate(copy.deepcopy(manifest), root, scripts_dir, xml_checks=True, xmllint=None)
    expect("xmllint missing + --xml-checks: two SKIP lines", len(r.skips) == 2, f"{len(r.skips)} skips")
    expect("xmllint missing + --xml-checks: validator FAILS (skipped)", any("SKIPPED" in e for e in r.errors))
    expect("xmllint missing: no PASS line claims XML validity", not any("[xml]" in l for l in r.lines))
    r = validate(copy.deepcopy(manifest), root, scripts_dir, xml_checks=True, xmllint=None, allow_skip=True)
    expect("xmllint missing + --allow-skip: no error but the skips are still counted", not r.errors and len(r.skips) == 2,
           f"{len(r.errors)} errors, {len(r.skips)} skips")
    empty_cache = Path(tempfile.mkdtemp(prefix="emptycache-"))
    r = validate(copy.deepcopy(manifest), root, scripts_dir, xml_checks=True, cache_root=empty_cache)
    expect("XSD cache absent + --xml-checks: SKIP for the XSD check", any("XSD" in x for x in r.skips))
    expect("XSD cache absent + --xml-checks: validator FAILS (skipped)", any("SKIPPED" in e for e in r.errors))
    r = validate(copy.deepcopy(manifest), root, scripts_dir, xml_checks=True, cache_root=empty_cache, allow_skip=True)
    expect("XSD cache absent + --allow-skip: no error", not r.errors, f"{len(r.errors)} errors")
    # ---- every xmllint invocation carries --nonet (recorded with a stand-in subprocess.run)
    calls = []
    real_run = subprocess.run
    fake_cache = Path(tempfile.mkdtemp(prefix="fakexsd-"))
    pins = json.loads((root / "schemas/orcid/xsd-pins.json").read_text(encoding="utf-8"))
    fake_xsd = fake_cache / "orcid" / f"xsd-{pins['upstream_commit'][:8]}" / pins["root_schema"]
    fake_xsd.parent.mkdir(parents=True)
    fake_xsd.write_text("<schema/>", encoding="utf-8")

    def recorder(argv, **kwargs):
        calls.append(list(argv))
        return subprocess.CompletedProcess(argv, 0, "", "")
    subprocess.run = recorder
    try:
        check_xml(Report(), root, xmllint="xmllint-stand-in", cache_root=fake_cache)
    finally:
        subprocess.run = real_run
        shutil.rmtree(fake_cache, ignore_errors=True)
    orcid_files = len(list((root / "samples/orcid").glob("orcid-synthetic-*.xml")))
    expect("every xmllint call passes --nonet (DTD and XSD paths)",
           len(calls) == 1 + orcid_files and all("--nonet" in c for c in calls),
           f"{len(calls)} calls, {sum('--nonet' in c for c in calls)} with --nonet")
    r = validate(copy.deepcopy(manifest), root, scripts_dir)
    expect("default run states plainly that XML validation was NOT performed",
           any("XML validation" in x and "NOT performed" in x for x in r.not_run) and not r.skips and not r.errors)

    # ---- unlisted files cannot slip in
    for label, mutator, checker, keyword in [
        ("unlisted file in a new top-level folder", lambda d: (d / "extra").mkdir() or (d / "extra" / "hidden.jsonl").write_text("{}\n"), check_tree, "unlisted file outside"),
        ("unlisted file directly under datasets/", lambda d: (d / "stray.csv").write_text("a,b\n"), check_tree, "unlisted file outside"),
        ("unlisted file under schemas/", lambda d: (d / "schemas" / "unreferenced.json").write_text("{}\n"), check_tree, "unlisted file under schemas/"),
        ("unlisted file under evidence/", lambda d: (d / "evidence" / "stray.txt").write_text("x\n"), check_tree, "unlisted file under evidence/"),
        ("data file under scripts/", lambda d: (d / "scripts" / "data.jsonl").write_text("{}\n"), check_tree, "non-script file"),
        ("unlisted file under samples/", lambda d: (d / "samples" / "crossref" / "extra.jsonl").write_text("{}\n"), check_samples, "unlisted file under samples/"),
    ]:
        t, d = tmp_root(mutator)
        rp = Report()
        (checker(rp, copy.deepcopy(manifest), d) if checker is check_tree else checker(rp, copy.deepcopy(manifest), d))
        expect(label, any(keyword in e for e in rp.errors), f"{len(rp.errors)} error(s)")
        shutil.rmtree(t)
    t, d = tmp_root(lambda d: ((d / ".cache").mkdir(), (d / ".cache" / "big.bin").write_text("x"), (d / ".DS_Store").write_text("x")))
    rp = Report()
    check_tree(rp, copy.deepcopy(manifest), d)
    expect(".cache and .DS_Store are ignored (no false positive)", not rp.errors, f"{len(rp.errors)} error(s)")
    shutil.rmtree(t)

    # ---- evidence integrity
    def flip_first_evidence(d):
        f = d / "evidence" / "dblp" / "release-head.headers.txt"
        f.write_text(f.read_text() + "tampered\n")

    def remove_evidence(d):
        (d / "evidence" / "openalex" / "LICENSE.txt").unlink()

    def drop_refetch(d):
        idx = d / "evidence" / "index.json"
        doc = json.loads(idx.read_text())
        for e in doc["entries"]:
            if e["id"] == "openalex-manifest-full":
                e.pop("refetch_command")
        idx.write_text(json.dumps(doc))

    for label, mutator, keyword in [
        ("evidence file changed after capture", flip_first_evidence, "sha256 mismatch"),
        ("cited evidence file deleted", remove_evidence, "evidence file missing"),
        ("non-stored evidence without a refetch command", drop_refetch, "refetch_command"),
    ]:
        t, d = tmp_root(mutator)
        rp = Report()
        check_evidence(rp, copy.deepcopy(manifest), d)
        expect(label, any(keyword in e for e in rp.errors), f"{len(rp.errors)} error(s)")
        shutil.rmtree(t)
    for label, fn, keyword in [
        ("manifest cites an unknown evidence id", lambda m: m["datasets"]["dblp"]["size"].__setitem__("expected_source_bytes_note", "x [ev:no-such-id]"), "unknown evidence id"),
        ("dataset lists another dataset's evidence", lambda m: m["datasets"]["crossref"]["evidence"]["captured"].append("openalex-license"), "belongs to dataset"),
        ("dataset has no evidence block", lambda m: m["datasets"]["orcid"].pop("evidence"), "evidence.captured"),
        ("evidence file over its bound", lambda m: m["repository_evidence_limits"].__setitem__("max_file_bytes", 100), "exceeds max_file_bytes"),
        ("evidence total over its bound", lambda m: m["repository_evidence_limits"].__setitem__("max_total_bytes", 100), "max_total_bytes"),
    ]:
        m = copy.deepcopy(manifest)
        fn(m)
        rp = Report()
        check_fields(rp, m)
        check_evidence(rp, m, root)
        expect(label, any(keyword in e for e in rp.errors), f"{len(rp.errors)} error(s)")

    # ---- F15: the contact address stays with Crossref
    real_common = (scripts_dir / "lib" / "sc_common.py").read_text(encoding="utf-8")
    cases_static = [
        ("script calls contact_email()", "import sc_common as sc\nx = sc.contact_email()\nh = {'User-Agent': x}\n", "contact_email() called"),
        ("script reads the variable itself", "import os\nx = os.environ.get('SCHOLARCHAIN_CONTACT_EMAIL')\n", "reads SCHOLARCHAIN_CONTACT_EMAIL outside"),
        ("script builds a mailto value", "def f(x):\n    return 'https://example.org/?mailto=' + x\n", "builds a mailto value"),
    ]
    for label, code, keyword in cases_static:
        t = Path(tempfile.mkdtemp(prefix="contact-"))
        (t / "lib").mkdir()
        (t / "lib" / "sc_common.py").write_text(real_common, encoding="utf-8")
        (t / "bad.py").write_text(code, encoding="utf-8")
        rp = Report()
        check_contact_static(rp, t)
        expect(f"static: {label}", any(keyword in e for e in rp.errors), f"{len(rp.errors)} error(s)")
        shutil.rmtree(t)
    broken = {
        "user_agent carries the address": (
            'return "ScholarChain-dataset-sampler/1 (course project; anonymous bounded sampling)"',
            'return "ScholarChain-dataset-sampler/1 mailto:" + (contact_email() or "")',
            "User-Agent contains the contact address", "user_agent must not touch"),
        "with_polite_mailto skips the host check": (
            '(parts.hostname or "").lower() != CROSSREF_HOST', 'False',
            "changed a non-Crossref URL", "must compare the host with CROSSREF_HOST"),
    }
    for label, (old, new, behavior_kw, static_kw) in broken.items():
        assert old in real_common, label
        t = Path(tempfile.mkdtemp(prefix="contact-"))
        (t / "lib").mkdir()
        (t / "lib" / "sc_common.py").write_text(real_common.replace(old, new, 1), encoding="utf-8")
        rb, rs = Report(), Report()
        check_contact_behavior(rb, t / "lib")
        check_contact_static(rs, t)
        expect(f"behavior: {label}", any(behavior_kw in e for e in rb.errors), f"{len(rb.errors)} error(s)")
        expect(f"static: {label}", any(static_kw in e for e in rs.errors), f"{len(rs.errors)} error(s)")
        shutil.rmtree(t)
    return failures


def print_samples(manifest: Dict[str, Any], root: Path) -> None:
    for key, entry in (manifest.get("datasets") or {}).items():
        for s in (entry.get("integrity") or {}).get("samples") or []:
            p = root / s["path"]
            if p.is_file():
                try:
                    n = count_records(p, s.get("record_unit", ""))
                except Exception as err:  # noqa: BLE001
                    n = f"ERR {err}"
                print(f"{key}: {s['path']} sha256={sha256_file(p)} bytes={p.stat().st_size} records={n}")


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--manifest", default=str(DEFAULT_MANIFEST))
    ap.add_argument("--xml-checks", action="store_true", help="xmllint DTD and XSD validation of the samples")
    ap.add_argument("--allow-skip", action="store_true",
                    help="do not fail when a requested check had to be SKIPPED (the skip is still printed and counted)")
    ap.add_argument("--cross-check-ruby", action="store_true", help="compare the parse with Ruby Psych")
    ap.add_argument("--self-test", action="store_true", help="prove the validator fails on broken manifests")
    ap.add_argument("--print-samples", action="store_true", help="print sha256/bytes/records of every sample")
    args = ap.parse_args(argv)

    manifest_path = Path(args.manifest)
    try:
        manifest = parse_yaml(manifest_path.read_text(encoding="utf-8"))
    except (YamlError, OSError) as err:
        print(f"FAIL [parse] {err}")
        return 1
    print(f"PASS [parse] {manifest_path.name} parsed ({len(manifest.get('datasets', {}))} dataset entries)")
    if args.cross_check_ruby:
        try:
            ruby = ruby_parse(manifest_path)
        except RuntimeError as err:
            print(f"SKIP [parse] ruby cross-check NOT performed: {err}")
            if not args.allow_skip:
                print("FAIL [skipped] a requested check was SKIPPED, not passed; pass --allow-skip to accept")
                return 1
        else:
            if ruby != manifest:
                print("FAIL [parse] parse differs from Ruby Psych")
                return 1
            print("PASS [parse] identical to Ruby Psych YAML.safe_load")
    root = manifest_path.parent
    if args.print_samples:
        print_samples(manifest, root)
        return 0
    if args.self_test:
        return self_test(manifest, root, SCRIPT_DIR)
    rep = validate(manifest, root, SCRIPT_DIR, xml_checks=args.xml_checks, allow_skip=args.allow_skip)
    for event in rep.events:
        print(event)
    nobs = sum(1 for _, s in walk_strings(manifest) if "NOT-OBSERVED" in s)
    print(f"summary: {len(rep.lines)} passed, {len(rep.errors)} failed, {len(rep.skips)} skipped, "
          f"{len(rep.not_run)} not run, {nobs} NOT-OBSERVED values recorded")
    return 1 if rep.errors else 0


if __name__ == "__main__":
    sys.exit(main())
