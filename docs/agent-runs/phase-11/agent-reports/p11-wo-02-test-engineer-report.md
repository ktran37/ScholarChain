# P11-WO-02 test-engineer report

Saved by the orchestrator from the agent's final report (2026-11-15/16). Evidence copies: `../verification/p11-wo-02/` (`sbt-check.plain.log`, `meta-build-test.log`, `p11-specs.log`, `SHA256SUMS`). Development logs remain in `target/p11-wo-02/`.

Orchestrator verification: `git status --short` shows only ` M build.sbt`, ` M project/src/test/scala/VersionLedgerSpec.scala` (P11-WO-01), `?? docs/agent-runs/phase-11/`, `?? tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/` (8 files, 3153 lines). No `modules/**` change. The plain log shows the eight module totals with 0 failed, `[error] Failed: Total 1248, Failed 6, Errors 0, Passed 1242` for adversarial, `SBT_CHECK_EXIT=1`, six `==> X` lines (all `DEFECT`-labelled P11 tests), and 0 `BindException`.

```text
STATUS: PARTIAL
OWNER: test-engineer
WORK ORDER: P11-WO-02. Add Phase 11 adversarial tests under tests/** for all 21 README categories without changing production code, run every local test with `sbt check`, show the AWS rule is met, and report production defects as BLOCKED-ON OWNER with the failing tests left in place.

Summary: the tests are written and all 21 categories have new Phase 11 tests. `sbt check` exits 1, deliberately: 6 new tests fail because they expose real production defects, and per the work order they stay in place. 1,242 of 1,248 adversarial tests pass; every other module passes.

FILES CREATED: tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/{P11ApiSpec, P11ConfigSpec, P11FaultSpec, P11GraphSpec, P11IngestSpec, P11RagSpec, P11RedactionSpec, P11Http}.scala (7 specs plus a loopback-only raw-socket helper). Logs in target/p11-wo-02/.
FILES MODIFIED: none. build.sbt and project/src/test/scala/VersionLedgerSpec.scala are the P11-WO-01 change.

COMMANDS RUN:
- Development: one warm sbt server, `sbt --client "adversarial/testOnly <specs>"` many times (exit 0 or 1), `adversarial/Test/scalafmt` (exit 0), `adversarial/Test/scalafmtCheck` (exit 0 after formatting), `sbt --client shutdown` (exit 0); no JVM left running.
- `sbt check > target/p11-wo-02/sbt-check.log`, ONCE, 2026-11-16T01:03:58Z to 01:19:25Z: SBT_CHECK_EXIT=1, total time 922 s.
- `sbt "reload plugins" test "reload return"`: META_EXIT=0 (run separately because the gate stops at the first failing step).
- Read-only greps for the AWS and network evidence.

TEST RESULTS (full sbt check; scalafmtCheckAll, scalafmtSbtCheck and Test/compile succeeded):
| Module | Suites | Result |
| storageApi | 3 | Total 43, Failed 0, Passed 43 |
| core | 31 | Total 886, Failed 0, Passed 886 |
| entity-resolution | 64 | Total 682, Failed 0, Passed 681, Skipped 1 |
| storage | 13 | Total 168, Failed 0, Passed 168 |
| rag | 25 | Total 267, Failed 0, Passed 267 |
| hadoop | 25 | Total 292, Failed 0, Passed 292 |
| spark | 11 | Total 88, Failed 0, Passed 88 |
| services | 14 | Total 118, Failed 0, Passed 118 |
| adversarial | 64 | Failed: Total 1248, Failed 6, Errors 0, Passed 1242 |
- Meta-build (separately): Passed: Total 93, Failed 0.
- New Phase 11 work: 7 specs, 72 tests; 66 pass, 6 fail. Per spec: Fault 13/0 failed, Rag 14/1, Api 9/0, Ingest 11/0, Graph 3/0, Redaction 6/2, Config 16/3.
- No sparkDriver BindException (count 0).

Failing tests (all labelled DEFECT), real output:
1. P11RagSpec "P11-12c DEFECT (rag-engineer, LOW)": Chunker.normalize: 'every run of whitespace or control characters becomes one space', yet: chunk 0 offset 400 U+0085, chunk 0 offset 428 U+2028, chunk 0 offset 449 U+2029, chunk 0 offset 450 U+3000
2. P11RedactionSpec "P11-20e DEFECT (rag-engineer, MEDIUM)": synthesis Unavailable: the answer holds the provider text: synthesis: model error: 401 invalid api key sk-P11REDACTzQ9. Same text in the audit for Unavailable, Refused, Transient x3 and planner Unavailable.
3. P11RedactionSpec "P11-20f DEFECT (rag-engineer, LOW)": the audit stores "violations":["claims[0].bogusP11REDACTzQ9.bogusP11REDACTzQ9: MALFORMED_JSON"]
4. P11ConfigSpec "P11-21p DEFECT (domain-engineer, LOW)": 9007199254740993 -> stored 9007199254740992; -9007199254740993 -> stored -9007199254740992; the same value as a document string: accepted 9007199254740992
5. P11ConfigSpec "P11-21l DEFECT (rag-engineer, LOW)": rag='retrieval.fusionPolicyVersion 'P11MARKERq7Zx-value-put-in-the-wrong-field' is not the implemented fusion-v1'. Services startup refusal gives the same text.
6. P11ConfigSpec "P11-21n DEFECT (hadoop-engineer, LOW)": accepted: reducers=Some(HashMap()); dblp-extract would run with Some(2) reducers instead of failing closed

VALIDATION RESULTS: coverage by requirement (new = Phase 11 test; existing = read and confirmed):
| # | Category | Tests | Production path exercised | Result |
| 1 | Malformed and truncated DBLP XML | new 01a, 01b; existing XmlAdversarialSpec "every prefix of a record yields Truncated..." | XmlRecordInputFormat, DblpMapLogic, DblpExtractJob | pass |
| 2 | Unicode and confusables | new 02a, 02b; existing UnicodeAdversarialSpec | TextNorm.fold; Resolver.run | pass |
| 3 | Duplicate and conflicting DOIs | new 03a, 03b | Doi.canonical, DblpExtractJob, Resolver | pass |
| 4 | Common names, reordered author lists | new 04a, 04b | Resolver, PairExpansion | pass |
| 5 | Very large blocking groups | new 05a; existing CommonNameSpec test 1 | BlockingLogic.mapWork and reduce | pass |
| 6 | Unresolved or conflicting edge endpoints | new 06a | Spark Pipeline, GraphAnalytics | pass |
| 7 | Empty and disconnected graphs | new 07a; existing SparkGraphAdversarialSpec case 10 | Spark jobs 1-9 | pass |
| 8 | Distinct degree, components, paths, bridges, k-core | new 08a | Spark jobs 1-9 | pass |
| 9 | Large teams, common-name resolution | new 09a, 09b, 04a | PairExpansion, RunConfig, Resolver | pass |
| 10 | Missing topic/institution/abstract/profile metadata | new 10a-10e | CollaborationWorkflow, SemanticRetriever, ObjectStore port | pass |
| 11 | Duplicate vector keys, stale model versions | new 11a, 11b | SemanticRetriever, SemanticContextBuilder, storage VectorLoad | pass |
| 12 | Prompt injection in title, abstract, chunks | new 12a, 12b, 12d (pass); 12c (fail) | GraphStages.publications, UntrustedText, SemanticContext, Chunker | 12c DEFECT |
| 13 | LLM malformed JSON, fabricated IDs | new 13a, 13b; existing G5a/G5b read | AnswerSynthesis, ClaimVerifier, structured-call loop | pass |
| 14 | Unsupported claims | new 14a, 14b | ClaimVerifier | pass |
| 15 | Neptune timeout | new 15a, 15b, 15c (observation), P11-19h | RunLoader/NeptuneLoad, BoundedGraph, services QueryService | pass |
| 16 | DynamoDB conditional-write conflict | new 16a, 16b, P11-19i | ConditionalPut, JobStore.move, IdempotencyRecord | pass |
| 17 | S3 Vectors throttling | new 17a-17d | VectorLoad, Retry, SemanticRetriever, services GuardedVectorIndex | pass |
| 18 | Replay and idempotency | new 18a-18c, 17a | QueryService.withKey, RunLoader resume | pass |
| 19 | API authn, authz, bodies, timeouts | new 19a-19i; existing AuthSpec read | Auth, Router, Routes, Paths, HttpHost, QueryCommand, QueryService, JobStore, WorkflowRunner | pass |
| 20 | Logging redaction | new 20a-20d (pass); 20e, 20f (fail) | access-log observer, store items, rag AuditWriter, LanguageModel attempts | 2 DEFECTS |
| 21 | Configuration omissions | new 21a-21o (13 pass); 21l, 21n, 21p (fail); 21j observation | ConfigLoader/Resolver/Validator, Startup.compose, ServiceComposition, ServiceSettings, RagSettings, RunConfig, loadSparkAnalytics | 3 DEFECTS |

Production behaviors with no relevant test anywhere (before Phase 11):
- rag Chunker: no production caller, so full-text chunks are never on a runtime path; only its module unit test.
- storage NeptuneLoad: a submit whose response is lost after Neptune accepted it (now observed in 15c).
- services: S3 Vectors throttling through the REST semantic breaker and readiness (now 17d).
- rag BoundedGraph.withTimeout: unbounded cached thread pool; a graph call that ignores interrupts leaks a thread per call. Still untested.
- services ServiceSettings.from: clamps out-of-range operations values (now 21j, observation).
- ConfigResolver env Long precision; RunConfig.fromProperties per-job reducers; RagSettings value echo; provider error text in the audit (the defects above).

AWS rule:
(1) "Run all tests that do not require live AWS": the full sbt check plus the separate meta-build run. No test carries the MUnit tag "aws"; nothing excluded.
(2) "Bounded AWS integration tests only under the approved profile": no live AWS test written or run (run-status.md decision).
AWS and network grep over tests/** and modules/** (*.scala, *.sh, *.py, *.conf; target/ excluded):
- AWS_PROFILE: 1 hit, ConfigResolverSpec.scala:482, a negative test showing a ${AWS_PROFILE} placeholder is refused (UNRESOLVED_PLACEHOLDER).
- --profile, software.amazon, amazonaws: 0 hits.
- "aws <word>": 1 hit, a comment in ConfigModel.scala:282 (arn:<aws partition>...).
- Outbound client code: every HttpClient, Socket and URI.create in test code targets 127.0.0.1 (services TestKit, CapacitySpec, HardeningSpec, ReviewRound3Spec, P11Http). The only production listener is HttpHost's server bind.
- http(s):// literals in tests are identifier data (doi.org, orcid.org URL forms) plus one Referer header value http://x/<marker> in P11RedactionSpec. None opens a connection.
- No reference to the scholarchain or scholarchain-readonly profile in any test.

Repository state at the end: git status --short: M build.sbt, M project/src/test/scala/VersionLedgerSpec.scala, ?? docs/agent-runs/phase-11/, ?? tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/. git diff --stat: the two P11-WO-01 files only.

ASSUMPTIONS:
1. A defect test fails until fixed, so sbt check exit 1 is the intended result of "leave failing tests in place".
2. The verifier rebinding a claim from fabricated evidence IDs to real bundle facts (13a) is intended behaviour; fabricated IDs never survive in the response.
3. The windows text form in documents and a numeric string for neptune.port are documented behaviour, not defects.
4. Running the meta-build tests separately is acceptable evidence for that gate step.

RISKS:
- Guard block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh  What: command references secret material: f.key  Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context." A Bash python edit whose text contained the Scala `f.key`. Not retried; same edits made with the Edit tool.
- Stop hook "test marker is older than your source changes": the marker cannot be written while the defect tests fail; not touched.
- Observation 15c (storage-engineer): a submit whose response is lost is resubmitted. submits=3 folders=2 maxSubmitsPerFolder=2 loadIdsReported=2 unreportedAcceptedLoads=1. One folder loaded twice; one accepted Neptune load never recorded.
- Observation 17d (service-engineer): with S3 Vectors throttled, all 4 queries answered 200 graph-only, but /readyz returns 503 because breaker-semantic is open.
- Observation 21j (service-engineer): synchronousDeadlineMs=1, maxConcurrentLlmCalls=100000, maxWorkflowRetries=1000 silently clamped to 100 ms, 64 workers, 3 attempts.
- BoundedGraph.withTimeout thread leak untested. Neptune, DynamoDB and S3 Vectors simulated by port fakes only.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER:
- rag-engineer, MEDIUM, P11-20e: LanguageModel.scala puts e.detail.take(200) from the model error into AttemptRecord.violations and the StructuredCallFailure reason; through CollaborationWorkflow it reaches the abstention reason (returned by the API) and the QueryAudit. Input ModelError.Unavailable("401 invalid api key sk-<marker>"). Expected: a fixed error code only. Command: sbt "adversarial/testOnly org.scholarchain.adversarial.p11.P11RedactionSpec".
- rag-engineer, LOW, P11-20f: decode violation text persisted in the audit. Input {"claims":[{"text":"<m>","bogus<m>":1}]. Expected: codes without output text. Same command.
- rag-engineer, LOW, P11-12c: Chunking.scala Chunker.normalize uses [\s\p{Cntrl}], missing U+0085, U+2028, U+2029, U+3000, against its documented contract. Command: sbt "adversarial/testOnly org.scholarchain.adversarial.p11.P11RagSpec".
- rag-engineer, LOW, P11-21l: RagSettings.scala echoes retrieval.fusionPolicyVersion in its refusal, logged by services as startup_refused; breaks the ConfigValidator never-echo rule. Command: sbt "adversarial/testOnly org.scholarchain.adversarial.p11.P11ConfigSpec".
- domain-engineer, LOW, P11-21p: ConfigResolver.scala (around lines 306-308, 472-473) checks Math.abs(l.toDouble) <= 2^53; double rounding accepts +/-(2^53+1) and stores +/-2^53. Input SCHOLARCHAIN_BRIDGE_RANDOM_SEED=9007199254740993. Same command.
- hadoop-engineer, LOW, P11-21n: RunConfig.scala fromProperties drops non-integer reducers.<job> via flatMap(toIntOption). Input reducers.dblp-extract=four. Observed Right, 2 reducers; expected Left. Same command.

BLOCKED-ON EVIDENCE: a fully passing sbt check and the gate marker; both wait on the six owner fixes.

NEXT GATE: orchestrator review of the pass/fail report; P11-WO-03 (code-reviewer); P11-WO-04 repair loop.
```
