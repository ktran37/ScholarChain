# P17-LATE-04c spark-engineer report (assembled by the orchestrator, 2026-11-28)

STATUS: DONE
OWNER: spark-engineer
WORK ORDER: P17-LATE-04c (`../work-orders/P17-LATE-04c-spark-engineer.md`). Local rerun of the `docs/graph-analytics.md` section 13 pipeline with the 63 real ORCID records (`--orcid-xml ../../datasets/.cache/orcid/real-2026-11-28/records/orcid-real-*.xml`, `--sv orcid=pub.orcid.org-v3.0-2026-11-28`), compared with the committed synthetic run; duplicate-DOI risk; privacy-checked committable files only.

FILES CREATED (all git-ignored, under `target/`; nothing tracked created or edited): run outputs `target/p17-late-04c/{synthetic,real}/p4-out/`, `{synthetic,real}/p4-jsonl/`, `resolve/run-260a4cac3ad126a8b4e5f4f89ca56bad/`, `logs/*.log`; `modules/spark/target/p17-late-04c/real-run/run-630387e105a651835929861de261bf21/`; `modules/spark/target/p17-late-04c/synthetic-run/run-81c4950dfd4019b1a9bbc8ceb8b51c26/`; 12 committable files (below), copied by the orchestrator to `../verification/p17-late-04/`.

COMMANDS RUN (repository root, `sbt -batch`, each after a 60 s quiet wait; nothing killed; each EXIT 0):
1. `hadoop/Test/runMain …PipelineDriver --local`, synthetic baseline, arguments as documented, output root `target/p17-late-04c/synthetic/p4-out`: run `run-b0a79192d40ed5333bdd078e11be8650` (same ID as the committed run).
2. The same with the real ORCID glob and version label, output root `target/p17-late-04c/real/p4-out`: run `run-41dcd1009c1dd90b6cfbde45177e0b26`.
3-4. `hadoop/Test/runMain …Phase4JsonlExport` for the real and synthetic runs.
5. `entityResolution/runMain …ResolveCli --queue modules/entity-resolution/review-queue/review-queue.jsonl --out-dir target/p17-late-04c/resolve`: run `run-260a4cac3ad126a8b4e5f4f89ca56bad`; decision counts identical to Phase 6 (identity 516/369/19/123/5, work 135/104/3/3/25).
6. `sparkAnalytics/Test/runMain …LocalRun`, real: `complete: …/run-630387e105a651835929861de261bf21`.
7. The same on the synthetic Hadoop run: `complete: …/run-81c4950dfd4019b1a9bbc8ceb8b51c26`.
8. Read-only counting (`python3 -I`, `gzcat`, `grep -c`, `shasum -a 256`), counts and field paths only.

TEST RESULTS: no test suite run (no source changed; work order forbids `sbt check`). Real Spark run: 110 graph invariants checked, 0 failures (the committed run had 109; current code adds one): no self-loop, positive weight, sum of degrees 2|E|, coreness within [0, degree], bridge record validity.

ORCID input (real run, from the counters): 63 records read (source-normalize INPUT_RECORDS 113 to 173); XML_MALFORMED 0, MISSING_KEY 0. 209 work-summaries rejected, all `BLANK_AUTHOR_NAME`, from 2 records whose name has no `family-name`. 4133 work-summaries, 3924 ORCID works assembled; after grouping by work ID 3394 ORCID works emitted (synthetic: 5). 18 ORCID work IDs shared with DBLP, OpenAlex or Crossref works, 5 newly cross-source. 74 employments with an organisation; Hadoop institutions 239 to 285 (+46), Institution nodes only, no edge attached. Venues 33 to 1085 (from journal titles). 29 ORCID works have no year.

