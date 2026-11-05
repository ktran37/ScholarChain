# Phase 03 verification (project Phase 3: contracts, configuration, dataset manifest)

Deterministic command output, run by the orchestrator on 2026-11-04 (local time, CST) after both owners reported. Nothing here is an agent's claim: each block is the output of a command the orchestrator ran in this session.

## 1. Whole-repository gate: `sbt -batch check`

Command: `sbt -batch check`, output to a scratchpad log, summary lines extracted with `grep`. Exit status: `SBT_CHECK_EXIT=0`.

```text
[info] scalafmt: Checking 3 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
Test run org.scholarchain.core.StableIdsSpec finished: 0 failed, 0 ignored, 36 total 0.073s
Test run org.scholarchain.core.config.ConfigSchemaSpec finished: 0 failed, 0 ignored, 7 total 0.012s
Test run org.scholarchain.core.config.ConfigLoaderSpec finished: 0 failed, 0 ignored, 8 total 0.05s
Test run org.scholarchain.core.TimeWindowSpec finished: 0 failed, 0 ignored, 8 total 0.002s
Test run org.scholarchain.core.ValidationSpec finished: 0 failed, 0 ignored, 137 total 0.077s
Test run org.scholarchain.core.PairOrderSpec finished: 0 failed, 0 ignored, 7 total 0.004s
Test run org.scholarchain.core.CodecSpec finished: 0 failed, 0 ignored, 43 total 0.016s
Test run org.scholarchain.core.config.ConfigResolverSpec finished: 0 failed, 0 ignored, 38 total 0.046s
Test run org.scholarchain.core.ContractWireSpec finished: 0 failed, 0 ignored, 21 total 0.005s
[info] Passed: Total 305, Failed 0, Errors 0, Passed 305
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 76 total 0.123s
[info] Passed: Total 76, Failed 0, Errors 0, Passed 76
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

Limits of this evidence:

- The log is 53 lines because most steps were already compiled; the extracted lines above are those the `grep` kept, not the whole log. The full log is in the session scratchpad (`orchestrator-sbt-check.log`), not in the repository.
- The `scalafmt` lines for `modules/core` (6 sources) did not appear in this run's extract; the gate's `scalafmtCheckAll` step passed (exit 0), but this extract does not show a line for it. The `domain-engineer`'s own run showed `Checking 6 Scala sources (.../modules/core)`.
- `sbt check` does not run the dataset validator. It covers Scala only.

## 2. Dataset gate: `python3 -I datasets/scripts/validate_manifest.py --xml-checks`

Exit status: `VALIDATOR_EXIT=0`.

```text
PASS [parse] dataset-manifest.yaml parsed (4 dataset entries)
PASS [fields] dblp: all required fields present
PASS [fields] openalex: all required fields present
PASS [fields] orcid: all required fields present
PASS [fields] crossref: all required fields present
PASS [selection] dblp + 3 enrichment datasets selected and implemented: ['dblp', 'openalex', 'orcid', 'crossref']
PASS [not-observed] 35 NOT-OBSERVED markers, each with a reason
PASS [samples] dblp: 2 sample files verified, 38768 bytes (bound 150000)
PASS [samples] openalex: 2 sample files verified, 807239 bytes (bound 1200000)
PASS [samples] orcid: 4 sample files verified, 31608 bytes (bound 100000)
PASS [samples] crossref: 1 sample files verified, 204832 bytes (bound 900000)
PASS [samples] all dataset samples total 1082447 bytes (repository bound 3000000)
PASS [schema] dblp: schema notes, observed fields and 1 reference files verified
PASS [schema] openalex: schema notes, observed fields and 0 reference files verified
PASS [schema] orcid: schema notes, observed fields and 1 reference files verified
PASS [schema] crossref: schema notes, observed fields and 0 reference files verified
PASS [commands] dblp: 7 commands reference existing scripts and defined flags
PASS [commands] openalex: 5 commands reference existing scripts and defined flags
PASS [commands] orcid: 6 commands reference existing scripts and defined flags
PASS [commands] crossref: 5 commands reference existing scripts and defined flags
PASS [bounds] 9 python scripts checked statically: every http_get has max_bytes, 5 network scripts have --dry-run, every --max-* default is within bounds, no downloader call in shell, no full_corpus_default
PASS [linkage] OpenAlex and Crossref provenance reference the committed DBLP DOI order file by sha256
PASS [xml] DBLP sample is valid against dblp-2023-06-28.dtd
PASS [xml] orcid-synthetic-9999-0000-0000-0000.xml validates against the pinned ORCID record-3.0 XSD
PASS [xml] orcid-synthetic-9999-0000-0000-0019.xml validates against the pinned ORCID record-3.0 XSD
PASS [xml] orcid-synthetic-9999-0000-0000-0027.xml validates against the pinned ORCID record-3.0 XSD
summary: 25 checks passed, 0 failed, 35 NOT-OBSERVED values recorded
```

Limits: this checks the manifest's internal consistency (fields present, hashes match files, sizes within bounds, scripts bounded). It does not check any license, URL, identifier or size against its official source. That is the reviewer's gate. The `--cross-check-ruby` and `--self-test` options were not rerun by the orchestrator.

## 3. Scope check: what changed in the working tree

Command: `git status --short`, then `git diff --name-only | wc -l`. Output:

```text
?? datasets/
?? docs/agent-runs/phase-03/commit.txt
?? docs/agent-runs/phase-03/agent-reports/domain-engineer-report.md
?? docs/agent-runs/phase-03/prompt.md
?? modules/core/src/main/scala/org/
?? modules/core/src/test/scala/org/
tracked-file changes: 0
```

- No tracked file changed. `build.sbt`, `project/*`, `.scalafmt.conf`, `.gitignore`, `.claude/**`, `CLAUDE.md` and `docs/agents.md` are unmodified (`git diff --name-only -- build.sbt project .scalafmt.conf` was also empty earlier). `.claude/.last-test-run` is git-ignored.
- `datasets/` holds 36 committable files (about 1.4 MB on disk with block overhead) and `datasets/.cache/` holds 44 MB, untracked and not ignored.
- `modules/core`: 21 main and 12 test Scala files, 6642 lines in total.

## 4. Cross-check: dataset keys against `SourceType` wire ids

Manifest dataset keys (`grep` on `dataset-manifest.yaml`, lines 56, 184, 302, 429): `dblp`, `openalex`, `orcid`, `crossref`. `SourceType` wire ids in `Enums.scala` lines 9-20 include `dblp`, `openalex`, `orcid`, `crossref` (and `opencitations`, `arxiv`, `semantic-scholar`, `s2orc`, `papers-with-code`, `derived`). The four selected keys are equal. This was a string comparison by the orchestrator, not a test in the repository.

## 5. After review round 1: `.gitignore` and dataset rework (run by the orchestrator)

Run after `build-engineer` and `dataset-engineer` reported their rework. The `domain-engineer` rework was still in progress when these were run. Sections 1 and 3 above are from before the reworks and are superseded: section 1 (305 core tests) by section 7.1 (431), and section 3 (the `.gitignore` unmodified, 36 committable `datasets/` files, `.cache` "not ignored") by this section (the `.gitignore` modified, 49 committable files, `.cache` ignored).

```text
$ git diff -- .gitignore            (3 lines added: blank, a comment, "datasets/.cache/")
$ git check-ignore -v datasets/.cache
.gitignore:25:datasets/.cache/	datasets/.cache            (exit 0)
$ git check-ignore -v datasets/samples/dblp/dblp-2026-11-01-sample.xml
(no output)                                                (exit 1: the curated sample is not ignored)
$ git add --dry-run datasets/ | wc -l
49                                                          (none under datasets/.cache)
$ python3 -I datasets/scripts/validate_manifest.py --xml-checks
...
summary: 29 passed, 0 failed, 0 skipped, 0 not run, 35 NOT-OBSERVED values recorded
validator --xml-checks exit=0
$ python3 -I datasets/scripts/validate_manifest.py          (default, last two lines)
NOT-RUN [xml] XML validation (DBLP DTD, ORCID XSD) was NOT performed: --xml-checks was not given
summary: 25 passed, 0 failed, 0 skipped, 1 not run, 35 NOT-OBSERVED values recorded
$ python3 -I datasets/scripts/validate_manifest.py --self-test
self-test result: PASS (0 expectation(s) missed)
validator --self-test exit=0
```

Pattern scans over `datasets/` (excluding `.cache`) and `modules/core/src`, printing file names and counts only:

- Credential-shaped tokens (AWS key IDs, GitHub, Slack, `sk-` and bearer tokens): no match. The pattern list is limited and not exhaustive.
- E-mail-shaped strings: one, in `datasets/scripts/validate_manifest.py`, the validator's own test placeholder `probe-address@example.invalid`. None elsewhere, including `datasets/evidence/`.

Committable files under `datasets/` (excluding `.cache`): 49, about 1.44 MB. The only modified tracked file in the repository at that time was `.gitignore`.

Not rerun: `--cross-check-ruby`, `sample_all.sh` idempotence, the fresh-clone simulation, any network capture. Not verified: that the captured evidence files match the live sources, or that any license claim is true.

## 6. Orchestrator process note

- `review.md` in this directory is the amendment A review committed in `a7c24ad`. The orchestrator overwrote it once by mistake while saving the Phase 3 review, then restored it from the commit. `git status` shows it unmodified. The Phase 3 review is `reviews/review-phase3-round1.md`. Details are in that file's closing note.

## 7. After the domain-engineer rework (run by the orchestrator, with no other agent running)

This section supersedes sections 1 and 3 for `modules/core`: those were taken before the rework.

**7.1 `sbt -batch check` in the real repository.** Exit status `SBT_CHECK_EXIT=0`. Extract:

```text
[info] scalafmt: Checking 3 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
Test run org.scholarchain.core.StableIdsSpec finished: 0 failed, 0 ignored, 42 total
Test run org.scholarchain.core.LocaleSpec finished: 0 failed, 0 ignored, 5 total
Test run org.scholarchain.core.config.ConfigSchemaSpec finished: 0 failed, 0 ignored, 7 total
Test run org.scholarchain.core.config.ConfigLoaderSpec finished: 0 failed, 0 ignored, 13 total
Test run org.scholarchain.core.TimeWindowSpec finished: 0 failed, 0 ignored, 9 total
Test run org.scholarchain.core.ValidationSpec finished: 0 failed, 0 ignored, 206 total
Test run org.scholarchain.core.NodeIdSpec finished: 0 failed, 0 ignored, 14 total
Test run org.scholarchain.core.PairOrderSpec finished: 0 failed, 0 ignored, 7 total
Test run org.scholarchain.core.CodecSpec finished: 0 failed, 0 ignored, 53 total
Test run org.scholarchain.core.DoiSpec finished: 0 failed, 0 ignored, 6 total
Test run org.scholarchain.core.config.ConfigResolverSpec finished: 0 failed, 0 ignored, 48 total
Test run org.scholarchain.core.ContractWireSpec finished: 0 failed, 0 ignored, 21 total
[info] Passed: Total 431, Failed 0, Errors 0, Passed 431
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 76 total
[info] Passed: Total 76, Failed 0, Errors 0, Passed 76
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

The per-suite counts equal the domain-engineer's report. This run was incremental (62 log lines).

**7.2 Clean-state gate.** The repository was copied to the session scratchpad (`repo-copy`) without `.git`, any `target` directory, `datasets/` and the agent-control directory, then `sbt -batch check` was run there. This is a build from sources with no prior build output in the copy. Exit status `CLEAN_COPY_CHECK_EXIT=0`. Extract:

```text
[info] scalafmt: Checking 15 Scala sources (.../repo-copy/modules/core)...
[info] scalafmt: Checking 23 Scala sources (.../repo-copy/modules/core)...
[info] scalafmt: Checking 3 Scala sources (.../repo-copy)...
[info] scalafmt: Checking 2 Scala sources (.../repo-copy)...
[info] Passed: Total 431, Failed 0, Errors 0, Passed 431
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 76 total
[info] Passed: Total 76, Failed 0, Errors 0, Passed 76
[info] Recorded passing gate: .../repo-copy/.claude/.last-test-run
```

The two `modules/core` scalafmt lines cover 23 main and 15 test Scala files, 38 in total. That answers review gap 2 (no formatter line for `modules/core`). The copy's dependency downloads came from the local cache, so this does not show a build with an empty dependency cache.

**7.3 Mutation checks in the scratch copy.** Each row changes one rule in the copy only (a `sed` expression on one source file; the script aborts if the expression changes nothing), runs `sbt -batch core/test`, and restores the file. In every row sbt exited 1 with `Failed: Total 431, Failed N` (test failures, not compile errors). **Correction after review round 2 (finding 4):** an earlier version of this paragraph said the mutations were chosen by the orchestrator and not taken from the domain-engineer's list. That overstated their independence. Six of the seven (pair order, confidence bound, time window, SourceType id, evidence slug locale, placeholder allowlist) correspond to mutations in the domain-engineer's own tables; only the DOI lower-casing one is new. So for those six this is a reproduction of the agent's claims by a second party, not independent coverage. Harness: `mutate-copy.sh` in the session scratchpad (not in the repository).

| Mutation (file) | Tests failed | First failing tests |
|---|---|---|
| pair order `compareTo < 0` to `<= 0` (`PairOrder.scala`) | 1 | PairOrderSpec: the reversed pair and the self pair are not canonical |
| confidence upper bound `1.0` to `1.5` (`Validator.scala`) | 7 | ValidationSpec: a match-decision confidence outside [0, 1] or not a number is rejected; a researcher identity confidence outside [0, 1] is rejected; an authorship resolution confidence outside [0, 1] is rejected |
| DOI no longer lower-cased (`Doi.scala`) | 4 | StableIdsSpec: work ID lowercases DOIs and percent-encodes characters outside the ID alphabet; URL, percent-encoded and plain forms of one DOI give one ID; LocaleSpec: DOI canonicalization and DOI work IDs do not depend on the default locale |
| `SourceType` wire id `dblp` to `dblpx` (`Enums.scala`) | 8 | StableIdsSpec: evidence ID is ev-<type slug>-<hash> ...; snapshot IDs are the dataset ID and the percent-encoded version; ValidationSpec: a work ID in the source's own namespace must equal the work ID of the source record |
| time window start-after-end check loosened by one year (`TimeWindow.scala`) | 1 | ValidationSpec: a response window that starts after it ends is rejected on read |
| evidence slug uses the default locale (`Enums.scala`) | 2 | LocaleSpec: evidence type slugs and evidence IDs are unchanged under a Turkish default locale; a record that uses an I-containing evidence type validates under a Turkish default locale |
| config placeholder may read any variable (`ConfigSchema.scala`) | 2 | ConfigResolverSpec: a placeholder naming any other variable is UNRESOLVED_PLACEHOLDER even when it is set; a placeholder inside a longer string cannot read a non-prefixed variable either |

After the seven runs: `diff -rq` of the real `modules/core/src` against the copy's printed nothing (exit 0), and no `.bak` or `.orig` file remained in the copy. This reproduces six of the domain-engineer's claimed revert-mutations (plus one new one), not all 20, and not the nine original config mutations from before the rework. **Not reproduced by the orchestrator:** the claims on NullScan, the F4 provenance-key mapping, the F3 node-ID grammars, the Percent canonical-encoding check, ORCID canonicalization, `fromEnvironment`, F16 and the F2 work-ID ties (about 13 of the agent's claims).

**7.4 Real repository untouched by the above.** `git status --short | grep -v '^??'` prints only ` M .gitignore`. The mutation runs wrote nothing under `/Users/ktran/Documents/GitHub/ScholarChain1`.

**7.5 Probe: JSON null in number and boolean fields (review round 2, finding 3).** A throwaway test, `NullPrimitiveProbeSpec`, was written in the scratch copy only (it is not in the repository). For each of the 19 fixture records it sets every number and boolean leaf, at any depth, to JSON null one at a time, calls `Contracts.read`, and prints the outcome. Result: `PROBE SUMMARY leaves=106 rejected=74 accepted=32 threw=0`. The 32 accepted leaves:

| Outcome after the read | Count | Fields |
|---|---|---|
| Optional field, `Some` became `None` (legitimate) | 7 | `WorkRecord.year`, `AuthorshipRecord.year`, `PublicationTeam.year`, `CoauthorPairCandidate.year`, `ResearcherMetrics.coreness`, `QueryPlan.constraints.yearFrom`, `QueryPlan.constraints.yearTo` |
| Non-optional field read as `0`, but it was already `0` (harmless here) | 4 | `AuthorMention.ordinal`, `WorkRecord.authors.0.ordinal`, `AuthorshipRecord.authorOrdinal`, `AnswerResponse.answer.researchers.0.bridgeMetric.value` |
| Non-optional confidence or score read as `0` | 6 | `CanonicalResearcher.identityConfidence` (0.97), `AuthorshipRecord.resolutionConfidence` (0.97), `MatchDecision.confidence` (0.99), `EvidenceItem.score` (0.842), `EvidenceBundle.graphEvidence.0.score` (1), `EvidenceBundle.semanticContext.0.score` (0.842) |
| Non-optional count or metric read as `0` | 8 | `ResearcherMetrics.publicationCount`, `.distinctCoauthorCount`, `.averageCoauthorsPerPaper`; and `AnswerResponse.answer.researchers.0.` `publicationCount`, `distinctCoauthorCount`, `weightedDegree`, `averageCoauthorsPerPaper`, `maximumCoauthorsOnOnePaper` |
| Non-optional boolean read as `false` (was `true`) | 7 | `QueryPlan.analysis.includeTeamSize`, `includeBridgeMetrics`, `includeCommunities`, `includePaths`; `QueryPlan.output.includeEvidence`, `includeScores`, `includeUncertainty` |

Conclusion: a JSON null in a non-optional number or boolean field is silently read as `0` or `false` and the record validates. The reviewer's scenario is real: `"confidence": null` gives a valid `MatchDecision` with confidence `0.0`. NullScan cannot see it because it runs after decoding. It is a defect for the domain-engineer, not only a test gap. The probe checked number and boolean leaves only; string, collection and map nulls are NullScan's scope and were not re-probed here.

## 8. After the final domain-engineer rework (review round 2 conditions; run by the orchestrator, no other agent running)

This section supersedes section 7 for `modules/core`. The `.gitignore` now has two added entries (`datasets/.cache/` and `__pycache__/`).

**8.1 `sbt -batch check` in the real repository.** Exit status `SBT_CHECK_EXIT=0`. Extract:

```text
[info] scalafmt: Checking 3 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
Test run org.scholarchain.core.StableIdsSpec finished: 0 failed, 0 ignored, 44 total
Test run org.scholarchain.core.LocaleSpec finished: 0 failed, 0 ignored, 5 total
Test run org.scholarchain.core.config.ConfigSchemaSpec finished: 0 failed, 0 ignored, 7 total
Test run org.scholarchain.core.config.ConfigLoaderSpec finished: 0 failed, 0 ignored, 13 total
Test run org.scholarchain.core.TimeWindowSpec finished: 0 failed, 0 ignored, 9 total
Test run org.scholarchain.core.ValidationSpec finished: 0 failed, 0 ignored, 206 total
Test run org.scholarchain.core.NullPrimitiveSpec finished: 0 failed, 0 ignored, 12 total
Test run org.scholarchain.core.PercentSpec finished: 0 failed, 0 ignored, 10 total
Test run org.scholarchain.core.NodeIdSpec finished: 0 failed, 0 ignored, 21 total
Test run org.scholarchain.core.PairOrderSpec finished: 0 failed, 0 ignored, 7 total
Test run org.scholarchain.core.CodecSpec finished: 0 failed, 0 ignored, 53 total
Test run org.scholarchain.core.DoiSpec finished: 0 failed, 0 ignored, 8 total
Test run org.scholarchain.core.config.ConfigResolverSpec finished: 0 failed, 0 ignored, 48 total
Test run org.scholarchain.core.ContractWireSpec finished: 0 failed, 0 ignored, 21 total
[info] Passed: Total 464, Failed 0, Errors 0, Passed 464
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 76 total
[info] Passed: Total 76, Failed 0, Errors 0, Passed 76
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

The per-suite counts equal the domain-engineer's report and sum to 464. The only tracked file modified in the repository is `.gitignore`.

**8.2 Clean-state gate.** The scratch copy was rebuilt from the current sources (no `.git`, no `target`, no `datasets/`, no agent-control directory; the copy's core sources were identical to the real ones, `diff -rq` exit 0), then `sbt -batch check` was run there. Exit status `CLEAN_COPY_CHECK_EXIT=0`. The two `modules/core` scalafmt lines cover 17 test and 23 main Scala files (40 in total). Core `Passed: Total 464, Failed 0`; meta-build `Passed: Total 76, Failed 0`. Dependencies came from the local cache, so this does not show a build with an empty dependency cache.

**8.3 Mutation checks on the new code (scratch copy only).** Same method as 7.3: one `sed` change to one source file in the copy, `sbt -batch core/test`, restore. The harness now labels the result: CAUGHT (tests failed), SURVIVED (all tests passed), or INVALID (the mutated code did not compile, which proves nothing).

Two first attempts were INVALID and are not counted: replacing `refusingNull(upickle.default.DoubleReader)` and the `IntReader` equivalent with the bare library reader gave a Scala type mismatch (`Compilation failed`). The harness at that time still printed "the tests caught it" for any non-zero exit, which was wrong for a compile error; it was corrected before the results below. Those two mutations were redone in a form that compiles (v2 rows).

| Mutation | Failed tests | First failing tests |
|---|---|---|
| R1: the `doi:` prefix is no longer stripped (`Doi.scala`) | 3 | StableIdsSpec: work ID: doi:, bare, and doi.org URL forms of a real OpenAlex DOI give one ID (decision D1); DoiSpec: a leading doi: prefix, in any case and after trimming, is stripped (decision D1) |
| R2: the `domains` hierarchy level removed from the topic grammar (`IdFormat.scala`) | 5 | NodeIdSpec: Topic accepts exactly its own kind of ID and no other kind's; every sample ID is a node ID of exactly one type, and edge IDs are of none |
| R5: `Percent` accepts Unicode hex digits again (`Percent.scala`) | 2 | PercentSpec: decode rejects hex digits that are not ASCII; a DOI with a non-ASCII percent digit or a lone surrogate is rejected |
| R3: the `Double` reader no longer refuses JSON null, v2 (`ScholarPickler.scala`) | 9 | ValidationSpec: CanonicalResearcher and AuthorshipRecord "JSON null in any top-level field never throws and never becomes a defaulted value" |
| R3: the `Int` reader no longer refuses JSON null, v2 (`ScholarPickler.scala`) | 6 | ValidationSpec: AuthorMention and AuthorshipRecord, same test |
| F4: a missing key under `provenance` is no longer mapped to MISSING_PROVENANCE (`Contracts.scala`) | 40 | ValidationSpec: AuthorMention and WorkRecord "JSON without a provenance key is rejected as MISSING_PROVENANCE" |
| NullScan disabled in `Contracts.read` and `write` (`Contracts.scala`) | 22 | ValidationSpec: AuthorMention and WorkRecord, "JSON null in any top-level field never throws and never becomes a defaulted value" |
| F3: match-decision ends no longer checked as node IDs (`Validator.scala`) | 1 | NodeIdSpec: match decision ends must be known node IDs |
| F12: a mention's ORCID need not be canonical (`Validator.scala`) | 2 | ValidationSpec: a mention's ORCID, when present, must be a valid iD; a mention's ORCID must be stored bare, upper-case, with a valid check digit |
| F16: the Long year check narrows to Int first (`TimeWindow.scala`) | 2 | ValidationSpec: a GRAPH edge year that overflows Int is rejected by the range check, not truncated to 2000; yearRange accepts a Long only inside the four-digit range |
| F5: `fromEnvironment` injects the wrong schema version (`ConfigLoader.scala`) | 5 | config.ConfigLoaderSpec: a complete environment alone builds the configuration, with no document and no parser; the optional references are optional in an environment-only configuration |

For all eleven rows sbt exited 1 with `Failed: Total 464, Failed N` (test failures). After the runs, `diff -rq` of the real `modules/core/src` against the copy's printed nothing (exit 0) and no `.bak` or `.orig` file remained.

**Correction after review round 3 (finding 3).** An earlier version of the next paragraph said the `Int` reader, NullScan, F4 mapping, F3 match-decision, F12 ORCID, F16 and `fromEnvironment` mutations "were not on the agent's round 3 list". That was true only of the agent's rework-2 list. All of them are in the agent's rework-1 revert table (`agent-reports/domain-engineer-rework-1-report.md`), so **every one of the eleven rows above is a second-party reproduction of a revert-mutation the domain-engineer had also run, not an independent probe.** What they add is that someone other than the author ran them, in a clean scratch copy, with a harness that distinguishes test failures from compile errors. The orchestrator also did not select the mutations independently of the agent's lists: it chose them from the claims the reviewer said were unreproduced.

Exact `sed` expressions for the two v2 rows, in `ScholarPickler.scala` of the scratch copy: `s/refusingNull\(upickle\.default\.DoubleReader\)/new Reader.Delegate[Any, Double](upickle.default.DoubleReader) {}/` and `s/refusingNull\(upickle\.default\.IntReader\)/new Reader.Delegate[Any, Int](upickle.default.IntReader) {}/`. Each replaces the null-refusing wrapper with a plain delegate that keeps the library's `visitNull`, which reads null as 0. The `Long` and `Boolean` overrides were not mutated (the reviewer reads them as covered by survey leaves such as provenance counters, `jointPublicationCount` and the `QueryAnalysis` booleans). `Float`, `Short` and `Byte` have no fixture leaf and are untested. The harness, `mutate-copy.sh`, is in the session scratchpad, not the repository; the earlier harness defect (any non-zero exit printed "caught") also existed during 7.3, but those rows record per-row failure counts and test names and are unaffected.

How independent these are, in short: not independent of the agent's own list (see the correction above). Still not reproduced by the orchestrator: the F2 work-ID ties, the F3 venue and institution grammar branches (only the topic `domains` branch and the match-decision ends were mutated), the F6 locale cases beyond the earlier slug mutation, the F8 boundary tests, the F17 redaction, and the R4 revert (which the agent ran itself).

## 9. After the documentation-only fixes (review round 3 conditions C1 and C3; run by the orchestrator)

The domain-engineer made scaladoc and comment edits only (report: `agent-reports/domain-engineer-rework-2-report.md`, addendum). Checks by the orchestrator:

- **Only comments changed.** The scratch copy still held the exact pre-edit code (it was restored after every mutation run and `diff -rq` had shown it identical to the repository). `diff -rq` of that snapshot against the repository's `modules/core/src` lists four files: `Contracts.scala`, `ScholarPickler.scala`, `StableIds.scala`, `WorkModel.scala`. `diff -ru` filtered for changed lines that are not comment lines (`*`, `/**`, `//`, `*/`) or blank printed nothing. 38 lines added and 5 removed. No test file changed. Limit: a changed blank line inside code would pass this filter, and the filter cannot prove the compiled output is identical; the unchanged test results are the second check.
- **`sbt -batch check`:** exit status `SBT_CHECK_EXIT=0`; `Passed: Total 464, Failed 0` (core), `Passed: Total 76, Failed 0` (meta-build), `Recorded passing gate`. The only tracked file modified in the repository is `.gitignore`.

This is the final state of the work: core 464 tests, meta-build 76 tests, validator 29 passed, 49 committable files under `datasets/`.

## 10. Not yet run

- Another `code-reviewer` round: the round 3 reviewer says none is needed unless the grammar or the reader override changes again (`reviews/review-phase3-round3.md`); neither changed afterwards. The gate says the reviewer verifies that no dataset license, identifier or source is invented; the reviewer has no web access and can check consistency only, so web verification of the licenses, URLs and sizes remains a human step.
- Any check of the manifest's licenses, URLs and checksums against official sources.
- The HOCON or YAML file reader for the configuration loader (blocked on a human approval record).
