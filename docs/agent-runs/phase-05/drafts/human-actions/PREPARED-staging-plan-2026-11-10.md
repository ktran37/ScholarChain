# Phase 5 staging plan — PREPARED DRAFT

**Status: used.** The gate owner signed the gate and instructed the orchestrator to commit; groups A, B and C were staged by path as below and committed as `37bf476` on `main` on 2026-11-10, with group D left out. The rest of this file is kept as the plan that was followed.

Written for: the human approver. Prepared by the orchestrator on 2026-11-10 from `git status` (74 changed paths, confirmed by the records re-check).

Revised after the records re-check (`reviews/review-recheck-2026-11-10-code-reviewer.md`, N6 and item 7). The first version split the paths into "covered by review" and "not covered", which was misleading in both directions: part of the first group was changed after the final review, and earlier review rounds did cover parts of the second. This version states coverage per item instead.

## What is in the tree

| Group | Paths | Purpose | Review coverage on record |
|---|---|---|---|
| A | `modules/entity-resolution/` | The entity-resolution subsystem, its tests, review queues and fixtures | Rounds 1–17 (`reviews/`); the final review read the matching-side imports, intake, the round-17 fixes and `ReviewPairsNegativesSpec`. **Not reviewed:** the queue-adoption changes (10 test specs and their pins, the README, the replaced queue files, `review-queue-rule1/`), made after the final review; `sbt check` evidence only (round 59) |
| A | `modules/core/.../ExactIdentifiers.scala`, `ResolutionModel.scala`, `ResolutionContractsSpec.scala` | The resolution contracts | `sbt check`; earlier review coverage not established in this session |
| A | `modules/hadoop/.../Phase4JsonlExport.scala` and its spec | `works.jsonl` export | `hadoop-engineer` report with fail-before evidence; the final review read the report and the spec header, **not** the export source |
| A | `tests/adversarial/src/test/scala/org/scholarchain/adversarial/` | Adversarial tests for entity resolution | The final review verified the N4 sites in `ErpReviewToolsSpec`; it did not locate the three N4b sites |
| A | `docs/entity-resolution.md`, `docs/agent-runs/phase-05/` | Documentation and evidence | Records re-check (records only) |
| B | `build.sbt`, `project/src/test/scala/VersionLedgerSpec.scala` | Wires the new module into the build | The final review read `build.sbt` lines 120–179 and confirmed `entityResolution` depends only on `core`. CLAUDE.md says a module-graph change needs human review: that is you, at this gate |
| C | `modules/core/` other changes (`IdFormat`, `SchemaVersions`, `StableIds`, `Validator`, `Violation`, `config/ConfigModel`, `ConfigSchema`, `ConfigValidator`, and the specs `ConfigFixtures`, `HoconDocumentParserSpec`, `EvidenceLimitSpec`, `EvidenceLimitConfigSpec`) | The evidence-limit contract (F11), the `rd-v1`/`cl-v1` ID grammar and the resolution schema versions (`domain-engineer`). **Not** the H1 DOI fix: H1 was resolved in Phase 4, and no DOI code changed (corrected after the group C review) | `sbt check`; coverage in rounds 1–17 not established in this session |
| C | `modules/hadoop/` other changes (`BlockingLogic`, `Counters`, `PipelineDriver`, `SecureXml`, `CjkNameKeys`, specs, README) | Likely the H2 CJK blocking follow-up (`hadoop-engineer`) | Round 1 (F7, F8: CJK blocking, the duplicate `CjkNameKeys`, the `hadoop-blocking/1` bump) and round 2 (F8: the golden-vector parity check, `CjkGoldenParitySpec`); `sbt check` |
| C | `tests/adversarial/run-adversarial.sh`, `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/*` | Hadoop adversarial suite changes | Round 1 F5 (the adversarial suite); `sbt check` |
| C | `README.md` | `documentation-engineer` | Not checked in this session |
| C | `datasets/` | The approved Crossref expansion and its scripts | Approved in `human-gate-data-expansion.md`; contributed nothing to the evaluation |
| D | `docs/agent-runs/phase-00/human-gate.md`, `docs/agent-runs/phase-03/human-gate.md`, `docs/agent-runs/phase-03/gate-assessment-evidence/`, `docs/agent-runs/phase-03/verification/**/raw*` | Earlier phases' human records and captures | Not Phase 5 |

`EvidenceLimitSpec` and `EvidenceLimitConfigSpec` are in group C with the config contract code they test, not in group A.

## Recommendation

**Stage A, B and C together, and do not stage D.** `sbt check` has only ever passed with all of A, B and C present, and the entity-resolution code depends on the core contract changes in C, so committing A without C is untested and may not build. Record C, and the unreviewed adoption changes in A, as accepted exceptions in the gate (sections 5 and 8). If you want any of it code-reviewed first, that is one more `code-reviewer` run before you commit.

## Commands

Group A:

```bash
git add modules/entity-resolution/ tests/adversarial/src/test/scala/org/scholarchain/adversarial/ docs/entity-resolution.md docs/agent-runs/phase-05/
```

```bash
git add modules/core/src/main/scala/org/scholarchain/core/ExactIdentifiers.scala modules/core/src/main/scala/org/scholarchain/core/ResolutionModel.scala modules/core/src/test/scala/org/scholarchain/core/ResolutionContractsSpec.scala modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala
```

Group B:

```bash
git add build.sbt project/src/test/scala/VersionLedgerSpec.scala
```

Group C:

```bash
git add modules/core/ modules/hadoop/ tests/adversarial/ README.md datasets/
```

`docs/agent-runs/phase-05/` includes your signed `human-gate*` records. It does not contain `commit.txt` yet; you create that after the commit.

## Check before committing

What is staged:

```bash
git diff --cached --stat
```

Tracked files changed but not staged (should be only the two group D `human-gate.md` files):

```bash
git diff --name-only
```

Untracked paths not staged (should be only the group D phase-03 captures):

```bash
git ls-files --others --exclude-standard
```

## After the commit

```bash
git rev-parse HEAD
```

Write that hash into a new file `docs/agent-runs/phase-05/commit.txt` yourself. No agent writes it.
