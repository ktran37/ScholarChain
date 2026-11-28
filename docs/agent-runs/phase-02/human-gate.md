# Phase 02 human gate

Reviewer: Kim Ngan Tran
Date: 3 November 2026

## Reviewed

**Build**
- `build.sbt`, `project/plugins.sbt`, `project/build.properties`, `project/Versions.scala`
- `project/ImageReference.scala` (new), `project/src/test/scala/VersionLedgerSpec.scala` (76 tests)
- `.scalafmt.conf`, `.gitignore`, `docker/services/Dockerfile`
- Module source roots under `modules/` (placeholders only, no application logic)

**Constitutional** (`CLAUDE.md`, `docs/agents.md`, `.claude/**`, `README.md` matrix rows)
- Ratified earlier in `ratification.md` (commits e745c6b through 315f423).
- Proposed in this phase: amendment A (ledger ownership options) and known gaps F1, F2, F2b, F9 in `docs/agents.md`; the corrected marker comment in `.claude/hooks/verify-tests-ran.sh`.

**Evidence**
- `docs/agent-runs/phase-02/prompt.md`, `verification.md`, `review.md`, `ratification.md`
- `docs/agent-runs/phase-02/evidence/`: final `sbt check` log (76 of 76, EXIT=0), four format-check logs, line-length scan

## Gate items (README Phase 2)

- No application logic present: yes (module roots hold only `.gitkeep`).
- `sbt Test/compile` succeeds: yes (`verification.md` section 1).
- `sbt check` has a stable definition and passes: yes (`evidence/sbt-check-final-tree.log`, EXIT=0).
- No module cycles: yes (graph matches `CLAUDE.md`; pinned by `VersionLedgerSpec`).
- Dependency versions in one ledger: yes (`project/Versions.scala`).
- Code review returns APPROVE: yes (`review.md`, final verdict, no conditions).

## Decision

ACCEPTED 

## Manual changes

None 

## Known gaps accepted

- String-matching evasions in `VersionLedgerSpec` checks: gate-key writer matching, dependency-declaration forms (for example s-interpolated artifacts), and comment stripping that is not string-aware.
- Runtime `JAVA_OPTS` override via `docker run -e` (outside the image).
- No failing-step run of the gate is recorded. That `markTestRun` is skipped after a failing step is shown by design and tests, not by a recorded run.
- `scalafmtCheckAll` does not check `project/**` sources; meta-build formatting relies on `scalafmtSbtCheck` staying in the gate.

## Remaining risks

- Hadoop test classpath has a second SLF4J binding (`slf4j-reload4j` 1.7.36 next to `log4j-slf4j2-impl` 2.25.5); Spark classpath mixes `log4j-1.2-api` 2.20.0 with log4j 2.25.5. Routed to `dependency-updater` in a later phase (recommended).
- Services image has no Main-Class and cannot start yet (review finding 9). Routed to `service-engineer` in a later phase.
- Base-image digest not verified against the registry (review finding 10).
- Module test trees are empty; the 76 tests cover only the meta-build.
- Module `.gitkeep` placeholders were created by `build-engineer` in module owners' paths (review finding 8). Accepted as-is; each module owner takes over its placeholder when it first adds sources (recommended).

## Open decisions

- `project/Versions.scala` ownership (amendment A): option 3 (recommended). `dependency-updater` keeps `project/Versions.scala`; `build-engineer` owns a new coordinates file. Not implemented yet; `factory-engineer` drafts the guard and matrix change for a later ratification.
- Empty top-level directories from the work order: deferred (recommended). Each owner creates its directory when its phase starts. Recorded here as a deviation from the Phase 2 work order.
- `ratification.md` date edit ("3 Nove" to "3 November"): keep (recommended; it is a typo fix).

## Checklist (tick only what you verified yourself)

- [x] `evidence/sbt-check-final-tree.log` read: 76 of 76, EXIT=0.
- [x] `review.md` final verdict read: APPROVE.
- [x] Constitutional diff reviewed (`git diff -- CLAUDE.md docs/agents.md .claude/`).
- [x] No secrets or cloud endpoints in build files.
- [x] `.claude/hooks/validate-agent-files.sh --all` passes.

## Ratification statement
"I ratify the Phase 2 build skeleton as committed in the commit recorded in commit.txt. I ratify known gaps F1, F2, F2b and F9 in docs/agents.md as accepted residual risk, and the corrected comment in .claude/hooks/verify-tests-ran.sh. For amendment A I choose option 3; it takes effect only after factory-engineer drafts it and I ratify that change."

## Restart

Constitutional changes take effect only in a fresh Claude Code session. Restart after committing.

## Commit

Recorded in `commit.txt` after the commit exists.

Accepted commit: `7e4fd009377be865f21d7e5e775035acc2eac564` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
