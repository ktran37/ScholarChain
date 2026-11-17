# P11-WO-03 round 3 re-read (code-reviewer)

Saved by the orchestrator from the agent's final report, 2026-11-16. Scope A (code repair round 2: P11-REPAIR-17 to -21): **APPROVE, with conditions**. Scope B (docs round 2: P11-REPAIR-DOCS-5): **REQUEST_CHANGES** (one MINOR, P11-D2-01, expected by the work order). No CRITICAL or MAJOR finding. No file edited; no sbt run. The reviewer ran in parallel with the orchestrator's P11-WO-06 full `sbt check` and saw G3 as pending; P11-WO-06 then ended `SBT_CHECK_EXIT=0` (`../verification/p11-wo-06/`).

The P11-REPAIR-21 decision-in-force rule is correct by code reading: no legitimate terminal state is lost against the Phase 10 finding-2 contract; no job is left non-terminal while the process runs; an idempotent replay equals the first answer. Changed and now deterministic: an answer computed before the deadline whose job write is unrecorded at the deadline always ends TIMED_OUT (human to confirm).

## New findings, most severe first

**P11-R3-01 MINOR (storage-engineer): the late-load scan treats loads recorded only in RECONCILED attempt steps as unrecorded.**
- Where: `RunLoader.scala:828-832` (scaladoc of `known`: "noted ones and every attempt step's"); `:851`, `:858` (`scan` calls `known(all)` with `all = open` only, UNKNOWN or NOT_ACCEPTED steps); callers `lateCheck` (`:1110-1116`) and `lateSweep` (`:1596`); `noted` holds only the Neptune steps' load IDs from the start of the pass plus the current pass's IDs (`:1683-1691`, `:1704`).
- Failure input: folder F has attempt #1 NOT_ACCEPTED and attempt #2 RECONCILED with load L; the final sweep of that pass sets no `checkedThrough` on #1 (listing failed or lease lost); the Neptune step stops holding L (set superseded, or L FAILED and replaced by a RESUME load). Next pass: L is inside #1's window and not in `known`, so #1 is also recorded RECONCILED "accepted late" with L.
- Impact (provenance, rule 3): one load claimed by two attempt steps, reported and polled again; when F is resubmitted (RESUME after a FAILED load of record), a COMPLETED older late load of F could be adopted instead of the submit. Repair-20 RISKS 2 ("no longer any step's load ID") understates it.
- Fix: compute `known` from every attempt step (`watch.attempts()`), not only the open ones. Verified by code reading; no test covers it.

**P11-R3-02 NIT (storage-engineer):** `supersededUnknown` scaladoc at `RunLoader.scala:1314-1316` says a superseded set's found load "is not polled"; `lateSweep` (`:1617-1624`) polls every RECONCILED load that is not a set's load of record. Already disclosed (docs-5 RISKS 1, repair-20 RISKS 5).

**P11-R3-03 NIT (service-engineer, comments only):** `QueryService.scala:426-428` says "the recorded outcome is TIMED_OUT (repair 21: no later decision competes with it)", but `:553-555` says a write already sent can still land first, and the `KeyUsedUpSuffix` doc at `:905-908` still says "almost always TIMED_OUT". The class doc at `:170-172` says "the first decision before the deadline" stands; under the rule at `:538-541` (test R21-3) TIMED_OUT replaces an unlanded decision made before the deadline.

**P11-R3-04 NIT (test-engineer, optional):** `P11LateAcceptanceSpec` (R19-b1) still classifies the residual window by `/7` semantics (`:132-137`) and only prints residual counts (`:187-192`). Under `/8` only window (a) remains, so `residualLoadsInNoReport` should equal `inFlightAtEnd`; the spec could assert that (`p11-repair-20/gate.log:225-228`).

