# Phase 4 orchestrator summary (raw ingestion and Hadoop MapReduce)

Written by the orchestrator (Claude Code main session), 2026-11-05; REFRESHED after the Codex session's edits and the final review (the earlier version described a tree without the local job runner, F8 or the adversarial wiring and is superseded). Not a human gate record. Nothing is staged or committed; nothing was run on AWS. See [INDEX.md](INDEX.md). Labels: **ORCH-RAN** = the orchestrator ran it and saved raw output; **AGENT-RAN** = an agent's account; **CODE-READING** = reviewer or agent conclusion without execution.

## 0a. Closure pass (2026-11-05, later session) - read this first

**Passing implementation checks (ORCH-RAN):** `sbt check` exit 0 on the final tree: core 600 (597 + 3 new `AuthorPositionSpec` tests), adversarial 205, hadoop 216, build 83, no ignored or skipped tests ([verification/final2-orchestrator-sbt-check.txt](verification/final2-orchestrator-sbt-check.txt), sha256 5e6bf2be864421e8bac58e06063fb5adf995ef5e15806e11d1217ce2d2a61cf3). The dataset validator (29) and EMR timeout test were not rerun: their files are unchanged since the earlier ORCH-RAN logs.

**Closure edits (owner, by Write/Edit):** `LocalJobRunnerSpec` tests 1 and 3 now assert exact sample counters, non-empty streams and row counts (hadoop-engineer); `DefectsSpec` BOM test retitled and strict (test-engineer); `AuthorPosition.fromOrdinal/toOrdinal` helper, spec and scaladoc cross-references in core (domain-engineer); `modules/hadoop/README.md` pair-position convention (one-based position = zero-based ordinal + 1) and the v1 to v2 break note (hadoop-engineer). The orchestrator ran `sbt scalafmtAll` once (formatting of one core file).

**Reviewer:** [reviews/review-closure.md](reviews/review-closure.md): code APPROVE WITH CONDITIONS; gate **REJECT** (approval record absent).

**UNRESOLVED (Phase 4 is NOT accepted):**
1. **Dependency approval record absent** (`human-gate-library-hadoop-hadoop-mapreduce-client-common.md`; confirmed by `ls` by me and the reviewer). The draft carries no authority and was not copied. Recorded process deviation: the coordinate was added to `build.sbt` and `project/Dependencies.scala` (uncommitted, mtime 23:07 on 2026-11-05) before any record. Decisions the record must settle (the first two were checked in section 0b and are superseded there; they remain open only as the uncertainties listed in the draft): (a) licence (checked: Apache-2.0 via the `hadoop-main` 3.4.1 POM; transitive licences and PGP not audited); (b) transitive dependencies and their vulnerabilities (OSV queried for 16 of 153 jars, see 0b); (c) `Provided` scope vs `Test` (Provided is on compile and test classpaths, excluded from assembly; `Test` would not serve a local `runMain`); (d) EMR 7.5.0 ships Hadoop 3.4.0 vs the 3.4.1 build. Alternative: revert (C2), which fails `LocalJobRunnerSpec` and returns the "real MapReduce" gate item to NOT MET. After a record exists the reviewer must verify it against `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`, module `modules/hadoop`, scope Provided.
2. **Human review of the `adversarial` module-graph change** (exact change: `adversarial -> core, hadoop` with `compile->compile;test->test` on both, project dir `tests/adversarial`, ninth aggregate member, `Test / javaOptions += -Xmx3g`, `Test / parallelExecution := false`, comment added to the `build.sbt` graph header, gate comments updated) and of the recorded out-of-matrix and Bash edits (Bash source edits by earlier subagents; Codex session edits to build files, core, hadoop, tests, scripts). This pass does not treat anything as approved.

**Recommendations (not done, your call):**
- DOI `trim` / non-breaking space (`Doi.scala`): `String.trim` silently drops leading/trailing control characters, so a DOI with an edge NUL canonicalises while the same character inside is rejected; NBSP, U+2028, U+2029 inside a DOI pass the shape check because `\s` is not Unicode-aware, so visually identical DOIs can yield different work IDs. Not a Phase 4 gate blocker (no real-data evidence of the case); recommend a small domain-engineer work order (reject Z-category characters, trim only ASCII space) BEFORE Phase 5 consumes DOI-based work IDs. Tracked, NOT resolved.
- Spaceless CJK names: no NAME_INITIALS / NAME_TOKEN blocking key, a recall loss for such authors, owned by entity-resolution-engineer. Not a Phase 4 blocker; recommend tracking into Phase 5 with the STRICT adversarial failure kept visible. Tracked, NOT resolved.
- F3 and F4 (DONE in section 0b): raw `ordinal + 1` replaced by `AuthorPosition.fromOrdinal`; `Int.MaxValue` rejection documented. Still LOW and open from the re-review: README wording "never the raw values" is stronger than the scaladoc's "should" (hadoop-engineer); `AuthorPositionSpec` does not assert the violation path; `TeamLogicSpec` uses `.toOption.get` where other specs use `fold(fail ...)`.
- **Pair contract v1 to v2:** breaking (canonical signature gained two required positions; v1 records fail with `UNSUPPORTED_SCHEMA_VERSION`, `Validator.scala:117`, tested in `PairPositionSpec`). Evidence (ORCH-RAN): no tracked pair output, no `authorPosition` use outside core, hadoop, tests and docs, and the other module directories contain only stubs. External consumers: none known; not verifiable from the repo.
- **Phase 5/6 notice:** pair `authorPositionA/B` are ONE-BASED (valid `[1, teamSize]`); `AuthorMention.ordinal` and `AuthorshipRecord.authorOrdinal` are ZERO-BASED; convert with `AuthorPosition.fromOrdinal/toOrdinal`. Documented in core scaladoc and the hadoop README; the Phase 3 `later-phase-notices.md` was not edited.

