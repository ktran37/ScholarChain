STATUS: DONE

All three items of P13B-B8-REPAIR-01 are done, in `tests/**` only. The final `sbt -batch check` exited 0 and every module shows Failed 0. Nothing is routed to an owner. For R12-02, the semantic gap note does reach the client through the answer summary, so no assertion is disabled. It does not appear in `/v1/explain`; that is recorded under RISKS for information only.

OWNER: test-engineer

WORK ORDER: P13B-B8-REPAIR-01.
- R12-01: make the R5-11 live-host allowlist exact (keyed by file, host and count), extend the scan to test resources, and add two negative self-tests.
- R12-02: the Voyage-mismatch and S3 Vectors-throttle tests must assert that the client can see the semantic gap note.
- Item 3: re-check the item-8 `promptVersion` test against B6-REPAIR-04 and assert a single `sha256:` prefix.

FILES CREATED: none in source.
- Log copies:
  - `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-b8-repair-01/sbt-check.log`
  - `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-b8-repair-01/adversarial-test.log`
  - `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-b8-repair-01/p13b-run2-own-test-bug.log`

FILES MODIFIED (all still untracked, from B8):
- `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bSourceBoundarySpec.scala` (R12-01)
  - `ReviewedLiveLiterals` is now `Map[file, Reviewed(reason, Map[host -> count])]`: 9 files, 48 literals. Hosts are lower-cased.
  - `allowlistProblems` checks both directions exactly. It reports an unreviewed file, a count above the reviewed one (a new literal), or a count below it (a stale entry).
  - New test-resource scan: every `<dir>/src/test/resources` directly under `modules/` and `tests/`, so new modules are covered. File types read: `.conf`, `.json`, `.properties`, `.yaml`, `.yml`, `.txt`. Any `target` folder is skipped.
  - This file no longer names a live host itself. Its self-test inputs are built at run time, and its own entry was removed from the allowlist, so a literal added to this file now fails too.
  - Two new self-tests (listed under TEST RESULTS).
- `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bDeployedQuerySpec.scala` (R12-02)
  - New helper `semanticGapSeen`: reads `answer.summary` and GETs `links.explain`, which must return 200 and leak no stub value.
  - The Voyage-mismatch and S3 Vectors-throttle tests assert that `No semantic context:` is in the summary or in `/v1/explain`.
  - The item-2 test gains a baseline: with semantic retrieval working, the note is absent from both.
- `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bErFirewallSpec.scala` (item 3)
  - The `endsWith` checks are replaced by: equality with `<id>@${Hashing.textHash(wire system prompt)}`; the pattern `^<id>@sha256:[0-9a-f]{64}$`; exactly one `sha256:`; and no `sha256:sha256:`.
  - It also asserts that the old double-prefixed form is rejected, and that `AdjudicationProvenance.RuleVersion == "services-er-adjudicator/4"`.

COMMANDS RUN:
- `df -h /System/Volumes/Data`, twice: exit 0. 205 GiB, then 204 GiB free.
- Read-only `grep`/`find`/`sed`/`cat`/`git status`: exit 0. One zsh glob error (exit 1), then reissued with quotes.
- `pgrep -fl sbt-launch` before each sbt run:
  - The first match was the orchestrator's monitor shell, not an sbt JVM.
  - Before the check: exit 1, no sbt running.
  - Only one sbt JVM ran at any time.
- `sbt -batch adversarial/scalafmtAll "adversarial/testOnly org.scholarchain.adversarial.p13b.*"`, three runs:
  - Run 1, exit 1: my `src/test/resources/**` text in a scaladoc opened a nested comment. Fixed.
  - Run 2, exit 1: 32/33. My own self-test bug: it judged the synthetic resources against the full allowlist, so every reviewed file was reported stale. Fixed by judging only the two synthetic files.
  - Run 3, exit 0: 33/33.
- `sbt -batch adversarial/test`: exit 0.
- `sbt -batch check`: exit 0.
- All sbt runs used `run_in_background`, and I waited on the JVM with `caffeinate -w <pid>` (all exit 0).
  - By mistake I started one `caffeinate -w 1`, then stopped it with `pkill -f "caffeinate -w 1"` (it reported exit 144).
- `mkdir -p` and three `cp` into `tests/adversarial/target/p13b-b8-repair-01/`: exit 0.

TEST RESULTS:
- **Final `sbt -batch check`:** exit 0, `[success] Total time: 1464 s (0:24:24.0), completed Nov 18, 2026, 7:27:59 PM`.
  - `httpClientFence: passed`; the scalafmt checks passed.
  - Module totals, all Failed 0 and Errors 0: 977; 69; 101; 399; 299; 814 (813 passed, 1 skipped); 215; 323; adversarial `Passed: Total 1317, Failed 0, Errors 0, Passed 1317` (1315 + 2 new).
  - Meta-build `Passed: Total 127` (7:28:00 PM).
  - The gate printed `Recorded passing gate: .../.claude/.last-test-run`. I did not touch the marker.
  - Full log: `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bb3lupohc.output`, with a durable copy at `tests/adversarial/target/p13b-b8-repair-01/sbt-check.log`.
