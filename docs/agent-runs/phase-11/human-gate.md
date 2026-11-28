# Phase 11 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-16

## Decision
- [x] ACCEPT WITH CONDITIONS. Local only: every test runs against in-memory fakes of the storageApi ports; no live AWS test, nothing deployed.
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- Adversarial tests (`tests/adversarial/**`, test-engineer): 15 p11 specs covering the 21 README categories; P9 spec updates.
- Full read-only review (code-reviewer): four rounds in the README 12-point order plus one docs round (`reviews/`).
- Repairs by owners: build-engineer (`build.sbt` adversarial -> services test-scope edge, `VersionLedgerSpec`); domain-engineer (`modules/core/**`); hadoop-engineer (`modules/hadoop/**`); entity-resolution-engineer (`modules/entity-resolution/**`); spark-engineer (`modules/spark/**`); storage-engineer (`modules/storage-api/**`, `modules/storage/**`, storage-loader/9); rag-engineer (`modules/rag/**`, `prompts/**`); service-engineer (`modules/services/**`); infra-engineer (`scripts/**`); documentation-engineer (`docs/*.md`).
- No live AWS call beyond one `aws sts get-caller-identity` under `scholarchain-readonly`; no Terraform, no new library, no change to `README.md`, `CLAUDE.md`, `docs/agents.md`, `.claude/**` or `.mcp.json`.

## Gate evidence
- Full `sbt check` of record: P11-WO-07, `verification/p11-wo-07/sbt-check.plain.log` (sha256 `27b962c6…dc0`), `SBT_CHECK_EXIT=0`, 4,105 tests, 0 failed, 1 skipped (pre-existing), "Recorded passing gate". The code tree equals the tested tree (`code-diff-sha256.txt` = `code-diff-sha256-after.txt` = `776001d6…b6f1`).
- Code review round 4 (`reviews/round-04-p11-wo-03-code-reviewer.md`): APPROVE, no CRITICAL or MAJOR. Rounds 1-3 and docs round 1 in `reviews/`.
- Docs: rest-api.md section 20 `REPLAY-MATCH` (359 lines) after the run; storage.md section 15 Phase 11 block matches (50 lines); runtime-agents.md section 20 is the Phase 9 replay (not re-pointed, disclosed).
- Agent control plane: `validate-agent-files.sh --all` VALIDATION PASSED on the final tree; no control-plane change.

## README gate items
| Gate item | My finding |
|---|---|
| No critical or major verified finding remains | [x] met |
| Every production behavior has a relevant test | [x] met with conditions (the untested items under "Conditions I accept", item 9) |
| All tests pass under their declared profiles | [x] met (P11-WO-07; local profile only) |
| No reviewer wrote production code | [x] met |
| Repair records identify owners and rerun evidence | [x] met with one condition (the P11-REPAIR-21 report is an orchestrator summary); R3-05 closed by P11-REPAIR-25 (20 of 20 load runs on the final bytes); D1-10 closed by its correction note |
| Run all tests that do not require live AWS | [x] met (P11-WO-07) |
| Bounded AWS integration tests only under the approved profile | [x] met as a limit: none exists or ran; only `scholarchain-readonly` used, once, read-only |
| Code review | [x] Round 4 is APPROVE. I accept the items below and treat code review as passed for Phase 11. |

## Confirmations
- [x] Phase 11 authorized in chat on 2026-11-15 ("start phase 11 follow work order in README"); I confirm it, and my AWS profile record `human-gate-aws-profile.md`.
- [x] My decisions in `run-status.md` are as I meant them: "Yes, add services edge"; "Stay ready (Recommended)"; "Flag it (Recommended)"; "Carry it through (Recommended)"; "Abstain (Recommended)"; "Fix MINOR + cheap NITs (Recommended)"; "pause here, continue later".
- [x] Orchestrator routing choices I accept: the round 2 rule applied to rounds 3 and 4; P11-R4-01 not routed in Phase 11 (a record-schema change); code-reviewer round 3 and documentation passes run in parallel with `sbt check` runs (read-only or docs-only).

