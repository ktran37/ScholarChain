<!-- Copy of work-orders/prompt.md, unchanged below this line, placed at the path the README names for the phase work order. Copied by the orchestrator on 2026-11-24, after the phase closed. -->

# Phase 4 prompt: raw ingestion and Hadoop MapReduce

Written by the orchestrator (Claude Code main session) on 2026-11-05 from the human's Phase 4 instruction. Not a human gate record.

Source of authority: `README.md` section "Phase 4: implement raw ingestion and Hadoop MapReduce" (work order text, required data flow, gate) plus the human's chat instruction of 2026-11-05, summarised here.

## Inputs (accepted baseline)

- Phase 3 accepted: implementation `6e6a5d3`, commit record `9e72684`. `sbt check`: 526 core and 81 meta-build tests; dataset validator 29 checks, 0 skips.
- Bounded committed samples only: `datasets/samples/{dblp,openalex,crossref,orcid}`; pinned DTD `datasets/schemas/dblp/dblp-2023-06-28.dtd`; manifest `datasets/dataset-manifest.yaml`.
- Intentionally untracked Phase 3 captures and `docs/agent-runs/phase-03/gate-assessment-evidence/` are preserved: not staged, deleted or moved.

## Scope (human instruction, condensed)

1. DBLP extraction: whole records per mapper, selected record types, declared encoding, Unicode, mixed-content titles, DTD entities from a pinned local DTD, no external entity or network resolution; emit validated `WorkRecord` and `AuthorMention`.
2. Normalise the selected DBLP, OpenAlex, Crossref and synthetic ORCID samples; preserve source ids, affiliations, topics; no real ORCID bulk data, no invented abstracts; versioned rejects.
3. Exact identifiers: `Doi.canonical`, `StableIds`; ROR URL/bare/upper-case to `ror:<lower>` with checksum, raw kept in provenance; DOI literal-percent rejection is a ScholarChain limit (keep raw, fall back or reject, counted); invalid ORCID kept as evidence, never trusted; no final identity policy.
4. Bounded blocking and deterministic candidate features; `MatchCandidate` (core contract, routed to `domain-engineer` as P4-WO-01); no final decisions; oversize blocks explicit and counted, nothing silently dropped.
5. Publication teams and `n*(n-1)/2` pair expansion with core's canonical pair functions; giant-team bounded policy with counters and explicit overflow output.
6. Spark-ready partitioned exports (work, mention, team, pair-candidate, topic, institution, enrichment) with documented schemas, partitioning, compression, consumption.

Operational: real Hadoop MapReduce; bounded memory; explicit key/value contracts and partition counts; counters (input, accepted, rejected, duplicate, conflict, oversized-block, oversized-team, emitted-pair, missing-key, schema-failure); compressed intermediates; deterministic logical results; idempotent run/snapshot output paths; provenance; `Contracts.read`/`Contracts.write` only for core records; no new library without the approval workflow.

Constraints: local only; no EMR, deploy, AWS mutation or cost; no dataset expansion; the EMR smoke-run script is routed to `infra-engineer` and not executed; no staging or commit; no constitutional or human-owned records.

## Gate (README)

- At least two real MapReduce jobs execute.
- DBLP record boundaries correct (including across input splits).
- Pair generation hand-checked for 1, 2, 3 and larger teams.
- Counters and reject outputs visible.
- Repeat runs give equivalent logical output.
- Sample results carry provenance.
- `test-engineer` adds adversarial XML, Unicode, missing-field, duplicate-ID, common-name and giant-team cases.
- `code-reviewer` returns APPROVE.
- Plus: `sbt check` and the dataset validator (XML checks, zero skips) pass.
