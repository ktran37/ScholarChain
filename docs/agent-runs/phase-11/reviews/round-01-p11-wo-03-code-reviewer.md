# P11-WO-03 review, round 1 (code-reviewer)

Saved by the orchestrator from the agent's final report (2026-11-16). Verdict: **REQUEST_CHANGES**. 1 MAJOR, 13 MINOR, 3 NIT. The P11-WO-01 build diff is approved. Reviewer edited no file.

Orchestrator follow-up for the reviewer's BLOCKED-ON EVIDENCE (repository-wide grep for AWS profiles, AWS SDK imports and non-loopback sockets): `../verification/p11-wo-03/aws-network-grep.txt`. Result: one `AWS_PROFILE` hit (a negative config test), no AWS SDK, no aws CLI invocation in modules or tests, every test socket and HTTP client targets 127.0.0.1, the only production network code is the `HttpHost` server bind.

## 1. Correctness and data loss
No data loss found. The two silent value changes (P11-R1-05, P11-R1-06) are filed under heading 2.

## 2. Contract and schema drift
- **P11-R1-05 MINOR (domain-engineer).** `modules/core/src/main/scala/org/scholarchain/core/config/ConfigResolver.scala:303-310` and `:472-476`. Input `SCHOLARCHAIN_BRIDGE_RANDOM_SEED=9007199254740993`, or the same value as a document string. `Math.abs(l.toDouble) <= 2^53` is checked after rounding to a double; accepted and stored as 9007199254740992. Impact: the bridge seed silently differs; reproducibility provenance wrong; breaks the documented "integer within +/- 2^53" contract. Verified: code plus test output.
- **P11-R1-06 MINOR (hadoop-engineer).** `modules/hadoop/src/main/scala/org/scholarchain/hadoop/RunConfig.scala:161`. Input `reducers.dblp-extract=four`. `flatMap(toIntOption)` drops the bad value; the job runs with `defaultReducers` (2); the `int()` helper at 143-148 fails closed for every other key. Impact: a misconfigured job runs anyway (performance only). Verified: code plus test output.
- **P11-R1-04 MINOR (rag-engineer).** `modules/rag/src/main/scala/org/scholarchain/rag/embedding/Chunking.scala:139` against its contract at `:124-125`. Input text with U+0085, U+2028, U+2029 or U+3000. `[\s\p{Cntrl}]` without UNICODE_CHARACTER_CLASS keeps them. Impact: chunk text and hashes break the documented normalization; no runtime caller today (test-engineer claim, not verified by the reviewer). Verified: code plus test output.

## 3. Artifact ownership violations
No verified findings. `git diff --stat` shows only `build.sbt` and `project/src/test/scala/VersionLedgerSpec.scala` (build-engineer, P11-WO-01, matching the human decision). Untracked: 8 test files under `tests/**` (test-engineer) and `docs/agent-runs/phase-11/**` (orchestrator records plus the human-written `human-gate-aws-profile.md`). No `modules/**` change. `validate-agent-files.sh --all`: VALIDATION PASSED.

