#!/usr/bin/env python3
"""Builds the Phase 16 suite files (owner: experiment-engineer; P16-WO-01; rule p16-manifest-build/2):

  experiments/p16-evaluation/suite.json                      the suite definitions (schema
      p16-evaluation-manifest/1): every metric's definition, input pins (path + sha256), benchmark
      version, statistics, factory counting rules; written here once, pins computed from the files;
  experiments/p16-evaluation/p16-evaluation.manifest.json    experiment-manifest-v1 for
      scripts/run-experiment.sh: the offline suite (groups 1-7 except the held-out run); its
      command quotes suite.json's sha256, so approving it approves the definitions;
  experiments/p16-evaluation/p16-er-held-out.manifest.json   experiment-manifest-v1: the single
      held-out run with the D2b LLM path (command run_er_held_out.sh: the WO-01b/WO-01d entry, run by the human).

Reads files to hash them only (label files included: hashed, never parsed). Existing files are
replaced only with --replace (a replaced file has a new sha256 and needs a new human record).

  python3 -I experiments/p16-evaluation/build_manifest.py [--replace]
"""
import argparse
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import factory_metrics as F  # noqa: E402
import p16lib as L  # noqa: E402

REPO = L.REPO_ROOT
V = "docs/agent-runs/phase-15/verification/experiments/"
PHASES = ["phase-00", "phase-01", "phase-02", "phase-03", "phase-04", "phase-05", "phase-06", "phase-07", "phase-08",
          "phase-09", "phase-10", "phase-11", "phase-12", "phase-13", "phase-13b", "phase-14", "phase-15"]
SPLIT = "docs/agent-runs/phase-13b/verification/split-manifest-v7.json"
ENTRY = ('sbt -batch "set ThisBuild / bgCopyClasspath := false" "services/runMain org.scholarchain.services.er.HeldOutLlmEvaluationMain evaluate-held-out-llm '
         '--queue modules/entity-resolution/review-queue/review-queue.jsonl '
         '--labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv '
         '--rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv '
         '--split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json '
         '--approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md '
         '--evaluation-approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md '
         '--out-dir target/experiments/p16-er-held-out/raw-run-01/held-out"')
ENV_NAMES = ("the human sets AWS_PROFILE (own apply profile) and exports short-lived environment values with "
             "`aws configure export-credentials --profile <own apply profile> --format env` from a principal allowed "
             "secretsmanager:GetSecretValue on scholarchain-course/anthropic (ScholarChainReadOnly is not); the Java SDK of this "
             "build has no sts, sso or signin module, so it cannot resolve an assume-role or aws login profile, and environment "
             "values take precedence over AWS_PROFILE. The wrapper refuses, by name only, an unset AWS_PROFILE or AWS_ACCESS_KEY_ID, "
             "any AWS_ENDPOINT_URL* and any inherited SCHOLARCHAIN_*, then sets exactly the entry's allowlist (held_out_env.py, "
             "rule p16-held-out-env/2): read from files, fail closed: SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID (frozen config "
             "held-out-llm-evaluation-p16.json), SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL, SCHOLARCHAIN_MODELS_VERIFICATION_MODEL and "
             "SCHOLARCHAIN_APPLICATION_REGION (infra/terraform/envs/course/course.tfvars); constants: "
             "SCHOLARCHAIN_MODELS_LLM_PROVIDER, SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS, SCHOLARCHAIN_MODELS_MAX_RETRIES, "
             "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS, SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID, "
             "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER. Before the run it writes held-out-env.json (the key-store NAME and the ten "
             "non-secret lines); run_er_held_out.sh --print-env shows them; none is a key")

