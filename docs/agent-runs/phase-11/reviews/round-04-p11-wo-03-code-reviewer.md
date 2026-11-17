# P11-WO-03 round 4, final re-read (code-reviewer)

Saved by the orchestrator from the agent's final report, 2026-11-16 (condensed; every finding, closure and gate judgment kept). **Verdict: APPROVE.** No CRITICAL or MAJOR finding. R3-01 to R3-04 and D2-01 to D2-04 CLOSED; R3-05 and D1-10 open for the gate assembly. No file edited; no sbt.

## New findings, most severe first

**P11-R4-01 MINOR (storage-engineer; proposed as a human gate item, not a Phase 11 fix). P11-REPAIR-22 RISKS 2, confirmed.**
- Where: `RunLoader.scala:834-837` (`known` = `noted` plus every attempt step's load IDs); `:1009-1016` (a directly accepted ID goes only to the Neptune step (`recordSubmitted`) and the in-pass `submitted` set); `:1239-1246` (a direct accept creates no attempt step); `:795-796` (`noted` = Neptune steps' IDs at pass start plus the pass's IDs).
- Failure input (owner's probe; read, not re-run): nodes attempt #1 NOT_ACCEPTED; attempt 2 returns `load-0001` directly; `load-0001` FAILED; RESUME gives `load-0002`; final listing of pass 1 unavailable. Pass 2: `neptune-submit#nodes#001` recorded RECONCILED with `load-0001` ("accepted late: found in the final load listing of the pass: load-0001; polled: Neptune FAILED"), `verification/p11-repair-22/probe-direct-accept.plain.log:10`.
- Impact (provenance, rule 3): `load-0001` attributed to the wrong attempt and polled once more; attempt #1 closed early, so a real late registration of #1 goes unwatched (an unreported duplicate load of the same folder, the same class of loss as window (a)).
- "No wrong adoption is possible": true in effect, stated too strongly. Adoption only in `lateCheck`, only for the folder about to be submitted, only for a non-FAILED load (`:1140-1147`); in the RESUME case the load is FAILED (terminal), never adopted. Folders are tagged by set hash (`NeptuneLoad.scala` at HEAD, 296-326), so a superseded folder is resubmitted only if the set hash returns to an earlier set (needs a table to disappear; not under current inputs); even then the adopted load is of exactly the same files, so only the attribution is wrong.
- Severity MINOR: needs a NOT_ACCEPTED attempt, a failed or short final listing, then a FAILED load or a superseded set; no lost reply needed, so more likely than R3-01's case.
- Fix options: the owner's schema change (new optional `SubmitAttemptRecord` field); or (unverified, for the owner) the stored per-pass load reports (`register`, `S3Layout.loadReport`, HEAD `RunLoader.scala:1322-1334`) already carry `neptuneLoadIds` and might feed `known` without a schema change, at the cost of extra reads (whether every pass writes its report not checked).
- Verified by code reading and the probe log; no kept test (the probe was removed).

**P11-R4-02 NIT (reviewer correction):** round 3 wrongly said R21-1 to R21-4 assert the replay; DOCS-6 is right: only R21-1 to R21-3 assert the same-key replay (`P11Repair21Spec.scala:136-139`, `:179-181`); R21-4 (`:204-213`) and R21-5 are async and check only the stored job. `rest-api.md:1025-1028` is correct.

**P11-D3-01 NIT (documentation-engineer, optional):** `storage.md:44` cites "[model] line 54" for the `/8` rule; the `/8` note is now `LoadModel.scala:44-52`; line 54 is inside the `/9` note (constant at `:60`).

**P11-D3-02 NIT (documentation-engineer, optional):** `runtime-agents.md:5505-5509` says P11-REPAIR-24 "is open" and "is editing" `P11LateAcceptanceSpec.scala` (finished; the main reason, Phase 9 replay, still holds); `storage.md:24-25` says this re-review is "pending" (stale once saved).

## Repair checks

- P11-REPAIR-22: `LateWatch.scan` takes `all` (`RunLoader.scala:846-867`), passes `known(all) ++ alsoKnown`; `lateCheck` reads `all` (`:1108-1110`) and passes it (`:1126-1131`); `lateSweep` passes it (`:1600-1621`); LateKnownLoadSpec fails before (2 of 2, `load-0001` claimed twice), passes after, preconditions asserted (`:101-109`); `storage-loader/9` (`LoadModel.scala:60`); `NeptuneSubmit.scala:224-227` comment matches.
- P11-REPAIR-23: every +/- line in `comments.diff` is scaladoc or `//` except `QueryService.scala:342` (trailing comment only). Comments match the code: `claim` (`:573-576`) keeps the first overriding decision; `settle` (`:589-615`) reconciles only when `inForce eq mine`; reconcile loop gives up at the TTL (`:632-635`); shutdown claims before the interrupt and after the drain (`:700-718`; `WorkflowRunner.scala:133-143`). Diff baseline is the agent's own snapshot, not HEAD; any code change is still covered by the run of record.
- P11-REPAIR-24: assertion per case (`P11LateAcceptanceSpec.scala:245-248`) and in total (`:258`); not vacuous: the two sides are independent (`unreported` from the loader's load reports, `:167-170`, `:189`; `inFlightAtEnd` from the fault model, `:141`); measured values non-zero (13 = 13 across 10 cases); a broken guarantee adds unreported loads registered before the end (fails the equality and `:233-237`); a refused late registration makes them unequal the other way. "Would have failed under /7 (19 vs 13)" is the owner's evidence, not re-run.

## Closure

| ID | State | Evidence |
|---|---|---|
| R3-01 MINOR | CLOSED | `RunLoader.scala:830-867`, `:1108-1131`, `:1600-1621`; LateKnownLoadSpec; run of record storage 209/0 |
| R3-02 NIT | CLOSED | `RunLoader.scala:1331-1335` matches `:1643-1650` |
| R3-03 NIT | CLOSED | comments.diff; `QueryService.scala:167-176, 328-332, 432-444, 554-568, 586-587, 687-698, 723-729, 925-928` |
| R3-04 NIT | CLOSED | `P11LateAcceptanceSpec.scala:245-248, 258` |
| R3-05 NIT | OPEN (gate assembly) | evidence note only |
| D2-01 MINOR | CLOSED | `rest-api.md:55-75, 960-1033`; line references re-checked (QueryService, WorkflowRunner, P11Repair21Spec, [qs] 747-749 and 821) |
| D2-02 NIT | CLOSED | `storage.md:718-725` |
| D2-03 NIT | CLOSED | `storage.md:798-818` (Risk 1 fixed, Risk 2 open) |
| D2-04 NIT | CLOSED | DOCS-7: `rest-api.md:61-67, 2907-2913`, `storage.md:25-33, 51-54`; runtime-agents lines seen in the diff |
| D1-09 | CLOSED for rest-api; runtime-agents residual for the gate | `rest-api.md:2873-2913` (agent-run REPLAY-MATCH 359 = 359 after the run; not replayed by the reviewer); `runtime-agents.md:5501-5511` 963 vs 782, deliberately not re-pointed, disclosed |
| D1-10 | OPEN (gate assembly) | unchanged |

## Ownership

storage-engineer only `modules/storage/**`; service-engineer only `modules/services/**` (plus scratchpad scripts and a snapshot outside the repository, Known gap 1A, disclosed); test-engineer only `tests/**`; documentation-engineer `docs/*.md` by Edit. `git diff --stat HEAD` on `.claude`, `CLAUDE.md`, `docs/agents.md`, `.mcp.json`, `README.md` empty; HEAD still `134f8a3`. No edit outside an owner's territory.

## Gate conditions

- G1 no CRITICAL or MAJOR open: **MET**.
- G2 behaviour changes tested: **MET with conditions** (untested: R4-01; window (a), needs a settings change; the `decisions` map empty after jobs end).
- G3 full `sbt check`: **MET** from P11-WO-07: `SBT_CHECK_EXIT=0` at line 2538, `[success]` at 2523 and 2531, "Recorded passing gate" at 2537; ten totals (2514-2522, 2530) sum to 4,105, all Failed 0; the run started 14:57:55 local, after the last code change (`P11LateAcceptanceSpec.scala` 14:54:25; storage and services files 14:43 or earlier, `ls -lT`); code-diff hash equal at start and after. Not checked by the reviewer: recomputing the hash (not on its allowlist); "no test reads docs/**" (orchestrator statement).
- G4 no reviewer-written production code: **MET**.
- G5 repair records name owners and rerun evidence: **MET with conditions** (repair-21 report is an orchestrator summary; R3-05 open; the REPAIR-23 diff baseline is the agent's snapshot).

## Items for the human gate (reviewer's list)

1. P11-R4-01: accept as residual, or order the schema change (or the load-report alternative) in a new work order.
2. Storage windows (a)-(c): Phase 12 measurement of registration delay and listing order.
3. P11-REPAIR-20 ASSUMPTIONS 2: a FAILED late load does not block COMPLETED.
4. Confirm the repair-21 behaviour (an answer computed before the deadline whose write has not landed ends TIMED_OUT; a TIMED_OUT or NOT_READY decision is final).
5. P11-R2-06: researcher-profile /1 vs /2.
6. From run-status: Phase 5 U2; WK-D2 as a WORK cannot-link; service-engineer P11-REPAIR-03 assumptions 1 and 3.
7. R3-05 and D1-10 in the gate assembly.
8. runtime-agents.md section 20 does not replay (D1-09 residual).
9. The untested items under G2.
10. Orchestrator run of `validate-agent-files.sh --all` on the final tree.
11. Optional docs NITs D3-01, D3-02.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P11-WO-03 round 4: final re-read of P11-REPAIR-22/-23/-24 against P11-R3-01..04 (incl. REPAIR-22 RISKS 2), docs P11-REPAIR-DOCS-6/-7 against P11-D2-01..04, D1-09, D1-10; ownership; G1-G5 with G3 from P11-WO-07.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git status --short (0); git show HEAD:...NeptuneLoad.scala | grep -n -e folder -e setHash -e StagedSet (0); git show HEAD:...RunLoader.scala | grep (two calls, 0); git diff -U0 -- docs/rest-api.md | grep (0); git diff -U0 -- docs/runtime-agents.md docs/embeddings.md | grep (0); git diff --stat HEAD -- .claude CLAUDE.md docs/agents.md .mcp.json README.md (0, empty); git log --oneline -1 (0); ls -R phase-11 (0); ls -la run-status.md (0); ls -lT on 9 source files (0); .claude/hooks/validate-agent-files.sh --all (exit 127, "no such file or directory": cwd was verification/p11-wo-07); 6 commands BLOCKED (RISKS). Everything else read with Read.
TEST RESULTS: not run (sbt outside the allowlist). Relied on logs: P11-WO-07 SBT_CHECK_EXIT=0, 4,105 tests, 0 failed (sbt-check.plain.log:2514-2538); repair-22 probe log; repair-22/24 reports.
VALIDATION RESULTS: every closure checked against current lines; rest-api.md section 8 and storage.md 5.3.1 references re-read (one stale, D3-01); P11-WO-07 totals summed by hand (4,105); source mtimes predate the run start; validate-agent-files.sh --all NOT run (path unavailable from that cwd).
ASSUMPTIONS: 1. Local time UTC-6. 2. No code changed after 21:21:39Z (code-diff-sha256-after.txt); hash not recomputed. 3. No test reads docs/** (orchestrator statement). 4. The comments.diff snapshot equals the pre-edit state of the 4 services files. 5. Neptune lists loads most recent first (Phase 12).
RISKS: hook blocks, verbatim, none retried in another form: (1) "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short"; (2) "compound, substituting, redirecting, or escaping command for code-reviewer" (grep -n with a \| pattern on RunLoader.scala); (3) "command not on the code-reviewer read-only allowlist: grep -rn "folder" .../NeptuneLoad.scala"; (4) the compound-command block for git show ... | grep with a \| pattern; (5) "command not on the code-reviewer read-only allowlist: grep -n -i -e "accepted late" ... probe-direct-accept.plain.log"; (6) "command not on the code-reviewer read-only allowlist: wc -l ... .plain.log". Read or a single allowlisted command used instead. Residuals: R4-01; storage windows (a)-(c).
MANUAL ACTION REQUIRED: the human decides P11-R4-01, confirms the repair-21 behaviour, decides P11-REPAIR-20 ASSUMPTIONS 2 and P11-R2-06. The orchestrator runs validate-agent-files.sh --all from the repo root and adds R3-05, D1-10 and the runtime-agents section 20 residual to the gate assembly.
BLOCKED-ON OWNER: documentation-engineer optional NITs P11-D3-01, P11-D3-02; storage-engineer P11-R4-01 only if the human orders it.
BLOCKED-ON EVIDENCE: validate-agent-files.sh --all on the final tree; optional independent recomputation of the code-diff hash.
NEXT GATE: orchestrator gate proposal in docs/agent-runs/phase-11/drafts/; human Phase 11 gate.
```
