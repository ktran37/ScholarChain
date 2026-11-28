# P17-WO-10b deploy-engineer: release manifest, second pass (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE
OWNER: deploy-engineer
WORK ORDER: P17-WO-10b, second pass over `releases/release-manifest.json` and `releases/README.md`: `tests.final`, full image digests and plan sha256. Nothing was deployed, no script was run, no AWS call was made.

FILES CREATED: none

FILES MODIFIED (both were rewritten whole with Write, because I have no Edit tool):
- releases/release-manifest.json (now 674 lines, 70207 bytes)
- releases/README.md

What changed in the manifest:
- **`tests.final`** has three separate parts; every part names its sources.

| Part | Exit | Result | Seconds |
|---|---|---|---|
| attempt 1 | 1 | FAILED: nine totals, sum 4850, passed 4847, failed 1, skipped 2 | 3685 |
| attempt 2 | 0 | ten totals in log order: Total 4977, Passed 4975, Failed 0, Skipped 2 | 1751 |
| `scripts/check.sh` | 0 | 13 steps PASSED, seconds per step, plus its own sbt totals | 2408 |

  - Attempt 1 names the failing test (`org.scholarchain.spark.RepairR2Spec` F3, 75.774 s, 30 s limit). The sleep is labelled "likely, NOT proven", with its limits. The label says that attempt 2 does not replace attempt 1.
- **New `recordedApplies`**: the 14 rows of `deployment-digests.tsv`. It states that the orchestrator saved the file, read-only, from the local deployment records.
- **Abbreviated digests replaced**: `lastDeployed` (c7886db), `measured.B` (3bdbe31), `Cr2` (9c58624), `B4Diagnostic` (0e4f441).
- **"not recorded" closed**: `measured.A` image digests (a5be899), and `fullDigests` of `lastDeployed` and of `measured.B`.
- **Added beyond the order's list**: `artifactChecksums.phase17FinalTestEvidence` (sha256 of the p17-wo-09 `EVIDENCE-SHA256SUMS`, from the P17-WO-09 report), and `recordedApplies.notInTheList`. The latter names six signed deploy records with no TSV row: 02871ee, a65e9df, 0f7a9e8, 3b59a0c, 8758b71, a41ad5c. I did not check why.
- `constitution` is unchanged (amendment B PROPOSED, not applied).

COMMANDS RUN (all read-only; exit 0 unless noted):
- `git status --short` (twice), `git rev-parse HEAD` (b84f7bac9633dadbd28f7cabd5bde0875b7ed2dd)
- `ls` and `ls -R` on evidence folders
- `cat` on p17-wo-09 files; `head` and `tail` on the sbt logs; `wc`
- `grep` on evidence, on `scripts/deploy.sh` and on my two files. The home-path and 12-digit greps found no match (grep exit 1).
- `grep … | sort | uniq` and `grep … | sort | uniq -u` on the hashes
- `cat … | jq -c …` on the manifest. One call failed with exit 1, "(eval):1: no matches found" (the shell expanded an unquoted `[]`; not a guard block). I repeated it with quotes.

TEST RESULTS: not run. The order forbids scripts. Test values were copied from the P17-WO-09 evidence.

VALIDATION RESULTS:
- `jq` parses the manifest (28 top-level keys). Exits read back as [1,0,0] and the attempt 2 total as 4977.
- Every 64-hex value of the TSV is in the manifest (`uniq -u` over both files showed no TSV hash on its own). The 14 commit SHAs and 14 finish times agree with the TSV in row order.
- I compared the 64-hex list before and after the rewrite by eye: no old value is missing. I did not diff the other text of the rewritten file, because the file is untracked.
- The sums of attempt 1, attempt 2 and the step seconds (2408) were added by hand. They agree with the P17-WO-09 report and the log.
- Where the manifest held both, TSV plan sha256 values equal those from the signed records (54260c8, 9c58624, a5be899, 3bdbe31, 0e4f441, c7886db, dbd4633).
- No home path and no standalone 12-digit number in either file. The account appears only as `********8009`. I did not run a separate secret-pattern scan.
- Of the links in `releases/README.md`, three targets were checked with `ls` and two more appear in `git status`. No link checker was run.
- No checksum was recomputed; the orchestrator does that.

REMAINING "not recorded" (27 fields, grouped as in `notRecorded`):
1. `lastDeployed.plan.planRecordInRepository` and `planLogInRepository`
2. `lastDeployed.images.digestResolvedByRunningTasks`
3. `lastDeployed.taskDefinitions`: entity-resolution, embedding, embedding-worker
4. `lastDeployed.apply.resourceCounts`
5. `lastDeployed.smokeTest.result`
6. `lastDeployed.rollback.result`
7. `lastDeployed.lastApplyOfAnyKind.planRecordInRepository`
8. `measured.A.jars.services`
9. `measured.B.jars.services`
10. `finalState.cleanups[0].inventoryBefore` and `cleanups[1].inventoryBefore`
11. `localPackage.causeOfTheDifference`
12. `datasets.sources.dblp.sha256OfFullFile`
13. `runs.A` and `runs.B` `stages.loader.loaderRunId`
14. `runs.Cr2.vectorsWritten`
15. `models.language.providerSideBuild` and `models.embedding.providerSideBuild`
16. `artifactChecksums.phase17Evidence.sha256` and `artifactChecksums.documents.sha256`
17. `tests.baseline.sbtTestTotals`
18. `tests.phase16.freshCloneSbtCleanCheck.projectOfEachTotal`
19. `tests.final.attempt2.projectOfEachTotal` (new: the log lines name no project)

REMAINING abbreviated values:
1. `release.notTheLastDeployedCode.commits` (45b644d, c4e6530, a7ac013, dbd4633). These are commit IDs, not digests, so I kept them as ordered.
2. `lastDeployed.jars.services` (`d7420472...`). The TSV holds no jar hash.

ASSUMPTIONS:
1. The TSV equals the local deployment records. I read nothing under `target/`.
2. Both digests are registry side: TSV header for services; `scripts/deploy.sh:434-441` and `:483-490` for both.
3. The attempt 1 and 2 command line and the sleep analysis come from the P17-WO-09 report. That 30 s is munit's default is that report's inference; the manifest says so.
4. Line citations to tracked files are at b84f7ba. `README.md` is being changed by P17-WO-11, so `README.md:276` and `:452` are valid at b84f7ba only; the manifest says so in `conventions`.

RISKS:
- No hook or permission block in this run.
- The whole-file rewrite is the main risk; recomputing the checksums and a quick read will catch an unintended text change.
- The tree is dirty (this phase's uncommitted files). Nothing was deployed, so the clean-tree precondition does not apply.
- `aws-api` MCP did not connect; it was not needed.

MANUAL ACTION REQUIRED: human, set the final submitted commit and the tag. Orchestrator, recompute all file checksums (order item 5).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator checksum recheck, code-reviewer re-check of condition C2, then the human Phase 17 gate. I do not pass my own gate.
