STATUS: DONE

OWNER: entity-resolution-engineer

WORK ORDER: P13B-ER1-REPAIR-01 (review round 9, R9-02..R9-04). Three items:
- (1) a synthetic test that the endpoint keys are equal on the queue-line path (`Intake.readQueue`) and the Phase 4 export path (`Phase4Intake`), with a DBLP side and an OpenAlex or Crossref side, plus the optional counts-only run of the real firewall over phase4-sample;
- (2) a statement in `ResolveCli` (scaladoc and usage) and in the README that the CLI adjudicator path accepts test doubles only, and a test that pins it;
- (3) two comment corrections.

Limits: $0, no network, no model call, no held-out evaluation, no metric, no label file read.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/EndpointKeyAgreementSpec.scala (7 tests)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/ResolveCliDoublesOnlySpec.scala (4 tests)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudicate/Adjudication.scala: new `Doubles.Names = Vector("none","double:abstain","double:threshold")` and scaladoc on `byName`. The `byName` logic is unchanged.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/ResolveCli.scala:
  - The scaladoc usage line now says TEST DOUBLES ONLY, and a new "Adjudicator scope" paragraph says the path is not firewalled and a real provider must come through `BoundedAdjudicator.firewalled`.
  - New `val AdjudicatorScope` and `def adjudicatorUsageError`.
  - A refused `--adjudicator` now prints `usage error: <reason>. <AdjudicatorScope>`. The exit code is still 2.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/README.md: two new bullets under "Production adjudication firewall" (the CLI is doubles-only; endpoint-key agreement), and a note on the "Run it" usage line.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/AdjudicationFirewallSpec.scala: header comment only (R9-04). It now lists the real queue side data of one HELD_OUT and one CALIBRATION pair (never printed, only met by a double that must get 0 calls), the real phase4-sample export (no adjudicator), and the synthetic fixtures.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/SplitV7Cli.scala: doc reference `firewall.FirewallArtifact.derive` changed to `review.FirewallArtifact.derive` (R9-04).

COMMANDS RUN (exit status):
- Read the work order, the round-9 review, and the ER sources and specs: n/a.
- grep, ls, find, git status/diff --stat (read-only): 0. One `ls` of a missing test directory: 1.
- grep -o on phase4-sample/selected-works.jsonl, to see the work-ID format of the OpenAlex and Crossref records (field names and IDs only, no label data): 0.
- sed -i (2 mechanical edits in my two new spec files): 0.
- `sbt -batch entityResolution/scalafmtAll entityResolution/test`, first run: 1. Scalafmt reported "unclosed comment": the scaladoc text `conf/fx/*` opened a nested comment. I fixed the text.
- `sbt -batch entityResolution/scalafmtAll entityResolution/test`, second run: 0.
- `sbt -batch check`: 0.

TEST RESULTS:
- `sbt -batch entityResolution/scalafmtAll entityResolution/test`: "[info] Passed: Total 814, Failed 0, Errors 0, Passed 813, Skipped 1", "[success] Total time: 318 s", exit 0.
  - Before this change ER was 803 with 1 skipped. The 11 new tests are EndpointKeyAgreementSpec 7/7 and ResolveCliDoublesOnlySpec 4/4.
- `sbt -batch check`: started 11:30:38, "[success] Total time: 1419 s (0:23:39.0), completed Nov 18, 2026, 11:54:19 AM", exit 0.
  - Totals: 977 / 69 / 203 / 299 / 101 / 321 / 814 (813 passed, 1 skipped) / 398 / 1284, all with Failed 0.
  - "httpClientFence: passed"; VersionLedgerSpec 127/127; "[info] Recorded passing gate: .../.claude/.last-test-run"; "[exited with code 0]".
  - All my edits were made before 11:25.
- Counts-only output of the real firewall (from both runs): `[counts-only] phase4-sample: candidatePairs=82 coauthorPairs=370 endpointKeyMatches: candidate CALIBRATION=1 HELD_OUT=1; coauthor CALIBRATION=0 HELD_OUT=0; gateRefused=1`.
  - What it shows: rule 2 does match real Phase 4 export pairs against gold endpoint keys (2 of 82 candidate pairs). The gate refuses exactly the one HELD_OUT match. No Phase 4 pair ID is a gold pair ID, so only rule 2 can protect this path.
  - It does not show that every gold pair would be caught: most gold pairs are not in this 82-pair sample.

VALIDATION RESULTS:
- Endpoint-key agreement (R9-02), all synthetic:
  - DBLP vs OpenAlex and DBLP vs Crossref (RESEARCHER_IDENTITY), and DBLP vs Crossref (WORK): keys equal on both paths.
  - The OpenAlex and Crossref export records carry DOI work IDs, as the real export does, so the core mention IDs differ from the view IDs and the agreement is not trivial.
  - Also equal: the swapped orientation, and a URL-prefixed OpenAlex record ID.
  - Non-vacuous: another position, source or task gives another key.
  - A synthetic firewall built from the queue-path key refuses the Phase 4 pair. Its `mc-v1:` pair ID passes rule 1; `admitPairs` refuses it.
- Doubles-only pin (R9-03):
  - `Doubles.byName` accepts exactly `Doubles.Names`. Each accepted name gives None or an AbstainDouble/ThresholdDouble whose `describe` starts with `TEST_DOUBLE:`.
  - More than 100 provider names, case/whitespace near-misses and other double names are all refused.
  - `ResolveCli.exec` returns 2 and writes nothing for provider:anthropic, anthropic, bedrock, claude and double:scripted, with and without `--llm-policy-override`.
- IndependenceSpec passes, so the new matching-side text does not refer to the review package.
- `git status --short` shows no change to the frozen manifest, the approval record, `review-queue/`, or the constitutional files.

ASSUMPTIONS:
1. "Usage" in R9-03 means the scaladoc usage block. There is no separate usage text, so I also made the refused-adjudicator stderr line end with the scope statement. The test pins the text and the exit code, but does not capture stderr.
2. Running the real firewall over the committed phase4-sample and printing per-partition match counts is the optional item the work order allows. It is not a held-out evaluation and not a metric: no label, no model, and no pair ID, key or text is printed. The test asserts at least one match; on this sample there are 2.
3. The synthetic queue sides follow `review-queue-v1` as `Intake.readQueue` reads it. The synthetic Phase 4 records follow the real export's ID conventions (DOI work IDs for OpenAlex and Crossref; I checked the field form only in phase4-sample).

RISKS:
- Process deviations:
  - The first sbt run was started in the background by mistake; it failed fast on scalafmt.
  - The second sbt run was moved to the background by the harness after 180 s.
  - I ran `sbt check` in the background on purpose, because a full check takes about 24 minutes, more than the 10-minute foreground limit.
  - Only one sbt process ran at any time, and I waited for each to finish.
- Earlier specs print to the test log, as before this change: SplitV7 dry-run stratum counts by label category, from test fixtures, and the approval-record verification lines. I saw these lines while tailing the log. I added no such print.
- No guard or permission block happened. No Bash command contained "secret", "credentials" or ".key".

MANUAL ACTION REQUIRED: none for this work order. The two new spec files are untracked and need to be staged by path at the commit step, together with the existing untracked ER1 files (R9-07).

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: a short code-reviewer re-check of R9-02..R9-04. Then B8 (test-engineer, including the R9-06 mutants), the final `sbt check` of record for the combined tree, and the Part B human gate.
