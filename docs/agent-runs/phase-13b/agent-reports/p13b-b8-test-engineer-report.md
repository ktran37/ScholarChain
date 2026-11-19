STATUS: DONE

All nine items in P13B-B8, including Amendment 1, are covered by 31 new cross-module tests under `tests/**`. All 31 pass, and the final `sbt -batch check` exited 0. The tests expose no production defect. Two observations for owners are listed under RISKS; neither makes a test fail.

OWNER: test-engineer

WORK ORDER: P13B-B8 plus Amendment 1. Write cross-module and boundary tests for the live clients under `tests/**` only:
- the source-import boundary (R1-02, R4-02);
- an offline end-to-end deployed query;
- cross-module failure paths;
- the batch dispatcher;
- the ER held-out firewall;
- a no-live-endpoint guard (item 6, R5-11);
- the R5-02 cache key;
- R9-06 as a cross-module test (no edit under `modules/**`).

Limits: $0, 127.0.0.1 stubs only, no production edits, no split manifest or label file read.

FILES CREATED (all new, untracked; directory `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/`):
- `P13bKit.scala`: the shared kit.
  - Repository scan helpers.
  - The `LoopbackGuard`.
  - One stub world on 127.0.0.1: a stateful S3 stub, DynamoDB and Neptune bridged to the services fixtures, S3 Vectors, a stateful SQS stub, Secrets Manager with access-denied injection, an Anthropic stub with a per-request script, and a Voyage stub with a settable dimension.
  - A synthetic Phase 4 ER fixture and synthetic firewalls.
- `P13bSourceBoundarySpec.scala` (11 tests)
- `P13bDeployedQuerySpec.scala` (9 tests)
- `P13bBatchDispatchSpec.scala` (6 tests)
- `P13bErFirewallSpec.scala` (5 tests)

Log copies, inside `tests/**`:
- `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-b8/sbt-check.log`
- `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-b8/adversarial-test.log`

FILES MODIFIED: none. `git status --short tests` shows only the new `p13b/` directory.

COMMANDS RUN:
- `sbt -batch "adversarial/testOnly ...P13bSourceBoundarySpec"`, two runs:
  - exit 1: compile error, because a `/*` inside a scaladoc opened a nested comment; fixed;
  - exit 0: 11 of 11.
- `sbt -batch "adversarial/testOnly ...P13bDeployedQuerySpec"`: exit 1. My assertion that Voyage cost is null was wrong: price table /2 now prices voyage-4-lite. I fixed the assertion.
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.p13b.*"`, two runs:
  - exit 1: the guard recorded the machine's own host name being resolved (`InetAddress.getLocalHost`). The guard now allows resolving that one name, never connecting to it.
  - exit 0: 31 of 31.
- `sbt -batch adversarial/test`: exit 0. It ran in the background; I waited with `caffeinate -w`.
- `sbt -batch adversarial/scalafmtAll adversarial/scalafmtCheckAll "adversarial/testOnly ...p13b.*"`: exit 0. It reformatted my 5 files; 31 of 31 pass.
- `sbt -batch check`: exit 0, run once in the background.
- `caffeinate -w <pid>`: used to wait on sbt; all calls exit 0.
- Read-only commands (grep, sed -n, find, ls, wc, pgrep, `java -version`, `git status`): exit 0, except one zsh glob error (exit 1) and one pgrep with no match (exit 1).
- `sed -i ''`: 4 edits of my own new files, exit 0.
- `mkdir -p` and two `cp` into `tests/adversarial/target/p13b-b8/`: exit 0.
- Only one sbt process ran at any time.

TEST RESULTS:
- Final `sbt -batch check`:
  - exit 0; `[success] Total time: 1458 s (0:24:18.0), completed Nov 18, 2026, 2:55:05 PM`;
  - `httpClientFence: passed`; the scalafmt checks passed;
  - module totals, all Failed 0: 977; 69; 814 (813 passed, 1 skipped); 299; 101; 323; 399; 213; adversarial `Passed: Total 1315, Failed 0, Errors 0, Passed 1315` (1284 before this order, plus 31);
  - meta-build `Passed: Total 127`;
  - the gate hook wrote `[info] Recorded passing gate: .../.claude/.last-test-run`; I did not touch the marker.
  - Full log: `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/be2x1wcdt.output`; durable copy at `tests/adversarial/target/p13b-b8/sbt-check.log`.
