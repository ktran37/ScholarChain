# Work order P13B-B10-DOCS-04: models-v4 sha in the ER replay block (documentation-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `agent-reports/p13b-b5-repair-04-rag-engineer-report.md` RISKS. Limits of `work-orders/P13B-B10-DOCS-documentation-engineer.md` apply. No sbt (test-engineer's sbt is running).

## Change

Update `docs/entity-resolution.md` replay block 14.7 (around line 1688). It still shows the old `models-v4.md` sha256 `a2e16c29…cd44`; the file now hashes to `e0399dcd7acc60e282550955611407fa3b0d918734a38e23c38a4e74bd22ab54`, after rag-engineer's in-place edit P13B-B5-REPAIR-04.

1. Re-run `shasum -a 256 prompts/models/models-v4.md` and paste its output.
2. Check every other doc that cites the v4 sha. Replay each command you change.
3. Where the docs cite `models-v4.md` for the ER admission rule, check that the text matches the page.

## Report

Path check, `bash scripts/test/test-doc-citations.sh`, report contract (STATUS ... NEXT GATE).