## Conditions I accept
1. [x] P11-R4-01 (P11-REPAIR-22 RISKS 2) accepted as residual for Phase 11: a directly accepted Neptune load can be recorded as another attempt's late load once no ledger step holds it (wrong attribution, one extra poll, the older attempt closed early; no load of other content adopted). storage-engineer evaluates the `SubmitAttemptRecord` schema change or the load-report alternative before live Neptune (Phase 12).
2. [x] P11-REPAIR-21 behaviour confirmed: an answer computed before the deadline whose job write has not landed at the deadline ends TIMED_OUT; a TIMED_OUT or shutdown NOT_READY decision is final, except that a write already sent to the store can land first.
3. [x] P11-REPAIR-20 ASSUMPTIONS 2 accepted: a FAILED late Neptune load is reported and polled and does not block COMPLETED.
4. [x] Storage windows (a)-(c) accepted as residual: a load registered after the final listing is in no report; a load registered between a listing and the next submit causes a duplicate submit; the rules assume Neptune lists loads most recent first. Phase 12 measures registration delay and checks listing order on live Neptune.
5. [x] P11-R2-06: `researcher-profile/1` stays at version 1 (the flagged-merge clause is optional; non-flagged text byte-identical).
6. [x] Phase 5 U2 stays open and is carried forward (the er-resolve/10 flag does not cover a cluster joined across a guarded UNRESOLVED pair); WK-D2 is not made a WORK cannot-link in Phase 11.
7. [x] service-engineer P11-REPAIR-03 ASSUMPTIONS 1 and 3 accepted: the model breaker is optional for readiness (DEGRADED, 200); a model failure under an Idempotency-Key follows the Phase 10 failed-job replay rule.
8. [x] Record only: the P11-REPAIR-21 report is an orchestrator summary (the agent's full report was not kept); R3-05 and D1-10 closed after review round 4 (P11-REPAIR-25: `verification/p11-repair-25/`, RESULT pass=20 fail=0 of 20 on the code tree `776001d6…b6f1`; `agent-reports/p11-repair-14-service-engineer-report-correction-D1-10.md`); P11-R4-02 (reviewer correction: R21-1 to R21-3 assert the replay); runtime-agents.md section 20 does not replay the current tree.
9. [x] Untested, accepted: P11-R4-01; storage window (a); the services `decisions` map being empty after jobs end; Neptune listing order (live AWS); EMR bounds offline only; the round 2 list (LLM_ADJUDICATED flag outcome path, Phase 5 U2 shape, crash between Neptune accept and ledger).

## Follow-ups (owner)
- P11-R4-01 fix or design note before live Neptune (storage-engineer).
- Phase 12 live checks: Neptune listing order and late-registration delay (storage-engineer, experiment-engineer); EMR step timeout and idle termination on a real cluster (infra-engineer).
- Phase 5 U2 and WK-D2, if reopened (entity-resolution-engineer).
- Phase 10 follow-ups still open (physical table names, durable evidence index, Secrets Manager client, probe port, heap measurement).

## Process notes accepted
- [x] Known gap 1A Bash writes in P11-REPAIR-20, -21, -23, -24 and a spark README edit, all self-reported and inside the writer's territory or outside the repository.
- [x] Guard blocks recorded verbatim and not worked around; the test marker was written only by the `sbt check` hook.
- [x] P11-WO-05b failed on services R4-1; P11-REPAIR-21 diagnosed a production race and fixed it (under 12x load the pre-fix code failed 9 of 20 runs, the fixed code passed 20 of 20, and 20 of 20 again on the final bytes in P11-REPAIR-25); P11-WO-05c failed at the format step on unfinished repair files and is superseded.
- [x] Leftover watcher processes from Phase 9 and P11-REPAIR-07 are harmless and were not touched.

## Manual changes made
- None. (Edit if you changed anything by hand.)

## Remaining risks
- Everything runs against in-memory fakes; no live AWS, container or load test evidence exists.
- The items under "Conditions I accept".

## Commit
- One commit, staged by path (`drafts/commit-plan.md`), then I record the hash in `commit.txt`.

Accepted commit: `46955da10f29320cdd74ed4f4c5ac8a915888988` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
