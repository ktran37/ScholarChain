# Work order P13B-B9 round 12: review of P13B-B8 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. This review is read-only; you write nothing.

## Scope

**B8** (test-engineer): `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/` (`P13bKit`, `P13bSourceBoundarySpec`, `P13bDeployedQuerySpec`, `P13bBatchDispatchSpec`, `P13bErFirewallSpec`).
- Work order: `work-orders/P13B-B8-test-engineer.md` (items 1-9 and amendment 1).
- Report: `agent-reports/p13b-b8-test-engineer-report.md`.
- Check log: `part-b/verification/p13b-b8-sbt-check.txt`.

## What to check

- Does each item actually test what it claims, or can it pass vacuously? Check the non-zero file counts, the negative self-tests, and the baseline for the HELD_OUT tests.
- Close or keep open R1-02, R4-02, R5-02 (cross-module), R5-11 (test part), and R9-06. R9-06 was met by a cross-module test, with mutant coverage shown by code reading only.
- Does the loopback guard (a `SecurityManager` on JDK 17) really refuse non-loopback connects? State its limits.
- Is the R5-11 allowlist of 10 "reviewed live-literal" files justified?
- Do the tests read no split manifest or label file, and print nothing of the bundled artifact?
- Do the stubs use synthetic data only?
- Two INFO items from the report. For each, say whether it needs a route:
  - the double `sha256:` prefix in `promptVersion`;
  - S3 Vectors throttling or a Voyage dimension mismatch gives a 200 answer from graph evidence only.

service-engineer is now running P13B-B6-REPAIR-03 (R11-01) and its sbt. Review that change only if it has reported by the time you finish; otherwise say it is pending.

## Rules

Bash:
- Only your allowlisted read-only commands, one plain command per call.
- No sbt and no terraform.
- Never run a Bash command containing "secret", "credentials" or ".key".
- Do not read label files.

Report:
- Your verdict.
- The earlier findings, each marked closed or open.
- New findings as `P13B-R12-NN`, each with severity, file:line, owner and fix.
- The report contract (STATUS ... NEXT GATE).
