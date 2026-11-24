"""Synthetic fixture world for the Phase 16 suite tests (owner: experiment-engineer; P16-WO-01).

build(root) writes, under a temporary root, small files with the SAME shapes as the frozen Phase 15
inputs and the P0 tree (field names copied from the real files), plus a suite manifest whose pins
are computed from them. Every expected value in the tests is derived by hand from these fixtures.
No real data is copied; nothing here touches the network.
"""

import hashlib
import json
import os

import p16lib as L

RUN = "spark/b-local-checkpoint/run-00000000000000000000000000000001"
ER_MANIFEST = "er/raw/run-00000000000000000000000000000002/manifest.json"
A, B, C, D = ("scid-v1:" + c * 32 for c in "abcd")
E1 = "coedge-v1:" + "1" * 32
E2 = "coedge-v1:" + "2" * 32
W1, W2 = "dblp:reference/x/AB08", "doi:10.1/xyz"
V = "docs/agent-runs/phase-15/verification/experiments/"


def w(root, rel, text):
    p = os.path.join(root, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as fh:
        fh.write(text)
    return rel


def wj(root, rel, obj):
    return w(root, rel, json.dumps(obj, indent=1) + "\n")


def wl(root, rel, rows):
    return w(root, rel, "".join(json.dumps(r) + "\n" for r in rows))


def csv_text(header, rows):
    import csv
    import io
    buf = io.StringIO()
    wr = csv.writer(buf, lineterminator="\n")
    wr.writerow(header)
    for r in rows:
        wr.writerow(r)
    return buf.getvalue()


def item(etype, eid, fact=None, source_record=None):
    return {"evidenceId": eid, "evidenceType": etype, "text": json.dumps(fact) if fact is not None else None,
            "sourceRecordId": source_record or eid, "provenance": {"inputPath": "neptune:test"}, "score": 1,
            "textS3Uri": None, "workId": None}


def p0_tree(root):
    p0 = "target/p16-local-preflight"
    files = {}
    nep = RUN + "/neptune/"
    files[nep + "Researcher/part-00000.csv"] = csv_text(
        [":ID", ":LABEL", "displayName:String", "normalizedName:String"],
        [[A, "Researcher", "Ann Alpha", "ann alpha"], [B, "Researcher", "Bob Beta 0001", "bob beta"],
         [C, "Researcher", "Cy Gamma", "cy gamma"], [D, "Researcher", "Di Delta", "di delta"]])
    files[nep + "Work/part-00000.csv"] = csv_text(
        [":ID", ":LABEL", "title:String", "normalizedTitle:String", "year:Int", "source:String", "sourceRecordId:String", "authorCount:Int"],
        [[W1, "Work", "T1", "t one", "2008", "dblp", "reference/x/AB08", "2"],
         [W2, "Work", "T2", "t one", "2008", "dblp", "reference/x/CX08", "1"],
         ["dblp:reference/x/Z", "Work", "T3", "t three", "1999", "dblp", "reference/x/Z", "0"]])
    files[nep + "Venue/part-00000.csv"] = csv_text([":ID", ":LABEL"], [["dblp-venue:x", "Venue"], ["dblp-venue:y", "Venue"]])
    files[nep + "Topic/part-00000.csv"] = csv_text([":ID", ":LABEL"], [["openalex:T1", "Topic"]])
    files[nep + "Institution/part-00000.csv"] = csv_text([":ID", ":LABEL"], [["ror:1", "Institution"]])
    files[nep + "AUTHORED/part-00000.csv"] = csv_text(
        [":ID", ":START_ID", ":END_ID", ":TYPE"],
        [["ge-1", A, W1, "AUTHORED"], ["ge-2", B, W1, "AUTHORED"], ["ge-3", C, W2, "AUTHORED"], ["ge-4", D, "doi:missing", "AUTHORED"]])
    files[nep + "COAUTHORED_WITH/part-00000.csv"] = csv_text(
        [":ID", ":START_ID", ":END_ID", ":TYPE", "jointPublicationCount:Long", "windowStartYear:Int", "windowEndYear:Int", "windowLabel:String"],
        [[E1, A, B, "COAUTHORED_WITH", "1", "1996", "2009", "1996-2009"],
         [E2, A, C, "COAUTHORED_WITH", "2", "1996", "2009", "1996-2009"]])
    files[nep + "PUBLISHED_IN/part-00000.csv"] = csv_text([":ID", ":START_ID", ":END_ID", ":TYPE"], [["ge-5", W1, "dblp-venue:x", "PUBLISHED_IN"]])
    files[nep + "HAS_TOPIC/part-00000.csv"] = csv_text([":ID", ":START_ID", ":END_ID", ":TYPE"], [["ge-6", W1, "openalex:T1", "HAS_TOPIC"]])
    files[nep + "AFFILIATED_WITH/part-00000.csv"] = csv_text([":ID", ":START_ID", ":END_ID", ":TYPE"], [])
    js = RUN + "/jsonl/"
    files[js + "edge-support/part-00000.jsonl"] = "".join(json.dumps(r) + "\n" for r in [
        {"edgeId": E1, "researcherA": A, "researcherB": B, "workId": W1, "year": 2008},
        {"edgeId": E2, "researcherA": A, "researcherB": C, "workId": W2, "year": 2008}])
    files[js + "researcher-metrics/part-00000.jsonl"] = json.dumps(
        {"researcherId": A, "windowStartYear": 1996, "windowEndYear": 2009, "publicationCount": 1, "componentId": "comp-v1:x"}) + "\n"
    files[js + "semantic-summaries/part-00000.jsonl"] = json.dumps({"summaryId": "sum-v1:" + "5" * 32}) + "\n"
    files[RUN + "/_run-manifest.json"] = json.dumps({"runId": "run-1", "invariantsChecked": ["a", "b"], "invariantFailures": []})
    files[RUN + "/_table-digests.json"] = json.dumps({"tables": {"works": {"recordCount": 3, "recordDigest": "msum-v1:3:aa", "contentHash": "sha256:x"}}})
    files[ER_MANIFEST] = json.dumps({"runId": "run-2", "llm": {"provider": "none"}, "counters": {
        "RESEARCHER_IDENTITY": {"input": 10, "accepted": 3, "rejected": 1, "unresolved": 4, "conflict": 0, "overflow": 0, "invalid": 2,
                                "byPathOutcome": {"EXACT_IDENTIFIER/ACCEPTED": 3}},
        "WORK": {"input": 5, "accepted": 0, "rejected": 1, "unresolved": 1, "conflict": 1, "overflow": 2, "invalid": 0}}})
    files["spark/compare-phase15.json"] = json.dumps([{"item": "runId", "result": "DIFFERENT"}, {"item": "codeVersion", "result": "EQUAL"}])
    files["hadoop/out/snapshot-x/run-h/_run-manifest.json"] = json.dumps({"runId": "run-h", "inputPath": "@ROOT@/hadoop/in",
                                                                          "variable": {"elapsedMillisTotal": 5}})
    files["hadoop/out/snapshot-x/run-h/part-00000"] = "row @ROOT@/x\n"
    files["hadoop/export/snapshot-x/run-h/works.jsonl"] = '{"w":1}\n'
    files["er/raw/run-00000000000000000000000000000002/decisions.jsonl"] = '{"d":1}\n'
    files["manifest.json"] = json.dumps({"host": "Kims-MacBook-Pro.local", "root": "@ROOT@"})
    files["stage-times.json"] = "{}\n"
    files["hadoop/compare-phase15.json"] = "[]\n"
    files["spark/config/derivation.diff"] = '< x\n---\n> checkpointDir = "@ROOT@/spark/checkpoints"\n'
    files["logs/hadoop.stdout"] = "jsonl export: @ROOT@/hadoop/export\n"
    files["logs/hadoop.stderr"] = ""
    files["logs/spark-b.stderr"] = "".join("line %d on 10.0.0.91 by @USER@\n" % i for i in range(450))
    files["logs/smoke.out"] = "::ok:: 127.0.0.1\n"
    files["logs/spark-jvm-opens.txt"] = " --add-opens=java.base/java.lang=ALL-UNNAMED\n"
    abs_p0 = os.path.join(root, p0)
    for rel, text in files.items():
        w(root, p0 + "/" + rel, text.replace("@ROOT@", abs_p0).replace("@USER@", "tester"))
    sums = "".join("%s  ./%s\n" % (L.sha256_file(os.path.join(abs_p0, rel)), rel) for rel in sorted(files))
    w(root, p0 + "/SHA256SUMS", sums)
    return p0


def e_files(root):
    edge_ok = item("COAUTHOR_EDGE", "ev-coauthor-edge-" + "1" * 32, {
        "edgeId": E1, "researcherId": A, "coauthorId": B, "coauthorName": "Bob Beta", "window": "1996-2009",
        "jointPublicationCount": 1, "firstYear": 2008, "lastYear": 2008, "supportingWorkIds": [W1], "supportComplete": True})
    edge_bad = item("COAUTHOR_EDGE", "ev-coauthor-edge-" + "2" * 32, {
        "edgeId": E2, "researcherId": A, "coauthorId": C, "window": "1996-2009", "jointPublicationCount": 2,
        "supportingWorkIds": [W2], "supportComplete": True})
    ident = item("IDENTITY_RESOLUTION", "ev-identity-resolution-" + "3" * 32, {
        "researcherId": A, "displayName": "Ann Alpha", "topCoauthors": [{"researcherId": B}]})
    path = item("GRAPH_PATH", "ev-graph-path-" + "4" * 32, {
        "sourceId": A, "targetId": B, "window": "1996-2009", "status": "FOUND", "distance": 1,
        "hops": [{"edgeId": E1, "fromId": A, "toId": B, "supportingWorkIds": [W1]}]})
    queries = [
        {"id": "g01", "kind": "graph-style", "form": "coauthors", "control": False, "labels": ["Bob Beta"],
         "question": "Who are the coauthors of Ann Alpha?", "sourceKeys": ["reference/x/AB08"]},
        {"id": "g02", "kind": "graph-style", "form": "coauthors", "control": True, "labels": ["Cy Gamma", "Di Delta"],
         "question": "Who are the coauthors of Ann Alpha (control)?", "sourceKeys": []},
        {"id": "p01", "kind": "graph-style", "form": "connection", "control": False, "labels": ["Ann Alpha", "Bob Beta"],
         "question": "How are Ann Alpha and Bob Beta connected?", "sourceKeys": ["reference/x/AB08"]},
        {"id": "t01", "kind": "text-style", "form": "title", "labels": ["Cy Gamma"], "targetWorkIds": [W2],
         "question": "Who wrote T2?", "sourceKeys": [], "expectedBehaviour": "likely abstain: no title lookup"},
        {"id": "u01", "kind": "unsupported", "labels": [], "question": "Nobody?", "sourceKeys": [],
         "unsupportedType": "absent-person", "expectedBehaviour": "abstain"},
    ]
    qs = {"rule": "experiment-queryset/5", "schema": "experiment-queryset-v1", "queries": queries}
    lists = [
        {"id": "g01", "kind": "graph-style", "lists": {
            "graph-only": [{"rank": 1, "evidenceId": ident["evidenceId"], "channel": "graph", "relevant": False, "labelsMatched": []},
                           {"rank": 2, "evidenceId": edge_ok["evidenceId"], "channel": "graph", "relevant": True, "labelsMatched": ["Bob Beta"]}],
            "vectors-only": [],
            "fused": [{"rank": 1, "evidenceId": edge_ok["evidenceId"], "channel": "graph", "relevant": True, "labelsMatched": ["Bob Beta"]}]}},
        {"id": "g02", "kind": "graph-style", "lists": {
            "graph-only": [{"rank": 1, "evidenceId": edge_bad["evidenceId"], "channel": "graph", "relevant": True, "labelsMatched": ["Cy Gamma"]}],
            "vectors-only": [], "fused": [{"rank": 1, "evidenceId": edge_bad["evidenceId"], "channel": "graph", "relevant": True,
                                           "labelsMatched": ["Cy Gamma"]}]}},
        {"id": "p01", "kind": "graph-style", "lists": {
            "graph-only": [{"rank": 1, "evidenceId": edge_ok["evidenceId"], "channel": "graph", "relevant": True, "labelsMatched": ["Bob Beta"]}],
            "vectors-only": [], "fused": [{"rank": 1, "evidenceId": edge_ok["evidenceId"], "channel": "graph", "relevant": True,
                                           "labelsMatched": ["Bob Beta"]}]}},
        {"id": "t01", "kind": "text-style", "lists": {"graph-only": [], "vectors-only": [], "fused": []}},
        {"id": "u01", "kind": "unsupported", "lists": {"graph-only": [], "vectors-only": [], "fused": []}},
    ]

    def rec(qid, kind, abstained, items, claims, vclaims, reason=None):
        return {"queryRef": qid, "kind": kind, "evidence": {"graphEvidence": items, "semanticContext": []} if items else "not recorded",
                "explain": {"verification": {"abstained": abstained, "abstentionReason": reason, "claims": vclaims},
                            "scoreComponents": {"items": [{"evidenceId": i["evidenceId"], "channel": "graph"} for i in items]}},
                "answer": {"answer": {"summary": "summary of " + qid}, "claims": claims}}

    recs = [
        rec("g01", "graph-style", False, [ident, edge_ok, path],
            [{"claimId": "c1", "verificationStatus": "VERIFIED", "evidenceIds": [edge_ok["evidenceId"]],
              "text": "In 1996-2009, Ann Alpha coauthored 1 publications with Bob Beta (" + B + ")."},
             {"claimId": "c2", "verificationStatus": "VERIFIED", "evidenceIds": [path["evidenceId"]],
              "text": "Ann Alpha reaches Bob Beta in 3 hops."}],
            [{"status": "VERIFIED"}, {"status": "VERIFIED"}]),
        rec("g02", "graph-style", False, [edge_bad],
            [{"claimId": "c1", "verificationStatus": "VERIFIED", "evidenceIds": [edge_bad["evidenceId"]],
              "text": "Ann Alpha coauthored 2 publications with Cy Gamma."},
             {"claimId": "c2", "verificationStatus": "UNSUPPORTED", "evidenceIds": [], "text": "Removed."}],
            [{"status": "VERIFIED"}, {"status": "UNSUPPORTED"}, {"status": "CONFLICTING"}]),
        rec("p01", "graph-style", True, [edge_ok], [], [], "no claim of the answer is supported by the evidence bundle"),
        rec("t01", "text-style", True, [], [], [], "planner: no allowlisted operation matches the question"),
        rec("u01", "unsupported", True, [], [], [], "identity: NOT_FOUND"),
    ]
    out = {
        "e.querySet": wj(root, "experiments/p15-e-retrieval-modes-r2/queryset.json", qs),
        "e.retrievalLists": wl(root, V + "p15-e-retrieval-modes-r2/retrieval-lists.jsonl", lists),
        "e.queries": wl(root, V + "p15-e-retrieval-modes-r2/queries.jsonl", recs),
        "e.summary": wj(root, V + "p15-e-retrieval-modes-r2/summary.json", {"modelCostUsdFromCallLog": 0.5, "modelCostUsdEstimate": 0.4}),
    }
    return out


def perf_files(root):
    out = {}
    qs = []
    # the two shapes of an answered D-r1 query: synchronous (postStatus 200, no resultStatus and no
    # jobState, as 58 of D-r1's 154) and handed off (202, then resultStatus 200 and jobState SUCCEEDED)
    for ms in (100, 200):
        qs.append({"level": 1, "endToEndMs": ms, "postStatus": 200, "stageLatencyMs": {"synthesis": ms // 2}})
    for ms in (300, 400):
        qs.append({"level": 1, "resultStatus": 200, "jobState": "SUCCEEDED", "endToEndMs": ms, "postStatus": 202,
                   "stageLatencyMs": {"synthesis": ms // 2}})
    qs.append({"level": 1, "resultStatus": 200, "endToEndMs": 777, "postStatus": 202})  # hand-off without jobState: not answered
    qs.append({"level": 1, "resultStatus": 500, "jobState": "FAILED", "endToEndMs": 999, "postStatus": 202})
    out["d.queries"] = wl(root, V + "d/queries.jsonl", qs)
    out["d.levels"] = wl(root, V + "d/levels.jsonl", [{"at": "2026-11-22T02:00:00.000Z", "cap": 5, "event": "start", "level": 1},
                                                       {"at": "2026-11-22T02:00:40.000Z", "event": "end", "issued": 5, "level": 1}])
    out["d.summary"] = wj(root, V + "d/summary.json", {"perLevel": {"1": {"throughputQueriesPerSecond": 0.11}},
                                                       "collected": {"apiScaling": {"scaleOut": 0, "scaleIn": 0, "events": []}},
                                                       "modelCostUsdFromCallLog": 0.25, "modelCostUsdEstimate": 0.2})
    rr = {"status": "SUCCEEDED", "exitCode": 0, "startedAt": "2026-11-22T02:00:00Z", "endedAt": "2026-11-22T02:10:00Z", "costBoundUsd": 0.3}
    for k in ("d", "c2", "c3", "f", "a1r5", "a3r5", "b1r3", "b1r4", "b3"):
        out[k + ".runRecord"] = wj(root, V + k + "/run-record.json", dict(rr, status="FAILED" if k == "c3" else "SUCCEEDED"))
    out["c1.sent"] = wl(root, V + "c1/sent.jsonl", [{"exitCode": 252, "successful": 0}, {"exitCode": 252, "successful": 0}])
    worker = {"runDetails": [
        {"startedAt": "2026-11-21T23:13:30Z", "finishedAt": "2026-11-21T23:14:30Z", "counters": {"received": 300}},
        {"startedAt": "2026-11-21T23:15:00Z", "finishedAt": "2026-11-21T23:15:30Z", "counters": {"received": 0}}]}
    ev = [{"description": "Setting desired count to 1.", "startTime": "2026-11-21T17:12:54.500000-06:00", "endTime": "2026-11-21T17:13:24.500000-06:00"},
          {"description": "Setting desired count to 0.", "startTime": "2026-11-21T17:20:30.000000-06:00", "statusCode": "Successful"}]
    for k in ("c2", "c3"):
        out[k + ".summary"] = wj(root, V + k + "/summary.json", {"firstSendAt": "2026-11-21T23:10:00.000Z", "drainSeconds": 270 if k == "c3" else 290,
                                                                 "throughputMessagesPerSecond": 1.1, "messagesSent": 300, "status": "DRAINED_AND_SCALED_IN",
                                                                 "collected": {"scaling": {"events": ev}, "worker": worker}})
    out["c3.recheck"] = wj(root, V + "c3/recheck.json", {"ScalingActivities": [
        {"Description": "Setting desired count to 1.", "StartTime": "2026-11-21T17:12:54.500000-06:00", "EndTime": "2026-11-21T17:13:24.500000-06:00"}]})
    out["f.summary"] = wj(root, V + "f/summary.json", {"firstSendAt": "2026-11-21T23:26:20.000Z", "dlqVisibleAtEnd": 1, "dlqVisibleBaseline": 0,
                                                       "collected": {"scaling": {"events": []}, "worker": {"runDetails": []}}})
    out["f.phases"] = wl(root, V + "f/phases.jsonl", [
        {"at": "2026-11-21T23:26:20.000Z", "phase": "1-valid-and-poison"},
        {"at": "2026-11-21T23:31:00.000Z", "event": "condition-met", "phase": "2-valid-processed"},
        {"at": "2026-11-21T23:48:00.000Z", "event": "condition-met", "phase": "3-poison-in-dlq"},
        {"at": "2026-11-21T23:48:00.000Z", "phase": "3-recovery"},
        {"at": "2026-11-21T23:56:00.000Z", "event": "condition-met", "phase": "4-drained"}])
    cap = {"capacity": {"peakInstancesRunning": 3, "instances": [
        {"createdAt": "2026-11-22T08:42:00Z", "readyAt": "2026-11-22T08:45:00Z", "instanceType": "m6g.xlarge"},
        {"createdAt": "2026-11-22T08:42:30Z", "readyAt": "2026-11-22T08:45:30Z", "instanceType": "m6g.xlarge"},
        {"createdAt": "2026-11-22T08:50:00Z", "readyAt": "2026-11-22T08:52:00Z", "instanceType": "m6g.xlarge"}],
        "timeline": [{"event": "released"}, {"event": "released"}]}}
    for k, key in (("a1r5", "hadoopCluster"), ("b1r3", "hadoopCluster"), ("b1r4", "hadoopCluster"), ("a3r5", "sparkCluster"), ("b3", "sparkCluster")):
        out[k + ".collected"] = wj(root, V + k + "/collected-summary.json", {key: cap})
    for k, usd in (("combinedA", "0.358"), ("combinedB", "0.718")):
        out[k + ".summary"] = wj(root, V + k + "/experiment-summary.json", {"costEstimateUsd": 0.1, "costNotes": [
            "hadoop EMR instance-hours %s x 0.193 USD" % usd, "er task window 0.130 h x 0.06586 USD (upper bound)", "not estimated here: Anthropic"]})
    return out


def er_files(root):
    per = {"RESEARCHER_IDENTITY": {"input": 10, "accepted": 4, "rejected": 1, "unresolved": 3, "conflict": 0, "overflow": 0, "invalid": 2},
           "WORK": {"input": 4, "accepted": 1, "rejected": 1, "unresolved": 0, "conflict": 0, "overflow": 2, "invalid": 0},
           "llm": {"llmDecided": 2, "llmFailedClosed": 1, "llmSkipped": 5}}
    return {"a2r5.collected": wj(root, V + "a2/collected-summary.json", {"er": {"erRunId": "run-a2", "outcome": "OK", "decisionsPerTask": per}}),
            "b2.collected": wj(root, V + "b2/collected-summary.json", {"er": {"erRunId": "run-b2", "outcome": "OK", "decisionsPerTask": per}}),
            "a3r5.runManifest": wj(root, V + "a3r5/_run-manifest.json", {"runId": "run-a3", "invariantsChecked": ["x"], "invariantFailures": []}),
            "b3.runManifest": wj(root, V + "b3/_run-manifest.json", {"runId": "run-b3", "invariantsChecked": ["x"], "invariantFailures": ["f"]})}


def gold(root):
    split = {"status": "FROZEN", "splitVersion": "entity-work-grouped-split/7", "manifestSha256": "f" * 64, "heldOutPairs": 2, "labelledPairs": 5}
    rels = {"splitManifest": wj(root, "docs/split.json", split), "labels": w(root, "docs/labels.csv", "pairId,label\n"),
            "rule2Labels": w(root, "docs/rule2.csv", "pairId,label\n"), "queue": w(root, "docs/queue.jsonl", "{}\n"),
            "approvalRecord": w(root, "docs/approval.md", "APPROVED\n")}
    g = {k: {"path": v, "sha256": L.sha256_file(os.path.join(root, v))} for k, v in rels.items()}
    g["splitManifest"]["manifestSha256Field"] = split["manifestSha256"]
    g.update({"splitVersion": split["splitVersion"], "heldOutPairs": 2, "labelledPairs": 5})
    return g


def factory_tree(root):
    w(root, "docs/agent-runs/phase-01/agent-reports/p1-wo-01-build-engineer-report.md",
      "STATUS: DONE\nOWNER: build-engineer\nWORK ORDER: P1-WO-01 build\nBLOCKED-ON OWNER: none\nBLOCKED-ON EVIDENCE: none\n")
    w(root, "docs/agent-runs/phase-01/agent-reports/p1-wo-02-rag-engineer-report.md",
      "STATUS: PARTIAL\nOWNER: rag-engineer\nWORK ORDER: P1-WO-02\nBLOCKED-ON OWNER: storage-engineer must add X\nBLOCKED-ON EVIDENCE: none\n"
      "RISKS: PreToolUse:Write hook error: BLOCKED by .claude/hooks/guard-dangerous.sh\n")
    w(root, "docs/agent-runs/phase-01/agent-reports/p1-repair-01-rag-engineer-report.md",
      "STATUS: DONE\nOWNER: rag-engineer\nWORK ORDER: repair of review finding 2\nBLOCKED-ON OWNER: none\nBLOCKED-ON EVIDENCE: missing approval record\n")
    w(root, "docs/agent-runs/phase-01/agent-reports/p1-wo-03-infra-engineer-report.md",
      "STATUS: DECLINED\nOWNER: infra-engineer\nThe request is outside its territory; declined and routed.\n")
    w(root, "docs/agent-runs/phase-01/reviews/round-01-code-reviewer.md",
      "VERDICT: REQUEST CHANGES\n1. HIGH (rag-engineer): x\n2a. MEDIUM, y\n- F3 LOW z\n- F3 LOW z again\nNo HIGH finding.\n## Findings (LOW only)\n")
    w(root, "docs/agent-runs/phase-01/reviews/round-02-code-reviewer.md", "Verdict: APPROVE WITH CONDITIONS\n**M1 MAJOR: w**\n")
    w(root, "docs/agent-runs/phase-01/run-status.md", "- 2026-11-01: Human: \"go\".\n- 2026-11-02: the human approved the plan.\n- note\n")
    w(root, "docs/agent-runs/phase-01/human-gate.md", "gate\n")
    w(root, "docs/agent-runs/phase-01/commit.txt", "abc\n")
    w(root, "docs/agent-runs/phase-01/verification/log.md", "PreToolUse hook error BLOCKED (ignored: verification)\n")
    w(root, "docs/agent-runs/phase-01/work-orders/P1-WO-01.md", "STATUS: DONE (ignored: work order)\n")


def build(root, extra_inputs=None):
    """Writes the fixture world under root and returns (manifest path, manifest dict)."""
    import factory_metrics as F
    inputs = {}
    for k, rel in list(e_files(root).items()) + list(perf_files(root).items()) + list(er_files(root).items()):
        inputs[k] = {"path": rel, "sha256": L.sha256_file(os.path.join(root, rel))}
    rel = w(root, "datasets/dblp.xml", '<?xml version="1.0" encoding="ISO-8859-1"?>\n<dblp>\n'
            '<incollection mdate="x" key="reference/x/AB08"><author>Ann Alpha</author><author>Bob Beta 0001</author>'
            '<title>T&uuml;1.</title><year>2008</year></incollection>\n'
            '<incollection mdate="x" key="reference/x/CX08"><author>Cy Gamma</author><title>T2</title><year>2008</year></incollection>\n</dblp>\n')
    inputs["dblp.extract"] = {"path": rel, "sha256": L.sha256_file(os.path.join(root, rel))}
    w(root, "modules/spark/src/test/scala/GraphSpec.scala",
      'class G {\n  test("triangle: degree and pair weights") {}\n  test(\n    "star: one community, coreness 1, bridge PC 0"\n  ) {}\n'
      '  test("unrelated name") {}\n}\n')
    w(root, "modules/er/src/test/scala/AbstainSpec.scala", 'class A { test("adjudicator abstains and fails closed") {} }\n')
    p0 = p0_tree(root)
    factory_tree(root)
    if extra_inputs:
        inputs.update(extra_inputs)
    phases = ["phase-01"]
    m = {
        "schema": "p16-evaluation-manifest/1",
        "benchmark": {"eQuerySet": {"rule": "experiment-queryset/5", "sha256": inputs["e.querySet"]["sha256"]}, "erGoldSet": gold(root)},
        "statistics": {"bootstrap": {"seed": 7, "resamples": 200, "confidence": 0.95}},
        "p0": {"root": p0, "sha256sumsSha256": L.sha256_file(os.path.join(root, p0, "SHA256SUMS")), "sparkRunDir": RUN,
               "erManifest": ER_MANIFEST, "freeze": {"files": ["manifest.json", "stage-times.json", "spark/config/derivation.diff"],
                                                       "extraLogs": ["logs/smoke.out"]}},
        "inputs": inputs,
        "groups": {"2-graph-correctness": {"sparkTestDir": "modules/spark/src/test/scala"},
                   "1-entity-resolution": {"abstentionTestDirs": ["modules/er/src/test/scala"]}},
        "factoryCountingRules": {"phases": phases, "scanDigestSha256": F.tree_digest(F.scan_files(root, phases))},
    }
    mp = os.path.join(root, "suite.json")
    with open(mp, "w", encoding="utf-8") as fh:
        json.dump(m, fh, indent=1)
    return mp, m


def sha(s):
    return hashlib.sha256(s.encode()).hexdigest()
