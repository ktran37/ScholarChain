# Orchestrator read-only inventory of datasets/.cache, 2026-11-05. Run from the repository root:
#   python3 -I docs/agent-runs/phase-03/verification/cache-inventory/cache-inventory.py
# It reads file names, sizes and sha256 only (it does not print file contents), compares each cached file
# with the committed copy of the same name under datasets/samples|schemas, and checks the pinned ORCID XSD set.
import hashlib, json, os, sys
R = "datasets"; C = f"{R}/.cache"
def sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""): h.update(b)
    return h.hexdigest()
committed = {}
for base in ("samples", "schemas", "evidence"):
    for d, _, fs in os.walk(f"{R}/{base}"):
        for f in fs: committed.setdefault(f, []).append(os.path.join(d, f))
pins = json.load(open(f"{R}/schemas/orcid/xsd-pins.json"))
print("pins keys:", sorted(pins)[:8], "| upstream_commit:", pins["upstream_commit"][:8], "| root_schema:", pins["root_schema"])
pinned_files = {}
for k in ("files", "schemas", "hashes", "sha256"):
    if isinstance(pins.get(k), dict): pinned_files = pins[k]; print("pin table key:", k, "entries:", len(pinned_files)); break
rows = []; total = 0
for d, _, fs in sorted(os.walk(C)):
    for f in sorted(fs):
        p = os.path.join(d, f); s = os.path.getsize(p); h = sha(p); total += s
        rel = os.path.relpath(p, C)
        same = [c for c in committed.get(f, []) if sha(c) == h]
        diff = [c for c in committed.get(f, []) if sha(c) != h]
        if rel.startswith("orcid/xsd-" + pins["upstream_commit"][:8]): cls = "NEEDED: pinned ORCID XSD used by validate_manifest --xml-checks and gen_orcid_synthetic.py"
        elif rel.startswith("orcid/xsd/"): cls = "unused older XSD copy (scripts use xsd-<commit8>)"
        elif rel == "dblp/extract/dblp-2026-11-01-head-8388608.xml": cls = "regenerable large real-data extract (fetch_dblp_sample.py --extract); not used by the validator"
        elif same: cls = "byte-identical to committed " + same[0]
        elif diff: cls = "same name as committed file but DIFFERENT bytes: " + diff[0]
        else: cls = "no committed counterpart"
        rows.append((rel, s, h, cls))
for rel, s, h, cls in rows: print(f"{s:>10}  {h[:16]}  {rel}  -> {cls}")
print("files:", len(rows), "bytes:", total)
from collections import Counter
print(Counter(r[3].split(":")[0].split(" (")[0] for r in rows))
