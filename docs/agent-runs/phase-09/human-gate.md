# Phase 9 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-15

## Decision
- [x] ACCEPT WITH CONDITIONS. Live model, Neptune and S3 Vectors calls deferred ("local now, live later").
- [ ] REJECT (state what must change).

## Scope accepted
- rag: runtime collaboration-analysis workflow (`rag-workflow/10`): planner, resolver, metrics, path finder, community analyst, semantic context, evidence builder, synthesis, claim verification and audit, against the `storageApi` ports and in-memory fakes, with the deterministic local model `local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4`.
- Graph access only through 9 parameterized templates (`rag-graph-templates/2`). Canonical claim rendering (`rag-claim-render/3`, `rag-claim-verifier/5`), safe-text allowlist (`rag-safe-text/2`), gap notes citing sources (`rag-gap-notes/1`), question coverage (`rag-question-coverage/9`).
- prompts: synthesis prompt `rag-synthesis-prompt-v6` (v1-v5 frozen), planner prompt, schemas v3 (v1, v2 frozen), graph templates record.
- tests: benchmark `benchmark-queries-v1` (46 questions, sha256 `21dd9f4f…`), known failures v3 (BQ-13, BQ-33), gate and adversarial tests under `tests/adversarial/`.
- docs: `docs/runtime-agents.md` (pass 9), `docs/embeddings.md`.
- No AWS call, no new library, no Terraform, no change to core, storage-api, services, the build or the agent control plane.

## Gate evidence
- Full `sbt check`: `verification/p9-repair-20/sbt-check.log`, `SBT_CHECK_EXIT=0`; rag 267/267, adversarial 1176/1176, meta-build `VersionLedgerSpec` 93/93 (`modules/services` has no tests yet); "Recorded passing gate".
- Benchmark: 44/46 pass. Graph retrieval 44/46 (95.7%). Semantic retrieval scored separately: mean recall 0.739 over 23 items (topics 0.0 and temporal 0.25 are weak).
- Code review round 6 (`reviews/round-06-p9-wo-04-code-reviewer.md`): APPROVE WITH CONDITIONS, no HIGH or MEDIUM. Rounds 1-5 in `reviews/`.
- Agent control plane: `validate-agent-files.sh --all` VALIDATION PASSED; no control-plane change.

## README gate items
| Gate item | My finding |
|---|---|
| User text cannot become arbitrary database code | [x] met |
| Ambiguous researcher names do not silently resolve | [x] met |
| Every numerical and path claim has evidence IDs | [x] met |
| Unsupported claims removed, weakened or labelled | [x] met |
| Prompt injection tests pass | [x] met |
| Graph and semantic retrieval evaluated separately | [x] met |
| Code review returns APPROVE | [x] Round 6 is APPROVE WITH CONDITIONS. I accept its conditions (below) and treat this item as met for Phase 9. |

## Confirmations
- [x] Phase 9 authorized in chat on 2026-11-14 (no `human-gate-authorize.md`); I confirm it.
- [x] My setup decisions in `run-status.md` are as I meant them: local model now, live later; benchmark suite by test-engineer under `tests/`; labels from the sample outputs plus my spot-check.
- [x] Label rules: an affiliation counts only when its years overlap the window (spot-check item 11); the bridge ranking uses the stored `bridgeScore`, ties stated (item 14).
- [x] Review and repair decisions in `run-status.md` are as I meant them: hostile names sanitized with the ID always shown; P9-F20/F21 fixed; unresolved identities labelled; only non-researchers exempt; gap notes cite evidence IDs; N1 fixed; N2 abstain when not a who/which; R3-1 narrowed then extended to who/which; R3-3 test tightened; R4-1, R4-2 and R5-1 fixed.
- [x] Frozen from this commit on: prompts v1-v6, schemas v1-v3, `rag-graph-templates/2`, `benchmark-queries-v1`.

## Accepted behaviours and residuals
- [x] Rejected-number echo: a removed claim's public `uncertainty` quotes the rejected value an obeying model asserted. Accepted as labelled.
- [x] Round 6, accepted in chat ("Accept, go to gate"), no code or test change:
  - R6-1: "Who are the most prolific by the number of their papers?" and similar ("on the basis of their …", "in terms of their …") refuse (safe direction).
  - R6-2: "What does he write about?" is answered from semantic context naming nobody, without saying "he" was not identified.
  - R6-3, R6-5: no test makes the clause-boundary rule decisive; two scope checks reuse the system's own classifier (safe direction).
  - R6-4: "Who among the members of their group …" is answered as the window-wide ranking, which states its scope.
