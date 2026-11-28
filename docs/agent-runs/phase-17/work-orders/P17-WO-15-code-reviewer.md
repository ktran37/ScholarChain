# P17-WO-15 code-reviewer: review of the 2026-11-28 additions

Issued by the orchestrator on 2026-11-28 at the human's request ("Yes, review first"), before the human signs the Phase 17 gate. Read-only review; no file written by you (your report text is saved by the orchestrator).

Scope, uncommitted in the working tree (see `git diff` and the files):

1. `docs/architecture.md`, section 9 "Values fixed in code" (P17-WO-14, documentation-engineer, two rounds; work order `work-orders/P17-WO-14-documentation-engineer.md`). Nothing else in that file changed (`git diff docs/architecture.md`).
2. `docs/agent-runs/phase-17/agent-report.md`, the section "Note on file paths named in the agents' own reports (added 2026-11-28)" at the end (orchestrator).
3. The two lines the orchestrator added to `drafts/gate-record-proposal.md` (scope line "Added on 2026-11-28" and the process note) and the 2026-11-28 entry at the end of `run-status.md`.

Check, by reading the code and the cited records (do not take the text as given):
- Every value, line number, file, version string and override variable in section 9 matches the code; every link resolves; no sentence claims more than the code shows (for example the exit codes and the order "before any key is read" in `HeldOutLlmEvaluationMain.scala`). Whether the opening sentence ("deployment settings ... come from configuration and Terraform outputs") is true for the code paths named.
- For the path note: each kind it lists is real, and each named example is accurate (Phase 05 `ProbeTmpSpec.scala`, Phase 06 `human-gate-emr-spark-run.md` and the 2026-11-11 deferral in `phase-06/run-status.md`, Phase 10 `jdk17-src/`, Phase 17 `wo02b/check.py`, decision D3 in `prompt.md`, amendment B). Sample at least 10 of the shortened paths and name ranges in the agents' reports of phases 05, 09, 10, 11 and 14 and check them against `git log --all --name-only`. Report any path named in an agent's report that names work missing from the repository: the note claims every path the orchestrator found fits a kind.
- Nothing in these additions mentions a course grading or checking tool.

Your Bash is limited to the read-only allowlist. Verdict APPROVE / APPROVE WITH NITS / REQUEST CHANGES, findings with file:line, severity and a concrete failure scenario, then the standard report contract.
