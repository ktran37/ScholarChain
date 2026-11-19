## Verdict: APPROVE WITH CONDITIONS

None of the three changes has to be redone. On professor condition 3, I found no code path in the production batch job where a HELD_OUT gold pair reaches a model call or a cache read.

**Conditions:**
- **Before any live entity-resolution run, and before the human writes an approval record for one:** fix P13B-R9-01.
- **Before the first live ER run (recommended):** P13B-R9-02.
- **Human, at the Part B gate:** decide ER1 assumptions 1 and 2. My view is below.
- **Gate evidence:** a fresh `sbt check` of record is needed for the combined tree after rag-engineer's current run.

**Gate evidence for these pieces.** `part-b/verification/p13b-b6-er-01-sbt-check.txt` covers both Scala changes and the infra files.
- The run started at 10:16:29 and ended `[success] ... 10:40:52`.
- Totals: 977/69/803 (1 skipped)/299/203/393/321/101/1284, all Failed 0. `httpClientFence: passed`, VersionLedgerSpec 127/127, "Recorded passing gate", `[exited with code 0]`.
- Every file was last changed before the start:
  - ER files: up to 09:27:30.
  - `EntityResolutionJob.scala` 10:16:20 and `ErBatchJobSpec.scala` 10:16:21 (the log recompiles one services main source and two test sources at 10:16:30).
  - infra/terraform files: 10:02-10:05.
- `split-manifest-v7.json`, `human-gate-er-split-v7.md`, `review-queue/` and the constitutional files have no working-tree change (`git status --short` printed nothing).

## Condition 3 (the held-out firewall), point by point

1. **Nothing reads label files.**
   - The production `AdjudicationFirewall.load()` reads only the bundled resource (`AdjudicationFirewall.scala:461-475`).
   - The module's resources are only `firewall/` and `policy/`, so no queue or label file is in the jar.
   - `derive` reads the frozen manifest and the queue only. Assignment fields such as the label are parsed and dropped (`:200-216`). That is in memory, from the manifest, not from a label file. The ER1 work order allows this.
   - EntityResolutionJob reads only the Phase 4 export through ObjectStore.
2. **Artifact contents.**
   - `parse` requires the exact top-level key set and the exact row key set {pairId, endpointKey, partition} (`:255-287`).
   - The spec checks that no label key or label value appears (`AdjudicationFirewallSpec:94-125`).
   - I read the artifact header and rows: 283 pairs (169 CALIBRATION, 114 HELD_OUT). Each row has only the three fields.
3. **Pinned and derived from the frozen manifest.**
   - `FrozenManifestFileSha256` 5425fc49… (`:68`) is checked by `derive` (`:168-172`) and by `fromBytes` (`:454`).
   - `PinnedArtifactSha256` 5d9c8052… (`:418`) is checked before parsing (`:443-447`).
   - The spec recomputes the artifact byte for byte and checks both pins (`Spec:68-83`). Both held in the 10:16 gate.
   - The CLI also checks the approval record's sha256 and its approval line (`SplitV7Cli` firewallArtifact).
4. **A HELD_OUT pair never reaches a model call or a cache read.**
   - Single call site: `Resolver.scala:284` (`a.adjudicate`). The candidate's `leftId` and `rightId` are the view IDs (`views(d.leftId)`).
   - The gate runs right after the `enabled` check and before the conflict check, the prompt, the cache and the provider (`Adjudication.scala` diff, `else if (gated(c))`). A gate that throws refuses.
   - Renamed and swapped pairs: rule 2 uses an orientation-free endpoint key that ignores the pair ID (`FirewallArtifact.endpointKey`).
   - Re-spelled pairs: endpoint IDs come from `MentionIds.mentionId(source, recordId, position)` and `StableIds.workId`, shared by `Intake.mentionSide` and `Phase4Intake.mentionView`/`workView` (`Views.scala:23-28,108-110,201`). Tested at `Spec:160-188`.
   - In-memory path: `runInMemory` refuses an unfirewalled adjudicator (`ResolveEntry.scala:174`).
   - Production path: `EntityResolutionJob.scala:186` uses `BoundedAdjudicator.firewalled` with `AdjudicationFirewall.load()` (`:457`). `ErBatchJobSpec:435-469` shows 0 model calls with a non-zero baseline.
   - CLI path: not firewalled, and can only reach test doubles. See P13B-R9-03.
