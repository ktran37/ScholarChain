# P17-LATE-04c spark-engineer: local linkage rerun with the real ORCID subset

Issued by the orchestrator on 2026-11-28 after the approved ORCID fetch (`../human-gate-orcid-real-subset.md`, signed; the human ran it once; it stopped on the 4 MiB per-response cap at request 64 with 63 records written; the human chose to use the 63). Branch `orcid-real-subset`.

## Goal

Show the integrated pipeline processing a real third enrichment source: rerun locally the committed-sample pipeline of `docs/graph-analytics.md` section 13 (the run behind README "Where linkage is shown", Hadoop run `run-b0a79192…`, Spark manifest `run-9e35908d…`), with the real ORCID records in place of the three synthetic ones, and compare the counters with the committed synthetic run. Covered by the signed record: one local linkage rerun with the cache as `--orcid-xml`, outputs under git-ignored `target/`. Not covered: EMR, S3, any AWS call.

## Required

1. Run, from the repository root and with new output roots under `target/p17-late-04c/` (or `modules/*/target/p17-late-04c/`, git-ignored), the section 13 commands exactly as documented except:
   - `--orcid-xml ../../datasets/.cache/orcid/real-2026-11-28/records/orcid-real-*.xml` (adjust the relative prefix to how the command resolves paths; the documented one is relative to `modules/hadoop`), and `--sv orcid=pub.orcid.org-v3.0-2026-11-28`;
   - every other input, flag and config as in the documented run.
   Step 1 is `hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local ...`, then `Phase4JsonlExport`, then `entityResolution/runMain ...ResolveCli` (as documented; it reads the committed review queue), then step 2 `sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun ...`. You may run another module's documented `runMain`; you edit nothing outside `modules/spark/**` (and nothing at all is required to be edited).
2. Report, from the run manifests and counters: the ORCID records read, parsed, rejected (with reasons), the ORCID works and employments emitted, and every linkage counter that the README "Where linkage is shown" cites (work IDs in several source records, enrichment authors joined, author mentions mapped, affiliation edges, topic links), for the new run side by side with the committed synthetic run (`docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_run-manifest.json` and the Hadoop counters it cites). State which counters changed and why, by reading, not guessing. Note the risk from P17-LATE-04a that one works group can carry several work-summaries (possible duplicate `orcid-work` records with the same DOI) and report whether it happened.
3. **Privacy.** The outputs contain real names and iDs. Copy to `modules/spark/target/p17-late-04c/committable/` only the run manifests and counter files, and for each one show by a grep for the 63 iDs (read them from `datasets/.cache/orcid/real-2026-11-28/selection.json`, never print them) and for `orcid.org` that it holds no ORCID iD and no name. If a manifest holds iDs or names, do not copy it; report which field. Print no iD and no name in your report or logs.
4. Only one sbt at a time: wait until no sbt process has run for 60 s (`pgrep -f "[s]bt-launch|[F]orkMain"`) before each sbt command; never kill a process. No `sbt check`, no AWS, no commit.

End with the standard report contract: the exact commands, run IDs, exit codes, the counter comparison table, the privacy check result, and the committable file list with sha256.
