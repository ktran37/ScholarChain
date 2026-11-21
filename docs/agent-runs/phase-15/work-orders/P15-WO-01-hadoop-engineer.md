# P15-WO-01 (hadoop-engineer): write the Phase 4 JSON-lines export from the EMR run itself

Owner: hadoop-engineer. Paths: `modules/hadoop/**` only. Phase prompt: `docs/agent-runs/phase-15/prompt.md`.

## Problem (evidence)

- `docs/agent-runs/phase-14/human-gate.md`, Follow-ups: "nothing stages `curated/hadoop/<S>/<R>/phase4-jsonl/`; the workflow's Hadoop output location".
- The entity-resolution batch task reads `curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/` of the curated bucket (`modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala:47-48,604,634`, `S3Layout.curatedHadoopTable`) and exits 6 (REFUSED) when that folder or its `export-manifest.json` is absent (`scripts/README.md:169`).
- `Phase4JsonlExport` (`modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala`) is a separate local program over a finished run directory. On EMR, `PipelineDriver` runs as the only Hadoop step (`infra/terraform/modules/workflow/main.tf`, `HadoopStep`, main class `org.scholarchain.hadoop.PipelineDriver`), with `--output-root s3://<artifact bucket>/bounded-run/<env>/out/attempt-<n>` (`scripts/run-bounded-pipeline.sh:301-323`). Nothing runs the export there.
- Local evidence (2026-11-20, orchestrator): `PipelineDriver --local` plus `Phase4JsonlExport` on the committed samples ran clean, 5 jobs, export line counts equal to the job counters (`target/local-pipeline/20261120T175603Z/`).

## Do

1. Make the export producible in the same EMR step as the pipeline, through the Hadoop `FileSystem` API so `s3://` (EMRFS) and local paths both work. Your design call; two acceptable shapes: (a) a `PipelineDriver` option such as `--export-jsonl <dir>` that, after the run's `_SUCCESS` and run manifest are written, runs the existing export logic into `<dir>`; or (b) an option that writes it to a fixed location relative to the run. The output must be byte-identical to what `Phase4JsonlExport` writes for the same run directory today (same files, ordering, `export-manifest.json` `jsonl-export-v1`, written last), and its version string stays honest (bump `hadoop-jsonl-export/N` only if the output set or bytes change). The export must keep its existing safety: create-only target, nothing pre-existing overwritten or deleted, one invalid value fails the export.
2. Decide and document the output-location contract the workflow should use, so that infra-engineer (P15-WO-06) can wire it without guessing. State exactly: what `--output-root` the step should get, the resulting run directory, and the export path, so that the export lands at `curated/hadoop/<S>/<R>/phase4-jsonl/` in the CURATED bucket, where `<R>` is the Hadoop run ID that ER's `--run-id` takes. Say whether the whole Hadoop run directory should live under `curated/hadoop/<S>/<R>/` (and if so whether anything else reads the old `bounded-run/.../out/` location, for example the Spark step's inputs; grep `modules/spark/**` and `scripts/` read-only to check) or only the export.
3. Feature tests (module-local, under `modules/hadoop/src/test/**`): fail before, pass after. At least: the option produces the same bytes as the standalone export on the committed samples; a pre-existing non-empty target is refused with nothing written; a run without `_SUCCESS` is refused.
4. Report the counters a 10k/50k EMR run will need for Experiment A/B evidence (input records, output records, works, rejected records, map/reduce task counts, shuffle bytes) and whether each is already written to the run manifest; if one is missing from the manifest but present in the job counters, add it to the manifest only if that is a provenance addition, not an algorithm change, and say so.

## Do not

- No change to parsing, blocking, pair expansion or any other algorithm (Phase 15 rule: do not modify production algorithms). No AWS call, no network access. No edits outside `modules/hadoop/**`.
- Run sbt in the FOREGROUND only. Check `pgrep -f sbt-launch` first; an sbt running in a different folder is fine; do not start a second sbt in THIS folder. Finish with `sbt check` (repository definition of done; the SubagentStop hook enforces it) and paste the real summary lines.

## Report

The structured contract (STATUS ... NEXT GATE). Include the output-location contract from item 2 as a separate, copyable section titled "Contract for P15-WO-06".
