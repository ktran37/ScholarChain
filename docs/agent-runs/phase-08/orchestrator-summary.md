# Phase 8 orchestrator summary

Assembled by the orchestrator on 2026-11-13. Evidence only; no gate claim. The human decides in `human-gate.md`.

## What was built (all local; no AWS, no Bedrock, no new library)

| Owner | Work | Report |
|---|---|---|
| storage-engineer | `Embedder` / `EmbedError` moved to `modules/storage-api` and a new `DocumentRenderer` port; manifest-driven embedding batches tracked in RunLedger (`vector-batch#<id>`, batch size 50, per-pass budget 10,000, resume skips COMPLETED); authoritative `semantic-context-v1` document in ordinary S3 with `textRef`/`textHash` in metadata; four new filterable keys (`sourceDataset`, `sourceVersion`, `templateId`, `templateVersion`); embedding reuse by text hash, model and dimension under `curated/embeddings/` (create-only); `storage-loader/5` | `agent-reports/p8-wo-01-storage-engineer-report.md` |
| spark-engineer | ExportSpec timeout 30 s -> 300 s (machine timing; test-only) | `agent-reports/p8-repair-01-spark-engineer-report.md` |
| rag-engineer | Five versioned embedding templates `embed-*/1` (DocumentRenderer); number policy (embedding text states only names and years/windows; metrics withheld with `fetchFrom` pointers); chunking-v1; model registry (target `amazon.titan-embed-text-v2:0`, 1024, cosine, not implemented; local `local.scholarchain-feature-hash-v1`); `rag-semantic-context-v1` for Phase 9 with admission checks; retrieval smoke tests | `agent-reports/p8-wo-02-rag-engineer-report.md` |
| build-engineer | Test-only edge `tests/adversarial -> rag` (human-approved), pinned by 5 new VersionLedgerSpec tests | `agent-reports/p8-wo-03a-build-engineer-report.md` |
| test-engineer | 50 cross-module tests wiring rag's real renderer and embedder into storage's real loader on the 368-summary sample; all six gate properties PASS | `agent-reports/p8-wo-03-test-engineer-report.md` |
| documentation-engineer | `docs/embeddings.md` (new) and `docs/storage.md` updates | `agent-reports/p8-wo-04-documentation-engineer-{draft,pass2,final}-report.md` |

## Repairs

| Repair | Owner | Defect | Result |
|---|---|---|---|
| 01 | spark-engineer | ExportSpec over the 30 s munit default | Fixed |
| 02 | rag-engineer | G3h wrong rejection label (DOCUMENT_UNAVAILABLE vs DOCUMENT_INVALID); G7c C1 controls and U+2028/U+2029 passed the cleaner; TestLoad metadata drift | Fixed; templates kept at version 1 (pinned digest unchanged) |
| 03 | storage-engineer | G7f embedder/renderer throws escaped the load and held the lease 900 s; G1b embedder called before the conflict check (357 wasted calls); stale wording | Fixed (G1b: 357 -> 1 call) |
| 04 | test-engineer | G2d pinned the old wasted-call behaviour | Updated; still proves no reuse across models |

## Final gate evidence

`verification/p8-repair-04/sbt-check.log`: SBT_CHECK_EXIT=0, 929 s. Passed: core 867, spark 88, hadoop 292, entity-resolution 682 (1 skipped), storageApi 25, storage 168, rag 70, adversarial 1019, VersionLedgerSpec 93.

## Reviews

- Round 1 (code and build): APPROVE, LOW findings only (`reviews/round-01-p8-wo-05-code-reviewer.md`).
- Round 2 (docs): CHANGES REQUIRED, 1 MEDIUM and 10 LOW/INFO/NIT, all prose (`reviews/round-02-p8-wo-05-docs-code-reviewer.md`); fixed by documentation-engineer (`agent-reports/p8-wo-04-documentation-engineer-review2-repair-report.md`).
- Round 3 (docs re-review): APPROVE, all 11 resolved; 4 optional cosmetic notes (`reviews/round-03-p8-wo-05-docs-code-reviewer.md`).

## README Phase 8 gate items (from review round 1, item 7)

| Gate item | Status |
|---|---|
| Same key never silently refers to different text | MET locally |
| Embedding model version stored | MET locally (caveat: round 1 finding 3) |
| Source text fetchable through its ordinary S3 pointer | MET against in-memory fakes only |
| Retrieval smoke tests pass | MET with the lexical local embedder; no Titan |
| Exact metrics come from graph or metric stores | MET for the semantic layer; graph and metric reads are Phase 9 |
| Cost and object counts reported | Object counts MET; cost NOT MET (no unit price verified) |
| Bounded AWS ingestion of at least 10,000 vectors | NOT RUN (human decision); synthetic 10,000 run in memory only |

## Items for the human

1. Confirm the test-only build edge `tests/adversarial -> rag`.
2. Unit prices: the table in `docs/embeddings.md` section 7.3 is a placeholder.
3. Thin real-data text: researcher and community embedding text is only a name and a time window, because Spark job 10 emits no topic, venue or institution facts for them (rag report). Fix in a later phase (spark-engineer new template versions plus rag template versions) or accept as a limit.
4. Conditions for later work (review round 1 findings 1-8): lease bound counts call time once per attempt; unchanged keys still embedded on resume; registry version not in the stored model ID; context byte bound with large rejections; loader accepts `renderer = None`; retrieval not limited to one run; `Chunker.normalize` ASCII-only; reuse-cache integrity rests on IAM.
5. Templates `rag-embedding-templates/1` and `embed-*/1` are frozen from the Phase 8 commit on (round 1 finding 10).

## Process notes

- Guard false positives (no action taken, none rephrased to bypass): `u.key`, `f.key` read as secret files; a grep naming `docs/agents.md`; my own report save that quoted the test-marker path next to `>` (saved with the Write tool instead).
- One permission denial: rag mutation 2 (temporary disable of a check) denied by the auto-mode classifier; not retried.
- Timings: the P8-WO-01 report's unlogged timings are not cited; the logged runs are the evidence.