## 4. Security, secrets, IAM assumptions, injection
- **P11-R1-01 MAJOR (rag-engineer).** `modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala:230` (attempt `violations`) and `:236` (`model error: ${e.detail.take(200)}`); `runtime/CollaborationWorkflow.scala:552` and `QueryPlanner.scala:168` pass the reason into `abstain`, the answer summary, `QueryAudit.abstentionReason` (`CollaborationWorkflow.scala:808`) and `modelCalls` (`:790`). Input: a `LanguageModel` returning `ModelError.Unavailable("401 invalid api key sk-...")` (a real AccessDenied also carries an account ID and role ARN). Impact: provider error text is returned in the answer and persisted in two stores; services `QueryService.classify` (`modules/services/.../app/QueryService.scala:681-703`) treats this abstention as SUCCEEDED, so the text reaches the HTTP 200 body, the stored job `answerRecord`, and the QuerySession audit. Violates CLAUDE.md rule 4. Latent until a live model adapter exists (Phase 12), but the port contract invites adapters to put provider text in `detail`. Expected: only fixed error codes. Verified: code path end to end plus test output (planner; synthesis Unavailable, Refused, Transient).
- **P11-R1-02 MINOR (rag-engineer).** `runtime/AnswerSynthesis.scala:86` (`${v.path}` carries model JSON key names); `LanguageModel.scala:289-298` stores them in the audit and feeds them back as `repairHint`; also `:264` (model-supplied `modelId`). Contract `LanguageModel.scala:61-62`: the repair hint holds "the violation codes ... (never its text)". Input `{"claims":[{"text":"x","bogus<payload>":1}]}`. Impact: model-controlled text stored in the audit and echoed into the next prompt. Verified: code plus test output.
- **P11-R1-03 MINOR (rag-engineer).** `runtime/RagSettings.scala:264-268` echoes `retrieval.fusionPolicyVersion` in its refusal, breaking `ConfigValidator.scala:7-8` ("never echoes the rejected value"). Input `SCHOLARCHAIN_RETRIEVAL_FUSION_POLICY_VERSION=<secret>`. Impact: `Startup.compose` returns that text and `Main` logs it as `startup_refused` on stderr (`Main.scala:148-150`, `:155`). Verified: code plus test output.
- AWS rule: no verified findings. None of the 8 new test files names an AWS profile or opens a non-loopback socket (`P11Http` hardcodes 127.0.0.1). No AWS SDK in `project/Versions.scala`; `SecretsManagerTokenSource` (`Auth.scala:146-151`) is a stub with no network. `scripts/*.sh` make AWS calls only with `--execute`; nothing in Phase 11 ran them. Limit: no repository-wide grep possible for the reviewer (closed by the orchestrator grep above).

## 5. Hadoop and Spark distribution mistakes
No verified findings beyond P11-R1-06. The 8 KiB split lookback in `XmlRecordInputFormat.scala:80-89` is a documented limit. P11GraphSpec expected betweenness and k-core values checked by hand (D 12, C 10, G 6): correct.

## 6. Entity-resolution over-merging and unreported uncertainty
- **P11-R1-12 MINOR (entity-resolution-engineer).** `cluster/Clusterer.scala:212-216` (rejected pairs only reported as `negativeEdgesInCluster`, never enforced); `run/Resolver.scala:509-520` (only deterministic hard rules become cannot-links); `:586-588` (negative edge becomes only a review item); `:633-634` (every member gets `LinkStatus.LINKED`). Input: A~B ACCEPTED by score, B~C ACCEPTED by score, A~C REJECTED by score. Impact: A and C merged into one cluster, link records carry no uncertainty flag; only the review queue signals it. Not verified whether downstream surfaces it. If a ratified Phase 5 decision covers this, close as accepted.

## 7. Storage idempotency and provenance
- **P11-R1-07 MINOR (storage-engineer).** `modules/storage/.../load/RunLoader.scala:781-786`: `Retry.run(...)(ports.graph.submit(req))` retries a Transient submit error; the Neptune loader has no client token. Input: the submit response is lost after Neptune accepted it. Impact: the same folder submitted twice with mode NEW; the first accepted load ID is never recorded in the RunLedger or the load report and never polled (observed submits=3, folders=2, unreportedAcceptedLoads=1). Final graph state unaffected; provenance (rule 3) misses a Neptune load, and its failure would go unseen. Verified: code plus test observation.

## 8. RAG grounding and unsupported claims
No verified findings. P11-13a, 13b, 14a, 14b exercise the verifier with fabricated IDs, inflated values and an invented award; it holds.

