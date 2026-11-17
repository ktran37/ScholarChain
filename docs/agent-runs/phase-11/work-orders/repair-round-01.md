# P11-WO-04 repair round 1: findings grouped by owner

Source: `../reviews/round-01-p11-wo-03-code-reviewer.md` (REQUEST_CHANGES; 1 MAJOR, 13 MINOR, 3 NIT) and the test-engineer DEFECT tests (`../agent-reports/p11-wo-02-test-engineer-report.md`). Each owner receives only its findings plus necessary context (README repair loop step 2).

| Order | Work order | Owner | Findings | Gate |
|---|---|---|---|---|
| 1 | P11-REPAIR-01 | rag-engineer | P11-R1-01 (MAJOR), -02, -03, -04, -11, -17 | rag and services module tests, scalafmt, the P11 DEFECT tests 20e, 20f, 12c, 21l pass |
| 1 (parallel, no sbt) | P11-REPAIR-02 | infra-engineer | P11-R1-16 | `bash -n`, shellcheck if installed, script tests if any; no AWS call, no `--execute` |
| 2 | P11-REPAIR-03 | service-engineer | P11-R1-08, -10 (and -09 per the human decision) | services module tests, scalafmt |
| 3 | P11-REPAIR-04 | domain-engineer | P11-R1-05; plus, per the human decision on P11-R1-12, an uncertainty field on `CanonicalLink` (`modules/core/.../ResolutionModel.scala:402`), which has no field for it today | core module tests and dependants, scalafmt, DEFECT test 21p |
| 4 | P11-REPAIR-05 | hadoop-engineer | P11-R1-06 | hadoop module tests, scalafmt, DEFECT test 21n |
| 5 | P11-REPAIR-06 | storage-engineer | P11-R1-07 | storage module tests, scalafmt, observation 15c |
| 6 | P11-REPAIR-07 | entity-resolution-engineer | P11-R1-12 (per the human decision) | entity-resolution module tests, scalafmt |
| 7 | P11-REPAIR-08 | test-engineer | P11-R1-13, -14, -15; invert 21j after -10; adversarial tests for -08 and -11; rerun all P11 specs and the full `sbt check` | full `sbt check` |
| 8 | P11-WO-03 round 2 | code-reviewer | re-read the complete diff | APPROVE or REQUEST_CHANGES |

Sequencing: only one agent runs sbt at a time, so the Scala owners run one after another; infra-engineer does not run sbt and runs alongside. rag-engineer goes first because it holds the only MAJOR and because service-engineer's model-failure handling (P11-R1-08) builds on rag's error codes.

Per-owner gate: while other owners' DEFECT tests still fail, a full `sbt check` cannot pass, so each owner runs its module's tests, its dependants' tests where its change can reach them (rag -> services), scalafmt, and the adversarial specs for its findings. The full `sbt check` is run by test-engineer in P11-REPAIR-08 and again by the orchestrator in P11-WO-05.

Human decisions requested (2026-11-16): P11-R1-09 (readiness when only the semantic breaker is open) and P11-R1-12 (transitive merge across a score-rejected pair). Recorded in `../run-status.md` when answered.