**P11-R3-05 NIT (evidence; orchestrator gate assembly):** both 20-run load runs of repair 21 ran before the final scalafmt rewrite (`QueryService.scala` and `P11Repair21Spec.scala` mtime 11:17:36; `fixed-load-summary.txt` finished 11:16:26 local). Only the single gate run (`gate.plain.log`, 11:18:38) covers the final bytes. The failed first gate attempt (scalafmt) is in `target/`, not `verification/`.

**P11-D2-01 MINOR (documentation-engineer): `docs/rest-api.md` does not describe P11-REPAIR-21 and states the old behaviour as current.**
- Section 8 "What the service writes" (`rest-api.md:902-934`): TIMED_OUT row (`:912`), NOT_READY row (`:913`), "Reconcile" bullet (`:930-934`): one decision in force per job, only that one reconciled; at the deadline TIMED_OUT replaces any unlanded decision, including a computed answer whose write was refused; the worker's late result is dropped; shutdown records its decision before interrupting workers (`WorkflowRunner.drain` `beforeInterrupt`); a job whose TIMED_OUT is in force is written TIMED_OUT at shutdown, not FAILED NOT_READY; remaining exception: a write already sent can still land first.
- Section 13 table: Shutdown row (`:1306`), Reconcile row (`:1305`); Model calls row (`:1304`) citation "[qs] lines 644 to 646 and 718" is now `QueryService.scala:729-731` and `:803`.
- Sections 6 and 7: "almost always TIMED_OUT" wording (HEAD lines 550, 683, 693, now shifted); round-5 residual "reconciled outcome may be SUCCEEDED" (HEAD 2098-2099) is now TIMED_OUT.
- Section 16: services 140 -> 145; add `P11Repair21Spec` (5 tests).
- Residuals / section 19: the R4-1 failure in P11-WO-05b, diagnosed as a production race, with the before and after load summaries.
- Header (`:55-59`): "code repair round 2 (P11-REPAIR-17 to -20)" should include -21.
- Section 20: re-point the replay block once the tree is final.

**P11-D2-02 NIT (documentation-engineer):** `storage.md:666-673` quotes the repair-20 guarantee "every listing taken after an unknown-outcome submit is checked (the reconciliation listing, ...)". The reconciliation listing (`resolve` -> `SubmitReconcile.reconcile`, `RunLoader.scala:1043-1076`; `NeptuneSubmit.scala:126-201`) is checked only against the attempt's own folder, not `scan`ned against other folders' attempts. The code scaladoc at `RunLoader.scala:959-963` is accurate. Note the difference, as `:707-710` does for line 1315. No practical effect below 100 loads between listings.

**P11-D2-03 NIT (documentation-engineer):** the `storage.md:703-704` mislabel risk should follow P11-R3-01 once fixed or decided.

**P11-D2-04 NIT (routing):** the docs-5 report asks the orchestrator to add the final full-run citation to `docs/**`; `docs/**` is documentation-engineer's, so route it there.

## P11-REPAIR-21: decision-in-force rule (code reading)

- Watchdog vs worker: `claim` (`QueryService.scala:561-564`): an overriding decision replaces a non-overriding one; the first overriding decision stays; a non-overriding one uses `putIfAbsent`. A replaced decision's reconcile loop stops (`:611`). The worker's settle after the deadline writes the TIMED_OUT decision (`:584-585`) and never reconciles it in its own right (`:598`). A write that reached the conditional put first is ordered by `JobStore.move`: re-read, then `decide` sees the job terminal and returns `None` (`JobStore.scala:121-149`).
- Non-terminal job: the only decide functions that can return `None` on a non-terminal record are `cancelOwn` or the creation-after-stop move when the job is not owned, and SUCCEEDED when the state is not RUNNING; those decisions are released (`:588-594`). TIMED_OUT always applies to a non-terminal record and keeps its loop until terminal or TTL expiry (`:620-622`).
- Shutdown: the `decideShutdown` claims (`:688-693`) have no loop; one write per job, no reconcile, as in Phase 10. Residual, process ending only: an entry claimed for a job that leaves `active` concurrently is not removed.
- Replay: R21-1 to R21-4 assert the replay equals the first answer (`P11Repair21Spec.scala:133-137`, `:176-179`).
- Evidence behind the orchestrator's summary report: before the fix 5/5 failed (`before-fix-r21-v3.plain.log:74-75`; FAILED DOWNSTREAM_TIMEOUT after TIMED_OUT attempts, `:11`, `:18`); pre-fix under load R4-1 11 pass / 9 fail of 20 (`prefix-r4-load-summary.txt:23`); fixed under load 20/20 (`fixed-load-summary.txt:22`); gate services 145/0, adversarial 16/0, GATE_EXIT=0 (`gate.plain.log:61`, `:86`, `:88`); `git diff | wc -c` of the two files 24446, equal to `diff.patch`. Not evidenced: the failed first gate attempt (in `target/`) and the scratch-file disclosure.

