# P16-WO-01c code-reviewer review (condensed)

Assembled by the orchestrator from the reviewer's report (2026-11-23). Read-only review of the targeted plan, deploy and cleanup for the Anthropic key store.

VERDICT: APPROVE WITH CONDITIONS.

Conditions: C1 the real test, shellcheck, fmt and validate output with fail-before evidence; C2 the infra-engineer report with the runbook and the read profile goes to review; C3 finding 1 fixed or accepted by the human.

1. LOW-MEDIUM `scripts/lib/common.sh:411-420` (`plan_kind`, used at `deploy.sh:242, 255-259, 451-453`): an untargeted full plan whose only change is the Anthropic entry was classed as the targeted kind, so `deploy.sh` would skip the ECR image check, services-stable wait, revision read-back and smoke test. Fix: the targeted kind only when the prior state holds no other managed resource.
2. MEDIUM (evidence): no real test output supplied.
3. MEDIUM (evidence): the runbook and the read profile were not in the reviewed files. By code: nothing reads, prints or stores a key value; the module creates no secret version.
4. LOW `scripts/test/test-cleanup.sh` ~511-515, ~538: the targeted cleanup tests assumed no outputs after the apply; add the case where the full cleanup runs on a key-only state.
5. LOW `common.sh:441`: no test of an in-place update.
6. INFO `outputs.tf:38`: `lookup(..., null)` could hide a future key rename; a full plan still fails at `modules/identity/main.tf:123`.
7. INFO `cleanup.sh:186-195`: the scoped record has no plan sha or date (as the full cleanup); a Phase 17 repeat should name the phase or date.
8. INFO `cleanup.sh:252, 255-258`: failure messages cite a README section written for the full cleanup.
9. INFO: AWS creates the `aws/secretsmanager` key on first use, outside Terraform; service-managed, no fee, no deletion window.

Passed by reading: a wider plan cannot pass as the targeted kind; the scoped cleanup cannot destroy anything else; the full cleanup refuses a scoped record; bootstrap and full cleanup unchanged; recovery window 0 (ForceDeleteWithoutRecovery); ownership; CLAUDE.md rules 4-6.

Repair round 1 (infra-engineer, 2026-11-23) fixed 1 and 4 and added the tests for 5; re-review in Review B of P16-WO-02 (`P16-WO-02-code-reviewer-B.md`): resolved.
