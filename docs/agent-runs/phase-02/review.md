# Phase 02 code review

Reviewer: `code-reviewer` (read-only; no files written by the reviewer). Assembled into this file by the orchestrator from the reviewer's final report. The verdict and findings are the reviewer's; the orchestrator has not verified them beyond reading them.

Scope: commit e745c6b and follow-ups be9a2de, a97d4d8, 38e2773, 16a65b3, fde02ad, 0bc9767, 315f423, plus uncommitted `docs/agents.md` and `docs/agent-runs/phase-02/ratification.md`.

## Verdict: CHANGES REQUIRED

No build-breaking defect was found in the module graph, version pins, or Dockerfile shape. The blockers are an ownership deadlock on the version ledger, unratified constitutional text in the working tree, a guard gap that makes the marker-forgery claim false, and test gaps against the work order.

The reviewer did not run sbt, docker, or any network call. Findings 5-7 and 10 are from reading only.

## Findings (ranked)

1. **HIGH — ownership deadlock for new dependencies and plugins.** `project/Versions.scala` is the only place a version can be added. The guard (`guard-dangerous.sh:238`) fences `build-engineer` out of it, and `dependency-updater` may edit it only for values, not new entries. `build-engineer` created it in e745c6b, which its owned-artifact list excludes. No agent can add a new entry. Route: human decision, then factory-engineer matrix amendment.
2. **HIGH — unratified constitutional text in the working tree.** `docs/agents.md:107-109` (uncommitted) adds known-gap bullets F1, F2, F9 described as "accepted residual under human Option A". `ratification.md` item 13 does not record them. Route: factory-engineer drafts; human ratifies with a commit hash or reverts.
3. **MEDIUM — marker-forgery claim is false for interpreter writes.** The Bash marker rule (`guard-dangerous.sh:151`) does not match python, perl, node, or awk writes to `.claude/.last-test-run`. `verify-tests-ran.sh:12` says the marker is not forgeable through tool calls; that is untrue for these forms. Route: factory-engineer.
4. **MEDIUM — `VersionLedgerSpec` does not assert work-order requirements 3 and 4.** No assertion for Provided, Test, or Runtime scope, or for a single JSON library or single test framework. Route: build-engineer.
5. **MEDIUM — edge checker is blind outside module chunks.** An appended `dependsOn` after the root block would pass the graph test. Route: build-engineer.
6. **MEDIUM — Dockerfile tests are not exclusive.** An appended `USER root` passes; `MaxRAMPercentage` can be overridden later. Route: build-engineer.
7. **MEDIUM — "markTestRun only after tests pass" has no failure-path evidence.** The design relies on sbt dropping queued commands after a failure; no failing-step run shows the marker is untouched. Route: orchestrator or build-engineer to supply evidence.
8. **MEDIUM — module-owned `.gitkeep` files written outside build-engineer territory.** Sixteen `modules/*/src/{main,test}/scala/.gitkeep` files were added by e745c6b. Route: module owners, or human ratification.
9. **LOW — the services image cannot start.** `docker/services/Dockerfile:4-5` acknowledges there is no Main-Class, so `java -jar` fails. Route: service-engineer.
10. **LOW — base-image pin unverified.** No manifest output shows the Temurin tag and digest match. BLOCKED-ON EVIDENCE.
11. **LOW — human record edited in the working tree.** `ratification.md:5` changes "3 Nove 2026" to "3 November 2026" (uncommitted). Human confirms or reverts.
12. **LOW — stale comment.** `build.sbt:205-207` describes inline execution that the code no longer does; line 205 calls `markTestRun` a "task" when it is a command.
13. **LOW — format gate misses meta-build sources.** `scalafmtCheckAll` does not cover `project/*.scala`.
14. **LOW — version-literal coverage is partial.** Only `build.sbt` is scanned for floating versions.
15. **LOW — compatibility unverified.** Possible SLF4J binding conflict in the Hadoop test classpath and a log4j-core version question in sparkAnalytics. Needs `dependencyTree` output as evidence.
16. **LOW — image tag regex rejects a registry host with a port.** `build.sbt:30`.
17. **LOW — empty required top-level directories not created** (work order line 43). May be deliberate, since git does not track empty directories. Human decision.
18. **INFO — process.** e745c6b bundles the build skeleton with constitutional edits; authorship of the `.claude/**` changes cannot be verified from the repository.

## Checks that pass

