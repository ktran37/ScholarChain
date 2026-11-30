# ScholarChain demonstration script

A filming plan for the final demonstration; the plan runs 9 min 50 s and covers all 22 items of the course assignment's ["Demonstration requirements"](course-assignment.md#demonstration-requirements) (these figures describe this plan, not the recorded video). Written under P17-WO-05 on 2026-11-24 and updated under P17-RD-WO-06 on 2026-11-30 for the Phase 17 redeploy. The human recorded the video on 2026-11-30 from archived evidence, with no live stack: <https://youtu.be/5lEImj1jUN8>.

**There is no live stack at recording time.** The human redeployed the course stack on 2026-11-29 (Phase 17) and, on 2026-11-30, decided "tear down now" with no live recording: the video was recorded by the human on 2026-11-30 from archived evidence and the results recorded on 2026-11-29 ([Phase 17 run log](agent-runs/phase-17/run-status.md)). The API responses recorded on 2026-11-29 are in the [demo-check folder](agent-runs/phase-17/verification/p17-redeploy/live/demo-check/). The redeploy's 251 resources were destroyed on 2026-11-30 ([cleanup log](agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt)); the Phase 15 stack had been torn down on 2026-11-23 (242 resources, [inventory](agent-runs/phase-15/verification/inventory-after-cleanup/README.md)). So each item below is in one of three classes, and the narration should say which:

| Mark | Meaning |
|---|---|
| **LOCAL** | runs now, on this machine, with fixtures or repository files |
| **ARCHIVED** | shows evidence recorded on AWS, from files in this repository. The data is real DBLP with bounded OpenAlex and Crossref samples and three synthetic ORCID records. In the A and B runs no enrichment record joined a DBLP work by DOI ([check](agent-runs/phase-17/verification/doi-overlap.txt)); linking is shown locally, on the committed sample. Say so at items 8 to 10 |
| **ARCHIVED 2026-11-29** | ARCHIVED, from the Phase 17 redeploy: three ECS services, the committed Phase 7 sample run loaded by one loader task, two rollback legs, Experiment G and the teardown. Files under [p17-redeploy/live](agent-runs/phase-17/verification/p17-redeploy/live/) and [experiments](agent-runs/phase-17/verification/experiments/) |

