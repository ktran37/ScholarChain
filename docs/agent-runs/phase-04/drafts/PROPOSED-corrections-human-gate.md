# PROPOSED corrections to the signed `human-gate.md` (for the human's personal review)

Prepared by the orchestrator, 2026-11-06. NOT applied. The orchestrator did not edit and will not edit `human-gate.md` (sha256 at preparation time `49a3df420c835190980796ac3676e27377cdec8cbe90c3468b735fea18d79a84`, 7701 bytes). Every change is yours to make or reject.

## A decision you need to make first

Your signature was given on the tree that `sbt check` final3/final4 covered. After you signed, further Phase 4 fixes were made at your request (DOI normalization H1, name-key visibility counters, `BAD_ENCODING` counter, test hygiene) and `sbt check` final7 passed (hadoop 218, adversarial 205, core 605, build 83). Choose one:
- **(a) Keep the signature as it is.** The gate then describes the earlier state; sections 2 and 5 become out of date (H1 listed as open, older test counts). The evidence files carry the truth.
- **(b) Edit sections 2, 3, 4 and 5 as below and re-sign with a new date.** Recommended if you want the signed gate to match the tree that will be committed. Your acceptance wording ("covers exactly the scope and exceptions in sections 2 to 5") then covers the corrected text.

## Proposed edits (all to the signed file)

| # | Location | Current text | Proposed text | Reason |
|---|---|---|---|---|
| 1 | Section 2, intro | `(section 0f is the latest state)` | `(its newest numbered section is the latest state)` | Section 0f is no longer the newest. |
| 2 | Section 2, `sbt check` row | `adversarial 205, hadoop 216, core 600, build 83 (final3)` and evidence `verification/final3-orchestrator-sbt-check.txt` | `hadoop 218, adversarial 205, core 605, build 83 (final7)` and evidence `verification/final7-orchestrator-sbt-check.txt` | Current authoritative gate run. |
| 3 | Section 2, first row | evidence `final3-orchestrator-sbt-check.txt` | `final7-orchestrator-sbt-check.txt` | Same. |
| 4 | Section 2, `code-reviewer` row | lists five review files | append `, review-fresh.md` and the new final review file named in summary section 0j | The reviews added since. |
| 5 | Section 3, heading | `(HUMAN decision relayed in the session on 2026-11-06; effective only when I sign this file)` | `(HUMAN decision of 2026-11-06, given by my signature below)` | The signature now exists. |
| 6 | Section 3, new item 5 (ONLY if you accept them) | (none) | `5. The process deviations of the 2026-11-06 quality pass, recorded in orchestrator-summary section 0j: two agents made Bash python in-place edits against their work-order instruction (domain-engineer: Doi.scala, DoiSpec.scala; hadoop-engineer: Counters.scala, BlockingLogic.scala, SourceNormalizeJob.scala), one narrow Bash line-range deletion (4 lines) in RepairPassSpec.scala authorised by the orchestrator, and repeated orchestrator sbt scalafmtAll runs. All in the owners' own paths; none authorises any future deviation.` | These are NOT covered by the deviations you accepted earlier; accept or reject each. |
| 7 | Section 4, first bullet | `... (0 bytes, created 2026-11-06 00:36, not by an agent); ...` | `... (0 bytes, created 2026-11-06 00:36, not by the orchestrator; origin unknown); ...` | The orchestrator can vouch only for itself. |
| 8 | Section 5, **H1** bullet | `FIX before Phase 5 uses DOI-based work IDs; regenerate Phase 4 output afterwards. Owner: domain-engineer.` | `RESOLVED in Phase 4 (2026-11-06): Doi.canonical strips only edge ASCII space/tab/LF/CR, rejects other edge control/format characters and any Unicode separator; the Crossref normalizer no longer pre-trims. No effect on the committed samples (DOI_INVALID still 4).` | H1 was fixed. |
| 9 | Section 5, **H2** bullet | `Phase 5 recall issue; the STRICT adversarial test stays a visible known failure.` | `Visibility fixed in Phase 4 (counters MENTIONS_WITHOUT_NAME_KEY and MENTIONS_WITHOUT_ANY_KEY, counting only, 0 on the samples). The key policy for spaceless names remains a Phase 5 recall issue (entity-resolution-engineer); the STRICT adversarial test stays a visible known failure.` | Split between what Phase 4 fixed and what is deferred. |
| 10 | Section 5, "Low items open" bullet | `README wording "never the raw values" vs scaladoc "should"; AuthorPositionSpec does not assert the violation path; TeamLogicSpec uses .toOption.get; invalid UTF-8 JSON lines counted under XML_MALFORMED; one team's pair rows ...` | remove the first four items (all fixed); keep `one team's pair rows are held in memory (bounded by the 1,000 ceiling); the DBLP reader fails the task on a UTF-16/32 file` | Fixed items. |
| 11 | Section 6, optional addition | (none) | `- Per work-orders/prompt.md, Phase 4 is "local only; no EMR ..."; a bounded EMR smoke run is not a Phase 4 gate item. It is required before any claim about cluster behaviour.` | States why the unverified cluster behaviour does not block this gate. |
| 12 | Signature line | `Signature: KNT` | `Signature: KNT, <date>` (if you choose option (b) re-sign with the new date) | Dated signature. |

## Not proposed

Sections 1 (decision), the rest of section 6 (NOT verified / NOT accepted / NOT authorised), the exceptions 1 to 4 in section 3, and section 7. They remain accurate.
