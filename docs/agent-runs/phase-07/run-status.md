# Phase 7 run status

Assembled by the orchestrator. Evidence only, no gate claim.

## Authorization and human decisions (2026-11-12 UTC)

Phase 7 was requested in chat ("start phase 7 following readme work order"). The orchestrator asked four questions; the human answered in chat, and agreed that answering counts as chat authorization to start Phase 7 (no `human-gate-authorize.md`, as in Phase 6). Exact answers:

| Question | Human answer |
|---|---|
| AWS SDK for Java v2 version for `software.amazon.awssdk` s3, dynamodb, s3vectors, neptunedata (one constant `Versions.awsSdk`) | "2.57.4 (Recommended)" |
| How storage gets loader-ready input (Spark wrote only Parquet) | "Spark exports loader files (Recommended)": spark-engineer adds a distributed export of Neptune openCypher CSV and JSON-lines items next to the Parquet; no new library; storage stays free of Parquet and Hadoop jars |
| Bounded AWS integration suite | "Write now, run later (Recommended)": tagged `aws` with an explicit opt-in profile, excluded from `sbt check`, recorded NOT RUN; local fakes cover behaviour now |
| Optional OpenSearch tier | "Skip it (Recommended)" |

Version evidence: Maven Central directory listing for `software/amazon/awssdk/s3vectors/` shows `2.57.4/` published 2026-10-26 20:33; `s3-2.57.4.pom`, `dynamodb-2.57.4.pom`, `s3vectors-2.57.4.pom`, `neptunedata-2.57.4.pom` each returned HTTP 200. The newest release, 2.58.0, was published 2026-11-11 and was not chosen.

### Module-graph decision: `tests/adversarial -> storage` (test scope)

The orchestrator asked: "May the adversarial tests depend on the storage module (test scope only)?" and recommended yes, test scope only (same kind of edge as the Phase 6 `adversarial -> sparkAnalytics` edge; no production module gains a dependency; no new library; `rag` still sees only `storageApi`). The human's exact words (2026-11-12):

> yes, test scope only

`build-engineer` makes the change (with P7-WO-04, to avoid an extra sbt run while another agent holds sbt); `code-reviewer` reviews it; the human confirms it at the Phase 7 gate.

### Graph-scope decision: HAS_TOPIC and AFFILIATED_WITH (2026-11-12)

The P7-WO-01 audit found that only AUTHORED, PUBLISHED_IN and COAUTHORED_WITH are exported; AFFILIATED_WITH, HAS_TOPIC, RESOLVES_TO, DERIVED_FROM and SUPPORTED_BY are enum values only. The orchestrator asked: "Should Spark also export HAS_TOPIC and AFFILIATED_WITH edges to Neptune?" and recommended adding both (data exists in core as `WorkTopicLink` and `CanonicalResearcher.affiliationIds` / `AuthorEnrichment.affiliations`; the required `topic-institution-summary-v1` index and institution/topic graph questions need them) and skipping RESOLVES_TO, DERIVED_FROM and SUPPORTED_BY (they need AuthorMention or provenance nodes; edge evidence is reachable through the COAUTHORED_WITH support pointer). The human's exact words:

> Yes, add both

Routing: domain-engineer adds the two CSV layouts (and any missing edge record for AFFILIATED_WITH) after repair 01; spark-engineer exports both tables in P7-WO-02. RESOLVES_TO, DERIVED_FROM and SUPPORTED_BY are not loaded in Phase 7.

### AFFILIATED_WITH join rule and join basis (2026-11-12)

P7-WO-02 reported (ASSUMPTION 1) that 11 of 19 joined enrichment authors relied on accepted identity links on non-selected source records. Code review round 4 (check 4) found those links are accepted resolver decisions that Phase 6 never used, that edges built from them rest on a mention with no AUTHORED edge in the graph, and that "selected-only" is not the same set as the mappings job 1 put in the graph. The orchestrator asked two questions and recommended the first option of each. The human's answers:

| Question | Human answer |
|---|---|
| Which identity links may join an enrichment author to a researcher? | "Graph-backed only (Recommended)": only the mention-to-researcher mappings job 1 already put in the graph (each also has an AUTHORED edge), plus the canonical-ID match |
| Record per edge which join path produced it? | "Yes, record it (Recommended)" |

Orchestrator decisions on review round 4 findings that are not the human's: finding 5 (the AFFILIATED_WITH `sourceEvidence` pointer names an unstored record) is routed to storage-engineer: the S3 curated prefix keeps the Hadoop enrichment export so the pointer resolves. Finding 9 (topics on non-representative works unreachable from researchers) follows the original P7-WO-02 text: a HAS_TOPIC link on a non-representative merged work moves to the representative work, keeping its original `sourceDataset`, de-duplicated and counted; rag-engineer is told in Phase 9.

### Graph policy and Work-position check (2026-11-12, from review round 8)

The orchestrator asked two questions and recommended the first option of each. The human's answers:

| Question | Human answer |
|---|---|
| Cross-run graph policy for the shared Neptune graph (round 8 finding 3) | "Latest run wins (Recommended)": keep `updateSingleCardinalityProperties` TRUE; refuse to load a run older than the active run; runtime answers filter on `runId`; stale leftover elements need a human repair (recorded as a known risk) |
| How the AFFILIATED_WITH Work-position check is provided (round 8 owner gap b) | "Spark checks it (Recommended)": spark-engineer adds `externalIds(source) == sourceAuthorId` for the named position to the job-12 invariants; the loader refuses any run with invariant failures; no `works` export, and the loader no longer withholds AFFILIATED_WITH for lack of one |

Routing: `repairs/repair-03-p7-wo-05a-review-round-8.md`.

### Active-run activation (2026-11-12, from review round 11)

Review round 11 (N1, N2) showed that the "latest run wins" ordering guard compares only with an ArtifactRegistry active-run pointer that nothing writes, and that one shared Neptune graph is overwritten at load time. The orchestrator asked: "Neptune is one shared graph that every load overwrites, so a load already changes what the graph serves. Who should switch the 'active run' that runtime answers use, once a load finishes?" and recommended the loader. The human's answer:

> Loader on completion (Recommended)

This authorizes the loader to write the active-run pointer when a run reaches COMPLETED (an IfVersion conditional replace, IfAbsent the first time), together with a "newest run that started writing the graph" guard and one graph-wide writer lease. The graph read contract becomes "latest loaded run"; DynamoDB tables and vectors stay filtered by run. Accepted consequences, as stated to the human: no human review before serving; an older run cannot be restored in the graph. Routing: `repairs/repair-04-repair-03-review-round-11.md`.

### Phase 7 gate decision in chat (2026-11-12)

After the P7-WO-08 combined-tree `sbt check` passed and review round 15 approved, the orchestrator asked: "How do you want to close Phase 7?" and recommended accepting Part A with conditions and deferring Part B. The human's exact words:

> Accept Part A, defer B

Meaning, as recorded by the orchestrator: Phase 7 Part A (core contracts, Spark loader exports, storage ports, schemas, loader and fakes, build edge, adversarial tests, docs) is accepted with the conditions in `work-orders/p7-wo-05-storage-engineer.md`; Part B (AWS SDK adapters and the bounded AWS integration suite) is deferred and stays blocked on the four human-written `human-gate-library-awsSdk-*.md` records; the README gate item "AWS integration tests are bounded and separately enabled" remains NOT MET. The formal record is the human-written `human-gate.md` (agents cannot write it); the commit and `commit.txt` follow it.

### Superseded evidence (2026-11-12)

`verification/p7-wo-02/` (the first P7-WO-02 sample run and its manifests) is **superseded**: P7-WO-01c changed `neptune-opencypher-csv-v1` in place (AFFILIATED_WITH 15 -> 19 columns) and the join rule changed by human decision, so those AFFILIATED_WITH files no longer pass the core file check. Nothing was loaded. Repair 02 step B regenerates the sample run; its evidence replaces this folder for the gate. Kept for the record (review round 5 finding 4).

## Approval records needed (human-written; agents are blocked from writing them)

The library rule (`docs/agents.md`, amendment A) needs one human-written record per artifact, because four artifacts share one new constant:

- `docs/agent-runs/phase-07/human-gate-library-awsSdk-s3.md`
- `docs/agent-runs/phase-07/human-gate-library-awsSdk-dynamodb.md`
- `docs/agent-runs/phase-07/human-gate-library-awsSdk-s3vectors.md`
- `docs/agent-runs/phase-07/human-gate-library-awsSdk-neptunedata.md`

Status: **NOT YET WRITTEN.** P7-WO-03 (dependency-updater) and P7-WO-04 (build-engineer) return `BLOCKED-ON EVIDENCE` until they exist.

## Baseline (P7-WO-00), 2026-11-12T02:52Z UTC

| Item | Result |
|---|---|
| HEAD | `585f36ddf79b7e4bccd2ab88435daf20a64b43aa`, branch `main` ("Phase 06: record accepted commit hash") |
| Phase 6 accepted commit | `phase-06/commit.txt` reads `eb65008`; `phase-06/human-gate.md`: ACCEPT WITH CONDITIONS |
| Working tree | Clean except the new `docs/agent-runs/phase-07/` |
| `modules/storage`, `modules/storage-api` | Empty (only `.gitkeep` in `src/main/scala` and `src/test/scala`) |
| Phase 6 load manifest | `phase-06/verification/p6-wo-09-gate-r4-run-manifests/_load-manifest.json`: 50 entries (NEPTUNE 8, DYNAMODB 9, S3_VECTORS 1, S3 32); every load-target entry is PARQUET |
| Service limits | `verification/p7-wo-00-service-limits.md` |

## Scope applied

- No OpenSearch. No cloud mutation, no Terraform, no deployment, no commit, no staging.
- Bounded AWS integration suite: NOT WRITTEN and NOT RUN. The human chose "Write now, run later", but writing it is Part B, which is blocked on the four human-written approval records (none exist). Correction recorded on 2026-11-12 (review round 15 finding 4): this line earlier said "written, tagged `aws`".
- Only one agent runs sbt at a time.