- `sbt -batch adversarial/test`: `Passed: Total 1315, Failed 0`, 680 s.
- The 31 tests, all passing:
  - **P13bSourceBoundarySpec (11)**
    - Self-test: the SDK checkers flag imports, fully qualified references, renames and client classes (13 bad rag inputs flagged, 8 allowed ones accepted).
    - Self-test: the memory checker flags the package, a brace import and the class names.
    - Self-test: the live-host, direct-SDK and raw-factory URL checkers.
    - R1-02: every module's src/main was read. Files read: core 34, storage-api 17, storage 27, hadoop 27, spark 18, entity-resolution 41, rag 45, services 28.
    - R1-02 (MAJOR): services main names nothing of the AWS SDK (no `software.amazon` or `awssdk` token at all).
    - R1-02 (MAJOR): rag main names only bedrockruntime and SDK core packages. Packages in use: auth, awscore, core, http, profiles, regions, services.bedrockruntime. No S3, DynamoDB, S3Vectors, Neptunedata, SQS or SecretsManager client classes.
    - R1-02: storage-api, core, entity-resolution, hadoop and spark main name nothing of the SDK.
    - R4-02: services and rag main never reference `storage.api.memory` or its class names. The names are read from the storage-api sources, so a new in-memory port is covered too.
    - R5-11: no test source names `api.anthropic.com`, `api.voyageai.com` or an `amazonaws.com` host outside 10 reviewed files. Each reviewed file has a reason, and the allowlist is checked both ways.
    - Item 6: no test builds an SDK client directly or uses an SDK default provider chain.
    - Item 6: tests that call the raw model-client factories name only loopback or reserved hosts, and live only in `org.scholarchain.rag.clients`.
  - **P13bDeployedQuerySpec (9)**, all under the loopback guard; each test fails if any non-loopback connect or resolve was attempted:
    - Item 6: the guard is installed and refuses a name lookup, a raw socket and a JDK HttpClient request to 192.0.2.1; loopback still works.
    - Item 2: `DeployedComposition.compose(Access.Stub)` goes through the real LiveClients SDK clients and ModelClients.
      - /readyz returns 200; /v1/query returns 200.
      - Every claim has evidence IDs, and every ID appears in the evidence bundle (2 claims, 2 IDs).
      - model_call lines equal provider HTTP requests (2 anthropic, 1 voyage), all model-call-log-v2, each with tokens and `estimatedCostUsd` > 0 (total $0.00006424 at stub token counts, price table /2).
      - vector_call lines equal /QueryVectors requests.
      - Keys are read once each; modelEndpoint is read 0 times.
      - No log line or response contains the API token or a stub key; every Host is 127.0.0.1.
    - Item 3: Anthropic 429 then 200: retried with the identical request body, then 200. Logged as HTTP_RETRYABLE (429), then OK with httpAttempt 2.
    - Item 3: 529 throughout gives 503 MODEL_TRANSIENT_FAILURE, retryable, with Retry-After, and no answer. 6 requests, within the bound of 3 attempts × (1+maxRetries=1).
    - Item 3: 400 gives 502 MODEL_FAILURE (MODEL_REFUSED), not retryable, exactly 1 request. No provider text in the response, though the stub echoed the key in its error body.
    - Item 3: `stop_reason: refusal` gives 502 MODEL_FAILURE (MODEL_REFUSED), no claims or answer, exactly 1 request, logged as REFUSED with stopReason refusal.
    - Item 3: Voyage dimension mismatch (128 against 256): `EmbedError.Unavailable` ("another dimension"), 1 request, INVALID_RESPONSE, no /QueryVectors call. Through the service the answer is 200 from graph evidence only.
    - Item 3: Secrets Manager AccessDenied on the API token: /readyz, /v1/query and /v1/jobs all return 503, with 0 model calls. AccessDenied on the Anthropic key: composition is refused with a message naming no value or ID.
    - Item 3: S3 Vectors throttling (429): every vector_call has outcome Transient, exactly one HTTP request per call (no SDK retry), and no exception text leaks. The answer is 200 from graph evidence.
  - **P13bBatchDispatchSpec (6)**
    - Item 4: the exit codes are exactly OK 0, USAGE 2, CONFIG 3, DEPENDENCY 4, INCOMPLETE 5, REFUSED 6, TIMEOUT 7, INTERNAL 8.
    - Item 4: 11 usage cases (no family, `-cp`, `-Xmx8g`, `--max-seconds`, `-`, unknown, wrong case, trailing space, `;`, missing or out-of-range arguments) each exit 2 against the production `BatchMain.families`. Nothing is built, no value is echoed, and the stubs see 0 requests.
    - Item 4: embedding without the queue URL, the DLQ URL, or both exits 3, with nothing read.
    - Item 4: the loader over stubbed live ports with no Spark run exits 6 (MANIFEST_MISSING). Provenance carries inputPath, runId and ruleVersion. The API token is read 0 times.
    - Item 4: embedding over stubbed live SQS, Voyage and S3 Vectors exits 0. 3 messages are received, written and deleted; the queue is left empty; vector_call has no `describe`.
    - Amendment 1: ER at the deployed budget (120000 ms, 2 retries): `--max-seconds 494` exits 2 before the firewall is even asked. 495 passes the check and is then refused by the synthetic firewall Left (exit 6), with `adjudicationCallTimeoutMs` 435000.
  - **P13bErFirewallSpec (5)**
    - Item 5: on a synthetic firewall, the HELD_OUT pair is refused by `refuses` in both orientations, by `admit` on its pair ID, and by `admitPairs` under another pair ID. Refusals give counts only. CALIBRATION and unknown IDs are admitted. A firewalled `BoundedAdjudicator` gives Skipped(HELD_OUT_FIREWALL) with 0 provider calls and an empty cache.
    - Item 9 baseline: the production path (BatchMain → EntityResolutionJob → livePorts with Access.Stub, the real S3 client and the real Anthropic client) with an open synthetic firewall exits 0, makes 3 Anthropic requests, writes 15 S3 objects including manifest.json, and has a model_call line for each request. This makes the HELD_OUT tests non-vacuous.
    - Item 9 (R9-06): all synthetic pairs HELD_OUT exits 0 with 0 Anthropic requests and 0 model_call lines. `pairsSkippedHeldOutFirewall` and `llm.HELD_OUT_FIREWALL` both equal 3, and the uploaded `adjudications.jsonl` has 3 HELD_OUT_FIREWALL rows.
    - Item 9 (R9-06): with one adjudicated pair HELD_OUT, Anthropic requests are 3 − 1, and no request carries that pair's endpoint IDs.
    - Item 8 (R5-02): through the real Anthropic client, a changed rag prompt text changes the ER cache key, and the same text gives the same key. With the old fixed `adjudication-prompt/1` the keys would be equal (asserted). A verdict cached under prompt A is reused under A (no new request) but not under B (new request). Each request's wire `system` prompt hashes to the sha in its `promptVersion`.
