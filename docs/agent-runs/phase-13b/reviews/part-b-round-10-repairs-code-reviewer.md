## Verdict: APPROVE WITH CONDITIONS

None of the four repairs has to be redone. Professor condition 3 still holds: the counts-only firewall run reads only the bundled artifact and the three `phase4-sample` export files. It reads no label file, calls no adjudicator, and prints only counts (no pair ID, key or text). It is at `EndpointKeyAgreementSpec.scala:327-364`.

**Conditions:**
- **Before any live entity-resolution (ER) run, and before the human writes an ER approval record or ticks gate item G6 as drafted:** fix or accept P13B-R10-01.
- **Gate evidence:** the latest check covers every Scala file in this round, but the tree has moved on since. `docker/batch/Dockerfile` changed at 12:23:53, from build-engineer's B2-REPAIR-03, which is still running. A check of record on the final tree (B10) is still needed.

**Gate evidence for this round.** The log is `part-b/verification/p13b-b4-repair-02-sbt-check.txt`.
- First step 11:58:45; ends `[success] Total time: 1421 s ... 12:22:30 PM` (lines 3007-3016).
- Totals 977/69/299/814 (1 skipped)/101/398/323/203/1284, Failed 0 in every module. VersionLedgerSpec 127/127. "Recorded passing gate". `[exited with code 0]`.
- Every changed source file is older than 11:58:45:
  - rag files: 10:47-10:50;
  - `models-v3.md`: 10:49:55;
  - ER sources and specs: 11:23-11:25;
  - `DynamoKeyValueStore.scala`: 11:58:31;
  - infra and script files: 11:23-11:26. Their evidence was produced 11:26-11:30, after the last edit.
