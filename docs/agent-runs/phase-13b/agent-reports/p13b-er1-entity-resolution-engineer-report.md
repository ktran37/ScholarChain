STATUS: DONE

OWNER: entity-resolution-engineer

WORK ORDER: P13B-ER1. Build the production adjudication firewall for the services `entity-resolution` batch family:
- (b) a sha-pinned firewall artifact derived from the frozen /7 manifest, bundled as a module resource;
- (a) a public AdjudicationFirewall that refuses HELD_OUT pairs, kept apart from the held-out evaluation path;
- (c) a TEST-ONLY synthetic constructor that refuses the real inputs;
- (d) an in-memory resolver entry that returns output bytes.
$0, no network, no model call. No held-out evaluation, no metric, no label file read. Territory: modules/entity-resolution/** only.

FILES CREATED (root /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/):
- src/main/resources/firewall/adjudication-firewall-split-v7.json (the artifact)
- src/main/scala/org/scholarchain/entityresolution/review/AdjudicationFirewall.scala (FirewallEntry, FirewallQuery, FirewallArtifact, AdjudicationFirewall)
- src/main/scala/org/scholarchain/entityresolution/run/ResolveEntry.scala (ResolveSource, PreparedInput, OutputFile, InMemoryRun, ResolveEntry)
- src/test/scala/org/scholarchain/entityresolution/review/AdjudicationFirewallSpec.scala (15 tests)
- src/test/scala/org/scholarchain/entityresolution/review/FirewallArtifactCliSpec.scala (2 tests)

FILES MODIFIED (same root):
- src/main/scala/org/scholarchain/entityresolution/adjudicate/Adjudication.scala: new trait AdjudicationGate; BoundedAdjudicator gets an optional gate, plus `firewalled` and `BoundedAdjudicator.firewalled(...)`.
- src/main/scala/org/scholarchain/entityresolution/review/SplitV7Cli.scala: new command `firewall-artifact-v7`.
- src/main/scala/org/scholarchain/entityresolution/review/ReviewCli.scala: usage text only.
- src/main/scala/org/scholarchain/entityresolution/run/ResolveCli.scala: now builds its input through ResolveEntry.prepare, adjudicationConfig and input. Same formulas, so its output bytes are unchanged.
- src/test/scala/org/scholarchain/entityresolution/IndependenceSpec.scala: adds run/ResolveEntry.scala to the named matching-side list and to the label-type check.
- README.md: command 11, the exit-code table row, and a new section "Production adjudication firewall (P13B-ER1, condition 3)".

API THAT SERVICE-ENGINEER WILL CALL (package `org.scholarchain.entityresolution.review` unless noted):
- `AdjudicationFirewall.load(): Either[String, AdjudicationFirewall]`
  - Reads the bundled class-path resource `firewall/adjudication-firewall-split-v7.json`.
  - Checks the pinned sha256, the schema, contentSha256, that the split is FROZEN entity-work-grouped-split/7, and the frozen manifest's file sha256.
  - Needs no repository, label file, approval record or S3 read.
- `firewall.admit(pairIds: Seq[String]): Either[String, Vector[String]]`
  - Left if any ID is a HELD_OUT gold pair (or null); the message gives counts only, never a pair ID or text.
  - CALIBRATION IDs and IDs outside the gold set are admitted.
- `firewall.admitPairs(qs: Seq[FirewallQuery(pairId, task: ResolutionTask, leftId, rightId)]): Either[String, Vector[FirewallQuery]]`: applies rule 1 and rule 2 (see the matching rule below).
- `firewall.refuses(task, leftId, rightId): Boolean`: the AdjudicationGate (rule 2).
- `org.scholarchain.entityresolution.adjudicate.BoundedAdjudicator.firewalled(cfg, provider, cache, firewall)`
  - A refused pair, or a gate that throws, is Skipped("HELD_OUT_FIREWALL") before any prompt, cache read or provider call.
  - The pair stays UNRESOLVED. The skip is recorded in adjudications.jsonl and in manifest llm.counts.
  - The firewall descriptor is appended to `describe`, so it reaches the config digest, the run ID and manifest llm.provider.
- `org.scholarchain.entityresolution.run.ResolveEntry.runInMemory(src: ResolveSource, decidedAt: String, adjudicator: Option[BoundedAdjudicator] = None, llmPolicyOverride: Boolean = false): Either[String, InMemoryRun]`
  - Input is `ResolveSource.Queue(text, name)` or `ResolveSource.Phase4(works, matchCandidates, pairCandidates: Option[String], includeCoauthorPairs, name)`.
  - `InMemoryRun(runId, manifestSha256, files: Vector[OutputFile(path, bytes)], output)`: `files` are the exact bytes that Outputs.write writes under `<out>/<runId>/`, sorted by path.
  - It refuses an adjudicator that is not firewalled (`ResolveEntry.UnfirewalledRefusal`).
  - It applies the CLI's llm.enabled rule: the shipped policies say false, so services must pass `llmPolicyOverride = true`, which is recorded in the manifest.
  - The caller closes the adjudicator.
- Helper: `ResolveEntry.adjudicationConfig(llm, modelVersion, promptVersion)` with `ResolveEntry.policyLlm` gives the policy bounds the CLI uses. LanguageModelAdjudicator.config(base) then overrides the versions.
- Test constructor: `AdjudicationFirewall.synthetic(Seq[FirewallEntry(pairId, endpointKey, partition)])` or `syntheticFromText(text)`.

ARTIFACT:
- Path: modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json.
- sha256 5d9c8052983b1b6d9bd477fbd36f66707eeda0cbd7b9f87d2d4ca7218a032caf, pinned in `AdjudicationFirewall.PinnedArtifactSha256`.
- contentSha256 7f550db6d700d3fb55e004cfb71ffcb2b6aea2b55a3b0efc2dafe08725e9b85b.
- Schema adjudication-firewall-v1, code adjudication-firewall/1.
- 283 pairs: 169 CALIBRATION, 114 HELD_OUT. Each row is pairId, endpointKey, partition and nothing else.
- Provenance:
  - frozen manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json: file sha256 5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb (pinned in `FirewallArtifact.FrozenManifestFileSha256`), manifestSha256 bcba715715503e9084e695b9f9628c678a2e03d241ea37ed8c9c02d6235d9c90;
  - queue sha256 33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e;
  - approval record sha256 439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5. This equals freeze.approvalRecordSha256, and the record approves aa49b8fd…9872.
- After the full gate run, both files still hash to these values (shasum).

MATCHING RULE (how a production pair is matched to a gold pair):
- (1) Pair ID: the same `review-pair/v1` pair ID as the gold set.
- (2) Endpoint key: `ek-v1:` + hash32(adjudication-firewall-endpoint/v1, task, min endpoint ID, max endpoint ID).
  - The endpoint IDs are the resolver's view IDs (am-v1 mention IDs, source-record work IDs). They are computed from each gold pair's queue line by Intake.readQueue, the same code a production run uses.
  - So rule 2 catches a gold pair under any other pair ID, in either orientation, or with a reference spelling that the ID rules normalise.
  - Tested: a renamed and swapped pair, and a padded sourceRecordId that rule 1 misses.
- The resolver gate applies rule 2 only, because candidates carry no pair ID. Rule 2 covers every pair whose sides are the gold sides.

COMMANDS RUN:
- shasum -a 256 (manifest, queue, artifact, three times): exit 0.
- sbt -batch entityResolution/compile: exit 0.
- sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli firewall-artifact-v7 --split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json --queue modules/entity-resolution/review-queue/review-queue.jsonl --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --out modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json": exit 0. It printed "pairs 283: CALIBRATION 169, HELD_OUT 114".
- sbt -batch testOnly AdjudicationFirewallSpec, three runs:
  - exit 1: compile error, Value vs Obj;
  - exit 0: 15/15;
  - exit 0: 15/15. This run was meant as a fail-before check, but it ran unmodified code because the mutation edit was denied (see RISKS).
- sbt -batch testOnly FirewallArtifactCliSpec: exit 0, 2/2.
- sbt -batch entityResolution/scalafmtAll entityResolution/scalafmtCheckAll: exit 0.
- sbt -batch entityResolution/test: exit 1. "Failed: Total 803, Failed 2": IndependenceSpec, because the firewall sat in a matching-side package and referred to the review package. I moved it to the review package and registered ResolveEntry.scala in the spec.
- sbt -batch scalafmtAll plus testOnly of the three specs: exit 0, "Passed: Total 29".
- sbt -batch entityResolution/test: exit 0.
- sbt -batch check: exit 0, run once in the background. I waited with caffeinate -w <pid>; it ran 25 min.
- Read-only commands: git status, git diff --stat, grep, pgrep, ps: all exit 0.
- mv (2 files) and rmdir (2 empty directories): exit 0.

TEST RESULTS:
- sbt -batch entityResolution/test: "[info] Passed: Total 803, Failed 0, Errors 0, Passed 802, Skipped 1" (B6 baseline 786; 17 new tests).
- sbt -batch check:
  - "[info] httpClientFence: passed"
  - Passed totals: 977; 69; 803 (Passed 802, Skipped 1); 101; 299; 393; 321; 194; 1284, all with Failed 0.
  - "[success] Total time: 1506 s (0:25:06.0)"
  - "Passed: Total 127, Failed 0"
  - "[info] Recorded passing gate: .../.claude/.last-test-run". The gate wrote this marker, not me.
- New tests cover:
  - a HELD_OUT pair is refused with counts only;
  - a CALIBRATION pair and an unknown pair are admitted;
  - a renamed, swapped or re-spelled HELD_OUT pair is refused;
  - a firewalled adjudicator never calls the provider or touches the cache;
  - a throwing gate fails closed;
  - a tampered artifact is refused, also after a content rehash, by the pin;
  - the artifact has no label field or label value;
  - the artifact recomputed from the frozen manifest is byte-equal to the bundled one, and both pins hold;
  - the synthetic constructor refuses the bundled artifact, the frozen manifest, a relabelled rehash, and real pair IDs or endpoint keys;
  - in-memory bytes equal the file-based CLI output, for a synthetic queue and for the phase4-sample;
  - the in-memory entry refuses an unfirewalled adjudicator;
  - a firewalled in-memory run makes 0 provider calls. The HELD_OUT_FIREWALL count equals the ungated call count, and that count is checked to be above zero so the test is not vacuous.

VALIDATION RESULTS:
- scalafmtCheckAll passed.
- IndependenceSpec passes (12/12): no matching-side source refers to the review package.
- The derivation reads only the manifest and the queue. No label file was read and no metric was computed.

ASSUMPTIONS:
1. A production pair counts as a gold pair only when both endpoints match (rule 1 or 2). A pair that shares one endpoint or a group key with a HELD_OUT pair is admitted.
2. On the resolver path a HELD_OUT pair is skipped for adjudication only: it is recorded, counted and stays UNRESOLVED. The run itself is not refused, and deterministic resolution of the pair is not blocked. Callers that want the whole run to fail closed call `admit` / `admitPairs` first.
3. The artifact is bound to the split by the pinned manifest file sha256. It is not a full split verification, which needs the label files.

RISKS:
- Permission block, verbatim. I tried a temporary edit of Adjudication.scala (`false && gate.exists(...)`) to show a fail-before. It was denied: "Permission for this action was denied by the Claude Code auto mode classifier. Reason: [Destructive or Unwanted Actions]." I stopped that path. There is no mutation fail-before evidence. The new tests failed before this work only in the sense that the API did not exist.
- Reading the frozen manifest put two CALIBRATION assignment rows (which carry a label field) into my tool output. I did not copy them into any file or this report.
- The synthetic constructor is fenced by MUnit being on the class path. A production caller could still wire a synthetic firewall by hand. The run manifest would then show "TEST-ONLY", and code review is the backstop.
- Services must pass llmPolicyOverride = true, because the policies ship with llm.enabled=false.
- The FirewallArtifactCliSpec run prints the command's summary lines to the test log. These are counts and hashes only.
- Other agents' working-tree changes exist outside my territory; I did not touch them.

MANUAL ACTION REQUIRED:
- At the Part B gate, the human decides whether assumption 2 (skip vs refuse the whole run) and assumption 1 (whole-pair match only) are the intended policy.
- Nothing is committed.

BLOCKED-ON OWNER:
- service-engineer (not my territory). Wire EntityResolutionFamily:
  1. call AdjudicationFirewall.load() (exit 6 on Left);
  2. build BoundedAdjudicator.firewalled(adapter.config(ResolveEntry.adjudicationConfig(llm, ...)), adapter, cache, firewall);
  3. call ResolveEntry.runInMemory(..., llmPolicyOverride = true);
  4. upload InMemoryRun.files through ObjectStore;
  5. remove the FirewallUnavailable refusal.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: Gold-set evaluation and match-policy review. No metric was run in this order (H1). That means code-reviewer review of P13B-ER1, then the Part B human gate. I do not pass my own gate.