| Counter (README "Where linkage is shown") | Committed `run-9e35908d` | Synthetic rerun `run-81c4950d` | Real ORCID `run-630387e1` |
|---|---|---|---|
| workIdsInSeveralSourceRecords (Hadoop CROSS_SOURCE_WORK) | 40 | 40 | 45 |
| enrichmentAuthors | 30 | 30 | 30 |
| authorsJoined | 8 | 8 | 8 |
| authorMentions MAPPED / total | 6/8 | 6/8 | 6/8 |
| affiliatedWith (affiliation edges) | 50 | 50 | 50 |
| hasTopic (topic links) | 120 | 120 | 120 |
| coauthor edges / edge-support | 360/370 | 360/370 | 360/370 |
| researchers | 205 | 205 | 3576 |
| positions UNLINKED | 37 | 37 | 3408 |
| positionsWithoutResolverKey | 5 | 5 | 3376 |
| works (selected) | 86 | 86 | 3457 |
| workLink/NONE | 28 | 28 | 3399 |
| components / singletons, 2010-2029 window | 36/12 | 36/12 | 2467/2443 |
| semantic summaries | 368 | 368 | 10423 |

Hadoop counters, synthetic to real: dblp-extract unchanged; source-normalize ACCEPTED 115 to 4034, CONFLICT 0 to 481, REJECTED 0 to 209, DOI_INVALID 4 to 0, WORKS_EMITTED 85 to 3474, MENTIONS_EMITTED 313 to 3702, AUTHOR_ENRICHMENT_EMITTED 30 to 30, WORK_TOPIC_LINKS_EMITTED 120 to 120; identifier-join IDENTIFIER_LINKS_EMITTED 121 to 142, CONFLICT 2 to 8; team-pair EMITTED_PAIRS 370 to 370, AUTHOR_PAPERS_EMITTED 220 to 3591; blocking MATCH_CANDIDATES_EMITTED 133 to 1,179,518, largest block 4 to 478 members.

Why (by reading `OrcidXmlLogic`, `WorkAssembler`, `LoaderEdgesJob`): each ORCID work-summary is a single-author work (the record owner), so it adds no coauthor pair; the ORCID parser emits no author enrichment and no topic links, so enrichment authors, joins, mapped mentions, affiliation and topic counts are unchanged; the resolver reads the committed review queue, which never saw the ORCID mentions, so each of the 3376 ORCID representative positions has no resolver key and becomes its own UNLINKED researcher node (one ORCID person can appear as up to hundreds of nodes); the only README linkage counter that changes is work IDs in several source records, 40 to 45 (5 ORCID DOIs match works already in the sample); the 21 extra Hadoop identifier links are not consumed by Spark identity (resolver links, 464 either way).

Duplicate-DOI risk (P17-LATE-04a): it happened. 450 works groups hold several work-summaries, 410 repeat a DOI; of 3924 ORCID work emissions, 530 collapse onto an existing work ID (474 within a record, 56 across records; 449 DOIs). 3924 − 530 = 3394 = WORKS_EMITTED; the conflicts stream holds exactly 449 `works` conflicts (plus 30 venue and 2 institution conflicts). `GroupResolver` keeps one per DOI and records the rest as CONFLICT, so no duplicate `orcid-work` records.

Baseline reproducibility: the synthetic Hadoop rerun reproduces `run-b0a79192…`; the synthetic Spark rerun has every count equal to `run-9e35908d` (new zero-valued counters only); its run ID and digests differ because the resolver tool is now `er-resolve/10` and records carry absolute paths from a new repository location (by reading).

Privacy check: against all 138 selected iDs (never printed): the 12 committable files have `grep -c -F -f ids` 0, `grep -ci orcid.org` 0, iD-shape regex 0; a word-bounded check against 174 name patterns from the 63 records found 0 hits. Not copied: the Hadoop `_run-manifest.json` (`sourceInputs[].path` holds 63 iDs in file names; `observed.largestBlockingGroup.blockKey` is name-derived), Hadoop `source-normalize/_job-manifest.json` (`inputs[].path`), the resolve `manifest.json` (one `knownLimits[]` word equals a name pattern; excluded to be safe). Instead `hadoop-job-counters.json` holds the job counters, config and observed sizes of both Hadoop runs without sourceInputs, the block key or sourceVersions.