Staging: section 7 below plus `modules/core/src/main/scala/org/scholarchain/core/AuthorPosition.scala` and `modules/core/src/test/scala/org/scholarchain/core/AuthorPositionSpec.scala` (new in this pass). Still do NOT stage `build.sbt`, `project/Dependencies.scala` or `project/src/test/scala/VersionLedgerSpec.scala` until the record exists, and exclude Phase 3 changes and captures, the test marker file and build outputs. Nothing staged, committed, pushed or run on AWS.

## 0b. Follow-up pass (2026-11-05, after 0a)

- **Raw `+ 1` replaced** by `AuthorPosition.fromOrdinal` in `TeamLogic.scala` (the `Left` is routed to the existing `fail` path, SCHEMA_FAILURE counter plus reject; unreachable for validated mentions, documented in a comment), `LocalJobRunnerSpec`, `PipelineSpec` and `TeamLogicSpec`; a grep finds no `ordinal + 1` left in `modules` or `tests` except the helper itself and doc text. `Int.MaxValue` rejection documented in the `AuthorPosition` scaladoc and already covered by `AuthorPositionSpec`; "MUST" reworded to "should" (a convention, not enforced by core). Routed to hadoop-engineer and domain-engineer. Deviation to record: the domain-engineer made its comment-only edit with a Bash python in-place replacement, not Write/Edit.
- **Checks (ORCH-RAN):** after `sbt scalafmtAll`, `sbt check` exit 0: adversarial 205, hadoop 216, core 600, build 83 ([verification/final3-orchestrator-sbt-check.txt](verification/final3-orchestrator-sbt-check.txt)). This is the current authoritative run. The `code-reviewer` has NOT reviewed these last edits (the closure review predates them); a short re-review is still due.
- **Dependency evidence gathered, draft updated, NOT signed:** [drafts/DRAFT-library-approval-hadoop-mapreduce-client-common.md](drafts/DRAFT-library-approval-hadoop-mapreduce-client-common.md), raw files in [verification/dependency-evidence/](verification/dependency-evidence/). Findings: licence Apache-2.0 (inherited from `hadoop-main` 3.4.1 POM; jar bundles the Apache 2.0 text); POM and JAR sha1 match Maven Central; OSV (16 versions queried of 153 jars) shows 0 findings on the artifact itself, but findings on jackson-databind 2.12.7.1 (up to HIGH), guava 27.1-jre, zookeeper 3.8.4, avro 1.9.2 (one CRITICAL) and jetty-server 9.4.53, all of which `hadoop-common` already pulls in; `Provided` keeps all of it out of the job jar (assembly classpath: 13 jars, none from Hadoop); EMR 7.5.0 supplies Hadoop 3.4.0-amzn-1 against the 3.4.1 build (untested on a cluster) and reaches end of support on 2026-11-21. Open uncertainties are listed in the draft.
- **Tracked, not resolved:** DOI normalization (fix before Phase 5 uses DOI-based work IDs) and spaceless-CJK blocking (Phase 5 recall issue): [handoff-phase5.md](handoff-phase5.md). The approval record is still absent; Phase 4 is NOT accepted.

## 0n. Human decision to commit now (2026-11-06) - NEWEST

In answer to the orchestrator's question, the human chose "Commit now, accepting the delta": they accept the process deviations of the quality pass (summary 0j) and keep `human-gate.md` as signed (it describes the earlier tree; the delta is documented in `drafts/PROPOSED-corrections-human-gate.md`), and asked the orchestrator to stage by path and commit. This is recorded here as a relayed decision; the signed `human-gate.md` itself is unchanged and does not contain it. The orchestrator makes ONE local commit (no push); `ratification.md` and `commit.txt` (both empty, origin unknown) are excluded; the human writes the commit hash into `commit.txt` afterwards. Procedural acceptance items still open for the human: P3 (what `ratification.md` and `commit.txt` are; `ratification.md` is not needed in Phase 4 because no constitutional file changed) and, optionally, P5.

## 0m. TECHNICAL GATE: APPROVE; procedural acceptance OPEN (2026-11-06) - NEWEST

Gate checked against the final tree (final8, plus the dataset validator rerun final9: 29 passed, 0 skipped): [gate-assessment-final8.md](gate-assessment-final8.md) (criterion by criterion, T1 to T14; every remaining condition classified as owner-acceptance paperwork P1 to P5, deferred Phase 5/6 work D1 to D4, or optional advice, each against the requirement it relates to). Independent verdict: [reviews/review-technical-gate.md](reviews/review-technical-gate.md): **Technical gate: APPROVE** (no unmet Phase 4 technical requirement, no acceptance condition). **Procedural acceptance: OPEN**, human-owned: re-sign or accept the delta of the signed `human-gate.md` (it describes the earlier tree), accept or reject this pass's process deviations, decide the empty `ratification.md` / `commit.txt`, stage and commit. Still true and disclosed: EMR cluster behaviour is UNVERIFIED and outside the Phase 4 gate list; the spaceless-name key policy, H3 to H6 and Spark/Scala vs EMR are deferred to Phase 5/6. Wording corrected per the reviewer: the adversarial suite is eight spec classes plus a helper and the Gate lists six categories. Nothing staged or committed; signed files, `ratification.md` and `commit.txt` untouched.

## 0l. FINAL VERDICTS of the follow-up review

[reviews/review-followup.md](reviews/review-followup.md), on the tree of `final8` (hadoop 219, core 605, adversarial 205, build 83): **(A) code quality: APPROVE. (B) Phase 4 gate: APPROVE WITH CONDITIONS, and every remaining condition is a human action** (B1 re-sign or keep the stale-by-now `human-gate.md` and decide the process deviations of this pass; B2 the spaceless-CJK limit, already stated in the signed gate). The reviewer found no remaining tree defect and said a plain APPROVE of the tree is justified separately from the human's open decisions. Non-blocking: literal non-ASCII characters remain in `RepairPassSpec.scala`; the `.trim` audit was regenerated ([verification/final-evidence-2.txt](verification/final-evidence-2.txt)). Unverified and outside the gate list: EMR cluster behaviour. Nothing staged or committed; `ratification.md` and `commit.txt` untouched.

## 0k. Independent review conditions worked; final tree (2026-11-06) - NEWEST, read with 0j

