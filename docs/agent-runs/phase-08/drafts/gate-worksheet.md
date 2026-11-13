# Phase 8 gate worksheet (orchestrator draft; NOT a gate record)

A checklist to help the human write `docs/agent-runs/phase-08/human-gate.md`. Agents cannot write that file. Format follows `docs/agent-runs/phase-07/human-gate.md`.

## Evidence to look at

- `orchestrator-summary.md` (what was built, repairs, final gate, gate table, items)
- `verification/p8-repair-04/sbt-check.log` (final `sbt check`, SBT_CHECK_EXIT=0)
- `reviews/round-01-p8-wo-05-code-reviewer.md` (code and build APPROVE) and the docs round 2
- `run-status.md` (your decisions)
- `docs/embeddings.md` (sections 14 to 16: tests, known limits, gate table)

## Decision options

- ACCEPT WITH CONDITIONS (live 10,000-vector AWS ingestion NOT RUN by your decision; cost not verified), or
- CHANGES REQUIRED, naming what (for example: fix the thin researcher and community text now).

## Confirmations to tick

- [ ] Phase 8 authorized in chat on 2026-11-12 (no human-gate-authorize.md).
- [ ] My decisions in run-status.md are as I meant them: local now, live later; Titan Text Embeddings V2 (1024, cosine) as the target; manifest batches; ports moved to storageApi.
- [ ] Test-only build edge `tests/adversarial -> rag` (`compile->compile;test->test`) approved.
- [ ] Templates `embed-*/1` and `rag-embedding-templates/1` are frozen from this commit on.

## Conditions you may want to carry

1. Before the Bedrock adapter: approval records for the Bedrock runtime SDK (and the four Phase 7 AWS SDK records); review round 1 findings 1 (lease bound with per-call timeout), 2 (skip embedding for unchanged keys), 3 (output-changing parameters in the model ID or reuse key).
2. Before any live load: Phase 7 conditions still open; IAM limits write access to `curated/embeddings/` to the loader role (finding 8); verified unit prices.
3. Phase 9 (rag-engineer): always pass rag's renderer in the production job (finding 5); filter retrieval to the active run (finding 6); context byte bound with large rejections (finding 4).
4. Later: `Chunker.normalize` control rule (finding 7); Spark descriptor facts (topic, venue, institution) for researcher and community summaries.

## Accepted residual risks to consider

Everything runs on in-memory fakes with a lexical local embedder: no real S3 Vectors, Bedrock or Titan behaviour is shown, and the speed figures don't predict AWS. The sample is small (368 summaries); the 10,000 run is synthetic. Real-data researcher and community text is thin (name and window only).

## After the gate

Commit by path (see `drafts/phase8-commit-plan.md`), then record the commit hash in `commit.txt` (human-written).
