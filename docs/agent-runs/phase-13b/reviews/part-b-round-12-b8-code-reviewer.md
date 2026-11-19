## Verdict: APPROVE WITH CONDITIONS

B8's 31 tests do what the report says. None of them can pass vacuously: every scan asserts the number of files it read, every checker has a negative self-test, the firewall tests have an open-firewall baseline that makes 3 provider calls, and the loopback guard has a self-test. I found no production defect and no boundary breach. B8 wrote only under `tests/**`.

**Conditions:**
1. The B10 check of record must run after B6-REPAIR-03 and include these 31 tests. B8's own check ran 14:30:45 to 14:55:05. REPAIR-03 then edited `EntityResolutionJob.scala` (14:58:46) and `ErCallTimeout.scala` (14:59:12). `P13bBatchDispatchSpec.scala:274-281` pins the values 494, 495 and 435000.
2. The orchestrator routes R12-01 and R12-02 to test-engineer, or the human accepts them at the gate.
3. The human decides R12-03: fix it or accept it.

**B6-REPAIR-03 (R11-01): PENDING.** It has no report yet and its files are still changing, so I did not review it.

## Earlier findings
| Finding | Status | Evidence |
|---|---|---|
| R1-02 | CLOSED | `P13bSourceBoundarySpec.scala:278-321`. Files read per module are asserted greater than 0. The scan is limited to `src/main`. Fully qualified references, renames and brace imports are matched. The rag allowlist is auth, awscore, core, http, profiles, regions, services.bedrockruntime. The self-test flags 13 bad inputs and accepts 8 good ones (`:179-220`). |
| R4-02 | CLOSED | `:323-337`. The class names are read from `storage-api/.../memory`, which holds 2 files. The test also asserts that the checker does find them in services tests, so it is not vacuous. |
| R5-02 (cross-module) | CLOSED | `P13bErFirewallSpec.scala:259-345`. A changed prompt text gives a changed key. A verdict cached under prompt A is not reused under prompt B. The wire `system` prompt matches the `promptVersion` hash. |
| R5-11 (test part) | CLOSED, with a residual | `:339-352`, checked in both directions. The residual is R12-01. |
| R9-06 | CLOSED under Amendment 1 | `P13bErFirewallSpec.scala:175-255` runs the production path (BatchMain, then EntityResolutionJob, then livePorts with `Access.Stub`). I agree, by code reading, that it catches both mutants. The firewall is consulted in only one place, `Adjudication.scala:355-364`. `LanguageModelAdjudicator.admit` (`:128-171`) is a time check only. The job wires `BoundedAdjudicator.firewalled` (`EntityResolutionJob.scala:282`). It would also catch an unwired gate. The mutants were not executed. |
| R11-01 | IN PROGRESS | B6-REPAIR-03, pending. |
| R11-02 to R11-05 | Not re-checked | These are orchestrator drafts and outside this order. |
| R11-06 | Optional | No change. |
| R2-03 (check of record) | OPEN | B10, after REPAIR-03. |
| R1-01 and the other human-carried items | Carried | No change. |

## New findings, most severe first

**P13B-R12-01 LOW. Owner: test-engineer, or the human accepts it.**
- **Where:** `P13bSourceBoundarySpec.scala:154-175` and `:339-352`.
- **Problem:** the R5-11 allowlist works per file. A new live-host literal added to any of the 10 listed files passes the scan unseen. The scan also reads only `.scala` and `.java` files, so a live host in `src/test/resources` (HOCON or JSON) is never checked.
- **Why it is only LOW:** run-time refusals back it up. `LiveClients.stubbed` accepts only `http://127.0.0.1` or `localhost` (`LiveClients.scala:41-48, 132-140`), the deployed factories refuse under MUnit (`LiveClientsFactorySpec.scala:46-55`), and so does `ModelClients` in Stub mode.
- **The 10 entries are justified.** I read `LiveClientsFactorySpec` in full: its only literal is a refused input (`:75-83`). The other reasons are consistent with those run-time guards.
- **Fix:** key the allowlist by (file, host, count) or by line, and extend the scan to test resources.

