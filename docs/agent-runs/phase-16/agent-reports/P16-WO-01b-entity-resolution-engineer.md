# P16-WO-01b entity-resolution-engineer: evaluation-only LLM path for the single held-out run (condensed, rounds 0-2)

Assembled by the orchestrator from the agent's reports (2026-11-23 to 2026-11-24). Scope: `modules/entity-resolution/**`. Tests use doubles only; no AWS, no model call; `evaluate-held-out` and the new command were never run for real.

## Round 0

- New `review/HeldOutLlmEvaluation.scala`, command `evaluate-held-out-llm` in `SplitV7Cli`; frozen config `src/main/resources/evaluation/held-out-llm-evaluation-p16.json`, sha256 `e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71` (pinned as `PinnedConfigSha256`): model `claude-haiku-5-5`, prompt `rag-er-adjudication-prompt-v1@sha256:0c72e55b…3978` (the Phase 15 values), timeout 435000 ms, maxCalls 114, policy hashes `sha256:aa7349…` and `sha256:94a7f0…` (accept 0.8, reject 0.3), split manifest file `5425fc49…`, firewall `5d9c8052…`, queue `33532e28…`.
- `AdjudicationGate.evaluationOnly`; an evaluation-only gate is not `firewalled`, so `ResolveEntry.runInMemory` refuses it; the production firewalled run over the real gold queue sends 0 HELD_OUT pairs.
- Report `er-held-out-report/3` (`buildWithPaths`): `byPath` with an LLM row (abstain and fail-closed as outcomes) and `heldOutErrors`; `/2` unchanged. Once-only claim at `docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json` (create-new, before the first call).
- Fail-before: `sbt -batch "entityResolution/Test/compile"` "72 errors found"; removed-field test for `heldOutErrors`: "Failed: Total 1, Failed 1". Pass-after: "HeldOutLlmEvaluationSpec ... 22 total", "Passed: Total 46, Failed 0". First `sbt check` failed at scalafmtCheck only; after scalafmt, final `sbt -batch check` EXIT=0, `[success] Total time: 1593 s`, 0 errors.
- The human's record must carry the bare LF line `APPROVED held-out LLM evaluation config sha256: e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71`.

## Round 1 (Review A F2, F3, F4, F6)

- F2 `precheck(args)`: provider-free; every pre-claim check plus a rule-only in-memory run (`SplitV7Cli.llmPrecheck`, shared `runChecks`).
- F3 run files written as soon as the run returns; failures after the claim write `held-out-llm-evaluation.FAILED.json` and `run-claim.FAILED.json`.
- F4 claim tracked in git refuses; plain `evaluate-held-out` refuses while the claim exists.
- F6 staged-only record refused (`git cat-file -e HEAD:<rel>`); `llmConsistency` recorded.
- Fail-before "12 errors found" (missing symbols). Pass-after: HeldOutLlmEvaluationSpec 28, HeldOutRefusalSpec 9, HeldOutReportSpec 9, AdjudicationFirewallSpec 15: "Passed: Total 61, Failed 0". scalafmt "Reformatted 2 ... 1 Scala sources". `sbt -batch check` EXIT=0, `[success] Total time: 1679 s`, 0 errors. Config sha256 unchanged.

## Round 2 (Review A N1, N2)

- N1: a claim committed in HEAD counts as tracked after `git rm` or `git rm --cached`; `evaluate-held-out` refuses when tracked or when the probe fails.
- N2: `redactPaths`; failure messages and records hold no absolute root, out-dir or home path.
- Behavioural fail-before: "Failed: Total 2, Failed 2" (N1 `Right(false)` after `git rm`; F3/N2 an absolute `/var/folders/...` path in stderr). Pass-after targeted "Passed: Total 5, Failed 0"; spec 30 tests. `sbt -batch check` EXIT=0, `[success] Total time: 1691 s`, 0 errors. Config sha256 unchanged.

## The single command (run by the human, once, from the repository root)

```
sbt -batch "set ThisBuild / bgCopyClasspath := false" "services/runMain org.scholarchain.services.er.HeldOutLlmEvaluationMain evaluate-held-out-llm --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --evaluation-approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md --out-dir <OUT_DIR>"
```

`experiments/p16-evaluation/run_er_held_out.sh` builds exactly this.