- **`sbt -batch adversarial/test`:** `Passed: Total 1317, Failed 0, Errors 0`, 682 s, completed 7:03:18 PM.
- **p13b suites inside the check:** 33 of 33 pass, 0 failed.
  - P13bErFirewallSpec 5/5.
  - P13bDeployedQuerySpec 9/9.
  - P13bSourceBoundarySpec 13/13 (11 + 2 new):
    - new: "self-test (R12-01): a new live-host literal in an allowlisted file fails the (file, host, count) check";
    - new: "self-test (R12-01): a live host in a test resource file is found and is unreviewed".
  - P13bBatchDispatchSpec 6/6. It still pins 494, 495 and 435000, and passes after REPAIR-03.
- **Output from the check:**
  - R5-11/R12-01: "356 test sources and 27 test resources read (conf=2, json=20, properties=1, txt=4; modules/entity-resolution, rag, services, spark, storage); 9 files name a live host, 48 literals, all reviewed exactly".
  - R12-02 baseline: no gap note.
  - Voyage mismatch: "gap note in summary=true, in explain=false; summary: No semantic context: the query was not embedded: the embedder is unavailable."
  - S3 Vectors throttled: "in summary=true, in explain=false; summary: No semantic context: the vector index call failed (retryable)."
  - Item 8: `promptVersion A=rag-er-adjudication-prompt-v1@sha256:0c72e55b…3978` (one prefix).
- **Fail-before for each new check.** No mutant was run under `modules/**`; the evidence is inside the tests:
  - R12-01, new literal: appending one more `sqs.eu-west-1` URL, or a new Anthropic URL, to the real `BatchMainSpec` text is flagged "a new live-host literal". The B8 per-file check (`perFileUnreviewed`) accepts the same text, which is asserted. A lower count and a vanished file are flagged as stale.
  - R12-01, resources: a synthetic HOCON (unquoted and quoted) and a JSON resource yield 3 "unreviewed file" problems. A real temporary tree is walked: `config/live.conf` is read, while `data.jsonl` and `target/copy.conf` are skipped. The B8 file walk (`P13bKit.sources`) returns nothing for that tree, which is asserted.
  - R12-02: the item-2 baseline shows the note is absent when semantic retrieval works, so the new assertion can pass only on a real degradation.
  - Item 3: the doubled form `<id>@sha256:sha256:<hex>`, which the old `endsWith` accepted, is rejected by the new pattern, and that is asserted. service-engineer's fail-before log shows that value under `/3`.

VALIDATION RESULTS:
- The format check inside `sbt check` passed after `adversarial/scalafmtAll`.
- `git status --short tests` shows only the untracked `p13b/` directory. No file outside `tests/**` was changed.
- $0: no AWS, Anthropic or Voyage call. The stubs are on 127.0.0.1 only, and the loopback guard recorded no refusal in the guarded suites.
- The resource scan prints only file paths and host strings, never content. Of the 27 resource files, none names a live host.

ASSUMPTIONS:
1. Besides the five types in the work order, I read `.yml` as a YAML variant. I did not read `.jsonl`, `.csv`, `part-*` or `_SUCCESS`. They are dataset extracts (including the ER phase4-sample pairs and the Spark decision fixtures), not configuration, and leaving them out keeps the scan away from anything label-like.
2. The resources read include the run and export manifests (`export-manifest.json`, `_run-manifest.json`, `manifest.json`) and `SOURCE.txt`. These are fixture provenance, not split manifests or label files, and only host matches are taken from them.
3. "Reaches the summary or `/v1/explain`" is met by the summary alone, as the work order allows.
4. Every allowlist count was taken on this tree, 2026-11-18. A module owner who adds or removes a live-host literal in a listed file will now fail this test and must route the count change to test-engineer. That is the intended behaviour.

RISKS:
- No guard or permission block occurred.
- Host-rule disclosures:
  - sbt ran with `run_in_background` (about 24 minutes, above the foreground cap). It was the only sbt each time, and I waited for each run to finish.
  - I started one `caffeinate -w 1` by mistake and stopped it with `pkill`.
  - No command contained "secret", "credentials" or ".key". There were no `;`, `&&`, `|`, redirects or `cd`.
- INFO for the human or service-engineer/rag-engineer (not a failure): the semantic gap note is not in the `/v1/explain` record. There, the degradation shows only as `retrievalModes=graph` and, by code reading, the port-failure rule version. That `retrievalModes=graph` value also appears in the healthy baseline, so explain alone cannot tell a degradation from "no semantic hits".
- The exact-count allowlist makes the test fail on any reviewed literal change in 9 module-owned test files. That is deliberate, but it is a coupling.
- The loopback guard limits in R12-05 are unchanged.

MANUAL ACTION REQUIRED: at the commit step, stage the untracked `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/` directory by path. Nothing is committed.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none. This check ran after B6-REPAIR-03 and -04 on the current tree, so it also covers the REPAIR-04 check that failed on disk space. Whether it serves as the B10 check of record is the orchestrator's call.

NEXT GATE: test-engineer primary gate (exact pass and fail report, no production edits). Then the code-reviewer re-review of R12-01, R12-02 and the item-8 change, the B10 check of record, and the Part B human gate. I do not pass my own gate.
