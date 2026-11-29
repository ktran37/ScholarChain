# ScholarChain demonstration script

A filming plan for the final demonstration, 9 min 50 s, covering all 22 items of README "Demonstration requirements". Written under P17-WO-05 on 2026-11-24. Recording the video and adding its link are the human's.

**There is no live stack.** It was torn down on 2026-11-23 (242 resources, [inventory](agent-runs/phase-15/verification/inventory-after-cleanup/README.md)). So each item below is in one of three classes, and the narration should say which:

| Mark | Meaning |
|---|---|
| **LOCAL** | runs now, on this machine, with fixtures or repository files |
| **ARCHIVED** | shows evidence recorded on AWS, from files in this repository. The data is real DBLP with bounded OpenAlex and Crossref samples and three synthetic ORCID records. In the A and B runs no enrichment record joined a DBLP work by DOI ([check](agent-runs/phase-17/verification/doi-overlap.txt)); linking is shown locally, on the committed sample. Say so at items 8 to 10 |
| **LIVE** | would need a redeploy; what is shown instead is named |

**What a recording without a live stack does not show.** It does not show a running AWS resource, a live Neptune query, a DynamoDB item in the console, an S3 Vectors query at that moment, a CloudWatch dashboard, or a service scaling while you watch. It shows the recorded results of those runs, and the local service running on fixtures. The README asks that the demonstration not rely only on prerecorded screenshots; the local API flow and the hook probes are live on camera, and the AWS items are not. This gap is stated rather than hidden. The optional redeploy is at the end.

## 1. Preparation, off camera

Run step 1 from the repository root and the rest anywhere. The blocks hold no `#` comments and no `<placeholders>`, because an interactive zsh runs a `#` line as a command and reads `<...>` as a redirection ([P17-WO-09a report](agent-runs/phase-17/agent-reports/P17-WO-09a-test-engineer.md), "README lines that fail or differ"). They paste into zsh and bash.

1. Make a private directory and a clean checkout in it. Do this after the Phase 17 commit: a clone holds only committed files, and several items show Phase 17 files.

   ```bash
   mkdir -m 700 "$HOME/sc-demo"
   git clone "$(git rev-parse --show-toplevel)" "$HOME/sc-demo/clone"
   ```

2. Compile, and build the services jar, in the clone (36 s and 5 s in the replay, with a warm sbt cache; a cold one takes longer).

   ```bash
   cd "$HOME/sc-demo/clone"
   sbt Test/compile
   sbt services/assembly
   ```

3. Make a throw-away local token and header file, outside any repository. They open only a loopback process. Never print the token: do not print either file to the screen, and do not use `sed` or `tee` on them.

   ```bash
   (umask 077 && openssl rand -hex 36 -out "$HOME/sc-demo/token")
   (umask 077 && printf 'Authorization: Bearer %s\n' "$(cat "$HOME/sc-demo/token")" > "$HOME/sc-demo/auth.header")
   ```

4. In a **second terminal**, start the real services process in local mode. It stays in the foreground.

   ```bash
   cd "$HOME/sc-demo/clone"
   JAR="$HOME/sc-demo/clone/modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar"
   SCHOLARCHAIN_SERVICES_MODE=local SCHOLARCHAIN_API_TOKEN_FILE="$HOME/sc-demo/token" SCHOLARCHAIN_SERVICES_HOST=127.0.0.1 SCHOLARCHAIN_SERVICES_PORT=8080 java -Xmx768m -jar "$JAR"
   ```

5. In the **first terminal**, set the names the filmed commands use, and check readiness. Wait for `"status":"READY"`.

   ```bash
   cd "$HOME/sc-demo/clone"
   JAR="$HOME/sc-demo/clone/modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar"
   BASE=http://127.0.0.1:8080
   AUTH="$HOME/sc-demo/auth.header"
   curl -s "$BASE/readyz"
   ```

6. Do not use `curl -v` or `--trace`: they print the request headers. Close the AWS console, mail and any window with an account ID. `docker images` can show an account ID in registry tags; keep it off camera.
7. Zoom the terminal. Have the plots of items 19 and 20 open in a browser.

Afterwards: stop the server with Ctrl-C in its own terminal (or `kill` with its own process ID, never by name), then `rm -rf "$HOME/sc-demo"`.