- Module graph matches CLAUDE.md exactly, no cycles; `storageApi` is the only storage-interface module; `rag` does not depend on `storage`.
- No floating or latest versions in `build.sbt`, `plugins.sbt`, `build.properties`, `.scalafmt.conf`, or the Dockerfile; mirror literals match the ledger.
- No secrets or endpoints in build files. The only environment input is `SCHOLARCHAIN_IMAGE_TAG`, documented in `build.sbt:13-17`.
- Dockerfile: pinned Temurin tag and digest; numeric non-root user `10001:10001`; percentage heap.
- MUnit only; uPickle only; Log4j Runtime; munit Test.
- Build files lie within `build-engineer` territory.
- `VersionLedgerSpec`: 33 test declarations, matching the orchestrator's 33/33 run.
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).

## Control-plane observation (for factory-engineer)

The code-reviewer's read-only Bash was blocked three times by `guard-dangerous.sh`: once for a pipe to a non-allowlisted filter, and twice for compound or escaped commands. The reviewer did not rephrase them. The guard is text-based and does not distinguish quoted pipes, so a grep alternation containing `|` is blocked. Recorded for factory-engineer.

## Next gate

`sbt check` after findings 4-6 and 12-14 are fixed by build-engineer; then factory-engineer constitutional amendments (findings 1-3) through human ratification; then code-reviewer re-review.

## Re-review history (after the first review above)

- **Re-review 1:** REJECT. Findings on Dockerfile checks, scope duplicates, dependency-pattern coverage, and format gate.
- **Re-review 2:** APPROVE WITH CONDITIONS. Items 1–3 closed by reading; item 4 (format coverage) open for evidence.
- **Final re-review (after the bounded round accepted by the human):** APPROVE WITH CONDITIONS, with no tool-verified format evidence in the record.

### Open conditions from the final re-review

1. **Dockerfile parser directives (medium).** `# syntax=` or `# escape=` lines are skipped by the COPY/ADD filter, so a remote frontend could add COPY or ADD. Latent: the shipped Dockerfile has none. Fix: reject leading directives, with a negative test.
2. **ARG and `$` expansion in ENV (medium).** `ARG HEAP=-Xmx2g` followed by `ENV JAVA_OPTS="$HEAP ..."` passes the heap check. Fix: reject ARG lines or `$` in ENV values, with a test.
3. **ONBUILD prefix (low-medium).** Lines starting with `ONBUILD` escape the COPY/ADD and USER filters. Effect is on child images. Fix: reject ONBUILD, with a test.
4. **Format evidence (medium).** Per-step scalafmt output naming files for both `scalafmtSbtCheck` and `scalafmtCheckAll` is not in the record. The `build.sbt` glob `project/*.scala` does not match the nested spec path. Fix: attach the output and correct the wording.
5. **RUN scope (low).** A `RUN` line can write the jar path; the COPY/ADD comment overstates the check. Fix: narrow the comment or add a RUN check.
6. **Comment hygiene (low).** `build.sbt` cites "finding 7", a review ID that will go stale.

Accepted residual gaps are unchanged from the human's decision: the string-matching evasions (gate-key writers, dependency-declaration forms, string-aware stripping) and the runtime `JAVA_OPTS` override.

## Final verdict: APPROVE

After further rounds (Dockerfile directives, BOM, `ARG`/`$`, `ONBUILD`, isolating tests, comment corrections, and file-based evidence), `code-reviewer` returned **APPROVE** with no conditions. It judged six acceptance criteria against files in the tree, all MET:

1. `evidence/sbt-check-final-tree.log`: full gate run, 76 of 76, passing gate recorded, `EXIT=0`.
2. Four `evidence/format-*-misformat.log` files: command, misformat, output, `EXIT`, sha256 before and after, `RESTORED_IDENTICAL=yes`. `scalafmtCheckAll` exits 0 and does not report the file; `scalafmtSbtCheck` exits 1 and reports it.
3. The `build.sbt` format comment (lines 181-193) matches those logs in gate order and claims nothing more.
4. `evidence/line-length-scan.log`: no line over 100 columns.
5. `VersionLedgerSpec.scala` lines 421-424: accurate wording, no unrecorded run claimed.
6. `docker/services/Dockerfile` satisfies every `dockerProblems` rule, by reading.

Notes from the reviewer (not conditions): stale text in `verification.md` (since corrected by the orchestrator); the line-scan log's result line is a template statement; `scalafmtCheckAll` appears to check zero files while module source roots hold only `.gitkeep`; `build.sbt` lines 183-185 could read "captured in X, copied to Y"; the untracked `evidence/` folder must be committed with the phase.

Limits the reviewer stated: it could not run sbt or hash files, so it relied on the captured logs and on the orchestrator's sha256 confirmation in `verification.md` section 4.