**P13B-R12-02 LOW. Owner: test-engineer. Route on to rag-engineer or service-engineer only if the check below fails.**
- **Where:** `P13bDeployedQuerySpec.scala:323-337` and `:390-394`.
- **Problem:** the Voyage-mismatch and S3 Vectors-throttle tests assert only a 200 answer with evidence. They do not check that the client can see the degradation.
- **What the code does:** the workflow adds a fixed `GapNote("No semantic context: ...")` (`CollaborationWorkflow.scala:515-517` at HEAD; that region is unchanged in the diff). I did not verify that the REST answer or `/v1/explain` shows it.
- **Fix:** assert that the note reaches the summary or `/v1/explain`.

**P13B-R12-03 NIT. Owner: service-engineer (optional), or the human accepts it.**
- **Where:** `LanguageModelAdjudicator.scala:42`, `s"${prompt.id}@sha256:${prompt.sha256}"`. `PromptSpec.sha256` is already `Hashing.textHash` (`Prompts.scala:12`), so the value is `...@sha256:sha256:<hex>`.
- **Impact:** cosmetic. The cache key is still deterministic and still changes with the prompt text. No document states the format (grep of the docs diff found nothing).
- **Fix:** use `s"${prompt.id}@${prompt.sha256}"`, bump `RuleVersion`, and re-check `ErAdjudicatorSpec`. Do it before the first live ER run, or accept it and record that.

**P13B-R12-04 INFO. The stubs' data.**
- Synthetic: the ER pairs, works, firewalls and keys (`P13bKit.scala:517-672`, TEST-MARKER values).
- Not synthetic: the query-path DynamoDB and Neptune stubs serve the frozen Phase 7 fixture `p7-wo-02b` (`FixtureLoader.scala:43, 92` at HEAD). That fixture is public DBLP-derived data, not a split, label or held-out source, and no adjudication runs over it. This is acceptable.
- The tests open no split manifest or label file: the scans read `.scala` and `.java` only.
- Nothing from the bundled artifact is printed. `AdjudicationFirewall.synthetic` loads it internally (`AdjudicationFirewall.scala:526-548`) and reports only a count of clashing entries.

**P13B-R12-05 INFO. The loopback guard.** It does refuse non-loopback connections.
- **How it works:** on JDK 17 (the log shows Homebrew Java 17.0.20.1), every `Socket` or `SocketChannel` connect and every `InetAddress` lookup reaches `checkPermission(SocketPermission)`. That covers the JDK `HttpClient` and the SDK's url-connection client.
- **Evidence:** the self-test shows refusals for a name lookup, a raw socket and the JDK `HttpClient` (`P13bDeployedQuerySpec.scala:74-116`). A refusal is recorded even if the caller swallows the exception, and `afterEach` then fails the test.
- **No race between suites:** they run one at a time (`build.sbt:191`, `Test / parallelExecution := false`).
- **Limits:**
  1. It covers only the adversarial forked JVM, during the 3 guarded suites (20 tests). Other suites and the module test JVMs rely on the static scan only.
  2. On JDK 18 or later, `install()` throws. The suites then fail loudly, not silently.
  3. Resolving the machine's own host name is allowed, and that may send a DNS query.
  4. `checkExec` is not refused, so a subprocess (curl, the aws CLI) would escape.
  5. A loopback proxy that forwards to a remote host would be allowed.
  6. Native or JNI sockets are not seen.
  7. With the allow-all policy installed, the JDK takes slightly different code paths than in production.