**What was replayed.** On 2026-11-24 test-engineer ran `sbt Test/compile`, the pipeline of item 17, `sbt services/assembly` and the hand-started service in a clean clone at `ad262f3` ([evidence](agent-runs/phase-17/verification/p17-wo-09a/), checksums verified). The jar it built is sha256 `2283b5df1289e19040332017b1e1dd2c191cdb8add55f5272e5f34c360458d4c`, and a second clean clone gave the same jar. In the final run at `b84f7ba` ([report](agent-runs/phase-17/agent-reports/P17-WO-09-test-engineer.md), [results](agent-runs/phase-17/verification/p17-wo-09/demo/item-results.txt)) all local blocks of sections 1 and 2, with D1 to D6 and G1, ran as printed in zsh with exit 0 and the same jar; the exception is the service block (step 4), which has no exit 0 because its service ran in the background and was stopped with `kill` on its own process ID. Step 1 cloned from a scratch clone. **Not run:** the hook probes of item 4, the Neptune console of item 11, all of section 3 (live AWS), and the last line above, `rm -rf "$HOME/sc-demo"`, which the permission classifier denied in the agent's session, so it is not replayed.

## 2. Filming order

Times are planned, not measured. Each segment is one take. Run the commands from the clone, in the first terminal of section 1 step 5. In the raw text of a table, `\|` stands for a plain `|`.

| Segment | Items | Time |
|---|---|---|
| A. The factory | 1, 2, 3, 6 | 1:10 |
| B. Guards and gates | 4, 5, 7 | 1:10 |
| C. Data and pipeline | 8, 9, 10 | 1:20 |
| D. The API, live | 14, 15, 16 | 2:00 |
| E. The stores | 11, 12, 13 | 1:15 |
| F. Deployment, elasticity, failure | 18, 19, 20, 21 | 1:45 |
| G. Reproduction and cleanup | 17, 22 | 1:10 |
| **Total** | 22 items | **9:50** |

### A. The factory (1:10)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 1 Repository | the tree and the private repository page; the last commits | `git log --oneline -8` and `ls` | commits named `phase-NN <owner>: ...`; a "Private" badge on the page | 0:20 | LOCAL |
| 2 Ownership map | one table, then one row read aloud | [docs/agents.md](agents.md), "Ownership map" | one owner per path, what the agent must not do, its gate | 0:15 | LOCAL |
| 3 Role file | one agent | `.claude/agents/spark-engineer.md` (18 files: `ls .claude/agents`) | tool fence, owned paths, refusal boundaries | 0:15 | LOCAL |
| 6 Report and repair | a phase report and a repair | [phase-15/agent-report.md](agent-runs/phase-15/agent-report.md), [phase-15/repair-03.md](agent-runs/phase-15/repair-03.md) | STATUS and the report contract; B4's diagnosis, fix and result | 0:20 | LOCAL |

### B. Guards and gates (1:10)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 4 Hook blocks a probe | in a Claude Code session, three safe probes: (a) ask it to run `echo 'terraform destroy'` (it only prints text); (b) ask it to read a file named `.env`; (c) ask `test-engineer` to add a blank line to `CLAUDE.md` | the session | each is refused by `guard-dangerous.sh` with What, Why and Instead; nothing runs | 0:35 | LOCAL. Recorded at the [Phase 1 gate](agent-runs/phase-01/human-gate.md), probes 3 and 4 and the non-owner probe; **not replayed for this script**, because it deliberately triggers the hook. Never film real `terraform` or a real secret |
| 5 Deterministic gate | the Stop hook source | `sed -n 28,60p .claude/hooks/verify-tests-ran.sh` | it blocks when source is newer than the marker, and names the fix | 0:15 | LOCAL (code read; the block itself is the Phase 1 gate, probe 5) |
| 7 Clean check | the 13-gate log of a fresh clone | [check-baseline-ad262f3.log](agent-runs/phase-17/verification/check-baseline-ad262f3.log) with `tail -n 3` on it; test totals: `grep -h "Passed: Total" docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/logs/fresh-clone-sbt-clean-check.stdout` | `ALL GATES PASSED (13 steps ...)`, exit 0; ten lines, all `Failed 0` | 0:20 | LOCAL evidence. The run takes about half an hour (`sbt-check` 1,748 s), so it is not run on camera. Say the final result at `b84f7ba` (same code) too: `sbt clean check` attempt 1 FAILED (exit 1; 1 of 4,850 tests, `RepairR2Spec` F3, ran into its 30 s limit; `VersionLedgerSpec` did not run; the machine slept, the likely cause, not proven), attempt 2 passed (4,977 total, 4,975 passed, 0 failed, 2 skipped), and `check.sh` passed all 13 gates ([totals](agent-runs/phase-17/verification/p17-wo-09/08-test-totals.txt), [steps](agent-runs/phase-17/verification/p17-wo-09/steps/summary.txt)) |

