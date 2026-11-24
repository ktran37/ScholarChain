# P16-WO-02 code-reviewer: combined review before commit 1

Issued by the orchestrator on 2026-11-23. Authority: `docs/agent-runs/phase-16/prompt.md` (D1-D12, D2b, D9, D9b). Read-only. Two parallel reviews; each returns its own verdict (APPROVE / APPROVE WITH CONDITIONS / REQUEST CHANGES) with numbered findings (file:line, severity, concrete failure scenario).

All changes are uncommitted in the working tree. Agent reports are summarised in `docs/agent-runs/phase-16/run-status.md`; work orders are in this folder.

## Review A: entity-resolution firewall and the services entry (WO-01b, WO-01d)

Files: `modules/entity-resolution/**` (git diff plus new `review/HeldOutLlmEvaluation.scala`, `src/main/resources/evaluation/held-out-llm-evaluation-p16.json`, `src/test/.../HeldOutLlmEvaluationSpec.scala`), `modules/services/src/main/scala/org/scholarchain/services/er/HeldOutLlmEvaluationMain.scala`, `modules/services/src/test/scala/org/scholarchain/services/HeldOutLlmEvaluationMainSpec.scala`.

Focus: the Phase 13b firewall still holds for every production and calibration path (HELD_OUT pairs make 0 provider calls); the evaluation-only gate cannot be reached from any other path; the once-only claim and the approval-record checks (committed, unchanged against HEAD, exact `APPROVED held-out LLM evaluation config sha256:` line); the frozen config and its pin; no label leak into the gate; `er-held-out-report/3` (`byPath` with the LLM row, abstain and fail-closed as outcomes, `heldOutErrors`) and that `/2` is unchanged; the key read only from the Anthropic ID, never printed or logged; pre-checks before any client; exit codes; module boundaries (entity-resolution depends only on core); test adequacy (fail-before and pass-after claims, doubles only).

## Review B: the suite, the label rule and the WO-01c repair (WO-01, WO-01c)

Files: `experiments/p16-evaluation/**`; `docs/agent-runs/phase-16/verification/p0-local-preflight/**`; `scripts/lib/common.sh`, `scripts/plan.sh`, `scripts/deploy.sh`, `scripts/cleanup.sh`, `scripts/README.md`, `scripts/test/**` changes, `infra/terraform/envs/course/outputs.tf`, `infra/terraform/envs/course/tests/anthropic_secret_target.tftest.hcl`.

Focus:
- The suite: each metric definition matches README Phase 16 groups 1-7 and prompt D2-D8; definitions are written before any count; input pins; no label read where it should not be; bootstrap and Wilson rules; the factory counting rules (D7); determinism; both manifests (`p16-evaluation`, `p16-er-held-out`) and their bounds; `run_er_held_out.sh` refusals and collection; `replay_local_10k.sh` flags against P0 (source of each flag); the P0 freeze (no account ID, ARN, secret or home path).
- Gate 1, the label rule: the E query set `experiments/p15-e-retrieval-modes-r2/queryset.json` (rule `experiment-queryset/5`) is rule-derived from DBLP source keys and was not produced by the prompt under evaluation; review the rule and its code.
- WO-01c re-review of findings 1, 4 and 5 from the first review (in `run-status.md`), and its evidence (the repair round's test output is summarised there; rerun nothing).
