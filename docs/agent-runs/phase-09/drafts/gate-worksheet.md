# Phase 9 gate worksheet (draft for the human)

Prepared by the orchestrator on 2026-11-15. This is a worksheet, not a gate record. Only you can write `docs/agent-runs/phase-09/human-gate.md` and `commit.txt`, and the guard blocks agents from both. Copy what you decide from here into `human-gate.md` in your own words.

## What was built
The runtime collaboration-analysis workflow in `modules/rag` has ten stages: planner, resolver, metrics, path finder, community analyst, semantic context, evidence builder, synthesis, claim verification and audit. It runs against the `storageApi` ports and in-memory fakes, with a deterministic local model, as you decided ("Local now, live later"). Supporting pieces:
- versioned prompts and JSON schemas under `prompts/`;
- a benchmark suite (`benchmark-queries-v1`, 46 questions) and gate tests under `tests/adversarial/`;
- documentation in `docs/runtime-agents.md`.

There is no AWS, no new library, no Terraform and no change to core, storage-api, the build or the agent control plane.

## Your decision after round 6 (2026-11-15): "Accept, go to gate"
- You accepted the round 6 conditions in chat with no code or test change (recorded in `run-status.md`, "Decision after code review round 6"). Record this in `human-gate.md` in your own words:
  - **R6-1 (over-refusal):** "Who are the most prolific by the number of their papers?" and similar ("on the basis of their …", "in terms of their …") refuse with the person reason.
  - **R6-2 (widened `/6` residual):** "What does he write about?" is answered from semantic context and names nobody, without saying "he" was not identified.
  - **R6-3 and R6-5 (test adequacy, optional):** no test makes the clause-boundary rule decisive, and two scope checks reuse the system's own classifier. A regression would only over-refuse.
  - **R6-4 (under-refusal, known):** "Who among the members of their group …" is answered as the window-wide ranking, which states its scope.