## 9. API behavior and failure handling
- **P11-R1-08 MINOR (service-engineer).** `modules/services/.../app/QueryService.scala:85` and `:681-703`: the model is passed to rag raw, with no guard, breaker or timeout; a model failure gives SUCCEEDED and HTTP 200 "ABSTAINED: ...", cached under the Idempotency-Key with no retry hint; a hung model holds a worker (`Slot` releases after `super.run()`, `WorkflowRunner.scala:64-69`), so enough hung calls exhaust workers and every query gets 429 QUEUE_FULL. Latent today (only `LocalLanguageModel`). Verified: code reading.
- **P11-R1-09 MINOR (service-engineer; needs a human decision).** `app/Operations.scala:43-49`, `:60-63`; `QueryService.scala:54`. `/readyz` returns 503 whenever the optional semantic breaker is open while queries still get 200 graph-only answers (17d). Impact: with a `/readyz` load-balancer check, S3 Vectors throttling takes every task out of service. Matches the documented Phase 10 rule: a design question.
- **P11-R1-10 MINOR (service-engineer).** `app/ServiceSettings.scala:236-252`: `from` silently clamps `synchronousDeadlineMs=1`, `maxConcurrentLlmCalls=100000`, `maxWorkflowRetries=1000` to 100 ms, 64 workers, 3 attempts; `problems` (`:132-185`) never sees the raw values. Impact: configured value differs from the effective one with no violation and no log line. Verified: code plus test 21j.
- **P11-R1-11 MINOR (rag-engineer).** `runtime/GraphTemplates.scala:264-288`: `BoundedGraph` uses an unbounded `newCachedThreadPool`; on timeout `f.cancel(true)`, so a graph port that ignores interrupts leaks a thread per template call; an `InterruptedException` from `f.get` is not `NonFatal`, so it escapes without cancelling `f`. Input: a `GraphQuery` blocking on non-interruptible I/O. Impact: thread growth under a sustained Neptune stall (bounded inside services by the graph guard; unbounded for any other caller). No test. Verified: code.

## 10. Tests that would pass even if the behavior were broken
- **P11-R1-13 MINOR (test-engineer).** `tests/adversarial/.../p11/P11IngestSpec.scala:209-213`: `works + DUPLICATE + CONFLICT >= 3` adds counters from different streams; DUPLICATE=2 comes from three identical venue rows (`DblpMapLogic.scala:122-126`, `GroupResolver.scala:69`). Removing the CONFLICT count and conflicts line from `GroupResolver` still gives 1 + 2 + 0 = 3. Fix: assert the conflicts stream's losers per work ID.
- **P11-R1-14 MINOR (test-engineer).** `P11ConfigSpec.scala:198-218`: 21p asserts only the environment path; a fix to `parseEnv` alone passes while the document-string and numeric paths (`ConfigResolver.scala:303-310`) stay broken. The comment at line 203 contradicts the test's own output.
- **P11-R1-15 NIT (test-engineer).** 15c, 17d, 21j are observation tests that do not fail on the defect; 21j (`P11ConfigSpec.scala:370`) pins the clamped values (invert after the P11-R1-10 fix); 19e accepts 200 for a zero-width-space-only question; 17c's semantic-failure check is skipped with zero index calls; 20b relies on `Thread.sleep(500)`.

## 11. Documentation claims not supported by implementation
Contract mismatches already filed: P11-R1-04, -02, -03, -05.
- **P11-R1-17 NIT (rag-engineer).** `runtime/GraphTemplates.scala:44` says "Phase 9 is uncommitted"; `git log` shows Phase 9 committed as 820ee3d.

## 12. Cost and cleanup risks
- **P11-R1-16 MINOR (infra-engineer; carried, self-documented).** `scripts/run-bounded-pipeline.sh:54-60`: the runtime bound is client-side only. Input: SIGKILL of the script, or a hung step. Impact: the EMR cluster keeps running and incurring cost; no server-side timeout or auto-termination policy. No cost now (nothing deployed); must be closed before any Phase 12 `--execute`.

## Test-engineer candidates

