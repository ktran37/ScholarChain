# Phase 5 to Phase 6 handoff

Written for: the orchestrator and `spark-engineer` who will build the Phase 6 temporal coauthorship graph, and for the human approver who authorizes Phase 6. Assembled by the orchestrator on 2026-11-10.

**Phase 6 is not authorized by this document.** It is authorized only by a human gate decision. Nothing here grants that.

## 1. The one thing to carry forward

Entity resolution is an evaluated model with a measured accuracy ceiling and a large undecided region. Phase 6 computes coauthor counts, degrees, components, communities, paths and bridge metrics on top of it. **Every graph metric inherits the uncertainty of this step, and the undecided region is large: 41.6% of calibration researcher-identity pairs were left UNRESOLVED and 47.8% of calibration work pairs were raised as CONFLICT.** A graph built as if resolution were settled will report false confidence.

## 2. What Phase 6 may consume

Each item is EXPERIMENTAL. None is a validated fact.

| Artifact | Status | Notes |
|---|---|---|
| `MatchCandidate`, `ResolutionModel` contracts | Stable, versioned | `modules/core`; contract-tested |
| Stable identifier rules `id-rules/2` | Stable | Eight `IdentifierKind` cases |
| The four disposition outputs: accepted, rejected, unresolved, conflict | Stable shapes | All four exercised in the 2026-11-10 run |
| Provenance fields: source dataset and version, input paths, rule and code versions, output paths, counters | Present on every record | CLAUDE.md rule 3 |
| Conflict records | Consume as-is, kept separate | 5 identity, 25 work in the reference run |
| Unresolved records | Consume as-is, kept separate | 123 identity, 3 work in the reference run |

Reference resolver run for shapes and volumes: `run-0109b636da94fba846cb97d3dc893c64`, identity input 516 (accepted 369, rejected 19, unresolved 123, conflict 5), work input 135 (accepted 104, rejected 3, unresolved 3, conflict 25), invalid 0.

## 3. What Phase 6 must NOT do

1. **Must not merge unresolved or conflict records** to make graph metrics look complete. Preserving uncertainty is the point of the four-way disposition. An unresolved pair is not a non-edge and not an edge.
2. **Must not treat an accepted link, a match probability or a threshold decision as validated** outside the two calibration partitions. Precision is measured only there. In held-out identity it is 1.0 by construction (no negative label); in held-out work one negative exists but was decided CONFLICT, so precision there is untested.
3. **Must not use LLM adjudication output.** No provider is configured; the path is empty.
4. **Must not rely on the probabilistic path.** It accepts nothing at the shipped thresholds (accept 0.80), so every probabilistic candidate is currently UNRESOLVED. If Phase 6 needs those pairs decided, the thresholds must be calibrated first, which is a new work order and a human decision.
5. **Must not force a merge of preserved author mentions.** Same-record distinct author positions are never merged even on a shared ORCID (human decision F1); Phase 6 must respect that.
6. **Must not assume `workId` is unique in the all-source `works.jsonl` stream.** It carries one record per source, so a naive map-by-workId load silently keeps one endpoint. Use `selected-works.jsonl` for one record per work ID; use `works.jsonl` only as an endpoint lookup.

## 4. Required disclosures in any Phase 6 output

Any Phase 6 report, answer or metric must carry:

1. A sensitivity note stating that results depend on uncalibrated resolution thresholds.
2. The unresolved and conflict rates with their denominators, for both tasks.
3. A statement that graph results inherit the uncertainty of the resolution step.
4. Where a metric depends on accepted links, the partition whose precision supports it, since held-out precision is not informative.

## 5. Open items Phase 6 should know about

| Item | Owner | Effect on Phase 6 |
|---|---|---|
| The rule-2 queue is now the committed queue | done 2026-11-10 (P5-WO-ADOPT-RULE2) | `modules/entity-resolution/review-queue/review-queue.jsonl` is the 651-pair rule-2 queue (`33532e28…`); the rule-1 queue is preserved in `review-queue-rule1/` so the 200-pair batch manifest still binds. The committed tree reproduces the Phase 5 evaluation |
| Two likely policy gaps, inferred by the false-negative analysis from outcomes (not traced in code) | `entity-resolution-engineer`, match-policy review | ACM and IEEE DOIs for one paper are raised as CONFLICT (all 8 work misses); names that are not exact or are initials only, on the same paper and position, abstain (14 misses). See `verification/rule2-evaluation/false-negative-analysis.md`. Graph metrics built on accepted links undercount these |
| The committed Phase 4 export fixture lags the exporter | `entity-resolution-engineer` | `modules/entity-resolution/src/test/resources/phase4-sample/` is a three-file `hadoop-jsonl-export/1` export with no `works.jsonl`, so `--all-source-works` cannot be exercised from the fixture |
| `docs/entity-resolution.md:509` describes a three-file export | `documentation-engineer` | Stale documentation |
| Thresholds uncalibrated; probabilistic path inert | `entity-resolution-engineer`, human decision | The obvious next piece of resolution work |
| No CJK coverage; H2 spaceless-CJK blocking | `entity-resolution-engineer` | Recall on CJK names is unmeasured. Carried from the Phase 4 handoff |
| Semantic Scholar and repository-URL rules unexercised | — | Implemented; the samples contain neither |
| Crossref expansion data unused | human decision | 30 records, referenced by no queue pair. Folding it in needs `PipelineDriver` to accept multiple `--crossref-works` files, a `hadoop-engineer` change |
| Round 17 findings N1, N2, N3, N4, N5 | fixed | Each fixed with a test that can fail; residuals (one tautological assertion, an untested refusal reason, a prose-documented file rank) are recorded in the gate |
| Measured scale is 156 non-synthetic sample works | — | Nothing ran on a cluster. Phase 6 scale behaviour is unverified by Phase 5 |

## 6. Where the evidence is

| What | Path |
|---|---|
| Evaluation summary | `evaluation-summary.md` |
| Full evaluation evidence, commands and caveats | `verification/rule2-evaluation/README.md` |
| Endpoint-lookup fix and its measurement | `verification/precondition3-endpoint-lookup-2026-11-10.md` |
| `sbt check` on the final tree | `verification/round59-orchestrator-sbt-check-final.txt` |
| Final-tree re-run of the evaluation | `verification/rule2-evaluation/rerun-final-tree.md` |
| False-negative analysis | `verification/rule2-evaluation/false-negative-analysis.md` |
| Label provenance | `human-gate-label-provenance-283.md`, `human-gate-label-provenance.md` |
| Gate decision and accepted conditions | `human-gate.md` |
| Subsystem documentation | `docs/entity-resolution.md`, `modules/entity-resolution/README.md` |
