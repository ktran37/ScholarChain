STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P13B-B10-DOCS-04. Update the `models-v4.md` sha256 in the replay block of `docs/entity-resolution.md` section 14.7, check every other doc that cites the v4 sha, and check that doc text citing `models-v4.md` for the ER admission rule matches the page. Prose only. No sbt, $0, no network.

**Summary:** the stale v4 sha is fixed in section 14.7 and the whole block was replayed. All lines match. No other owned doc cites the v4 sha. The ER admission text in my docs matches the page. I found one stale claim outside this order's scope (Discrepancies, item 1) and did not edit it.

**Step 1, re-hash:**
```
$ shasum -a 256 prompts/models/models-v4.md
e0399dcd7acc60e282550955611407fa3b0d918734a38e23c38a4e74bd22ab54  .../prompts/models/models-v4.md
```
This equals the value in the work order, the B5-REPAIR-04 report ("Result"), and the pin at `PromptFilesSpec.scala:382` inside `currentPins` (declared at line 365).

**Edits, all in `/Users/ktran/Downloads/cs441/ScholarChain/docs/entity-resolution.md`, section 14:**
- **Sources paragraph (after the DOCS-03 sentence):** added a DOCS-04 update sentence citing `agent-reports/p13b-b5-repair-04-rag-engineer-report.md` (B5-REPAIR-04).
- **Section 14.5, "Current models page" bullet:**
  - Added that rag-engineer edited v4 in place, before its first commit, under B5-REPAIR-04.
  - Listed the five facts the ER bullet now states:
    - 435 s + 60 s = 495 s admission rule;
    - no call starts in practice at exactly `--max-seconds 495`;
    - `--max-minutes 11` gives 540 s, so 45 s for reading the input;
    - the versions `services-er-job/3` and `services-er-adjudicator/4`;
    - the single-prefix `promptVersion`.
  - Stated that v3 and v2 are unchanged and that the sha changed. Cited B5-REPAIR-04 "Changes to `models-v4.md`".
- **Section 14.7, replay intro:** recorded that the v4 sha line was replayed again under DOCS-04 (changed from `a2e16c29…cd44`) and that the `PromptFilesSpec` pin line is new.
- **Section 14.7, replay block:**
  - The sha comment is now `e0399dcd…ab54`.
  - Added one command and its output: `grep -n -F "\"prompts/models/models-v4.md\" ->" modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala` prints `# 382:    "prompts/models/models-v4.md" -> "e0399dcd…ab54",`.
- **Section 14.7, note after the block:**
  - "The last six commands were added under DOCS-02" was already wrong after DOCS-03 inserted three lines. It now reads: six added under DOCS-02 (names listed, per the DOCS-02 report line 26), three under DOCS-03, one under DOCS-04.
  - The pin sentence now cites `currentPins` through the new replay line and B5-REPAIR-04 "Result". It says the old pin `a2e16c29…cd44` (B5-REPAIR-03 "Pins") no longer holds.

**Step 2, other docs citing the v4 sha:**
- I grepped `docs/embeddings.md`, `docs/entity-resolution.md`, `docs/runtime-agents.md`, `docs/rest-api.md`, `docs/storage.md` and `README.md` for `a2e16c29`, `e0399dcd` and `currentPins`.
- Before the edit, only `docs/entity-resolution.md:1688` (the stale sha) and `:1694` (the `currentPins` citation) cited the v4 sha.
- Now `a2e16c29` appears only in my two notes that say the old value no longer holds (lines 1658 and 1708).
- Outside my territory, the stale sha is in `docs/agent-runs/phase-13b/drafts/part-b-gate-record-proposal.md:48`, which already shows `e0399dcd…ab54`. Older agent reports and `run-status.md` also mention it; they are historical evidence and I did not touch them.

**Step 3, ER admission text against the page (`models-v4.md`, "Time bounds at the deployed values", ER bullet):**
- `docs/entity-resolution.md` section 14.5 matches: 435 s per call, 495 s admission and floor, exit 2 below 495, no start at exactly 495, `--max-minutes 11` giving 540 s and about 45 s, `services-er-job/3`, `services-er-adjudicator/4`, the single `sha256:` prefix, and 300 requests and 614,400 output tokens per 100 calls.
- `docs/runtime-agents.md` lines 686-705 match on the same facts. It cites [models4] for the rule and the 435 s, and [p13b6r34] for the admission facts.
- `docs/embeddings.md:1691` ("v4 changes only the entity-resolution time-bound bullet") is still true: the page's "Changes from `models-v3`" says only that bullet was replaced, plus its owner and changes lines (B5-REPAIR-04: "still 6 insertions and 4 deletions against v3").
- `README.md:884` and the `docs/rest-api.md:3813` link definition cite the page path only, with no sha and no admission rule.

