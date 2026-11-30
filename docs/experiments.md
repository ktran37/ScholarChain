# Experiments: results, costs, failures and limitations (Phases 15 and 17)

Phase 15 ran the data pipeline and the elasticity experiments A to F of the Phase 15 work order in the
[course assignment](course-assignment.md#phase-15-run-the-data-pipeline-and-elasticity-experiments) on the
live course stack in us-east-1, from 2026-11-21 to 2026-11-23 (UTC). This page summarises the recorded
evidence. It adds no new measurement. One input was collected after the runs: the read-only EMR EC2 CPU
collection [cpucol] (section 1.4). Every number cites a committed source: the orchestrator's log [rs], the
derived set [idx], a redacted raw copy under [xcopies], an experiment manifest, an approval record or a review.
A value that no source records is written "not recorded".

Phase 17 added one more experiment on a redeploy of the course stack, 2026-11-29: G, the elasticity of the API
and graph services (section 2.8). Its sources are the Phase 17 run log [p17rs], its manifest [gman] and the
redacted raw copy [graw]. The Phase 15 results below are unchanged.

Written by `documentation-engineer` under work order P15-WO-56 [wo56], updated for the EMR pending-work
outputs under P15-WO-58 [wo58], for the EMR CPU outputs under P15-WO-60 [wo60] and for Experiment G and the
Phase 17 redeploy under P17-RD-WO-06 [wo17rd]. All times are UTC. Account numbers are masked in every cited copy;
none appears here.

Contents: 1 Scope and method; 2 Results A to G; 3 Elasticity; 4 Costs; 5 Failures and attempts;
6 Limitations; 7 Cleanup; 8 Sources.

## 1. Scope and method

### 1.1 The experiments

| Experiment | What it measures (course Phase 15) | Final run(s) reported here |
|---|---|---|
| A, Hadoop and Spark baseline | the bounded corpus at minimum EMR capacity (fixed, 2 nodes) | the attempt-5 chain A1-r5, A2-r5, A3-r5, A4-r5-r2 |
| B, Hadoop and Spark burst | a larger input under EMR managed scaling (up to 3 nodes) | the attempt-8 chain B1, B2, B3, B4-r3 (B4 FAILED), plus a separate B4 fix outside the experiment |
| C, embedding backlog | SQS queue depth, embedding-worker tasks, throughput, retries, drain time | C-r2 and C-r3 |
| D, query load | latency, throughput, errors and resources at 1, 3, 5 and 10 clients | D-r1 |
| E, retrieval modes | graph-only, vectors-only and fused retrieval | E-r2 |
| F, failure and recovery | retry, dead-letter, idempotency, recovery after a poison message | F |
| G, API and graph service elasticity (Phase 17; not a course Phase 15 item) | scale-out and scale-in of the two long-running query services under a load that needs few model calls | G-r1 (`p17-g-elasticity-r1`); attempt 1 FAILED (section 5) |

The derived set holds exactly the A to F runs, plus B1 attempt 7 (whose chain stopped at B2), as listed in the committed
run list [fr] ("runSelection"). Every other attempt is kept under `target/` and listed in section 5. G is not in
that set or its run list: its tables and plots are in their own folder [gder] (P17-RD-WO-05), and its raw copy is
[graw].

### 1.2 Data and environment

- Region: us-east-1 (every manifest's `region`; [rs] lines 89 and 93).
- Snapshots: A `snapshot-2026-11-20`, B `snapshot-2026-11-25` (human decision, [rs] line 50, item 9).
- DBLP input: head prefixes of the 2026-11-01 DBLP release, staged create-only with a SHA-256 read-back.
  A: `dblp-2026-11-01-head-496732.xml`, 4,446,033 bytes ([rs] lines 103-104). B: `dblp-2026-11-01-head-4340672.xml`,
  25,315,029 bytes ([rs] lines 224-225).
- Scales: about 10,500 works for A and about 50,000 works for B ([rs] lines 80 and 154). The professor approved about
  10k and 50k works instead of 100k, and at most 10,000 real vectors [prof].
- Enrichment inputs: the OpenAlex works and authors samples, the Crossref sample and three synthetic ORCID files
  ([rs] line 102; the staged object names are in the `inputChecksums` of [ca]).
- Code: A ran on deployed revision `a5be899` ([rs] lines 173 and 189). B1 to B4-r3 ran on `3bdbe31` ([rs] line 246).
  The B4 fix ran on `c7886db` ([rs] lines 479-486). The commit at HEAD for each stage is in `headShas` of [ca] and
  [cb].

### 1.3 Run machinery

- Each experiment stage is one committed JSON manifest under `experiments/p15-*/manifest.json`, run once with
  `scripts/run-experiment.sh` [re]. The script runs a dry run by default. With `--execute` it refuses a dirty tree, a
  manifest not committed at HEAD, a non-empty output directory, or an approval record that does not match.
- A and B stages are chained by `experiments/pipeline/stage_run.py` [sr]. The chain rule refuses a stage when code
  or staged inputs changed after the earlier stages, so the four stages are one experiment ([ca] and [cb],
  "oneExperiment").
- The human ran every `--execute`, each under a human-written record `docs/agent-runs/phase-15/human-gate-*.md`
  (experiment, pipeline, batch, deploy and cleanup records). Agents only drafted them under `drafts/` ([rs] line 50,
  item 2; line 90).
- Raw output stays in gitignored `target/experiments/`. Redacted copies, with account numbers masked and metric values
  kept, are committed under [xcopies] ([rs] line 50, item 8; lines 51 and 109).

### 1.4 How to regenerate the derived set

The derived tables and plots under [derived] come from the raw directories in ONE offline command (standard library
only, no AWS call; [da] header). The `--out` directory must be new:

```bash
python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out <new dir>
diff -r <new dir> docs/agent-runs/phase-15/verification/derived
```

It needs the raw directories under `target/experiments/`, which exist only in the checkout that ran the experiments.
They are gitignored and not committed.

The set has a second source: the post-run collection [cpucol] under
`docs/agent-runs/phase-15/verification/post-run/emr-ec2-cpu/`, which the run list names per EMR run as `postRunDir`
[fr]. It holds EC2 `CPUUtilization` for every instance of the five EMR runs, fetched with `GetMetricData` through
the read-only role after the runs. `collection.json` records `"collectedAfterRun": true` and `"collectedAtUtc":
"2026-11-23T20:27:28Z"`, and gives the reason: "the run-time collector queried only AWS/ElasticMapReduce, which has
no CPU metric" [cpujson]. The request builder is saved as `build_requests.py` [cpubr]. `derive_tables.py` reads the
collection only through its `SHA256SUMS` check [wo59]. `INDEX.json` lists it under `postRunCollections` with
`"collectedAfterRun": true` [idx]. Without the collection, `derive_all` refuses on a fresh checkout, so review
condition C1 requires committing it together with the run list [r59].

**Current set (P15-WO-59).** P15-WO-59 added the EMR CPU outputs [wo59]. The set is made under rule
`experiment-derive/4`, with `derive_all` rule `experiment-derive-all/3` ([idx] `rules.derive` and `rule`). The
orchestrator ran the final generation at 2026-11-23T21:33:23Z, at HEAD `17b63be`, with the P15-WO-59 changes
uncommitted; the tool sha256 values are in the log header [final59]. The log records "derived set: 54 files, 12
steps, combine chain problems: none; INDEX.json and SHA256SUMS written" and exit 0. The `diff -r` against the
reviewed trial printed "(no differences)", and `shasum -c` reported 0 failures. The `INDEX.json` sha256 is
`d68055a2…` ([final59]). The set holds 54 files plus `INDEX.json` and `SHA256SUMS` (56 files on disk). Its account
check reports "passed" over 54 files [idx] (`accountCheck.filesChecked` 54). Against the P15-WO-57 set, 10 files
are new (`emr-cpu.csv` and `emr-cpu.svg` for each of the five EMR runs), 34 are byte-identical, and the
other 10 files (the `provenance.json` of each of the ten runs) differ, as do `INDEX.json` and `SHA256SUMS`, in the
allowed fields ([wo59] Trial; [r59]; [r60] finding 2). code-reviewer approved with conditions, commit-time
conditions only [r59]. The cost figures in the set are estimates from public prices, not the bill ([rs] line 557).

**History (P15-WO-57).** The set before P15-WO-59, which the Phase 15 gate record cites ([p15gate] line 30), was regenerated after
P15-WO-57 added the EMR pending-work outputs [wo57] and committed in `294d968`. It was made under rule
`experiment-derive/3`, with `derive_all` rule `experiment-derive-all/2`. The orchestrator ran its final generation at
2026-11-23T05:58:40Z, at HEAD `4e3e902`, with the P15-WO-57 changes uncommitted; the tool sha256 values are in the
log header [final57]. The log records "derived set: 44 files, 12 steps, combine chain problems: none; INDEX.json and
SHA256SUMS written" and exit 0. The `diff -r` against the reviewed trial printed "(no differences)". Its
`INDEX.json` sha256 was `f977e799…` ([final57]). It held 44 files plus `INDEX.json` and `SHA256SUMS`, and its account
check covered 44 files.

**History (P15-WO-56).** Before P15-WO-57, the set was the `experiment-derive/2` set committed at `78c4609` (the
first commit of the derived `INDEX.json` in `git log`; the second is `294d968`) and replayed at HEAD `862c02c`. It held 34 files plus
`INDEX.json` and `SHA256SUMS` ([rs] line 553), and its `INDEX.json` sha256 was `b4e9caed…`. The
orchestrator replayed the command at 2026-11-23T04:23:14Z, at HEAD `862c02c`, into a directory outside the
repository [replay]. The log records "derived set: 34 files, 12 steps, combine chain problems: none; INDEX.json and
SHA256SUMS written" and exit 0. The `diff -r` against that committed set printed "IDENTICAL (diff -r empty)", exit 0.

## 2. Results per experiment

### 2.1 Experiment A: Hadoop and Spark baseline (about 10,500 works, fixed 2-node EMR)

Combined A [ca]: chainProblems none; all four stages SUCCEEDED; estimated cost **$0.1695** (an estimate from public
prices, section 4.2).

| Stage | Run | Window (UTC) | Key numbers |
|---|---|---|---|
| A1 Hadoop | `p15-a1-hadoop-10k-r5`, cluster `j-07568682CZ3DQPJNUU8Z`, Hadoop run `run-ffb7ec3c87d530292ca763cd9bc0b418` | 2026-11-21 22:44:52 to 22:58:01 | dblp-extract INPUT_RECORDS 10,500 and WORKS_EMITTED 10,500; SELECTED_WORKS_EMITTED 10,553; EMITTED_PAIRS 7,250; MATCH_CANDIDATES_EMITTED 518,867; launched maps 21, reduces 10; NUM_FAILED_MAPS 0, NUM_FAILED_REDUCES 0, NUM_KILLED_REDUCES 5; REDUCE_SHUFFLE_BYTES 7,500,563; SPILLED_RECORDS 242,706; CPU_MILLISECONDS 229,460 |
| A2 ER | `p15-a2-er-10k-r5`, ER run `run-80b09d73f99c855f28fc436be1a48500` | 2026-11-21 23:01:42 to 23:09:32 | outcome OK, exit 0, 378,735 ms; input 489,365,404 bytes read (limit 805,306,368); decisions 125,756 (RESEARCHER_IDENTITY: accepted 983, rejected 169, unresolved 24,603, conflict 1, invalid 27,126; WORK: conflict 88,806, overflow 365,963, rejected 11,013, unresolved 181, invalid 22); model: 91 decided, 9 failed closed (malformed), 24,693 skipped (call budget exhausted) |
| A3 Spark | `p15-a3-spark-10k-r5`, cluster `j-02257072JQWVZEFAESD7`, Spark run `run-f0ef773361c316dad065439b2b9875f1` | 2026-11-21 23:11:02 to 23:27:13 | Researcher 11,090; Work 10,553; AUTHORED 11,702; PUBLISHED_IN 10,514; COAUTHORED_WITH 6,893; HAS_TOPIC 120; researcher-metrics 11,271; edge-support 7,250; semantic summaries 28,976 |
| A4 loader | `p15-a4-loader-10k-r5-r2` (the third loader pass) | 2026-11-22 00:03:23 to 00:05:01 | outcome OK, exit 0, 34,465 ms; entries 79: LOADED 10, ALREADY_LOADED 12, NOT_SELECTED 57. The earlier pass r5-r1 wrote 1,000 vectors (the cap) and withheld 27,976 summaries |

Sources: [ca] (`windows`, `hadoop`, `er`, `spark`, `loader`, `ids`). Hadoop job times (ms) in [ca]: dblp-extract
43,022; source-normalize 47,951; identifier-join 57,406; team-pair 44,158; blocking 76,757. The runner durations
were 801 s (A1-r5), 480 s (A2-r5), 989 s (A3-r5) and 113 s (A4-r5-r2) ([rs] lines 175, 177, 180 and 189). A1's
counters were identical in all five attempts ([rs] lines 122, 144, 163 and 175).

Failures inside A: the loader took three passes on one code version. A4-r5 failed at start-up (loader task exit 4,
DEPENDENCY: the Voyage key was not read; runner exit 3). A4-r5-r1 ended PARTIAL (loader task exit 5, INCOMPLETE:
Neptune loads still pending; runner exit 3). A4-r5-r2 COMPLETED ([rs] lines
181, 187 and 189). The r5-r1 pass wrote 86,196 DynamoDB items and 1,976 S3 objects ([rs] line 187). The earlier
attempt chains are in section 5.

EMR capacity, fixed at 2 on-demand m6g.xlarge nodes, with no scaling: [A1-r5 capacity table](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/capacity.csv),
[A3-r5 capacity table](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/capacity.csv).

![A1-r5 EMR capacity over time](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/capacity.svg)
![A3-r5 EMR capacity over time](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/capacity.svg)

### 2.2 Experiment B: Hadoop and Spark burst (about 50,000 works, managed EMR up to 3 nodes)

**As designed (attempt 8): B1, B2 and B3 SUCCEEDED; B4 FAILED.** Combined B [cb]: chainProblems none; stage status
hadoop, er and spark SUCCEEDED, loader FAILED ("FAILED STAGE (kept, not discarded)"); estimated cost **$0.4083**
(section 4.2).

| Stage | Run | Window (UTC) | Key numbers |
|---|---|---|---|
| B1 Hadoop | `p15-b1-hadoop-50k` raw-run-04, cluster `j-0744500PEJZB105IG3T`, Hadoop run `run-fb73e366d857909a7316b4b8b876963d` | 2026-11-22 08:41:42 to 09:03:03 | dblp-extract INPUT_RECORDS 50,000, REJECTED 2,295, WORKS_EMITTED 47,704; SELECTED_WORKS_EMITTED 47,757; EMITTED_PAIRS 370,176; MATCH_CANDIDATES_EMITTED 774,173 under the candidate cap K=5 (3,193,055 dropped, [rs] line 249); launched maps 21, reduces 10; failed maps and reduces 0; REDUCE_SHUFFLE_BYTES 80,128,409; SPILLED_RECORDS 3,953,968; CPU_MILLISECONDS 467,110 |
| B2 ER | `p15-b2-er-50k` raw-run-02, ER run `run-70320120dbbc82d5f01fe64f4132241a` | 2026-11-22 12:58:00 to 13:08:50 | outcome OK, exit 0, 561,264 ms; input 1,249,222,210 bytes read (limit 2,147,483,639); decisions 155,402 (RESEARCHER_IDENTITY: accepted 68,587, rejected 898, conflict 7,502, unresolved 23,013, invalid 264,810, overflow 353,955; WORK: accepted 113, rejected 8,329, conflict 46,505, unresolved 455, invalid 6); model: 91 decided, 9 failed closed (malformed), 23,440 skipped (call budget exhausted) |
| B3 Spark | `p15-b3-spark-50k` raw-run-01, cluster `j-01483212Y15PT5XRTHL0`, Spark run `run-6754312695924b7e3721448d02a21ed1` | 2026-11-22 14:43:47 to 15:11:38 | Researcher 86,395; Work 47,757; AUTHORED 120,440; PUBLISHED_IN 28,066; COAUTHORED_WITH 280,150; HAS_TOPIC 120; researcher-metrics 86,575; edge-support 368,768; semantic summaries 164,071. Spark step 14:48:45 to 15:07:21, 1,116 s ([rs] line 265) |
| B4 loader | `p15-b4-loader-50k` and its resume passes r1 to r3 | B4 2026-11-22 15:48:21 to 16:18:49; r3 20:07:03 to 20:09:40 | **FAILED.** B4: loader task exit 5 INCOMPLETE (runner exit 3), vectors 8,397 (the cap), 155,674 withheld, DynamoDB items 975,287, S3 objects 15,407, 2 Neptune loads submitted ([rs] lines 280-288). r1: runner exit 3, no task started (expired sign-in). r2 and r3: loader task exit 5 INCOMPLETE (PARTIAL; runner exit 3), each resubmitted the 2 Neptune loads. The stop rule of the r3 record ended the stage ([rs] lines 305, 332-336 and 384-390) |

Sources: [cb] unless cited otherwise. Hadoop job times (ms) in [cb]: dblp-extract 71,290; source-normalize 48,951;
identifier-join 67,439; team-pair 74,976; blocking 161,007.

**Why B4 failed.** The B4 passes kept no Neptune error text. The storage-loader/13 diagnostic pass, a direct batch
task outside the experiment, recorded it in create-only ledger steps [b4d]. The nodes load ended
`LOAD_CANCELLED_DUE_TO_ERRORS`, with error log `OUT_OF_MEMORY_ERROR` "Out of memory error. Resume load and try
again." on `Researcher/part-00000.csv`. The relationships load ended `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED`.
Cause recorded in the run log: the Neptune instance `db.t4g.medium` ran out of memory bulk-loading B's 86,395
Researcher rows at parallelism MEDIUM. It was not a data error ([rs] lines 443-449).

**The B4 fix: a SEPARATE follow-up run, not part of Experiment B.** After B3, the loader code changed to
storage-loader/13 (failure detail kept) and then storage-loader/14 (Neptune bulk-load parallelism LOW). The Neptune
writer also changed from `db.t4g.medium` to `db.r6g.large`, through a reviewed plan and a signed deploy record
([rs] lines 453-466 and 479-486). Two direct loader tasks (`scripts/run-batch-task.sh --family loader` [rbt], task
definition `loader:15`) then ran on B3's unchanged Spark run `run-6754312695924b7e3721448d02a21ed1` [b4r]:

- Rerun pass 1, 2026-11-23 00:16:25 to 00:19:01: loader task exit 5 (INCOMPLETE, as expected for a pass that resubmits). It
  resubmitted both loads with RESUME at parallelism LOW ([rs] lines 488-492).
- Rerun pass 2, 2026-11-23 00:37:21 to 00:39:57: loader task exit 0. Ledger: `neptune#nodes` LOADED ("Neptune COMPLETED, 455790
  records"), `neptune#relationships` LOADED ("Neptune COMPLETED, 4158154 records"), `run` **COMPLETED** at
  00:39:18 ([b4r] `ledger-after-pass-2.redacted.json`; [rs] lines 494-501). Neptune's "records" count property
  values as well as nodes and edges ([rs] line 501).

**Recorded departure.** This is a departure from the course rule "Do not tune the implementation during a run and
report the result as one experiment". The human approved it knowingly ("Commit, direct task", [rs] line 477):

- B's loader completion came from direct batch tasks, not a `stage_run.py` stage;
- the loader code (storage-loader/13 and /14) and the Neptune instance class changed after B3;
- **B's Neptune load is therefore not like-for-like with A's**: B loaded on `db.r6g.large`, A on `db.t4g.medium`
  ([rs] lines 503-506; review condition C5 in [r51]).

Experiment B as designed is reported as FAILED at B4. The completed load is reported only as the separate fix.

**EMR managed capacity over time.** Times are from the derived capacity tables (UTC; `atRaw` keeps the raw value).
Managed limits: InstanceFleetUnits min 1, max 2, core and on-demand max 2, so 1 primary plus 1 to 2 core nodes
([rs] line 235).

- B1 attempt 7 (raw-run-03; its chain stopped at B2, section 5): requested 1 then 2 (06:38:59, 06:39:34),
  running 2 at 06:42:48. **Scale-out 2 to 3**: requested 06:51:02.046, running 3 at 06:53:26.504. **Scale-in**: one
  core node released 06:54:38.270, back to 2. All released 06:59:12.740
  ([table](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/capacity.csv)).
- B1 attempt 8 (raw-run-04): running 2 at 08:45:49. **Scale-out 2 to 3**: requested 08:53:57.677, running 3 at
  08:56:24.520. **Scale-in**: one node released 08:58:36.631, back to 2. All released 09:01:32.218
  ([table](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.csv)).
- B3: running 2 at 14:47:51. **Scale-out 2 to 3**: requested 14:50:54.403, running 3 at 14:53:20.296. **No scale-in
  before the end**: all three released at 15:09:22.315
  ([table](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/capacity.csv)).

![B1 attempt 7 EMR capacity over time](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/capacity.svg)
![B1 attempt 8 EMR capacity over time](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.svg)
![B3 EMR capacity over time](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/capacity.svg)

EMR pending work for the same runs (YARN ContainerPending and AppsPending, CloudWatch Maximum per 60 s,
`experiments/pipeline/collect_pipeline.py` lines 111-114 [cp]) is plotted in
[B1 attempt 7](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/emr-metrics.svg),
[B1 attempt 8](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/emr-metrics.svg) and
[B3](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/emr-metrics.svg); peaks are in
section 6, item 16.

EMR CPU for the same runs (EC2 `CPUUtilization`, collected after the run, section 6, item 18) is plotted in
[B1 attempt 7](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/emr-cpu.svg),
[B1 attempt 8](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/emr-cpu.svg) and
[B3](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/emr-cpu.svg). Comparing
Average peaks, the CORE node added by scale-out ran lower than the original CORE node in each run: B1 attempt 7
original 54.749 %, added 14.247 %; B1 attempt 8 original 48.620 %, added 8.864 %; B3 original 70.840 %, added
22.641 % ([pB1a7] [pB1a8] [pB3] `emrCpu`). The comparison is of Averages, and "lower" is not "idle": B3's added node
reached a Maximum of 53.874 % (period starting 14:55Z), against 88.978 % for B3's original node (period starting
14:50Z). The added node is the one whose `CreationDateTime` in the raw `list-instances.json` (raw -06:00, converted
to UTC) equals the scale-out request time above.

### 2.3 Scale comparison: A vs B

Every number in this section comes from the combined summaries [ca] (A) and [cb] (B), unless another source is
cited. B ÷ A is computed from those numbers and rounded to 2 decimals. B ran with the Hadoop candidate cap K=5 per
block member (rule `blocking-candidate-cap/1`, [cb] `hadoopMaxCandidatesPerMember` 5). A ran with no cap
(`hadoopMaxCandidatesPerMember` "not recorded" in [ca]; A's attempts predate the cap, [rs] lines 210-211).

**Data size**

| Measure (field) | A | B | B ÷ A |
|---|---|---|---|
| Works extracted (`hadoop.workCounters.WORKS_EMITTED.dblp-extract`) | 10,500 | 47,704 | 4.54 |
| Match candidates (`MATCH_CANDIDATES_EMITTED.blocking`) | 518,867 | 774,173 (cap K=5) | 1.49 |
| ER input bytes (sum of `er.inputBytes`) | 489,363,571 | 1,249,220,325 | 2.55 |
| of which `match-candidates.jsonl` | 466,775,447 | 812,970,409 | 1.74 |
| of which `pair-candidates.jsonl` | 6,268,499 | 317,474,290 | 50.65 |
| of which `selected-works.jsonl` | 16,319,625 | 118,775,626 | 7.28 |
| ER decisions (`er.decisions`) | 125,756 | 155,402 | 1.24 |
| Coauthor edges (`spark.coauthoredWithEdges`) | 6,893 | 280,150 | 40.64 |
| Semantic summaries (`spark.semanticSummaries`) | 28,976 | 164,071 | 5.66 |

**Time per stage** (`windows`, end minus start, in seconds)

| Stage | A | B | B ÷ A |
|---|---|---|---|
| Hadoop | 789.4 | 1,280.8 | 1.62 |
| ER | 469.3 | 650.2 | 1.39 |
| Spark | 970.5 | 1,670.3 | 1.72 |

The ER job alone (`er.durationMs`) took 378,735 ms for A and 561,264 ms for B (1.48). **The loader windows are left
out.** The final loader stage in each chain is a short resume pass, not a full load: A4-r5-r2 [ca] and B4-r3 [cb].
The full loads ran in earlier passes (A4-r5-r1; B4, then the separate fix, section 2.2), so the two windows do not
compare loads.

**EMR capacity**

- A: fixed capacity, at most 2 nodes (`capacity.*.peakInstancesRunning` 2 for Hadoop and Spark in [ca]; the
  [A1-r5](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/capacity.csv) and
  [A3-r5](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/capacity.csv) tables).
- B: managed scaling, 2 to 3 nodes in both stages (peak 3 in [cb]). The
  [B1 attempt 8](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.csv) and
  [B3](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/capacity.csv) tables give the times;
  [rs] lines 249 and 266-269 record the same events. EMR instance-hours (`costNotes`): Hadoop 0.358 (A) and 0.718
  (B), 2.01; Spark 0.471 (A) and 1.143 (B), 2.43.

**Neptune**

- A fitted on `db.t4g.medium`. Its loader run COMPLETED, with 10 entries LOADED in the final pass ([ca]
  `loader.counters`; [rs] line 189).
- B ran out of memory on `db.t4g.medium`. The nodes load ended `LOAD_CANCELLED_DUE_TO_ERRORS` with
  `OUT_OF_MEMORY_ERROR` on the Researcher file [b4d]. B loaded only after the move to `db.r6g.large` (and loader
  parallelism LOW): `neptune#nodes` and `neptune#relationships` LOADED, `run` COMPLETED [b4r]. The run log puts the
  Researcher file at 86,395 rows ([rs] line 449; [cb] `spark.entries`, Researcher 86,395 against A's 11,090).

**Estimated cost** (`costEstimateUsd`, **EMR and task time only**, at public prices; no Neptune I/O, DynamoDB, S3,
model or Voyage cost, section 4.2): A $0.1695, B $0.4083, B ÷ A 2.41.

**Observations.** Each one holds only as far as the numbers above support it.

1. **About 4.5 times the data took about 1.4 to 1.7 times the time per stage.** Works grew 4.54 times; the stage
   windows grew 1.39 (ER), 1.62 (Hadoop) and 1.72 (Spark) times. Two recorded factors fit this. Managed scaling
   added a third node in both of B's EMR stages (capacity tables). Each window also carries fixed overhead: from the
   first instance request to 2 running instances took 3 min 46 s in A1-r5 (22:45:10.952 to 22:48:57.361) and 3 min
   48 s in B1 attempt 8 (08:42:02.041 to 08:45:49.566). The tables do not separate the effect of each factor.
2. **The graph grew faster than the data.** Coauthor edges grew 40.64 times against 4.54 times the works. B's works
   have far more coauthor pairs per work than A's (Hadoop `EMITTED_PAIRS` 7,250 in A and 370,176 in B).
3. **Neptune was the scaling limit in attempt 8.** It was the only stage of the attempt-8 chain that failed at B's
   size (OUT_OF_MEMORY on `db.t4g.medium`), and it needed a larger instance class. It was not the only limit B hit
   overall. The ER input limit was the reason for the K=5 cap ([rs] lines 152 and 162), and an ER overflow had to be
   fixed after B2 attempt 7 ([rs] lines 238 and 241).
4. **The K=5 cap kept ER growth to about 1.2 to 1.5 times, in candidates and decisions.** Match candidates grew 1.49
   times and ER decisions 1.24 times. **The ER input bytes grew 2.55 times**, because the uncapped pair-candidates
   file grew 50.65 times and selected works 7.28 times. The ER job time grew 1.48 times. Without the cap, B's local
   measurement had 3,967,228 match-candidate lines and an ER input of about 4.30 GB ([rs] line 162).

**Confounders recorded in the run log:**

- Dataset skew: both prefixes are `reference/` and `data/` records, with no conference or journal papers ([rs] line
  79). B is a longer head prefix of the same file, not a random sample, so its mix can differ from A's (for example,
  the coauthor pairs above).
- Different settings: B had the candidate cap (A did not) and a larger ER task (4 vCPU / 30 GB against A's 1 vCPU /
  8 GB; [rs] lines 108 and 212). B also used managed instead of fixed EMR capacity, and a later code revision
  (`3bdbe31` against `a5be899`, with the cap and the ER overflow fix; [rs] lines 189 and 246).
- B's Neptune load ran on a different instance class and loader version, so the load is not like-for-like (section
  2.2).
- The windows include cluster start-up and polling, not only job time ([cb] `costNotes`: "the window includes
  polling" for the task windows).

### 2.4 Experiment C: embedding backlog (300 messages, worker 0 to 1 to 0)

Both runs sent 300 messages, all 300 accepted by SQS. Both ended with status `DRAINED_AND_SCALED_IN` and both runner
exits were 3. Neither exit was a scaling failure; each came from a collector defect.

| Measure | C-r2 | C-r3 | Source |
|---|---|---|---|
| Window | 2026-11-21 20:25:12 (first send) to 20:37:54 | 2026-11-21 23:09:51 (first send) to 23:20:38 | [c2] and [c3] `firstSendAt`, `endedAt` |
| Peak queue depth (visible) | 300 | 300 | timeline tables below |
| Desired / running workers, peak | 1 / 1 | 1 / 1 | timelines; `peakRunningWorkers` |
| Throughput | 1.028 messages/s | 1.124 messages/s | `throughputMessagesPerSecond` |
| Drain time | 291.866 s | 267.007 s | `drainSeconds` |
| Retries | none visible: SQS sent 300, received 300, deleted 300 (sums over the window); DLQ 0 | same (300 / 300 / 300); DLQ 0; worker embedFailed, writeFailed and invalid 0 | `aws/cloudwatch-metrics.json` of each copy; [c3] `workerTotals` |
| Vectors written | not recorded by the collector | 300 (5 worker runs, stored check pass) | [c2], [c3] |
| Scale-out (desired 0 to 1) | 20:28:54.633 to 20:29:28.621, Successful | 23:12:54.682 to 23:13:27.627, Successful | [c2], [c3] `collected.scaling.events` (raw times are -06:00) |
| Scale-in (desired 1 to 0) | 20:37:08.154 to 20:37:39.013, Successful | 23:20:08.165 to 23:20:41.037, Successful | same; C-r3's end time and status from the read-only recheck [c3re] |
| Why exit 3 | the collector filtered for a log event name the worker does not write and parsed the scaling text in the wrong format, so it counted 0 worker runs and 0 scale events [wo31] | the scale-in activity was still InProgress when the collector read it, and only Successful activities are counted ([rs] lines 178-179) | |

Notes. While desired was 1, running alternated between 1 and 0: the worker exits on an empty queue (`stoppedBy`
EMPTY_QUEUE in [c3]) and ECS starts it again. In C-r2, 1 of 6 embedding-worker tasks exited 4 (DEPENDENCY, a
start-up key read) ([rs] line 181). The embedding worker's maximum is 1 task, by gate decision P13B-R6-01
(`infra/terraform/envs/course/variables.tf`, `max_workers`). So C shows 0 to 1 to 0, never more than one worker.

Tables and plots: [C-r2 timeline](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r2_raw-run-01/timeline.csv),
[C-r3 timeline](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r3_raw-run-01/timeline.csv).

![C-r2 queue depth and workers](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r2_raw-run-01/timeline.svg)
![C-r3 queue depth and workers](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r3_raw-run-01/timeline.svg)

### 2.5 Experiment D: query load (1, 3, 5 and 10 clients)

Run `p15-d-query-load-r1`, 2026-11-22 02:44:45 to about 03:05:33 (runner, [rs] line 208). The load ended at
03:04:27.816 ([dsum] `endedAt`). The run was on A's served Spark run `run-f0ef773361c316dad065439b2b9875f1` [dsum].
Result: 154 of 154 queries, stoppedBy "all level caps used", 0 settled at the worst case.

| Clients | Queries | Answered | Error rate | p50 / p95 / p99 end-to-end (ms) | Throughput (q/s) | 200 / 202 | LLM synthesis p50 / p95 (ms) | Vector query p50 / p95 (ms) | Neptune graph calls p50 / p95 (ms) |
|---|---|---|---|---|---|---|---|---|---|
| 1 | 10 | 10 | 0.0 | 12,162 / 18,632 / 18,632 | 0.0758 | 8 / 2 | 10,273 / 14,688 | 206 / 371 | 249 / 478 |
| 3 | 24 | 24 | 0.0 | 12,081 / 21,530 / 24,623 | 0.2109 | 20 / 4 | 10,285 / 16,427 | 225 / 394 | 377 / 705 |
| 5 | 40 | 40 | 0.0 | 13,835 / 21,538 / 28,128 | 0.3068 | 26 / 14 | 10,130 / 14,372 | 256 / 400 | 404 / 659 |
| 10 | 80 | 80 | 0.0 | 31,018 / 37,467 / 49,654 | 0.3113 | 4 / 76 | 10,229 / 16,036 | 209 / 342 | 268 / 611 |

Source: [levels.csv](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels.csv) (all
columns) and [dsum] `perLevel` (status counts and p50 values). Throughput is rounded to 4 decimals from levels.csv.

Resources in the run window ([dcw], one-minute data points; [rs] line 208): ECS CPU max 33 %, memory max 28 %;
Neptune CPU max 22 %; ALB target 4xx and 5xx: no data points (0); DynamoDB WriteThrottleEvents: no data points
(0). Highest one-minute consumed write capacity: evidence-bundle 166, query-job 156, query-session 128,
evidence-lookup 83. ECS LiveTaskCount max 1.

- **Adjusted for budget.** The course assignment suggests levels "such as 1, 10, 50, and 100 concurrent clients, adjusted for
  budget". D used 1, 3, 5 and 10, a deviation the human accepted in the D record (review condition C2). Each in-flight
  query reserves the $0.11 worst case. The service holds at most 3 tasks x 4 workflows, so 50 or 100 clients would
  mostly measure queueing [rd]; [mD] `concurrencyChoice`.
- **The API did not scale out.** Desired and running stayed at 1 from the baseline to after the last level, with 0
  scaling activities in the window ([dsum] `apiBaseline`, `apiAfterLastLevel`, `collected.apiScaling`). The
  scaling rule is ALB request count per target, target 60 per task per minute, 1 to 3 tasks ([mD] `apiScaling`).
  ALB RequestCount peaked at 174 per minute during the 10-client level. That level lasted about 4.3 minutes. The run
  log's reading is that the target-tracking alarm, which needs several consecutive breaching minutes, most likely
  had not acted yet. **This is not verified**: no alarm history was collected ([rs] line 208).
- Known confounders recorded by the D collector ([dsum] `knownFactors`). Each answered query performs up to about
  200 sequential DynamoDB PutItems (the shared evidence lookup, `services-evidence-lookup/2`) before the synchronous
  response. The scaling metric (ALB request count per target) counts every request of the run: the POST, the job
  polls of a 202 hand-off, and the evidence and explain reads. Graph retrieval, vector retrieval and synthesis run
  in-process in one service.
- Throughput flattened between 5 and 10 clients while p50 latency more than doubled, which matches queueing at one
  task ([rs] line 208; levels.csv).
- Model cost: $0.381681 (explain counters) and $0.381754 (call-log list-price estimate) [dsum]. Neither is a bill.

![D latency per level](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels-latency.svg)
![D throughput per level](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels-throughput.svg)

### 2.6 Experiment E: retrieval modes (graph-only, vectors-only, fused)

Run `p15-e-retrieval-modes-r2`, 2026-11-22 02:05:04 to 02:12:23 ([rs] line 207; [esum] `endedAt`). 42 of 42
queries; stoppedBy "all queries run"; 0 settled at the worst case. Served run `run-f0ef773361c316dad065439b2b9875f1`.
Vector subset: 1,000 of 28,976 summaries loaded (3.45 %), 346 of them paper-abstract vectors [esum]. Method:
an ablation of ONE fused retrieval per question. Graph-only and vectors-only are views of the fused evidence, not
independent runs ([esum] `method`, `limitations`).

Retrieval quality ([modes.csv](agent-runs/phase-15/verification/derived/runs/p15-e-retrieval-modes-r2_raw-run-01/modes.csv), values rounded to 3 decimals):

| Query kind (n) | Mode | Hit rate | MRR | nDCG@10 |
|---|---|---|---|---|
| graph-style (24) | graph-only | 1.000 | 1.000 | 0.927 |
| graph-style (24) | vectors-only | 0.042 | 0.042 | 0.042 |
| graph-style (24) | fused | 1.000 | 1.000 | 0.926 |
| answerable (34) | graph-only | 0.706 | 0.706 | 0.654 |
| answerable (34) | vectors-only | 0.029 | 0.029 | 0.029 |
| answerable (34) | fused | 0.706 | 0.706 | 0.654 |
| text-style (10) | every mode | 0.000 | 0.000 | 0.000 |

Answers and abstentions ([answers.csv](agent-runs/phase-15/verification/derived/runs/p15-e-retrieval-modes-r2_raw-run-01/answers.csv)):

| Group | Queries | Answered | Abstained |
|---|---|---|---|
| controls | 2 | 2 | 0 |
| coauthor questions | 15 | 13 | 2 |
| connection questions | 9 | 8 | 1 |
| title questions | 4 | 0 | 4 |
| title questions whose target has a loaded vector | 6 | 0 | 6 |
| unsupported (questions designed to have no supported answer) | 8 | 0 with claims | 8 |

All 8 unsupported questions abstained, as intended. The 10 text-style questions abstain because there is no
title-lookup operation ([rs] line 207). Model cost: $0.064095 (counters) and $0.064107 (call-log estimate) [esum].
**OpenSearch was not built** (Phase 12 human gate: "no OpenSearch" [p12gate]), so there is no fourth mode.

![E retrieval modes](agent-runs/phase-15/verification/derived/runs/p15-e-retrieval-modes-r2_raw-run-01/modes.svg)

### 2.7 Experiment F: failure and recovery (poison message)

Run `p15-f-failure-recovery`, exit 0, 2026-11-21 23:26:16 to 23:56:51 ([rs] line 186; [fsum] `endedAt`). Status
`POISON_DEAD_LETTERED_AND_RECOVERED` [fsum].

- Messages: 5 sent. v1, v2 and a poison message at 23:26:20; a duplicate at 23:31:04; the corrected message v3 at
  23:48:58, after the poison reached the dead-letter queue [fph].
- **Retry:** the poison was refused before any model call each time it was received. Worker `invalid` is 3, and SQS
  received 7 against 5 sent ([fsum] `observedWorkerTotals`; [fcw] sums). It became visible again after each
  visibility timeout (visible 1 at 23:36:50, 23:42:03 and 23:48:23 in the
  [F timeline](agent-runs/phase-15/verification/derived/runs/p15-f-failure-recovery_raw-run-01/timeline.csv)).
- **Dead letter:** after maxReceiveCount 3 (`infra/terraform/modules/embedding-worker/main.tf`), the DLQ went from 0
  to 1, first seen at 23:48:55. The poison was left there by design ([fsum] `dlqVisibleBaseline`, `dlqVisibleAtEnd`,
  `poisonLeftInDlq`).
- **Idempotency:** the duplicate was not written again (`alreadyStored` 1).
- **Recovery:** v1, v2 and v3 were written (`written` 3); embedRequests 2; every failure counter 0; queue drained at
  23:56:51 [fph].
- Scaling: scale-out 23:30:15.925 to 23:30:51.778 (start alarm, desired 0 to 1); scale-in 23:56:08.175 to
  23:56:43.984 (queue-empty alarm, desired 1 to 0); both Successful. 18 worker runs counted [fsum].
- Every expectation of the contract was met: written 3, invalid 3, alreadyStored at least 1, DLQ delta 1
  ([fsum] `expectedFromContract`).

![F queue, dead-letter queue and workers](agent-runs/phase-15/verification/derived/runs/p15-f-failure-recovery_raw-run-01/timeline.svg)

### 2.8 Experiment G: API and graph service elasticity (Phase 17)

Run `p17-g-elasticity-r1`, 2026-11-29 11:25:45 to 12:03:52, 2,287 s ([p17rs], 11:25:45Z entry; [grec]
`startedAt`, `endedAt`). Status SUCCEEDED, exit 0, timedOut false, 12 of 12 queries ([grec]). It is the retry of
attempt 1, which failed on a stale API token (section 5). Approval record [gr7b]; manifest [gman], sha256
`583a8458…0682`; run at commit `53ba2e4` ([grec] `commitSha`).

**Why.** In Phase 15's D the API never scaled out: its 10-client level lasted about 4 minutes at about 174
requests per minute (section 2.5). G was designed to hold the API above its scaling target for 10 minutes without
paying for a model call on most requests ([rplan] section 5, step 14, decision D3; [gman] `resourceLimits.base`).

**Stack and data.** The course stack redeployed at `da9fe95` with three long-running ECS services, `services`
(API), `graph` and `embedding-worker`, 1, 1 and 0 tasks before the run ([gdesc]). Data: the committed Phase 7
sample run `run-9e35908d…` (real DBLP records with OpenAlex and Crossref samples and three synthetic ORCID
records), loaded by the loader task (attempt 2 SUCCEEDED; [p17rs]; [gload2]). No EMR run took place in the window,
and the Phase 15 10k and 50k graphs were not reloaded.

**Method** ([gman] `resourceLimits`, `command`):

| Item | Value |
|---|---|
| Phases | baseline 180 s; burst 600 s; low 1,200 s; collection wait 300 s plus a 300 s reserve for the read-only collection (2,580 s, wall-clock bound 2,700 s) |
| API load (`services`) | evidence reads, explain reads and Idempotency-Key replays of answers already stored, in rotation; 6 per minute (baseline), 240 per minute over 4 threads (burst), 10 per minute (low); plus 12 real queries, 1 in the baseline and 11 in the burst |
| Graph load (`graph`) | `GET /v1/graph/nodes/{id}` and `/neighbors`, alternating, over the loaded researcher IDs; 2, 4, then 8 clients for 180 + 180 + 240 s, at most 40 requests per second; baseline 6 per minute; low at most 1 per second |
| Scaling rules | API: target tracking on ALB requests per target, 60 per task per minute, 1 to 3 tasks. Graph: target tracking on ECS average CPU, 60 %, 1 to 2 tasks ([rplan] section 1, `course.tfvars` row) |
| Bounds | maxTotalQueries 12, maxClients 13, costBoundUsd 0.75, model budget $0.60 at a $0.11 worst-case reservation per query; stop rules for 5xx above 5 %, 429 above 20 % or p95 above 5 s for 120 s |

**Results per phase**, client side through CloudFront ([gsum] `phases`; rates rounded to one decimal):

| Phase | Service | Requests | Per minute | p50 / p95 / p99 (ms) | Status codes |
|---|---|---|---|---|---|
| baseline | API | 19 | 6.3 | 207 / 13,070 / 13,070 | 200: 19 |
| baseline | graph | 18 | 6.0 | 336 / 642 / 642 | 200: 18 |
| burst | API | 2,468 | 246.7 | 113 / 248 / 703 | 200: 2,459; 202: 9 |
| burst | graph | 12,823 | 1,282.0 | 185 / 403 / 561 | 200: 12,823 |
| low | API | 200 | 10.0 | 176 / 264 / 421 | 200: 200 |
| low | graph | 1,200 | 60.0 | 146 / 203 / 311 | 200: 1,200 |

The baseline API row has 19 requests, one of them the run's first real query, so its p95 and p99 are its maximum.
Graph burst steps ([gsum] `burstGraphSteps`): 2 clients 1,953 requests, p50 / p95 165 / 315 ms; 4 clients 3,509,
173 / 367 ms; 8 clients 7,361, 196 / 443 ms; all 200. 5xx and 429 fractions were 0 in every phase, stop-rule
events 0, and the authentication fail-fast was not triggered (first statuses 200, 200, 200) ([gsum]
`stopRuleEvents`, `authFailFast`). In all, 16,728 requests ([gcount] `requestsSent`).

**Scaling** ([gsum] `services`; scaling activities in [graw] `aws/`):

| Service | Event | Activity start | Status |
|---|---|---|---|
| API (`services`) | scale-out 1 to 3 | 11:34:38.798 | Successful; the 60 s samples show desired 3 at 11:34:52 and running 3 at 11:35:52 |
| API | scale-in 3 to 2 | 11:56:26.071 | Successful |
| API | scale-in 2 to 1 | 11:59:26.098 | Successful; final desired 1, running 1 |
| graph | none | | desired 1 throughout; final 1 of 1 |

The API scale-out came about 6 minutes after the burst began at 11:28:47 ([gsum] `phases.burst.startedAt`). The
first scale-in (3 to 2, 11:56:26.071) came in the low phase. The second (2 to 1, 11:59:26.098) came about 39 s into
the collection wait, after the low phase ended at 11:58:47.664
([phases.csv](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/phases.csv), low rows;
[tasks.csv](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/tasks.csv) labels that time collection).

**CloudWatch maxima in the window** ([gsum] `collected.metrics`, one-minute points): API RequestCountPerTarget 252
per minute against the target of 60; API CPU average 41.1 % (the Maximum statistic 99.5 %); **graph CPU average
48.0 % against its 60 % target** (Maximum statistic 66.2 %); graph target group 1,920 requests per minute; API
TargetResponseTime p95 12.4 s, which includes the real query POSTs; Neptune CPU 83.3 %; LiveTaskCount API 3, graph 1.

**Model cost:** $0.04309 from the explain counters and $0.043094 from the call log, 0 queries settled at the worst
case; replays 852 sent and 852 confirmed, 0 possible workflows from replays ([gsum] `modelCostUsdEstimate`,
`modelCostUsdFromCallLog`, `replays`). Neither is a bill.

**What G shows and does not show.** On AWS, the API service scaled out 1 to 3 and back in to 1 under target
tracking: the first API scaling evidence of the project. The graph service did **not** scale: its average CPU
stayed below the 60 % target on the small sample graph, which the manifest stated as possible ([gsum]
`knownFactors`). So the graph service has no scale-out evidence. Recorded factors ([gsum] `knownFactors`): the API
metric counts every request (reads, replays, POSTs and job polls); CloudFront caching is off for the API, so every
request reaches the ALB; there is one client host, and latencies include CloudFront and the VPC origin. G is one run.

**Plots and tables** ([gder], made by `experiment-engineer` under P17-RD-WO-05):
[tasks.csv](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/tasks.csv),
[per-minute.csv](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/per-minute.csv),
[phases.csv](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/phases.csv),
[cpu.csv](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/cpu.csv).

![G desired and running tasks of the API and graph services](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/tasks.svg)
![G latency per phase](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/latency.svg)
![G CPU of the API and graph services](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/cpu.svg)

## 3. Elasticity: the course scaling table against what was built and shown

| Course component | Rule built | Evidence shown |
|---|---|---|
| EMR | A: fixed, 2 on-demand m6g.xlarge nodes (baseline). B: EMR managed scaling, primary 1 plus core 1 to 2 (InstanceFleetUnits min 1, max 2) ([rs] line 235) | Capacity over time, section 2.2: B1 attempt 7, B1 attempt 8 and B3 each scaled out 2 to 3; B1 attempts 7 and 8 also scaled in to 2 before the end. Durations in [ca] and [cb] `windows`. Pending work (YARN `ContainerPending`, `AppsPending`; CloudWatch Maximum per 60 s period, `experiments/pipeline/collect_pipeline.py` lines 111-114) is derived per EMR run (P15-WO-57; section 6, item 16): A1-r5 [csv](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/emr-metrics.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/emr-metrics.svg); A3-r5 [csv](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/emr-metrics.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/emr-metrics.svg); B1 raw-run-03 [csv](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/emr-metrics.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/emr-metrics.svg); B1 raw-run-04 [csv](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/emr-metrics.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/emr-metrics.svg); B3 [csv](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/emr-metrics.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/emr-metrics.svg). EMR CPU is now derived per instance, with its role MASTER or CORE from the raw `list-instance-fleets.json` and `list-instances.json` (P15-WO-59 [wo59]; section 6, item 18): EC2 `CPUUtilization` Average and Maximum from basic monitoring, so 5-minute points although Period 60 was requested, each timestamp marking the start of its period; collected after the run, read-only, on 2026-11-23 (`collectedAtUtc` 2026-11-23T20:27:28Z [cpujson]): A1-r5 [csv](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/emr-cpu.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/emr-cpu.svg); A3-r5 [csv](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/emr-cpu.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/emr-cpu.svg); B1 raw-run-03 [csv](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/emr-cpu.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/emr-cpu.svg); B1 raw-run-04 [csv](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/emr-cpu.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/emr-cpu.svg); B3 [csv](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/emr-cpu.csv), [svg](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/emr-cpu.svg) |
| Embedding workers | ECS step scaling on SQS `ApproximateNumberOfMessagesVisible`: start alarm (0 to 1), backlog alarm (to `max_workers`), queue-empty alarm (to 0); `max_workers` 1 (`infra/terraform/modules/embedding-worker/main.tf`; `envs/course/variables.tf`) | Queue depth, desired and running tasks, drain time: section 2.4 (C-r2, C-r3) and 2.7 (F). Peak 1 worker |
| Graph retriever, vector retriever, rank and synthesis services | As run: **one** ECS service `services` (graph retrieval, vector retrieval and synthesis in-process), 1 to 3 tasks, target tracking on ALB request count per target (target 60), scale-out cooldown 60 s, scale-in 120 s ([mD] `apiScaling`; `envs/course/course.tfvars` `api_min_tasks`, `api_max_tasks`, `api_requests_per_target`); alarm `api-latency-p95` on ALB TargetResponseTime p95 (`infra/terraform/modules/observability/main.tf`). Since late fix P10-LATE-01 (2026-11-28), deployed in the Phase 17 redeploy: graph retrieval in its own ECS service `graph`, target tracking on ECS average CPU at 60 %, 1 to 2 tasks (section 6, item 8) | Section 2.5: task count 1 throughout D (**never scaled out**), CPU, memory, p95 and LLM latency per level, vector and Neptune latency, 0 errors. Section 2.8 (G, Phase 17): **the API scaled out 1 to 3 and back in to 1**; **the graph service did not scale** (CPU average max 48.0 % against 60 %). Vector retrieval, ranking and synthesis have no separate services |
| DynamoDB | On-demand (`billing_mode = "PAY_PER_REQUEST"`, `infra/terraform/modules/dynamodb/main.tf`) | D: 0 write throttles, consumed write capacity per minute (section 2.5). B4 wrote 975,287 items ([rs] line 285) |
| Step Functions and SQS | Step Functions Retry on task states (`modules/batch-runner/main.tf`, `modules/workflow/main.tf`); SQS dead-letter queue, maxReceiveCount 3 | Execution states of every stage in [rs] (for example A2 "TaskFailed: exit code 4", B4 "TaskFailed: exit code 5"); F: poison received 3 times, DLQ 0 to 1 (section 2.7) |

Every scale event shown (UTC):

| Run | Component | Scale-out | Scale-in |
|---|---|---|---|
| B1 attempt 7 | EMR | 2 to 3 nodes: requested 2026-11-22 06:51:02.046, running 06:53:26.504 | 3 to 2: 06:54:38.270; then 0 at 06:59:12.740 (termination) |
| B1 attempt 8 | EMR | 2 to 3: requested 08:53:57.677, running 08:56:24.520 | 3 to 2: 08:58:36.631; then 0 at 09:01:32.218 (termination) |
| B3 | EMR | 2 to 3: requested 14:50:54.403, running 14:53:20.296 | none before termination (all released 15:09:22.315) |
| C-r2 | embedding worker | 0 to 1: 2026-11-21 20:28:54.633 | 1 to 0: 20:37:08.154 |
| C-r3 | embedding worker | 0 to 1: 23:12:54.682 | 1 to 0: 23:20:08.165 (Successful at 23:20:41.037, recheck) |
| F | embedding worker | 0 to 1: 23:30:15.925 | 1 to 0: 23:56:08.175 |
| D-r1 | API service | none | none |
| G attempt 1 (Phase 17) | API and graph services | none (every request HTTP 401) | none |
| G-r1 (Phase 17) | API service | 1 to 3: 2026-11-29 11:34:38.798 | 3 to 2: 11:56:26.071; 2 to 1: 11:59:26.098 |
| G-r1 (Phase 17) | graph service | none | none |

The gate asks for at least one scale-out and one scale-in event. EMR (B1 attempts 7 and 8) and the embedding worker
(C-r2, C-r3 and F) each show both, and in Phase 17 so does the API service (G-r1; [gsum] `services.api.scaling`). All timestamps above are UTC. The derived tables convert every raw value and keep
the original in `atRaw` ([idx]; per-run `provenance.json`).

## 4. Costs and limits

### 4.1 Billed amounts (read by the human)

| Read | AWS | Anthropic | Voyage | Source |
|---|---|---|---|---|
| 2026-11-20 | $0.44 | $0.01 | $0 | [rs] line 30 |
| 2026-11-21 (twice) | $0.44 | $0.01 | $0 | [rs] lines 69 and 86 |
| 2026-11-22 about 00:35 | $0.49 | $0.11 | $0 | [rs] line 197 |
| 2026-11-22 (before the B deploy) | not re-read | $0.39 | not re-read | [rs] line 222 |
| 2026-11-22 about 06:40 | $1.19 | $0.60 | $0 | [rs] line 236 |
| 2026-11-22, after B4-r1 | $1.92 | $0.63 | $0 | [rs] line 315 |
| 2026-11-22, after the `0e4f441` deploy | $3.78 | not re-read | not re-read | [rs] line 436 |
| 2026-11-23, for the Phase 15 write-up | $3.78 | $0.63 | $0 | human decision in [wo56] |
| **read on 2026-11-30** | **$6.18** | **$0.71** | **$0** | the human, in chat, 2026-11-30 entry of [p17rs] |

**Billed total read on 2026-11-23: $3.78 + $0.63 + $0 = $4.41.** This is a **lower bound**. AWS billing lags by up
to about 24 hours ([rs] lines 197, 316 and 436). That reading may not include the final day's usage: the B4 fix
on `db.r6g.large`, the reruns and the hours up to the teardown. A later reading follows.

**Billed total read on 2026-11-30: $6.18 + $0.71 + $0 = $6.89**, 27.56 % of the $25 cap (derived). It is spend to
date, read by the human from the bills on the same basis as the 2026-11-23 reading; no agent made a cost call
([p17rs], 2026-11-30 entry). It is also a **lower bound**: AWS billing lags by up to about a day, and the Phase 17
cleanup ended at about 2026-11-30T06:47Z. The change since 2026-11-23 (derived) is AWS +$2.40, Anthropic +$0.08,
Voyage $0, total +$2.48. It covers the Phase 17 redeploy window (2026-11-29 to 2026-11-30) and anything else billed
in between, so it is not the window's cost alone (section 4.4). No final bill is recorded.

The run log also recorded the orchestrator's own estimate on 2026-11-22, including unbilled usage: "about $8 to
$10" ([rs] line 436). That is an estimate, not a bill.

### 4.2 Derived per-experiment estimates (public prices)

| Combined experiment | Estimate | What it covers | Source |
|---|---|---|---|
| A (attempt 5 chain) | $0.1695 | Hadoop 0.358 EMR instance-hours and Spark 0.471, each x $0.193; ER task window 0.130 h x $0.06586; loader task window 0.027 h x $0.02830 | [ca] `costNotes` |
| B (attempt 8 chain) | $0.4083 | Hadoop 0.718 EMR instance-hours and Spark 1.143, each x $0.193; ER task window 0.181 h x $0.24132; loader task window 0.044 h x $0.12672 | [cb] `costNotes` |

Not estimated there: Anthropic (ER adjudication), Voyage, Neptune I/O, S3, DynamoDB and CloudWatch ([ca], [cb]).
The estimates cover only the stage runs in each chain. A's loader line is the final pass A4-r5-r2. B's loader line
is B4-r3 only, not B4's 29-minute pass, r1, r2, the diagnostic pass or the two rerun passes. Earlier failed attempts,
the idle stack hours and the deploys are not in them. Prices are quoted from the manifests ([fr] `argsSources`) and
the public price notes [price].

Model-call estimates from the D and E collectors (list-price estimates, not bills): D $0.381754, E $0.064107 from the
call logs ([dsum], [esum] `modelCallCosts`).

### 4.3 Cap, alerts, bounds and stack hours

- **Course cap: $25 cumulative**, including Phases 12 to 14, AWS usage covered by credits, Anthropic and Voyage
  ([budget] line 7, professor approval condition 5). The run log's ceiling with the 30 % reserve was $17.50
  ([rs] line 317).
- **Budget alerts:** AWS budget $25 with alert thresholds $13, $19 and $22 (`budget_alert_thresholds_usd`, in the
  full plan at `a41ad5c`, [rs] line 93).
- **Cost bounds in the approval records** (`max-cost-usd`; each equals the manifest's `costBoundUsd` unless noted):

  | Run | Record bound |
  |---|---|
  | A1-r5, A2-r5, A3-r5 | $0.45 each |
  | A4-r5, A4-r5-r1, A4-r5-r2 | $0.25 each |
  | B1 | $0.76 (B's total bound over B1 to B4: $6.36) |
  | B2 / B3 | $0.60 / $0.99 |
  | B4, B4-r1, B4-r2, B4-r3 | $4.01 each (experiment records). Batch records: B4 $4.01; r1 and r2 $0.50; r3 $3.10 |
  | B4 diagnostic pass; rerun passes 1 and 2 (batch records) | $3.10 each |
  | C, C-r2, C-r3 | $0.30 each |
  | D-r1 | $2.50 |
  | E-r2 | $0.68 |
  | F | $0.10 |

  Sources: the `human-gate-experiment-*.md` and `human-gate-batch-*.md` records under `docs/agent-runs/phase-15/`.
  The B4-r3 experiment record was signed with its running-cost box left **unticked**, a decision the human recorded
  ("Commit as is."). On conservative bounds, $13.77 + $4.01 = $17.78 is above the $17.50 line ([rs] lines 379-382).
- **Stack hours:** the idle stack costs about $0.14 to $0.20 per hour on `db.t4g.medium` ([budget] line 19;
  [rs] line 418), and about $0.55 per hour with the Neptune writer on `db.r6g.large` ([rs] line 508). The r6g.large
  class adds $0.2357 per hour at public prices ([rs] line 465). The full stack was up from 2026-11-21 14:03 ([rs]
  line 418) to the teardown on 2026-11-23, about 00:47 to 01:05 ([rs] line 512).

### 4.4 Phase 17 redeploy window (an estimate and the billed change)

No account cost call was made for the Phase 17 window ([rplan] header and section 2; [p17rs]). The table below is
derived from public prices. On 2026-11-30 the human read the bills (section 4.1): the billed change since 2026-11-23
is +$2.48 (derived), below the window estimate of about $3.5 to $4.4. Neither figure is the window's exact cost: the
reading is a lower bound (billing lags by up to about a day, and the cleanup ended at about 06:47Z that day), and
the change also holds anything else billed between 2026-11-23 and 2026-11-30.

| Item | Estimate | Source |
|---|---|---|
| Idle stack per hour (Neptune `db.t4g.medium`, internal ALB, one API and one graph task, public IPv4, keys, alarms) | about $0.16; planned at $0.20 | [rplan] section 2.1 |
| Stack time: bootstrap apply at 2026-11-29T09:31:30Z to the end of the cleanup at about 2026-11-30T06:47Z, about 21.3 h (derived from the two times; the run log says "about 21 h") | about 21.3 x $0.16 = $3.4 to 21.3 x $0.20 = $4.3 (derived) | [p17rs] WINDOW START, "tear down now" and cleanup entries |
| One-off AWS use and model calls, as estimated at 2026-11-29T23:48Z | about $0.15 | [p17rs] 23:48Z entry |
| G model calls (included in the row above; not added again) | $0.04309 (explain counters) | [gsum] |
| **Window total** | **about $3.5 to $4.4** | derived |

The plan priced a window of at most 6 hours at about $1.21 expected and about $4.80 at most ([rplan] section 2.3).
The human extended the window for the demonstration ("until i done the demo") and then decided "tear down now" on
2026-11-30 about 06:20Z, so the stack ran about 21 hours ([p17rs]). The orchestrator's note at the extension put
the $5 window bound at about 2026-11-30T09:30Z; the teardown finished before that ([p17rs] 12:40Z entry). Real
queries in the window: 20 of the 30 the plan allowed (3 smoke tests, 12 in G, 2 demo checks, 3 in the rehearsal;
attempt 1's 11 POSTs were refused at authentication) ([p17rs]). G's record bounded it at $0.75 [gr7b]. With the
plan's "about $6 to $10" spent before the window ([rplan] section 2.3), the project total is about $9.5 to $14.4 by
estimate, inside the $25 cap. The human's billed reading of 2026-11-30 is $6.89, a lower bound (section 4.1); no
final bill is recorded.

## 5. Failures and attempts

Nothing below was discarded. Each raw directory is kept under `target/`, and each redacted copy is under [xcopies]
unless noted ([fr] `runSelection`).

**Experiment A** (any code change outside `docs/agent-runs/` restarts the chain from A1 at a new attempt number):

- A1 (attempt 1), 2026-11-21 14:51 to 15:05: SUCCEEDED ([rs] line 107).
- A2 (attempt 1), 15:16 to 15:18: FAILED. ER task exit 4 DEPENDENCY; runner exit 3. "model clients not built: voyage-4-lite needs
  models.embeddingProvider = voyage": the ER task had no embedding provider ([rs] lines 112-113). Fixed in Terraform
  (P15-WO-21a), so A restarted at attempt 2.
- A1-r2 SUCCEEDED and A2-r2 SUCCEEDED ([rs] lines 122 and 124).
- A3-r2, 16:23 to 16:31: FAILED. `NoSuchMethodError` in `ScalaRuntime.wrapRefArray`: the Scala 2.13 jar ran on EMR's
  Scala 2.12 Spark ([rs] lines 126-127 and 129). Fixed by a staged Apache Spark 3.5.9 for Scala 2.13 (P15-WO-24),
  so A restarted at attempt 3.
- A1-r3 and A2-r3 SUCCEEDED ([rs] lines 144 and 148).
- A3-r3, 18:41 to 18:55: FAILED. "Wrong FS": the pass-through copy opened a curated-bucket file with the
  graph-bucket S3A FileSystem ([rs] line 150). Fixed in the Spark module (P15-WO-26), so A restarted at attempt 4.
- A1-r4 and A2-r4 SUCCEEDED ([rs] lines 163 and 165).
- A3-r4, 21:04 to 21:19: FAILED. `ClassNotFoundException` for EMR's `DirectFileOutputCommitter` on the Apache Spark
  classpath ([rs] lines 166-167). Fixed by a committer setting (P15-WO-32), so A restarted at attempt 5.
- A1-r5, A2-r5 and A3-r5 SUCCEEDED ([rs] lines 175, 177 and 180).
- A4-r5, 23:31: FAILED. Loader task exit 4 DEPENDENCY; runner exit 3. The Voyage key was not read (`SdkClientException`); judged intermittent
  ([rs] lines 181 and 183).
- A4-r5-r1, 23:50 to 23:57: runner exit 3; loader task exit 5, INCOMPLETE (PARTIAL: Neptune loads pending) ([rs] line 187). **Naming departure:**
  the retry is named `p15-a4-loader-10k-r5-r1` with `--attempt 5`. This departs from the documented canonical-ID
  retry rule. The human accepted it knowingly ("Yes, r5-r1 retry", [rs] line 184).
- A4-r5-r2, 2026-11-22 00:03 to 00:05: SUCCEEDED; the run is COMPLETED ([rs] line 189).

**Experiment B.** B's attempt numbers start at 6. The Hadoop output root is keyed by attempt number alone, and
Experiment A had used attempts 1 to 5 under `out/attempt-<n>/`, so B1 attempt 1 was refused ([rs] lines 226-227).
B then used attempt numbers A never used: 6, then 7 and 8 after each fix.

- B1 attempt 1, 2026-11-22 05:25: FAILED before any AWS write. The attempt-keyed output prefix `out/attempt-1/` had
  already been used by A ([rs] line 226).
- B1 attempt 6, 05:50: FAILED in 2 s, no cluster. EMR refused a Spot task fleet with target 0 (ValidationException)
  ([rs] line 228). Fixed by P15-WO-42.
- B1 attempt 7, 06:38 to 07:00: SUCCEEDED, with scale-out and scale-in ([rs] line 237).
- B2 attempt 7, 07:07: FAILED. ER task exit 6 REFUSED (runner exit 3), `NegativeArraySizeException`. A 32-bit overflow in UTF-8 encoding of
  the 813 M-character candidates file ([rs] lines 238 and 241; no redacted copy, [fr]). Fixed by P15-WO-43, so B
  restarted at attempt 8.
- B1, B2 and B3 attempt 8 SUCCEEDED ([rs] lines 249, 251 and 262).
- B4, 15:48 to 16:18: runner exit 3; loader task exit 5, INCOMPLETE (PARTIAL) (both Neptune loads later found FAILED) ([rs] lines 280-293 and 353).
- B4-r1, 18:55: runner exit 3; no task started. All 16 input reads failed on an expired AWS sign-in, which the check reported as
  "changed" inputs ([rs] lines 305-311).
- B4-r2, 19:30: runner exit 3; loader task exit 5, INCOMPLETE (PARTIAL). It found B4's loads FAILED and resubmitted them ([rs] lines 332-353).
- B4-r3, 20:06: runner exit 3; loader task exit 5, INCOMPLETE (PARTIAL), same shape. The record's stop rule applied: no r4 ([rs] lines 384-390).
- Outside the experiment (direct batch tasks, no runner): the first `--execute` of the B4 diagnostic pass was
  refused with "NoCredentials" before any execution was created, because no `--deployer-profile` was given ([rs]
  line 444). The rerun of the diagnostic pass, 22:23 to 22:26, loader task exit 5 (INCOMPLETE), recorded the OOM
  cause ([rs] lines 443-449). Rerun pass 1, 2026-11-23 00:16 to 00:19, loader task exit 5 (INCOMPLETE), resubmitted at LOW on db.r6g.large. Rerun pass 2,
  00:37 to 00:39, loader task exit 0, COMPLETED (section 2.2).

**Experiment C:**

- C attempt 1, 2026-11-21 17:56: FAILED. Every `send-message-batch` exited 252 (ParamValidation, input through
  `/dev/stdin`), so 0 of 300 messages were accepted. The runner was cut off, so there is no run record ([rs] lines
  145 and 147). Redacted copy made with `--no-raw-sums` ([rs] line 545).
- C-r2: runner exit 3, a collector defect (section 2.4). C-r3: runner exit 3, a collector timing race (section 2.4).

**D, E and F:** D-r1, E-r2 and F SUCCEEDED. The manifests `p15-d-query-load`, `p15-e-retrieval-modes` and
`p15-e-retrieval-modes-r1` were never run ([fr]).

**Around the experiments** (not experiment runs):

- The first full apply failed: "The field \"AllocationStrategy\" is not supported by Step Functions" ([rs] line 95).
- The smoke test after A4 had a 504 and five abstentions before it passed at 2026-11-22 00:26:14 ([rs] lines
  190-195).

**Experiment G (Phase 17):**

- G attempt 1 (`p17-g-elasticity`), 2026-11-29 10:49:55 to 11:01:37: FAILED, runner exit 4 ([gfrec]). The API auth
  header file was stale: it had been written on 2026-11-21 for the Phase 15 stack, and the step that writes it for
  the new stack was skipped. All 15,017 requests answered HTTP 401, except 5 with status 0 at the kill
  ([gfcount] `requestsSent`; [gfsum] `phases`). Its 11 query POSTs were refused at authentication, before any
  workflow, so the model cost was $0 ([gfsum] `modelCostUsdEstimate`). Both services stayed at 1 task, with no
  scaling event. The orchestrator noticed at about 10:55; the human stopped the runner with Ctrl-C at about 11:01,
  and the orchestrator ended the two load processes by process ID on the human's word at 11:01:33. The raw output
  is kept unchanged as a failed attempt ([gfail]; [p17rs] 10:49:55Z entry).
- Retry: manifest `p17-g-elasticity-r1` with the same command, bounds, load and query set, plus an authentication
  fail-fast (rule `experiment-auth-fail-fast/1`: if the first 3 completed requests all answer 401 or 403, the run
  stops before the burst with exit 5). Reviewed (P17-RD-WO-04, APPROVE); the tests on the final bytes gave "Ran 463
  tests ... OK" and 24 of 24 G mutants killed ([p17rs]; [gr7b]). G-r1 SUCCEEDED (section 2.8).

**Around the Phase 17 redeploy** (not experiment runs; [p17rs]):

- The first full deploy applied 247 resources and 3 imports, then stopped: "service graph did not become stable".
  The graph deployment's circuit breaker had stopped three tasks, each "Essential container in task exited" with
  exit 2, at 09:46:49, 09:48:34 and 09:49:45, before the model keys were in place (the services exit 2 when a key
  is missing at startup). The API service recovered by itself. The image-only deploy to `da9fe95` made a new graph
  task definition and the service came up; no manual service update was made. The apply line is in [gapply]; the
  waiter error and the stopped tasks come from the human's read-only diagnosis in [p17rs] (about 10:05Z entry); the
  recovering deploy is [gdep].
- Loader attempt 1, 10:18:03 to 10:20:09: FAILED, exit 5 INCOMPLETE (rule `storage-loader/14`; 79 entries: 12
  LOADED, 10 SUBMITTED, 57 NOT_SELECTED, none FAILED), waiting on the two Neptune bulk loads, the known pattern of
  item 11 in section 6. Attempt 2 under a new record, 10:23:39 to 10:25:14: SUCCEEDED, exit 0 ([gload1]; [gload2]).
- The human's AWS sign-in expired twice (during the full apply, and at about 11:15 before G-r1); each time the
  human signed in again.
- Cleanup list mode run with the read-only profile failed twice at `terraform plan -destroy`, because the Terraform
  provider cannot use that sign-in; the orchestrator's command had left out the read-only key export step of the
  Terraform README. Nothing was changed. The third run, with the keys exported, listed 251 ([gclist]).

## 6. Limitations

Each item is checked against the cited evidence.

1. **Dataset skew.** Both DBLP prefixes are head prefixes of `reference/` and `data/` records, with no conference or
   journal papers. The human kept them and stated the skew as a limitation ([rs] line 79).
2. **Enrichment inputs are bounded samples.** OpenAlex and Crossref are samples; **the ORCID input is three synthetic
   files** (`orcid-synthetic-9999-0000-0000-*.xml` in [ca] `inputChecksums`; [rs] line 102).
3. **Hadoop candidate cap K=5 in B.** B's ER input would not fit without it. The cap kept 774,173 match candidates
   and dropped 3,193,055 (rule `blocking-candidate-cap/1`) ([rs] lines 211 and 249). A ran uncapped. ER also hit its
   per-task caps: A's WORK task overflow 365,963 [ca], and B's RESEARCHER_IDENTITY overflow 353,955 [cb]. A's
   blocking job counted 8 oversized blocks and 6,511 block-overflow members ([rs] line 107).
4. **ER model calls that failed closed.** Adjudication was capped at 100 provider calls. A2-r5 had 91 decided and 9
   malformed, failed closed; B2 had 91 and 9. 24,693 (A) and 23,440 (B) candidates were skipped at the call budget
   ([ca], [cb] `er.decisionsPerTask.llm`). Model decisions vary between runs: A2-r2 to A2-r5 failed closed 5, 7, 5
   and 9 ([rs] lines 124, 148, 165 and 177).
5. **DynamoDB writes above the planned arithmetic.** B4 wrote 975,287 items against the 430,980 the manifest's cost
   arithmetic allowed. At most $1.22 against $0.539 planned ([rs] line 291).
6. **Vector cap.** At most 10,000 real vectors in all [prof]. A loaded 1,000 of 28,976 summaries (27,976 withheld).
   B loaded 8,397 of 164,071 (155,674 withheld). The vector ledger then stood at 10,000 of 10,000 ([ca], [cb]
   `vectorsWithheldByCap`; [rs] line 290). E's vector scores measure this subset only [esum].
7. **D's levels and no API scale-out in D.** D ran 1, 3, 5 and 10 clients, not 50 or 100. The API never scaled out
   in D, and why is not verified (section 2.5). In Phase 17, G held about 247 API requests per minute for 10
   minutes and the API scaled out 1 to 3 and back in to 1 (section 2.8). G's load was mostly reads and replays,
   with 12 real queries, so it does not show the API scaling under query load.
8. **The retrievers were one ECS service in Phase 15.** Graph retrieval, vector retrieval and synthesis ran in-process
   in one service, not separate services ([mD] `apiScaling`, "amendment 3"). Every Phase 15 run on this page used
   that shape. Late fix P10-LATE-01 (2026-11-28, after Phases 15 and 16) moves graph retrieval to a separate ECS
   service, `graph`: CPU target tracking at 60 %, 1 to 2 tasks, a p95 latency alarm at 5 s
   (`envs/course/course.tfvars`; [infra report](agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md)).
   The Phase 17 redeploy ran it live on 2026-11-29 ([gdesc]): the smoke tests' step 4b fetched a researcher node
   through it ([gsmoke]), and G sent it 14,041 requests, all 200 ([gsum] `phases`). It did **not** scale in G
   (CPU average max 48.0 % against its 60 % target, section 2.8), so it has no scale-out evidence. Vector retrieval
   and synthesis stay in the API service.
9. **OpenSearch was not built** [p12gate]; E has no fourth mode.
10. **The B4 departure and the Neptune class difference.** B's load completed only through direct batch tasks after
    loader and Neptune changes, on `db.r6g.large`, while A loaded on `db.t4g.medium`. Not like-for-like (section
    2.2).
11. **Loader resumes and `statusPolls = 1`.** Each loader pass polls Neptune once (`statusPolls: Int = 1`,
    `modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala` line 635). A pass therefore never
    sees its own Neptune load finish, and the next pass records it. A needed three passes and B's fix two ([rs] lines
    187-189, 355 and 488-499).
12. **E's abstentions.** 13 of 34 answerable questions abstained, including all 10 text-style questions. There is no
    title-lookup operation (section 2.6).
13. **The before-cleanup `get-resources` inventory was missed.** It cannot be made after the fact. The signed
    242-address destroy list and the apply stand in for it [inv].
14. **The demo video was recorded with no live stack.** The human deferred it in Phase 15 ("do
    demo later", [wo56]; [rs] line 567). In Phase 17 the stack was redeployed, but on 2026-11-30 the human decided
    "tear down now" with no live recording ([p17rs]). The human recorded the video on 2026-11-30 from archived
    evidence and the results of 2026-11-29: <https://youtu.be/5lEImj1jUN8>.
15. **Graph size against the course minimum.** The course assignment recommends at least 1,000,000 graph edges in the scale
    experiment, "subject to course budget". B's Neptune edge files hold 428,776 rows: AUTHORED 120,440 +
    PUBLISHED_IN 28,066 + COAUTHORED_WITH 280,150 + HAS_TOPIC 120 + AFFILIATED_WITH 0, the PARQUET entries of [cb]
    `spark.entries`. The professor approved reduced work counts [prof].
16. **EMR pending work (YARN): resolved by P15-WO-57.** The item is kept so the numbering stays. Before P15-WO-57 the
    derived set showed EMR capacity and duration only, and pending work was only in the raw EMR CloudWatch exports
    (`emr/<hadoop|spark>/cloudwatch-emr-metrics.json`, raw times in -06:00). P15-WO-57 (rule `experiment-derive/3`)
    now derives, for each of the five EMR runs, `emr-metrics.csv` (every label and point, `at` in UTC, raw value in
    `atRaw`), `emr-metrics.svg` (pending work, capacity and YARN memory on one UTC axis) and `emrMetrics` in
    `provenance.json` (per label: points, max and first time of the max) [wo57]. Links are in section 3. code-reviewer
    approved with conditions [r57].
    - **What the values are.** Each point is the CloudWatch **Maximum per 60 s period** (`GetMetricData` with
      `"Period": 60` and `"Stat": "Maximum"`, `experiments/pipeline/collect_pipeline.py` lines 111-114 [cp]). A point
      is the highest value seen in that minute. It is not a level sampled at that instant and not an average ([r57]
      finding 1).
    - **Peaks** (UTC; `emrMetrics` `max` and `firstMaxAt` in each run's `provenance.json`):

      | Run | ContainerPending peak | AppsPending |
      |---|---|---|
      | A1-r5 [pA1] | 12 at 2026-11-21T22:52:00Z | peak 1 at 22:51:00Z |
      | A3-r5 [pA3] | 16 at 2026-11-21T23:17:00Z | **0 throughout** (10 points, all 0) |
      | B1 attempt 7, raw-run-03 [pB1a7] | 14 at 2026-11-22T06:46:00Z | peak 1 at 06:45:00Z |
      | B1 attempt 8, raw-run-04 [pB1a8] | 12 at 2026-11-22T08:49:00Z | peak 1 at 08:48:00Z |
      | B3 [pB3] | 32 at 2026-11-22T14:49:00Z | **0 throughout** (21 points, all 0) |

      For A3-r5 and B3, AppsPending has no peak time. `firstMaxAt` there is only the first point's time, because
      the series is 0 throughout ([r57] finding 2).
    - **Labels with 0 points.** In all five runs: TotalNodesRequested, TotalNodesRunning, TaskNodesRunning and
      TaskNodesPending. A1-r5 and A3-r5 also have no points for TotalUnitsRequested and TotalUnitsRunning
      (`emrMetrics` in [pA1] to [pB3]; [wo57]). The plot legend names a plotted label with no points "(0 points)"
      ([ereadme]); TotalNodesRequested, TotalNodesRunning and TaskNodesRunning are not plotted (none of the five
      `emr-metrics.svg` files names them).
    - These peaks match the values read by hand from the raw copies in the P15-WO-56 text of this item (A1-r5 12,
      A3-r5 16, B1 attempt 7 14, B1 attempt 8 12, B3 32). They are now derived by
      `experiments/derive/derive_tables.py`, which reads the raw files through its SHA256SUMS check [wo57].
17. **One embedding worker.** `max_workers` is 1 (gate decision P13B-R6-01), so C and F show 0 to 1 to 0 only
    (section 2.4).
18. **EMR CPU was collected after the run, at 5-minute resolution.** The run-time collector queried only
    AWS/ElasticMapReduce, which has no CPU metric [cpujson]. The EC2 `CPUUtilization` values in `emr-cpu.csv`, `emr-cpu.svg` and `emrCpu` (links in
    section 3) come from the post-run collection [cpucol], fetched read-only on 2026-11-23 (`collectedAtUtc`
    2026-11-23T20:27:28Z), not at run time. code-reviewer approved P15-WO-59 with commit-time conditions only [r59].
    - **Collected after the run.** The points were fetched from CloudWatch after the runs; the runs themselves did
      not capture them. `INDEX.json` and every `emrCpu` mark them `"collectedAfterRun": true` [idx]. Three earlier collection loops
      the same day failed with an expired session; that is recorded from the orchestrator session and "cannot be
      checked from these files" [cpujson].
    - **Resolution.** "the instances had basic monitoring, so CloudWatch returned 5-minute data points although
      Period 60 was requested" (`resolutionNote` [cpujson]; `observedPointSpacingSeconds` 300 in each `emrCpu`).
      Each instance has 2 to 6 points per statistic, 98 rows in all ([pA1] to [pB3] `emrCpu`; [r59]). A short peak
      inside a 5-minute period shows only through that period's Average and Maximum.
      `observedPointSpacingSeconds` is the smallest gap, so a single missing point would not be flagged ([r59]
      re-review, INFO).
    - **Peak times are period starts.** "CloudWatch timestamps are period starts: a point or peak time covers the
      period that begins then" (`emrCpu.timestamps`; [r59] finding 6). A peak at 14:50Z covers 14:50 to 14:55.
    - **Peaks** (percent, rounded to 3 decimals; time is the first period start of the maximum; `emrCpu` `max` and
      `firstMaxAt` in each run's `provenance.json`):

      | Run | Instance (role) | Average peak | Maximum peak |
      |---|---|---|---|
      | A1-r5 [pA1] | `i-057c5bcc8466c7b77` (MASTER) | 23.369 at 2026-11-21T22:45:00Z | 41.962 at 22:45:00Z |
      | A1-r5 [pA1] | `i-055083111ffd05829` (CORE) | 47.962 at 22:50:00Z | 60.148 at 22:50:00Z |
      | A3-r5 [pA3] | `i-0af10f8a4aa8ba66e` (MASTER) | 25.604 at 2026-11-21T23:10:00Z | 46.258 at 23:10:00Z |
      | A3-r5 [pA3] | `i-09e3e29f69420b8e6` (CORE) | 44.413 at 23:15:00Z | 85.506 at 23:15:00Z |
      | B1 attempt 7, raw-run-03 [pB1a7] | `i-05189e1b03a53a5c9` (MASTER) | 20.779 at 2026-11-22T06:40:00Z | 50.328 at 06:40:00Z |
      | B1 attempt 7, raw-run-03 [pB1a7] | `i-05a975dfee46689e7` (CORE, original) | 54.749 at 06:45:00Z | 64.687 at 06:45:00Z |
      | B1 attempt 7, raw-run-03 [pB1a7] | `i-0b2cda8dcfbce383e` (CORE, added by scale-out) | 14.247 at 06:50:00Z | 28.117 at 06:50:00Z |
      | B1 attempt 8, raw-run-04 [pB1a8] | `i-0879cbe83044daf5f` (MASTER) | 19.239 at 2026-11-22T08:45:00Z | 48.244 at 08:45:00Z |
      | B1 attempt 8, raw-run-04 [pB1a8] | `i-09ecff85f6cbe526b` (CORE, original) | 48.620 at 08:50:00Z | 69.001 at 08:50:00Z |
      | B1 attempt 8, raw-run-04 [pB1a8] | `i-02544244e39e9417d` (CORE, added by scale-out) | 8.864 at 08:55:00Z | 21.297 at 08:55:00Z |
      | B3 [pB3] | `i-0dabcbd46899afa6a` (MASTER) | 22.086 at 2026-11-22T14:45:00Z | 46.040 at 14:45:00Z |
      | B3 [pB3] | `i-09553a43c7ee605cc` (CORE, original) | 70.840 at 14:50:00Z | 88.978 at 14:50:00Z |
      | B3 [pB3] | `i-048d8cd2d8d330149` (CORE, added by scale-out) | 22.641 at 15:00:00Z | 53.874 at 14:55:00Z |

      "Added by scale-out" is the CORE node whose `CreationDateTime` in the run's raw `list-instances.json`
      [xcopies] (raw -06:00, converted to UTC) equals the scale-out request time in section 2.2; "original" is
      the other CORE node.
19. **G is one run on a small graph (Phase 17).** G ran once, from one client host, on the Phase 7 sample run
    `run-9e35908d…` (631 nodes and 750 relationships when the local service loads the same run as a fixture,
    [README, "Bounded local sample"](../README.md#bounded-local-sample)), not on A's or B's
    graph, which were not reloaded. No EMR run took place in the Phase 17 window. The graph service stayed below its
    CPU target, so a graph scale-out was not shown; a larger graph or a CPU-heavier route was not tried. The API's
    refusal of `/v1/graph/*` (404 in role `api`) cannot be reached from outside and was shown only by offline tests
    ([p17rs], 10:25:42Z entry). Section 2.8.

## 7. Cleanup and inventory

- **Teardown:** under the signed record `human-gate-cleanup-course-2026-11-23.md` (environment `course`,
  destroy-count 242), the human ran `scripts/cleanup.sh --env course --execute`, about 2026-11-23 00:47 to 01:05.
  Result: "Apply complete! Resources: 0 added, 0 changed, 242 destroyed." and "cleanup complete; ScholarChainReadOnly
  kept" ([rs] lines 511-517). The first `--execute` stopped at the record check before any change, because the
  record was not yet committed ([rs] line 511).
- Destroyed with their data: Neptune (no final snapshot), the 7 S3 buckets, S3 Vectors, DynamoDB, the stored API
  tokens, ECR, the log groups and the budgets ([rs] line 516).
- **Inventory after cleanup** [inv]: Terraform state 0 resources; `cleanup.sh` list mode "nothing is deployed in
  course"; `get-resources` 92 tagged entries, each explained, none billable (75 INACTIVE task definitions, 12
  terminated EMR clusters, 2 deleted ECS services, the INACTIVE ECS cluster, 2 stale gateway endpoint entries); 0
  active EMR clusters; no VPC endpoints. **No live billable resource remains.** The `ScholarChainReadOnly` role is
  kept on purpose.
- After the teardown, `course.tfvars` was reverted to `db.t4g.medium` as a commit only (P15-WO-52;
  `infra/terraform/envs/course/course.tfvars` line 68).

**Phase 17 redeploy teardown** ([p17rs], 2026-11-30 entries):

- **Inventory before** [ginvb], 2026-11-30T06:24:07Z, `get-resources` under the read-only role with the tags
  `Project=ScholarChain` and `Environment=course`: 259 tagged entries (ecs 105, ec2 56, dynamodb 19, cloudwatch 15,
  elasticmapreduce 12, logs 9, s3 7, s3vectors 6, rds 6, elasticloadbalancing 5, secretsmanager 3,
  application-autoscaling 3, states 2, sqs 2, ecr 2, cloudfront 2, budgets 2, sns 1, iam 1, events 1). It includes
  inactive entries of earlier phases. This closes the gap of item 13 for this teardown.
- **List mode** [gclist], 06:25:08Z: blockers 0; preserve prefixes `evidence/` and `log-exports/` 0 objects each;
  3 KEEP (the read-only role, its attachment and inline policy); "DESTROY count: 251"; "nothing changed".
- **Teardown** [gcexe], under the signed record [gr8] (destroy-count 251): `cleanup.sh --env course --execute`
  from 06:25:49Z, "Apply complete! Resources: 0 added, 0 changed, 251 destroyed." and "cleanup complete;
  ScholarChainReadOnly kept", at about 06:47Z. The record's condition was the human's word that the demonstration
  was recorded; the human's "tear down now" took its place, and the record was not edited ([p17rs]).
  `cleanup.sh --env course --anthropic-secret` in list mode then found "the state holds no resources: nothing to
  do (nothing was changed)" [gcanth].
- Destroyed with their data: the Neptune writer, the 7 S3 buckets, S3 Vectors, the DynamoDB tables, the three
  Secrets Manager entries, ECR with its images, CloudFront, the load balancer and the VPC ([gcexe]).
- **Inventory after** [ginva], about 06:50Z: 154 tagged entries, and `terraform state list` printed nothing, 0
  resources [gstate]. The 154 are ecs 105, ec2 37 and elasticmapreduce 12. ecs: 99 deregistered task-definition
  revisions, which ECS keeps listed as INACTIVE, plus 3 services, 1 cluster and 2 tasks destroyed in this run. ec2:
  33 security-group rules, the default security group, 2 VPC endpoints and the flow log, each destroyed in this run
  per the log. elasticmapreduce: 12 terminated clusters of earlier phases. The run log reads the ecs and ec2
  entries as tag-index lag: "no Neptune (rds 0), no load balancer, no CloudFront, no DynamoDB, no S3, no S3 Vectors,
  no Secrets Manager, no SQS, no Step Functions entry left". A second inventory to show the stale entries cleared
  was suggested and is not recorded.
- Retained on purpose: the `ScholarChainReadOnly` role. The human removed the local API auth header file after the
  cleanup ([p17rs]).

## 8. Sources

[rs]: agent-runs/phase-15/run-status.md
[wo56]: agent-runs/phase-15/work-orders/P15-WO-56.md
[derived]: agent-runs/phase-15/verification/derived/
[replay]: agent-runs/phase-15/verification/test-logs/derive-all-replay-wo56.log
[idx]: agent-runs/phase-15/verification/derived/INDEX.json
[ca]: agent-runs/phase-15/verification/derived/combined/combined-a/experiment-summary.json
[cb]: agent-runs/phase-15/verification/derived/combined/combined-b/experiment-summary.json
[xcopies]: agent-runs/phase-15/verification/experiments/
[c2]: agent-runs/phase-15/verification/experiments/p15-c-embedding-backlog-r2/raw-run-01/summary.json
[c3]: agent-runs/phase-15/verification/experiments/p15-c-embedding-backlog-r3/summary.json
[c3re]: agent-runs/phase-15/verification/experiments/p15-c-embedding-backlog-r3-recheck/scaling-activities-recheck.json
[dsum]: agent-runs/phase-15/verification/experiments/p15-d-query-load-r1/summary.json
[dcw]: agent-runs/phase-15/verification/experiments/p15-d-query-load-r1/aws/cloudwatch-metrics.json
[esum]: agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/summary.json
[fsum]: agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/summary.json
[fph]: agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/phases.jsonl
[fcw]: agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/aws/cloudwatch-metrics.json
[b4d]: agent-runs/phase-15/verification/b4-diagnose/neptune-failure-steps.redacted.json
[b4r]: agent-runs/phase-15/verification/b4-rerun/
[inv]: agent-runs/phase-15/verification/inventory-after-cleanup/README.md
[price]: agent-runs/phase-15/verification/public-pricing-2026-11-20.md
[budget]: agent-runs/phase-15/drafts/budget-plan.md
[rd]: agent-runs/phase-15/human-gate-experiment-p15-d-query-load-r1.md
[r51]: agent-runs/phase-15/reviews/P15-WO-51-code-reviewer.md
[wo31]: agent-runs/phase-15/agent-reports/P15-WO-31-experiment-engineer.md
[prof]: agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md
[p12gate]: agent-runs/phase-12/human-gate.md
[mD]: ../experiments/p15-d-query-load-r1/manifest.json
[fr]: ../experiments/derive/final-runs.json
[da]: ../experiments/derive/derive_all.py
[sr]: ../experiments/pipeline/stage_run.py
[re]: ../scripts/run-experiment.sh
[rbt]: ../scripts/run-batch-task.sh
[wo58]: agent-runs/phase-15/work-orders/P15-WO-58.md
[wo57]: agent-runs/phase-15/agent-reports/P15-WO-57-experiment-engineer.md
[r57]: agent-runs/phase-15/reviews/P15-WO-57-code-reviewer.md
[final57]: agent-runs/phase-15/verification/test-logs/derive-all-final-wo57.log
[pA1]: agent-runs/phase-15/verification/derived/runs/p15-a1-hadoop-10k-r5_raw-run-01/provenance.json
[pA3]: agent-runs/phase-15/verification/derived/runs/p15-a3-spark-10k-r5_raw-run-01/provenance.json
[pB1a7]: agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/provenance.json
[pB1a8]: agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/provenance.json
[pB3]: agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/provenance.json
[cp]: ../experiments/pipeline/collect_pipeline.py
[ereadme]: ../experiments/README.md
[wo60]: agent-runs/phase-15/work-orders/P15-WO-60.md
[wo59o]: agent-runs/phase-15/work-orders/P15-WO-59.md
[wo59]: agent-runs/phase-15/agent-reports/P15-WO-59-experiment-engineer.md
[r59]: agent-runs/phase-15/reviews/P15-WO-59-code-reviewer.md
[r60]: agent-runs/phase-15/reviews/P15-WO-60-code-reviewer.md
[final59]: agent-runs/phase-15/verification/test-logs/derive-all-final-wo59.log
[cpucol]: agent-runs/phase-15/verification/post-run/emr-ec2-cpu/
[cpujson]: agent-runs/phase-15/verification/post-run/emr-ec2-cpu/collection.json
[cpubr]: agent-runs/phase-15/verification/post-run/emr-ec2-cpu/build_requests.py
[p15gate]: agent-runs/phase-15/human-gate.md
[p17rs]: agent-runs/phase-17/run-status.md
[wo17rd]: agent-runs/phase-17/work-orders/P17-RD-WO-06-documentation-engineer.md
[rplan]: agent-runs/phase-17/redeploy-plan.md
[gman]: ../experiments/p17-g-elasticity-r1/manifest.json
[gman0]: ../experiments/p17-g-elasticity/manifest.json
[gr7b]: agent-runs/phase-17/human-gate-experiment-p17-g-elasticity-r1.md
[graw]: agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/
[gsum]: agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/summary.json
[gcount]: agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/counters.json
[grec]: agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/runner/run-record.json
[gfail]: agent-runs/phase-17/verification/experiments/p17-g-elasticity/raw-run-01/
[gfsum]: agent-runs/phase-17/verification/experiments/p17-g-elasticity/raw-run-01/summary.json
[gfcount]: agent-runs/phase-17/verification/experiments/p17-g-elasticity/raw-run-01/counters.json
[gfrec]: agent-runs/phase-17/verification/experiments/p17-g-elasticity/raw-run-01/runner/run-record.json
[gder]: agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/
[gdesc]: agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt
[gsmoke]: agent-runs/phase-17/verification/p17-redeploy/live/smoke/
[gapply]: agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T093943Z/apply.summary.txt
[gdep]: agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T102542Z/deployment.json
[gload1]: agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T101803Z/batch-task.json
[gload2]: agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T102339Z/batch-task.json
[ginvb]: agent-runs/phase-17/verification/p17-redeploy/live/inventory-before-20261130T062407Z.json
[ginva]: agent-runs/phase-17/verification/p17-redeploy/live/inventory-after-20261130T0650Z.json
[gclist]: agent-runs/phase-17/verification/p17-redeploy/live/cleanup-list-20261130T062508Z.summary.txt
[gcexe]: agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt
[gcanth]: agent-runs/phase-17/verification/p17-redeploy/live/cleanup-anthropic-list-20261130T064738Z.log
[gstate]: agent-runs/phase-17/verification/p17-redeploy/live/terraform-state-after-cleanup.txt
[gr8]: agent-runs/phase-17/human-gate-cleanup-course-2026-11-29.md

Source list: [rs] run log; [wo56] this work order; [wo58] the work order for the P15-WO-57 update; [derived] [idx]
[ca] [cb] [replay] [final57] derived set, its WO-56 replay log and its WO-57 final generation log; [pA1] [pA3]
[pB1a7] [pB1a8] [pB3] EMR run provenance (`emrMetrics`, and since P15-WO-59 `emrCpu`), next to each run's
`emr-metrics.csv`, `emr-metrics.svg`, `emr-cpu.csv` and `emr-cpu.svg` (linked in section 3); [wo60] the work order
for the P15-WO-59 update; [wo59o] [wo59] [r59] the P15-WO-59 work order, report and review; [r60] the
P15-WO-60 review; [final59] the WO-59 final generation log; [cpucol] [cpujson] [cpubr] the read-only post-run
EMR EC2 CPU collection, its `collection.json` and its request builder; [p15gate] the Phase 15 gate record; [xcopies] [c2] [c3] [c3re]
[dsum] [dcw] [esum] [fsum] [fph] [fcw] redacted raw copies; [b4d] [b4r] B4 diagnosis and fix; [inv] inventory;
[price] [budget] prices and budget plan; [rd] D approval record; [r51] [wo31] [wo57] [r57] reviews and reports;
[prof] [p12gate] earlier human decisions; [mD] [fr] [da] [sr] [re] [rbt] [cp] [ereadme] manifests, scripts and
the experiments README.

Phase 17: [p17rs] the Phase 17 run log (section "Phase 17 redeploy, 2026-11-29 to 2026-11-30"); [wo17rd] the work
order for this update; [rplan] the redeploy plan and cost estimate; [gman] [gman0] the G-r1 and attempt-1
manifests; [gr7b] the G-r1 approval record; [graw] [gsum] [gcount] [grec] the redacted G-r1 raw copy, its summary,
counters and run record; [gfail] [gfsum] [gfcount] [gfrec] the same for attempt 1; [gder] G's derived tables and
plots; [gdesc] [gsmoke] [gapply] [gdep] [gload1] [gload2] the describe-services listing, smoke-test bodies, the
first full apply, the image-only deployment record and the two loader tasks; [ginvb] [ginva] [gclist] [gcexe]
[gcanth] [gstate] [gr8] the inventories before and after, the cleanup list, execute and key-entry logs, the
Terraform state listing after cleanup and the cleanup record.