- No change to `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, the frozen split manifest, `human-gate-er-split-v7.md` or `review-queue/`. The firewall artifact is unchanged since 09:15:35.

## Earlier findings closed or kept open

| Finding | Status | Evidence |
|---|---|---|
| R6-03 (rag part) | CLOSED | `CollaborationWorkflow.scala` `client`: when no descriptor is reported and `modelId` is not `LocalLanguageModel.ModelId` (null or throwing included), the descriptor is `ClientDescriptor.Invalid`. That gives audit v2 and puts the invalid descriptor in the run ID. `P13BRepair02DescriptorFallbackSpec`: 3 of 4 tests failed before the fix. Local run ID `run-f46c294e…` and audit sha256 `4baf7084…` are pinned byte-identical, including for a client-less local wrapper. Services 203/203; golden files untouched. |
| R6-04 | CLOSED as documentation; the human decides (G9) | `models-v3.md:94-106`: budget table, the adaptive-thinking truncation risk, two Phase 14 smoke checks. No budget changed. |
| R6-08 | CLOSED as documentation; the human decides (G9) | `models-v3.md:54`, plus Anthropic-only wording at `:80-82`. |
| R9-01 | CLOSED | `run-batch-task.sh` header, ER dry-run note and budget line; `scripts/README.md`; `infra/terraform/README.md` batch row. Mutants 29/29 killed, including V20 and V28-V37. |
| `--run-id` rule (asked) | Correct for both families | The loader uses `S3Layout.sparkRun` (`BatchMain.scala:701,722`) and ER uses `curatedHadoopTable`. Both go through `S3Layout.run` → `IdFormat.isRunId`, which is `prefixedHex("run-")` with `[0-9a-f]{32}` (core `IdFormat.scala:54,231`). So the script's `^run-[0-9a-f]{32}$` refuses exactly what BatchMain would refuse with exit 3. It is not narrower. |
| ER role IAM (asked) | Confirmed | `runtime/main.tf:207,244-247,259,278-280,315-321,346-354`: GetObject and ListBucket on `curated/hadoop/*` and `curated/entity-resolution/*`; PutObject on `curated/entity-resolution/*`; GetSecretValue on the Anthropic key only; the shared Bedrock statement (it also grants `InvokeModelWithResponseStream`) only when `enable_bedrock_invoke` is set. No DynamoDB, S3 Vectors, SQS, Neptune or KMS. |
| R9-02 | CLOSED | `EndpointKeyAgreementSpec`, 7 tests. Endpoint keys are equal on the queue path and the Phase 4 path for DBLP vs OpenAlex, DBLP vs Crossref (RESEARCHER_IDENTITY) and DBLP vs Crossref (WORK). Swapped orientation and a URL-prefixed OpenAlex ID also match. A non-vacuous negative and a synthetic firewall refusal are included; the refusal goes through rule 2 only, since the Phase 4 pair ID is `mc-v1:`. |
| R9-03 | CLOSED | `Doubles.Names`; `ResolveCli.AdjudicatorScope` in scaladoc, stderr and README. `ResolveCliDoublesOnlySpec` covers more than 100 names and near-misses. Exit is 2 with no output written, and the refusal happens before any input is read. |
| R9-04 | CLOSED | `AdjudicationFirewallSpec.scala:13-29`; `SplitV7Cli` doc now names `review.FirewallArtifact.derive`. |
| R6-06 | CLOSED | `DynamoKeyValueStore.scala:96-103,221,264`: `canonicalKey` and `hasDuplicateKeys`, applied before any request. `AttributeValue.canonical` cannot throw. Two tests failed before the fix (1 request sent, expected 0). |

## New findings, most severe first

**P13B-R10-01 MEDIUM (before any live ER run, an ER approval record, or ticking G6 as drafted). Owners: the human decides; then service-engineer (or entity-resolution-engineer if it becomes a policy change), rag-engineer (models page text), and the orchestrator (G6 text).**
- **Where:**
  - `EntityResolutionJob.scala:183-186`. The adjudication config comes from `ResolveEntry.adjudicationConfig` (`ResolveEntry.scala:112`), which takes the smaller `timeoutMillis` of the two policies: 10000 ms (`work-policy-2.json:38`). It is not overridden. `adapter.config` sets only the prompt and model versions.
  - `Adjudication.scala:403-419`: `fut.get(timeoutMillis)`, then `fut.cancel(true)` on a `CompletableFuture`, which does not interrupt the running thread. The pool is an unbounded cached pool.
  - `LanguageModelAdjudicator.scala:86-107`: one `model.complete` with no `StructuredCall`. Inside it, the Anthropic client sends up to 1 + `maxRetries` = 3 HTTP requests of up to 120 s each at the deployed timeout.
  - `models-v3.md:114` says the ER path has "no job deadline", that each request is bounded by 120 s, and that "one structured call [is bounded] by 9 × 120 s".
- **Problem (by code reading; latency not measured):**
  - Every live adjudication that takes more than 10 s is recorded `LLM_TIMEOUT`, failed closed. Its HTTP chain keeps running in the background and may still be billed. So the 120 s ER request timeout proposed under R5-01 (G2) never takes effect for adjudication.
  - A model call that finishes after the job's `GatedLog` closes is dropped from the log (R7-04 design). Billed requests can then be missing from the $25 cost ledger.
  - The real bound is up to 3 HTTP requests per counted call, so at most 300 requests and about 614,400 output tokens at 2048 each. That is still small, but it is not the "at most 2048 output tokens each (about $0.10)" stated in G6 and in the dry run.
  - The models page describes the ER bound wrongly.
- **Fix:**
  - (a) The human chooses: either derive the ER `timeoutMillis` from the model budget, for example at least `requestTimeoutMs × (1 + maxRetries)` plus backoff and within `--max-seconds`, in `EntityResolutionJob`, adapter-derived like R7-07, with a test; or accept 10 s knowingly and drop the 120 s ER timeout from G2.
  - (b) rag-engineer corrects the ER bullet in the next models page version. The page is sha-pinned, so this means a new version.
  - (c) The orchestrator restates G6 as "100 counted calls, up to 3 HTTP requests each; requests abandoned at the per-call timeout may still be billed".

**P13B-R10-02 LOW (with R10-01, before an ER approval record). Owner: infra-engineer.**
- **Where:** `scripts/run-batch-task.sh` dry-run line "ER call budget ... at most <N*2048> output tokens".
- **Problem:** the README rows say that input tokens and HTTP retries come on top. The dry-run line, which a human copies into a record's cost estimate, states the bound with no qualifier.
- **Fix:** add the qualifier, or print the bound as N × 3 × 2048, to match R10-01.

**P13B-R10-03 NIT. Owner: infra-engineer.**
- **Where:** `infra/terraform/README.md`, around line 356 (step 7). infra-engineer reported this itself.
- **Problem:** it still lists `embedding` as a one-off family.
- **Fix:** correct the text.

**P13B-R10-04 INFO. Owner: service-engineer (optional).**
- **Where:** `EntityResolutionJob.scala:196` records `llmClient` as `"none"` when the adapter's model reports no descriptor.
- **Problem:** this is the ER-manifest version of the R6-03 silent-drop that rag now records as `Invalid`. It is harmless today, since the batch model is the unwrapped `ModelClients` client (not verified end to end).
- **Fix:** record `invalid` for a non-local model ID with no descriptor.

## Earlier findings still open (for the gate proposal)

| Finding | Route |
|---|---|
| R1-01 module graph vs `CLAUDE.md` (= R5-15) | Human G1; factory-engineer amendment |
| R1-02 mechanical "only storage talks to AWS" in services | test-engineer, B8 |
| R1-10 remainder (Temurin scaladoc; decision 8 table) | dependency-updater (optional); gate note |
| R1-11, R3-08, R5-13, R5-14 | Not routed (accepted or informational) |
| R2-03 / check of record | Orchestrator, B10 (lapsed again at 12:23:53) |
| R2-04 | Human G11 |
| R2-06 | domain-engineer (optional follow-up) |
| R2-08 | Human |
| R3-07 Bedrock needs a Terraform flag change | Gate info; not in the draft's G9 |
| R4-02 test part; R5-02 cross-module test; R5-11 test part; R9-06 firewall mutants | test-engineer, B8 items 1, 8, 7, 9 |
| R4-05 docs part (`docs/storage.md`, `docs/runtime-agents.md` still say `storage-loader/9`) | documentation-engineer |
| R4-08 | Human G5 |
| R4-09 | Human G8 |
| R5-01 (with R7-01) | Human G2; now also read with R10-01 |
| R5-16, R6-07 | Gate process notes |
| R6-01 | Human confirms (G4) |
| R6-04, R6-08 | Human G9 |
| R7-02 202 contract text | documentation-engineer (draft condition 4 assumes `docs/rest-api.md`) |
| R7-06 secret rotation | Human (draft condition 5) |
| R8-01 residual: optional SIGTERM hook | service-engineer (optional) |
| R8-05 batch Dockerfile comment | build-engineer, B2-REPAIR-03 in progress |
| R8-06 | Human G10 |
| R8-07 (2) cumulative IAM | Covered by draft G5 |
| R8-07 (3) jobs run up to 6x longer, so a services deployment (`shutdownDrainMs` 10 s) can cut more running jobs | **Missing from the draft gate proposal**; orchestrator should add it |
| R9-05 Phase 4 export staging | UNASSIGNED; human G7 |
| R9-07 stage the firewall artifact and the new untracked spec files by path | Commit plan |

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 10. Read-only review of B5-REPAIR-02 (R6-03, R6-04, R6-08, models-v3), B7-FOLLOW-04 (R9-01, `--run-id` rule, ER IAM), ER1-REPAIR-01 (R9-02..R9-04, condition 3) and B4-REPAIR-02 (R6-06); list every still-open R1-R9 finding with its route.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN (exit status):
- `git -C <root> diff -- .../CollaborationWorkflow.scala`: BLOCKED.
- `git diff -- .../CollaborationWorkflow.scala`: 0.
- `grep -n -i ... prompts/models/models-v3.md`: BLOCKED (read with Read instead).
- `ls` of the services `deployed`, `batch` and `er` folders: 0.
- `git diff -- .../DeployedComposition.scala | grep`: 0, no output (the file is untracked).
- `git status --short -- modules/... prompts scripts infra`: 0.
- `git diff -- scripts/run-batch-task.sh`: 0.
- `git diff -U0 -- scripts/README.md infra/terraform/README.md envs/course/main.tf variables.tf`: 0 (output persisted).
- `git diff -U0 -- scripts/README.md infra/terraform/README.md | grep`: 0.
- `git show HEAD:.../Adjudication.scala | grep`: 0.
- `ls` of the ER policy folder: 0.
- `git diff --no-index --stat -- .../EntityResolutionJob.scala`: BLOCKED (my error, see RISKS).
- `git diff -- .../S3Layout.scala` (wrong path): 0, empty.
- `ls -R modules/storage-api/src/main/scala`: 0.
- `git diff HEAD -- .../schema/S3Layout.scala`: 0.
- `git show HEAD:.../S3Layout.scala | grep`: 0.
- `git show HEAD:.../ids/IdFormat.scala | grep`: 128 (wrong path).
- `git ls-files modules/core | grep IdFormat`: BLOCKED.
- `ls -R modules/core/... | grep`: 0.
- `git show HEAD:.../core/IdFormat.scala | grep` with a backslash pattern: BLOCKED. Reissued without the backslash: 0.
- `ls -la` of the services `batch` folder: 0.
- `ls -la` of the storage `aws` main and test folders: 0.
- `ls -lT` of the storage files and the three gate logs: 0.
- `ls -lT` of the B4 log: 0.
- `git diff HEAD -- .../KeyValueStore.scala`: 0.
- `git diff -- ResolveCli.scala Adjudication.scala SplitV7Cli.scala`: 0.
- `git diff -U0 -- modules/entity-resolution/README.md`: 0.
- `.claude/hooks/validate-agent-files.sh --all`: 0, VALIDATION PASSED (18 agents).
- `git status --short --` constitutional files, frozen manifest, approval record, review-queue, firewall: 0 (only the untracked firewall folder).
- `ls -lT` of the firewall resource and the ER review specs: 0.
- `ls -lTt` of this round's changed files: 0.
- `ls -lT` of the follow-04 evidence: 0.
- `ls -la` of the reviews and drafts folders: 0.
- Read:
  - the R10 work order and the four repair work orders and reports;
  - the round 7, 8 and 9 reviews; run-status; the Part B gate proposal draft;
  - `models-v3.md`; `P13BRepair02DescriptorFallbackSpec`; `EndpointKeyAgreementSpec`; `ResolveCliDoublesOnlySpec`; `AdjudicationFirewallSpec` header;
  - `LanguageModelAdjudicator.scala`; `EntityResolutionJob.scala:150-229`; `ResolveEntry.scala:85-134`; `Adjudication.scala:290-419`; `work-policy-2.json`;
  - `BatchMain.scala:1-319,440-519,640-759`; `DeployedComposition.scala:1-80`; `runtime/main.tf:195-364`;
  - `DynamoKeyValueStore.scala:1-60,90-129,170-289`;
  - the B4 sbt log (head and `:2985-3033`); the follow-04 mutant summary.

TEST RESULTS: not run. sbt and terraform are outside my allowlist and the work order forbids them. From saved evidence:
- B4-REPAIR-02 `sbt check`: exit 0, 1421 s, totals as above, the combined tree as of 11:58:45.
- B5-REPAIR-02 (11:17:11) and ER1-REPAIR-01 (11:54:19) checks: exit 0, per the run log and reports.
- B7-FOLLOW-04: 90 script checks, 97 Terraform runs, 17 script files, mutants 29/29 (summary read); orchestrator `shasum -c` exit 0 per the work order (I did not re-hash).

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: PASSED.
- No constitutional, frozen-manifest, approval-record or review-queue change; firewall artifact unchanged since 09:15:35.
- Each edit is in its owner's territory: rag in `modules/rag/**` and `prompts/**`; ER in `modules/entity-resolution/**`; storage in `modules/storage/**`; infra in `infra/terraform/**` and `scripts/**`.
- File times show the gate covers every Scala edit in scope.

ASSUMPTIONS:
1. R10-01 rests on JDK `CompletableFuture.cancel` semantics (no interrupt) and on code reading. Live adjudication latency is unmeasured, so how often the 10 s bound trips is unknown.
2. The ER counts-only line was not re-read from the ER1-REPAIR-01 log (grep on files is outside my allowlist). It is taken from the report, and the test source shows it prints counts only.
3. The model-call lines of an orphaned call go through the family's `GatedLog`, per round 8's reading of R7-04.
4. R10-04 assumes the batch model is not wrapped. I did not trace `BatchPorts.languageModel` construction end to end.

RISKS:
- Guard blocks, verbatim. None was worked around; I used Read or a plain allowlisted variant.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff -- modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." The same message came for `grep -n -i -e "360" ... prompts/models/models-v3.md` and `git ls-files modules/core`.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." This was the IdFormat grep with a backslash pattern; it was reissued without it.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: git option that writes files, runs external programs, or reads outside the repository: git diff --no-index --stat -- modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala Why: Options such as --output, --ext-diff, --textconv, and --no-index can write files, run external drivers, or read paths outside the repository." This was my error: law 14 forbids `--no-index`. Nothing ran.
- I read no label file. No Bash command contained "secret", "credentials" or ".key"; the IAM check used Read.
- Gate evidence has lapsed again: build-engineer edited `docker/batch/Dockerfile` at 12:23:53.
- R10-01 changes what G2 and G6 in the draft gate proposal actually approve.

MANUAL ACTION REQUIRED: at the Part B gate, the human:
- decides R10-01: derive the ER per-call timeout from the model budget, or accept 10 s and restate G2 and G6;
- adds R8-07 (3) to the gate pack, or accepts it;
- handles the items already in the draft (G1-G12).

BLOCKED-ON OWNER:
- service-engineer: R10-01 (code side, after the human decides); R10-04 (optional).
- rag-engineer: R10-01 (models page ER bullet, new page version).
- infra-engineer: R10-02, R10-03.
- orchestrator: G6 and G2 text per R10-01; R8-07 (3) in the gate proposal.
- Carried: test-engineer B8 (R1-02, R4-02, R5-02, R5-11, R9-06); documentation-engineer (R4-05 docs, R7-02); build-engineer (R8-05, in progress); UNASSIGNED R9-05.

BLOCKED-ON EVIDENCE: none for this verdict. The check of record on the final combined tree (B10) is still required after B2-REPAIR-03, B8 and the docs pass.

NEXT GATE: the orchestrator routes R10-01 (human decision first) and R10-02/R10-03. Then B8 (test-engineer), the docs pass, the B10 check and package of record, a short final code-reviewer round, and the Part B human gate.