**Discrepancies between docs and evidence (not edited; outside this order's scope):**
1. `docs/entity-resolution.md` section 14.5, "Test evidence" (about lines 1624-1626), and `docs/runtime-agents.md:702-703` say "no passing `sbt check` exists yet for B6-REPAIR-04". That is now stale. The log `docs/agent-runs/phase-13b/part-b/verification/p13b-b5-repair-04-b6-repair-04-sbt-check.txt` shows:
   - line 3037: `Passed: Total 215, Failed 0` (services);
   - line 3039: `Passed: Total 399` (rag);
   - line 3042: `[success] Total time: 1444 s (0:24:04.0), completed Nov 18, 2026, 6:42:02 PM`.

   The orchestrator's note in the B5-REPAIR-04 report says another process started this check. A future work order could correct both docs from this log.
2. `docs/embeddings.md` section 19.4 stops at B5-REPAIR-03 (399 tests). B5-REPAIR-04 kept rag at 399 (`rag/test` "Passed: Total 399"), so no number is wrong, but the section does not mention REPAIR-04. Left as is.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/docs/entity-resolution.md

COMMANDS RUN:
- `shasum -a 256 prompts/models/models-v4.md` (absolute path): exit 0, `e0399dcd…ab54`.
- `grep -rn "models-v4" docs README.md --include=*.md`: exit 1, zsh "no matches found: --include=*.md". I re-ran it as `grep -rn "models-v4"` on the six named files: exit 0.
- `grep -rn -e a2e16c29 -e e0399dcd` over docs, README, prompts and rag src: exit 0.
- `grep -n -F "\"prompts/models/models-v4.md\" ->"` and `grep -n currentPins` on `PromptFilesSpec.scala`: exit 0.
- `grep -rn -i` for admission, reserve, 495 and "not started" in the other docs: exit 0.
- `grep` on `p13b-b5-repair-04-b6-repair-04-sbt-check.txt` and on the DOCS-02 report: exit 0.
- Full section 14.7 replay with absolute paths: 10 calls, every one exit 0, every printed line equal to the block.
  - I merged the two `shasum` lines and the v4 `shasum` into one call.
  - I merged the two `LanguageModelAdjudicator` greps and the two `EntityResolutionJob` greps into one call each with `-e`. The output lines are identical.
- `bash scripts/test/test-doc-citations.sh`: exit 0.
- `ls` on the four cited paths: exit 0.
- `git diff --stat -- docs/entity-resolution.md`: exit 0. The stat includes earlier uncommitted DOCS passes.
- Final `grep a2e16c29` over the six docs: exit 0, two intended historical mentions only.

TEST RESULTS: `bash scripts/test/test-doc-citations.sh` gives `PASS: 3 checks (infra/terraform/README.md deployment-role citations; read-only)` (the least-privilege table cites no line numbers; 12 action rows; 22 citations). sbt was not run, as the work order says (test-engineer's sbt is running). This is a prose-only change.

VALIDATION RESULTS:
- **Path check:** `p13b-b5-repair-04-rag-engineer-report.md`, `p13b-b5-repair-03-rag-engineer-report.md`, `prompts/models/models-v4.md` and `PromptFilesSpec.scala` all exist. `split-manifest-v7.json`, the firewall artifact and `p13b-er1-repair-01-sbt-check.txt` were read during the replay, so they exist too.
- **Replay:** section 14.7 matches line for line, including the new `PromptFilesSpec` line 382.
- **Claims that rest on a single report:** "v4 was edited in place before its first commit" and "v3 and v2 unchanged" rest on B5-REPAIR-04 alone. The new sha and pin are also replayed.

ASSUMPTIONS:
1. Older agent reports, `run-status.md` and the drafts are historical evidence under `docs/agent-runs/**`. They are not mine, and their old sha values are correct for their time.
2. Adding the `PromptFilesSpec` pin grep to the replay block is in scope, since it is the replayable source of the `currentPins` claim that I changed.
3. The stale "no passing `sbt check` for B6-REPAIR-04" text is outside this narrow order, so I report it instead of fixing it.

RISKS:
- Line numbers in the replay block (including `PromptFilesSpec.scala:382`) may move before the commit. The prose cites names, not lines.
- `models-v4.md` is still uncommitted. Any further in-place edit makes the 14.7 sha stale again.
- No hook or permission block happened.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none for this order. The B10 `sbt check` of record on the final tree is the orchestrator's.

NEXT GATE: link check, command replay and evidence review by code-reviewer (section 14.7 against `models-v4.md` and `PromptFilesSpec`), then the Part B human gate. I do not pass my own gate.
