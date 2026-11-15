# P10-WO-04 documentation-engineer report (pass 6, docs review round 1 fixes)

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P10-WO-04 pass 6 (fix pass). Fix docs review round 1 findings 1-5 in `docs/rest-api.md`, `docs/storage.md`, `docs/runtime-agents.md`; replay `docs/rest-api.md` section 20 (REPLAY-MATCH); link check; paste outputs. Docs paths only, Edit tool only, no sbt, no code edits.

Summary: all five findings fixed; section 20 replay REPLAY-MATCH on today's tree (314 = 314); link check clean; the `runtime-agents.md` block was replayed (read-only) instead of inferring: AB now prints `37`.

## Per-finding table (final line numbers)

| Finding | Change | file:line |
|---|---|---|
| 1 HIGH | section 7 case 1: the offered `case _: ExecutionException => true` must not be applied, with round 5's reason quoted (stores TIMED_OUT "the workflow did not finish within its deadline" before the deadline, a false job error and false provenance; answers 504 instead of an internal error); round 5's fix if routed (FAILED `INTERNAL_ERROR` "the workflow failed unexpectedly", the move at `QueryService.scala:600-604`, plus `keyed`); wording-only alternative (`keyed` passed to `first`); recommendation (accept as residual, with round 5's reason) | `docs/rest-api.md:716-732` |
| 1 | section 18 detail item 6 rewritten as R5-1 (same three bullets), citing the round-5 run-status entry | `docs/rest-api.md:2069-2090` |
| 1 | section 19 item 30: must not be applied; round-5 fix if routed is service-engineer's; round 5 recommends accepting | `docs/rest-api.md:2299-2304` |
| 1 | `[rev5]` (and `[drev1]`) link definitions | `docs/rest-api.md:3054-3055` |
| 2 MEDIUM | section 18 gate list replaced by round 5 section 7 items 1-6, nothing added (each item with a pointer to the detail) | `docs/rest-api.md:2016-2039` |
| 2 | failed-read item (detail 5) marked "closed by round 5; no gate item" (round 5 section 1 R4-2 row, section 7 item 1) | `docs/rest-api.md:2060-2068` |
| 2 | new detail item 7 for R5-2 to R5-4 (record only, from round 5 findings 2-4); host-network paragraph also cites round 5 section 7 item 5 | `docs/rest-api.md:2091-2101` |
| 2 | header: pass 6; round 5 APPROVE WITH CONDITIONS, no HIGH or MEDIUM, R4-1, R4-2, R4-5, retention comment closed, R5-1 to R5-4 added; round 5 section 7 is the gate list | `docs/rest-api.md:3-16` |
| 2 | sources: "code review rounds 1 to 5", `[rev5]`, `[drev1]` | `docs/rest-api.md:20` |
| 2 | old :1464: round 5 agrees with both reasons (flag over clock check, dropping `!stopping`), per round 5 section 3 | `docs/rest-api.md:1480-1482` |
| 2 | old :2004-2005 removed with the round-4 list; section 1 decision row and section 18 "Scope of the new key wording" row say round 5 closes R4-1, R4-2 | `docs/rest-api.md:107`, `:2001` |
| 3 LOW | `decide` returns one of four decisions or `Left(StorageError.Invalid)`; `Invalid` not a decision; states what the code does on each path | `docs/rest-api.md:616-627` |
| 3 | same correction in the storage.md Readers bullet; `[p10qs]` link definition | `docs/storage.md:702-708`, `:1945` |
| 4 LOW | lines 21-23 list all four reworded places (header sentence; section 18 "Still to run before the human gate" paragraph; section 20 pass description, the check AH sentence; check AH header comment), the AH expected-line change (0 → 1) and the replay notes | `docs/runtime-agents.md:21-25` |
| 4 | replayed instead of inferred: AB row "`37` after P10-repair-04; P10-repair-04 added `ReviewRound4Spec.scala`"; dated paragraph: pass 5 did not replay; pass-6 replay about 16:07, same U, V, Y differences, V still `19`, AB `37`, every other check unchanged including AH | `docs/runtime-agents.md:4860`, `:4880-4889` |
| 5 LOW | "the table rule below" → "above" | `docs/storage.md:743` |

## How the code maps `Invalid` (read only)

- Key lookup: `QueryService.withKey` (`QueryService.scala:222-224`) maps any `Left` from `decide` to `ApiError(ErrorCode.INTERNAL_ERROR, "a stored idempotency record is malformed")`; `HttpTypes.scala:46` `INTERNAL_ERROR` = `ErrorCode(500, false)`: 500, not retryable.
- Re-read after an ambiguous key write (`decideCreation`, `QueryService.scala:428-440`): `Right(Left(Invalid))` falls into `case _ => Created.Failed(e, cancelOwnJob = true, keyMayBeUsed = true)`, cancelling the request's own job and returning the write error with the "may be used up" suffix, not 500. Both docs state this, marked code reading.
- `IdempotencyDecision` at `IdempotencyKeys.scala:50-73`; `decide` at `:245-274` (docs previously said 245-273).

## Outputs

rest-api.md section 20 replay (documented comparison command under bash; last run after the final edit):

```
REPLAY-MATCH
exit=0
output lines: 314  comment lines: 314
```

Runs at 16:08:11, 16:09:29, 16:09:48 local, 2026-11-15, all REPLAY-MATCH.

Link check (bash; definitions and inline targets resolved from `docs/`; labels outside fenced and inline code):

```
rest-api.md defs=76 missing=0 undefined=0
storage.md prose-only: undefined-labels=1 missing-inline-targets=0
runtime-agents.md prose-only: undefined-labels=1 missing-inline-targets=0
```

No unused definitions (storage.md 84, runtime-agents.md 223). The two remaining labels are false positives outside this diff (`storage.md:314` `[pointer]` in an inline code span crossing a line break; `runtime-agents.md:3247` the quote "labels [are] recomputed"). Unfiltered, the only flagged inline link is the code text `ArrayBlockingQueue[Runnable](1024)` at `rest-api.md:2628`.

runtime-agents.md section 20 replay (read-only) at 16:07 and after the edits: exit 1 as documented, same hunks both times: `502,504c502,504` (U, V: `bffc9b8`, `1`, `19`), `623c623` (Y: `orchestrator-spot-check`), `695,714c695` onward (AB: `37` plus the services file list); AH matched.

FILES CREATED: none. FILES MODIFIED: `docs/rest-api.md` (3,070 → 3,122 lines), `docs/storage.md` (1,940 → 1,945), `docs/runtime-agents.md` (5,104 → 5,116).

COMMANDS RUN (read-only; every doc change with the Edit tool): `ls`, `wc -l`, `grep`, `sed -n`, `awk`, `git diff -U0 docs/runtime-agents.md`, `date`; code reads of `QueryService.scala`, `JobStore.scala`, `HttpTypes.scala`, `IdempotencyKeys.scala`; a write-scan of the `runtime-agents.md` block (only reads, `2>/dev/null`, `shasum -c` in subshells); runtime-agents.md replay exit 1 twice as documented; rest-api.md replay exit 0 REPLAY-MATCH three times; link-check scripts exit 0.

TEST RESULTS: not run (no sbt; docs only).

VALIDATION RESULTS: replay REPLAY-MATCH 314 = 314; link check clean apart from named false positives; every round-5 quotation checked against round 5 sections 1, 3, 5, 7 and Findings; `[rr04]` section names checked in the repair-04 report.

ASSUMPTIONS: (1) the pointers after each gate-list item are navigation, not new items; detail item 7 restates round 5 findings 2-4; (2) detail item 5 kept and marked closed for history and numbering; (3) inner double quotes changed to single quotes in nested quotes, words unchanged; (4) `> /dev/null` in one re-run writes no file.

RISKS: no guard or permission block; test marker not read, listed or written; checks K and part of B depend on `modules/services/target/`.

MANUAL ACTION REQUIRED: the human decides round 5 section 7 at the gate, including R5-1 (accept as residual, recommended, or route round 5's FAILED `INTERNAL_ERROR` plus `keyed` fix, not the offered one-line change).

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none; still no run of `Main`, container check, load test, or live AWS.

NEXT GATE: docs re-review by `code-reviewer` (round 2) with the orchestrator's independent replay, then the human gate.

## Orchestrator verification (2026-11-15)

- Before running the replay, the orchestrator read the block (`docs/rest-api.md` lines 2438-3036) and scanned it for writes: every redirect is an input redirect, process substitution or `2>/dev/null`; no `rm`, `mv`, `cp`, `tee`, `sed -i`, `touch`, network or `git` write; no `.claude/` path; Python uses `open(...).read()` only and loads the repair-02, 03 and 04 `mutate.py` with `runpy.run_path(..., run_name="docs_replay")`, whose top level holds only imports, constants and function definitions with `main` behind `if __name__ == "__main__"`.
- Independent replay with the documented comparison command, 2026-11-15: `REPLAY-MATCH`, exit 0; the block printed 314 lines and has 314 `# ` lines.
- `git status --short` hash identical before and after the replay; `shasum -a 256 -c target/p10-repair-04/final-sha256.txt` from `modules/services`: 0 non-OK lines after the replay.
