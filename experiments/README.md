# Phase 15 experiment package (experiments/, load-tests/)

Owner: experiment-engineer (P15-WO-07, P15-WO-07a). Status: offline design for the human's manifest review. Nothing here has run against AWS. Every figure is a bound or a plan, not a result.

The human's decisions of 2026-11-20 ("Apply all recommendations") are applied here:
- C scales 0 -> 1 -> 0.
- The human runs every `run-experiment.sh --execute`.
- A and B run as four stage runs each.
- E is an ablation.
- D's cost cap is $3.00.
- A 2-3 h live demo block runs at the end of the experiment day, with a 30% reserve.
- `queryset.json` is committed.
- Raw output stays in `target/`, and the redacted copy is committed.
- Snapshots: A `snapshot-2026-11-20`, B `snapshot-2026-11-25`.

## Layout

| Path | What it is |
|---|---|
| `p15-a1-hadoop-10k` … `p15-a4-loader-10k`, `p15-b1-hadoop-50k` … `p15-b4-loader-50k` | A and B: four stage manifests each, ONE experiment per letter. |
| `p15-c-embedding-backlog`, `p15-f-failure-recovery`, `p15-e-retrieval-modes`, `p15-d-query-load` | C, F, E and D manifests, plus their committed inputs: `chunks.jsonl` (real DBLP titles and years only, no author names) and `queryset.json` (38 questions, CC0 DBLP author names). |
| `pipeline/stage_run.py` | One stage of A or B through its approved script, then the read-only collector (`collect_pipeline.py`). |
| `pipeline/next_record.py` | Offline, between stages: prints the record lines for the next stage. It writes nothing and never writes a record. |
| `pipeline/combine_stages.py` | Offline: the four stage outputs become one experiment report, with the chain and the one-experiment rule checked. |
| `embedding/` | C (`backlog.py`) and F (`failure.py`). The only direct AWS write is SQS SendMessageBatch. |
| `retrieval/modes.py`, `retrieval/build_queryset.py` | E: the ablation plus the frozen Phase 16 capture; the deterministic query-set builder. |
| `../load-tests/query_load.py` | D: 1/5/10/20 clients, caps 20/40/60/80 (200 in all), cost stop rule. Collector /2 (P15-WO-37): a baseline sample of the API service before the first level, samples at each level's start and end, scaling activities counted inside the window [start - 5 min, end + 5 min] from the baseline's desired count (review P15-WO-32-33 F3/C3). /3 (P15-WO-37a): the window counts from the baseline sample's time (earlier activities listed as pre-baseline), underivable kinds counted (`kindNotRecorded`); a query settles at its explain counters only when every model call succeeded in one attempt, else at the worst case (`lib/sc_query.py` experiment-query/2, models-v4 "Cost ledger"), and the model_call log lines' `estimatedCostUsd` are summed (`modelCostUsdFromCallLog`). E (modes.py /5) does the same. |
| `p15-e-retrieval-modes-r1`, `p15-d-query-load-r1` | E and D on A's data (B was not run; P15-WO-37). The originals were never run and stay unchanged. `p15-e-retrieval-modes-r1/queryset.json` is rule `experiment-queryset/4` over A's staged DBLP extract and enrichment samples: 24 named-researcher questions (2 smoke controls, 14 coauthor, 8 connection; one window each; every name SAFE: its surname occurs once in A's data), 4 title questions (expected to abstain), 8 unsupported (abstention by design). E-r1 serves A's Spark run (`--served-run-from` A4-r5-r2) and records the capped vector subset (`--vector-cap-from` A4-r5-r1: 1,000 of 28,976). D-r1: 1/3/5/10 clients, caps 10/24/40/80 (154). |
| `p15-e-retrieval-modes-r2` | E to run (P15-WO-37c; E-r1 is not run): rule `experiment-queryset/5` = rule /4's 36 questions plus 6 title questions (v01-v06) whose work has a paper-abstract vector of A's run, from the human's read-only listing `target/experiments/vector-listing-paper-abstract-v1.json` (sha256 `b40e8031…9384c`, pinned, not committed); the derived work IDs are in `loaded-work-ids.json`. 42 queries, model budget 0.66, cost bound 0.68 (3 worst-case settles tolerated). |
| `p17-g-elasticity`, `../load-tests/elasticity_load.py` | G (P17-RD-WO-01, Phase 17 redeploy plan step 14, design D3): makes both runtime ECS services scale out and back in. Baseline 3 min, burst 10 min, low 20 min, collection 5 min. API load paced (6, 240 over 4 threads, 10 per minute) of evidence reads, explain reads and Idempotency-Key replays (no workflow: `modules/services` QueryService.scala:252-262, :292, :711-731); graph load closed loop 2, 4, 8 clients under one 40 per second pacer. At most 12 real queries (D's cost gate, budget 0.60 USD, plus a standing worst-case reservation for the one replay that could be unconfirmed, rule `experiment-replay-guard/1`). Stop rules `experiment-elasticity-stop/1` end the burst. `queryset.json` from `build_queryset.py` (rule `experiment-queryset-p17g/1`, Phase 7 fixture). Tests `tests/test_p17g_elasticity.py`, fake `tests/fakes/curl_elasticity`, mutants M340-M360. Derived tables and plots (P17-RD-WO-05): `derive/derive_g.py` (rule `experiment-derive-g/1`, offline, standard library, create-only) writes `tasks.csv`/`tasks.svg` (desired and running tasks of `services` and `graph`, phase boundaries, each Successful scaling activity in the run window), `per-minute.csv`/`latency.svg`, `phases.csv`, `cpu.csv`/`cpu.svg` (ECS CPU Average with the graph service's 60 % target, `infra/terraform/envs/course/course.tfvars:46`), `checks.json` (the derived numbers beside `summary.json` and `counters.json`; a difference is reported, never adjusted) and `SOURCES.json` (inputs and their sha256, rule, counters). Command: `python3 -I experiments/derive/derive_g.py --raw target/experiments/p17-g-elasticity-r1/raw-run-01 --out target/derived-g/p17-g-elasticity-r1 --run-record target/experiments/p17-g-elasticity-r1/20261129T112545Z/run-record.json` (the same for `p17-g-elasticity`, run record `20261129T104955Z`). Derived output: the successful retry r1 in [`../docs/agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/`](../docs/agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/), the failed attempt 1 (every request HTTP 401, run status FAILED) in [`../docs/agent-runs/phase-17/verification/derived/p17-g-elasticity/`](../docs/agent-runs/phase-17/verification/derived/p17-g-elasticity/) (copied there from `target/derived-g/` by the orchestrator after review). Tests `tests/test_p17g_derive.py`, mutants M370-M388. |
| `derive/derive_tables.py`, `derive/redact_raw.py` | Derived CSV and SVG (rule `experiment-derive/4`, P15-WO-57, P15-WO-59); the committed redacted form of a raw output. |
| `derive/derive_all.py`, `derive/final-runs.json`, `derive/derived_output.py` | The whole derived set of the final runs in one command, from the committed run list (rule `experiment-derive-all/3`); the shared UTC and account-masking rule `experiment-derived-output/1` (P15-WO-55, P15-WO-57, P15-WO-59). |
| `lib/`, `tests/` | Shared library; offline tests and fakes. Run `tests/run_tests.sh --mutants`. |

## Rules the code enforces

- Each command runs only under `scripts/run-experiment.sh`.
- Raw files are create-only and read-only once written. `SHA256SUMS` is written once, failed runs are sealed and kept, and `counters.json` carries `totalQueries` in every outcome.
- AWS calls are read-only by allowlist, each with a 120 s timeout, never retried, and journalled. There are two exceptions:
  - SQS SendMessageBatch (C, F) under the submitter profile, sent once.
  - The approved scripts (`run-bounded-pipeline.sh`, `run-batch-task.sh`) under their own records.
- Query caps hold exactly (permit before send). D and E pass curl a header-file path; they never read the token.
- A value missing from the raw data is reported as `not recorded`, never 0.
- A and B are one experiment each. `stage_run.py` refuses a stage when any of these holds:
  - the previous stage did not SUCCEED, or its raw files fail `SHA256SUMS`, or its run record disagrees;
  - snapshot, attempt or capacity differ from the previous stage;
  - anything outside `docs/agent-runs/` changed since the previous stage's commit;
  - a Terraform output the stage reads differs;
  - the batch record does not quote the dry run's task-definition and command-sha256.
  - hadoop, checked first and from local files only (P15-WO-40b): the attempt was already used. The Hadoop output root `bounded-run/course/out/attempt-<n>/` (`scripts/run-bounded-pipeline.sh:490`) is keyed by the attempt ONLY, not by snapshot or experiment, and the script refuses a non-empty one. So the stage refuses when a hadoop `stage-result.json` under `target/experiments/*/raw-run-*/` whose script started (window recorded; any experiment, snapshot or status) or a claim `build/bounded-run-report/claims/course/*/attempt-<n>.json` records the same attempt. `next_record.py` makes the same check before it prints a hadoop record. The script's S3 check stays the authority (a deleted `target/` or `build/` hides local evidence). Rule: every Hadoop stage of every experiment takes an attempt no earlier Hadoop stage used; A used 1-5, B1 used 6 (P15-WO-40c: its claim was written before start-execution) and 7 (P15-WO-44: SUCCEEDED, superseded by the chain rule after the P15-WO-43 ER fix), B uses 8.
  - hadoop with `--hadoop-max-candidates-per-member K` above 0 (P15-WO-40; the Hadoop job's per-member candidate cap, P15-WO-38/39): the stage record does not quote `hadoop-max-candidates-per-member: K`, or (live run) `scripts/run-bounded-pipeline.sh` does not name the flag, or the Terraform output `emr_bounds.execution_timeout_seconds` is not 8940 (P15-WO-39's state machine not deployed; refused before any AWS call). After the run, the Hadoop `_run-manifest.json` must record `ruleVersions.blocking` `hadoop-blocking/2+blocking-candidate-cap/1` and `config.maxCandidatesPerMember` K, else the stage is FAILED (`candidateCapCheck` in `stage-result.json`; P15-WO-40a). The flag belongs to the hadoop stage only. With K = 0 (the default) nothing is passed, so the script's command line is A's; `stage-result.json` records `hadoopMaxCandidatesPerMember`.
- Run IDs come only from this chain's own recorded outputs; none is typed during a run, and none is "the only run under the snapshot" (review P15-WO-07-16 finding 1):
  - Hadoop: the stage's `run-summary.json`;
  - ER: the ER task's own `batch_run` summary, whose provenance `runId` is this chain's Hadoop run, then a `head-object` of its `manifest.json`;
  - Spark: the complete run under the snapshot whose `_run-manifest.json` lists this chain's Hadoop AND ER run IDs as inputs. 0 or more than 1 match refuses.
- Staged inputs must not change between stages (finding 2b):
  - each EMR stage records `run-summary.json` `inputs.checksumsSha256` (P15-WO-16a);
  - every later stage first re-reads each recorded key's S3 SHA-256 (read-only `head-object --checksum-mode ENABLED`) and refuses on any difference;
  - a read that fails (exit code not 0, or output that is not a JSON object) is refused as "N staged input(s) could not be read (first: <key>; <stderr head>); refusing", never as a change, and is listed under `unreadable` in `stages/<stage>/input-checksum-check.json` (with `read`, the count of reads that succeeded); a differing checksum is still refused as "changed" and listed under `differences` (`experiment-pipeline/4`, P15-WO-53). Before /4, B4-r1's 16 reads that failed on an expired session were reported as 16 changed inputs; its committed evidence keeps that form;
  - a live EMR stage refuses while the approved script does not record the field yet;
  - Spark runtime (P15-WO-25, `experiment-pipeline/3`): the spark stage's `inputs.checksumsSha256` must contain at least one staged Spark-runtime object under `bounded-run/course/inputs/spark-runtime/` (Apache Spark 3.5.9 for Scala 2.13, P15-WO-24; matched by prefix, the key names are the script's). Otherwise the stage is FAILED after the run. `stage-result.json` records them as `sparkRuntimeChecksums` (and each EMR stage's own map as `stageInputChecksums`). They are merged into `inputChecksums`, so the loader stage re-reads them. A live hadoop or spark stage refuses before anything runs while `scripts/run-bounded-pipeline.sh` does not name `spark-runtime/`, because the chain's spark stage would refuse later and no change is allowed between stages. A's attempt-3 restart (`p15-a1..a4-*-r3`) is committed together with P15-WO-24 before A1-r3. A's attempt-4 restart (`p15-a1..a4-*-r4`, `--attempt 4`, records `human-gate-{pipeline,batch}-p15-a-{hadoop,er,spark,loader}-r4.md`; P15-WO-27, after A3-r3 FAILED with Wrong FS in PassThrough.copyFile, Export.scala:457, fixed by P15-WO-26) is committed together with that fix before A1-r4. A's attempt-5 restart (`p15-a1..a4-*-r5`, `--attempt 5`, records `human-gate-{pipeline,batch}-p15-a-{hadoop,er,spark,loader}-r5.md`; P15-WO-33, after A3-r4 FAILED with ClassNotFoundException DirectFileOutputCommitter, LoaderExport.scala:262, fixed by P15-WO-32 in `infra/terraform`) is committed together with that fix and the P15-WO-33 collector fixes before A1-r5.
- Task-definition ARNs are among the Terraform outputs compared between stages (finding 14).
- The 10,000-vector cap is checked before each run (finding 4; `lib/sc_vectors.py`):
  - The check counts vectors already written by the recorded loader, C and F runs. Raw outputs under `target/experiments/` and the committed redacted copies are both counted, each run once.
  - Redacted copies come in two layouts, and both are read (`experiment-vector-ledger/3`, P15-WO-53): flat, the files directly in `docs/agent-runs/phase-15/verification/experiments/<id>/` (A, C, D, E, F), and nested, one `<id>/raw-run-NN/` per raw run (B). A missing raw dir named by a run record is excused only by its own copy: the flat `<id>/`, or the nested `<id>/raw-run-NN/` with the same `raw-run-NN`.
  - A count that was not recorded is replaced by the run's upper bound.
  - C and F refuse if that count plus their own maximum passes 10,000.
  - A loader stage passes `--vector-cap` (the run's vector total over all passes; storage-loader/12, rule `vector-cap-v1`, P15-WO-15/18) together with `--max-vectors` (the per-pass budget, at least the cap). The effective cap is min(manifest cap: A 1,000, B 8,397 (8,600 before P15-WO-40); 10,000 - counted).
  - A resume of the same Spark run reuses the cap pinned by its earlier pass, and the passes of one Spark run count once in the ledger.
  - `next_record.py` prints the effective cap for the record, and `stage_run.py` refuses if the record quotes another.
  - The collectors read `vectorCap` (absent means no cap, never 0) and `vectorsWithheldByCap` from the loader's `batch_run` counters.
  - C's retry `p15-c-embedding-backlog-r3` (P15-WO-33) writes up to 300 new keys (the run ID follows the experiment ID), so C-r2 and C-r3 count 300 each: A 1,000 + C-r2 300 + C-r3 300 + F 3 = 1,603 before B, and B's loader cap becomes min(8,600, 10,000 - 1,603) = 8,397. P15-WO-40 sets B's manifests to that value (`--vector-cap 8397`, `--loader-max-vectors 8397`), so A + C + F + B = 10,000; a later vector-writing run can only lower the effective cap.
- C and F collect the worker's runs from its generic `batch_run` line of family `embedding` (`embedding/common.py` experiment-embedding-collect/2, term filter `"batch_run"` as for ER and the loader, the family checked by the parser; `lib/sc_summarize.py` experiment-worker-runs/2): counters from `counters`, `stoppedBy` from `provenance.stoppedBy`; a run with empty counters (an exit before the worker ran) is listed with its detail and left out of the totals. Scaling activities are counted only inside the collection window, ordered by parsed time, with `from` derived from the previous `to` and seeded by the baseline desired count (experiment-scaling-events/2). When both are recorded, C fails only when messages are missing (written + alreadyStored < accepted) or written > accepted; a sum above accepted (redelivery) is reported as `sumAboveAccepted`, not failed. C prints a `::fail::` line with the failing values before exit 3 (experiment-embedding-backlog/2).
- Test-only override variables (fake tools, redirected roots) are refused in a live run (finding 3). They are honoured only with `SC_EXPERIMENT_OFFLINE_TEST=1` and the fake region `xx-offline-1`. `combine_stages.py` and `redact_raw.py` flag a run that used them.
- Every AWS read is on a (service, operation) allowlist. Every call names its profile with `--profile`, and other `AWS_*` variables are removed for the call (finding 11).
- A crash after an approved script ran is labelled FAILED, never SUCCEEDED, and the stage is always sealed (finding 6). SIGTERM from the runner's timeout also seals (finding 8).

## Raw output and the committed form (D15, R1)

Raw output goes to `target/experiments/<id>/raw-run-01`. `target/` is gitignored, so the next clean-tree check passes. After each run, the orchestrator (or the human) writes the committed form:

```bash
python3 -I experiments/derive/redact_raw.py --raw target/experiments/<id>/raw-run-01 \
  --runner-dir target/experiments/<id>/<UTC> --out docs/agent-runs/phase-15/verification/experiments/<id>/
```

What the redactor does:
- It redacts identifiers IN CONTEXT only: the account ID inside an ARN, an AWS URL, an ECR host or an account key, plus hostnames, IPv4 addresses, access-key IDs, bearer tokens and e-mail addresses.
- Rule `experiment-redact/3` (P15-WO-33): an account key also matches with JSON-escaped quotes (the `\"account\"` field of an ECS event `message`), and every other run of exactly the 12 digits of an account ID found in context anywhere in the run is replaced too (a longer digit run is kept). A known account ID that is a bare JSON number fails the value check, so a human looks.
- Every number and every timestamp is kept byte for byte. The tool checks this for each file and records the result in `REDACTION-INDEX.json`.
- `UNREDACTED-SHA256SUMS` holds the sha256 of every unredacted raw file.
- gzip step logs are listed with their sha256; their decompressed copies are redacted and committed.
- `--no-raw-sums` (P15-WO-55; explicit, never the default) is for a raw directory that has NO `SHA256SUMS` because the runner was cut off before it sealed it (C attempt 1, `target/experiments/p15-c-embedding-backlog/raw-run-01`). The sha256 of every regular file under `--raw` is computed at redaction time, and `REDACTION-INDEX.json` records `rawSha256Sums`: "raw SHA256SUMS absent (runner cut off); sums computed at redaction time". Every value check is unchanged. The mode refuses a raw directory that has a `SHA256SUMS`, a symlink under `--raw`, an `--out` inside `--raw`, and a raw file that changes during the run. Without the flag, a missing `SHA256SUMS` stops the tool as before.

```bash
python3 -I experiments/derive/redact_raw.py --raw target/experiments/p15-c-embedding-backlog/raw-run-01 \
  --runner-dir target/experiments/p15-c-embedding-backlog/20261121T175656Z --no-raw-sums \
  --out docs/agent-runs/phase-15/verification/experiments/p15-c-embedding-backlog/raw-run-01/
```

Experiment raw output is redacted ONLY by `experiments/derive/redact_raw.py` (finding 12). Do not pass it through `scripts/archive-evidence.sh`: its bare `\b[0-9]{12}\b` rule also rewrites 12-digit metric values such as `MB_MILLIS_MAPS` (shown in `tests/test_redact.py`). infra-engineer makes that script refuse experiment raw output (P15-WO-16a).

Value checks per file:
- an IPv4-like value with no address word before it is replaced but fails the check, so a human looks at it;
- numeric strings in JSON must stay equal, except account-key values;
- `REDACTION-INDEX.json` records the raw directory relative to the repository (finding 9).

Commit rule (finding 13): after every record and every redaction, commit (by path, under `docs/agent-runs/`) before the next stage. `run-experiment.sh` needs a clean tree, and `stage_run.py` allows changes between stages only under `docs/agent-runs/`.

## Derived tables and plots (P15-WO-55)

One command regenerates the whole derived set of the final runs from raw data, into a NEW directory:

```bash
python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out target/derived/<new dir>
```

- The runs come from the committed list `derive/final-runs.json`: combined A (A1-r5, A2-r5, A3-r5, A4-r5-r2) and combined B attempt 8 (B1 raw-run-04, B2 raw-run-02, B3 raw-run-01, B4-r3 raw-run-01), and `derive_tables.py` for A1-r5, A3-r5, B1 raw-run-03 and raw-run-04, B3, C-r3, C-r2, F, D-r1 and E-r2.
- Each price passed to `combine_stages.py` is quoted in the list (`argsSources`) from the manifest line that states it, and `derive_all.py` refuses args that are not exactly the quoted ones: A `--emr-node-usd-per-hour 0.193` (A1-r5 manifest line 33) and `--er-task-usd-per-hour 0.06586` (A2-r5 line 33); B `--er-task-usd-per-hour 0.24132` (B2 manifest line 52) and `--loader-task-usd-per-hour 0.12672` (B4-r3 line 33, the 2 vCPU / 16 GB loader of P15-WO-39a). The remaining defaults are named in `defaultsUsed` (A's loader 0.0283: the A4 manifest states no loader price; B's EMR 0.193 per node, equal to the B manifests' EC2 0.154 + EMR 0.039).
- Every file in `INDEX.json` carries its run status (`runStatus`, from the run record; for a combined summary, per stage directory), and each run's `provenance.json` holds its `runRecord`, so a copied run folder shows on its own that the run FAILED. FAILED runs are derived and labelled, not dropped. `runSelection` in the list (copied into `INDEX.json`) names every attempt NOT in the set (C attempt 1, A3-r3/r4, the earlier A attempts, B1 raw-run-01/02, B2 raw-run-01, B4, B4-r1, B4-r2, the B4 diagnostic and rerun passes, and the never-run D/E originals) and where each is recorded.
- `derive_tables.py` (rule `experiment-derive/4`) writes `timeline.csv`/`.svg` (C, F), `levels.csv`, `levels-latency.svg` (end-to-end p50/p95/p99 by clients) and `levels-throughput.svg` (D), `modes.csv`, `answers.csv` and `modes.svg` (E; summary v1-v3), `capacity.csv`/`.svg` (A, B: requested or running, provisioned, running instances over time), `emr-metrics.csv`/`.svg` (A, B: EMR pending work, P15-WO-57; below), `emr-cpu.csv`/`.svg` (A, B: EC2 CPU per EMR instance from the post-run collection, P15-WO-59; below) and `provenance.json`.
- EMR pending work (P15-WO-57, rule `experiment-derive/3`): from each EMR run's raw `emr/<hadoop|spark>/cloudwatch-emr-metrics.json` (CloudWatch `GetMetricData` output, 14 labels), `emr-metrics.csv` has one row per label and timestamp (`cluster,label,at,atRaw,value`; `at` in UTC). Every label is written; `provenance.json` (`emrMetrics`) lists every label with its point count, 0 included (for example TaskNodesPending), its status code, its maximum and the first UTC time of that maximum. `emr-metrics.svg` draws, per cluster on one shared UTC time axis, pending work (ContainerPending, AppsPending, CoreNodesPending, TaskNodesPending), capacity (TotalUnitsRequested, TotalUnitsRunning, CoreNodesRunning) and YARN memory available; a label with no points is named in the legend as "(0 points)". A repeated label, Timestamps and Values that do not pair, or a timestamp without a zone is refused. The experiment-derive/2 outputs keep their bytes; `provenance.json` changes only in `deriveVersion`, except for the five EMR runs, whose `provenance.json` also lists the new outputs, the metrics input and `emrMetrics`, and names `emr-metrics.csv` in `timezone`. `final-runs.json` names `expectOutputs` for the five EMR runs, and `derive_all.py` (rule `experiment-derive-all/2`) refuses a run whose expected outputs are not written, or a `provenance.json` whose `deriveVersion` is not `rules.derive`. No run was added.
- EMR EC2 CPU (P15-WO-59, rule `experiment-derive/4`; `derive_all.py` rule `experiment-derive-all/3`): the run-time collector queried only `AWS/ElasticMapReduce`, which has no CPU metric, so EC2 `CPUUtilization` was collected AFTER the runs, read-only, into `docs/agent-runs/phase-15/verification/post-run/emr-ec2-cpu/` (`collection.json` states `collectedAfterRun: true` and `collectedAtUtc`; `SHA256SUMS`; per run `request.json`, `response.json`, `stderr.txt`). `final-runs.json` names that run directory as `postRunDir` for the five EMR runs, and `derive_tables.py --post-run <dir>` writes `emr-cpu.csv` (`cluster,instanceId,role,stat,at,atRaw,value`; one row per instance, stat and point, every point written, `at` in UTC) and `emr-cpu.svg` (CPU percent over UTC time per cluster; legend: role, instance id, stat; one colour per instance, Average solid, Maximum dashed; notes: collected after the run, and the resolution). The role (MASTER or CORE) is the `InstanceFleetType` of the instance's fleet in the raw `emr/<cluster>/list-instances.json` and `list-instance-fleets.json`. `provenance.json` (`emrCpu`) records the four post-run inputs' sha256 (checked against the collection's `SHA256SUMS`), `collectedAfterRun`, `collectedAtUtc`, the resolution note (basic monitoring: 5-minute points although Period 60 was requested), that timestamps are period starts, the requested window and per instance and stat the point count, maximum, first UTC time of the maximum, status code and requested period. Refused with exit 2 and nothing written: a post-run input missing from or differing from the collection's sums; `collectedAfterRun` not true, a `collectedAtUtc` not in UTC, or the run not in `collection.json` `runs`; an instance in the response that is not in `list-instances.json` or the reverse (both lists are named); a role not resolvable; a label missing, repeated or not `<instance id> Average|Maximum`, or an instance without both stats; request and response labels that differ; Timestamps and Values that do not pair; a repeated timestamp; a value that is not a finite number (NaN, Infinity, `1e400`, strings, booleans, null; review finding 3 of P15-WO-57 for this input); a `NextToken`. Repair 1 (P15-WO-59 review) also refuses, with exit 2: a series `StatusCode` other than `Complete`; a query whose Namespace is not `AWS/EC2`, whose MetricName is not `CPUUtilization`, or whose Label names another instance than its `InstanceId` dimension (or repeats); an integer too large for a float; a non-empty `stderr.txt`; a role other than MASTER or CORE; a malformed `SHA256SUMS` line; and an input whose top level or `MetricStat` is not an object. Files the collection lists besides the four inputs (for example `build_requests.py`) are not inputs and do not cause a refusal. `provenance.json` (`emrCpu.timestamps`, `observedPointSpacingSeconds`) and the SVG note state that a CloudWatch timestamp is the START of its period (300 s apart here, 5-minute periods), so a peak time is the start of a 5-minute period. `INDEX.json` gives `emr-cpu.csv`, `emr-cpu.svg` and the run's `provenance.json` both sources (raw and post-run) and a `postRunSource` marked `collectedAfterRun: true` with `collectedAtUtc`; the step lists the post-run directory as a second source, and `postRunCollections` lists the collection. The experiment-derive/3 outputs keep their bytes; `provenance.json` changes only in `deriveVersion`, except for the five EMR runs, whose `provenance.json` also lists the new outputs, the role inputs and `emrCpu`, and names `emr-cpu.csv` in `timezone`.
- Every timestamp in derived output is UTC (`...Z`); `capacity.csv`, `emr-metrics.csv` and `emr-cpu.csv` keep the raw value in `atRaw`. A timestamp without a zone is refused.
- Every derived file, the combined summaries included (`combine_stages.py` rule `experiment-combine/2`), masks the AWS account ID as `<ACCOUNT-ID>` with `redact_raw.py`'s account patterns plus known IDs, and a check fails closed if an account ID remains (`derive_all.py` also sweeps every output with the IDs known from every listed raw directory).
- `INDEX.json` lists every file with its sha256, size and source run(s), each step's command and exit code, and the sha256 of the list and of every tool; `SHA256SUMS` covers every file. The same list, tools and raw data give identical bytes (`diff -r` two outputs). An output without `INDEX.json` is incomplete.

## Who runs what, in order

Deploy-engineer runs `scripts/deploy.sh` and `scripts/smoke-test.sh` (guard allowlist). The HUMAN runs every `scripts/run-experiment.sh --execute`, in their own terminal, with their own credentials:
- write profile: `scholarchain-tf`;
- reads: `scholarchain-readonly`;
- SQS sends: `scholarchain-embedding-submitter`, which assumes the submitter role from the human's admin profile (`source_profile = scholarchain`, role `AccountFullAccessRole`). The role's trust allows only that admin role and has no MFA condition, because `aws login` sessions never carry `aws:MultiFactorAuthPresent` (human-approved security change, 2026-11-21; Terraform by infra-engineer).

Every experiment record is `docs/agent-runs/phase-15/human-gate-experiment-<id>.md` with these keys:
- `approval: experiment`
- `experiment-id`
- `manifest`
- `manifest-sha256` (of the HEAD blob)
- `git-sha`
- `max-cost-usd` >= `costBoundUsd`

`python3 -I experiments/pipeline/next_record.py --manifest <manifest>` prints these keys and the stage record's lines. Dry run first, then the same command with `--execute`:

```bash
scripts/run-experiment.sh --manifest experiments/<id>/manifest.json \
  --approval-record docs/agent-runs/phase-15/human-gate-experiment-<id>.md            # dry run
scripts/run-experiment.sh --manifest experiments/<id>/manifest.json \
  --approval-record docs/agent-runs/phase-15/human-gate-experiment-<id>.md --execute  # the human
```

| # | Step | Who | Stage record (besides the experiment record) | Signed when |
|---|---|---|---|---|
| 0 | `scripts/deploy.sh …`, `scripts/smoke-test.sh --env course` | deploy-engineer | `human-gate-deploy-*` | before the day |
| 0 | `scripts/stage-dblp-prefix.sh --env course --file datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml --object dblp-2026-11-01-head-496732.xml` (and B's `head-4340672`); upload the jars, DTD, bootstrap, samples and Spark config documents (infra README step 5, P15-WO-16) | human | `human-gate-stage-p15-a.md`, `-b.md` (`approval: stage-input`) | before A |
| 1 | `p15-a1-hadoop-10k` | human | `human-gate-pipeline-p15-a-hadoop.md` (`approval: bounded-pipeline-run`, engine workflow, capacity fixed, max-instances 2, max-minutes 60) | before A1 |
| 2 | `p15-a2-er-10k` | human | `human-gate-batch-p15-a-er.md` (`approval: batch-task`; task-definition and command-sha256 from `next_record.py`) | after A1 |
| 3 | `p15-a3-spark-10k` | human | `human-gate-pipeline-p15-a-spark.md` | after A2 |
| 4 | `p15-a4-loader-10k` | human | `human-gate-batch-p15-a-loader.md` | after A3 |
| 5 | `p15-c-embedding-backlog` | human | none | after A |
| 6 | `p15-f-failure-recovery` | human | none | after C has scaled to 0 |
| 7 | `p15-b1` … `p15-b4` as A, capacity managed, max-instances 3. The orchestrator first compares A's ER input mix with `verification/er-heap-sweep/` and re-sets B's cost bounds (new B manifests and signatures if they change). P15-WO-40 updated the never-run B1-B4 in place (no B record or raw output existed): B1 passes `--hadoop-max-candidates-per-member 5` (a policy deviation the human re-approves; B1's record must quote `hadoop-max-candidates-per-member: 5`, which `next_record.py` prints), `--pipeline-max-minutes 150` on B1 and B3 (P15-WO-39: execution worst case 8,940 s, `HARD_MAX_MINUTES` 150; the records need `max-minutes` >= 150), `--vector-cap 8397`, cost bounds 0.76 + 0.60 + 0.99 + 4.01 = 6.36 USD (EMR at the server-side cluster lifetime of each path, 4,500 s and 5,880 s x 0.6050 USD per cluster-hour; arithmetic in each manifest's `stageCostBoundScope`); `combine_stages.py` for B takes `--er-task-usd-per-hour 0.24132`. P15-WO-40b updated B1-B4 in place again to `--attempt 6`: B1 at attempt 1 (`target/experiments/p15-b1-hadoop-50k/raw-run-01`, runner dir `20261122T052541Z`, kept and labelled FAILED) was refused by the script before any AWS write because A1 had used the attempt-keyed output root `out/attempt-1/` (A used 1-5). No B stage had succeeded. B1 now writes `raw-run-02`, and B2's `--previous` is that directory. P15-WO-40c updated B1-B4 in place again to `--attempt 7`: B1 at attempt 6 (`raw-run-02`, runner dir `20261122T055022Z`, kept and labelled FAILED) started execution `course-snapshot-2026-11-25-a6-20261122T055025Z`, which failed at the EMR `CreateClusterManaged` state (an infrastructure defect in the managed cluster definition, fixed in P15-WO-42); no cluster and no output, but the script's attempt-6 claim was written before start-execution, so attempt 6 is used. B1 now writes `raw-run-03`, and B2's `--previous` is that directory. The B manifests state the capacity neutrally (managed capacity, up to 3 nodes); the fleet layout is P15-WO-42's. P15-WO-44 updated B1-B4 in place again to `--attempt 8`: B1 at attempt 7 (`raw-run-03`, runner dir `20261122T063838Z`, cluster `j-07305501IRSX64LOOR87`, Hadoop run `run-7a83e0dad331461d1d7c784e9f91b3b4`) SUCCEEDED, but B2 at attempt 7 (`target/experiments/p15-b2-er-50k/raw-run-01`, runner dir `20261122T070735Z`, kept and labelled FAILED) was refused: the ER task `entity-resolution:12` exited 6 with `in-memory resolution failed: NegativeArraySizeException` (a JDK 17 UTF-8 encoding Int overflow, fixed in P15-WO-43, commit `3bdbe31`, deployed as `entity-resolution:13` and `loader:13`; Hadoop and Spark jars unchanged). Code outside `docs/agent-runs/` changed after B1 ran, so the chain rule refuses to continue B (human decision "Fix ER, restart B"). B1 now writes `raw-run-04`, B2 writes `raw-run-02` with `--previous` B1's `raw-run-04`, and B3's `--previous` is B2's `raw-run-02`; B3 and B4 never ran and keep `raw-run-01`. Every earlier raw folder is kept. | human | `human-gate-pipeline-p15-b-hadoop.md`, `-batch-p15-b-er.md`, `-pipeline-p15-b-spark.md`, `-batch-p15-b-loader.md` | each after the previous stage |
| 8 | `p15-e-retrieval-modes`, with `SC_API_AUTH_HEADER_FILE` (on A's data instead: `p15-e-retrieval-modes-r2`, after A4-r5-r2; E-r1 is not run) | human | none (the experiment record signs the query set's sha256) | after B4 |
| 9 | `p15-d-query-load`, with `SC_API_AUTH_HEADER_FILE` (on A's data instead: `p15-d-query-load-r1`) | human | none | after E; start D-r1 at least 10 minutes after E-r2 ends (E's window ends 5 min after its last query, D's starts 5 min before its first), so the collection windows ([start - 5 min, end + 5 min]) and their model_call lines do not overlap (P15-WO-37b) |
| 10 | `combine_stages.py` for A and B; `redact_raw.py` for every run; derived tables | orchestrator, offline | none | after each run |
| 11 | Live demo block (checklist below), recorded and narrated | human | none | end of the day |
| 12 | Inventory before cleanup: `scripts/cleanup.sh --env course` (list mode, read-only) and `aws resourcegroupstaggingapi get-resources --region us-east-1 --profile scholarchain-readonly`; both outputs saved | human | none | after the demo |
| 13 | Commit the grading evidence: redacted experiment copies, combined reports, the inventory before cleanup and the demo video link | orchestrator (stage by path) and human | `commit.txt` by the human | before cleanup |
| 14 | `scripts/cleanup.sh --env course --execute --approval-record docs/agent-runs/phase-15/human-gate-cleanup-course-<date>.md` | human | `human-gate-cleanup-*` (destroy count from list mode) | that evening |
| 15 | Inventory after cleanup (the same two commands), plus an explanation of every retained resource; committed | human, then the orchestrator | none | after cleanup |

Retained after cleanup (to be explained one by one in the inventory record):
- the hand-made `ScholarChainReadOnly` role, its attachment and its inline policy `ScholarChainPlanReadS3Vectors` (cleanup.sh `KEEP_ADDRESSES`);
- the local Terraform state (no resources);
- the local copies of `evidence/` and `log-exports/` under `target/cleanup/<run>/preserved/`;
- KMS keys in their pending-deletion window and Secrets Manager entries in their recovery window, if Terraform schedules them;
- anything else the inventory shows, each with its reason.

## Retry procedure (A and B)

A failed stage is kept and labelled, never rerun under the same manifest. A rerun gets:
- a new retry manifest `experiments/<stage id>-r<N>/manifest.json` (for example `p15-a3-spark-10k-r2`);
- the outputDir `target/experiments/<stage id>-r<N>/raw-run-01`;
- new signatures.

Retry-manifest rule (`stage_run.py` `RETRY_FREE_FLAGS`, `RETRY_SUFFIX_RE`, `retry_rule_problems`; review final finding 1, P15-WO-07c review findings 1 and 4). Between the previous stage's commit and HEAD, the only change allowed outside `docs/agent-runs/` is an ADDED `experiments/<stage id>-r<N>/manifest.json` that meets all of these:
- it belongs to the same experiment;
- it is compared with the CANONICAL stage manifest `<stage id>` only, which must be unchanged. So a second retry (`-r3`) of the same stage is accepted the same way as the first;
- its command equals the canonical command (same `--experiment` and `--stage`), except `--previous`, `--previous-id`, `--spark-attempt` and `--record` and their values;
- Region, cost, wall-clock and query bounds are unchanged;
- its `outputDir` is new and of the form `target/experiments/<its id>/raw-run-NN` (`OUT_RE`), the form the vector ledger scans.

The ledger also counts the outputDir of every runner run record, whatever its form.

Example: a committed `p15-a3-spark-10k-r2` (`--spark-attempt 2`, its own record) and `p15-a4-loader-10k-r2` (`--previous` = A3-r2's output) are accepted. A modified, deleted or renamed file, any other added file, or a retry manifest that changes anything else refuses the stage.

Vector-ledger inputs live under `target/`, so do not run `sbt clean` on the experiment day (review final finding 3c). If a run record names a raw output that is gone and has no committed redacted copy, the ledger refuses. A `sbt clean` that removes the run records together with the raw dirs is caught only by the committed redacted copies (the commit rule above). Loading is governed by `modules/storage/.../load/RunOrder.scala:45-70` (`mayLoad`):
- a run may follow the current run when it IS that run (a resume);
- otherwise its snapshot date must be strictly later;
- a different run of the same snapshot date is refused permanently ("runs of one snapshot cannot be ordered").

The graph uses this rule against the high-water mark (`GraphWriter.scala:101-116` `mayWrite`, set when a loader starts writing the graph), and the active-run pointer uses it against the active run (`ActiveRun.scala:84`).

| Stage that failed | What restarts | Attempt or label | Why |
|---|---|---|---|
| A1 (Hadoop) | A1-A4, all with `--attempt 2` and new outputDirs. Commit all four A retry manifests (A1-A4 with `--attempt 2`) together BEFORE the A1 rerun: `--attempt` is not a free flag, so a retry manifest added after the A1 rerun is refused by the retry rule. The same holds for B (B1-B4). | same snapshot | Nothing is loaded yet. The attempt-claim ledger refuses attempt 1 again, a new attempt gives a new Hadoop run ID, and the old partial export stays (human cleanup). |
| A2 (ER) | A2 only (new manifest, `--previous` still A1's output) | same | The rerun's ER run ID is read from its own `batch_run` summary in its own window. If the ER task refuses because its create-only output already exists, restart from A1 with `--attempt 2`. |
| A3 (Spark) | A3 only, with `--spark-attempt 2` | same | The Spark run directory is create-only; a new Spark attempt gives a new run ID. If two complete Spark runs of this chain exist, the stage refuses and the human decides; a new snapshot is the clean way. |
| A4 (loader) | A4 only, same Spark run (a resume) | same | `mayLoad` accepts the same run ID (`RunOrder.scala:51`), and the RunLedger resumes and skips completed batches. Wait for the 900 s lease if the failed loader did not release it. The rerun keeps the run's pinned `--vector-cap`, and the two passes count once in the vector ledger. |
| A4 after a different Spark run already started writing the graph | A1-A4 under a NEW snapshot label strictly between A's and B's (for example `snapshot-2026-11-21`) | new label | A second run of `snapshot-2026-11-20` is refused permanently (`RunOrder.scala:55-59`). This must happen before B4 loads: once `snapshot-2026-11-25` is loaded, every A label is older and refused (`RunOrder.scala:60-64`). |
| B, any stage | as A | labels after `snapshot-2026-11-25` for a full rerun after B's graph write | same rules |

C and F retries (not stage chains; `stage_run.py`'s retry rule does not apply). A failed run is kept and labelled, and `scripts/run-experiment.sh` refuses a non-empty outputDir. So a retry is an ADDED manifest `experiments/<id>-r<N>/manifest.json` with the canonical command and bounds unchanged and the outputDir `target/experiments/<id>-r<N>/raw-run-01`. Commit it with the A or B retry set: once a chain's first stage has run, any change outside `docs/agent-runs/` refuses its next stage. `p15-c-embedding-backlog-r2` (P15-WO-27) retries C attempt 1, which sent 0 of 300 (every `send-message-batch` exited 252, ParamValidation, `file:///dev/stdin`). Vector ledger `/2` counts a C run that left no `summary.json` as `--count` minus the entries of the journalled sends that the CLI refused before any request (exit 252 and ParamValidation in both `sent.jsonl` and the paired `aws-calls.jsonl` line), so attempt 1 counts 0.

Line citations in the B4 retry manifests (`p15-b4-loader-50k-r1`, `-r2`, `-r3`) are frozen with the manifests and are checked by `tests/test_wo53.py` (P15-WO-53), at the commit that added each manifest and in the working tree. Still current: `RunOrder.scala:45-64`, `RunOrder.scala:51`, `scripts/run-experiment.sh:141`. Wrong when written: r1's `LoadModel.scala:511` (the cited text was at 517). Right when written but moved by the P15-WO-48 and P15-WO-50 storage edits: `LoadModel.scala:517`, `LoadModel.scala:582-583`, `RunLoader.scala:1571-1588`, `RunLoader.scala:1571-1623`, `RunLoader.scala:1617`, `RunLoader.scala:2404-2416`. Right when written, and the behaviour it describes was removed by P15-WO-53: `stage_run.py:513-516` (a failed read counted as a difference). The test's docstring lists where each moved text was at 45b644d; the working-tree check finds them by content, so a later line move (P15-WO-54 moved several again while this was written) does not break it, while a citation listed as current that moves does.

## Live window (one day)

| Slot | Step | Typical | Bound |
|---|---|---|---|
| 08:00 | deploy and smoke | 1.5 h | - |
| 09:30 | A1-A4 (four runs, three signatures in between) | 2 h | 4,800 + 2,700 + 4,800 + 2,700 s |
| 11:30 | C | 0.4 h | 3,600 s |
| 12:00 | F | 0.6 h | 3,600 s |
| 12:45 | B1-B4 | 2.5 h | 4,800 + 3,600 + 4,800 + 3,600 s |
| 15:15 | E | 0.5 h | 5,400 s |
| 15:45 | D | 1 h | 7,200 s |
| 17:00 | live demo block (recorded) | 2.5 h | 3 h |
| 19:30 | inventory before, evidence commit, signed cleanup, inventory after | 1 h | - |

The plan is 11.5 h of stack-up time with idle at $2.30, matching `docs/agent-runs/phase-15/drafts/budget-plan.md` section 3. The stop rule (budget plan section 5.4) pauses the remaining experiments and tears down if the window passes 13 h.

The per-run wall-clock bounds add up to about 15 h of worst cases. So the stop rule, not the per-run bounds, is what limits the day: before each run the human checks that the run's bound fits in the time left before 13 h, and stops otherwise.

## Live demo block (README "Demonstration requirements")

Items 11-16 and 18-22 are shown live, recorded and narrated.
- The `curl` commands use `-H @"$SC_API_AUTH_HEADER_FILE"`, and `BASE` is the CloudFront URL from `terraform output -raw cloudfront_url`.
- Never use `curl -v` or `--trace` while recording: they print the request headers, the bearer token included.
- The demo issues at most about 10 API queries (about $0.05, from the reserve).

| Slot | Item | Command or console page | Expected result |
|---|---|---|---|
| 0:00-0:10 | 18 Deployed-resource evidence | `terraform -chdir=infra/terraform/envs/course output` (human); `target/deployments/<run>/deployment.json`; ECS console (cluster `scholarchain-course`) | Outputs match the deploy record; services image tag equals the commit; tasks running |
| 0:10-0:30 | 14 Complete query through the API | `scripts/smoke-test.sh --env course --question "Who are the coauthors of <a g01 subject> between <y1> and <y2>?" --year-from <y1> --year-to <y2>` (deploy-engineer), or `curl -X POST "$BASE/v1/query" …` | 200, or 202 then SUCCEEDED; claims with evidence IDs from the B run |
| 0:30-0:40 | 15 Evidence and explain endpoints | `curl "$BASE/v1/evidence/<evidenceId>"`; `curl "$BASE/v1/explain/<queryId>"` | 200; the explain record shows the plan, graph calls, fusion items, verification and model calls |
| 0:40-0:50 | 16 Claim verification with an unsupported claim | the E question `u03` (unsupported attribute) by POST, then its explain record | Abstains, or no VERIFIED claim; `verification.abstained` and the claim statuses shown |
| 0:50-1:05 | 11 Neptune graph query | the API's Neptune-backed route `GET /v1/graph/nodes/{nodeId}/neighbors` (`curl "$BASE/v1/graph/nodes/<researcherId>/neighbors"`; scope `graph:read`; Neptune is in private subnets and is reached only through the API); Neptune console (cluster metrics during the call) | 200 neighbours of a B researcher; the Neptune request metric moves |
| 1:05-1:15 | 12 DynamoDB run record | DynamoDB console, "Explore items" on the run-ledger and active-run tables (`terraform output dynamodb_table_names`); read-only `aws dynamodb get-item … --profile scholarchain-readonly` | The B run COMPLETED; the active-run pointer names it |
| 1:15-1:30 | 13 S3 Vectors query with source pointers | the query is the API's own vector retrieval: POST an E text-style question, then `curl "$BASE/v1/queries/<queryId>/evidence"` and show its `semanticContext` items (each one an S3 Vectors hit, `textS3Uri` = its `semantic-context/` source pointer, `sourceRecordId` = the summary ID; `EvidenceBuilder.scala:148-168`), plus the explain record's `scoreComponents.items` with channel `semantic` | Semantic items with pointers into `semantic-context/` of the B run |
| 1:30-1:45 | 19 CloudWatch elasticity dashboard | CloudWatch console, dashboards `scholarchain-course-pipeline` and `scholarchain-course-runtime`, set to C's and D's windows | Queue depth and LiveTaskCount for C; ALB p95 and API task count for D |
| 1:45-2:00 | 20 Scale-out and scale-in | C's `derive/derive_tables.py` `timeline.svg` and `aws/scaling-activities.json`; ECS console, embedding-worker events | "from 0 to 1" then "from 1 to 0", with timestamps |
| 2:00-2:15 | 21 Failure and recovery | F `summary.json`; SQS console, DLQ `scholarchain-course-embedding-jobs-dlq` (1 message); alarm `scholarchain-course-embedding-dlq-not-empty` history | Poison message in the DLQ after 3 receives; duplicate already stored; V3 written; worker back at 0 |
| 2:15-2:30 | 22 Resource inventory | step 12 above, live: `scripts/cleanup.sh --env course` (list mode) | PRESERVE and DESTROY lists with the count the cleanup record will quote |

Shown offline (no stack needed), in the same video:
- 1 repository structure;
- 2 `docs/agents.md`;
- 3 a `.claude/agents/*.md` file;
- 4 a guard-blocked probe;
- 5 the Stop-hook gate;
- 6 a phase report and repair record;
- 7 `sbt check`;
- 8 `datasets/dataset-manifest.yaml` and the samples;
- 9 A/B Hadoop counters (combined report);
- 10 Spark outputs (combined report);
- 17 reproduction scripts, agent replay instructions and a clean-checkout bounded run: shown offline, not live. The reason: a clean-checkout bounded run on the stack costs an extra EMR execution outside the approved plan. The video shows `scripts/check.sh` from a fresh clone, the README "Reproducing the agentic workflow" steps, `experiments/tests/run_tests.sh --mutants`, and the recorded A1-A4 run as the bounded run (`run-record.json`, combined report).

The inventory after cleanup is recorded after step 14 and appended to the video or the report.

## Cost table

Estimates from public prices (budget plan; models-v3, price table model-price-table/2, unchanged in models-v4), not measurements.

| Step | Expected | Cap |
|---|---|---|
| Deploy and smoke | 0.10 | 0.50 |
| Stage A and B prefixes | < 0.01 | 0.05 |
| A: a1 0.45 + a2 0.45 + a3 0.45 + a4 0.25 | 0.70 | 1.60 |
| C (one worker) | 0.04 | 0.30 |
| F | 0.01 | 0.10 |
| B: b1 0.70 + b2 0.50 + b3 0.70 + b4 3.10 (provisional, re-set from A) | 2.50-4.50 | 5.00 |
| E (38 questions, about 0.003 USD each) | 0.11 | 1.00 |
| D (200 queries) | 0.60 | 3.00 |
| Idle stack, 11.5 h including the demo block, at 0.20/h | 2.30 | 3.00 |
| Sum of caps | - | 14.55 |
| With the 30% reserve | - | 18.92 (R = 22.49) |

## Evidence mapping

README "Minimum acceptance criteria" (stage outputs under `target/experiments/<id>/raw-run-01`, committed redacted under `docs/agent-runs/phase-15/verification/experiments/<id>/`):

| # | Criterion | Evidence |
|---|---|---|
| 1 | Real DBLP processed | a1/b1 `collected-summary.json` `hadoop.workCounters` (WORKS_EMITTED, SELECTED_WORKS_EMITTED) and `stages/hadoop/report/_run-manifest.json` |
| 2 | Three more datasets linked | a1/b1 Hadoop counters (CROSS_SOURCE_WORK, IDENTIFIER_LINKS_EMITTED, AUTHOR_ENRICHMENT_EMITTED). Limitation: the enrichment inputs are bounded samples, and the ORCID input is synthetic. |
| 3 | Hadoop MapReduce | a1/b1 `emr/hadoop/list-steps.json`, framework counters, step logs |
| 4 | Spark consumes Hadoop output | a3/b3 `stages/spark/spark-args.json`, `spark/_run-manifest.json` |
| 5 | Graph in Neptune | a4/b4 `loader/batch-run-events.json`; b3 `spark.coauthoredWithEdges` |
| 6 | State in DynamoDB | a4/b4 loader counters; D `aws/api-log-evidence_lookup_write.json`, DynamoDB metrics |
| 7 | Embeddings in S3 Vectors | a4/b4 loader counters; C/F `aws/worker-run-summaries.json`; E semantic lists; D `aws/api-log-vector_call.json` |
| 8 | Graph plus vector RAG | E `queries.jsonl` (explain fusion items by channel), `retrieval-lists.jsonl` |
| 9 | Evidence-backed claims | E/D `queries.jsonl` (claims, evidence); E unsupported group |
| 10 | Terraform | not Phase 15 (Phases 12-14); `terraform-outputs-used.json` per run |
| 11 | Automation, experiment execution | each run's `run-record.json` |
| 12 | Elasticity | C `aws/scaling-activities.json`, `samples.jsonl`; b1/b3 capacity; D `aws/api-scaling-activities.json` |

Gate items, one file each:

| Gate item | File |
|---|---|
| Scale-out | C `aws/scaling-activities.json` ("from 0 to 1") |
| Scale-in | C `aws/alarm-history-scholarchain-course-embedding-queue-empty.json` (ALARM, which runs the scale-in policy), cross-checked with "from 1 to 0" |
| Synchronized timestamps | C `aws/cloudwatch-metrics.json` (one window, 60 s, UTC) |
| Raw data preserved | each run's `UNREDACTED-SHA256SUMS` in the committed redacted copy |
| Costs and limits stated | each `manifest.json` as quoted in `run-record.json` |
| Failures reported | each run's `summary.json` or `stage-result.json` label (failed runs sealed and kept); F `summary.json` |

Scaling-rule table:

| Component | Rule as deployed | Evidence | Deviation |
|---|---|---|---|
| EMR | A fixed, 2 nodes; B managed scaling, managed capacity, up to 3 nodes (fleet layout as deployed by P15-WO-42; read from the b1/b3 capacity evidence) | b1/b3 capacity timelines, `cloudwatch-emr-metrics.json`, step timelines | none |
| Embedding workers | Step scaling on SQS depth, 0 -> 1 -> 0 (max_workers 1, human decision) | C `samples.jsonl`, `aws/scaling-activities.json`, `aws/cloudwatch-metrics.json` | Step scaling, not backlog-per-task target tracking; one worker, so there is no 1 -> N step |
| Graph retriever | in-process in the one API service; ALB RequestCountPerTarget 60, 1..3 tasks | D `aws/api-scaling-activities.json`, ECS CPU and LiveTaskCount, ALB p95, explain graph-call times | amendment 3 |
| Vector retriever | as above | D, plus the explain `semantic` stage and `vector_call` records | amendment 3 |
| Rank and synthesis | as above | D, plus the explain `synthesis` stage and `model_call` records | amendment 3 |
| DynamoDB | on-demand | D metrics (consumed capacity, throttles) | none |
| Step Functions and SQS | server-side bounds; SQS redrive, maxReceiveCount 3, to the DLQ | a1/a3 `emr/*/execution-history.json`; F samples and DLQ alarm history | none |

## Reproducing the offline evidence

```bash
experiments/tests/run_tests.sh --mutants
for m in experiments/p15-*/manifest.json; do jq -r --slurpfile schema scripts/experiment-manifest.schema.json -f scripts/lib/json-schema-subset.jq "$m"; done
python3 -I experiments/retrieval/build_queryset.py --extract datasets/.cache/dblp/extract/dblp-2026-11-01-head-4340672.xml --out <new>
python3 -I experiments/retrieval/build_queryset.py --rule experiment-queryset/4 --extract datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml --enrichment-dir datasets/samples --out <new>
# rule /5 (rule /4 plus title questions whose work has a vector of A's run) needs a read-only paper-abstract-v1 list-vectors output captured by the human:
python3 -I experiments/retrieval/build_queryset.py --rule experiment-queryset/5 --extract datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml --enrichment-dir datasets/samples --loaded-vectors <listing.json> --loaded-vectors-sha256 <sha256> --out <new>
python3 -I experiments/embedding/make_chunks.py --extract datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml --c-out <new> --f-out <new>
```
