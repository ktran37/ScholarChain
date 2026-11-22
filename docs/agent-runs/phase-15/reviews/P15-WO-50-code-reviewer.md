# P15-WO-50 code-reviewer: Neptune bulk-load parallelism LOW (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. The change is small and correct. The RESUME analysis holds against the code. No stray `/13` or MEDIUM pin remains. The tests fail before the change and pass after it on the same test text. The `sbt check` evidence is complete.

## Condition

- **C1 (evidence): hash the 12 changed storage files and compare them with the log headers.** **Closed by the orchestrator** (`shasum -a 256`):
  - The 10 test files each match their sha256 in `wo50-fail-before.log` and in `wo50-pass-after.log`.
  - `LoadModel.scala` `4c1ed1a3…` and `NeptuneLoad.scala` `5a8f06f2…` match the `wo50-pass-after.log` and `sbt-check-wo50.log` headers. They are absent from the fail-before header by design, because that run used the main sources at HEAD.

## Findings

1. **LOW: an unrecorded cause is stated as fact** (`NeptuneLoad.scala:433` "every RESUME pass at MEDIUM failed the same way"; `NeptuneParallelismSpec.scala:13`).
   - Only the /13 diagnostic pass recorded a cause: one OUT_OF_MEMORY_ERROR log, with `totalRecords 61752` and `insertErrors 2`. The earlier passes are known to have FAILED, but not why.
   - Failure scenario: if an insert error or an earlier failure was not OOM, the comment points the next diagnosis the wrong way.
   - Fix (storage-engineer): "earlier passes FAILED; cause not recorded before /13".
2. **LOW: test 1 fails before at a weaker point than its doc says** (`NeptuneParallelismSpec.scala:100` against the doc at lines 20-22). At HEAD it stops at the settings default, not at a sent request. Request behaviour is still covered (line 110; RealSampleSpec:179; SerializationSpec:48). Fix: correct the doc.
3. **LOW: the docs still say MEDIUM** (`docs/storage.md:481`, `:1690`; the rule-version row `:488` was already stale at /10). BLOCKED-ON OWNER: documentation-engineer.
4. **INFO: RESUME claim confirmed by code reading.**
   - The set hash uses only layout, file and sha256 (`NeptuneLoad.setHash` 311-317).
   - `requestFromJson` has no main-code caller.
   - The step path is chosen from status, content hash and load ID (`RunLoader.scala:1741-1754`).
   - Reconcile and lateCheck match on `source` and `listedBefore`.
   - `RunLedger.record` refuses only a COMPLETED step with a new hash, which never applies to Neptune steps.
   - `submit` (1505) rebuilds the request at LOW for each RESUME path.
   - Adopted loads keep the MEDIUM request Neptune ran.
   - Failure steps are keyed by load ID and are create-only.
   - B's live state (nodes SUBMITTED with a MEDIUM RESUME) leads to: poll, FAILED, one RESUME at LOW. That is exactly test 2.
   - Not modelled: Neptune refusing a RESUME whose parameters differ (the public RESUME text keys only on source).
5. **INFO: no stray literals.** `storage-loader/13` remains only as history in doc comments. `BatchMainSpec:56` uses a regex. `NeptuneGraphSpec:29, 97` build an explicit MEDIUM request, which is correct. Nothing outside storage sets `parallelism`.
6. **INFO: doc citations.** The thread-rounding caveat is stated plainly (`NeptuneLoad.scala:440-444`, LoadModel header), and the inferences are labelled. The `@param parallelism` text leaves the caveat out (minor). The reviewer could not open the AWS pages.
7. **INFO: tests.** 17 of 78 fail before (5 new tests plus 12 literal updates); 78 of 78 pass after. The `resumeUnknown` NOT_ACCEPTED path to LOW has no test of its own, but it shares `submit`.
8. **INFO: `sbt check` evidence.** HEAD `7399653`, 22:40:15Z to 23:06:29Z, exit 0. All totals Failed 0; storage 399 → 404 (+5). Source mtimes come before each run start.
9. **INFO: log authorship.** The work order named the three log paths under `docs/agent-runs/`. storage-engineer wrote them there itself; the orchestrator did not copy them (unlike WO-49). Record this as the orchestrator's routing choice.

## Guard blocks (reported, not worked around)

The reviewer used Read or a plain allowlisted form after each block.

- "compound, substituting, redirecting, or escaping command for code-reviewer": four times. The commands were `grep` patterns containing `|`, `==> X` or `\b`, and `git show | grep -i -e ...`.
- "command not on the code-reviewer read-only allowlist": twice, for `tail -5` and `git grep`.

## Product risk

LOW alone may not reduce the number of loader threads on a 2-vCPU instance. The fix for B likely depends on P15-WO-51 (a larger Neptune instance).