INPUTS = {
    "e.querySet": "experiments/p15-e-retrieval-modes-r2/queryset.json",
    "e.retrievalLists": V + "p15-e-retrieval-modes-r2/retrieval-lists.jsonl",
    "e.queries": V + "p15-e-retrieval-modes-r2/queries.jsonl",
    "e.summary": V + "p15-e-retrieval-modes-r2/summary.json",
    "e.runRecord": V + "p15-e-retrieval-modes-r2/runner/run-record.json",
    "d.queries": V + "p15-d-query-load-r1/queries.jsonl",
    "d.levels": V + "p15-d-query-load-r1/levels.jsonl",
    "d.summary": V + "p15-d-query-load-r1/summary.json",
    "d.runRecord": V + "p15-d-query-load-r1/runner/run-record.json",
    "c1.sent": V + "p15-c-embedding-backlog/raw-run-01/sent.jsonl",
    "c2.summary": V + "p15-c-embedding-backlog-r2/raw-run-01/summary.json",
    "c2.runRecord": V + "p15-c-embedding-backlog-r2/raw-run-01/runner/run-record.json",
    "c3.summary": V + "p15-c-embedding-backlog-r3/summary.json",
    "c3.runRecord": V + "p15-c-embedding-backlog-r3/runner/run-record.json",
    "c3.recheck": V + "p15-c-embedding-backlog-r3-recheck/scaling-activities-recheck.json",
    "f.summary": V + "p15-f-failure-recovery/summary.json",
    "f.phases": V + "p15-f-failure-recovery/phases.jsonl",
    "f.runRecord": V + "p15-f-failure-recovery/runner/run-record.json",
    "a1r5.collected": V + "p15-a1-hadoop-10k-r5/collected-summary.json",
    "a1r5.runRecord": V + "p15-a1-hadoop-10k-r5/runner/run-record.json",
    "a2r5.collected": V + "p15-a2-er-10k-r5/collected-summary.json",
    "a3r5.collected": V + "p15-a3-spark-10k-r5/collected-summary.json",
    "a3r5.runRecord": V + "p15-a3-spark-10k-r5/runner/run-record.json",
    "a3r5.runManifest": V + "p15-a3-spark-10k-r5/spark/_run-manifest.json",
    "b1r3.collected": V + "p15-b1-hadoop-50k/raw-run-03/collected-summary.json",
    "b1r3.runRecord": V + "p15-b1-hadoop-50k/raw-run-03/runner/run-record.json",
    "b1r4.collected": V + "p15-b1-hadoop-50k/raw-run-04/collected-summary.json",
    "b1r4.runRecord": V + "p15-b1-hadoop-50k/raw-run-04/runner/run-record.json",
    "b2.collected": V + "p15-b2-er-50k/raw-run-02/collected-summary.json",
    "b3.collected": V + "p15-b3-spark-50k/raw-run-01/collected-summary.json",
    "b3.runRecord": V + "p15-b3-spark-50k/raw-run-01/runner/run-record.json",
    "b3.runManifest": V + "p15-b3-spark-50k/raw-run-01/spark/_run-manifest.json",
    "combinedA.summary": "docs/agent-runs/phase-15/verification/derived/combined/combined-a/experiment-summary.json",
    "combinedB.summary": "docs/agent-runs/phase-15/verification/derived/combined/combined-b/experiment-summary.json",
    "derive.finalRuns": "experiments/derive/final-runs.json",
    "derive.committedIndex": "docs/agent-runs/phase-15/verification/derived/INDEX.json",
    "derive.committedSums": "docs/agent-runs/phase-15/verification/derived/SHA256SUMS",
    "dblp.extract": "datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml",
    "replay.dblp": "datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml",
    "replay.dtd": "datasets/schemas/dblp/dblp-2023-06-28.dtd",
    "replay.openalexWorks": "datasets/samples/openalex/openalex-works-sample.jsonl",
    "replay.openalexAuthors": "datasets/samples/openalex/openalex-authors-sample.jsonl",
    "replay.crossrefWorks": "datasets/samples/crossref/crossref-works-sample.jsonl",
    "replay.orcid0": "datasets/samples/orcid/orcid-synthetic-9999-0000-0000-0000.xml",
    "replay.orcid1": "datasets/samples/orcid/orcid-synthetic-9999-0000-0000-0019.xml",
    "replay.orcid2": "datasets/samples/orcid/orcid-synthetic-9999-0000-0000-0027.xml",
    "replay.sparkAppConfig": "target/spark-config/application.conf",
    "replay.sparkAnalyticsConfig": "modules/spark/conf/course/spark-analytics.conf",
}


def sha(rel):
    return L.sha256_file(os.path.join(REPO, rel))