5. **The held-out evaluation path is separate.** The firewall gives no `VerifiedSplit`, no labels and no HELD_OUT list. `evaluate-held-out` keeps its full verification and is untouched.
6. **The synthetic constructor cannot take real inputs.**
   - It is refused without MUnit (`:515`) and refused for the frozen manifest text, the bundled artifact text, a re-hashed copy that names the frozen manifest, and any real pair ID or endpoint key (`:521-546`). Tested at `Spec:249-277`.
   - Structurally, a deployed composition refuses to build clients while a test framework is on the classpath (`DeployedComposition.scala:17-19`), and a synthetic firewall needs one. So the two cannot meet in a deployed task. munit is Test-scoped (`build.sbt:87`).
7. **Tests use synthetic data.**
   - ErBatchJobSpec is fully synthetic.
   - AdjudicationFirewallSpec uses the queue lines of one real HELD_OUT and one real CALIBRATION pair (side data only, never printed, the provider must not be called) and the real phase4-sample export (no adjudicator). See P13B-R9-04.

## Other checks

- **Whole-run policy (skip vs refuse).**
  - Assumption 2 (skip and continue): I agree for production. Gold pairs were drawn from the same DBLP/OpenAlex/Crossref samples, so refusing the whole run could block real runs. Skipping is what condition 3 protects: no model verdict on a HELD_OUT pair exists outside the evaluation path, so none can feed prompt optimization.
  - Caveats for the human to accept:
    - (a) Deterministic decisions and scores of HELD_OUT pairs are still written to `curated/entity-resolution/`. This is the limit already accepted in `human-gate-er-split-v7.md:43`. Add the rule that no threshold or prompt tuning reads production ER outputs joined with labels.
    - (b) Production outputs for those pairs are biased toward UNRESOLVED and must never stand in for the held-out evaluation.
    - (c) The skip records which decisions are gold HELD_OUT pairs; the artifact already makes that public.
  - Assumption 1 (whole-pair match only): I agree. It is consistent with the accepted D-B(a) shared-key caveat.
- **`--run-id` meaning and the input path.**
  - `--run-id` is now the Hadoop run.
  - The input is `curated/hadoop/<S>/<R>/phase4-jsonl/`, checked against the export manifest's sha256, line counts, inputRunId and snapshot (`EntityResolutionJob.scala:352-453`). `S3Layout.run` validates the run-ID form (a bad one gives exit 3, CONFIG).
  - Nothing stages this export yet (P13B-R9-05).
- **Create-only writes, `manifest.json` last.** Verified at `:277-350`:
  - `putIfAbsent`; an object with the same bytes is Unchanged; other bytes under an existing key are REFUSED and never overwritten.
  - Writing stops at the first failure or at interruption; `manifest.json` comes last.
  - Tested at `ErBatchJobSpec:608-636`.
- **IAM facts vs Terraform.** `IamActions` (`:478-488`) matches the entity-resolution role in `runtime/main.tf`:
  - GetObject on `curated/hadoop/*` and `curated/entity-resolution/*`;
  - PutObject on `curated/entity-resolution/*`;
  - ListBucket on those two prefixes;
  - GetSecretValue on the anthropic secret only (`role_secret_arns`);
  - `bedrock_statement` only when enabled.
  - No DynamoDB, S3 Vectors, SQS or Neptune. The recorded port calls agree (`ErBatchJobSpec:638-668`).
- **R7-03 and R7-04 kept.**
  - `deployedProblems` = `llmProviderProblems`.
  - Static provenance on every outcome (tested on TIMEOUT, `:530-542`).
  - Live `adjudicationProviderCalls` counter.
- **100-call budget.**
  - `budget = max(1, min(policy maxCalls 100, --max-pairs))` (`:184`); tested for 1, 100 and 5000 (`:502-528`).
  - Output tokens per call: `DefaultMaxOutputTokens` 2048 (`AdjudicationRequests.scala:40`).
- **Stale "exits 6" text:** still present. See P13B-R9-01.

## Earlier findings

