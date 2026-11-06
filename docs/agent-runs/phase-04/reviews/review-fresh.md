# code-reviewer fresh review (after the three small items)

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only; the reviewer read `verification/final4-orchestrator-sbt-check.txt` and did not run sbt. Four of its grep calls were blocked by its allowlist and not worked around.

## Verdicts
(a) Code quality: **APPROVE.** (b) Phase 4 gate: **APPROVE WITH CONDITIONS**, unchanged from `review-final-gate.md`. The edits do not conflict with the signed gate or the library record (no `build.sbt` or `project/` change).

## Confirmed
- README Known limits wording matches the `AuthorPosition` scaladoc convention ("Joins use ..." is slightly firmer than "should"; the neighbouring sentence says no core validator enforces it).
- `TeamLogicSpec`: private helper `ok` turns a Left into a readable munit failure; every call site is only an unwrap; no assertion weakened. Three (not two) Option `.get` calls remain at lines 233, 234, 237 (cosmetic).
- `AuthorPositionSpec` now asserts code and path (`ordinal`, `position`), matching `AuthorPosition.scala`; stricter than before.
- final4 log: scalafmt passes, no warnings or errors, 0 failed / 0 ignored, recorded gate present.
- Signed files unchanged by size: `human-gate.md` 7701 bytes, library record 3146 bytes (the orchestrator also recomputed the hashes).

## Remaining items that keep the verdict at "with conditions" (none blocks Phase 4)
H1 DOI normalization (MEDIUM); H2 spaceless-CJK blocking (MEDIUM); EMR 7.12.0 / Hadoop 3.4.1-amzn-4 cluster behaviour unverified (MEDIUM); H3 to H5 and the Phase 6 Spark/Scala vs EMR question (LOW); no git baseline for `scripts/` until a commit (LOW); advisory wording nits in the human's signed files, which the human may edit or leave (LOW); three remaining Option `.get` in `TeamLogicSpec` and the README "Joins use" strength (LOW, cosmetic).

## Note on one reviewer suggestion
The reviewer's next-gate line suggests the human "fills `ratification.md` as Phase 03 did". The human decided to leave the empty `ratification.md` untouched because its origin is unknown; the orchestrator does not act on that suggestion.
