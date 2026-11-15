# Phase 10 documentation review, round 2

Saved by the orchestrator from the `code-reviewer` hand-back (2026-11-15). Content as reported; layout condensed. Scope: `docs/rest-api.md` (untracked) and the uncommitted diffs of `docs/storage.md` and `docs/runtime-agents.md`, after docs pass 6.

**Verdict: APPROVE WITH CONDITIONS.** Round-1 findings 1-5 closed; no HIGH or MEDIUM. The section 18 gate list matches round 5 section 7 items 1-6, nothing added or missing; the R5-1 text matches round 5 sections 5, 7 and finding 1; the new `Invalid` statements match the code. Only condition: the human accepts the two LOW findings or routes them to documentation-engineer as wording-only fixes (then rerun the section 20 replay). Neither blocks the gate.

## 1. Round-1 status

| # | Status | Evidence |
|---|---|---|
| 1 HIGH | closed | `docs/rest-api.md:721-731` (offered `case _: ExecutionException => true` must not be applied; round 5's reason; round 5's fix FAILED `INTERNAL_ERROR` "the workflow failed unexpectedly" at [qs] 600-604 plus `keyed`; wording-only alternative; recommendation); `:2069-2090` detail 6; `:2299-2304` item 30; `:3059` `[rev5]` (target exists); `QueryService.scala:600-604` holds that FAILED move |
| 2 MEDIUM | closed | `:2016-2039` list = round 5 section 7 items 1-6; `:2060-2068` failed-read item "closed by round 5; no gate item"; header `:3-16` round 5 verdict; sources `:20` "rounds 1 to 5"; `:1480-1482` matches round 5 section 3; `:107`, `:2001` updated; old "round-5 re-review checks/judges" sentences gone from the sections read |
| 3 LOW | closed | `rest-api.md:616-627`, `storage.md:702-708` |
| 4 LOW | closed | `runtime-agents.md:21-25` lists the four reworded places, AH 0 → 1, replay notes, matching `git diff` exactly; AB row "`37` after P10-repair-04" names `ReviewRound4Spec.scala`; pass-6 paragraph dated; 37 confirmed independently |
| 5 LOW | closed | `storage.md:743` "the table rule above" |

## 2. Findings

1. **LOW: the item 2 pointer in the gate list skips three of its six findings.** `docs/rest-api.md:2024`: round 5 item 2 restated verbatim ("R5-2, R5-3, R5-4 and round-4 R4-3, R4-4, R4-6 (record only)"); its pointer "(Detail 7.)" covers only R5-2 to R5-4 (`:2091-2097`). R4-4 is in section 19 item 29 (`:2284-2288`); R4-3's substance in section 6 (`:520-524`) without the label; no description of R4-6 found (the R3-5 source scan is heuristic, catching only `Some(<digits>)`; section 5 `:430-432` describes it without the limit). Fix: keep the text, extend only the pointer (R4-3: section 6; R4-4: section 19 item 29); one sentence on the R4-6 limit in detail 7 or at `:430-432`, citing [rev4] R4-6. Owner documentation-engineer.
2. **LOW (wording): one quotation not verbatim.** `docs/rest-api.md:2019` quotes "the only condition: the human accepts section 7"; round 5 line 5 reads "The only condition: the human accepts section 7." Fix: capital T, or start the quotation after the first word. Owner documentation-engineer.

Every other quotation compared is verbatim (inner double quotes turned single inside nested quotes, words unchanged): round 5 section 5 passages, "Accept", "Adequate", the section 7 heading and "replaces round 4 section 5"; `run-status.md:96` ("not the agent's offered one-line change, which would store a false TIMED_OUT"); [rr04] "not made, not asked" (`:43`) and the case-1 heading; Phase 9 condition 4 ("update it in the next docs pass (wording only)").

## 3. Notes (no change required)