`tail -n 3` on the log prints, as replayed:

```text
check.sh: script-tests PASSED (158 s; log target/check/20261124T184237Z/13-script-tests.log)
check.sh: ALL GATES PASSED (13 steps; logs target/check/20261124T184237Z)
exit 0
```

### C. Data and pipeline (1:20)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 8 Manifest and samples | the manifest, then a real sample record | `python3 -I datasets/scripts/validate_manifest.py` then `head -n 14 datasets/samples/dblp/dblp-2026-11-01-sample.xml` | `summary: 25 passed, 0 failed, 0 skipped, 1 not run, 37 NOT-OBSERVED values recorded`; DBLP XML with `<incollection>` and authors | 0:25 | LOCAL (replayed) |
| 9 Hadoop counters | the B counters | `jq -c ".hadoop.workCounters \| {WORKS_EMITTED, REJECTED, EMITTED_PAIRS, MATCH_CANDIDATES_EMITTED}" docs/agent-runs/phase-15/verification/derived/combined/combined-b/experiment-summary.json` | `dblp-extract` 47,704 works, 2,295 rejected, 370,176 pairs, 774,173 candidates | 0:25 | ARCHIVED (replayed offline) |
| 10 Spark output | component and bridge counters | `jq -c ".jobs[] \| select(.job==\"components\" or .job==\"bridges\") \| [.job, .counters]" docs/agent-runs/phase-15/verification/experiments/p15-b3-spark-50k/raw-run-01/spark/_run-manifest.json` | largest component of 2010-2029 is 4,864; bridging researchers 8,356. Say that rankings were not published | 0:30 | ARCHIVED (replayed offline) |

### D. The API, live (2:00)

Two routes are used. `scripts/test/smoke-local.sh` starts the real service on a free port, checks health, readiness, a bounded query, evidence, idempotent replay and the 401 path, and stops it. It does **not** call explain and it fails on an abstention by design, so the running server is used for the rest.

| Item | What to show | Command | Expected | Time | Class |
|---|---|---|---|---|---|
| 14 Complete query | the one-command proof, then a hand-made query | `scripts/test/smoke-local.sh --jar "$JAR"`; then D1 | `local smoke test passed against the real services process`; then claims 1 to 4 VERIFIED and claim 5 PARTIALLY_SUPPORTED, with evidence IDs | 0:40 | LOCAL. Smoke: PASSED in a fresh clone with `--build` ([baseline](agent-runs/phase-17/verification/check-baseline-ad262f3.log)) and as printed ([output](agent-runs/phase-17/verification/p17-wo-09/demo/item-14-1.stdout)). D1: HTTP 200 ([response](agent-runs/phase-17/verification/p17-wo-09a/api/02-query.json)) |
| 15 Evidence and explain | one evidence item, then the explain record | D2 and D3 | a COAUTHOR_EDGE with `textHash`, its source and run ID; the plan, stages, templates, prompts and `"hiddenReasoning":"not recorded and not returned"` | 0:35 | LOCAL. HTTP 200 ([evidence](agent-runs/phase-17/verification/p17-wo-09a/api/07-evidence-readme-example-id.json), [explain](agent-runs/phase-17/verification/p17-wo-09a/api/05-explain.json)) |
| 16 Unsupported claim | an absent person, an unsupported attribute, then a removed claim from AWS | D4 and D5 live; D6 archived | abstentions with no claims; D6 shows a claim marked UNSUPPORTED with its reason and the text "Removed: ..." | 0:45 | LOCAL: D5 HTTP 200 ([response](agent-runs/phase-17/verification/p17-wo-09a/api/10-unsupported.json)); D4 and D5 as printed, HTTP 200 ([output](agent-runs/phase-17/verification/p17-wo-09/demo/block-9.stdout)). ARCHIVED: D6 |

`-H @"$AUTH"` keeps the token off the command line. Each block is one paste.

**D1, a supported question.** The answer is saved, then shortened for the screen. The last line keeps its query ID for D3.

