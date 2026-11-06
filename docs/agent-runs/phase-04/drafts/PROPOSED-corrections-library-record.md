# PROPOSED corrections to the signed library record (for the human's personal review)

Prepared by the orchestrator, 2026-11-06. NOT applied. The orchestrator did not edit, and will not edit, `human-gate-library-hadoop-hadoop-mapreduce-client-common.md`; sha256 at preparation time `2b1eff5757bc86e940ff6725b860125aebd73b95754e1db6c4b61f23830ea7a9` (3146 bytes). Every change below is optional and is yours to make or reject. None changes the approved coordinate, version, module or scope. After any edit the file's hash changes: tell the reviewer the new hash so the check can be repeated.

Why these exist: the `code-reviewer` (reviews/review-final-gate.md) called these advisory weaknesses of the record as an approval document; none was blocking.

| # | Location (current text) | Proposed replacement | Reason |
|---|---|---|---|
| 1 | Line 3: `Prepared for: ktran70 (repository Git display name; confirm before signing)` | `Approved by: <your full name or ktran70, as you choose>` | The record has no explicit approver line; "confirm before signing" is leftover prompt text. |
| 2 | Line 4: `Prepared date: 2026-11-06 (America/Chicago)` | `Approval date: 2026-11-06 (America/Chicago)` (or the date you actually approved) | The date should be the approval date, next to the approver. |
| 3 | Line 5: `Status: ACCEPT` | `Status: ACCEPTED` (optional wording only) | Consistency with the gate vocabulary; skip if you prefer. |
| 4 | Heading line 28: `## Proposed decisions for personal confirmation` | `## Decisions` | The answers are "Yes"; "Proposed ... for confirmation" reads as unconfirmed. |
| 5 | After line 40 `Signature: KNT` | `Signature: KNT, 2026-11-06` (add the date you signed) | A dated signature. |
| 6 | Line 21: `...this supports exclusion from the job jar, which was not independently inspected in that check.` | no change | Already correctly hedged; keep. |
| 7 | Decision 3 ("Accept the reported existing exposure ... Attribution ... inferred from POMs, not a measured classpath delta") | no change | Already hedged; keep. |

Optional addition (your call), one line at the end of "Conditions": `- Transitive-licence audit, PGP signature verification and a full OSV scan of all 153 resolved jars remain open follow-ups, to be done before any production use.` Reason: those gaps are listed under "Stated uncertainties" but not as follow-ups with a trigger.

Not proposed: any change to the evidence section, the coordinate, the scope, or the conditions. The record's narrow scope (local Phase 4 use, no AWS) is intentional.