- N1 (older text): `docs/storage.md:702` "A reader treats an item with `expiresAt <= now` as absent"; for IdempotencyKey `decide` returns `ExpiredNotPurged` (409), not `Absent` (`IdempotencyKeys.scala:271`); the code's comment says "read filter: treated as absent". A clarifying clause would help.
- N2: header `rest-api.md:5-6` "a docs re-review follows" could name this review (optional; the doc makes no gate claim).
- N3 (pass-6 report only): `[rev5]`/`[drev1]` are at `:3059-3060`, not `:3054-3055`; the doc is correct.

## 4. Verified

- Gate list `rest-api.md:2022-2039` vs round 5 lines 61-66: items 1-6 word for word (only added backticks on `INTERNAL_ERROR`); pointers are navigation.
- R5-1 text `:712-731`, `:2069-2090`, `:2299-2304` vs round 5 section 5, section 7 item 1, finding 1: case 1 409 with same-key suffix; TIMED_OUT stored by the watchdog; why the offered change must not be applied; FAILED `INTERNAL_ERROR` plus `keyed`; wording-only alternative; accept-or-route; service-engineer owner if routed.
- `Invalid`: `IdempotencyDecision` (`IdempotencyKeys.scala:50-73`) four cases; `decide` (`:245-274`) `Left(StorageError.Invalid)` for a bad scope (`scopedKey` `:136-139`), bad digest (`:255-259`), malformed stored item (`fromItem` `:201-233`), foreign scope (`:264-266`); `QueryService.withKey` (`:221-224`) maps any `Left` to `ApiError(INTERNAL_ERROR, "a stored idempotency record is malformed")`, no suffix (`keyed`, `pending` only inside `start`; `submit` `:167-190` adds none); `HttpTypes.scala:46` `ErrorCode(500, false)`; `decideCreation` (`:426-441`): `Right(Left(Invalid))` falls to `case _ => Created.Failed(e, cancelOwnJob = true, keyMayBeUsed = true)` (`:440`), `start` cancels the own job and returns `keyMayBeUsed(e)` (`:334-336`), not 500 — the doc's claim at `rest-api.md:627`, `storage.md:706-707` holds.
- Case 1 code points `:369`, `:388-394`, `:288-289`, `:598` match.
- `runtime-agents.md`: every `git diff` hunk is one of the places listed at `:21-25`; no unlisted hunk; `git diff --stat` +64/-6; AB: `ls -R modules/services/src | grep -c "[.]scala"` → `37`.
- Links exist: `[rev5]`, `[drev1]`, the runtime-agents link to docs round 1, storage.md `[p10qs]`, `[p10comp]`, `[p10memkv]`, `[p10vr04]`, `rest-api.md`, `phase-09/human-gate.md`.
- Secrets: none in the storage and runtime-agents diffs or the rest-api.md sections read.
- Scope: `git status --short` matches the session-start snapshot; nothing outside scope changed.

## 5. Not verified

Neither replay run (the reviewer relies on the orchestrator's independent `rest-api.md` replay); `rest-api.md` not read in full (untracked, grep not allowed; read lines 1-130, 380-790, 1395-1490, 1985-2448, 3040-3122); sha256 values and other line numbers not re-checked.

## 6. Overall Phase 10 docs verdict

**APPROVE WITH CONDITIONS.** The three documents describe the repair-04 code accurately and hand the human round 5 section 7 exactly as round 5 wrote it; R5-1 is presented as round 5 recommends.

## Reviewer notes

- Commands: `git diff -- docs/storage.md`, `ls` on six link targets, `git diff -- docs/runtime-agents.md`, `ls -R .../modules/services/src | grep -c "[.]scala"` (`37`), `git status --short`, `git diff --stat -- docs/storage.md docs/runtime-agents.md` (exit 0).
- Guard blocks (verbatim): (a) "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." (a grep as first command, the reviewer's error, not retried, file read with Read; the same text for an `ls -R ... | grep -c "[.]scala$"`, rerun as a plain allowlisted pipe without the `$` anchor, a looser pattern, not an encoding of the blocked form). (b) "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff -- docs/storage.md Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." (then plain `git diff -- docs/storage.md`).
