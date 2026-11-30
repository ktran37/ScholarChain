# P17-RD-WO-16 code-reviewer: three final-report gaps

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.** Condition: finding 1. Findings 2 to 5 optional. Every new statement matches its cited evidence; nothing presents a local result as an AWS result; the four new link targets exist.

## Findings

1. **LOW, condition:** section 7 (line 170), "and none took place in the Phase 17 redeploy" has no citation; true per `redeploy-plan.md` line 48 ("EMR | none") and the Phase 17 deploy report line 110. Cite `[rplan17]` / `[dep17]` or drop it. Owner: documentation-engineer.
2. **NIT:** section 3 table, ORCID row: the added local-subset sentence sits in the "What the AWS runs used" column.
3. **NIT:** section 23 ORCID bullet repeats "(section 3)".
4. **NIT:** section 13 model row cites "(sections 8, 11 and 12)"; section 11 only names the embedder. The lead-in omits section 12, which already gives a reason for the model.
5. **NIT:** section 3 names only the cache for deletion by 2026-12-31; the approval record also covers the local run outputs with real ORCID data.

## Checked

- Change 1 (large teams): rule, stream, 10,000 ceiling, counter, unchanged `pair-candidates`/export/Spark (`git show 0571b51`); record, key, provenance and bounds (`modules/hadoop/README.md`); `sbt check` 4,986 tests, 0 failed, 1 skipped; local job runner (P04-LATE-01 report); no EMR run planned (gate); A and B predate it, B 38 oversized teams (`docs/data-lineage.md` section 9).
- Change 2 (ORCID subset): matches README lines 20, 269, 271 and D05, the manifest `integrated_run`, the P17-LATE-04c report and the approval record; the summary row keeps "No".
- Change 3 (section 13 table): five rows word for word from `docs/architecture.md` section 5.

## Report contract (abridged)

- STATUS: DONE. OWNER: code-reviewer. FILES CREATED/MODIFIED: none.
- RISKS: seven commands blocked by the reviewer allowlist, rerun as allowlisted commands or Read; not worked around.
- NEXT GATE: finding 1 fixed, then the human accepts and commits.

## Round 1 (2026-11-30)

documentation-engineer fixed findings 1 to 5: the Phase 17 EMR clause cites `[rplan17]` and `[dep17]`; the local-subset sentence left the ORCID table cell; one "(section 3)" dropped; section 13 lead-in names section 12 and the model row cites sections 8 and 12; the deletion covers the cache and the local run outputs. Link check "refs used 106 defs 106 local targets checked 106 / bad 0". Read by the orchestrator; not re-reviewed by code-reviewer.
