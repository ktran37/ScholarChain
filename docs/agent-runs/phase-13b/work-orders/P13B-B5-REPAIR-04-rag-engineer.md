# Work order P13B-B5-REPAIR-04: models-v4 ER admission text (rag-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B.

Source: `agent-reports/p13b-b6-repair-03-04-service-engineer-report.md`, RISKS. All limits of `work-orders/P13B-B5-rag-engineer.md` apply. One sbt at a time; you are the only sbt user.

## Change

`prompts/models/models-v4.md` (around line 116) says that no ER call starts when "less than one call's timeout (435 s)" is left. Since P13B-B6-REPAIR-03 (R11-01, human decision "Fix it now"), the rule is different: a call starts only when one call's timeout plus the 60 s reserve (435 + 60 = 495 s) is left. Change the page as follows:

- State the new rule.
- Say that at exactly `--max-seconds 495`, in practice no call starts. The `run-batch-task.sh` floor of `--max-minutes 11` gives 540 s.
- Name the current versions: `services-er-job/3` and `services-er-adjudicator/4`. The ER `promptVersion` now carries a single `sha256:` prefix (P13B-B6-REPAIR-04).

`models-v4.md` has never been committed; it is new in this uncommitted Part B tree. So edit it in place, update its pin in `PromptFilesSpec` and the arithmetic or text assertions, and keep v3 and v2 unchanged. If you judge that a new `models-v5.md` is needed instead, say why.

## Verification and report

1. Run `sbt -batch rag/test`.
2. Run one `sbt -batch check`. It also stands as the check for service-engineer's P13B-B6-REPAIR-04 edits, which are already in the tree.
3. Report the new sha256, using the report contract (STATUS ... NEXT GATE) with real totals, the completion time, the exit code and the full check log path.

The disk is low (about 10 GB free). Write no large scratch files.