## Closure: P11-R2-01 to -06

| ID | State | Evidence (file:line) | Tests |
|---|---|---|---|
| R2-01 MINOR | CLOSED, with residuals | `NeptuneSubmit.scala:241-304` (scan), `:139-153` (check); `RunLoader.scala:1093-1149` (lateCheck), `:1322-1354`, `:1569-1627` (lateSweep), `:1632-1672` (pollLate), `:1709`; `LoadModel.scala:54` `storage-loader/8` | NeptuneLateAcceptanceSpec 6, NeptuneLateSweepSpec 7, LateScanSpec 7; R19-b1. Residual windows (a)-(c) for the human; new R3-01, R3-02 |
| R2-02 NIT | CLOSED (enforced) | `LanguageModel.scala:235-307`, `:343`, `:446`; `QueryPlanner.scala:108`; `AnswerSynthesis.scala:95` | P11Repair18Spec; R19-c1 |
| R2-03 NIT | CLOSED | `CollaborationWorkflow.scala:818-837`; `GraphTemplates.scala:199-205` | P11Repair18Spec R2-03 |
| R2-04 NIT | CLOSED | `P11SemanticDetailSpec.scala:131-192` | `p11-repair-20/gate.log:238` |
| R2-05 NIT | CLOSED | `GraphTemplates.scala:274-295` | P11Repair18Spec |
| R2-06 NIT | OPEN, human decision | unchanged | — |

## Closure: P11-D1-01 to -10

| ID | State | Evidence |
|---|---|---|
| D1-01 | CLOSED | `rest-api.md:1830-1837` |
| D1-02 | CLOSED | `rest-api.md:1342-1350` |
| D1-03 | CLOSED | `storage.md:582-589`; 13.1 row 15c |
| D1-04 | CLOSED | `entity-resolution.md` "Services" bullet |
| D1-05 | CLOSED | `runtime-agents.md` [wf] 947-948, 984-988 match the code |
| D1-06 | CLOSED for repairs 17-20 | repair 21 and the final run fall under D2-01 |
| D1-07 | CLOSED | matches `EvidenceFacts.scala:60-75` |
| D1-08 | CLOSED | [lm] 235-245 and 275 match |
| D1-09 | OPEN, disclosed | rest-api section 20: 323 vs 314 lines; runtime-agents section 20: 963 vs 782 |
| D1-10 | OPEN (orchestrator gate assembly) | noted at `rest-api.md:1836-1837` |

Docs line references re-checked against the code: every `storage.md` 5.3.1 "Late acceptance" reference; the `/8` figures; `runtime-agents.md` 0A.1 and 0A.5 references; `embeddings.md` says `storage-loader/8`.

## Ownership

storage-engineer `modules/storage/**` only; rag-engineer `modules/rag/**`; test-engineer `tests/**` only; service-engineer `modules/services/**`; documentation-engineer `docs/*.md` by Edit. Disclosed Bash edits (Known gap 1A), all inside the owner's territory: repair 20 `python3 -I` scratchpad scripts; repair 21 one python swap of `QueryService.scala` (restored; size matches `diff.patch`) and scratch files outside the repository. No edit outside an owner's territory.

