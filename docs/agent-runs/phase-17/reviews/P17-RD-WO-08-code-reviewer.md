# P17-RD-WO-08 code-reviewer: Phase 17 redeploy results change

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.** No BLOCKER or HIGH. Finding 1 must be fixed; finding 2 needs the human's confirmation at the gate; findings 3 to 9 are LOW.

## Findings

1. **MEDIUM: wrong phase for the second scale-in.** `docs/experiments.md:510-511` said "Both scale-ins came in the low phase." The 2 to 1 scale-in started 11:59:26.098Z; the low phase ended 11:58:47.664Z (`verification/derived/p17-g-elasticity-r1/phases.csv:6`, `SOURCES.json` `phases`); `tasks.csv:81` labels it `collection`. Fix: the first in the low phase, the second about 39 s into the collection wait. Owner: documentation-engineer.
2. **MEDIUM (human gate): the cleanup ran outside its signed record.** R8 approves `--execute` "ONLY after I have said in chat that the demonstration is recorded, and before the window's latest end (2026-11-29T15:31Z)". It ran on 2026-11-30 from 06:25:49Z with no recording; the R1 and R2 window was also exceeded. Covered only by the chat decisions logged in `run-status.md`. Every artifact discloses it the same way (deploy report section 12 item 1, release record and manifest `windowNote`, runbook 8.1, experiments section 7). Condition: the human states in the Phase 17 gate record that "until i done the demo" and "tear down now" cover the cleanup run and the window overrun.
3. **LOW: test and sbt evidence only summarised.** The WO-05, -06 and -07 agent reports are not saved under `agent-reports/`; `sbt check` still running. Condition: save the three reports with the raw result lines and attach the `sbt check` output before the commit.
4. **LOW: the cost table invites double counting.** `docs/experiments.md:646-648`: the "G model calls $0.04309" row sits above "Window total", but the $0.15 one-off estimate already includes G's model calls. Mark the row "included in the row above". Owner: documentation-engineer.
5. **LOW: the demo video described as done without evidence** (README D19 and Known limitations "No live stack"; final report sections 6 and 23; `docs/experiments.md` item 14). Either the human confirms the video exists, or the wording becomes "is to be recorded" and D19 stays "not done". Owner: documentation-engineer, or the human.
6. **LOW (known): `releases/README.md` stale** (no `course-da9fe95.json`, no Phase 17 cleanup); `release-manifest.json` `lastDeployed` still points at Phase 15, explained by the `phase17Redeploy` label. Owner: deploy-engineer.
7. **LOW: the deploy report cites run-status by line number** (`RS:40` to `RS:91`); all correct today; inserting a line above line 96 before the commit would break them.
8. **LOW (process): Bash edits by documentation-engineer** (three heredoc Python edits of its own files, gap 1A); disclosed, inside its own paths.
9. **LOW (known): four files beyond the six named** (architecture, threat-model, service-limits, rest-api): within WO-06's "find the others" instruction; accepted.

## Checked and correct

- **Code:** nearest-rank percentiles (the `sc_summarize` rule); requests split by their own `phase` and `step` fields; rates from the phase end-event seconds or "not recorded"; per-minute buckets include empty minutes; scaling marks in UTC, Successful in-window activities only; every mutant's "old" string occurs exactly in the script.
- **Derived output:** r1 `checks.json` 63 comparisons, all agree; per-minute rows add up to the phase totals (API 2,687, graph 14,041); CPU average maxima 41.07 % (API) and 47.96 % (graph), docs say 41.1 % and 48.0 %; failed attempt 15,017 requests = 1 + 18 + 10 + 14,988, 5 at status 0; `REDACTION-INDEX.json` shows every redacted file value-equal to its raw file.
- **Deployment report and release record:** digests `da9fe95` af7b6985…0290 / af60830d…5325 and `188caf2` b700af87…5cc6 / d04d68b6…9855 match the files; plan hashes c4ec6335…2158, b2bfec58…4347, 6372d95a…c2c3c4 match their plan records; revisions services 17, 18, 19 and graph 2, 3, 4; describe-services 1/1, 1/1, 0/0; cleanup-summary line citations right.
- **Documentation:** graph service did not scale; the API's 404 on `/v1/graph/*` offline only; the Phase 15 10k and 50k graphs not reloaded, no EMR run in the window; cost an estimate, bill not read; Phase 15 and 16 results kept; anchors resolve; no matrix text changed.
- **Identifiers:** no account ID, AROA ID, e-mail address or `/Users/` path in the tracked diffs (the one 12-digit match is inside a query ID); untracked ARNs show `<ACCOUNT>`; the ELB log-delivery account 127311923021 is the allowed one. The inventories and long untracked files were not scanned in full by the reviewer (no grep on them).
- **Ownership:** every changed path belongs to its writer or is the orchestrator's evidence assembly; no constitutional file changed.

## Report contract (abridged)

- STATUS: DONE. OWNER: code-reviewer. FILES CREATED/MODIFIED: none.
- RISKS: five commands blocked by the guard and not rephrased (two `jq` calls and a `git ls-files` not on the reviewer allowlist; a `git show | grep -E` call blocked as "compound, substituting, redirecting, or escaping command"; a `git show | grep -n -E` call blocked as "piped command not allowed"); Read used instead.

## Re-read after round 1 (2026-11-30)

**Verdict: APPROVE.** Findings 1, 4, 5 and 6 fixed (each re-read against `phases.csv`, `tasks.csv`, the cost table, every video statement and `releases/README.md`); finding 3 fixed except the `sbt check` output (the three saved agent reports and this saved review match what was reviewed); finding 7 holds (`run-status.md` lines 40 to 96 unchanged); finding 2 stays with the human gate. New, LOW, orchestrator: N1, `run-status.md:82` still says "the demonstration is recorded from archived evidence", which contradicts the corrected docs (fix by an appended correction); N2, the WO-07 report says "Result: see `run-status.md`" but no round 1 entry exists yet (append one). One command blocked and not rephrased: a piped `git diff | grep -E` ("piped command not allowed for code-reviewer").
- MANUAL ACTION REQUIRED: the human confirms in the gate record findings 2 and 5.
- BLOCKED-ON OWNER: documentation-engineer (findings 1, 4, 5); deploy-engineer (finding 6).
- BLOCKED-ON EVIDENCE: `sbt check` output; the WO-05, -06, -07 agent reports.
- NEXT GATE: finding 1 fixed and re-read; `sbt check` output attached; then the human's Phase 17 gate.