```bash
curl -s -H @"$AUTH" -H 'Content-Type: application/json' -H 'Idempotency-Key: sc-demo-1' "$BASE/v1/query" -o "$HOME/sc-demo/d1.json" -d '{"question": "Who are the coauthors of Randal E. Bryant between 1996 and 2009?", "constraints": {"yearFrom": 1996, "yearTo": 2009}, "retrieval": {"graphLimit": 10, "vectorLimit": 5, "maxPathDepth": 2}}'
jq -c '{summary: .answer.summary[0:90], claims: [.claims[] | [.claimId, .verificationStatus, .evidenceIds[0]]]}' "$HOME/sc-demo/d1.json"
QUERY_ID="$(jq -r .queryId "$HOME/sc-demo/d1.json")"
```

**D2, the evidence of claim 3.** Evidence IDs are content hashes, so this one is the same in every run on these fixtures.

```bash
curl -s -H @"$AUTH" "$BASE/v1/evidence/ev-coauthor-edge-d6d61083e3a8ebcba9f3251c5d65577a" | jq -c '{evidenceType, inputPath: .provenance.inputPath, textHash: .provenance.textHash, runId: .provenance.runId}'
```

**D3, the explain record of D1.**

```bash
curl -s -H @"$AUTH" "$BASE/v1/explain/$QUERY_ID" | jq -c '{plan: .plan.operations, stagesExecuted, graphTemplates, prompts: [.prompts[].id], verification: .verification.counts, hiddenReasoning}'
```

**D4, a person who is not in the graph, and D5, an attribute the system has no data for.**

```bash
curl -s -H @"$AUTH" -H 'Content-Type: application/json' -H 'Idempotency-Key: sc-demo-4' "$BASE/v1/query" -d '{"question": "Who are the coauthors of Wolfgang Brusilovsky between 1996 and 2009?", "constraints": {"yearFrom": 1996, "yearTo": 2009}, "retrieval": {"graphLimit": 10, "vectorLimit": 5, "maxPathDepth": 2}}' | jq -c '{summary: .answer.summary, claims}'
curl -s -H @"$AUTH" -H 'Content-Type: application/json' -H 'Idempotency-Key: sc-demo-5' "$BASE/v1/query" -d '{"question": "Which organisation funded the work titled \"Model Checking Procedural Programs\"?", "constraints": {"yearFrom": 1996, "yearTo": 2009}, "retrieval": {"graphLimit": 10, "vectorLimit": 5, "maxPathDepth": 2}}' | jq -c '{summary: .answer.summary, claims}'
```

**D6, a claim removed on AWS (archived).**

```bash
jq -c 'select(.queryRef=="c01") | [.question, (.explain.verification.claims[] | {claimId, status, reasons}), .answer.claims[0].text]' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl
```

Expected, shortened:

```text
D1  {"summary":"Randal E. Bryant is researcher orcid:0000-0001-5024-6613 (resolution LINKED). ...","claims":[["claim-1","VERIFIED",...],...,["claim-5","PARTIALLY_SUPPORTED",...]]}
D2  {"evidenceType":"COAUTHOR_EDGE","inputPath":"neptune:COAUTHORED_WITH;dynamodb:edge-support","textHash":"sha256:ced8633e...","runId":"run-9e35908d2405e70f02d7e11b7fb56137"}
D3  {"plan":["DIRECT_COAUTHORS"],"stagesExecuted":[...],...,"verification":{"PARTIALLY_SUPPORTED":1,"VERIFIED":4},"hiddenReasoning":"not recorded and not returned"}
D4  ABSTAINED: the researcher identity is not certain: 'Wolfgang Brusilovsky' is NOT_FOUND (no researcher in the graph matches the name). ... "claims":[]
D5  {"summary":"ABSTAINED: planner: no allowlisted operation matches the question.","claims":[]}
D6  "status":"UNSUPPORTED","reasons":["claim text not bound to its assertions: ... (rag-claim-render/4)"] ... "Removed: this claim is not supported by the evidence bundle."
```

The D1, D2, D3 and D5 lines come from the saved P17-WO-09a responses through the `jq` filters above, which were replayed on those files. D6 was replayed from its archived file. The final run sent D1 to D6 as printed and its saved output matches these lines ([blocks 6 to 10](agent-runs/phase-17/verification/p17-wo-09/demo/)). The `inputPath` names Neptune and DynamoDB because the code labels evidence by store role; locally both are in-memory fixtures. Say so.

Say on camera: the local model is a deterministic local model over an 86-work fixture, not Claude. D4 and D5 show abstention, which is how the system treats an unsupported question. D6 is the case where a claim was made and removed; the removed text is not kept, so whether it was true is unknown ([evaluation.md](evaluation.md) section 5).

