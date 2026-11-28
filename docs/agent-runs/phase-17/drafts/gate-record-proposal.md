# Phase 17 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-28

## Decision
- [x] ACCEPT WITH CONDITIONS (listed under "Conditions I accept").
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- **Work order:** README "Phase 17: produce documentation, final review, and release" (`prompt.md`). Chronology: `run-status.md`.
- **Documents:** `README.md` (submission part), `docs/architecture.md`, `docs/data-lineage.md`, `docs/threat-model.md`, `docs/service-limits.md`, `docs/runbook.md`, `docs/api-reference.md`, `docs/demo-script.md`, `reports/final/final-report.md`, `docs/incidents/**`.
- **Release:** `releases/release-manifest.json` and `releases/README.md`.
- **Phase reports:** `agent-report.md`, `review-report.md`, `test-report.md`, `repair-01.md`; reviews P17-WO-08 (A, B) and P17-WO-12.
- **Added on 2026-11-28, after the final review:** `docs/architecture.md` section 9 "Values fixed in code" (P17-WO-14, documentation-engineer, three rounds) and the note on file paths named in the agents' own reports at the end of `agent-report.md` (orchestrator). Reviewed in `reviews/P17-WO-15-code-reviewer.md`: REQUEST CHANGES, then APPROVE WITH NITS after one fix round.

## README gate items
| Gate item | My finding |
|---|---|
| `sbt clean check` from a clean checkout | [x] met at attempt 2 (4,977 tests, 0 failed, 2 skipped). Attempt 1 FAILED on one timeout and is reported. |
| Terraform validates; archived plan matches the documented final state | [x] met. 0 resources; the last plan is recorded by its sha256. |
| README commands replayed | [x] met for the local commands; the others are labelled as not run. |
| The bounded pipeline can be rerun | [x] met locally (same run ID); a cloud rerun needs a redeploy. |
| Query and evidence examples work | [x] met locally, as printed. |
| Final reviewer returns APPROVE | [x] met (`reviews/P17-WO-12-code-reviewer.md`). |
| Cleanup script rehearsed | [x] met (Phases 14 to 16). |
| Release manifest complete | [x] met; 27 values stay "not recorded" with their reasons; commit and tag are mine. |

## Conditions I accept
1. **Failed attempt 1** of the final `sbt clean check` (`RepairR2Spec` F3 timed out; sleep is the likely cause, not proven) stays a failed attempt. No controlled rerun is required.
2. **Unmet condition of mine, Phase 13b Part A G1 (a):** the per-source held-out cells were never implemented. I accept it as a disclosed limitation; the held-out set is not used again.
3. **Dataset shortfall:** ORCID input is synthetic; the A and B inputs share 0 DOIs with the OpenAlex and Crossref samples, so linkage was shown only on the committed sample. I chose not to run a larger linked run ("Yes, skip it and commit").
4. **No ranking, community or bridge question was answered on AWS**; the B4 fix cannot be attributed to one change.
5. Two long-running services and one-off tasks, not three long-running services; OpenSearch was not built; the release commit was never deployed; a rollback was tested offline only.
6. **Post-gate edit of `docs/evaluation.md`** (dated notes after my Phase 16 gate) is accepted.
7. Known stale rows in `docs/rest-api.md`, `infra/terraform/README.md` and `docs/entity-resolution.md` stay as listed.
8. No demonstration redeploy.

## Confirmations (tick only what is true)
- [ ] The Anthropic key pasted in chat in Phase 14 is deleted at the provider. (ONLY YOU CAN CONFIRM: tick it only if you deleted it in the Anthropic Console.)
- [ ] I rotated or removed nothing else and no other secret was exposed, as far as I know. (ONLY YOU CAN CONFIRM.)
- [x] E-mail address in git history (Phase 15 plan copies, redacted in the tree, already on `origin/main`): I leave the history as it is.
- [x] The student name and university e-mail in the README are correct.
- [ ] I removed `$HOME/sc-demo` and the two local Docker tags of P17-WO-09a. (NOT YET: `$HOME/sc-demo` still existed on 2026-11-28; tick after you remove them.)

## Amendment B (PROPOSED; patch sha256 `66ce5660…ed88c`)
- [ ] Ratified in `ratification.md` as a separate step after this gate.
- [x] Declined: the final report stays at `reports/final/final-report.md`, and the `CLAUDE.md` graph line stays as a known limitation.

## Process notes accepted
- [x] The disclosures in `review-report.md`: guard blocks and near substitutes, scratch writes through Bash (gap 1A), the throw-away token, `pkill -f`, the account ID in one agent's session, two permission denials that nobody retried, and the orchestrator's mistakes.
- [x] Agents made no AWS call and no paid model call in Phase 17.
- [x] The 2026-11-28 additions (architecture section 9, the path note) came after the final APPROVE (P17-WO-12) and were reviewed separately by code-reviewer (P17-WO-15, APPROVE WITH NITS); I accept them.

## Manual changes made
- None to repository files by me, other than this record and, in the commit that records this phase's hash, one `Accepted commit:` line added to each of the phase 00 to 13 human gates (the hash already in each phase's `commit.txt`), written with `add_gate_hashes.py`.

## Follow-ups (owner)
- **Me:** video and its link in `docs/demo-script.md` and the README, push, tag, instructor access, repository URL check, organization Region policy, when to delete the read-only role, a look at the Mermaid diagrams on GitHub.
- **spark-engineer:** time limit of `RepairR2Spec`. **rag-engineer:** the wording-binding check.

## Commit
- The human records the accepted hash in `docs/agent-runs/phase-17/commit.txt`.

Signature:

Accepted commit:
