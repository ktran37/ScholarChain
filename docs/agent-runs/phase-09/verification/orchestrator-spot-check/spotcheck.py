"""Independent orchestrator spot-check of benchmark-queries-v1 labels against the raw
Phase 7 sample files. Read-only. Does not use derive_labels_v1.py. Usage: python3 -I spotcheck.py <fixture-dir>"""
import csv, json, sys, os

D = sys.argv[1]
def jl(p):
    with open(os.path.join(D, p)) as f:
        return [json.loads(l) for l in f if l.strip()]
def rows(p):
    with open(os.path.join(D, p), newline='') as f:
        return list(csv.DictReader(f))
def line_of(p, pred):
    with open(os.path.join(D, p)) as f:
        for i, l in enumerate(f, 1):
            if pred(l): return i
res = []
def check(n, item, ok, detail):
    res.append((n, item, "MATCH" if ok else "MISMATCH", detail));

M = jl("jsonl/researcher-metrics/part-00000.jsonl")
def met(rid, w): return [m for m in M if m["researcherId"] == rid and m["windowStartYear"] == w]

# 1 BQ-04
m = met("orcid:0000-0001-5024-6613", 1996)
ln = line_of("jsonl/researcher-metrics/part-00000.jsonl", lambda l: '"orcid:0000-0001-5024-6613"' in l and '"windowStartYear":1996' in l)
check(1, "BQ-04", len(m) == 1 and m[0]["distinctCoauthorCount"] == 2 and ln == 20, f"distinctCoauthorCount={m[0]['distinctCoauthorCount']} line={ln}")
# 2 BQ-01
w = [x for x in M if x["windowStartYear"] == 2010]
vals = sorted((x["distinctCoauthorCount"] for x in w if x["distinctCoauthorCount"] is not None), reverse=True)
eights = sorted(x["researcherId"] for x in w if x["distinctCoauthorCount"] == 8)
exp8 = sorted(["orcid:0000-0001-5349-1825","orcid:0000-0002-0726-0468","orcid:0000-0002-1581-3536","orcid:0000-0002-3734-0266","orcid:0000-0003-0502-8523","orcid:0000-0003-2437-0455","orcid:0009-0001-6027-4842","orcid:0009-0006-5450-4951","orcid:0009-0007-0318-0907"])
check(2, "BQ-01", len(w) == 117 and vals[:10] == [8]*9+[7] and eights == exp8, f"records={len(w)} top10={vals[:10]} nine8sMatch={eights==exp8}")
# 3 BQ-08
m = met("orcid:0000-0002-0564-5719", 2010)
ln = line_of("jsonl/researcher-metrics/part-00000.jsonl", lambda l: '"orcid:0000-0002-0564-5719"' in l and '"windowStartYear":2010' in l)
check(3, "BQ-08", m[0]["maximumCoauthorsOnOnePaper"] == 6 and m[0]["maximumTeamWorkIds"] == ["doi:10.1109/dac63849.2025.11132843"] and ln == 41, f"max={m[0]['maximumCoauthorsOnOnePaper']} works={m[0]['maximumTeamWorkIds']} line={ln}")
# 4 BQ-13 and 5 BQ-14/34
E = rows("neptune/COAUTHORED_WITH/part-00000.csv")
S = jl("jsonl/edge-support/part-00000.jsonl")
def edge(eid):
    e = [r for r in E if r[":ID"] == eid]
    ln = line_of("neptune/COAUTHORED_WITH/part-00000.csv", lambda l: l.startswith(eid + ","))
    sup = sorted(s["workId"] for s in S if s["edgeId"] == eid)
    slines = [i for i, l in enumerate(open(os.path.join(D, "jsonl/edge-support/part-00000.jsonl")), 1) if f'"edgeId":"{eid}"' in l]
    return e[0], ln, sup, slines