def groups(split_m):
    approval = split_m["freeze"]["approvalRecordPath"]
    return {
        "1-entity-resolution": {
            "decision": "D2, D2b",
            "script": "experiments/p16-evaluation/er_summary.py (rule p16-er/2)",
            "reportBinding": "er_summary.py refuses (exit 2) a held-out report that is not tool er-held-out-report/3 with reportSchemaVersion held-out-report-v3, whose inputs do not name the frozen split manifest by a pinned sha256, or that lacks the top-level byPath or heldOutErrors section (review B finding 6)",
            "metrics": [
                {"id": "precision, recall, recallEndToEnd, F1, confusion (TP, FP, TN, FN, UNRESOLVED, CONFLICT)",
                 "definition": "as the held-out report defines them (er-held-out-report/3 `definitions`), per task and partition, HELD_OUT and the leak-free HELD_OUT subset, with the report's Wilson 95 % intervals; COPIED, never recomputed",
                 "input": "held-out-evaluation-report.json of the ONE held-out run (experiment p16-er-held-out), bound by its sha256",
                 "output": "1-entity-resolution/er-summary.json heldOut"},
                {"id": "metrics by matching path (byPath), with the LLM row (D2b)",
                 "definition": "copied from the held-out report's top-level byPath section (er-held-out-report/3; llmRowPresent says whether an LLM_ADJUDICATED cell exists)",
                 "input": "the held-out report", "output": "er-summary.json heldOut.byPath"},
                {"id": "error analysis",
                 "definition": "every held-out false match, false non-match and missed match, copied from the report's top-level heldOutErrors; the cause class is assigned from the listed features by the human or documentation-engineer (rubric), not by this suite; this suite never joins labels itself",
                 "input": "the held-out report", "output": "er-summary.json heldOut.heldOutErrors"},
                {"id": "coverage, unresolved rate, conflict rate, invalid share, overflow share",
                 "definition": "per task: decided = accepted + rejected + unresolved + conflict; coverage = (accepted + rejected) / decided; unresolved rate = unresolved / decided; conflict rate = conflict / decided; invalid share = invalid / input; overflow share = overflow / input; Wilson intervals",
                 "input": "a2r5.collected, b2.collected, P0 ER manifest counters", "output": "er-summary.json coverage"},
                {"id": "decisions by path on production data",
                 "definition": "P0 byPathOutcome counters (outcome counts per resolution path on the 10k data; NOT gold metrics)",
                 "input": "P0 ER manifest", "output": "er-summary.json decisionsByPathProduction"},
                {"id": "LLM abstention",
                 "definition": "A2-r5 and B2 llm counters (llmDecided, llmFailedClosed, llmSkipped and reasons) and the abstention and fail-closed tests by name; their pass/fail from the fresh-clone sbt clean check",
                 "input": "a2r5.collected, b2.collected, test sources", "output": "er-summary.json coverage.*.llm, abstentionTests"}],
            "abstentionTestDirs": ["modules/entity-resolution/src/test/scala", "modules/services/src/test/scala"],
            "wo03Commands": {
                "status": "WIRED (round 2): the single entry of P16-WO-01b and WO-01d is both the resolver run on the gold review queue and the one held-out evaluation; plain evaluate-held-out must NOT also run",
                "experiment": "p16-er-held-out (p16-er-held-out.manifest.json; command experiments/p16-evaluation/run_er_held_out.sh, run once by the human)",
                "entry": ENTRY,
                "splitManifest": SPLIT, "splitApprovalRecord": approval,
                "outputs": "<outputDir>/held-out/held-out-evaluation-report.json and .md (er-held-out-report/3: byPath incl. the LLM row, heldOutErrors), <outputDir>/held-out/run/<runId>/ (adjudication/adjudications.jsonl), and the once-only claim docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json (frozen and committed in WO-03)",
                "exitCodes": "entry 2 usage, 3 config, 4 dependency, 8 internal; the evaluation's 0 written, 1 refused, 2 usage or input pass through; sbt runMain is not forked, so the wrapper takes the exit code from the last held_out_llm_evaluation_run summary line (exitCode), else sbt's own",
                "modelCalls": "counters.modelCallsStarted of the summary line -> counters.json totalQueries; report inputs.llmEvaluation.providerCalls recorded beside it in held-out-run.json",
                "collect": "python3 -I experiments/p16-evaluation/er_summary.py --manifest experiments/p16-evaluation/suite.json --held-out-report target/experiments/p16-er-held-out/raw-run-01/held-out/held-out-evaluation-report.json --out target/experiments/p16-er-held-out/collected-er-summary"}},
        "2-graph-correctness": {
            "decision": "D3", "script": "experiments/p16-evaluation/graph_correctness.py (rule p16-graph/1; evidence checks p16-evidence-check/2)",
            "sparkTestDir": "modules/spark/src/test/scala",
            "metrics": [
                {"id": "referential integrity", "definition": "per edge label: edges whose :START_ID and :END_ID are nodes of the expected labels / edges (AUTHORED Researcher->Work, COAUTHORED_WITH Researcher->Researcher, PUBLISHED_IN Work->Venue, HAS_TOPIC Work->Topic, AFFILIATED_WITH Researcher->Institution); edge-support rows whose edgeId, workId, researcherA and researcherB resolve / rows", "input": "P0 neptune/*/part-*.csv and jsonl/edge-support", "output": "2-graph-correctness/graph-correctness.json referentialIntegrity"},
                {"id": "duplicate rate", "definition": "repeated :ID / rows per label; repeated unordered COAUTHORED_WITH endpoint pairs per window / edges; Work groups sharing (normalizedTitle, year) as an indicator only", "input": "P0 neptune CSV", "output": "duplicateRate"},
                {"id": "orphan rate", "definition": "nodes without their defining relation / nodes: Researcher and Work without AUTHORED, Venue without PUBLISHED_IN, Topic without HAS_TOPIC, Institution without AFFILIATED_WITH", "input": "P0 neptune CSV", "output": "orphanRate"},
                {"id": "coauthor-edge support rate", "definition": "COAUTHORED_WITH edges with (a) edge-support rows, (b) distinct support works = jointPublicationCount, (c) both endpoints AUTHORED every support work, (d) support work years in the window / edges; each condition also alone", "input": "P0 neptune CSV, jsonl/edge-support", "output": "coauthorEdgeSupport"},
                {"id": "Phase 15 counters", "definition": "invariantsChecked and invariantFailures of the A3-r5, B3 and P0 Spark run manifests; P0 versus A3-r5 equality rows", "input": "a3r5.runManifest, b3.runManifest, P0 _run-manifest.json, P0 spark/compare-phase15.json", "output": "phase15Counters, p0VersusA3r5"},
                {"id": "known small-graph tests (degree, component, path, community, bridge, k-core)", "definition": "test(...) names in the Spark module tests matching each category's keyword pattern, cited by file, line and name; pass/fail from the WO-03 fresh-clone sbt clean check", "input": "modules/spark/src/test/scala at the run commit", "output": "knownSmallGraphTests"},
                {"id": "sampled provenance audit", "definition": "20 distinct evidence items of the answered E-r2 bundles with the smallest sha256('p16-provenance-sample/1|' + evidenceId); each traced to local graph rows, work IDs, DBLP keys and the pinned DBLP extract (record found; researcher display names without homonym suffix among the record's authors; record year = Work year); humanVerdict left for the human", "input": "e.queries, P0 graph, dblp.extract", "output": "provenanceAudit, provenance-audit-sheet.csv"}]},
        "3-retrieval": {
            "decision": "D4", "script": "experiments/p16-evaluation/retrieval_metrics.py (rule p16-retrieval/2)",
            "metrics": [
                {"id": "Recall@K (K = 1, 3, 5, 10) and recall over the whole list", "definition": "|union of labelsMatched over the top K| / |labels|; scored queries = the labelled questions (34); an empty list scores 0", "input": "e.retrievalLists, e.querySet", "output": "3-retrieval/retrieval-metrics.json"},
                {"id": "Precision@K", "definition": "relevant items in the top K / K (K always the denominator); the labels are binary, which supports it", "input": "e.retrievalLists", "output": "retrieval-metrics.json"},
                {"id": "MRR", "definition": "mean of 1 / rank of the first relevant item (0 when none)", "input": "e.retrievalLists", "output": "retrieval-metrics.json"},
                {"id": "nDCG", "definition": "graded nDCG: NOT APPLICABLE (no graded labels). binaryNdcg@K is a labelled extra: binary gain, ideal over min(K, relevant items retrieved)", "output": "retrieval-metrics.json gradedNdcg, binaryNdcg@K"},
                {"id": "modes", "definition": "graph-only (channel graph), vectors-only (channel semantic), fused (all, fused order): three views of ONE fused retrieval (ablation)"},
                {"id": "strata", "definition": "headline: headline-all (labelled questions without the connection form), graph-style-coauthors, coauthors-without-controls, text-style; apart: connection (p01-p08 and c02; labels = the two subjects named in the question, relevance a substring match, so near-true by construction: reported as 'the subjects' evidence was retrieved'); labelled POOLED figures with the connection questions included (all, graph-style), never the headline (review B finding 2)"},
                {"id": "intervals", "definition": "p16-bootstrap/1 over scored queries"},
                {"id": "relevance consistency", "definition": "each frozen relevant flag re-derived from queries.jsonl, the fetched sources and the labels by the experiment-retrieval-modes/5 rule; disagreements reported; the frozen flag is scored"},
                {"id": "OpenSearch comparison", "definition": "MISSING: OpenSearch was not built (optional)"}]},
        "4-answer-quality": {
            "decision": "D5", "script": "experiments/p16-evaluation/answer_quality.py (rule p16-answer-quality/2)",
            "metrics": [
                {"id": "claim support rate", "definition": "returned claims VERIFIED / returned claims; and verifier claims VERIFIED / verifier claims (abstained answers included); Wilson intervals", "input": "e.queries", "output": "4-answer-quality/answer-quality.json"},
                {"id": "contradiction rate", "definition": "verifier claims CONFLICTING / verifier claims"},
                {"id": "coauthor-edge validity", "definition": "COAUTHOR_EDGE items cited by VERIFIED returned claims valid by p16-evidence-check/2 against the P0 graph (edge exists, endpoints, window, joint count, support set, works exist, both authored, years in window) / such items with a verdict; also over all edge items of answered bundles; items whose endpoints are absent locally (the 9 model-adjudicated pairs) counted apart"},
                {"id": "graph-path validity", "definition": "GRAPH_PATH items: hops exist, endpoints and windows match, chain continuous from source to target, distance = hops, hop works valid; a path with a hop missing locally and an endpoint absent from the local graph (the 9 model-adjudicated pairs) is counted apart as notInLocalGraph, as are identity and metric items of an absent researcher (review B finding 8)"},
                {"id": "supporting-publication validity", "definition": "distinct (question, work, people) triples cited through edge, path and metric items of VERIFIED claims where the work is a local Work node AUTHORED by every named researcher / triples"},
                {"id": "identifier accuracy", "definition": "identifiers in VERIFIED returned claim texts found in the text of the evidence the claim cites / identifiers; researcher, edge and work identifiers that exist in the P0 graph: found / (checked - absentLocally), where researcher and coauthor-edge IDs absent locally (the 9 model-adjudicated pairs) are counted apart and a work ID not found is a miss (review B finding 8)"},
                {"id": "numerical accuracy", "definition": "numbers in VERIFIED returned claim texts (identifiers removed) equal to, or rounding at the claim's decimals to, a number of the cited evidence / numbers"},
                {"id": "abstention quality", "definition": "designed-unsupported questions (8) that abstained or returned no VERIFIED claim / 8; false abstentions (headline) = labelled graph-style questions not expected to abstain that abstained / such questions; the 10 designed 'likely abstain' title questions reported apart; all 34 labelled as a labelled extra (review B finding 4)"},
                {"id": "human rating rubric", "definition": "human-rating-sheet.csv: one row per answered question, usefulness 1-5 and clarity 1-5, empty for the human; no LLM judge"}]},
        "5-performance-elasticity": {
            "decision": "D6", "script": "experiments/p16-evaluation/performance.py (rule p16-performance/2)",
            "metrics": [
                {"id": "throughput, p50, p95, p99, errors (D-r1 by client level)", "definition": "answered = postStatus 200 (synchronous: D-r1 records no resultStatus and no jobState for it) or postStatus 202 with resultStatus 200 and jobState SUCCEEDED (a missing jobState is not success; review B finding 7); answeredSynchronous and answeredHandedOff reported; errors = queries - answered; throughput = answered / level wall seconds (levels.jsonl); end-to-end latency percentiles p16-percentile/1 over answered queries with p16-bootstrap/1 intervals; p99 = max when n < 100; stage latencies p50 and p95", "input": "d.queries, d.levels, d.summary", "output": "5-performance-elasticity/performance.json queryLoad, query-load-levels.csv"},
                {"id": "scaling delay", "definition": "embedding worker (C-r2, C-r3, F): first scale-out start - first send; scale-out activity duration; first worker start - first send; drain seconds; scale-in start - end of the last worker run that received messages. EMR (A1-r5, A3-r5, B1 attempts 7 and 8, B3): per instance readyAt - createdAt, initial capacity ready, scale-out instances, released events. API service: scale-out and scale-in counts in D-r1 (none: documented limitation)", "input": "c2.*, c3.*, f.*, a1r5.*, a3r5.*, b1r3.*, b1r4.*, b3.*, d.summary"},
                {"id": "recovery time", "definition": "F: poison to dead letter = 3-poison-in-dlq condition - 1-valid-and-poison send; recovery = 4-drained condition - 3-recovery send; DLQ delta; worker totals against the contract", "input": "f.summary, f.phases"},
                {"id": "estimated cost", "definition": "combined A and B costEstimateUsd and their parsed costNotes components; D-r1 and E-r2 model-call list-price estimates; C and F not estimated (bounds shown); largest cost drivers = components sorted by USD; the Phase 15 billed figure quoted from the human, not raw data", "input": "combinedA.summary, combinedB.summary, d.summary, e.summary, c2/c3/f run records"},
                {"id": "variability", "definition": "bootstrap over queries (D); spread across C-r2/C-r3 and the two B1 attempts; single runs labelled one run"}]},
        "6-agentic-factory": {
            "decision": "D7", "script": "experiments/p16-evaluation/factory_metrics.py (rule p16-factory/2)",
            "metrics": [{"id": "M1-M8", "definition": "see factoryCountingRules", "input": "docs/agent-runs/phase-00 .. phase-15 (scan set pinned by scanDigestSha256)",
                         "output": "6-agentic-factory/factory-metrics.json, factory-matches.jsonl, factory-units.jsonl, human-rewrite-sheet.csv"}]},
        "7-reproducibility": {
            "decision": "D8",
            "metrics": [
                {"id": "clean-checkout build", "definition": "git clone of the repository at the signed commit into a new scratch directory, then `sbt clean check` and `scripts/check.sh` there; exit codes and full logs kept"},
                {"id": "replay of the bounded pipeline (local)", "definition": "replay_local_10k.sh twice (target/p16-replay-1, target/p16-replay-2); determinism_compare.py replay of each against P0 (rule p16-determinism/1: EQUAL_RAW, EQUAL_NORMALIZED, EQUAL_MASKED, DIFFERENT, missing, extra; run IDs; Spark table digests)", "input": "replay.*, P0"},
                {"id": "deployment from an approved plan", "definition": "cited, not repeated: the Phase 15 deploy records (plan sha256 and git-sha binding) under docs/agent-runs/phase-15/; no Phase 16 deployment (D1)"},
                {"id": "regenerate tables and plots", "definition": "derive_all.py --list experiments/derive/final-runs.json --out target/derived/p16-regenerated, then determinism_compare.py tree against docs/agent-runs/phase-15/verification/derived (byte for byte); and this suite run twice (run-01, run-02) and tree-compared", "input": "derive.finalRuns, derive.committedIndex, derive.committedSums"},
                {"id": "limitation", "definition": "no new AWS replay or deployment in Phase 16 (D1); the AWS evidence for both is Phase 15's"}]},
    }


