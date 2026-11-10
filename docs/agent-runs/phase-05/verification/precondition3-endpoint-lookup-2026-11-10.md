# Phase 5 precondition 3: candidate-recall endpoint lookup

Written for: the human approver and the code reviewer. Assembled by the orchestrator on 2026-11-10. Evidence only; this note makes no recall claim and no gate claim.

## Question

`verification/corrected-evaluation-report.md` section 4 recorded that the batch export was missing at least one endpoint for almost every labelled MATCH pair, leaving ONE evaluable pair across the batch, so candidate-generation recall was not measurable. The gate record carried a second, conflicting figure (47 evaluable of 186). This note establishes the cause and whether it is fixed.

## Cause

`CandidateRecallTool` resolves a queue endpoint reference `SOURCE:recordId#position` through a works lookup. Its documented default lookup is the Phase 4 WINNERS stream (`selected-works`), which holds ONE record per work ID: cross-source duplicates are collapsed by `GroupResolver` and the losers are recorded only in `conflicts`.

The review batch is built almost entirely of CROSS-SOURCE pairs (for example a DBLP record and an OpenAlex record for one DOI). For such a pair only one side survives into `selected-works`, so the other endpoint cannot be resolved and the pair gets no verdict. The tool already provides the remedy, the optional `--all-source-works` lookup (`er-candidate-recall/5`, P5-WO-30), but `Phase4JsonlExport` exported only three streams and never emitted the all-source `works` stream, so that flag had no producible input. Entity resolution cannot read SequenceFile (human decision 8 of 2026-11-06), so the JSON-lines export is the only route.

The earlier run was therefore not misconfigured. The input it needed did not exist.

## Change

Work order P5-WO-P3-EXPORT, `hadoop-engineer`: `Phase4JsonlExport` now exports a fourth file, `works.jsonl` (`Streams.Works`, `WorkRecord`). The three existing files stay byte-identical, proved by an additive test that exports one run with and without the new spec and compares bytes. Manifest schema stays `jsonl-export-v1`; the exporter version is bumped `hadoop-jsonl-export/1` -> `hadoop-jsonl-export/2`. `sbt check` exit 0; `Phase4JsonlExportSpec` 20 tests, 0 failed, with a captured fails-before run of 7 failures. The agent report is in `agent-reports/`.

## Commands run by the orchestrator (2026-11-10)

Scratch output outside committed data; `<S>` is the session scratchpad.

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local \
  --output-root <S>/p3-out --snapshot snapshot-2026-11-05 \
  --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"

sbt "hadoop/Test/runMain org.scholarchain.hadoop.Phase4JsonlExport \
  --run-dir <S>/p3-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 \
  --output <S>/p3-jsonl"
```

Pipeline: exit 0, 8 s, run ID `run-b0a79192d40ed5333bdd078e11be8650` (the same deterministic run ID as the documented 2026-11-06 run over the same committed samples).

Export: exit 0. Line counts and sha256 as printed by the tool:

| File | Lines | sha256 |
|---|---:|---|
| `selected-works.jsonl` | 86 | `864958fb720ad124241be1f768c2ce4a4c6c22e96f936c236700acadcc4abc86` |
| `match-candidates.jsonl` | 133 | `33f1d5438b12a2547e7b3033fe8d6a6b4537430ba70ca67ffb9363a3a2635ceb` |
| `pair-candidates.jsonl` | 370 | `44c084da41706ac51654d57c8e3d684ede991d0bd96c6118ac43bdd4438584b1` |
| `works.jsonl` | 158 | `a3cfca4a3237c94a7dfd421d2ad7fa4448673ed0d8af3cd091d12d6fbb2cb718` |

The 86 / 133 / 370 counts match the committed fixture. These sha256 values embed the local absolute `provenance.inputPath` and are reproducible only under the same scratch root (documented limitation of the export).

## Measurement

Label-independent check: resolve every endpoint reference in `modules/entity-resolution/review-queue/review-queue.jsonl` against each lookup by `(source, sourceRecordId)`. This measures the lookup only; it uses no label values and no split, so it is unaffected by which label set is official.

Distinct queue endpoint references: **464**.

| Lookup | Endpoints resolved | Missing |
|---|---|---|
| `selected-works.jsonl` (winners; the old default) | **184 / 464 — 39.7%** | 280 (dblp 150, openalex 126, crossref 4) |
| `works.jsonl` (ALL-SOURCE; the new file) | **464 / 464 — 100%** | **0** |

Lookup sizes: 86 distinct `(source, sourceRecordId)` in the winners stream, 158 in the all-source stream.

## Conclusion

The cause is confirmed and the obstacle is removed. Under the winners lookup 60.3% of endpoints could not be resolved, which matches the reported collapse to roughly one evaluable pair. Under the all-source lookup every endpoint resolves, so candidate-generation recall is now measurable on this batch.

## What this note does NOT establish

- **No recall figure.** Recall needs labels and a frozen split, and the two numbers on record (1 evaluable pair, 47 of 186) are not reconciled by this note. Reconciling them requires one `candidate-recall` run with `--all-source-works` against the official label set, which is an open human decision (see the label-set item in the gate record).
- No precision, recall or F1 claim, and no change to any metric already on record.
- The committed fixture `modules/entity-resolution/src/test/resources/phase4-sample/` still holds a three-file `hadoop-jsonl-export/1` export with no `works.jsonl`, so `--all-source-works` cannot yet be exercised from the committed fixture. Refreshing it is `entity-resolution-engineer`'s, reported by `hadoop-engineer` as BLOCKED-ON OWNER.
- `docs/entity-resolution.md:509` still describes a three-file export (`documentation-engineer`).
- Nothing here was run on a cluster or on AWS. No label was created or changed.
