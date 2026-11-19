# Work order P13B-B10-DOCS-03: ER version and admission text (documentation-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B.

Source: `agent-reports/p13b-b6-repair-03-04-service-engineer-report.md`, RISKS (stale text). The limits of `work-orders/P13B-B10-DOCS-documentation-engineer.md` apply. No sbt.

## Changes

In `docs/entity-resolution.md` (around lines 1530, 1567, 1586, 1636) and `docs/runtime-agents.md` (around 691, 695):

1. Change the versions:
   - `services-er-job/2` becomes `services-er-job/3`;
   - `services-er-adjudicator/3` becomes `services-er-adjudicator/4`.
2. Change the admission rule. "No call starts when less than one call's timeout (435 s) is left" becomes "No call starts when less than one call's timeout plus the 60 s reserve (435 + 60 = 495 s) is left". The source is P13B-B6-REPAIR-03, R11-01, the human's "Fix it now".
3. Add the consequence that the report states. At exactly `--max-seconds 495`, in practice no call starts. The script floor `--max-minutes 11` gives 540 s, which leaves about 45 s for reading input before the first call.
4. Record that the ER `promptVersion` now has a single `sha256:` prefix: `<id>@sha256:<hex>`. The source is P13B-B6-REPAIR-04, R12-03.
5. Re-run every replay command you change.

Do not edit `prompts/**`. rag-engineer updates `models-v4.md` separately.

## Report

- Path check.
- `bash scripts/test/test-doc-citations.sh`.
- Report contract (STATUS ... NEXT GATE).