| Finding | Status | Evidence |
|---|---|---|
| R8-01 stop margin | CLOSED | `run-batch-task.sh` `STOP_MARGIN_SECONDS=120`: refuses a larger value, appends `--max-seconds <maxSeconds-120>`, refuses `--max-minutes` below 3, all before any AWS call; the values are integer-validated before the arithmetic. Mutants V21-V27 were killed (`mutants-scripts/summary.txt`, 37/37). Residual: no summary when ECS itself stops a task; the optional service-engineer SIGTERM hook stays open. |
| R8-02 smoke-test bound | CLOSED | `smoke-test.sh` `JOB_MAX_SECONDS=420`, 1..900; the help text and `scripts/README.md` give the 360 s rationale; S16-S18 killed. |
| R8-03 | CLOSED | `envs/course/main.tf:257-261`; the README row is corrected too. |
| R8-04 | CLOSED | `observability/main.tf:68-71` no longer lists `status`; the query text is unchanged. |
| R8-07 (1) | CLOSED | The `infra/terraform/README.md` "Model output budget" row states the 360 s deadline, the 90 s revert value and the 420 s smoke-test default. |
| R8-07 (2), (3) | OPEN | Orchestrator, for the gate pack. |
| R8-05 | OPEN | `docker/batch/Dockerfile:12` is still stale (build-engineer). |
| R8-06 | OPEN | Human or service-engineer. |
| B6 "firewall not available" (BLOCKED-ON entity-resolution-engineer) | CLOSED | ER1 and B6-ER-01. |

## New findings, most severe first

**P13B-R9-01 LOW (before any live ER run and before an ER approval record). Owner: infra-engineer.**
- **Where:** the text says entity-resolution "exits 6 ... the held-out firewall is not available yet":
  - `scripts/run-batch-task.sh:31-32` (header);
  - `scripts/run-batch-task.sh:211-212` (the dry-run `note`: "an execution today ends FAILED");
  - `scripts/README.md:169`;
  - `infra/terraform/README.md`, "Batch image, worker program and job entry points" row (around line 91);
  - `scripts/test/test-run-batch-task.sh` and mutant V20 in `scripts/test/mutants.sh`, which pin the stale note.
- **Problem:** this is now false. An execution runs up to 100 Anthropic calls. A human writing an approval record from this dry run could under-estimate the cost. The scripts also do not say that `--run-id` is the Hadoop run whose `phase4-jsonl` export is read.
- **Fix:**
  - Replace the text with the real behaviour: firewalled adjudication; budget `min(100, --max-pairs)`; input `curated/hadoop/<S>/<R>/phase4-jsonl/` must exist, otherwise exit 6 with nothing written.
  - Update the test and V20.
  - Optionally, check `--run-id` against `^run-[0-9a-f]{32}$` in `check_family_args`.

**P13B-R9-02 LOW (recommended before the first live ER run). Owner: entity-resolution-engineer.**
- **Where:** `AdjudicationFirewallSpec:160-188` and `:412-448`; `ErBatchJobSpec:193-199`.
- **Problem:** rule 2 protects the production path only if `Phase4Intake` gives the same endpoint IDs for a gold pair's sides as `Intake.readQueue` does for its queue line. By code reading it does (both use `MentionIds.mentionId` and `StableIds.workId`). But the two specs compute keys on one path each, and no test ties them together, including for non-DBLP sources (OpenAlex record IDs).
- **Fix:**
  - Add a synthetic test that writes the same pair as a queue line and as a Phase 4 export (one DBLP side and one OpenAlex or Crossref side) and asserts equal endpoint keys.
  - Optionally, a counts-only run of the real firewall over `src/test/resources/phase4-sample` (it is from the Phase 4 run the queue was drawn from).

**P13B-R9-03 LOW. Owner: entity-resolution-engineer.**
- **Where:** `ResolveCli.scala` `run`, around lines 174-177: `new BoundedAdjudicator(cfg, p, new InMemoryAdjudicationCache)` with no gate. The default queue is the gold queue, which holds all 114 HELD_OUT pairs.
- **Problem:** the CLI path is not firewalled. It is safe only because `Doubles.byName` refuses real providers (`:20`, `:93`). The README section claims nothing about the CLI, but the bar "never reaches ... including the CLI path" is not met mechanically.
- **Fix:**
  - State in `ResolveCli` and the README that the CLI adjudicator path accepts doubles only, and that a real provider must come through `BoundedAdjudicator.firewalled`.
  - Pin "no real provider name is accepted by `Doubles.byName`" in a test, if none exists.

**P13B-R9-04 NIT. Owner: entity-resolution-engineer.**
- **Where:**
  - `AdjudicationFirewallSpec:13-19` says every resolver run is over SYNTHETIC fixtures. But `:359-390` runs the real phase4-sample export (`SOURCE.txt`: real DBLP/OpenAlex/Crossref samples; no adjudicator, no labels), and `:160-219` use real queue side data of one HELD_OUT and one CALIBRATION pair.
  - The `SplitV7Cli` `firewallArtifact` doc names `firewall.FirewallArtifact.derive`; the package is `review`.
