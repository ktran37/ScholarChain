STATUS: DONE

OWNER: rag-engineer

WORK ORDER: P13B-B5-REPAIR-03 (review P13B-R10-01 (b)). Add a new current models page, `prompts/models/models-v4.md`, whose entity-resolution (ER) bullet states the derived per-call bound of `services-er-call-timeout/1`. Keep v3 and v2 as pinned history, repoint every pin and pointer to the current page, and change no other fact.

**Result:** v4 is the current page. v3 and v2 are unchanged and each has its own history test. `rag/test` passes 399/399, and the one `sbt -batch check` exited 0 at 1:57:30 PM on Nov 18, 2026.

**What v4 changes** (the diff from v3 is 6 lines added and 4 removed; checked with `git diff --no-index --stat`):
- **Title:** `# models-v4`.
- **Owner line:** names this version (P13B-B5-REPAIR-03, R10-01 (b), the human's ER timeout decision of 2026-11-18) and lists v1, v2 and v3 as history.
- **New change-log line, "Changes from `models-v3`".** The old line was relabelled "Changes from `models-v2` to `models-v3`".
- **The ER bullet of "Time bounds at the deployed values" is replaced.** It now says, attributed to service-engineer's `ErCallTimeout` and its B6-REPAIR-02 report, by code reading only:
  - the rule `services-er-call-timeout/1`, with the formula `(1 + maxRetries) × (requestTimeoutMs + 10000) + Σ max(20000, backoff) + 5000`;
  - 435000 ms at the deployed settings (120000 ms, `maxRetries` 2), worked as 3 × 130000 + 2 × 20000 + 5000;
  - one counted call sends up to 3 HTTP requests of up to 120 s each;
  - no new call starts once the job is interrupted, or when less than one call's timeout (435 s) is left; such a pair is `LLM_UNAVAILABLE`;
  - `--max-seconds` must be at least 495, or the job exits 2 (the default 3600 passes);
  - worst case per 100 counted calls: 300 HTTP requests and 614,400 output tokens (2048 each), with input tokens on top;
  - a call abandoned at the derived bound may still be billed, and lines written after the run's log closes are dropped.
- **Removed:** the stale v3 text ("applies no job deadline", "9 × 120 s" per structured call on the ER path). The services-path sentence "a structured call's 9 × 120 s ... can never be reached on this path" is a services fact, so it stays.

**Pins:**
- `models-v4.md` sha256 is `a2e16c296313a137eeac1bdf84589003da8cafcb35444670fa13e45ac8fdcd44`, in `currentPins`, where v3's pin was.
- `models-v3.md` stays `53d55f065fb927e2f49f8fdaa0ce7533aa935bcfff9168cb9c7e145fb46c5d48`, in the new test "P13B-B5-REPAIR-03: models-v3 is kept unchanged as history".
- `models-v2.md` stays `b3f8e67f0b23de562e3e2d82dfabac72789d588440d6d3803552959ffc40d941`.

**Fail-before:** with v4 still a byte copy of v3 and the spec already pointing at v4, `sbt -batch "rag/testOnly org.scholarchain.rag.PromptFilesSpec"` exited 1 with `Failed: Total 19, Failed 2, Passed 17`. The two failures were the v4 sha pin (obtained 53d55f06…, the v3 hash) and the header (`# models-v3` where `# models-v4` was expected).

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/prompts/models/models-v4.md

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala:
  - the current pin is now v4;
  - new v3 history test;
  - `ModelsPage` and the header check point at v4;
  - 14 new page-text assertions for the ER bullet;
  - 2 absence assertions for the stale v3 ER text;
  - arithmetic checks: 100 × 3 = 300; 100 × 3 × min(`AdjudicationRequests.DefaultMaxOutputTokens`, 16000) = 614400; 3 × (120000 + 10000) + the `RetryPolicy(2)` waits + 5000 = 435000; ceil((435000 + 60000) / 1000) = 495.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/rag/src/main/scala/org/scholarchain/rag/clients/ModelCallLog.scala: scaladoc pointer changed to `models-v4.md` (with v2 and v3 named as earlier pages); comment only.

COMMANDS RUN:
- Reads (`grep`, `shasum -a 256`, `git diff --no-index --stat`, `git diff`, `git status --short`, `tail`, `pgrep`): all exit 0.
- `cp models-v3.md models-v4.md`: exit 0.
- `sbt -batch "rag/testOnly org.scholarchain.rag.PromptFilesSpec"`: exit 1 (the intended fail-before above).
- `sbt -batch rag/scalafmt rag/Test/scalafmt rag/test`: exit 1. One spec string expected "(2048 each)" while the page reads "(2048 each, ...". I fixed the spec string, not the page.
- `sbt -batch rag/scalafmt rag/Test/scalafmt "rag/testOnly org.scholarchain.rag.PromptFilesSpec"`: exit 0, 19/19.
- `sbt -batch rag/test`: exit 0.
- `sbt -batch check` (background task bsapsbbnm): exit 0.
- `caffeinate -w <sbt pid>`, used several times to wait on that check: all exit 0.

TEST RESULTS:
- `sbt -batch rag/test`: `[info] Passed: Total 399, Failed 0, Errors 0, Passed 399`, `[success] Total time: 17 s, completed Nov 18, 2026, 1:33:15 PM`. It was 398 before; the new test is the v3 history test.
- `sbt -batch check`: exit code 0, `[success] Total time: 1444 s (0:24:04.0), completed Nov 18, 2026, 1:57:30 PM`.
  - Module totals, all `Failed 0`: 69, 299, 977, 101, 814 (813 passed, 1 skipped), 399 (rag), 323, 213 (services), 1284.
  - The meta-build passed 127/127 (`[success] ... 1:57:31 PM`), and the log shows `httpClientFence: passed`.
  - The gate printed `[info] Recorded passing gate: .../.claude/.last-test-run`. I did not touch the marker.
  - The check started at about 1:33:20 PM, after my last source edit (1:32:49 PM).
  - Full log (temporary location): /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bsapsbbnm.output. The summary lines are at lines 3005-3028.

VALIDATION RESULTS:
- The scalafmt check inside `sbt check` passed.
- The sha256 values of v2 and v3 are unchanged, and v4 matches its pin.
- The existing `credentialLike` assertion passes on v4.
- I checked the page's values against `modules/services/src/main/scala/org/scholarchain/services/er/ErCallTimeout.scala` by reading it: rule string, overhead 10000, margin 5000, reserve 60000, retry waits from `RetryPolicy`. rag cannot import services, so the rag test recomputes 435000 and 495 from rag's own `RetryPolicy(2)` and the stated constants.
- All edits are inside `modules/rag/**` and `prompts/**`. No network, $0.

ASSUMPTIONS:
1. "v4 differs only in the ER bullet and the change-log line" allows the title and the owner line's "this version" and history list to change too, because those lines name the page's own version. No other fact was changed.
2. `ModelTurns.scala` still cites `prompts/models/models-v1.md` (lines 10 and 80) for the structured-output note. It was not a pointer to the current page in v3's repair either, so I left it.
3. The ER values (435000, 495, 300 / 614,400, and the behaviour when a call is not started or is abandoned) are service-engineer's, taken from their B6-REPAIR-02 report and their code. The page labels them as read, not run, and not run live.

RISKS:
- No guard, hook or permission block on any command.
- The Stop hook (`verify-tests-ran.sh`) fired several times while the check ran in the background, saying the marker was older than my changes. I waited for the run and did not start a second one. The gate then printed "Recorded passing gate".
- **Host-rule deviation:** `sbt -batch check` ran with `run_in_background`, because it takes about 24 minutes. It was the only sbt process, and I waited on it with `caffeinate -w`.
- Citations of older models pages outside my territory may now be stale. My REPAIR-02 report found `infra/terraform/README.md` and `infra/terraform/envs/course/main.tf` / `variables.tf` citing `models-v2.md`. They are not wrong, because v2 still exists and the facts they cite are unchanged, but they do not point at the current page.

MANUAL ACTION REQUIRED:
- The orchestrator archives the check log above under `docs/agent-runs/phase-13b/part-b/verification/` if it is needed as evidence. I did not write under `docs/agent-runs/`.

BLOCKED-ON OWNER: none for this order. Optional, for consistency: infra-engineer can repoint the `prompts/models/models-v2.md` citations in `infra/terraform/README.md`, `infra/terraform/envs/course/main.tf` and `variables.tf` to `prompts/models/models-v4.md`.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-review of P13B-R10-01 (b): compare `models-v4.md` against `ErCallTimeout` and the service-engineer report, and check the v4 pin and the v3 history pin. Then the B10 check of record and the Part B human gate. Retrieval and groundedness numbers are unchanged and were not re-run: this order changes no retrieval, prompt, synthesis or verification logic, only the documentation page and its pins.