- **Independent review** ([reviews/review-independent.md](reviews/review-independent.md)): code APPROVE WITH CONDITIONS, gate APPROVE WITH CONDITIONS. It found one defect the orchestrator had missed: **A1**, a JSON-lines record made only of control characters was dropped as "blank" (`line.trim.isEmpty`) with no reject or counter. FIXED by hadoop-engineer (P4-WO-23): blank means ASCII space/tab/LF/CR only; control-only lines become counted `JSON_MALFORMED` rejects; test in `RepairPassSpec`. Also done: `DoiSpec` is now pure ASCII with characters built from code points (domain-engineer, P4-WO-24; the earlier `\u` escapes had been stored as literals by the tooling); `INDEX.md` has one CURRENT STATE block (B3).
- **Check (ORCH-RAN):** `sbt check` exit 0, recorded gate: hadoop 219, core 605, adversarial 205, build 83, 0 failed ([verification/final8-orchestrator-sbt-check.txt](verification/final8-orchestrator-sbt-check.txt), the authoritative run; no source, build or script file newer than it). Evidence the reviewer asked for: [verification/final-evidence-for-reviewer.txt](verification/final-evidence-for-reviewer.txt) (sha256 and sizes of the signed files, library scope diff, `.trim` audit, staged count 0).
- **Conditions still open and why they are the human's:** (B1) the signed `human-gate.md` describes the earlier tree and does not mention this pass's process deviations: re-sign or keep it, using [drafts/PROPOSED-corrections-human-gate.md](drafts/PROPOSED-corrections-human-gate.md); accept or reject the new deviations listed in 0j (plus the `sed` deletion and the python edits; note that the `DoiSpec` rewrite was done with the Write tool, not Bash). (B2) acknowledge the spaceless-CJK STRICT-mode failure as a Phase 5 recall limit (already stated in the signed gate). No agent can close B1 or B2.
- **Non-blocking advice, tracked (not changed):** script hardening before any `--execute`: bound is checked only between polls and AWS CLI calls have no timeout; the approval-record check only requires the file to be git-tracked (compare to HEAD or print its hash); misleading message when no run directory exists; `SC_EMR_LOG_URI` and bucket not shape-validated; `fetch-dtd.sh` has no DTD checksum; `TERMINATED_WITH_ERRORS` accepted when the step COMPLETED; loose `>= 3` in a `DefectsSpec` ORCID test. Owner for the script items: infra-engineer (the infrastructure workflow).
- **Unverified, outside the Phase 4 gate list:** EMR 7.12.0 cluster behaviour (a bounded smoke run is not a Phase 4 gate item, confirmed by the reviewer).
- **Not touched:** signed `human-gate.md` and the library record (hashes verified unchanged), `ratification.md`, `commit.txt`; nothing staged, committed or pushed; nothing ran on AWS; no constitutional file changed.

## 0j. Remaining Phase 4 findings resolved; new deviations; independent review requested (2026-11-06) - newest

The human asked for Phase 4 to be made ready for an honest, unconditional review verdict without redefining scope. Classification of every remaining condition, with the supporting requirement for each: [classification-remaining-conditions.md](classification-remaining-conditions.md).