- [x] G5e: keep option (a) (G5e asserts the N2 abstention, G5e2 covers the route that reaches synthesis).
- [x] Known residuals in `docs/runtime-agents.md` 18.2, accepted as listed:
  - letters-only names and titles that read as words;
  - "Smith and Taylor" in who/which questions answered as a ranking with notes;
  - titles shown by work ID only; scripts outside the allowlist shown by ID only;
  - over-abstention costs (N2, lower-case surnames, the 8-lookup bound);
  - person-reference residuals `/6`, `/7`, `/8`, `/9`;
  - the two word lists' coverage.
- [x] Open findings in 18.1, accepted as known: P9-F07 (BQ-13, BQ-33 abstain safely), P9-F11 (tied vectors ordered by key), P9-F13 (duplicate upstream nodes inflate stored coauthor counts), P9-F16 (temporal semantic search uses only the latest window).

## Spot-check (`verification/p9-wo-02/spot-check-list.md`)
Items 11 and 14 decided above. Checked by the orchestrator, not by me by hand, at my request on 2026-11-15. It used an independent read-only script that does not reuse `derive_labels_v1.py`: `verification/orchestrator-spot-check/spotcheck.py`, with output in `spotcheck.log`. All 14 items match the listed values and line numbers ("ALL MATCH", `EXIT=0`), including the raw values behind items 11 and 14.
- [x] 1 BQ-04  - [x] 2 BQ-01  - [x] 3 BQ-08  - [x] 4 BQ-13  - [x] 5 BQ-14/BQ-34  - [x] 6 BQ-16
- [x] 7 BQ-21  - [x] 8 BQ-24  - [x] 9 BQ-27  - [x] 10 BQ-29  - [x] 12 BQ-36  - [x] 13 BQ-46
- [x] I accept the orchestrator's check in place of my own hand check. This changes my setup decision "labels from the sample outputs plus my spot-check".
- Any label I disagree with: none.

## Other reviews
- [x] Word lists accepted as summarized by the orchestrator (2026-11-15): `modules/rag/src/main/resources/org/scholarchain/rag/coverage/common-words-v1.txt` (249 words) and `places-v1.txt` (420 place names, 48 place nouns).
  - Both are hand-curated and pinned by sha256, and the two lists share no entry.
  - Common words act only in a who/which question that names no researcher, and the answer notes it.
  - Sample-run names that hit a list: Brown, Park, Wolf, Henry, Newton, plus three planted test names (Six, Example, Man) in common words. Park is also a place noun.
  - Such a name, used as a bare surname in such a question, is not looked up. This is the accepted over-abstention cost.
- [x] D7: `prompts/graph-templates/rag-graph-templates-v1.md` is a reconstruction of the original `/1` templates. The orchestrator found no original.
  - Git has no version.
  - The other checkout `~/Documents/GitHub/ScholarChain1` holds a `GraphTemplates.scala` dated 2026-11-13 23:02. It is a different implementation with different template names and texts, not the `/1` set.
  - I accept the reconstruction.

## Phase 8 conditions carried in
- Finding 6 (retrieval filtered to the active run): done in P9-WO-01 (every vector query filtered on model and `runId`; `RUN_MISMATCH` rejected; tested with two runs).
- Finding 4 (context byte bound with large rejections): done in P9-WO-01 (`rag-semantic-context-v2`).
- Finding 5 (the production loader job always passes rag's renderer): NOT built in Phase 9. Owner: `storage-engineer` (owner of the loaders), in the phase that runs live ingestion. `rag-engineer` supplies the renderer, and `code-reviewer` checks that the composition root always uses it.

## Conditions
1. Before a live model: prompt v6 and the planner tested against the real model; the keyword person-reference rule (`QuestionCoverage`) replaced or re-evaluated by a model planner.
2. Before live Neptune or S3 Vectors: the Phase 7 Part B adapters and the open Phase 7 and 8 conditions.
3. Phase 8 finding 5, assigned above.
4. Docs: `docs/runtime-agents.md` section 20 check AH expects no `human-gate.md`; update it in the next docs pass (wording only).

## Decisions on process findings
- [x] The orchestrator's work orders had rag-engineer write logs into `docs/agent-runs/` (repairs 01-05; review round 1 finding 10). Corrected from repair 07. Noted.
- [x] The orchestrator reported "services 93/93"; it was the meta-build `VersionLedgerSpec`. Corrected (R3-2). Noted.
- [x] Hook blocks were recorded verbatim and none was worked around. Noted.

## Accepted residual risks
Everything is shown only against in-memory fakes and a deterministic local keyword planner. There are no live Neptune, S3 Vectors or Bedrock calls, and prompt v6 is untested with a real model. The sample is small (the Phase 7 sample run). The person-reference rule is a keyword heuristic with known edge cases in both directions; none states a false claim.

Accepted commit: `820ee3d` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
