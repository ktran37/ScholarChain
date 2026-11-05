import json,re,sys
from pathlib import Path
b=Path(sys.argv[1])/"samples"
x=(b/"dblp/dblp-2026-11-01-sample.xml").read_text(encoding="utf-8")
a=re.findall(r"<author\b[^>]*>",x)
print("dblp author elements",len(a),"with orcid attr",sum('orcid=' in t for t in a))
print("dblp editor elements",len(re.findall(r"<editor\b",x)))
w=[json.loads(l) for l in open(b/"openalex/openalex-works-sample.jsonl")]
au=[s for r in w for s in r["authorships"]]
print("oa works",len(w),"authorships",len(au),"with orcid",sum(1 for s in au if s["author"].get("orcid")),"with raw_orcid",sum(1 for s in au if s.get("raw_orcid")),"with observed_orcids",sum(1 for s in au if s["author"].get("observed_orcids")))
A=[json.loads(l) for l in open(b/"openalex/openalex-authors-sample.jsonl")]
print("oa authors",len(A),"with orcid",sum(1 for r in A if r.get("orcid")))
c=[json.loads(l) for l in open(b/"crossref/crossref-works-sample.jsonl")]
ca=[q for r in c for q in r.get("author",[])]
print("crossref works",len(c),"authors",len(ca),"with ORCID",sum(1 for q in ca if q.get("ORCID")))
print("orcid files",[p.name for p in (b/"orcid").glob("*.xml")])