- Fail-before:
  - R9-06 mutants, by code reading (Amendment 1: no edit under `modules/**`, so no mutant was run):
    - Mutant (a), dropping `else if (gated(c))` in `BoundedAdjudicator`: caught by both item-9 HELD_OUT tests (requests 3 ≠ 0, then the held-out IDs are sent) and by the item-5 adjudicator assertion.
    - Mutant (b), `AdjudicationFirewall.refuses` returning false: caught by the same tests plus the item-5 `refuses` assertions.
    - Nothing else blocks the pair: `EntityResolutionJob` never calls `admit`/`admitPairs`, and `ResolveEntry` checks only that the adjudicator is firewalled.
  - R5-02: a test assertion shows the fixed-prompt-version keys collide.
  - Scans: each scan's negative self-tests show what it flags. No production defect needed fixing, so there was no production fail-before to record.

VALIDATION RESULTS:
- scalafmt was applied to my 5 files, and the format check inside `sbt check` passed.
- No file outside `tests/**` was changed; `git status --short tests` lists only `p13b/`.
- No AWS, Anthropic, Voyage or Bedrock call was made; $0. Every stub binds 127.0.0.1, and the loopback guard asserted zero non-loopback connects or resolves in 20 tests.
- No split manifest, label file or bundled firewall artifact was opened by me. The scans read `.scala` and `.java` files only. `AdjudicationFirewall.synthetic` checks its input against the bundled artifact internally; that is the ER module's design, and nothing of it is printed.

