"""Read-only follow-up to explain_02b.py (writes stdout only)."""
import json, os, re, sys

ROOT = sys.argv[1]
RUN = "run-9e35908d2405e70f02d7e11b7fb56137"
A = f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run/{RUN}"
B = f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run/{RUN}"


def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def norm(s):
    s = re.sub(r"\[\d+\]", "[N]", s)
    s = re.sub(r"#\d+", "#N", s)
    s = re.sub(r"LoaderEdgesJob\.scala:\d+", "LoaderEdgesJob.scala:L", s)
    s = re.sub(r"(MemorySize|DiskSize): [0-9.]+ [KMG]?i?B", r"\1: X", s)
    return s


lin = []
for base, _, names in os.walk(f"{A}/_lineage"):
    for n in names:
        if not n.endswith(".crc"):
            lin.append(os.path.relpath(os.path.join(base, n), A))
left = [r for r in sorted(lin) if norm(open(f"{A}/{r}").read()) != norm(open(f"{B}/{r}").read())]
print("lineage files", len(lin), "differing after normalizing RDD ids, plan ids, LoaderEdgesJob line numbers and cache sizes:", left)

la, lb = load(f"{A}/_load-manifest.json")["entries"], load(f"{B}/_load-manifest.json")["entries"]
print("load entries", len(la), len(lb))
d = [(x["target"], x["format"], x["name"]) for x, y in zip(la, lb) if x != y]
fields = sorted({k for x, y in zip(la, lb) for k in set(x) | set(y) if x.get(k) != y.get(k)})
print("load entries differing", len(d), "fields differing", fields, "formats", sorted({f for _, f, _ in d}))

ta, tb = load(f"{A}/_table-digests.json"), load(f"{B}/_table-digests.json")
ka = [k for k in ta if k != "tables"]
print("table-digests top-level keys other than tables equal:", all(ta[k] == tb.get(k) for k in ka), ka)
dt = sorted(t for t in ta["tables"] if ta["tables"][t] != tb["tables"][t])
fl = sorted({k for t in dt for k in ta["tables"][t] if ta["tables"][t][k] != tb["tables"][t].get(k)})
print("tables differing", len(dt), "fields", fl, "any text table:", [t for t in dt if t.startswith("neptune/") or t.startswith("jsonl/")])

ma, mb = load(f"{A}/_spark-metrics.json"), load(f"{B}/_spark-metrics.json")
print("spark-metrics keys", sorted(ma), "stages", len(ma.get("stages", [])), len(mb.get("stages", [])),
      "groups", len(ma.get("groups", [])), len(mb.get("groups", [])))