- **Repair 20 stays the full `sbt check` of record.** Round 7 is not needed, because no code or test changes (the reviewer's NEXT GATE).
- **The code review gate item stands at APPROVE WITH CONDITIONS (round 6), with the conditions accepted by you.** Whether that satisfies "Code review returns APPROVE" is your call at the gate. State it explicitly in `human-gate.md`.
- **Docs pass 9 is done** (`agent-reports/p9-wo-03-documentation-engineer-pass9-report.md`). `docs/runtime-agents.md` is 5064 lines, sha256 `23bab88f…`, REPLAY-MATCH, with 0 broken links. It corrects the 18.2 "/6" row (R6-2) and the boundary citations (R6-3), and records round 6. It is prose only, with no code or test change. One note: writing `human-gate.md` makes the doc's replay check AH stale, because it expects 0 human-gate files. That is a one-line docs fix for later and does not block the gate.
- **Round 6 condition 5** is the decisions carried from round 5: echo, G5e, the `/6`-`/9` residuals, the 12 labels and the Phase 8 finding 5 owner. It is still open, and you settle it in `human-gate.md`.
- Of the open decisions further down, items 1, 2 and 9 are superseded: R4-1 and R4-2 were fixed, and R4-3 to R4-5 were closed in round 5. The rest still need your answer: G5e (a)/(b), the 18.2 residuals `/6` to `/9`, spot-check labels, word lists, D7, the Phase 8 finding 5 owner and the process deviations.

## Update after your "Fix R5-1" (2026-11-15)
- Repair 19 (rag-engineer) and repair 20 (test-engineer) fixed R5-1 and R5-3, and closed R5-2 (one shared refusal check).
- **The full `sbt check` of record is now repair 20:** `verification/p9-repair-20/sbt-check.log`, `SBT_CHECK_EXIT=0`. rag 267/267, adversarial 1176/1176, meta-build `VersionLedgerSpec` 93/93, "Recorded passing gate". The benchmark is unchanged (44/46; graph 44/46; semantic mean recall 0.739 over 23).
- **Code review is now round 6:** APPROVE WITH CONDITIONS (`reviews/round-06-p9-wo-04-code-reviewer.md`). No HIGH or MEDIUM finding. The validator passed, and the control plane is unchanged.
- **Round 6 conditions, all LOW; none makes a claim false:**
  - **R6-1, over-refusal:** "Who are the most prolific by the number of their papers?" now refuses. This is a side effect of the R5-1 fix.
  - **R6-2:** "What does he write about?" is answered from semantic context without saying "he" was not identified. This widens the accepted `/6` residual, a side effect of R5-3.
  - **R6-3, test adequacy:** no test makes the clause-boundary rule decisive (safe direction).
  - **R6-4, under-refusal:** "Who among the members of their group …" is answered as a ranking of everyone. This is a known residual.
- Docs pass 8 is current, except the 18.2 "/6" row (R6-2) and two boundary citations (R6-3).
- The sections below were written earlier. Where they cite repair 16, 18 or round 4, 5, read repair 20 and round 6.

## Update after your "Fix R4-1 and R4-2" (2026-11-15)
- Repair 17 (rag-engineer) and repair 18 (test-engineer) fixed R4-1 and R4-2. "…joint publications with her" now refuses; "Who are the top 10 by their publication count?" is now answered.
- **The full `sbt check` of record is now repair 18:** `verification/p9-repair-18/sbt-check.log`, `SBT_CHECK_EXIT=0`. rag 260/260, adversarial 1170/1170, meta-build `VersionLedgerSpec` 93/93, "Recorded passing gate". The benchmark is unchanged (44/46; graph 44/46; semantic mean recall 0.739 over 23).
- **Code review is now round 5:** APPROVE WITH CONDITIONS (`reviews/round-05-p9-wo-04-code-reviewer.md`). No HIGH or MEDIUM finding. R4-1 to R4-5 are closed; the validator passed (orchestrator).
- **One new LOW, R5-1.** The R4-2 narrowing lets "Who are the most prolific of their coauthors …?" and "Who among the coauthors of their group …?" be answered as a ranking of everyone again; `/7` refused them. No claim is false. Accept, or route one more fix (option (b) in the review).
- Docs pass 7 (`docs/runtime-agents.md`) is current, apart from a few lines that say the repair 18 report and `work/` logs do not exist yet (R5-4). The orchestrator added both afterwards.
- The sections below were written before this update. Where they cite repair 16 or round 4, read repair 18 and round 5.

## Gate evidence
- **Full `sbt check` of record:** `verification/p9-repair-16/sbt-check.log`, `SBT_CHECK_EXIT=0`. rag 251/251, adversarial 1165/1165, meta-build `VersionLedgerSpec` 93/93 (`modules/services` has no tests yet), "Recorded passing gate".
- **Benchmark (P9-WO-02 label rules, your choice):**
  - 44/46 pass. Deterministic graph retrieval 44/46 (95.7%); end-to-end answer 44/46.
  - Semantic retrieval, scored separately: mean recall 0.739 over 23 items. Topics 0.0 and temporal 0.25 are weak.
  - The two failures, BQ-13 and BQ-33, are known (P9-F07). Both abstain safely, and `failureMode` is asserted.
- **Code review:** round 4 APPROVE WITH CONDITIONS (`reviews/round-04-p9-wo-04-code-reviewer.md`). No HIGH or MEDIUM finding. Rounds 1-3: `reviews/round-0{1,2,3}-…`.
- **Agent control plane:** `.claude/hooks/validate-agent-files.sh --all` VALIDATION PASSED (orchestrator, rounds 1 and 3); no control-plane change per `git status`.

## README gate items
| Gate item | Status (review round 4) |
|---|---|
| User text cannot become arbitrary database code | Holds |
| Ambiguous researcher names do not silently resolve | Holds |
| Every numerical and path claim has evidence IDs | Holds (gap notes cite sources too) |
| Unsupported claims removed, weakened or labelled | Holds |
| Prompt injection tests pass | Holds |
| Graph and semantic retrieval evaluated separately | Holds |
| Code review returns APPROVE | APPROVE WITH CONDITIONS (decide below) |

## Decisions already made in chat (record them)
Everything below is in `run-status.md`.
- Setup: local model now, live later; benchmark suite by test-engineer; labels from the sample outputs plus your spot-check.
- Label rules: affiliation years must overlap the window; the bridge metric is the stored `bridgeScore`, with ties stated.
- Hostile names are sanitized and an ID is always shown; the over-abstention fix (P9-F20/F21) is done now; unresolved identities are labelled; minor rendering fixes.
- Only exempt non-researchers; gap notes cite evidence IDs.
- N1 fixed; N2: abstain when not a who/which question.
- The rejected-number echo in a removed claim's `uncertainty` is accepted (labelled).
- R3-1: narrowed fix, then extended into who/which questions; R3-3: test tightened.

## Decisions still open
1. **R4-1 (LOW, under-refusal).** "Which researcher has the most joint publications with her …?" is still answered as a ranking of everyone. Accept, or route a fix (about one more repair round)?
2. **R4-2 (LOW, over-refusal).** "Who are the top 10 by their publication count …?" refuses. Accept, or route?
3. **G5e:** keep option (a), the test adapted to the refusal plus G5e2, or choose (b), narrowing N2?
4. **Known residuals (doc 18.2), accept each or route:**
   - letters-only names and titles that read as words;
   - "Smith and Taylor" in who/which questions (a ranking with notes);
   - titles shown by work ID only;
   - the over-abstention costs (N2, lower-case surnames, the 8-lookup bound);
   - the remaining `/6` and `/7` person-reference residuals ("…what are his topics?" refuses; non-ranking "What does he work on?"; definite descriptions; "Is May a broker?");
   - the reason-wording variant (R4-4);
   - scripts outside the allowlist shown by ID only;
   - P9-F07 (BQ-13, BQ-33), P9-F11, P9-F13, P9-F16.
5. **Spot-check labels:** 12 of the 14 in `verification/p9-wo-02/spot-check-list.md` (items 11 and 14 you already decided).
6. **Word lists:** review `modules/rag/src/main/resources/org/scholarchain/rag/coverage/common-words-v1.txt` and `places-v1.txt`.
7. **D7:** `prompts/graph-templates/rag-graph-templates-v1.md` is a reconstruction of the original `/1` templates; the originals were never committed. If you have an old copy (editor history), compare it.
8. **Phase 8 finding 5:** the production loader job must always pass rag's renderer. Phase 9 did not build that job, so an owner is needed (a later phase).
9. **INFO items R4-3, R4-4, R4-5:** optional.
10. **Process deviations to acknowledge:**
    - The orchestrator's work orders had rag-engineer write logs into `docs/agent-runs/` (repairs 01-05; review round 1 finding 10). This was corrected from repair 07.
    - The orchestrator reported "services 93/93" in chat; that was the meta-build, and it is corrected (R3-2).
    - Several hook blocks occurred; each is recorded verbatim and none was worked around (D13 was judged acceptable by the reviewer).

## Accepted residual risks to state
- Everything is shown only against in-memory fakes and the local keyword planner.
- There are no live Neptune, S3 Vectors or Bedrock calls; prompt v6 is untested with a real model.
- The sample is small (the Phase 7 sample run).

## Commit plan (after your gate record)
Stage by path, never `git add -A`:
- `modules/rag/` (main, resources and test, including the vendored fixtures)
- `prompts/`
- `tests/adversarial/src/`, `tests/adversarial/benchmark/`
- `docs/runtime-agents.md`, `docs/embeddings.md`
- `docs/agent-runs/phase-09/` (including your `human-gate.md`)

Nothing under `target/`. Suggested message: "Phase 09: runtime collaboration-analysis agents (local)". After the commit, you record the hash in `docs/agent-runs/phase-09/commit.txt`.
