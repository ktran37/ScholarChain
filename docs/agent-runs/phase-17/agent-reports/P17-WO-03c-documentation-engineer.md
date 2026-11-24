# P17-WO-03c documentation-engineer (repair round 1) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P17-WO-03c, repair round 1. Review B findings 3, 4, 7 and 9 in `docs/threat-model.md`, `docs/runbook.md`, `docs/api-reference.md` and the named lines of `docs/rest-api.md`.

Per finding (each checked against its evidence first; all four are correct):

| # | Evidence checked | Change |
|---|---|---|
| 3 | `phase-15/run-status.md:93` and `experiments.md:519` give 13/19/22, set in `course.local.tfvars`. `course.tfvars:15` has the committed 10/15/20 | `threat-model.md` budget row names the Phase 15 override and the plan at `a41ad5c`. `runbook.md` 2.4 says the local file held the address and, for Phase 15, the thresholds. Both link `experiments.md` section 4.3 |
| 4 | In `Routes.scala` `noQuery` is called on every `/v1` route except neighbors, and not on `healthz`, `readyz` or `metrics`. `HttpHost.serve` answers 400 for an unparsable URI before routing | `api-reference.md` now says "Every other `/v1` route", that the probes and `/metrics` ignore parameters, and that a malformed query string is 400. `rest-api.md` lines 303-304 corrected and dated |
| 7 | `Auth.scala:174` holds the real `SecretsManagerTokenSource`, with no "not implemented" text in the file. `rest-api.md` section 21.6 describes it, and the archived AWS smoke of 2026-11-22 passed | One dated note inside `rest-api.md` line 389. The original Phase 10 text is kept |
| 9 | `CollaborationWorkflow.scala:952` and `claim()`. `ClaimVerifier.kept` is true only for VERIFIED and PARTIALLY_SUPPORTED. `evaluation.md` 5.1 | `api-reference.md` claims row states the placeholder text. It names `CONFLICTING` as well as `UNSUPPORTED`, because the code replaces both. This is slightly wider than the finding |

FILES CREATED: none

FILES MODIFIED:
- docs/threat-model.md
- docs/runbook.md
- docs/api-reference.md
- docs/rest-api.md (3 lines added, 3 removed)

COMMANDS RUN (one plain command per call):
- `scripts/test/test-doc-citations.sh`: exit 0
- `git status --short`, and `git diff`, `git diff --numstat` and `git diff --check` on `docs/rest-api.md`: exit 0
- `wc -l`, `shasum -a 256`, `sed -n`, `grep` and `ls -d` lookups. Two greps that contained a dollar sign matched nothing because of shell and regex quoting. I used the other evidence lines and the Edit results instead.

TEST RESULTS: `scripts/test/test-doc-citations.sh`: "PASS: 3 checks (infra/terraform/README.md deployment-role citations; read-only)". This test reads `infra/terraform/README.md` and the scripts only. It does not check `docs/rest-api.md`. sbt not run (rule 4).

VALIDATION RESULTS:
- `docs/rest-api.md` is 3,960 lines before and after, and each hunk is line-neutral. `scripts/smoke-test.sh` cites lines 596, 2074 and 2084. I confirmed line 596 still holds its text. The other two follow from the line-neutral diff and I did not read them.
- `git diff --check` is clean for `docs/rest-api.md`.
- The three new path targets in the edits exist. The new anchor `experiments.md#43-cap-alerts-bounds-and-stack-hours` was compared by eye with the heading "### 4.3 Cap, alerts, bounds and stack hours". No automated anchor check was run.

ASSUMPTIONS: none beyond the evidence named above.

RISKS:
1. No test exercises query parameters on the probes or `/metrics`, as far as I checked. That statement is labelled code reading in both documents.
2. Line 389 of `docs/rest-api.md` is now one long line. I chose that to keep the line count stable.
3. No guard block in this round.

MANUAL ACTION REQUIRED: none new. Still open from my first report: confirm the Phase 14 pasted Anthropic key is deleted at the provider.

BLOCKED-ON OWNER: none for this part. Findings 2, 3 (`docs/architecture.md`) and 8, and the `docs/entity-resolution.md` note, are WO-01c.

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer re-review of findings 3, 4, 7 and 9, then P17-WO-09.
