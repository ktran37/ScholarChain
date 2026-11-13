# Phase 8 routed work orders

**STATUS: AUTHORIZED IN CHAT** (2026-11-12, see `../run-status.md`). Work order text: `prompt.md`. Every owner returns the exact structured report contract from its role file; the orchestrator saves reports under `agent-reports/`. Agents never call one another. Only one agent runs sbt at a time.

| Order | Owner | Deliverable and gate |
|---|---|---|
| P8-WO-00 | orchestrator | Baseline, human decisions, this routing |
| P8-WO-01 | storage-engineer | Move `Embedder`/`EmbedError` to `modules/storage-api` and add a document-renderer port there; manifest-driven bounded embedding batches with failures and retry counts in RunLedger; authoritative rendered document in ordinary S3; compact metadata per `prompt.md`; skip unchanged text by text hash and embedding model version (embedding reuse across runs); fix review round 11 N4; local bounded ingestion over fakes (real 368-summary sample plus a synthetic run of at least 10,000 vectors, marked synthetic) reporting throughput, rejections, duplicates, index counts, latency samples. No new library. `sbt check` |
| P8-WO-02 | rag-engineer | After P8-WO-01: `modules/rag` (and `prompts/**` if used) deterministic versioned embedding-document templates for researcher profile, community profile, collaboration path, representative paper, topic/institution summary, rendered from `SemanticSummary` facts; chunking policy; embedding model versioning (`amazon.titan-embed-text-v2:0`, 1024, cosine, plus a deterministic local embedder); retrieval smoke tests with known expected neighbors; compact semantic-context format for the Phase 9 synthesis agent. No Bedrock SDK. `sbt check` |
| P8-WO-03 | test-engineer (build-engineer first if a test-scope edge is approved) | Cross-module tests wiring rag renderer and embedder into the storage vector load; gate properties (same key never different text, model version stored, text fetchable through `textRef`, no metric answered from similarity) |
| P8-WO-04 | documentation-engineer | Embedding and vector ingestion documentation: metadata schema, model version, templates, batch design, measured local throughput, cost and object-count estimate with URLs; prose only, no sbt |
| P8-WO-05 | orchestrator | Current-tree `sbt check`, evidence assembly, read-only `code-reviewer` review, owner repair and re-review until APPROVE |

Order: P8-WO-01, then P8-WO-02, then P8-WO-03. P8-WO-04 drafts in parallel (no sbt). No constitutional change is implied.
