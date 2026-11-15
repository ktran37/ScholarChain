# P10-WO-04 documentation-engineer report (pass 7, docs review round 2 wording)

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P10-WO-04 pass 7 (wording only), authorized in chat ("fixing the wording first"). Fix docs review round 2 findings 1 and 2, note N1 and optional note N2 in `docs/rest-api.md` and `docs/storage.md`; replay section 20; link check.

## Per-item table (final line numbers)

| Item | Change | file:line |
|---|---|---|
| Finding 1 (pointer) | item 2 text kept verbatim; pointer extended: "(R5-2 to R5-4: detail 7. R4-3: section 6, the R3-4 residual under "A locally refused graph call". R4-4: section 19 item 29. R4-6: section 5, the R3-5 test.)" | `docs/rest-api.md:2029-2030` |
| Finding 1 (R4-6 limit) | one sentence at section 5 citing [rev4] R4-6: the scan matches only `Some(<digits>)` (regex `Some\(\s*\d+\s*\)`, line by line, `ReviewRound3Spec.scala` 438-450), so a retryable code answered with a plain `ApiError(code, msg)` and no hint would not be caught; round 4 found none in the files it read and did not re-read `Operations.scala`, `QueryCommand.scala`, `Views.scala` | `docs/rest-api.md:433-437` |
| Finding 2 | quotation verbatim: "The only condition: the human accepts section 7." | `docs/rest-api.md:2024` |
| Note N1 | Readers bullet: the read filter treats `expiresAt <= now` as absent (`liveAt` = `now.getEpochSecond < expiresAt`, [p10idem] line 44); `decide` reports a still-stored expired IdempotencyKey item as `ExpiredNotPurged` ([p10idem] line 271), and the services answer 409 `IDEMPOTENCY_KEY_EXPIRED` ([p10qs] `withKey`; `HttpTypes.scala` line 31, `ErrorCode(409, false)`) | `docs/storage.md:702-706` |
| Note N2 (optional) | header lists "pass 7 after docs review round 2"; "a docs re-review follows" replaced with the round-2 verdict ([drev2]); `[drev2]` definition | `docs/rest-api.md:3-7`, `:3067` |

Code read before writing: `ReviewRound3Spec.scala:438-450` (regex `"Some\\(\\s*\\d+\\s*\\)"`, line by line over `src/main/scala/**/*.scala`, skipping `HttpTypes.scala`); `IdempotencyKeys.scala:44`, `:67`, `:271`; `QueryService.scala:235-241` (`ExpiredNotPurged` → `ErrorCode.IDEMPOTENCY_KEY_EXPIRED`); `HttpTypes.scala:31`; R4-3 matches section 6 (`rest-api.md:525-529`), R4-4 section 19 item 29 (`:2290`).

## Outputs

Section 20 replay (documented comparison command, 2026-11-15 16:26:40 CST): `REPLAY-MATCH`, exit 0, 314 output lines, 314 comment lines.

Link check (bash, per line): rest-api.md defs=77, missing-def-targets=0, unused-defs=0, missing-inline-targets=0, undefined labels only code text (`Option[String]`, `Set[String]`); storage.md defs=84, 0 missing, 0 unused, undefined labels only code text (`Option[Embedder]`, `Option[DocumentRenderer]`, `[pointer]` in a code span crossing a line break); none on an edited line. The stricter per-line filter explains the different false-positive count from pass 6.

FILES CREATED: none. FILES MODIFIED: `docs/rest-api.md` (3,122 → 3,129 lines), `docs/storage.md` (1,945 → 1,949), Edit tool only.

COMMANDS RUN: read-only `grep`, `sed -n`, `awk`, `wc -l`, `date`, `git status --short`, `git diff -U0 -- storage.md | grep` (exit 1, no match), one combined grep exit 2 (a non-existent glob path; read only); section 20 replay exit 0; link check under zsh discarded (word-splitting), rerun under `bash -c` exit 0. No redirect or heredoc wrote any file.

TEST RESULTS: not run (wording only, no sbt).

ASSUMPTIONS: (1) the R4-6 pointer is navigation, not a new gate item; (2) the header may describe the round-2 verdict; the Sources bullet (`:20-21`) still lists only docs review round 1 (outside the work order, left unchanged); (3) "Round 4 found none in the files it read" restates [rev4] R4-6; no own scan run.

RISKS: no guard or permission block; test marker not read, listed or written; `git status --short` matches the session-start entries.

MANUAL ACTION REQUIRED: none from this pass. BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none (still no run of `Main`, container check, load test, live AWS).

NEXT GATE: orchestrator independent replay; optional code-reviewer check of the wording; the human gate.

## Orchestrator verification (2026-11-15)

- Read the edited lines: `rest-api.md:3-7` (header), `:431-438` (R4-6 sentence), `:2022-2031` (verbatim quotation and extended pointer), `:3067` (`[drev2]`); `storage.md:700-707` (N1 clause). Each matches the docs round 2 finding it fixes; the quotation equals line 5 of `reviews/round-05-p10-wo-05-code-reviewer.md` word for word.
- Independent replay of `docs/rest-api.md` section 20 (the block is unchanged in substance since the orchestrator's pass-6 write scan): `REPLAY-MATCH`.
- `git status --short` hash unchanged (`651d4e01…`) from before this pass; `shasum -a 256 -c target/p10-repair-04/final-sha256.txt` from `modules/services`: 74 OK.
- A further code-reviewer round was not run: the changes are four wording edits that the orchestrator checked line by line against the round-2 findings and the code. The human may still ask for one.
