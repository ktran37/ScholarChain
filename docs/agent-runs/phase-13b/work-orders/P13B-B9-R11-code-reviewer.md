# Work order P13B-B9 round 11: review of the R10 repairs, the build NIT and the docs passes (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope: the uncommitted working tree. For each item below, the report and evidence are under `docs/agent-runs/phase-13b/`.

- **B6-REPAIR-02** (service-engineer): R10-01, decided by the human ("Derive from model budget (Recommended)"), and R10-04.
  - Files: `ErCallTimeout.scala`, `EntityResolutionJob.scala`, `BatchMain.scala`, `LanguageModelAdjudicator.scala`, and the specs.
  - Report `agent-reports/p13b-b6-repair-02-service-engineer-report.md`; logs in `part-b/verification/p13b-b6-repair-02-sbt-check.txt` and the two `r10-01-*fail-before*.log`.
  - Check:
    - the formula against rag's `RetryPolicy` and the Anthropic and Bedrock clients' real timeouts;
    - the 495 s floor;
    - the pre-call checks (interrupt, time left) and the cost hole they close;
    - whether every finished call is logged before the `GatedLog` closes;
    - whether condition 3 (no HELD_OUT pair reaches a model call or cache read) still holds;
    - the version bumps.
- **B5-REPAIR-03** (rag-engineer): `prompts/models/models-v4.md` and its pins in `PromptFilesSpec`.
  - Report `agent-reports/p13b-b5-repair-03-rag-engineer-report.md`; log `part-b/verification/p13b-b5-repair-03-sbt-check.txt`.
  - Compare the ER bullet with `ErCallTimeout`.
- **B7-FOLLOW-05 and -06** (infra-engineer): R10-02, R10-03, and the ER run-time floor in `run-batch-task.sh`; `scripts/README.md`; `infra/terraform/README.md`.
  - Reports `agent-reports/p13b-b7-follow-05-*` and `-06-*`; evidence in `scripts/test/evidence/p13b-b7-follow-05/` and `-06/` (orchestrator `shasum -c` exit 0 for both).
  - Check the floor arithmetic against BatchMain's rule and the stop margin.
- **B2-REPAIR-03** (build-engineer): R8-05, the comment in `docker/batch/Dockerfile`.
  - Report `agent-reports/p13b-b2-repair-03-build-engineer-report.md`; log `part-b/verification/p13b-b2-repair-03-sbt-check.txt`.
- **B10-DOCS and B10-DOCS-02** (documentation-engineer): `docs/storage.md`, `runtime-agents.md`, `rest-api.md`, `embeddings.md`, `entity-resolution.md`, `README.md`.
  - Reports `agent-reports/p13b-b10-docs-*`.
  - Check, by spot checks: links; that claims match the evidence; that nothing claims a live call; that no metric is given for the held-out split (H1); that the `README.md` module-graph text does not contradict `CLAUDE.md` without saying so.
- **The draft gate proposal** `drafts/part-b-gate-record-proposal.md` and the draft commit plan `drafts/part-b-commit-plan.md`.
  - Is every open finding carried?
  - Are G2 and G6 now correct?
  - Does the commit plan stage every Part B path (including the firewall artifact, the new spec files, `prompts/models/models-v4.md`, and the evidence directories `scripts/test/evidence/p13b-b7-follow-05/` and `-06/`) and nothing else?

B8 (test-engineer) is running now and is reviewed separately.

Bash:
- Only your allowlisted read-only commands, one plain command per call.
- No sbt, no terraform: test-engineer's sbt is running.
- Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.
- Do not read label files.

Report:
- Verdict.
- Earlier findings, each marked closed or open.
- New findings `P13B-R11-NN`, each with severity, file:line, owner and fix.
- The report contract (STATUS ... NEXT GATE).
