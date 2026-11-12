"""Read-only comparison of the P7-WO-02b real-sample runs (writes stdout only)."""
import hashlib, json, os, sys

ROOT = sys.argv[1]  # repository root
RUN = "run-9e35908d2405e70f02d7e11b7fb56137"
NEW = f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run/{RUN}"
NEW2 = f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run-2/{RUN}"
R2 = f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run/{RUN}"
R11 = f"{ROOT}/target/phase6/spark-r11/{RUN}"
G4 = f"{ROOT}/target/phase6/spark-gate-r4/{RUN}"


def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def files(d):
    out = {}
    for base, _, names in os.walk(d):
        for n in names:
            p = os.path.join(base, n)
            out[os.path.relpath(p, d)] = sha(p)
    return out


def digests(d):
    return load(f"{d}/_table-digests.json")["tables"]


def leaves(x, path=""):
    if isinstance(x, dict):
        for k in sorted(x):
            yield from leaves(x[k], f"{path}.{k}")
    elif isinstance(x, list):
        for i, v in enumerate(x):
            yield from leaves(v, f"{path}[{i}]")
    else:
        yield path, x


def masked(d, root):
    s = open(f"{d}/_run-manifest.json", encoding="utf-8").read().replace(root, "<ROOT>")
    return dict(leaves(json.loads(s)))


print("== 1. run identity ==")
m, mr2 = load(f"{NEW}/_run-manifest.json"), load(f"{R2}/_run-manifest.json")
print("runId new", m["runId"], "r2", mr2["runId"], "equal", m["runId"] == mr2["runId"])
print("configHash new", m.get("configHash"), "equal", m.get("configHash") == mr2.get("configHash"))

print("\n== 2. Phase 6 record digests ==")
dn, dr2, d11, dg4 = digests(NEW), digests(R2), digests(R11), digests(G4)
print("phase6 tables (r11):", len(d11), "(gate-r4):", len(dg4), "new run tables:", len(dn))
print("differ vs r11:", [t for t in d11 if dn.get(t, {}).get("recordDigest") != d11[t]["recordDigest"]])
print("differ vs gate-r4:", [t for t in dg4 if dn.get(t, {}).get("recordDigest") != dg4[t]["recordDigest"]])
print("all tables: recordDigest differs vs r2:", [t for t in dn if dn[t]["recordDigest"] != dr2.get(t, {}).get("recordDigest")])
print("same table names as r2:", set(dn) == set(dr2))
loader = [t for t in dn if t.startswith("neptune/") or t.startswith("jsonl/")]
print("text tables", len(loader), "contentHash differs vs r2:", [t for t in loader if dn[t]["contentHash"] != dr2[t]["contentHash"]])

print("\n== 3. invariants and job 12 counters ==")
inv = m["invariantsChecked"]
print("invariants checked", len(inv), "(r2:", len(mr2["invariantsChecked"]), ") failures", m["invariantFailures"])
for i in inv:
    if i["job"] == "loader-edges":
        print("  job12:", {k: v for k, v in i.items() if k != "job"})
for j in m["jobs"]:
    if j["job"] == "loader-edges":
        jr2 = [x for x in mr2["jobs"] if x["job"] == "loader-edges"][0]
        print("  counter affiliatedWith/mentionMappingChecked =", j["counters"]["affiliatedWith/mentionMappingChecked"])
        print("  job12 counters equal to r2:", j["counters"] == jr2["counters"])
        print("  job12 dropped equal to r2:", j["droppedByReason"] == jr2["droppedByReason"])
print("ruleVersions equal to r2:", m["ruleVersions"] == mr2["ruleVersions"], m["ruleVersions"].get("loaderEdges"))

print("\n== 4. file-level sha256 vs repair 02 step B (sample-run) ==")
fn, fr2 = files(NEW), files(R2)
print("files new", len(fn), "r2", len(fr2), "only new:", sorted(set(fn) - set(fr2)), "only r2:", sorted(set(fr2) - set(fn)))
diff = sorted(k for k in fn if k in fr2 and fn[k] != fr2[k])
pq = [k for k in diff if k.endswith(".parquet") or k.endswith(".parquet.crc")]
other = [k for k in diff if k not in pq]
print("differing files", len(diff), "of which Parquet part files and their .crc", len(pq))
print("Parquet tables with differing bytes:", sorted({k.split("/")[0] for k in pq}))
print("differing non-Parquet files:")
for k in other:
    print(f"  {k}\n    new {fn[k]}\n    r2  {fr2[k]}")

print("\n== 5. run manifest leaf diff vs r2 (output root masked) ==")
ln, lr = masked(NEW, f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run"), masked(R2, f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run")
dk = sorted(k for k in set(ln) | set(lr) if ln.get(k) != lr.get(k))
ch = [k for k in dk if k.endswith(".contentHash")]
rest = [k for k in dk if k not in ch]
print("differing leaves", len(dk), "contentHash leaves", len(ch))
for k in ch:
    i = int(k.split("[")[1].split("]")[0]) if k.startswith(".outputs[") else None
    fmt = m["outputs"][i].get("format") if i is not None else "?"
    print(f"  {k} format={fmt}")
for k in rest:
    print(f"  {k}\n    new {ln.get(k)!r}\n    r2  {lr.get(k)!r}")

print("\n== 6. determinism (run 1 vs run 2) ==")
dn2 = digests(NEW2)
print("tables", len(dn), len(dn2), "same names", set(dn) == set(dn2))
print("recordDigest differs:", [t for t in dn if dn[t]["recordDigest"] != dn2[t]["recordDigest"]])
print("text tables contentHash differs:", [t for t in loader if dn[t]["contentHash"] != dn2[t]["contentHash"]])
l2 = masked(NEW2, f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run-2")
d12 = sorted(k for k in set(ln) | set(l2) if ln.get(k) != l2.get(k))
print("run manifest differing leaves", len(d12), "all outputs[i].contentHash:", all(k.startswith(".outputs[") and k.endswith(".contentHash") for k in d12))
print("formats of those outputs:", sorted({m["outputs"][int(k.split("[")[1].split("]")[0])].get("format") for k in d12}))
m2 = load(f"{NEW2}/_run-manifest.json")
print("run 2: runId", m2["runId"], "invariants", len(m2["invariantsChecked"]), "failures", m2["invariantFailures"])