def build():
    inputs = {}
    for k, p in sorted(INPUTS.items()):
        inputs[k] = {"path": p, "sha256": sha(p), "bytes": os.path.getsize(os.path.join(REPO, p))}
    src = V + "p15-e-retrieval-modes-r2/sources"
    for fn in sorted(os.listdir(os.path.join(REPO, src))):
        if fn.endswith(".json"):
            p = src + "/" + fn
            inputs["e.source." + fn[:-5]] = {"path": p, "sha256": sha(p), "bytes": os.path.getsize(os.path.join(REPO, p))}
    inputs["replay.sparkAppConfig"]["note"] = ("gitignored, generated before Phase 16; the file P0's Spark run read as --config "
                                               "(its _run-manifest input config-v1); present only in this working tree, so a replay "
                                               "from a fresh clone refuses")
    files = F.scan_files(REPO, PHASES)
    sm = L.load_json(os.path.join(REPO, SPLIT))
    return {
        "schema": "p16-evaluation-manifest/1",
        "suiteId": "p16-evaluation",
        "suiteVersion": "p16-evaluation/1",
        "status": "PROPOSED: built by P16-WO-01; not approved. Run only as the experiment p16-evaluation (p16-evaluation.manifest.json, whose command quotes this file's sha256) through scripts/run-experiment.sh after the human's record (D9). The held-out run is the separate experiment p16-er-held-out (the WO-01b/WO-01d entry, run once by the human).",
        "owner": "experiment-engineer",
        "workOrder": "P16-WO-01 (build); P16-WO-03 (the one run)",
        "authority": "docs/agent-runs/phase-16/prompt.md D1-D12 and D9b; docs/agent-runs/phase-16/work-orders/P16-WO-01-experiment-engineer.md",
        "hypothesis": "A measurement suite, not a hypothesis test: it measures groups 1-7 of the README Phase 16 work order on the frozen Phase 15 outputs and local runs, with definitions fixed here before any count or metric is computed. Nothing in the suite is a pass criterion for the system.",
        "builtOnCommit": "ee922ceacdd98f315e27c3639f8f55757b14dc41",
        "builtBy": "experiments/p16-evaluation/build_manifest.py (rule p16-manifest-build/2)",
        "commitShaRule": "the run records git HEAD (run.json commitSha); it must be the commit the human's evaluation record names (commit 1 of D12)",
        "environment": {"host": "local macOS arm64 (the human's machine)", "python": "python3 3.9 or later, standard library only, run with -I",
                        "java": "openjdk 17 (replays only)", "sbt": "sbt 1.12 (replays and the fresh-clone check only)",
                        "network": "none; sbt must resolve from the local Coursier cache (a download is a deviation to report)"},
        "costBoundUsd": 0,
        "awsCalls": "none",
        "modelCalls": "none by this suite. D2b (the held-out LLM row) is governed by WO-01b, WO-01c and their own human records; this suite only copies the held-out report",
        "experiments": {
            "p16-evaluation": {"manifest": "experiments/p16-evaluation/p16-evaluation.manifest.json",
                               "record": "docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md",
                               "runs": "experiment-engineer (scripts/run-experiment.sh --execute) in WO-03",
                               "binding": "its command passes --suite-sha256 <sha256 of this file>; run_suite.py and run_p16_evaluation.sh refuse any other suite file"},
            "p16-er-held-out": {"manifest": "experiments/p16-evaluation/p16-er-held-out.manifest.json",
                                "record": "docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md",
                                "runs": "the human (--execute; Secrets Manager read with the human's profile); experiment-engineer does the dry run, collects with er_summary.py --held-out-report and freezes",
                                "command": ENTRY, "requiredEnvironment": ENV_NAMES},
            "rule": "records are human-written (guarded names); scripts/run-experiment.sh checks them; agents never write them"},
        "benchmark": {
            "eQuerySet": {"path": INPUTS["e.querySet"], "sha256": inputs["e.querySet"]["sha256"], "rule": "experiment-queryset/5",
                          "schema": "experiment-queryset-v1", "queries": 42, "kinds": {"graph-style": 24, "text-style": 10, "unsupported": 8},
                          "labelRule": "labels are the DBLP authors of the source records named in each question's sourceKeys (coauthors form: the other authors of the record; connection form: the two subjects named in the question; text-style: scored by target work ID); built by experiments/retrieval/build_queryset.py (rule experiment-queryset/5) from A's DBLP prefix extract, A's six enrichment samples (datasets/samples, pinned by sha256) and the human's read-only S3 Vectors listing of the paper-abstract-v1 index (target/experiments/vector-listing-paper-abstract-v1.json, sha256 b40e8031...9384c, loader-side vector metadata); no ER gold, held-out or calibration data read (the query set's own firewall field)",
                          "selectionEffects": [
                              "rule experiment-queryset/4: only researchers whose name is SAFE (ASCII given and surname, no DBLP homonym digits, a surname that occurs in no other person element of A's extract and in no word of the enrichment samples), i.e. names the deployed resolver can resolve alone; eligible records lie inside one configured window (1996-2009 or 2010-2029) with 2..6 distinct authors, every author SAFE; records ordered by sha256(key)",
                              "rule experiment-queryset/4: only the question forms that passed the 2026-11-22 smoke test (coauthors, connection), each inside one window; the smoke-test record reference/mediated/MullennixS08 is kept apart as the two controls c01 (coauthors) and c02 (connection), verbatim",
                              "rule experiment-queryset/4: connection questions (p01-p08, c02) label the two subjects named in the question, so retrieval relevance is near-true by construction (reported apart, review B finding 2)",
                              "rule experiment-queryset/4: 4 title questions (t01-t04) expected to abstain (no title-lookup operation); 8 designed-unsupported questions (abstention by design)",
                              "rule experiment-queryset/5: rule /4's 36 questions plus 6 title questions (v01-v06) whose target work has a paper-abstract vector of A's run (from the S3 Vectors listing; only 1,000 of the run's summaries were loaded, the capped subset), also expected to abstain",
                              "consequence for WO-04: the set measures researchers that resolve unambiguously and the forms that already worked; it says nothing about ambiguous names, other forms or works without a loaded vector"],
                          "independentReview": "code-reviewer reviews the label rule (WO-02); the human checks all 42 labels against their sourceKeys before signing (D4)"},
            "erGoldSet": {
                "splitVersion": sm["splitVersion"], "labelledPairs": sm["labelledPairs"], "heldOutPairs": sm["heldOutPairs"],
                "leakFreeHeldOutPairs": sm["leakFree"]["leakFreePairs"],
                "splitManifest": {"path": SPLIT, "sha256": sha(SPLIT), "manifestSha256Field": sm["manifestSha256"], "status": sm["status"]},
                "labels": {"path": sm["inputs"]["labels"]["path"], "sha256": sm["inputs"]["labels"]["sha256"]},
                "rule2Labels": {"path": sm["inputs"]["rule2Labels"]["path"], "sha256": sm["inputs"]["rule2Labels"]["sha256"]},
                "queue": {"path": sm["inputs"]["queue"]["path"], "sha256": sm["inputs"]["queue"]["sha256"]},
                "approvalRecord": {"path": sm["freeze"]["approvalRecordPath"], "sha256": sm["freeze"]["approvalRecordSha256"]},
                "firewall": "this suite never parses a label file: verify-inputs hashes the pins and er_summary.py copies the held-out report. Only evaluate-held-out reads held-out labels, once (Phase 13b H1)"}},
        "statistics": {
            "bootstrap": {"rule": "p16-bootstrap/1", "method": "percentile bootstrap over queries", "resamples": 10000, "seed": 16016,
                          "prng": "splitmix64 (p16lib.SplitMix64), indices by rejection sampling", "confidence": 0.95},
            "wilson": {"rule": "p16-wilson/1", "z": L.Z95,
                       "formula": "centre = (p + z^2/2n)/(1 + z^2/n); half = z/(1 + z^2/n) sqrt(p(1-p)/n + z^2/4n^2); clamped to [0, 1]; none for n = 0 (as HeldOutReport)",
                       "caveat": "units cluster (claims within questions, pairs within components), so the intervals are optimistic"},
            "percentile": {"rule": "p16-percentile/1", "method": "nearest rank: value[ceil(p/100 n) - 1] of the sorted values"},
            "repeatedRuns": "spread (min, max, mean, number of runs) where repeats exist: C-r2 and C-r3 (C attempt 1 has no summary), B1 attempts 7 and 8, the two extra local replays; a single run is labelled one run"},
        "p0": {"root": "target/p16-local-preflight", "sha256sumsSha256": sha("target/p16-local-preflight/SHA256SUMS"),
               "workOrder": "P16-WO-P0 (2026-11-23, no AWS)", "readOnly": True,
               "sparkRunDir": "spark/b-local-checkpoint/run-1312cff6955d76b0bd27baf2978f972d",
               "erManifest": "er/raw/run-3727afd746e0bad33a0196df9d19b626/manifest.json",
               "hadoopRunDir": "hadoop/out/snapshot-2026-11-20/run-ffb7ec3c87d530292ca763cd9bc0b418",
               "freeze": {"out": "docs/agent-runs/phase-16/verification/p0-local-preflight",
                          "files": ["manifest.json", "hadoop/compare-phase15.json", "spark/compare-phase15.json", "stage-times.json",
                                    "spark/config/derivation.diff"],
                          "extraLogs": ["logs/smoke.out"],
                          "command": "python3 -I experiments/p16-evaluation/freeze_p0.py --manifest experiments/p16-evaluation/suite.json --out docs/agent-runs/phase-16/verification/p0-local-preflight",
                          "rule": "p16-freeze-p0/1 (redaction p16-redact/1, trim p16-trim/1)"}},
        "inputs": inputs,
        "groups": groups(sm),
        "factoryCountingRules": {
            "rule": F.RULE, "phases": PHASES, "excludedSubtrees": list(F.EXCLUDED_DIRS),
            "scanDigestSha256": F.tree_digest(files), "scanFiles": len(files),
            "scanDigestRule": "sha256 over the sorted lines 'repository-relative path NUL sha256 LF' of every scanned file (Markdown files of the listed phase directories outside the top-level verification/, drafts/ and work-orders/ subtrees, plus human record files)",
            "rulesText": F.__doc__.split("Rules:", 1)[1].strip(),
            "patterns": {k: getattr(F, k).pattern for k in ("STATUS_RE", "OWNER_RE", "WO_FIELD_RE", "BLOCKED_RE", "NONE_RE", "R_REPAIR",
                                                             "R_REPAIR_WO", "R_LETTERED", "R_WONUM", "R_OWN", "R_CATCH", "R_HOOK",
                                                             "R_TEST", "R_HUMAN", "R_HUMAN_FILE", "FINDING_RE", "VERDICT_RE", "ROUND_RE")},
            "agents": list(F.AGENTS), "severityMap": F.SEVERITIES,
            "spotCheck": "the human spot-checks the counts against factory-matches.jsonl at the gate and supplies M8"},
        "redaction": {"rule": "p16-redact/1", "where": "experiments/p16-evaluation/p16lib.py redact(); used by freeze_p0.py and for every quoted line in factory-matches.jsonl"},
        "outputs": {"root": "target/p16-evaluation/<run>/ (new directories only; files read-only; SHA256SUMS per group, RUN-SHA256SUMS per run)",
                    "frozen": "WO-03 freezes the small outputs, redacted, under docs/agent-runs/phase-16/verification/ with checksums before any conclusion (D9b)"},
        "wo03RunOrder": [
            "p16-er-held-out (human): scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-er-held-out.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md (dry run by experiment-engineer; --execute by the human; once)",
            "collect: python3 -I experiments/p16-evaluation/er_summary.py --manifest experiments/p16-evaluation/suite.json --held-out-report target/experiments/p16-er-held-out/raw-run-01/held-out/held-out-evaluation-report.json --out target/experiments/p16-er-held-out/collected-er-summary; freeze the run claim docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json (WO-03)",
            "p16-evaluation (experiment-engineer): scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-evaluation.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md, dry run then --execute once; the command (run_p16_evaluation.sh) runs: verify-inputs; the suite twice and their tree comparison; two local replays and their comparison with P0; derive_all regeneration and its comparison with the committed derived set; a fresh clone at HEAD with sbt clean check and scripts/check.sh",
            "freeze the small outputs (redacted, with checksums) under docs/agent-runs/phase-16/verification/ (WO-03), before any conclusion"],
        "tests": "experiments/p16-evaluation/tests/run_tests.sh (offline; fixtures under experiments/p16-evaluation/tests/fixtures/)",
    }


