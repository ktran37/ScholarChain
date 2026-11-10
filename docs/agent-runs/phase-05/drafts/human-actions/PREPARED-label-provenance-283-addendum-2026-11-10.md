# Addendum to the 283-row label provenance record — PREPARED DRAFT — NOT APPROVED

Written for: the labeler and approver. Drafted by the orchestrator on 2026-11-10 in response to final-review finding M3. A draft for you to copy, check and sign; it attests to nothing until you sign it.

**Destination:** `docs/agent-runs/phase-05/human-gate-label-provenance-283-addendum.md` (the protected `human-gate*` name; agents cannot write it).

**This does not replace or edit your signed record** `human-gate-label-provenance-283.md`. That record stays exactly as signed on 10 November. This addendum corrects one sentence in it, which the orchestrator drafted and which overstated how the suggestions were produced.

---

# Addendum: label provenance, 283-row gold set

## The sentence corrected

Section 2 of my signed record `human-gate-label-provenance-283.md` says, of the 83 part-2 rows:

> The assistant supplied a suggested label with written reasoning and a confidence mark for each of the 83

That overstates how the suggestions were made. The independent final review (`reviews/review-final-2026-11-10-code-reviewer.md`, finding M3) read the script that produced them, archived at `verification/scratch-scripts-2026-11-10/mk_sugg.py` (sha256 `e86372009cd5e6ab220a838248628e3a5ecd7f8ef5183cc0aa0082c9872817d7`).

## What actually happened

- **59 identity pairs**: every one received the suggestion `NON_MATCH`, confidence `HIGH`, from a single template filled with that pair's names, DBLP disambiguation suffixes and ORCID presence. The template did not vary its verdict.
- **12 work pairs**: received one shared default reason and `NON_MATCH`.
- **12 work pairs**: received individually written reasons, including the one `MATCH` suggestion (`pair-af876276253d819eb3d0c1fa359127f2`) and the two proceedings-volume rows.

So **71 of the 83 suggestions were not individually reasoned**: the 59 identity suggestions follow mechanically from the same name-difference facts the generating rule selected those pairs on, and the 12 default work suggestions are one fixed string. The script read only the queue files; it read no resolver output.

## What this changes

- **My review is unaffected.** My attestation that I reviewed every one of the 283 gold labels against the source records, and that each recorded label is my decision, stands as signed.
- **What some calibration true negatives measure is narrower than it looked.** Of the 22 calibration true negatives, at least 8 come from part 1 and predate these suggestions. For those that come from part-2 pairs whose suggestion was templated, agreement between the label and the resolver largely measures agreement between two name-difference or DOI-difference rules. This strengthens two limits already in the record: that the negatives are easy, and that the labels are not independent of the system they measure.
- **Nothing else in my signed record changes.**

## What I attest

I, ____________, confirm that:

- [ ] I have read this addendum and the corrected sentence it describes, and it describes accurately how the part-2 suggestions were produced.
- [ ] My attestation in `human-gate-label-provenance-283.md` that I reviewed every gold label stands.
- [ ] I accept the narrower reading of the calibration true negatives described above as a recorded limit.

Name: ____________
Date: ____________
Signature: ____________