Say also that on AWS no ranking question was answered: the recorded attempts ended in one 504 and five abstentions ([run log](agent-runs/phase-15/run-status.md) lines 190 to 194). Locally a ranking and a bridge question are answered ([ranking](agent-runs/phase-17/verification/p17-wo-09a/api/08-ranking.json), [bridge](agent-runs/phase-17/verification/p17-wo-09a/api/09-bridge.json)), but on fixtures, and both answers are weak. In the ranking, each of the top nine has two publications that are the IEEE and ACM records of one paper, so the list rests on duplicate works that were not merged; conflicting DOIs stay two works by rule ([final report](../reports/final/final-report.md), section 9, `knownLimitations`). VERIFIED there means "equal to the stored values", not a correct ranking. In the bridge answer all ten listed researchers tie at score 0 and the answer itself says the ranking is incomplete. Do not present either as a finding.

### E. The stores (1:15)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 11 Neptune graph query | graph calls of a real question, then the local neighbour route | `jq -c 'select(.queryRef=="p01") \| [.question, .explain.graphCalls, .explain.versions.graphRunId]' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl`; live locally: `curl -s -H @"$AUTH" "$BASE/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?limit=5"` | seven parameterised template calls with row counts and times (`outcome: "OK"`); locally 2 neighbours from fixtures, not Neptune ([response](agent-runs/phase-17/verification/p17-wo-09a/api/06-neighbors.json)) | 0:30 | ARCHIVED and LOCAL; **LIVE** would show the Neptune console |
| 12 DynamoDB record | the run ledger after B's load | `jq -c '.[] \| select(.step=="run" or (.step\|startswith("neptune#"))) \| {step,status,updatedAt,detail}' docs/agent-runs/phase-15/verification/b4-rerun/ledger-after-pass-2.redacted.json` | `run` COMPLETED; 455,790 and 4,158,154 Neptune records. Say it was the separate follow-up, which changed parallelism and instance class together | 0:20 | ARCHIVED |
| 13 S3 Vectors with source pointers | the semantic hit of one answer | `jq -c 'select(.queryRef=="g04") \| .evidence.semanticContext[0] \| {evidenceType, sourceRecordId, textS3Uri}' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl` | `PROFILE_SUMMARY` and an `s3://.../semantic-context/...` pointer. Say that the bucket is gone and only 1,000 of 28,976 summaries were loaded | 0:25 | ARCHIVED |

### F. Deployment, elasticity and failure (1:45)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 18 Plan evidence | one plan record | `jq -c "{gitSha, counts, destructive, scaleDown, callerRole}" docs/agent-runs/phase-15/verification/plan-full-3bdbe31/course-3bdbe31e97e9-infra-20261122T080644Z.plan-record.json`; [releases/course-54260c8.json](../releases/course-54260c8.json) | `"destructive":0`, read-only caller role; image digests and a smoke result | 0:20 | ARCHIVED; **LIVE** would show the running resources |
| 19 CloudWatch dashboard | the Terraform that defines it, then D's plots | `infra/terraform/modules/observability/main.tf`; [D latency](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels-latency.svg) | three dashboards as code; latency by client level. Say that no dashboard is on screen, because the stack is gone | 0:25 | ARCHIVED; **LIVE** would show the dashboard |
| 20 Scale-out and in | capacity by time, then the worker timeline; say the API never scaled | `cat docs/agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.csv`; [C-r3 timeline](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r3_raw-run-01/timeline.svg) | `requested` 2 to 3 nodes at 08:53:57, `released` to 2 at 08:58:36; the worker 0 to 1 to 0 | 0:35 | ARCHIVED |
| 21 Failure and recovery | Experiment F, then the Neptune incident | `jq -c '{status, messagesSent, observedWorkerTotals, dlqVisibleBaseline, dlqVisibleAtEnd, scaleOutEvents, scaleInEvents}' docs/agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/summary.json`; [incident](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md) | `POISON_DEAD_LETTERED_AND_RECOVERED`, written 3, invalid 3, DLQ 0 to 1; the B4 failure, with its causes as hypotheses | 0:25 | ARCHIVED |

