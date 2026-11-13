# Phase 8 run status

Assembled by the orchestrator. Evidence only, no gate claim.

## Authorization and human decisions (2026-11-12)

Phase 8 was requested in chat ("start phase 8 follow work order in README"). The orchestrator asked four questions and recommended the first option of each. The human answered in chat; answering counts as chat authorization to start Phase 8 (no `human-gate-authorize.md`, as in Phases 6 and 7).

| Question | Human answer |
|---|---|
| Live AWS load of 10,000+ vectors (cannot run: no AWS SDK adapters, Phase 7 Part B deferred; no AWS resources before Terraform, Phase 12; the sample makes 368 summaries) | "A" = "Local now, live later (Recommended)": build and test locally against fakes with a local embedder; the live 10,000-vector load is recorded NOT RUN and that gate item NOT MET |
| Embedding model (config `models.embeddingModel`, stored on every vector) | "Titan Text Embed V2 (Recommended)": Amazon Bedrock `amazon.titan-embed-text-v2:0`, 1024 dimensions, cosine. The real Bedrock call is not written until a human approves the Bedrock runtime SDK library; local tests use a deterministic local embedder |
| Embedding work queue | "Manifest batches (Recommended)": fixed batches tracked in the RunLedger, resumable, retries counted; no new library, no new AWS resource |
| How rag's templates and embedder connect to storage's vector loader | "Move hook to storageApi (Recommended)": storage-engineer moves the `Embedder` hook and adds a text-renderer hook in `storageApi`; rag-engineer implements them. No module-graph change; the production job that wires both comes in a later phase, tests wire them now |

### Module-graph decision: `tests/adversarial -> rag` (test scope)

The orchestrator asked whether build-engineer may add a test-scope-only edge `tests/adversarial -> rag` (as the Phase 6 Spark and Phase 7 storage edges), so the cross-module tests can plug rag's templates and embedder into storage's vector loader; no production module gains a dependency. The human's answer (2026-11-12):

> Yes, test scope only (Recommended)

Routing: build-engineer adds `rag % "compile->compile;test->test"` to the adversarial project before P8-WO-03; code-reviewer reviews it; the human confirms it at the Phase 8 gate.

Before answering the first question the human asked "is option B cost money". The orchestrator answered: option B ("Unblock AWS code first") costs nothing by itself; money is spent only when real AWS resources exist and something runs against them (Terraform apply, human-approved, Phase 14). No price was verified.

## Baseline (P8-WO-00), 2026-11-12

| Item | Result |
|---|---|
| HEAD | `608973e`, branch `main` ("Phase 07: record accepted commit hash"); working tree clean before `docs/agent-runs/phase-08/` |
| Phase 7 gate | `phase-07/human-gate.md`: ACCEPT WITH CONDITIONS (Part A); Part B deferred |
| iCloud check | `find .git -type f -flags +dataless`: 0. Some `* 2` iCloud copies exist under `modules/entity-resolution/target/` (build output only) |
| Vector path already in place (Phase 7 Part A) | `modules/storage/.../load/VectorLoad.scala`: routing to the five indexes, key `<runId>/<summaryId>`, text in S3 `semantic-context/`, `textRef` and `textHash` metadata, duplicate folding, `EXISTING_VECTOR_CONFLICT`, PutVectors batches of 500 / 20 MiB, retries. `Embedder` trait sits in `modules/storage` (`LoadModel.scala:314`), not visible to `rag` |
| Templates already in place (Phase 6) | Spark job 10 `SummaryTemplates`: `researcher-profile/1`, `community/1`, `collaboration-path/1`, `paper-or-topic/1`; every stated value is a `SummaryFact` |
| `modules/rag` | Empty; no `prompts/` directory |
| Sample size | `phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json`: `semantic-summaries` 368 records |
| Open item carried into Phase 8 | Review round 11 N4 (LOW, "condition before Phase 8"): embeddings computed in `plan()` on every pass, before the lease and regardless of the vector step's state |

## Scope applied

- No AWS SDK, no new library, no cloud mutation, no Terraform, no deployment, no commit.
- Live AWS ingestion: NOT RUN (human decision). README gate item "Cost and object counts are reported": estimate only.
- Only one agent runs sbt at a time.

## Orchestrator notes (2026-11-12)

- P8-WO-01 timings: the storage-engineer report's timing figures (for example 149.3 ms for the sample) are in neither saved log. The two logged runs (`verification/p8-wo-01/storage-test.log` and `sbt-check.log`) are the evidence of record; counts agree across all three. Decision (orchestrator): use the logged timings; the report's unlogged timings are not cited.
- Carried to the storage-engineer repair queue (LOW): stale DEFERRED detail wording at `RunLoader.scala:408`; the "transient" label on injected `EmbedError.Unavailable` failures in the evidence lines.

## Repairs routed (2026-11-12)

- Repair 01 (spark-engineer): ExportSpec timeout. Done; `repairs/repair-01-exportspec-timeout.md`.
- Repair 02 (rag-engineer, from P8-WO-03 findings 1 and 2, both LOW): DOCUMENT_INVALID label (G3h); C1 controls and U+2028/U+2029 in `EmbeddingTemplates.clean` (G7c); TestLoad metadata drift (observation). Targeted tests only.
- Repair 03 (storage-engineer, planned after repair 02, from P8-WO-03 observations G7f and G1b and the docs pass-1 note): guard embedder and non-Runtime renderer throws so a lease is never held after an exception; check vector conflicts before embedding to avoid wasted embedder calls; fix the stale DEFERRED wording at `RunLoader.scala:408`. Then the full `sbt check`.
- Then P8-WO-05: code-reviewer review of the whole Phase 8 diff.

### Phase 8 gate decision in chat (2026-11-13)

After the final `sbt check` passed (`verification/p8-repair-04/sbt-check.log`, SBT_CHECK_EXIT=0), code review round 1 approved the code and build, and docs review round 3 approved the docs, the orchestrator asked "How do you want to close Phase 8?" and recommended accepting with conditions. The human's exact words:

> Accept with conditions

Meaning, as recorded by the orchestrator: Phase 8 is accepted with the conditions in `drafts/gate-decision-draft.md`; the live 10,000-vector AWS ingestion stays NOT RUN and cost stays unverified; the thin researcher and community text is carried as a later condition, not fixed in Phase 8. The formal record is the human-written `human-gate.md` (agents cannot write it); the commit and `commit.txt` follow it.