- **Fix:** correct both comments. There is no condition-3 impact.

**P13B-R9-05 INFO (gate item). Owner: to be assigned by the human (UNASSIGNED; B6 suggested hadoop-engineer or infra-engineer, and a deploy-engineer run).**
- **Problem:** nothing writes `Phase4JsonlExport` output to `curated/hadoop/<snapshot>/<run>/phase4-jsonl/`, so a live ER run would be REFUSED (exit 6, nothing written, no model call). The cost bound of a live run (default 100 calls) also needs human approval.

**P13B-R9-06 INFO. Owner: test-engineer (B8).**
- **Problem:** there is no mutation fail-before for the gate; ER1's attempt was denied by the auto-mode classifier, as its report records. ErBatchJobSpec's HELD_OUT test cannot pass vacuously (its baseline is above 0).
- **Fix:** in B8, run two mutants: drop `else if (gated(c))`, and make `refuses` return false. Expect AdjudicationFirewallSpec and ErBatchJobSpec to fail.

**P13B-R9-07 INFO (commit step). Owner: orchestrator or human.**
- The artifact `modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json` and every new ER and services file are untracked. Stage them by path, or `load()` fails closed (exit 6). The file mode is 0600.
- Also note: the split holds 114 HELD_OUT pairs (75/39). The professor's approximate figure is 113 (75/38); the human already accepted 114 in `human-gate-er-split-v7.md:21`.

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 9. Read-only review of the uncommitted P13B-ER1 (firewall), P13B-B6-ER-01 (ER batch job) and P13B-B7-FOLLOW-03 (stop margin, smoke-test bound, text fixes). Focus: professor condition 3. Close or keep open R8-01..R8-04 and R8-07 (1).

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN (exit status):
- `ls` of phase-13b, agent-reports, part-b, verification: 0
- `git -C <root> status --short`: BLOCKED
- `git status --short`: 0
- `git diff` of `Adjudication.scala`; `ResolveCli.scala`; `SplitV7Cli.scala`, `ReviewCli.scala` and `IndependenceSpec.scala`; `build.sbt` with `Dependencies.scala`; `entity-resolution/README.md`; `run-batch-task.sh`; `scripts/README.md` with `smoke-test.sh`; `S3Layout.scala`: 0
- `ls -R` of services `er`/`batch`, `deployed`/`observe`, ER resources: 0
- `ls -la docker/batch`, `ls -la` of the firewall resource, `ls -la` of phase4-sample: 0
- `grep` on `Phase4Intake.scala` with a backslash: BLOCKED
- `git show HEAD:Resolver.scala | grep` (twice): 0
- `git show HEAD:build.sbt | grep -i munit`: 0
- `git show HEAD:split-manifest-v7.json | jq` with a quoted pipe: BLOCKED
- `git show HEAD:split-manifest-v7.json | jq -c keys`: 0 (top-level keys only)
- `jq .assignments[0]|keys`: BLOCKED
- `jq .assignments[0] | jq -c keys`: zsh "no matches found" (glob), no output
- `git diff -- modules/services/src/main | grep` with `\|`: BLOCKED; rerun with `-e` patterns: 0, no matches
- `git show HEAD:ReviewCli.scala | grep`: 0, no output
- `git show HEAD:entity-resolution/README.md | grep`: 0
- `git show HEAD:runtime/main.tf | grep`, `git diff runtime/main.tf | grep`, `git show HEAD:runtime/main.tf | head | tail`: 0
- `.claude/hooks/validate-agent-files.sh --all`: 0
- `git status --short --` constitutional files, frozen manifest, approval record, review-queue: 0, no output
- `ls -lT` of the gate logs and the infra and script files; `ls -lTt` of the ER and services source folders: 0
- `git diff --no-index --stat /dev/null /dev/null`: BLOCKED (my error; see RISKS)
- `git diff -U0` of the infra READMEs and `main.tf` files `| grep`; `git diff -U0 -- infra/terraform/README.md | grep`; `git diff -U0 -- scripts/README.md | grep`: 0
- `ls` of the follow-03 evidence folder: 0
- `grep -n -A12 ...` on the round-8 review: BLOCKED; read with Read instead
- Read:
  - the work orders (R9, ER1, FOLLOW-03);
  - the three reports and the round-8 review;
  - the professor and split approval records;
  - `AdjudicationFirewall.scala`, `ResolveEntry.scala`, `ResolveCli.scala` (`:1-125`), `Intake.scala`, `Phase4Intake.scala`, `Views.scala`, `Adjudication.scala` (`:1-120`);
  - both new ER specs, `EntityResolutionJob.scala`, `BatchMain.scala`, `LanguageModelAdjudicator.scala`, `ErBatchJobSpec.scala`;
  - `DeployedComposition.scala` (`:1-40`), `AdjudicationRequests.scala` (`:1-60`), the batch Dockerfile;
  - the artifact (`:1-45`), `phase4-sample/SOURCE.txt`;
  - the B6-ER-01 sbt log (`:1-25`, `:2960-3015`);
  - `run-batch-task.sh` (`:26-33`, `:200-215`), `envs/course/main.tf` (`:250-269`), `observability/main.tf` (`:64-75`);
  - the follow-03 mutant summary.