- **Fixed as Phase 4 findings (owners):** H1 DOI normalization (domain-engineer WO-19 in `Doi.scala`; hadoop-engineer WO-22 removed the normalizers' own `String.trim` of the Crossref DOI, found by an adversarial test; test-engineer WO-21 updated two adversarial pins); H2 visibility (counters `MENTIONS_WITHOUT_NAME_KEY`, `MENTIONS_WITHOUT_ANY_KEY`, counting only); invalid UTF-8 JSON lines now counted `BAD_ENCODING` instead of `XML_MALFORMED`; `TeamLogicSpec` Option `.get` and `LocalJobRunnerSpec` duplicate-key guard; README join wording. The key POLICY for spaceless names stays Phase 5 (entity-resolution-engineer).
- **Not fixed, by classification:** cluster behaviour (class 3, outside the Phase 4 gate list; a bounded EMR smoke run is NOT required for Phase 4: prompt constraint "local only; no EMR ... script not executed"); Phase 5/6 items H3 to H6; script hardening (client-side bound, DTD checksum) for the infrastructure workflow.
- **Check (ORCH-RAN):** `sbt check` exit 0, recorded gate: hadoop 218, adversarial 205, core 605, build 83, 0 failed ([verification/final7-orchestrator-sbt-check.txt](verification/final7-orchestrator-sbt-check.txt), the current authoritative run; no source, build or script file is newer than it). Earlier failed runs on the way (kept as evidence): final5 (3 old-behaviour pins failed), final6 (1 adversarial test failed: it exposed the Crossref pre-trim). Sample impact: none. New counters are 0 on the committed samples; DOI_INVALID is still 4; blocking counters unchanged (1,446 keys, 133 candidates).
- **NEW process deviations this pass (NOT covered by the human's earlier acceptance, which does not authorise future deviations):** (1) domain-engineer rewrote `Doi.scala` and `DoiSpec.scala` with a python script via Bash against the work order's Write/Edit-only instruction; (2) hadoop-engineer made python in-place edits via Bash to `Counters.scala`, `BlockingLogic.scala`, `SourceNormalizeJob.scala` against the same instruction (a fourth batch was blocked by the guard on a false-positive pattern and redone with Edit); (3) one narrow Bash `sed -i` line-range deletion (4 lines) in the owner's `RepairPassSpec.scala`, which the ORCHESTRATOR explicitly authorised for that one item because Edit could not match literal non-ASCII characters; (4) the orchestrator ran `sbt scalafmtAll` before each gate run (formatting only). All edits are in the owners' own paths; they were reviewed by the gate and by the independent review below. The human decides whether to accept them.
- **Scripts reviewed in full:** the orchestrator read all four untracked files (`run-bounded-pipeline.sh` 483 lines, `scripts/emr/README.md`, `fetch-dtd.sh`, `test-timeout-cleanup.sh`) and found no defect blocking Phase 4; the independent reviewer reads them again (below).
- **Prepared for the human, not applied:** exact corrections for the signed records: [drafts/PROPOSED-corrections-library-record.md](drafts/PROPOSED-corrections-library-record.md) and [drafts/PROPOSED-corrections-human-gate.md](drafts/PROPOSED-corrections-human-gate.md). The signed `human-gate.md` and library record were not edited; `ratification.md` and `commit.txt` were not touched; nothing is staged, committed or pushed; nothing ran on AWS.

## 0i. Three small review items closed; fresh review (2026-11-06) - newest

- **Done through owners (Write/Edit, no Bash edits):** hadoop-engineer: README wording on joins and `TeamLogicSpec` `.toOption.get` replaced by a readable-failure helper; domain-engineer: `AuthorPositionSpec` asserts violation code and path. The orchestrator ran `sbt scalafmtAll` and `sbt check`.
- **Check (ORCH-RAN):** `sbt check` exit 0: core 600, hadoop 216, adversarial 205, build 83, 0 failed, 0 ignored; recorded gate ([verification/final4-orchestrator-sbt-check.txt](verification/final4-orchestrator-sbt-check.txt), the current authoritative run; it supersedes final3). No source file is newer than that log.
- **Fresh review:** [reviews/review-fresh.md](reviews/review-fresh.md): code **APPROVE**; Phase 4 gate **APPROVE WITH CONDITIONS** (unchanged; the remaining conditions are the tracked follow-ups, the unverified cluster behaviour, no git baseline until a commit, and advisory wording nits in the human's signed files).
- **Untouched:** the human's signed `human-gate.md` (7701 bytes) and library record (3146 bytes), the empty `ratification.md` and `commit.txt`. Nothing is staged, committed or pushed; nothing ran on AWS.
- The three LOW items listed as open in sections 0b and 5 and in the handoff (README wording, `AuthorPositionSpec` path, `TeamLogicSpec` style) are now CLOSED.

## 0h. PHASE 4 ACCEPTED BY THE HUMAN (2026-11-06) - supersedes every "NOT ACCEPTED" statement below

- **`human-gate.md` exists**, signed by the human ("Status: ACCEPT", "Phase 4 accepted: Yes, on Nov 6", "Signature: KNT"; sha256 `49a3df420c835190980796ac3676e27377cdec8cbe90c3468b735fea18d79a84`, 7701 bytes, saved 00:40). It matches the prepared text except four human edits (owner line, status, decision, signature). The orchestrator wrote none of it. Acceptance covers sections 2 to 5 of that file and none of section 6.
- **Orchestrator checks (ORCH-RAN):** nothing staged; the library record is unchanged (sha256 `2b1eff57...`); the only file changed since the last full gate (final3) is `scripts/run-bounded-pipeline.sh`, whose EMR default change was checked separately (`verification/emr-change-script-checks.txt`); the tree has no other source change.
- **Not changed by acceptance and still open:** nothing is committed (HEAD is still the Phase 3 hash commit); `commit.txt` and `ratification.md` are empty and untouched (excluded from staging); EMR 7.12.0 cluster behaviour is UNVERIFIED and no AWS run is authorised; follow-ups H1 (DOI normalization, before Phase 5 uses DOI-based work IDs), H2 (spaceless-CJK blocking), H3 to H5, H6, the open low items and the Phase 6 Spark/Scala vs EMR question stay tracked in [handoff-phase5.md](handoff-phase5.md).
- **Minor wording in the signed gate (human's call, not changed by me):** section 2 points to "section 0f" as the latest summary state (0h is now newer); section 4 says `commit.txt` was created "not by an agent", which the orchestrator can confirm only for itself; the exceptions in section 3 still read "effective only when I sign this file", which the signature satisfies.
- **Next (human):** stage by path per [drafts/PREPARED-closure-steps.md](drafts/PREPARED-closure-steps.md), commit, then write the hash into `commit.txt`. The orchestrator does not stage, commit or push.

## 0g. Exceptions accepted by the human; gate text prepared (2026-11-06) - newest

- **Human decision relayed in the session:** the `adversarial` module-graph change and the recorded Bash and out-of-matrix edits are accepted as documented exceptions, with history preserved and no authority for future deviations. This is recorded here as a relayed statement; it takes effect in the gate only when the human signs `human-gate.md`. The empty `ratification.md` is left untouched (origin unknown) and excluded from staging (the prepared staging command now has an explicit pathspec exclusion).
- **Prepared, not signed:** [drafts/PREPARED-human-gate.md](drafts/PREPARED-human-gate.md) is the gate text for the human's review and signature (decision and signature blanks left empty; follow-ups H1 to H6 and the unverified cluster behaviour preserved). It is NOT `human-gate.md`; no `human-gate.md` exists. An EMPTY `commit.txt` (0 bytes, created 00:36, not by the orchestrator) exists; it is untouched and excluded from the main commit.
- **Phase 4 is NOT ACCEPTED** until the human fills and saves `human-gate.md`. Nothing is staged, committed or pushed; nothing ran on AWS.

## 0f. LATEST STATE (2026-11-06): approval record exists and matches; Phase 4 still NOT ACCEPTED

**This section supersedes every statement below that the approval record is absent, that the gate is REJECT for that reason, or that `build.sbt` and `project/Dependencies.scala` must not be staged for lack of a record. Sections 0 to 0e are kept as history.**

- **Approval record:** `docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md` exists (sha256 `2b1eff5757bc86e940ff6725b860125aebd73b95754e1db6c4b61f23830ea7a9`, 3146 bytes, saved 2026-11-06 00:32), written and signed by the human ("Status: ACCEPT", "Signature: KNT"); no agent wrote it. Its scope is narrow by its own text: local Phase 4 use, no production approval, no AWS execution, and it does NOT accept Phase 4, the `adversarial` graph change, or any deviation except the dependency-ordering exception.
- **Verified against the declared coordinate** (orchestrator and reviewer): `org.apache.hadoop:hadoop-mapreduce-client-common`, 3.4.1 (`Versions.hadoop`), module `modules/hadoop`, scope `Provided`, file name per amendment A: all MATCH. The `adversarial` project does not declare it and its test classpath does not contain the jar (ORCH-RAN). Advisory (not blocking): no dated approver line, stale "confirm before signing" text, body adopted from the orchestrator's prefilled copy.
- **Final gate review:** [reviews/review-final-gate.md](reviews/review-final-gate.md): library-approval item **MET**; overall **APPROVE WITH CONDITIONS**.
- **Implementation checks:** unchanged and passing: `sbt check` final3 (adversarial 205, hadoop 216, core 600, build 83); the only file changed since is the EMR script default (checked in 0d).
- **Conditions the human must still close (Phase 4 is NOT accepted until they are):** (1) accept or reject the `adversarial` module-graph change; (2) accept or reject the recorded Bash edits and the Codex session's out-of-matrix edits; (3) resolve the empty `ratification.md`, then write `human-gate.md` and `commit.txt`.
- **Still UNVERIFIED and open:** EMR 7.12.0 / Hadoop 3.4.1-amzn-4 cluster behaviour, the MapReduce client jars on the cluster, release-label acceptance in the region and account (no AWS run); Phase 5/6 follow-ups in [handoff-phase5.md](handoff-phase5.md): H1 DOI normalization (before Phase 5 uses DOI-based work IDs), H2 spaceless-CJK blocking, H3 to H5, and the Phase 6 Spark/Scala vs EMR question.
- **Staging:** `build.sbt`, `project/Dependencies.scala` and `project/src/test/scala/VersionLedgerSpec.scala` may now be staged (the record exists); use section 7 plus the two new core files, or the by-path list in [drafts/PREPARED-closure-steps.md](drafts/PREPARED-closure-steps.md) (not run). Still exclude Phase 3 changes and captures, the test marker file and build outputs. I have not staged or committed anything.

## 0e. Approval record check (2026-11-06, earlier, SUPERSEDED by 0f)

- **Not found.** `docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md` does not exist (`cat`, `shasum` and `git ls-files` all report no such file). A search of the repo for human-gate, approval and ratification files newer than 2026-11-05 finds only the Phase 3 files, the unsigned draft, and `docs/agent-runs/phase-04/ratification.md`, which is 0 bytes (mtime 00:00). Nothing was verified against the coordinate because there is no record to verify; no final gate review was requested, as it could only repeat REJECT. The declared coordinate is unchanged and ready to check: `org.apache.hadoop:hadoop-mapreduce-client-common`, `Versions.hadoop` = 3.4.1, `Provided`, module `modules/hadoop` (`project/Dependencies.scala`, `build.sbt` line 134).
- Possible causes (not diagnosed by me): the file was saved under another name or folder, or the editor buffer was not written to disk. The orchestrator cannot write the record. When it exists at the exact path, ask for the short reviewer check.
- Phase 4 remains NOT ACCEPTED. Cluster behaviour of EMR 7.12.0 with Hadoop 3.4.1-amzn-4 stays unverified, and the Phase 5/6 follow-ups in [handoff-phase5.md](handoff-phase5.md) (DOI normalization, spaceless-CJK blocking, position convention, v1 to v2, Spark/Scala vs EMR) are unchanged.

## 0d. EMR 7.12.0 decision applied (2026-11-06)

- **Decision (yours, relayed in the session):** EMR `emr-7.12.0` with Hadoop 3.4.1; `Versions.hadoop` unchanged. Applied by infra-engineer via Edit to `scripts/run-bounded-pipeline.sh` lines 71, 160 and 167 (default label and message only; regex and logic unchanged). No other reference to 7.5.0 or Hadoop 3.4.0 in `scripts/` (infra-engineer grep; reviewer read all four files). Docs updated by the orchestrator (draft section 6, handoff H6, proposal banner, INDEX, this summary). The draft stays UNSIGNED.
- **Checks (ORCH-RAN, `env -i`, no `aws` on PATH, no AWS environment variables):** `bash -n` OK on all three scripts; shellcheck clean; dry-run exit 0, prints `emr release : emr-7.12.0`, makes no AWS call; an explicit `SC_EMR_RELEASE=emr-7.12.0` accepted; a bogus label rejected (exit 1); `scripts/emr/test-timeout-cleanup.sh` PASS. Logs: `verification/emr-change-script-checks.txt`, `verification/emr-change-timeout-test.txt`. No `sbt check` rerun: no Scala, sbt or build file changed in this step (the last full gate is final3).
- **Review:** [reviews/review-emr-change.md](reviews/review-emr-change.md): change APPROVE; gate REJECT (approval record absent). `scripts/` is untracked, so no git diff baseline exists; the three-line claim rests on infra-engineer's before/after report plus the reviewer's full read of the script.
- **Still NOT verified (needs the human-approved bounded smoke run):** behaviour on 3.4.1-amzn-4, the MapReduce client jars on the cluster, acceptance of the label in the region and account. The `project/Versions.scala` comment says Hadoop/Spark are "aligned with the EMR 7.x runtime line"; Spark 3.5.9 is newer than EMR 7.12.0's 3.5.6-amzn-1 (Phase 6 decision; the comment is owned by dependency-updater/build-engineer and was not edited).
- **Phase 4 remains NOT ACCEPTED:** the approval record `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` does not exist; `ratification.md` is empty; the adversarial module-graph change and the recorded deviations await your decision.

## 0c. Re-review and EMR proposal (2026-11-06)

- **Re-review:** [reviews/review-reread.md](reviews/review-reread.md): code APPROVE, gate REJECT (unchanged; approval record absent). Stale wording flagged by the reviewer was corrected in this file, INDEX and the draft.
- **`ratification.md` exists in `docs/agent-runs/phase-04/` and is EMPTY (0 bytes).** I did not create it. It is not a library approval record (wrong name, no coordinate, no content); it is guard-protected from agent writes. Earlier statements that no `ratification*.md` exists are superseded. Please check whether it is a placeholder or accidental.
- **EMR support date verified** against AWS documentation: EMR 7.5.0 standard support ends 2026-11-20, end of support 2026-11-21. Recommendation and exact proposed changes (SUPERSEDED: you chose option A and the script change was applied, see section 0d): [proposals/PROPOSAL-emr-release-and-hadoop-version.md](proposals/PROPOSAL-emr-release-and-hadoop-version.md) (recommend emr-7.12.0 with Hadoop 3.4.1-amzn-4, build version unchanged at 3.4.1; alternative emr-7.14.0 with Hadoop 3.4.2). Decide the Hadoop version before the approval record is written, because the record names the version.
- Repo-wide check for a raw `ordinal + 1` (ORCH-RAN, after the follow-up edits): the only Scala hit under `modules` and `tests` is inside `AuthorPosition.fromOrdinal` itself.

## 0. Bottom line

The Phase 4 implementation is complete and every check I ran passes, but **the dependency approval is UNRESOLVED, and with it the gate item "at least two real MapReduce jobs execute" cannot be accepted yet.**

- The tree now contains `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1` (Provided, `Versions.hadoop`) in `project/Dependencies.scala` and `build.sbt`. It was added by a separate Codex session (not one of my subagents, not bound by this repo's hooks) while my session was idle. Its code comment cites `docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md`, which **does not exist**. Amendment A requires that record to be human-written before any agent adds a library. You have said you will write and sign it personally; until then I treat the dependency as unapproved, and nothing in this summary approves it. A non-authoritative draft is at `drafts/DRAFT-library-approval-hadoop-mapreduce-client-common.md`.
- With the dependency present, the 3 `LocalJobRunnerSpec` tests run through Hadoop's local job runner and pass (ORCH-RAN). If you decline the dependency (revert option C2 in [reviews/review-final.md](reviews/review-final.md)), those tests fail and the gate item returns to NOT MET.
- `code-reviewer` final verdict ([reviews/review-final.md](reviews/review-final.md)): **(a) code quality APPROVE WITH CONDITIONS; (b) Phase 4 gate REJECT in the current state**, solely because of the unapproved dependency; it converts to APPROVE WITH CONDITIONS when you complete C1 (write and sign the record, then a short check that the record matches the declared coordinate) or C2 (revert).

## 1. Gate status

| Gate item | Status | Evidence |
|---|---|---|
| At least two real MapReduce jobs execute | **EXECUTED LOCALLY, BUT RESTS ON AN UNAPPROVED LIBRARY: not acceptable until the record exists** | ORCH-RAN: `LocalJobRunnerSpec` 3 total, 0 ignored, 20.1 s; spec sets `mapreduce.framework.name=local`, runs the production entry points, asserts `executor == hadoop-job-runner`. The pipeline's five jobs ran through it. Local runner only; no distributed run. |
| DBLP record boundaries correct | MET in tests | Scanner cut at every offset, real `FileInputFormat.getSplits` at all sizes, comment/CDATA/PI handling, adversarial XML suite. Documented limit: markup that began more than 8 KiB before a split start is not seen. |
| Pair generation hand-checked for 1, 2, 3 and larger | MET | Teams 0..5, 10, 100 give 0,0,1,3,6,10,45,4,950 pairs; 101 / 1000 / 1001 overflow with would-be 5,050 / 499,500 / 500,500. Pair records now also carry one-based author positions (F8 below). |
| Counters and reject outputs visible | MET | Section 4; `reject-v1`, `conflict-v1`, `overflow-v1`, `identifier-evidence-v1` in the module README. |
| Repeat runs give equivalent logical output | MET (harness AND local job runner) | `PipelineSpec` and `LocalJobRunnerSpec` test 2: two runs, reducers 3 vs 2, splits 20000 vs 7000, equal exports/counters/`observed` after normalising run id and root. Local runner only. |
| Sample results contain provenance | MET | Asserted on every stream. |
| test-engineer adversarial cases | MET and now INSIDE `sbt check` | 205 tests, the six categories the Gate lists (XML, Unicode, missing-field, duplicate-ID, common-name, giant-team) across eight spec classes; one remaining expected failure (spaceless CJK names). |
| `code-reviewer` APPROVE | **NOT MET for the gate** | Section 0. |
| `sbt check` passes with real output | MET, ORCH-RAN | Section 3. |
| Dataset validator, XML checks, zero skips | MET, ORCH-RAN | `29 passed, 0 failed, 0 skipped, 0 not run`, exit 0. |
| Bounded EMR smoke-run script routed, not executed | AUTHORED, NOT EXECUTED | `scripts/run-bounded-pipeline.sh`, `scripts/emr/*`; ORCH-RAN: `scripts/emr/test-timeout-cleanup.sh` passes with no `aws` binary on PATH (the script stubs the CLI). No Terraform exists in the repo. |

## 2. What was built

- `domain-engineer` (modules/core): `MatchCandidate`, `WorkTopicLink`, `AuthorEnrichment`/`AuthorAffiliation`, schema versions `match-candidate-v1`, `work-topic-link-v1`, `author-enrichment-v1`; `Doi.canonical` rejects Unicode Cc/Cf characters.
- **Codex session (out of the ownership matrix, unreviewed until the final review):** F8: `CoauthorPairCandidate` is now `coauthor-pair-candidate-v2` with `authorPositionA/B` (one-based, in `[1, teamSize]`, must differ, assigned together with the canonically ordered ids; positions come from the SELECTED work); updated `TeamLogic`/`PipelineDriver` and tests; the `adversarial` sbt project; the `hadoop-mapreduce-client-common` coordinate; `VersionLedgerSpec` extensions; EMR script hardening and `scripts/emr/test-timeout-cleanup.sh`; edits to several hadoop and adversarial tests. The reviewer found the code correct; the process deviations are listed in section 6.
- `hadoop-engineer` (modules/hadoop): five MapReduce jobs, `PipelineDriver`, input formats, parsers, normalisers, [module README](../../../modules/hadoop/README.md).
- `test-engineer` (tests/adversarial): eight spec classes, a `Kit.scala` helper and a runner script (still usable standalone).
- `infra-engineer` (scripts): bounded EMR smoke-run script (never executed).

### Job graph and key/value contracts

Order: `dblp-extract`, `source-normalize`, `identifier-join`, `team-pair`, `blocking` (team-pair runs before blocking because blocking reads `team-pair/selected-works`). Detail: module README "Job graph" and "Streams and schemas".

| Job | Map output key -> value | Reduce |
|---|---|---|
| `dblp-extract` (input: DBLP XML via `XmlRecordInputFormat`, whole records, key = byte offset) | `works\u0001<workId>` -> work JSON; `venues\u0001<venueId>` -> venue JSON | `GroupResolver`: duplicate / conflict / deterministic winner; writes `works`, `mentions`, `venues` |
| `source-normalize` (OpenAlex works/authors, Crossref works as JSON lines; ORCID XML whole file; `MultipleInputs`) | `<stream>\u0001<source>\u0002<id>` -> record JSON (works, mentions, topics, institutions, enrichment, work-topic-links) | `GroupResolver` |
| `identifier-join` | `id\u0001<scheme:value>`, `work\u0001<workId>`, `mention\u0001<mentionId>`, `srckey\u0001<source>:<sourceRecordId>` -> member rows | `IdentifierJoinLogic.reduce` -> `identifier-links`, conflicts |
| `team-pair` | workId -> work JSON | `TeamLogic.resolve` -> `teams`, `author-papers`, `pair-candidates` (v2), `team-overflow`, `selected-works` |
| `blocking` | `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>` -> member JSON; partitioned/grouped by the first three parts (secondary sort) | `BlockingLogic.reduce` -> `match-candidates`, `block-overflow`; at most `maxBlockSize` members in memory |

- Reducers explicit per job (`reducers.<job>`, else `defaultReducers`, default 2); `HashPartitioner`, `BlockPartitioner` + `BlockGroupingComparator` for blocking. Compression: Gzip (map and job output); entity streams `SequenceFile<Text,Text>` BLOCK + Gzip; audit streams gzip JSON lines.
- Defaults: `maxTeamSize` 100 (hard ceiling 1,000), `maxBlockSize` 500 (ceiling 20,000), `maxRecordBytes` 1 MiB, `maxLinkMembers` 1000, JSON-line limit 8 MiB, split lookback 8 KiB.
- Output: `<root>/<datasetSnapshot>/<runId>/<job>/<stream>/part-*`, export copies, `_run-manifest.json` (job graph, per-job counters, inputs with sha256, partition counts, versions, `executor`, `observed`), `_SUCCESS`; run id derives from input content, settings and attempt; a finished run is returned as is, an incomplete directory is refused and left untouched, nothing is deleted or overwritten.
- Reject, overflow and conflict outputs: `rejects` (`reject-v1`), `team-overflow` / `block-overflow` (`overflow-v1`), `conflicts` (`conflict-v1`).

## 3. Verification run by the orchestrator (ORCH-RAN, raw output saved under verification/)

| Command | Result | Log |
|---|---|---|
| `sbt check` (final tree) | exit 0. hadoop Total 216 Passed 216 (0 skipped); adversarial Total 205 Passed 205; core Total 597 Passed 597; meta-build Total 83 Passed 83; `Recorded passing gate`; 255 s | [final-orchestrator-sbt-check.txt](verification/final-orchestrator-sbt-check.txt) |
| `python3 -I datasets/scripts/validate_manifest.py --xml-checks` | `29 passed, 0 failed, 0 skipped, 0 not run`, exit 0 | [final-orchestrator-dataset-validator.txt](verification/final-orchestrator-dataset-validator.txt) |
| `env -i PATH=/usr/bin:/bin bash scripts/emr/test-timeout-cleanup.sh` | PASS, exit 0 | [final-orchestrator-emr-timeout-test.txt](verification/final-orchestrator-emr-timeout-test.txt) |
| Earlier runs (before the Codex edits) | hadoop 166 / 184 / 209 / 214 with 3 skipped; adversarial runner `OK (205 tests)` | `orchestrator-*.txt` |

Codex's own logs (`verification/codex-*.txt`) are kept as agent claims; the reviewer did not rely on them. Not run by the orchestrator: a full STRICT adversarial pass (the single expected failure is the CJK test, unchanged), `shellcheck` / `bash -n` on the scripts (AGENT-RAN only), anything on a distributed runner or AWS.

## 4. Counters, maxima, repeat runs (ORCH-RAN, from the final `sbt check` log; committed samples; local runner and harness agree)

- dblp-extract: INPUT 76, ACCEPTED 73, REJECTED 3 (DBLPNOTE_STUB 3), DUPLICATE 49, CONFLICT 1, EDITORS_NOT_AUTHORS 25, EVIDENCE 2, MENTIONS 187, WORKS 73, VENUES 5.
- source-normalize: INPUT 113, ACCEPTED 115, DUPLICATE 1218, DOI_INVALID 4, ROR_NORMALIZED 448, EVIDENCE 452, WORKS 85, MENTIONS 313, INSTITUTIONS 239, TOPICS 101, VENUES 28, AUTHOR_ENRICHMENT 30, WORK_TOPIC_LINKS 120.
- identifier-join: INPUT 427, ACCEPTED 427, CONFLICT 2, KEYS_SEEN 710, SINGLETON 742, LINKS 121.
- team-pair: INPUT 158, TEAMS 72, AUTHOR_PAPERS 220, EMITTED_PAIRS 370, EMPTY_TEAM 14, CROSS_SOURCE_WORK 40, SELECTED_WORKS 86.
- blocking: INPUT 86, ACCEPTED 86, BLOCKING_KEYS 1,446, BLOCKS_SEEN 1,278, BLOCK_MEMBERS 1,446, SINGLETON 1,124, MATCH_CANDIDATES 133, PAIR_DEDUP_SKIPPED 52.
- OVERSIZED_BLOCK 0, OVERSIZED_TEAM 0, MISSING_KEY 0, SCHEMA_FAILURE 0 on the samples (the oversize paths are exercised by unit and adversarial tests).
- **Maximum observed team size 9; largest pair expansion 36; largest blocking group size 4 (NAME_INITIALS `borriello|g`); oversized blocks 0; peak members buffered in one reducer 4.**
- Synthetic: team of 1,001 gives a would-be expansion of 500,500 pairs (overflow, 0 emitted); 350 "John Smith" at `maxBlockSize` 100: 7 overflow chunks, all 350 ids present, 0 candidates.

## 5. Open items for the human

1. **Dependency approval (blocking).** Review the draft, personally write and sign `docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md`, checking what the draft lists as unverified (licence; transitive dependencies and their vulnerabilities, as Phase 3 did for typesafe config; EMR 7.5.0 ships Hadoop 3.4.0 vs the 3.4.1 build; `Provided` scope). Then ask `code-reviewer` for a short check that the record matches the declared coordinate. Or choose C2 (revert), after which the gate item is NOT MET.
2. **`adversarial` module-graph change.** `adversarial -> core, hadoop` (test-to-test dependency on hadoop's test helpers; ninth aggregate member; `-Xmx3g`; about 4 minutes added to the gate). CLAUDE.md says a graph change needs your review; CLAUDE.md does not list it (recording it would be a `factory-engineer` constitutional change).
3. **Out-of-matrix edits.** Besides the Bash source edits by Claude subagents (recorded earlier; the reviewer judged the code correct), the Codex session edited build files, core, hadoop, tests and scripts without the guard, and added the dependency before the record. Please decide whether to accept these as recorded deviations.
4. **F8 follow-up.** Positions are one-based while `AuthorMention.ordinal` and `AuthorshipRecord.authorOrdinal` are zero-based; a downstream join without conversion is off by one. The reviewer would keep one-based (README says "position") but add a shared helper or cross-field test in core and tell Phase 5/6.
5. **Pre-resolution identity**: provisional researcher id = `StableIds.identityId(mentionId)` (singleton clusters, confidence 0.0); no identity decision in Phase 4.
6. **Mention-id collisions across sources**: same DOI in DBLP / OpenAlex / Crossref yields the same mention ids; `team-pair` selects one work per work id (40 on the samples); the `mentions` export is not unique by mention id.
7. **Spaceless CJK names** get no NAME_INITIALS / NAME_TOKEN key (entity-resolution-engineer; the single remaining expected failure).
8. **DOI edge cases** (domain-engineer): `String.trim` drops edge control characters; NBSP, U+2028, U+2029 inside a DOI are accepted (pinned test).
9. **EMR smoke run**: authored only; Terraform (bucket, EMR roles, subnet, security configuration) does not exist; assembly jar and Main-Class; EMR release now emr-7.12.0 (Hadoop 3.4.1-amzn-4) with the 3.4.1 build, behaviour on a cluster unverified (section 0d); your approval record in the format in `scripts/emr/README.md` (git-tracked, with `max-cost-usd`); no server-side step timeout.
10. `docs/agent-runs/phase-03/human-gate.md` is modified (human-owned; already modified before this session): do not stage it unless intended.

Small review follow-ups: the `LocalJobRunnerSpec` assertions and the `DefectsSpec` BOM test are DONE (section 0a); still open: invalid UTF-8 JSON lines are still counted under `XML_MALFORMED` (disclosed).

## 6. Remaining risks

- Behaviour under a distributed shuffle (Text/value reuse, merge order, spill) is unverified; the local runner is in-process.
- One team's pair rows are materialised in memory (1,000 authors = 499,500 rows); the ceiling is the bound.
- A block at the bound can emit 124,750 candidates from one reducer.
- The DBLP reader fails the whole task on a UTF-16/32 file (loud IOException); other paths reject per record.
- The 8 KiB split lookback adds scan cost; markup older than the lookback is not seen (pinned by a test).
- Nothing here is a scale test: the committed samples are small (76 DBLP records).

## 7. Explicit staging paths (nothing staged by me; stage by path, never `git add -A`)

```text
docs/agent-runs/phase-04/
build.sbt
project/Dependencies.scala
project/src/test/scala/VersionLedgerSpec.scala
modules/core/src/main/scala/org/scholarchain/core/CollaborationModel.scala
modules/core/src/main/scala/org/scholarchain/core/Doi.scala
modules/core/src/main/scala/org/scholarchain/core/Enums.scala
modules/core/src/main/scala/org/scholarchain/core/IdFormat.scala
modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala
modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
modules/core/src/main/scala/org/scholarchain/core/Validator.scala
modules/core/src/main/scala/org/scholarchain/core/WorkModel.scala
modules/core/src/test/scala/org/scholarchain/core/CodecSpec.scala
modules/core/src/test/scala/org/scholarchain/core/ContractWireSpec.scala
modules/core/src/test/scala/org/scholarchain/core/DoiSpec.scala
modules/core/src/test/scala/org/scholarchain/core/Fixtures.scala
modules/core/src/test/scala/org/scholarchain/core/NullPrimitiveSpec.scala
modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
modules/core/src/test/scala/org/scholarchain/core/MatchCandidateSpec.scala
modules/core/src/test/scala/org/scholarchain/core/NewContractsSpec.scala
modules/core/src/test/scala/org/scholarchain/core/PairPositionSpec.scala
modules/hadoop/README.md
modules/hadoop/src/main/scala/org/scholarchain/hadoop/
modules/hadoop/src/test/scala/org/scholarchain/hadoop/
scripts/run-bounded-pipeline.sh
scripts/emr/
tests/adversarial/
```

Staging `build.sbt` and `project/Dependencies.scala` commits the unapproved dependency: stage them only after you write the record (C1); under C2, revert them first. The signed record itself, `human-gate.md` and `commit.txt` are yours to write and add.

Do NOT stage: `docs/agent-runs/phase-03/` changes (modified `human-gate.md`, `gate-assessment-evidence/`, the untracked HTML captures), `.claude/.last-test-run`, any `target/` or build output, and the `drafts/` file unless you want to keep it.

## 8. Next gate

You decide section 5 items 1 to 3. Then `code-reviewer` checks that the signed record matches the declared coordinate (or the revert is clean), you write `human-gate.md` and `commit.txt`, and you commit. I do not commit.