**P13B-R12-06 INFO. Process notes, disclosed in the report; carry them.**
- sbt ran in the background, against the work order's "sbt in the foreground". Only one sbt ran at a time.
- Some grep patterns used the capitalised class names `SecretsManager` and `CredentialsProvider`.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P13B-B9 round 12. Read-only review of P13B-B8 (the test-engineer p13b specs), the closure of R1-02, R4-02, R5-02, R5-11 and R9-06, the loopback guard, the R5-11 allowlist, the data hygiene of the tests, and the two INFO items. B6-REPAIR-03 only if it had reported.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `ls` of work-orders, reviews, agent-reports and verification: 0.
- `ls -lT`: the p13b folder, services er and batch, the ER firewall and Adjudication files, the check log and target folder, storage aws, services deployed, rag clients, agent-reports (twice): all 0.
- `git -C ... status ...`: BLOCKED.
- `git status --short --untracked-files=all` (services, ER, rag, tests, phase-13b; core and storage tests): 0.
- `git diff -U3 -- build.sbt`: 0.
- `git diff --stat -- modules/storage/src/main`: 0.
- `ls -l` of the allowlisted files: 0.
- `ls` of the storage-api memory folder: 0.
- `git diff -U2 -- Prompts.scala`: 0.
- `git show HEAD:CollaborationWorkflow.scala | grep` (2 calls): 0.
- `git diff -U1 -- CollaborationWorkflow.scala`: 0.
- `ls` of services test resources and `ports`: 1 (no `ports` folder).
- `git show HEAD:FixtureLoader.scala | grep` with a backslash: BLOCKED. Reissued without it: 0.
- `git diff -U0 -- docs README.md modules/entity-resolution/README.md | grep @sha256`: no match.
- `git show HEAD:query-response-sync.json | grep`: 0.
- `git show HEAD:docs/rest-api.md | grep` with `\"`: BLOCKED. Reissued: 0.
- `git show HEAD:QueryService.scala | grep gap`: 0.
- `jq` on the contract: 3 calls exit 0, and 1 BLOCKED (a `|` inside the filter).
- `.claude/hooks/validate-agent-files.sh --all`: 0.
- `git status --short --` the constitutional files, the firewall folder and the split verification folder: 0.
- Read: the R12, B8 and R11 documents; the five p13b files; `Adjudication.scala:280-459`; `LanguageModelAdjudicator.scala`; `EntityResolutionJob.scala:100-429`; `AdjudicationFirewall.scala:1-140, 380-560`; `LiveClients.scala:1-140`; `LiveClientsFactorySpec.scala`; `build.sbt:40-239`; `Prompts.scala:1-40`; the B8 check log lines 1-30 and 2900-3059.
TEST RESULTS: I ran none; sbt is outside my allowlist and the work order forbids it. From the saved log `part-b/verification/p13b-b8-sbt-check.txt`:
- exit 0; `[success] Total time: 1458 s`, completed 2:55:05 PM;
- module totals 977/69/814 (1 skipped)/299/101/323/399/213, adversarial 1315, all `Failed 0`;
- meta-build 127/127; "Recorded passing gate".
VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).
- No change to the constitutional files.
- The firewall artifact is unchanged (09:15:35); so are `Adjudication.scala` (11:23:46) and `AdjudicationFirewall.scala` (09:26:51).
- B8 changed files under `tests/**` only.
ASSUMPTIONS:
1. Adversarial 1315 = 1284 + 31. Because of read-size limits and the no-grep rule, I did not find each P13B test line in the log.
2. That `ModelClients` refuses non-loopback endpoints in Stub mode and refuses deployed mode under MUnit is taken from earlier rounds; I did not re-read it.
3. Whether the semantic gap note reaches the REST client is not verified (R12-02).
4. The mutants for R9-06 are assessed by code reading only.
RISKS:
- Guard blocks, quoted exactly; none was worked around:
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short --untracked-files=all -- modules/services modules/entity-resolution tests docs/agent-runs/phase-13b Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." (twice; both my errors).
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: piped command not allowed for code-reviewer: keys\" Why: Pipes are limited to read-only filters."
- No command contained "secret", "credentials" or ".key". I read no label file.
- B8's check predates the REPAIR-03 edits.
MANUAL ACTION REQUIRED: at the gate, the human decides R12-03, and R12-01 and R12-02 if they are not routed. The human also notes the loopback-guard limits (R12-05).
BLOCKED-ON OWNER:
- test-engineer: R12-01 and R12-02 (if routed), and an update of `P13bBatchDispatchSpec:274-281` if REPAIR-03 changes 495 or 435000.
- service-engineer: R12-03 (optional); R11-01 is in progress.
BLOCKED-ON EVIDENCE: none for this verdict. Still to come: the B6-REPAIR-03 report and its review, then the B10 check of record on the final tree.
NEXT GATE: B6-REPAIR-03 reports and gets its short review. Then the B10 check of record and package on the final tree (with the 31 B8 tests), and the Part B human gate.