| Candidate | Disposition | Severity, owner | Is the test correct? |
|---|---|---|---|
| P11-20e | Confirmed (P11-R1-01), upgraded from MEDIUM | MAJOR, rag-engineer | Yes |
| P11-20f | Confirmed (P11-R1-02) | MINOR, rag-engineer | Yes |
| P11-12c | Confirmed (P11-R1-04) | MINOR, rag-engineer | Yes for the documented contract; does not check U+00A0 |
| P11-21l | Confirmed (P11-R1-03) | MINOR, rag-engineer | Yes |
| P11-21p | Confirmed (P11-R1-05) | MINOR, domain-engineer | Correct but incomplete (P11-R1-14) |
| P11-21n | Confirmed (P11-R1-06) | MINOR, hadoop-engineer | Yes |
| 15c | Confirmed (P11-R1-07) | MINOR, storage-engineer | Not a guard |
| 17d | Behaviour confirmed; documented Phase 10 rule (P11-R1-09) | MINOR, human decision | Not a guard |
| 21j | Confirmed (P11-R1-10) | MINOR, service-engineer | Pins the defect; invert after fix |

## Gate judgments
- Every production behavior has a relevant test: **NOT MET** (BoundedGraph leak P11-R1-11; model failure or hang through services P11-R1-08; Chunker on a runtime path; weak tests P11-R1-13/-14/-15).
- No reviewer or test-engineer edited production code: **MET**.
- Ownership of every changed or new file matches docs/agents.md: **MET**.
- G3 (all tests pass): **NOT MET** at present (`sbt check` exit 1, 6 DEFECT tests).
- P11-WO-01 diff: **approved**.

VERDICT: REQUEST_CHANGES

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P11-WO-03. Read-only adversarial review of the full repository and the current diff in the 12-point order; disposition of the test-engineer's candidates; gate judgments; APPROVE or REQUEST_CHANGES.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git status --short (0); git diff --stat (0); git diff (0); git status --short --untracked-files=all (0); git log --oneline -3 -- tests/adversarial (0); ls on run, test, module, script and verification folders (0); .claude/hooks/validate-agent-files.sh --all (0, VALIDATION PASSED); git grep -n "submit" -- modules/storage/src/main (BLOCKED)
TEST RESULTS: not run (sbt outside the reviewer allowlist). Relied on verification/p11-wo-02/p11-specs.log (Total 72, Failed 6, Passed 66) and the test-engineer report.
VALIDATION RESULTS: validate-agent-files --all PASSED. Ownership checked: no violation. Every finding checked against the cited lines.
ASSUMPTIONS: 1. run-status.md phase decisions are given. 2. Chunker having no production caller is the test-engineer's claim. 3. Whether P11-R1-12 is a ratified Phase 5 design is unchecked. 4. P11-R1-01 severity assumes a live model adapter will put provider text in ModelError.detail.
RISKS: Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh  What: command not on the code-reviewer read-only allowlist: git grep -n "submit" -- modules/storage/src/main  Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all.  Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner." Not retried. Review depth sampled in hadoop, spark and entity-resolution.
MANUAL ACTION REQUIRED: The human decides P11-R1-09 and whether P11-R1-12 is accepted design.
BLOCKED-ON OWNER: rag-engineer: P11-R1-01, -02, -03, -04, -11, -17. domain-engineer: P11-R1-05. hadoop-engineer: P11-R1-06. storage-engineer: P11-R1-07. service-engineer: P11-R1-08, -10 (and -09 after the human decides). entity-resolution-engineer: P11-R1-12 (if not accepted design). test-engineer: P11-R1-13, -14, -15. infra-engineer: P11-R1-16.
BLOCKED-ON EVIDENCE: repository-wide grep (orchestrator); a current-tree sbt check after repairs.
NEXT GATE: P11-WO-04 repair loop, then P11-WO-05 and the human Phase 11 gate. G1 is not met while P11-R1-01 is open.
```