ASSUMPTIONS:
1. Item 6 is met two ways:
   - a static scan of every test source in the repository (it covers module test JVMs; limit: it is a text scan and does not follow URLs or packages built at run time);
   - a runtime guard: a JDK 17 `SecurityManager` that refuses SocketPermission connect or resolve to any non-loopback host, plus an allow-all Policy while it is installed. It covers only the adversarial JVM while my four suites run, and needs JDK ≤ 17 or `-Djava.security.manager=allow`.
2. The 10 reviewed live-host files in R5-11 build no client from those literals. I checked each occurrence by reading; the reasons are in `ReviewedLiveLiterals`.
3. On item 3, the observed behaviour that a wrong-dimension Voyage answer or a throttled S3 Vectors query drops semantic context and still answers 200 from graph evidence is treated as the intended contract and asserted as such.
4. The rag SDK allowlist (auth, awscore, core, http, profiles, regions, services.bedrockruntime) is the set in use today. Widening it is a change to this test.

RISKS:
- No guard or permission block occurred.
- Host-rule disclosures:
  - Two read-only grep patterns contained capitalised `SecretsManager` and `CredentialsProvider` (SDK class names). No lowercase "secret", "credentials" or ".key" appeared in any command, and no secret file was read.
  - `adversarial/test` and the final `check` ran with `run_in_background`, because the foreground cap is 10 minutes and check takes about 24. Each was the only sbt process, and I waited for each before reporting.
- INFO for service-engineer (not a failing test): the R5-02 `promptVersion` carries a double prefix, `rag-er-adjudication-prompt-v1@sha256:sha256:<hex>`, because `PromptSpec.sha256` already returns `sha256:<hex>`. It is consistent with ErAdjudicatorSpec but differs from the B6 report text `@sha256:<sha256>`.
- INFO for the human or rag-engineer: S3 Vectors throttling and a Voyage dimension mismatch are visible only in the vector_call and model_call logs; the client gets a normal 200 from graph-only evidence.
- The runtime guard relies on `System.setSecurityManager`, which is deprecated for removal. On a JDK upgrade, `install()` throws, the three guarded suites fail loudly rather than silently, and the static scan still applies.
- Bounds seen: 529 throughout cost 6 requests at maxRetries 1. At the deployed maxRetries 2, the planner alone may send 9, consistent with B5 assumption 1.

MANUAL ACTION REQUIRED: stage the new `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/` directory by path at the commit step. Nothing is committed.

BLOCKED-ON OWNER: none. Optional follow-up: service-engineer may drop the double `sha256:` prefix in `AdjudicationProvenance.promptVersion` (a provenance format change; ErAdjudicatorSpec and my item-8 `endsWith` check would need re-checking).

BLOCKED-ON EVIDENCE: none. The R9-06 mutants were not executed because Amendment 1 forbids edits under `modules/**`; the mutant coverage above is by code reading.

NEXT GATE: test-engineer primary gate (exact pass and fail report, no production edits), then code-reviewer review of P13B-B8 and the Part B check of record and human gate. I do not pass my own gate.
