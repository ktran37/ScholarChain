# Review of P15-WO-37 (code-reviewer; condensed by the orchestrator)

VERDICT: APPROVE WITH CONDITIONS. No defect blocks the runs.

- F1 MEDIUM (cost claim too strong; condition C1): the gate cannot overshoot in any interleaving (reserve and settle under the lock), but settled cost comes from audit token counters, which are not billed tokens (`prompts/models/models-v4.md` "Cost ledger"); a timed-out synthesis can be billed while the audit shows almost nothing, so real spend could exceed costBoundUsd. Reword "can never pass" to "the counter-estimated model spend"; recommended: settle at the worst case on any failed or timed-out attempt and add up the model_call `estimatedCostUsd` after the run. Derivation $0.005637 per query correct; cite models-v4 (price table unchanged).
- F2 MEDIUM (concurrency deviation; C2): four levels (1, 3, 5, 10) with recorded reasons, but at 10 clients D cannot show saturation (429) or scale-in; the human accepts the deviation explicitly in the D record, or picks a higher level with a small cap; the limitations section states it.
- F3 MEDIUM (E's vector channel near unmeasurable; C3): 1,000 of 28,976 summaries loaded (3.45 %), about 0.14 expected title targets with a loaded vector; the human accepts it, or the owner adds deterministic questions whose target is in the loader's vector ledger (a loader output, not ER gold).
- F4 LOW: scale-event count edge cases (baseline read failure reports 0; the window starting 5 min before the baseline could count an earlier run's events); same behaviour in C and F's collector.
- F5 LOW: `modes.py` vector_subset lacks a same-Spark-run cross-check and a vectorsPut comparison; TypeError if loadedShare is "not recorded".
- F6 LOW: stale version strings (`query_load.py:3`, `modes.py:4`) and models-v3 citations.
- F7 LOW: no raw test log (skip count unknown); exact run commands not in the report; manifest sha256 not recomputed by the reviewer.
- F8 INFO: `modes.py` /4 also changes how the never-run original E would run (covered by `test_e2e.py:292-294`).
- F9 INFO: the baseline sample in `query_load.py:199` is outside try/finally (stops before any POST if it raises).
- Passed: the C3/F3 fix matches C and F; gold-set firewall by code reading (A extract and six pinned samples only, checksums equal A4-r5-r2's inputChecksums); SAFE rule sound against `BlockingLogic.scala`; one-window year ranges; deterministic rebuild; manifests schema-valid by reading; ownership clean; no secrets, account numbers or e-mails in tracked files.
- Guard blocks (reported verbatim by the reviewer; it then used Read or allowlisted single-pattern greps): seven grep/jq/compound forms not on the code-reviewer allowlist.

## Re-review of P15-WO-37a (condensed by the orchestrator)

VERDICT: APPROVE WITH CONDITIONS. C1 cleared (settle rule correct and conservative; field names match `ReadServices.scala:262, 280-292, 333-338`; the gate cannot pass its counter budget; one timed-out HTTP request inside a VALID attempt stays an undercount of at most about $0.0094 per query, disclosed). Findings 4, 5 and 6 cleared (C and F results unaffected; E's preflight passes on the local r5-r1 files). Rule /5 confirmed unused (both manifests on rule /4, `033d0c40…`; a /5 set of 42 would need a new manifest).
- N1 MEDIUM (new condition C4): `sc_query.py:118-119` settles any query with `plannerFailure` at the worst case, although that field is also set when the planner call succeeded and only the plan was rejected (`QueryPlanner.scala:280`, `CollaborationWorkflow.scala:313-314`); E's $0.40 budget has no room for a worst-case settle, so it could stop before the unsupported questions. Fix the clause, state tolerated worst-case settles, and raise E's headroom or have the human accept truncation.
- N2 LOW: the call-log sum reads $0 when no record is found and is a lower bound when costs are missing; "billed" should be "list-price estimate".
- N3 LOW: the log read runs right after the last query (ingestion lag); D should start at least 5 minutes after E.
- Guard blocks reported verbatim by the reviewer (escaped and compound greps, jq and tail not on its allowlist); it used Read or `git show | grep` instead.

## Re-review of P15-WO-37b and P15-WO-37c (condensed by the orchestrator)

VERDICT: APPROVE WITH CONDITIONS. N1, N2 and N3 cleared (planner-record check against `QueryPlanner.scala:235-237, :280`; tolerance arithmetic checked: E-r2 holds 3 worst-case settles within 0.66, D holds 4; both gates still cannot pass their counter budgets; call-log sum "not recorded"/lower bound/"not a bill"; 60 s log settle). Rule /5 deterministic (listing sha256 checked before use; byte-identical rebuild ran, not skipped); firewall respected (S3 Vectors metadata, a loader output); `loaded-work-ids.json` holds DBLP keys and DOIs only; E-r2 differs from E-r1 only as stated.
- C5 LOW: the rule /5 query set's `firewall` text repeats rule /4's ("built only from the DBLP A prefix extract and A's enrichment samples"), false for /5, which also reads the vector listing; fix and rebuild, or the human accepts.
- F2 LOW: a 5-minute gap does not separate the E and D collection windows (E's ends at ended + 5 min, D's starts at start − 5 min); start D at least 10 minutes after E-r2 ends.
- F3 LOW: the orchestrator's run-status line says the v-questions come "from loaded-work-ids.json"; the builder reads the listing (the work-ID list is its derived, verified copy).
- F4 INFO: rule /5 does not require SAFE authors (harmless for title questions expected to abstain). F5 INFO: `loadedWorksInA` 237 equals `eligibleRecords` 237, not verified.
- Guard blocks reported verbatim by the reviewer (escaped grep alternations; `git grep` and `git ls-files` not on its allowlist); it used Read or `git show | grep` instead.
