# Work order P13B-B8-REPAIR-01: allowlist precision and degradation visibility (test-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-12-b8-code-reviewer.md` P13B-R12-01 and P13B-R12-02 (LOW). All limits and host rules of `work-orders/P13B-B8-test-engineer.md` (with amendment 1) apply: `tests/**` only; $0; 127.0.0.1 stubs; one sbt at a time.

**Human decision (chat, 2026-11-18, AskUserQuestion), verbatim answer:** "Fix all three now" (R12-01, R12-02, R12-03).

## Changes

1. **R12-01.** In `P13bSourceBoundarySpec`, make the R5-11 allowlist precise:
   - key each entry by (file, host, occurrence count), or by line, so that a new live-host literal in a listed file fails;
   - extend the scan to test resources (`src/test/resources/**`: `.conf`, `.json`, `.properties`, `.yaml`, `.txt`) under `modules/**` and `tests/**`;
   - keep the negative self-tests, and add one for a new literal in an allowlisted file and one for a live host in a resource file.
2. **R12-02.** In `P13bDeployedQuerySpec`, the Voyage-dimension-mismatch and S3 Vectors throttling tests must also assert that the client can see the degradation: the semantic gap note (`GapNote("No semantic context: ...")`, `CollaborationWorkflow`) reaches the REST answer summary or `/v1/explain`.
   - If it does not reach the client, do not fix production code. Report it as BLOCKED-ON OWNER (rag-engineer or service-engineer, whichever owns the drop), with the failing assertion. Keep that one assertion disabled with a clear reason, so the gate stays green, and say so.
3. **After P13B-B6-REPAIR-04.** service-engineer changes the ER `promptVersion` to a single `sha256:` prefix and bumps the adapter rule version. Re-check your item-8 test (`P13bErFirewallSpec`, `endsWith` on `promptVersion`) and update it if needed. Assert the single prefix.

## Verification and report

Run `sbt -batch adversarial/test` while working, then one `sbt -batch check`. End with the report contract (STATUS ... NEXT GATE): the exact pass/fail list, the fail-before for each new check, and the totals, completion time, exit code and full check log path.