TEST RESULTS: not run. sbt and terraform are outside my allowlist and the work order forbids them. From saved evidence:
- B6-ER-01 `sbt check`: exit 0, totals as above (ER 803 with 1 skipped, services 203), fence passed, VersionLedgerSpec 127/127;
- FOLLOW-03 mutants: 37/37 killed. The orchestrator's `shasum -c` (exit 0) is per the work order; I did not re-hash.

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).
- No constitutional, frozen-manifest, approval-record or review-queue change.
- Edits are inside each owner's territory: ER in `modules/entity-resolution/**`; services in `modules/services/**`; infra in `infra/terraform/**` and `scripts/**`.
- Gate timestamps cover all Scala and infra edits.

ASSUMPTIONS:
1. Pin and artifact hashes rest on the passing spec in the 10:16 gate and the file times. I could not compute sha256 myself.
2. Gold queue side IDs and Phase 4 export IDs agree for every source. This is by code reading (the shared ID functions) plus README `:1039`: Phase 5 candidate-recall matched gold sides against this same Phase 4 run. Not tested end to end (R9-02).
3. The jar excludes test-scoped munit, per `build.sbt:87`. I did not inspect the assembly.
4. ECS and StopTask timing for the 120 s margin is from code reading, not measured.

RISKS:
- Guard blocks, quoted verbatim. I did not rephrase any to get around a block; I used Read or a plain allowlisted variant.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." The same message came for the `grep -n -A12 ...` of the round-8 review.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." (two commands containing a backslash; the services one was reissued with `-e` patterns)
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: piped command not allowed for code-reviewer: keys\" Why: Pipes are limited to read-only filters." and "... piped command not allowed for code-reviewer: keys"
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: git option that writes files, runs external programs, or reads outside the repository: git diff --no-index --stat /dev/null /dev/null Why: Options such as --output, --ext-diff, --textconv, and --no-index can write files, run external drivers, or read paths outside the repository." This was my error: law 14 forbids `--no-index`. It was blocked and nothing ran.
- I did not read any label file. From the frozen manifest I saw top-level key names only, and no assignment row.
- No Bash command I ran contained "secret", "credentials" or ".key".
- Residual risks:
  - deterministic HELD_OUT decisions and scores in production S3 (an accepted limit);
  - lost summaries on ECS-initiated stops;
  - gate evidence lapses with rag-engineer's running work.

MANUAL ACTION REQUIRED: at the Part B gate, the human:
- decides ER1 assumptions 1 and 2 (my view: accept both, with caveats (a)-(c) above);
- assigns who stages the Phase 4 JSON-lines export (R9-05);
- approves the cost bound of a live ER run;
- accepts the 114-pair HELD_OUT count against the professor's approximate figure of 113 (already ticked in `human-gate-er-split-v7.md`).

BLOCKED-ON OWNER:
- infra-engineer: P13B-R9-01.
- entity-resolution-engineer: P13B-R9-02, R9-03, R9-04.
- test-engineer: P13B-R9-06 (in B8).
- build-engineer: R8-05.
- service-engineer: optional SIGTERM hook (R8-01 residual); R8-06.
- UNASSIGNED: P13B-R9-05 (export staging; the human assigns).

BLOCKED-ON EVIDENCE: none for this verdict. A fresh `sbt check` of record of the combined tree is needed after rag-engineer's current run and after the R9 fixes.

NEXT GATE: the orchestrator routes R9-01 (and R9-02..R9-04). Then a short code-reviewer re-check of those fixes, B8 (test-engineer, including the R9-06 mutants), the final `sbt check` of record, and the Part B human gate.