e, ln, sup, sl = edge("coedge-v1:97d6603c69d24bdfe5f5d534519f37ef")
check(4, "BQ-13", e["jointPublicationCount:Long"] == "2" and e["windowLabel:String"] == "1996-2009" and sup == ["doi:10.1109/dac.1999.781365", "doi:10.1145/309847.309985"] and ln == 221 and sl == [225, 226], f"count={e['jointPublicationCount:Long']} window={e['windowLabel:String']} support={sup} csvLine={ln} supportLines={sl}")
e, ln, sup, sl = edge("coedge-v1:25bb4ef1464df5dd73cfac408856b82f")
ends = sorted([e[":START_ID"], e[":END_ID"]])
check(5, "BQ-14/BQ-34", ends == ["orcid:0000-0001-5024-6613", "orcid:0000-0001-6190-8707"] and e["windowLabel:String"] == "1996-2009" and e["jointPublicationCount:Long"] == "1" and sup == ["doi:10.1145/775832.775945"] and ln == 52 and sl == [52], f"ends={ends} window={e['windowLabel:String']} count={e['jointPublicationCount:Long']} support={sup} csvLine={ln} supportLines={sl}")
# 6 BQ-16
C = jl("jsonl/component-membership/part-00000.jsonl")
def comp(rid): return [c for c in C if c["researcherId"] == rid and c["window"]["startYear"] == 1996][0]
a, b = comp("orcid:0000-0001-5024-6613"), comp("orcid:0000-0002-0564-5719")
la = line_of("jsonl/component-membership/part-00000.jsonl", lambda l: '"orcid:0000-0001-5024-6613"' in l and '"startYear":1996' in l)
lb = line_of("jsonl/component-membership/part-00000.jsonl", lambda l: '"orcid:0000-0002-0564-5719"' in l and '"startYear":1996' in l)
check(6, "BQ-16", a["componentId"] == "comp-v1:293e59eed190c50ce81fb9df105ded89" and a["componentSize"] == 3 and b["componentId"] == "comp-v1:8729f70d98d52d49a626815f50de6d9b" and b["componentSize"] == 2 and (la, lb) == (20, 40), f"bryant={a['componentId']}/{a['componentSize']} line {la}; chang={b['componentId']}/{b['componentSize']} line {lb}")
# 7 BQ-21
CM = jl("jsonl/community-membership/part-00000.jsonl")
c = [x for x in CM if x["researcherId"] == "orcid:0000-0002-3861-1718" and x["window"]["startYear"] == 1996][0]
ln = line_of("jsonl/community-membership/part-00000.jsonl", lambda l: '"orcid:0000-0002-3861-1718"' in l and '"startYear":1996' in l)
check(7, "BQ-21", c["communityId"] == "comm-v1:33c1a327b7770e424c4c2bce851a7616" and c["communitySize"] == 8 and ln == 54, f"{c['communityId']} size={c['communitySize']} line={ln}")
# 8 BQ-24
B = jl("jsonl/bridges/part-00000.jsonl")
x = [y for y in B if y["researcherId"] == "openalex:A5104065501" and y["window"]["startYear"] == 1996][0]
ln = line_of("jsonl/bridges/part-00000.jsonl", lambda l: '"openalex:A5104065501"' in l and '"startYear":1996' in l)
got = (x["degree"], x["crossCommunityDegree"], x["otherCommunitiesTouched"], x["participationCoefficient"], x["sampledBetweenness"])
check(8, "BQ-24", got == (6, 0, 0, 0, 9) and ln == 17, f"degree,cross,other,pc,betweenness={got} line={ln}")
# 9 BQ-27
m96, m10, m60 = met("orcid:0000-0002-0564-5719", 1996), met("orcid:0000-0002-0564-5719", 2010), met("orcid:0000-0002-0564-5719", 1960)
check(9, "BQ-27", m96[0]["distinctCoauthorCount"] == 1 and m10[0]["distinctCoauthorCount"] == 6 and not m60, f"1996={m96[0]['distinctCoauthorCount']} 2010={m10[0]['distinctCoauthorCount']} 1960records={len(m60)}")
# 10 BQ-29
T = [t for t in rows("neptune/Topic/part-00000.csv") if t["normalizedLabel:String"] == "formal methods in verification"]
tids = {t[":ID"] for t in T}
works = {h[":START_ID"] for h in rows("neptune/HAS_TOPIC/part-00000.csv") if h[":END_ID"] in tids}
pool = sorted({a[":START_ID"] for a in rows("neptune/AUTHORED/part-00000.csv") if a[":END_ID"] in works and 1996 <= int(a["year:Int"]) <= 2009})
pv = sorted(((met(r, 1996)[0]["distinctCoauthorCount"] if met(r, 1996) else None), r) for r in pool)
top = sorted([v for v, _ in pv if v is not None], reverse=True)
check(10, "BQ-29", len(pool) == 7 and top == [6, 3, 3, 3, 2, 2, 2], f"topics={len(T)} works={len(works)} pool={len(pool)} values={top}")
# 12 BQ-36
R = rows("neptune/Researcher/part-00000.csv")
yl = [(i + 2, r[":ID"]) for i, r in enumerate(R) if r["normalizedName:String"] == "ying liu"]
check(12, "BQ-36", sorted(i for _, i in yl) == ["scid-v1:15a56ba15e31b6db44e9bc4129da99f7", "scid-v1:e44d1132b3f49a0824d1a7158418500c"] and [l for l, _ in yl] == [129, 197], f"nodes={yl}")
# 13 BQ-46
RR = jl("jsonl/researcher-resolution/part-00000.jsonl")
x = [y for y in RR if y["researcherId"] == "scid-v1:04fe2fb4a4d95facdbbab40e9c642032"][0]
ln = line_of("jsonl/researcher-resolution/part-00000.jsonl", lambda l: '"scid-v1:04fe2fb4a4d95facdbbab40e9c642032"' in l)
check(13, "BQ-46", x["status"] == "UNRESOLVED" and ln == 119, f"status={x['status']} line={ln}")
# 11 and 14 (rules already decided; values still checked)
A = [a for a in rows("neptune/AFFILIATED_WITH/part-00000.csv") if a[":START_ID"] == "orcid:0000-0002-5819-9089" and a[":END_ID"] == "ror:05x2bcf33"]
check(11, "BQ-32", len(A) == 1 and A[0].get("firstYear:Int") == "2018" and A[0].get("lastYear:Int") == "2018", f"{[(k, v) for k, v in A[0].items() if 'Year' in k] if A else 'none'}")
w96 = [x for x in M if x["windowStartYear"] == 1996]
check(14, "BQ-23", len(w96) == 63 and sum(x["bridgeScore"] == 0 for x in w96) == 58 and sum(x["bridgeScore"] is None for x in w96) == 5, f"records={len(w96)} zero={sum(x['bridgeScore']==0 for x in w96)} null={sum(x['bridgeScore'] is None for x in w96)}")

for r in sorted(res): print(" | ".join(map(str, r)))
print("ALL MATCH" if all(r[2] == "MATCH" for r in res) else "SOME MISMATCH")