Committable files and sha256: `hadoop-job-counters.json` cc470b79cd8784576afd1e0bc005aeb33dcb1b1f46abc6913d7033e01f27e569; `hadoop-real/blocking-_job-manifest.json` c450e81b462b664fbdcb338b28e47c74c05d87acc401e2214b66e0d76a64afa4; `hadoop-real/dblp-extract-_job-manifest.json` 1fbfdd5c64a6bbbdda74b9cdcdb9643aee9a2515a28e1734277a2e0e70ae5d13; `hadoop-real/identifier-join-_job-manifest.json` ec2071a99d439ae55ce0db9a231968a038b73b0d60d50043de72221ef5068b56; `hadoop-real/phase4-jsonl-export-manifest.json` 18c4bf8e4e61b7122b9c5a2d5400647d0999f63069b6ab7e2570e4f93c7889cc; `hadoop-real/team-pair-_job-manifest.json` af459d61c9f4caf5153c5ef3d9b825bc386debd29f03e5c8351ca79c4cecc3a3; `spark-real/_load-manifest.json` 46493504a94547fcb1df5cfc6d78c9fb779ce29ce642ef59e576fa63fa4337fa; `spark-real/_run-manifest.json` 6043061eed830605cf5b356f9f54c61f5e228b69e32c9d2f5d46debac7327d4b; `spark-real/_spark-metrics.json` 5ed4b747c69483622bb58d415d35144bb928f5df87b6b4df77cd1ed176b560c1; `spark-real/_table-digests.json` c0b8946a58b7f048b77074cb055f86e7fa9201aafdc5d43a7e3081d068f57037; `spark-synthetic-rerun/_run-manifest.json` d4d59ef0202a4a3eef01103216900a72dc96f7492434c7b331207af9daf78f75; `spark-synthetic-rerun/_table-digests.json` d4608a3dd9088bfeb4247917cbb9c3559047d60b964f33e9c4f6ed2567a4c9c8.

Provenance: real Spark run `run-630387e1…`, code `spark-analytics/1`, configHash equal to the committed run's; inputs Hadoop `run-41dcd100…` (dblp=2026-11-01, openalex=2026-11-04, crossref=2026-11-04, orcid=pub.orcid.org-v3.0-2026-11-28; ORCID cache combined sha256 `ed2f6c8b…`) and resolve `run-260a4cac…`.

ASSUMPTIONS: the synthetic reruns give a same-code baseline (local, inside the signed scope); ORCID-only figures are differences against that baseline; the duplicate-DOI and employment counts are the agent's re-derivation (the DOI collapse total matches the counter exactly; the institution estimate 47 to 49 against the observed +46); the version label containing `orcid.org` was omitted as a field.

RISKS: one surname|initial block key from the real run was printed once in the agent's own tool output (not in any committable file or this report); the ORCID owner mentions form one large name block (match candidates 133 to about 1.18 M for 63 records, growing quadratically with more records; hadoop-engineer's area); one ORCID person becomes many UNLINKED researcher nodes because the review queue was not regenerated, so the graph-size counters are inflated and must not be presented as better linkage; run logs and full outputs under `target/p17-late-04c/` hold real names and iDs (git-ignored; never commit). No hook or permission block.

MANUAL ACTION REQUIRED: the human decides whether to commit the 12 files and how README and `docs/graph-analytics.md` report this rerun.

BLOCKED-ON OWNER (optional): hadoop-engineer (blocking blow-up on single-owner ORCID mentions; the 2 records without `family-name`); entity-resolution-engineer (a review queue regenerated from the real-ORCID run, so ORCID owners resolve to one researcher).
