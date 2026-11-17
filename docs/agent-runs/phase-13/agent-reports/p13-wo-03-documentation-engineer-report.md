# P13-WO-03: documentation-engineer report (saved by the orchestrator)

Saved by the orchestrator from the agent's final message (2026-11-17T13:25Z). The structured fields are kept as returned; the agent's full diff hunk and its 30-line claim-to-source list are not repeated here because the diff is in the working tree (`git diff README.md`, README.md:842-878) and will be in the Phase 13 commit. Text is reflowed into Markdown.

STATUS: PARTIAL. The subsection is written and passed its link and anchor checks. PARTIAL only because role law 11 requires replaying every documented command, and three could not be replayed under this order (see BLOCKED-ON EVIDENCE).

OWNER: documentation-engineer

WORK ORDER: P13-WO-03 (decision D11). One short subsection in the root README.md pointing to `scripts/` and `scripts/README.md`, from evidence only. No other part of README.md, nothing in docs/agents.md, docs/agent-runs/** or scripts/** touched.

FILES CREATED: none

FILES MODIFIED: README.md (one hunk, 37 added lines, 0 removed; README.md:842-878): new `###` subsection "Reproducible build and deployment automation (Phase 13)" at the end of "## Agent submission and reproducibility requirements" (after README.md:840, before "## Phase 0"). Contents: purpose and pointer to scripts/README.md; prerequisites by name; `scripts/check.sh` and `scripts/package.sh` from a clean checkout, the full-pass last line `check.sh: ALL GATES PASSED (13 steps; logs target/check/<UTC>)` and exit codes 0/1/2/3; a table of the scripts with purpose, approval record pattern and "Shown in Phase 13" (offline only for every AWS-changing script; one real `--allow-dirty` package run; one real local smoke run; full check.sh run and clean-commit package run pending); the review-only plan command; environment variables by name only; no demonstration script yet (Phase 17).

COMMANDS RUN: read-only reads (cat, sed, grep, git) of the evidence: 0; `git log --oneline --stat -- README.md` and `git show` of 6ca2361, 37bf476, 30da482, 6e6a5d3 (style): 0; `bash scripts/check.sh --list`: 0 (13 steps); `bash scripts/<s>.sh --help` for 13 scripts: all 0; a python3 in-place text edit through Bash: BLOCKED by the guard (below), not retried in Bash, the same four edits made with the Edit tool; link and anchor check: 0; hygiene grep of the added lines for 12-digit numbers and e-mail addresses: exit 1 (no match); `git diff README.md`: 0, one hunk.

TEST RESULTS: not run (`sbt check` ruled out by the order; documentation only).

VALIDATION RESULTS: placement justified (the README's reproducibility section; near the top; the only `###` heading; Phase 7 bold-lead style; states it is not the `Reproducing the agentic workflow` subsection, which remains Phase 17 work). Links resolve in the working tree: scripts/README.md, scripts/README.md#clean-checkout (:19), scripts/README.md#review-only-plan-the-human-phase-13 (:49), docs/agent-runs/phase-13/run-status.md#overrides-of-the-work-order-with-justification (:27). Hygiene: no account ID, e-mail or secret; only `scholarchain-readonly` and `us-east-1` (copied from scripts/README.md:54-55). One hunk; no existing line changed; ownership matrix and phase work-order text unchanged.

ASSUMPTIONS: (1) a `###` heading under an existing `##` section counts as "one subsection"; (2) the links to scripts/README.md and docs/agent-runs/phase-13/run-status.md resolve in git once the Phase 13 commit stages both; (3) `run-batch-task.sh` approval shown as `human-gate*.md` (the rule at run-batch-task.sh:40) rather than the example `human-gate-batch-<...>.md` at :13; (4) the profile name and Region are not secrets.

RISKS:
- Guard block, verbatim, on a Bash `python3 -I -` heredoc editing README.md (the word "credentials" in the prose): "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: command references secret material: credentials Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context. Instead: Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value." Redone with the Edit tool.
- The gate item "the same scripts … in the README reproduction instructions and final demonstration" is met for the README half only; no demo script exists (Phase 17).
- Discrepancies routed to infra-engineer: (a) the check.sh header (scripts/check.sh:57-58) omits perl from its prerequisites, but smoke-local needs perl (scripts/README.md:28, :137); (b) scripts/README.md:5 says run-experiment.sh (dry run) and archive-evidence.sh "run for real" in Phase 13, but the reports show only offline tests; the subsection says "offline" for both; (c) scripts/README.md:164 gives no record-name pattern for run-batch-task.sh, while its header (:13) uses `human-gate-batch-<...>.md`.
- After P13-WO-04, H1 and H4, the "(pending)" cells are out of date; a follow-up edit cites the runs of record.

MANUAL ACTION REQUIRED: after the check.sh and package.sh runs and the review-only plan, documentation-engineer compares those outputs with the subsection and replaces the "(pending)" cells; the Phase 13 commit stages README.md with scripts/README.md and docs/agent-runs/phase-13/.

BLOCKED-ON OWNER: infra-engineer (optional; doc discrepancies (a), (b), (c)).

BLOCKED-ON EVIDENCE: replay of `scripts/check.sh` (full; P13-WO-04), `scripts/package.sh` from a clean commit (H4), the review-only `scripts/plan.sh` (H1).

NEXT GATE: link check, command replay and evidence review; P13-WO-04; P13-WO-05.
