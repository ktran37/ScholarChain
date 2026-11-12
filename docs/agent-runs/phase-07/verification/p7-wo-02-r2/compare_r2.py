"""Read-only comparison of the repair 02 step B real-sample runs (no writes except stdout)."""
import csv, glob, json, sys
from collections import Counter

ROOT = sys.argv[1]  # repository root
RUN = "run-9e35908d2405e70f02d7e11b7fb56137"
NEW = f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run/{RUN}"
NEW2 = f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run-2/{RUN}"
OLD = f"{ROOT}/modules/spark/target/p7-wo-02/sample-run/{RUN}"
R11 = f"{ROOT}/target/phase6/spark-r11/{RUN}"
G4 = f"{ROOT}/target/phase6/spark-gate-r4/{RUN}"
RESOLVE = f"{ROOT}/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64"


def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def digests(d):
    return load(f"{d}/_table-digests.json")["tables"]


def csv_rows(d, layout):
    rows = []
    files = sorted(glob.glob(f"{d}/neptune/{layout}/part-*.csv"))
    for fp in files:
        with open(fp, encoding="utf-8", newline="") as f:
            r = list(csv.reader(f))
        header = [h if h.startswith(":") else h.split(":")[0] for h in r[0]]
        rows += [dict(zip(header, x)) for x in r[1:]]
    return rows, len(files)


def jsonl(d, table):
    out = []
    for fp in sorted(glob.glob(f"{d}/jsonl/{table}/part-*.jsonl")):
        with open(fp, encoding="utf-8") as f:
            out += [json.loads(l) for l in f if l.strip()]
    return out


print("== 1. Phase 6 record digests ==")
dn, d11, dg4 = digests(NEW), digests(R11), digests(G4)
print("phase6 tables (r11):", len(d11), "(gate-r4):", len(dg4), "new run tables:", len(dn))
print("differ vs r11:", [t for t in d11 if dn.get(t, {}).get("recordDigest") != d11[t]["recordDigest"]])
print("differ vs gate-r4:", [t for t in dg4 if dn.get(t, {}).get("recordDigest") != dg4[t]["recordDigest"]])
print("published-in", dn["published-in"]["recordDigest"], d11["published-in"]["recordDigest"])

print("\n== 2. run manifest: job 12 counters, invariants, load entries ==")
m = load(f"{NEW}/_run-manifest.json")
print("runId", m["runId"], "configHash", m.get("configHash"))
for j in m["jobs"]:
    if j["job"] == "loader-edges":
        print("loader-edges input", j["inputRecords"], "output", j["outputRecords"])
        print("  dropped", json.dumps(j["droppedByReason"], sort_keys=True))
        for k, v in sorted(j["counters"].items()):
            print(f"  {k} = {v}")
print("ruleVersions loaderEdges:", m["ruleVersions"].get("loaderEdges"))
inv = m["invariantsChecked"]
print("invariants checked", len(inv), "failures", m["invariantFailures"])
for i in inv:
    if i["job"] == "loader-edges":
        print("  job12 invariant:", {k: v for k, v in i.items() if k != "job"})
lm = load(f"{NEW}/_load-manifest.json")
print("load entries", len(lm["entries"]), sorted(Counter((e["target"], e["format"]) for e in lm["entries"]).items()))
for e in lm["entries"]:
    if e["name"] in ("HAS_TOPIC", "AFFILIATED_WITH", "affiliation-edges", "work-topic-links", "loader-drop-records"):
        print(f"  {e['target']:<10} {e['format']:<10} {e['name']:<20} count={e['recordCount']} hash={e['contentHash'][:23]}")
lim = [x for x in m["knownLimitations"] if x.startswith("HAS_TOPIC and AFFILIATED_WITH")]
print("limitation:", lim)

print("\n== 3. determinism (run 1 vs run 2) ==")
dn2 = digests(NEW2)
print("tables", len(dn), len(dn2), "same names", set(dn) == set(dn2))
print("recordDigest differs:", [t for t in dn if dn[t]["recordDigest"] != dn2[t]["recordDigest"]])
loader = [t for t in dn if t.startswith("neptune/") or t.startswith("jsonl/")]
print("loader tables", len(loader), "contentHash differs:", [t for t in loader if dn[t]["contentHash"] != dn2[t]["contentHash"]])
pq = [t for t in dn if t not in loader]
print("other tables", len(pq), "with differing contentHash:", sorted(t for t in pq if dn[t]["contentHash"] != dn2[t]["contentHash"]))


def flat(v, p=""):
    if isinstance(v, dict):
        for k, x in v.items():
            yield from flat(x, f"{p}.{k}" if p else k)
    elif isinstance(v, list):
        for i, x in enumerate(v):
            yield from flat(x, f"{p}[{i}]")
    else:
        yield p, v


root1 = f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run"
root2 = f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run-2"
m2 = load(f"{NEW2}/_run-manifest.json")
f1 = {k: (v.replace(root1, "<root>") if isinstance(v, str) else v) for k, v in flat(m)}
f2 = {k: (v.replace(root2, "<root>") if isinstance(v, str) else v) for k, v in flat(m2)}
diff = sorted(k for k in set(f1) | set(f2) if f1.get(k) != f2.get(k))
print("run manifest leaf fields differing after masking the output root:", len(diff))
kinds = Counter()
for k in diff:
    print(f"  {k}: {str(f1.get(k))[:34]} | {str(f2.get(k))[:34]}")
    head = k.split("[")[0]
    kinds[f"{head}[*].{k.rsplit('.', 1)[-1]}" if "[" in k else k] += 1