**What this recording does not show.** It does not show a running AWS resource, a Neptune query at that moment, a DynamoDB item in the console, an S3 Vectors query at that moment, a CloudWatch dashboard, or a service scaling while you watch. It shows the recorded results of those runs, many of them from 2026-11-29, and the local service running on fixtures. Even in the Phase 17 window some things were not shown: **no EMR run** took place (the Phase 15 10k and 50k graphs were not reloaded, only the small Phase 7 sample); **the graph service did not scale** in G; and the API service's refusal of `/v1/graph/*` (404 in role `api`) cannot be reached from outside and is shown **only by offline tests**. The consoles were not checked by the orchestrator in the window ([Phase 17 run log](agent-runs/phase-17/run-status.md)). The course assignment's ["Demonstration requirements"](course-assignment.md#demonstration-requirements) asks that the demonstration not rely only on prerecorded screenshots; the local API flow and the hook probes are live on camera, and the AWS items are not. This gap is stated rather than hidden. Section 3 lists what the 2026-11-29 run showed.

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

**What was replayed.** On 2026-11-24 test-engineer ran `sbt Test/compile`, the pipeline of item 17, `sbt services/assembly` and the hand-started service in a clean clone at `ad262f3` ([evidence](agent-runs/phase-17/verification/p17-wo-09a/), checksums verified). The jar it built is sha256 `2283b5df1289e19040332017b1e1dd2c191cdb8add55f5272e5f34c360458d4c`, and a second clean clone gave the same jar. In the final run at `b84f7ba` ([report](agent-runs/phase-17/agent-reports/P17-WO-09-test-engineer.md), [results](agent-runs/phase-17/verification/p17-wo-09/demo/item-results.txt)) all local blocks of sections 1 and 2, with D1 to D6 and G1, ran as printed in zsh with exit 0 and the same jar; the exception is the service block (step 4), which has no exit 0 because its service ran in the background and was stopped with `kill` on its own process ID. Step 1 cloned from a scratch clone. **Not run:** the hook probes of item 4 (by an agent), the Neptune console of item 11, the live AWS commands of section 3 (the human ran them on 2026-11-29; they are archived), and the last line above, `rm -rf "$HOME/sc-demo"`, which the permission classifier denied in the agent's session, so it is not replayed.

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
| 4 Hook blocks a probe | in a Claude Code session, three safe probes: (a) ask it to run `echo 'terraform destroy'` (it only prints text); (b) ask it to read a file named `.env`; (c) ask `test-engineer` to add a blank line to `CLAUDE.md` | the session | each is refused by `guard-dangerous.sh` with What, Why and Instead; nothing runs | 0:35 | LOCAL. Recorded at the [Phase 1 gate](agent-runs/phase-01/human-gate.md), probes 3 and 4 and the non-owner probe; not replayed by an agent for this script, because it deliberately triggers the hook. The human rehearsed the same three probes on 2026-11-29 with synthetic hook input to the real guard: each "BLOCKED by .claude/hooks/guard-dangerous.sh", exit 2 ([Phase 17 run log](agent-runs/phase-17/run-status.md), about 23:55Z entry; the probe files stayed in a gitignored folder). Never film real `terraform` or a real secret |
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
| 16 Unsupported claim | an absent person, an unsupported attribute, then a removed claim from AWS | D4 and D5 live; D6 archived | abstentions with no claims; D6 shows a claim marked UNSUPPORTED with its reason and the text "Removed: ..." | 0:45 | LOCAL: D5 HTTP 200 ([response](agent-runs/phase-17/verification/p17-wo-09a/api/10-unsupported.json)); D4 and D5 as printed, HTTP 200 ([output](agent-runs/phase-17/verification/p17-wo-09/demo/block-9.stdout)). ARCHIVED: D6. ARCHIVED 2026-11-29, optional: the first Phase 17 smoke answer on AWS, `jq -c '[.claims[] \| {claimId, verificationStatus}]' docs/agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T102850Z/result.body`, shows claim-1 UNSUPPORTED and claims 2 and 3 VERIFIED |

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
| 11 Neptune graph query | graph calls of a real question, then the local neighbour route | `jq -c 'select(.queryRef=="p01") \| [.question, .explain.graphCalls, .explain.versions.graphRunId]' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl`; live locally: `curl -s -H @"$AUTH" "$BASE/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?limit=5"` | seven parameterised template calls with row counts and times (`outcome: "OK"`); locally 2 neighbours from fixtures, not Neptune ([response](agent-runs/phase-17/verification/p17-wo-09a/api/06-neighbors.json)). Then the node read from Neptune through the deployed graph service on 2026-11-29: `jq -c . docs/agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T102850Z/graph-node.body` shows `Randal E. Bryant`, label `Researcher`, run `run-9e35908d…` | 0:30 | ARCHIVED, ARCHIVED 2026-11-29 and LOCAL. The Neptune console was not recorded |
| 12 DynamoDB record | the run ledger after B's load | `jq -c '.[] \| select(.step=="run" or (.step\|startswith("neptune#"))) \| {step,status,updatedAt,detail}' docs/agent-runs/phase-15/verification/b4-rerun/ledger-after-pass-2.redacted.json` | `run` COMPLETED; 455,790 and 4,158,154 Neptune records. Say it was the separate follow-up, which changed parallelism and instance class together. On 2026-11-29 the sample run's ledger showed `neptune#nodes` and `neptune#relationships` LOADED and the run COMPLETED at 10:24:08Z, by a read-only scan whose output was not committed ([Phase 17 run log](agent-runs/phase-17/run-status.md), about 12:30Z entry) | 0:20 | ARCHIVED |
| 13 S3 Vectors with source pointers | the semantic hit of one answer | `jq -c 'select(.queryRef=="g04") \| .evidence.semanticContext[0] \| {evidenceType, sourceRecordId, textS3Uri}' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl` | `PROFILE_SUMMARY` and an `s3://.../semantic-context/...` pointer. Say that the bucket is gone and only 1,000 of 28,976 summaries were loaded in A. The 2026-11-29 demo check saw one `PROFILE_SUMMARY` with a `semantic-context/researcher-profile-v1/` pointer; its response is not committed ([Phase 17 run log](agent-runs/phase-17/run-status.md), about 12:10Z entry) | 0:25 | ARCHIVED |

### F. Deployment, elasticity and failure (1:45)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 18 Plan evidence | one plan record | `jq -c "{gitSha, counts, destructive, scaleDown, callerRole}" docs/agent-runs/phase-15/verification/plan-full-3bdbe31/course-3bdbe31e97e9-infra-20261122T080644Z.plan-record.json`; [releases/course-54260c8.json](../releases/course-54260c8.json) | `"destructive":0`, read-only caller role; image digests and a smoke result | 0:20 | ARCHIVED. Then the Phase 17 plans and the three running services: `jq -c "{gitSha, counts, destructive, scaleDown, callerRole}" docs/agent-runs/phase-17/verification/p17-redeploy/plan-full-188caf2/course-188caf218b81-infra-20261129T093400Z.plan-record.json` (247 create, 3 imports, destructive 0) and `cat docs/agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt` (`services` 1/1, `graph` 1/1, `embedding-worker` 0/0, all ACTIVE): ARCHIVED 2026-11-29 |
| 19 CloudWatch dashboard | the Terraform that defines it, then D's plots | `infra/terraform/modules/observability/main.tf`; [D latency](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels-latency.svg); [G latency](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/latency.svg), [G CPU](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/cpu.svg) | three dashboards as code; latency by client level, then G's latency by phase and its CPU per service, from CloudWatch metrics that G collected read-only; say that the graph service's target is 60 %. Say that no dashboard is on screen, because the stack is gone | 0:25 | ARCHIVED and ARCHIVED 2026-11-29. No dashboard was recorded in the window |
| 20 Scale-out and in | capacity by time, then the worker timeline, then G's task counts | `cat docs/agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.csv`; [C-r3 timeline](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r3_raw-run-01/timeline.svg); [G tasks](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/tasks.svg) and `jq -c '.services.api.scaling.events, .services.graph.scaling.events' docs/agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/summary.json` | `requested` 2 to 3 nodes at 08:53:57, `released` to 2 at 08:58:36; the worker 0 to 1 to 0; the API 1 to 3 at 11:34:38, 3 to 2 at 11:56:26 and 2 to 1 at 11:59:26 on 2026-11-29, and `[]` for the graph service. Say that the API never scaled in Phase 15's D and did in G, and that the graph service did not scale (CPU average at most 48.0 % against its 60 % target; [experiments.md](experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17)) | 0:35 | ARCHIVED and ARCHIVED 2026-11-29 |
| 21 Failure and recovery | Experiment F, then the Neptune incident | `jq -c '{status, messagesSent, observedWorkerTotals, dlqVisibleBaseline, dlqVisibleAtEnd, scaleOutEvents, scaleInEvents}' docs/agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/summary.json`; [incident](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md) | `POISON_DEAD_LETTERED_AND_RECOVERED`, written 3, invalid 3, DLQ 0 to 1; the B4 failure, with its causes as hypotheses. If time allows, name the Phase 17 examples: the graph service's first deploy stopped by the circuit breaker and recovered by the image-only deploy ([experiments.md](experiments.md#5-failures-and-attempts)), and the two rollback legs, each with an empty no-drift plan and a passing smoke test ([runbook.md](runbook.md#5-rollback)) | 0:25 | ARCHIVED; the Phase 17 examples ARCHIVED 2026-11-29 |

### G. Reproduction and cleanup (1:10)

| Item | What to show | Command or file | Expected | Time | Class |
|---|---|---|---|---|---|
| 17 Reproduction, agent replay, **clean-checkout bounded run** | the scripts and the agent replay instructions (10 s), then the bounded Hadoop pipeline on the committed samples, run in the clean clone | [scripts/README.md](../scripts/README.md); [README, "Reproducing the agentic workflow"](../README.md#reproducing-the-agentic-workflow); then Command G1 below, in the clone | `[info] complete: .../snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/_run-manifest.json`, then sbt's own last line `[success] Total time: ...`; exit 0. About 10 s, so film it whole | 0:45 | LOCAL, live. Replayed twice in a clean clone at `ad262f3`: exit 0, 9.7 s and 9.6 s, the same run ID both times ([log 1](agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-run-1.log), [log 2](agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-run-2.log)); as printed at `b84f7ba`: exit 0, 10 s, the same run ID ([output](agent-runs/phase-17/verification/p17-wo-09/demo/g1.stdout)) |
| 22 Cleanup and inventory | the Phase 17 inventories before and after, and the destroy line; then the Phase 15 inventory | `jq '.ResourceTagMappingList \| length' docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-before-20261130T062407Z.json docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-after-20261130T0650Z.json`; `grep -E "DESTROY count\|Apply complete\|cleanup complete" docs/agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt`; [Phase 15 inventory README](agent-runs/phase-15/verification/inventory-after-cleanup/README.md) | 259 and 154; "DESTROY count: 251", "251 destroyed", "cleanup complete; ScholarChainReadOnly kept"; say the 154 are inactive entries or deleted resources still in the tag index ([experiments.md](experiments.md#7-cleanup-and-inventory)). Phase 15: 242 destroyed, state 0, 92 entries explained, no inventory before | 0:25 | ARCHIVED 2026-11-29 (teardown 2026-11-30) and ARCHIVED |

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

## 3. What the 2026-11-29 redeploy showed (archived, not replayed)

The human redeployed the course stack in Phase 17 under signed records, from the bootstrap apply at 2026-11-29T09:31:30Z to the end of the cleanup at about 2026-11-30T06:47Z, about 21 hours. The plan, cost estimate and records are in the [redeploy plan](agent-runs/phase-17/redeploy-plan.md); every step and time is in the [Phase 17 run log](agent-runs/phase-17/run-status.md); the deployment report is [phase-17-course-2026-11-29.md](../reports/deployments/phase-17-course-2026-11-29.md). Nothing here can be rerun now: the stack is gone. These are the files to show or name:

| Shown live on 2026-11-29 | Archived evidence |
|---|---|
| Three ECS services: `services` 1/1, `graph` 1/1, `embedding-worker` 0/0, all ACTIVE, rollouts COMPLETED | [describe-services](agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt) |
| Plans read by the read-only role: bootstrap 4 create; full 247 create and 3 imports; image-only 4 update and 6 replace; destructive 0 each | [bootstrap](agent-runs/phase-17/verification/p17-redeploy/plan-bootstrap-da9fe95/), [full](agent-runs/phase-17/verification/p17-redeploy/plan-full-188caf2/), [image-only](agent-runs/phase-17/verification/p17-redeploy/plan-image-da9fe95/) |
| Data: the committed Phase 7 sample run, loaded by one loader task (attempt 1 exit 5 INCOMPLETE, attempt 2 SUCCEEDED) | [loader tasks](agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/) |
| Smoke test passed three times, step 4b (the graph route) included: 301, healthz UP, readyz READY, query, evidence, replay, 401 | [smoke bodies](agent-runs/phase-17/verification/p17-redeploy/live/smoke/) |
| Claim verification on AWS: the first smoke answer had claim-1 UNSUPPORTED and two VERIFIED claims | [result](agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T102850Z/result.body) |
| Two rollback legs, `188caf2` and back to `da9fe95`, each with an empty no-drift plan and a passing smoke test; the same code, so the mechanism is shown, not a behaviour change | [rollbacks](agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/), [runbook.md](runbook.md#5-rollback) section 5 |
| Experiment G: the API scaled 1 to 3 and back to 1; the graph service stayed at 1 task | [raw copy](agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/), [plots](agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/), [experiments.md](experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17) |
| G attempt 1 failed: a stale API token, every request 401, no model cost | [raw copy](agent-runs/phase-17/verification/experiments/p17-g-elasticity/raw-run-01/) |
| Teardown: inventory before 259, "251 destroyed", inventory after 154, Terraform state 0 | [p17-redeploy/live](agent-runs/phase-17/verification/p17-redeploy/live/), [experiments.md](experiments.md#7-cleanup-and-inventory) section 7 |

Seen by the orchestrator through CloudFront on 2026-11-29 at about 12:10 to 12:15Z, with responses kept only in a gitignored folder, so they are named here and not shown: graph node and neighbours 200, two evidence items 200, explain 200 with `"hiddenReasoning":"not recorded and not returned"`, a query evidence bundle with one `PROFILE_SUMMARY` and its S3 pointer, and D4 and D5 abstaining with no claims ([Phase 17 run log](agent-runs/phase-17/run-status.md)).

**Not shown, even in that window:** an EMR run (none was made; the Phase 15 10k and 50k graphs were not reloaded); a graph service scale-out (its CPU stayed below its target); the API's 404 for `/v1/graph/*`, which only offline tests show; and the consoles, which the orchestrator did not check. A later redeploy is a human decision with its own records and costs ([runbook.md](runbook.md) sections 2, 3 and 8; about $0.16 to $0.20 per hour idle, [experiments.md](experiments.md#44-phase-17-redeploy-window-an-estimate-and-the-billed-change) section 4.4).

## 4. Checklist for the recording

- [ ] The commit filmed, the date and the jar used are on screen or said.
- [ ] The narration says LOCAL, ARCHIVED or ARCHIVED 2026-11-29 for every item, and that no stack is live at recording time.
- [ ] No token, account ID, e-mail address or home path in frame.
- [ ] Item 20 says that the API did not scale out in D and did in G, and that the graph service did not scale; item 21 says B4 failed.
- [ ] The gaps are said: no EMR run in the Phase 17 window, and the API's refusal of graph paths shown by offline tests only.
- [x] The video link is added to the README and the [final report](../reports/final/final-report.md) after recording.
