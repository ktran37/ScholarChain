"""Read-only check (orchestrator, 2026-11-24): how many DOIs of the enrichment samples occur in each DBLP input.
Run from the repository root: python3 -I docs/agent-runs/phase-17/verification/doi_overlap.py
The extracts under datasets/.cache are untracked (real-person data); only counts and sha256 are printed."""
import glob
import hashlib
import json
import re


def norm(d):
    return re.sub(r"^https?://(dx\.)?doi\.org/", "", d or "").lower()


def load(p):
    return [json.loads(line) for line in open(p)]


oa = {norm(x.get("doi")) for x in load("datasets/samples/openalex/openalex-works-sample.jsonl")}
cr = {norm(x.get("DOI") or x.get("message", {}).get("DOI"))
      for x in load("datasets/samples/crossref/crossref-works-sample.jsonl")}
print("openalex", len(oa), "crossref", len(cr), "in both", len(oa & cr), "distinct", len(oa | cr))
for p in sorted(glob.glob("datasets/samples/dblp/*.xml") + glob.glob("datasets/.cache/dblp/extract/*.xml")):
    raw = open(p, "rb").read()
    ee = {m.lower() for m in re.findall(r'doi\.org/([^<\s"]+)', raw.decode(errors="replace"))}
    print(p, hashlib.sha256(raw).hexdigest(), "DOIs", len(ee), "overlap: openalex", len(ee & oa),
          "crossref", len(ee & cr), "either", len(ee & (oa | cr)))
