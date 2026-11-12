# Phase 6 gate worksheet (prepared draft for the human)

Prepared by the orchestrator on 2026-11-11. **This is a draft, not a decision.** The decision record is `docs/agent-runs/phase-06/human-gate.md`, which only the human writes; the hooks block agents from writing it. Copy what you want from here into that file, edit it freely, then commit and record the commit hash in `commit.txt`, as in Phase 5.

Evidence summary: `../orchestrator-summary.md`. Current gate: `../verification/p6-wo-09-gate-round4.md`. Final review: `../reviews/round-04-code-reviewer.md` (APPROVE).

## 1. Decision (choose one)

- [ ] **ACCEPT**
- [ ] **ACCEPT WITH CONDITIONS** (list them in section 4)
- [ ] **CHANGES REQUIRED** (list them)
- [ ] **REJECT**

Reviewer: ______  Date: ______

## 2. Confirmations of chat decisions (tick to confirm)

- [ ] Phase 6 was authorized in chat on 2026-11-10 ("i authorized but not create file human-gate-authorize.md"); I confirm that authorization.
- [ ] The test-scope build edge `tests/adversarial -> sparkAnalytics` (chat, 2026-11-11: "i go with yes") is approved. I note the two Hadoop lines on the adversarial test classpath.
- [ ] F1 mutual pairs are dropped and counted as `RESOLUTION_SELF_PAIR` (chat, 2026-11-11: "Drop and count it").

## 3. Gate items (README Phase 6)

| Item | Orchestrator status | Accept? |
|---|---|---|
| Real distributed transformations and graph analytics | MET | [ ] |
| No complete graph collected to the driver | MET | [ ] |
| Coauthor counts and pair weights pass known-graph tests | MET | [ ] |
| Components, communities, paths and k-core on hand-checkable fixtures | MET | [ ] |
| Every bridge measure defined, with limitations | MET | [ ] |
| Time windows explicit in outputs | MET | [ ] |
| Partition and shuffle behaviour documented | MET | [ ] |
| Code review APPROVE | MET (round 4) | [ ] |
| Bounded EMR Spark run | **NOT RUN**, deferred until Phase 11 (your chat decision, 2026-11-11). Note: AWS infrastructure is built in Phase 12 and applied in Phase 14, so a Phase 11 run needs the EMR prerequisites pulled forward | [ ] accept deferral to Phase 11 |

## 4. Decisions and proposed conditions

| # | Item | Proposed handling | Your decision |
|---|---|---|---|
| 1 | Round-1 finding 7: spark-engineer re-created two placeholder-only config files with Write after a keyword block | Accept as normal file creation (content checked: placeholders only) | [ ] accept  [ ] treat as a workaround |
| 2 | Repair-10 and repair-13: documentation-engineer's Bash writes (session-scratchpad files; in-place edits of its own doc) | Accept, and note Known gap 1A | [ ] accept  [ ] other: ____ |
| 3 | Round-1 finding 13: monotone label propagation (always converges; ID-order dependent; disclosed) | Accept as the Phase 6 community method | [ ] accept  [ ] require another method |
| 4 | F4: a fully empty input completes with empty outputs | Accept | [ ] accept  [ ] require refusal |
| 5 | Round-4 NIT 1: one-direction summary bullet (`docs/graph-analytics.md:1015-1023`) | Accept as a condition; fix in the next doc pass | [ ] |
| 6 | Round-4 NIT 2: stale lineage pointer (`docs/graph-analytics.md:591-595`) | Accept as a condition; fix in the next doc pass | [ ] |
| 7 | Round-4 NIT 3: the rejected-mapping sentence overstates the collision case (`RunOutputs.scala:1029`; 0 cases on the sample) | Accept as a condition; fix before any run on data with collisions | [ ] |
| 8 | EMR runtime: EMR 7.12 Spark is Scala 2.12, this jar targets Scala 2.13 | Decide before any cluster run (options include installing a Scala 2.13 Spark build on the cluster, or another runtime) | [ ] defer  [ ] decide now: ____ |
| 9 | `deploy-engineer` guard allowlist does not cover the bounded-run scripts; `run-bounded-pipeline.sh:408` bash 3.2 defect | Track for Phase 12/14 (constitutional change via factory-engineer; infra work order) | [ ] |
| 10 | Code and rule versions stay `/1` through the repairs | Accept: `/1` means the committed tree | [ ] |
| 11 | Sample weakness (communities equal components; 0 cross-community edges; thin temporal overlap; distance-2 path via twin DOIs); scale unverified | Accept as recorded limits | [ ] |

## 5. Remaining risks I accept

(free text)

## 6. Commit (after the decision)

- Stage by path. Do not stage `target/`, or the unrelated untracked `datasets/` if present.
- Paths: `modules/core/`, `modules/spark/`, `tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/`, `build.sbt`, `project/src/test/scala/VersionLedgerSpec.scala`, `scripts/run-bounded-spark.sh`, `scripts/emr/test-run-bounded-spark.sh`, `scripts/emr/README.md`, `docs/graph-analytics.md`, `docs/entity-resolution.md`, `docs/agent-runs/phase-06/`.
- Record the hash in `docs/agent-runs/phase-06/commit.txt` (human-written).
- Consider moving the repository out of iCloud-synced `~/Documents` before committing.