DESC_EVAL = ("Phase 16 offline evaluation suite (groups 1-7 of the README Phase 16 work order except the held-out ER run): "
             "retrieval, answer quality, graph correctness, performance and elasticity, factory metrics and reproducibility, "
             "measured on the frozen Phase 15 outputs and local runs with the definitions of experiments/p16-evaluation/suite.json "
             "(pinned by sha256 in the command). NO AWS call and NO model call: region is required by the schema and unused; "
             "costBoundUsd is the schema minimum, the expected cost is 0. Benchmark: E query set experiment-queryset/5 and ER "
             "split /7 (resourceLimits, by sha256). Commit: the record's git-sha; start, end and run IDs: the run record.")
DESC_HO = ("The single held-out ER evaluation on the FROZEN split /7 (114 HELD_OUT pairs) with the D2b LLM path: the "
           "WO-01b/WO-01d entry HeldOutLlmEvaluationMain evaluate-held-out-llm (the resolver run on the gold queue plus the one "
           "evaluation; plain evaluate-held-out does not run). Claude Haiku 5.5, at most 114 model calls, under 0.30 USD; run "
           "once by the human; nothing is tuned afterwards and no output feeds calibration. Its only AWS use is the Secrets "
           "Manager read of the Anthropic key (us-east-1). Benchmark: ER split /7 and labels by sha256 (resourceLimits). "
           "Commit: the record's git-sha; start, end and run IDs: the run record and held-out-run.json.")