## Gate conditions

- G1 no CRITICAL or MAJOR open: MET.
- G2 behaviour changes tested: MET with conditions (R3-01 untested; window (a) untestable without a settings change; nothing tests that the `decisions` map is empty after jobs end).
- G3 full `sbt check`: PENDING at review time (P11-WO-06 then passed, see `run-status.md`).
- G4 no reviewer-written production code: MET.
- G5 repair records identify owners and rerun evidence: MET, with R3-05; the repair-21 record is an orchestrator summary and the evidence supports its diagnosis, fix, test and gate claims.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P11-WO-03 round 3: re-read code repairs P11-REPAIR-17 to -21 against P11-R2-01..05, and docs P11-REPAIR-DOCS-5 against P11-D1-01..10; ownership; gates G1, G2, G4, G5 and G3 (pending).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git diff, git diff --stat, git diff -U0 (with grep or wc) on modules/services, storage, rag, tests and docs (exit 0); git status --short (0); git show HEAD:...JobStore.scala | grep (0); git show HEAD:docs/rest-api.md | grep (0); ls/ls -lT on verification, agent-reports, reviews, module and test directories (0); 5 commands BLOCKED (see RISKS). Everything else read with Read.
TEST RESULTS: not run (sbt outside the allowlist). Relied on logs: p11-repair-21 gate services 145/0, adversarial 16/0; p11-repair-20 gate storageApi 47/0, storage 207/0, adversarial 148/0; p11-repair-18 rag 319/0; p11-repair-19 355/0. Final full run P11-WO-06 pending at review time.
VALIDATION RESULTS: every finding checked against the cited lines; docs line references re-read against current code; services diff byte count equals diff.patch; validate-agent-files.sh --all NOT run (blocked; the orchestrator ran it: VALIDATION PASSED).
ASSUMPTIONS: 1. Local time UTC-6 for file-time comparisons. 2. Scalafmt changed formatting only in the 11:17:36 rewrite (not verifiable). 3. The Phase 10 finding-2 contract ("at the deadline the stored record decides, whatever the worker did") is the reference for repair 21. 4. Neptune lists loads most recent first (unverified; Phase 12).
RISKS: hook blocks, verbatim, none retried: (1) "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff --stat -- modules/services"; (2) "compound, substituting, redirecting, or escaping command for code-reviewer" (grep pattern containing "==> X"); (3) "command not on the code-reviewer read-only allowlist: grep -n -e "def move" ... JobStore.scala"; (4) the compound-command block for a grep pattern with a backslash; (5) "command not on the code-reviewer read-only allowlist: /Users/ktran/Downloads/cs441/ScholarChain/.claude/hooks/validate-agent-files.sh --all" (absolute path not matched). Residual storage windows (a)-(c): under the fake's timing model, 18 of 26 grid cases and 13 R19-b1 loads end COMPLETED with an in-flight duplicate in no load report.
MANUAL ACTION REQUIRED: the human accepts or rejects storage window (a) and decides P11-REPAIR-20 ASSUMPTIONS 2; confirms the repair-21 behaviour (a TIMED_OUT or NOT_READY decision is final even when the worker's answer was computed before the deadline but not yet recorded); decides R2-06. The orchestrator runs validate-agent-files.sh --all and adds D1-10 and R3-05 to the gate assembly.
BLOCKED-ON OWNER: storage-engineer P11-R3-01, P11-R3-02; service-engineer P11-R3-03; test-engineer P11-R3-04 (optional); documentation-engineer P11-D2-01 to -04, final full-run citation, D1-09 re-pointing; spark-engineer R2-06 after the human decides.
BLOCKED-ON EVIDENCE: the final full sbt check (P11-WO-06); the validate-agent-files.sh --all output.
NEXT GATE: orchestrator full sbt check (G3); documentation-engineer pass for P11-D2-01; short docs re-review of the changed lines; human Phase 11 gate.
```