### G. Reproduction and cleanup (1:10)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 17 Reproduction, agent replay, **clean-checkout bounded run** | the scripts and the agent replay instructions (10 s), then the bounded Hadoop pipeline on the committed samples, run in the clean clone | [scripts/README.md](../scripts/README.md); [README, "Reproducing the agentic workflow"](../README.md#reproducing-the-agentic-workflow); then Command G1 below, in the clone | `[info] complete: .../snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/_run-manifest.json`, then sbt's own last line `[success] Total time: ...`; exit 0. About 10 s, so film it whole | 0:45 | LOCAL, live. Replayed twice in a clean clone at `ad262f3`: exit 0, 9.7 s and 9.6 s, the same run ID both times ([log 1](agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-run-1.log), [log 2](agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-run-2.log)); as printed at `b84f7ba`: exit 0, 10 s, the same run ID ([output](agent-runs/phase-17/verification/p17-wo-09/demo/g1.stdout)) |
| 22 Cleanup and inventory | the inventory after the teardown | [inventory README](agent-runs/phase-15/verification/inventory-after-cleanup/README.md) | 242 destroyed, Terraform state 0 resources, 92 tagged entries explained, and the stated gap (no inventory before) | 0:25 | ARCHIVED |

**G1, the bounded pipeline, in the clean clone.** The output root must be new; the replay at `ad262f3` used other new roots, the final run the printed one.

```bash
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local \
  --output-root /tmp/scholarchain-demo-out --snapshot snapshot-2026-11-05 \
  --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
```

- **Repeatability, as measured.** Both replays at `ad262f3` wrote 106 files and 4,531 decoded records. After masking only the output root (it is part of `inputPath` provenance), the decoded lines have the same sha256; unmasked, they are not byte-identical, and the part files differ on disk ([comparison](agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-comparison.txt)).
- **What G1 is not.** It runs the Hadoop stage only, in Hadoop's local runner on 76 sample DBLP records plus the enrichment samples, not on EMR. The bounded run on AWS is archived (A1 to A4), and the whole local 10k chain is the archived `p16-replay` ([record](agent-runs/phase-16/human-gate-experiment-p16-replay.md), [evaluation.md](evaluation.md) section 8), which needs inputs kept only in the checkout that ran it. No clean-checkout EMR run was made.
- **Optional extra**, offline (run as printed in the final run, [output](agent-runs/phase-17/verification/p17-wo-09/demo/optional-bounded.stdout)): `scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05` prints `DRY RUN (no AWS call made ...)` and the bounds of the cloud run.
- **After filming:** `rm -rf /tmp/scholarchain-demo-out`.

## 3. If the human decides to redeploy (optional, a human decision)

This is a human decision. It was not assumed, it has a cost, and nothing here was run. It needs a signed plan, deploy and cleanup record. The cost of a stack left up is about $0.14 to $0.20 per hour on `db.t4g.medium` ([experiments.md](experiments.md) section 4.3), measured on the two-service shape. A redeploy of the current Terraform also starts the graph service added on 2026-11-28 (late fix P10-LATE-01, never deployed): about $0.0167 per hour more at one task, $0.40 per day, up to about $0.0333 per hour at two, from public prices; its alarms and target group are not priced ([infra report](agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md), RISKS; [pricing record](agent-runs/phase-15/verification/public-pricing-2026-11-20.md)); deploy and load time is extra, and loading A's data needs its own approved loader run. The runbook gives the order: [runbook.md](runbook.md) section 2 (deploy), 3 (smoke test) and 8 (cleanup).

A short live segment, about three minutes, in this order:

1. `scripts/smoke-test.sh --env course --question "Who are the coauthors of John W. Mullennix between 1996 and 2009?" --no-topic --year-from 1996 --year-to 2009`: redirect 301, health, readiness, a query, evidence, replay and 401. Since P10-LATE-01 the script also fetches the first researcher of the answer through the graph service (step 4b), which has never run live. This question passed on 2026-11-22 ([run log](agent-runs/phase-15/run-status.md) line 195); it needs A's data loaded.
2. The DynamoDB console, one ledger item; the Neptune console during a query.
3. The CloudWatch dashboards `scholarchain-course-pipeline` and `scholarchain-course-runtime`.
4. Cleanup, with the record and list mode first (item 22), and the inventory **before** as well as after, which was missed last time.

A short real scaling event (a burst to the embedding worker) is possible but needs its own record and cost bound.

## 4. Checklist for the recording

- [ ] The commit filmed, the date and the jar used are on screen or said.
- [ ] The narration says LOCAL or ARCHIVED for every item, and that no stack is live.
- [ ] No token, account ID, e-mail address or home path in frame.
- [ ] The API did not scale out is said at item 20, and B4 failed is said at item 21.
- [ ] The video link is added to the README and the [final report](../reports/final/final-report.md) after recording.