def experiment_manifests(suite, suite_sha):
    b = suite["benchmark"]
    g = b["erGoldSet"]
    bench = {
        "benchmarkQuerySetRule": b["eQuerySet"]["rule"], "benchmarkQuerySetSha256": b["eQuerySet"]["sha256"],
        "goldSplitVersion": g["splitVersion"], "goldSplitManifestSha256": g["splitManifest"]["sha256"],
        "goldSplitManifestSha256Field": g["splitManifest"]["manifestSha256Field"], "goldLabelsSha256": g["labels"]["sha256"],
        "goldRule2LabelsSha256": g["rule2Labels"]["sha256"], "goldQueueSha256": g["queue"]["sha256"],
    }
    ev = {
        "schemaVersion": "experiment-manifest-v1", "id": "p16-evaluation", "description": DESC_EVAL,
        "region": "us-east-1", "costBoundUsd": 0.01, "wallClockBoundSeconds": 10800, "maxTotalQueries": 1,
        "resourceLimits": dict({"maxClients": 1, "awsCalls": "none", "modelCalls": "none", "network": "none (local Coursier cache)",
                                "localReplays": 2, "suiteRuns": 2, "suiteSha256": suite_sha,
                                "p0Sha256sums": suite["p0"]["sha256sumsSha256"],
                                "factoryScanDigestSha256": suite["factoryCountingRules"]["scanDigestSha256"],
                                "bootstrap": "seed %d, %d resamples" % (suite["statistics"]["bootstrap"]["seed"], suite["statistics"]["bootstrap"]["resamples"])},
                               **bench),
        "command": ["experiments/p16-evaluation/run_p16_evaluation.sh", "--suite", "experiments/p16-evaluation/suite.json",
                    "--suite-sha256", suite_sha],
        "metricLocations": ["target/experiments/p16-evaluation/raw-run-01/suite-run-01",
                            "target/experiments/p16-evaluation/raw-run-01/suite-run-02",
                            "target/experiments/p16-evaluation/raw-run-01/determinism-replay-1",
                            "target/experiments/p16-evaluation/raw-run-01/determinism-replay-2",
                            "target/experiments/p16-evaluation/raw-run-01/derive-regenerated-compare",
                            "target/experiments/p16-evaluation/raw-run-01/logs",
                            "target/experiments/p16-evaluation/raw-run-01/steps.jsonl"],
        "outputDir": "target/experiments/p16-evaluation/raw-run-01",
    }
    ho = {
        "schemaVersion": "experiment-manifest-v1", "id": "p16-er-held-out", "description": DESC_HO,
        "region": "us-east-1", "costBoundUsd": 0.3, "wallClockBoundSeconds": 3600, "maxTotalQueries": 114,
        "resourceLimits": dict({"maxClients": 1, "maxModelCalls": 114, "model": "claude-haiku-5-5 (D2b; fixed by WO-01b config)",
                                "heldOutPairs": g["heldOutPairs"], "awsCalls": "Secrets Manager read of the Anthropic key only",
                                "entry": "services HeldOutLlmEvaluationMain evaluate-held-out-llm (WO-01b, WO-01d)",
                                "requiredEnvironment": ENV_NAMES,
                                "runClaim": "docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json",
                                "evaluateHeldOutRuns": 1}, **bench),
        "command": ["experiments/p16-evaluation/run_er_held_out.sh"],
        "metricLocations": ["target/experiments/p16-er-held-out/raw-run-01"],
        "outputDir": "target/experiments/p16-er-held-out/raw-run-01",
    }
    return ev, ho