print("by field kind:", dict(kinds))
named = {}
for k in diff:
    if k.startswith("outputs[") and k.endswith("contentHash"):
        o = m["outputs"][int(k[len("outputs["):k.index("]")])]
        named[o["name"]] = o["format"]
print("outputs whose contentHash differs:", len(named), dict(Counter(named.values())), sorted(named))

print("\n== 4. independent CSV checks ==")
aff, nf = csv_rows(NEW, "AFFILIATED_WITH")
auth, _ = csv_rows(NEW, "AUTHORED")
has, _ = csv_rows(NEW, "HAS_TOPIC")
print("AFFILIATED_WITH rows", len(aff), "files", nf, "unique :ID", len({r[':ID'] for r in aff}) == len(aff))
print("researcherJoin values", dict(Counter(r["researcherJoin"] for r in aff)))
authored = {(r["mentionId"], r[":START_ID"]) for r in auth}
accepted = set()
for fp in glob.glob(f"{RESOLVE}/decisions/task=RESEARCHER_IDENTITY/outcome=ACCEPTED/*.jsonl"):
    with open(fp, encoding="utf-8") as f:
        accepted |= {json.loads(l)["decisionId"] for l in f if l.strip()}
links = {}
for fp in glob.glob(f"{RESOLVE}/links/task=RESEARCHER_IDENTITY/*.jsonl"):
    with open(fp, encoding="utf-8") as f:
        for l in f:
            if l.strip():
                x = json.loads(l)
                links[x["linkId"]] = x
print("resolver: ACCEPTED identity decisions", len(accepted), "identity links", len(links))
bad = []
nmap = 0
for r in aff:
    if r["researcherJoin"] == "MENTION_MAPPING":
        nmap += 1
        ds = r["joinDecisionIds"].split(",")
        lk = links.get(r["joinLinkId"])
        acc = sorted(set(d for d in (lk or {}).get("decisionIds", []) if d in accepted))
        ok = ((r["joinMentionId"], r[":START_ID"]) in authored and lk is not None
              and lk["canonicalId"] == r[":START_ID"] and lk["linkStatus"] == "LINKED"
              and ds == acc and ds == sorted(ds))
        if not ok:
            bad.append(r[":ID"])
    elif r["researcherJoin"] == "CANONICAL_ID":
        ok = (r["source"] == "openalex" and r[":START_ID"] == "openalex:" + r["sourceAuthorId"]
              and r["joinMentionId"] == r["joinLinkId"] == r["joinDecisionIds"] == "")
        if not ok:
            bad.append(r[":ID"])
    else:
        bad.append(r[":ID"])
print(f"MENTION_MAPPING rows {nmap}: AUTHORED row (mentionId, :START_ID); LINKED link to :START_ID; decisions = the link's ACCEPTED decisions."
      " CANONICAL_ID rows: :START_ID = openalex:<sourceAuthorId>, no join fields. Failing rows:", bad)
je = jsonl(NEW, "affiliation-edges")
print("JSON-lines join fields == CSV:", sorted((e["edgeId"], e.get("researcherJoin") or "", e.get("joinMentionId") or "", e.get("joinLinkId") or "", ",".join(e.get("joinDecisionIds", []))) for e in je)
      == sorted((r[":ID"], r["researcherJoin"], r["joinMentionId"], r["joinLinkId"], r["joinDecisionIds"]) for r in aff))
print("distinct researchers", len({r[':START_ID'] for r in aff}), "institutions", len({r[':END_ID'] for r in aff}))
by_author = {}
for r in aff:
    by_author.setdefault(r["sourceAuthorId"], set()).add((r[":START_ID"], r["researcherJoin"], r["joinMentionId"]))
print("authors joined", len(by_author), "basis per author", dict(Counter(next(iter(v))[1] for v in by_author.values())),
      "one researcher, one basis, one mention per author:", all(len(v) == 1 for v in by_author.values()))
wt = jsonl(NEW, "work-topic-links")
print("HAS_TOPIC rows", len(has), "== work-topic-links (work, topic, source):",
      sorted((r[":START_ID"], r[":END_ID"], r["source"]) for r in has)
      == sorted((l["workId"], l["topicId"], l["provenance"]["sourceDataset"]) for l in wt))

print("\n== 5. P7-WO-02 run (rule version 1) vs this run (version 2) ==")
old_aff, _ = csv_rows(OLD, "AFFILIATED_WITH")
oa = {r["sourceAuthorId"] for r in old_aff}
na = set(by_author)
print("old authors", len(oa), "new authors", len(na), "kept", len(oa & na), "no longer joined", sorted(oa - na), "newly joined", sorted(na - oa))
print("old edges", len(old_aff), "new edges", len(aff), "edge IDs in both", len({r[':ID'] for r in old_aff} & {r[':ID'] for r in aff}))
same = {(r[":START_ID"], r["sourceAuthorId"]) for r in old_aff if r["sourceAuthorId"] in na} == {(r[":START_ID"], r["sourceAuthorId"]) for r in aff}
print("kept authors reach the same researcher as before:", same)
od = digests(OLD)
print("tables with a different recordDigest vs the P7-WO-02 run:", sorted(t for t in dn if od.get(t, {}).get("recordDigest") != dn[t]["recordDigest"]))
