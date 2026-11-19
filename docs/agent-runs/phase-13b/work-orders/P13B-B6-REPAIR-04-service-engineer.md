# Work order P13B-B6-REPAIR-04: ER promptVersion prefix (service-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B.

Source: `reviews/part-b-round-12-b8-code-reviewer.md`, finding P13B-R12-03 (NIT).

Limits: all limits and host rules of `work-orders/P13B-B6-service-engineer.md` apply. One sbt at a time.

**Human decision.** Asked in chat on 2026-11-18 (AskUserQuestion), the human answered, verbatim: "Fix all three now". That answer covers R12-01, R12-02 and R12-03.

## Change

`LanguageModelAdjudicator.scala:42` builds the prompt version as `s"${prompt.id}@sha256:${prompt.sha256}"`. `PromptSpec.sha256` already returns `sha256:<hex>`, so the recorded value comes out as `...@sha256:sha256:<hex>`.

1. Change it to `s"${prompt.id}@${prompt.sha256}"`, which gives `...@sha256:<hex>`.
2. Bump the adapter rule version: `services-er-adjudicator/4`, or the next number after the version in force when you start.
3. Update `ErAdjudicatorSpec` and any services spec that pins the old form or the old rule version.
4. Add a test that the prompt version has exactly one `sha256:` prefix. Show the fail-before.

Do not edit `tests/**`. test-engineer's `P13bErFirewallSpec` item 8 checks the end of `promptVersion` (an `endsWith` check). If that check breaks, report it as BLOCKED-ON OWNER: test-engineer, quoting the assertion; test-engineer runs next anyway.

## Verification and report

1. `sbt -batch services/test`.
2. One `sbt -batch check`. If the `p13b` suite fails only on the `promptVersion` form, report that failure exactly.
3. Report contract (STATUS ... NEXT GATE), with the real totals, the completion time, the exit code and the path of the check log.