def write(path, obj, replace):
    if os.path.lexists(path) and not replace:
        raise L.SuiteError("%s exists; pass --replace to rebuild it (a new sha256 needs a new human record)" % path)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(json.dumps(obj, indent=1, ensure_ascii=False) + "\n")
    return L.sha256_file(path)


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--dir", default=os.path.join(REPO, "experiments", "p16-evaluation"))
    ap.add_argument("--replace", action="store_true")
    a = ap.parse_args(argv)
    suite = build()
    s_sha = write(os.path.join(a.dir, "suite.json"), suite, a.replace)
    ev, ho = experiment_manifests(suite, s_sha)
    e_sha = write(os.path.join(a.dir, "p16-evaluation.manifest.json"), ev, a.replace)
    h_sha = write(os.path.join(a.dir, "p16-er-held-out.manifest.json"), ho, a.replace)
    print("::ok:: suite.json sha256 %s (%d inputs, %d factory files)" % (s_sha, len(suite["inputs"]), suite["factoryCountingRules"]["scanFiles"]))
    print("::ok:: p16-evaluation.manifest.json sha256 %s" % e_sha)
    print("::ok:: p16-er-held-out.manifest.json sha256 %s" % h_sha)
    return 0


if __name__ == "__main__":
    L.run_main(main)
