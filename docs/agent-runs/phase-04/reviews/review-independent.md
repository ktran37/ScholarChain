# code-reviewer independent final review (quality pass), and what was done with it

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only; no sbt, no hash recomputation (it compared sizes and mtimes); several `grep`/`git -C` calls were blocked by its allowlist and not worked around. It reviewed the tree of `verification/final7-orchestrator-sbt-check.txt` (hadoop 218, adversarial 205, core 605, build 83).

## Verdicts (as returned)
(A) Code quality: **APPROVE WITH CONDITIONS** (one small condition, A1, plus advice).
(B) Phase 4 gate: **APPROVE WITH CONDITIONS** (B1 to B3).

## Findings and their disposition

| Id | Finding (reviewer) | Class | Disposition |
|---|---|---|---|
| A1 | `SourceNormalizeJob.scala` ~190 `line.trim.isEmpty` silently drops a JSON-lines record made only of control characters (README job 2: malformed records to reject outputs; prompt: nothing silently dropped) | ACCEPTANCE CONDITION, hadoop-engineer | FIXED (P4-WO-23): record-level blank skip uses `DoiResult.isAsciiBlank`; control-only lines become counted `JSON_MALFORMED` rejects; new test in `RepairPassSpec`; blank lines still skipped. Verified by `final8`. |
| B1 | Signed `human-gate.md` (7701 bytes) describes the earlier tree (cites final3, lists H1 and the BAD_ENCODING item as open) and does not mention this pass's process deviations | ACCEPTANCE CONDITION, human action | OPEN, human only. Exact proposed edits and the re-sign choice are in `drafts/PROPOSED-corrections-human-gate.md`. The orchestrator did not and will not edit the signed file. |
| B2 | The adversarial common-name case has a known STRICT-mode failure (spaceless CJK); the human should record it as an accepted Phase 5 recall limit | ACCEPTANCE CONDITION, human acknowledgement only | Already stated in the signed `human-gate.md` sections 5 and 6; satisfied if the human re-signs, and visible in the handoff. |
| B3 | `INDEX.md` gave three contradictory acceptance states | NON-BLOCKING, orchestrator | FIXED: INDEX rewritten with one current-state block; superseded paragraphs moved to a history section. |
| adv | `DoiSpec` held literal invisible characters | NON-BLOCKING advice | DONE (P4-WO-24): file is pure ASCII, characters built from code points (a finding: the earlier `\u` escapes were also stored as literals by the tooling). 15 tests before and after. |
| adv | Script hardening: bound only checked between polls and AWS CLI calls have no timeout; approval record only needs to be git-tracked (a modified working-tree copy would pass); `None` output message misleading; `SC_EMR_LOG_URI`/bucket not shape-validated; `fetch-dtd.sh` no checksum; `TERMINATED_WITH_ERRORS` accepted when the step COMPLETED; label acceptance and jar presence unverified | NON-BLOCKING (reviewer agrees with classes 3/4; no Phase 4 defect in the scripts, which are unexecuted) | NOT CHANGED; tracked for the infrastructure workflow before any `--execute` (summary section 0k). |
| adv | Loose `>= 3` assertion in `DefectsSpec` ORCID test (pre-existing) | NON-BLOCKING | Not changed. |

## Reviewer agreement with the classification
- A bounded EMR smoke run is NOT required by the Phase 4 gate (README line ~1169 requires the script, not a run; `prompt.md` "local only; no EMR ... script not executed"): AGREE. Cluster behaviour must stay disclosed as unverified.
- Leaving the spaceless-name KEY POLICY to Phase 5 is consistent with Phase 4 (counting added): AGREE, with the caveat in B2.
- No class 2 or 3 item was found to be a hidden Phase 4 defect. A1 was a new class 1 item; the new deviations need a human decision (not just class 4).

## Process notes from the reviewer
- Four files share the mtime 01:14:25 (`Doi.scala`, `DoiSpec`, `BlockingLogicSpec`, `TeamLogicSpec`), which fits the orchestrator's `sbt scalafmtAll` rather than the claimed per-agent edits; attribution of individual hadoop test edits is not provable from the repo. Not a new violation, but the deviation record is not exact.
- All edited paths are inside the owners' trees; no edit outside an owner's path was found.
