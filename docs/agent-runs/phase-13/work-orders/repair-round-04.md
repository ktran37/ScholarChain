# P13-REPAIR-04 (infra-engineer) and P13-DOCS-03 (documentation-engineer)

Routed by the orchestrator on 2026-11-17 from code-reviewer round 3 (`../reviews/round-03-p13-wo-05-code-reviewer.md`, APPROVE on condition C1; new finding P13-R3-01 MINOR). The human chose in chat (2026-11-17, question card): "Fix now (Recommended)" (D15). P13-WO-04c ended green (`CHECK_EXIT=0`, ALL GATES PASSED) but is superseded by this repair; the new run of record is **P13-WO-04d**, archived at `docs/agent-runs/phase-13/verification/p13-wo-04d/` (created by the orchestrator after the run). The rules of `assignments.md` and the lessons in `repair-round-01.md` and `repair-round-02.md` apply unchanged.

## P13-REPAIR-04 (infra-engineer; `scripts/**` only)

1. **P13-R3-01.** In `scripts/archive-evidence.sh` `holds_tf_json_text` (around :174-177), match the keys as JSON keys followed by a colon (for example ERE `"prior_state"[[:space:]]*:`, and `"format_version"[[:space:]]*:` together with `"resource_changes"[[:space:]]*:`), and reword the ok and fail messages in `scripts/test/test-archive-evidence.sh` (around :176-181) so they do not quote the keys with a colon. Add a fixture: a log that names the keys in prose (quoted, no colon) must be gathered; keep the existing show-json-in-log cases excluded. Add a mutant that drops the colon requirement and show it killed. Update `scripts/README.md:189` ("as JSON keys, followed by `:`").
2. **Run of record name.** In `scripts/README.md`, every reference to P13-WO-04c / `verification/p13-wo-04c/` as the run of record becomes P13-WO-04d / `verification/p13-wo-04d/`.
3. Run and paste: `bash scripts/test/run-all.sh target/p13-repair-04/run-all`; `bash scripts/test/mutants.sh --log-dir target/p13-repair-04/mutants/g4 test-archive-evidence.sh test-smoke-test.sh` (the group that holds the archive mutants), plus any other group whose test file you changed; `bash scripts/check.sh --skip sbt-check --skip smoke-local` (exit 3, every other step PASSED). Foreground only; one plain command per Bash call.

## P13-DOCS-03 (documentation-engineer; README.md:842-878 only)

In the Phase 13 subsection, every reference to P13-WO-04c / `verification/p13-wo-04c/` as the run of record becomes P13-WO-04d / `verification/p13-wo-04d/`. No other change. Do not run sbt or check.sh.
