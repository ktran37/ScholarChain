# code-reviewer follow-up review of the FINAL tree

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only; no sbt; several greps blocked by its allowlist and not worked around. Tree = `verification/final8-orchestrator-sbt-check.txt` (hadoop 219, core 605, adversarial 205, build 83).

## Verdicts (as returned)
(A) Code quality of the final tree: **APPROVE.**
(B) Phase 4 gate: **APPROVE WITH CONDITIONS; the only open conditions are human actions.** The reviewer states that a plain APPROVE of the TREE is justified separately from the human's open decisions, and that it found NO remaining tree defect against the Phase 4 criteria.

## Confirmed by reading
- A1 fixed: `SourceNormalizeJob.scala` skips only ASCII-blank lines (`DoiResult.isAsciiBlank`); NUL/VT/FF-only lines reach the JSON path and are rejected; the `RepairPassSpec` P4-WO-23 test expectations (INPUT_RECORDS 5, REJECTED 3, all JSON_MALFORMED, 2 works) match.
- `DoiSpec`: 15 tests before and after; assertions consistent with `Doi.canonical`; characters built through `ch(cp)`.
- `INDEX.md`: one CURRENT STATE block, later sections marked history (B3 closed).
- Signed files unchanged by size (7701 and 3146 bytes); `ratification.md` and `commit.txt` 0 bytes; no source, build or script file newer than the final8 log; scripts unchanged since the earlier full read (no Phase 4 defect; hardening advice only).

## Open conditions (all human; none can be closed by an agent)
| Id | Unmet criterion and evidence | Owner | Action | Class |
|---|---|---|---|---|
| B1 | The acceptance record should describe the tree being accepted: `human-gate.md` (7701 bytes, signed 00:40) predates the DOI fix, the counters and A1 and does not mention this pass's process deviations; corrections are drafted, not applied | human | Accept the drafts and re-sign, or explicitly keep the old record and accept the delta | ACCEPTANCE CONDITION |
| B2 | The spaceless-CJK recall limit (H2, Phase 5) needs explicit human acknowledgement; the signed gate sections 5 and 6 already state it (the reviewer did not re-verify that text this pass; the orchestrator did) | human | None if the signed text is confirmed to cover it | ACCEPTANCE CONDITION, satisfied by the signed text |
| dev | Process deviations of the quality pass (summary 0j) | human | Accept or reject | human decision |

## Non-blocking advice
- The `.trim` audit file was stale: REGENERATED as `verification/final-evidence-2.txt` (also confirms `DoiSpec.scala` is pure ASCII and shows the final8 log tail).
- `RepairPassSpec.scala` still carries literal invisible or non-ASCII characters (around lines 319-323, 504, 629, 659, 680, 703, 712-715); the same fragility `DoiSpec` was rewritten to remove. Tests pass; tracked for a later hadoop-engineer pass.
- Not verifiable by the reviewer: `sbt check` exit status and counts (the orchestrator's log), the previous `DoiSpec` text, EMR 7.12.0 behaviour.
