# domain-engineer report, P4-WO-07 (Doi control and format characters)

Assembled by the orchestrator from the agent's final message. CONDENSED; numbers are the agent's claims, not yet re-run by the orchestrator.

STATUS: DONE. Files modified: `modules/core/src/main/scala/org/scholarchain/core/Doi.scala`, `modules/core/src/test/scala/org/scholarchain/core/DoiSpec.scala`. No new files; no contract shape change; no new violation code.

Change: private `hasInvisible` rejects any code point of Unicode category Cc (control) or Cf (format) in the decoded DOI (prefix and suffix), applied in `Doi.canonical` and `Doi.isCanonical`, before lower-casing, with the existing `MALFORMED_ID` code and the message "contains a control or invisible format character (Unicode Cc or Cf)". Percent-encoded forms (%00, %01, %1F, %7F, %0A, %09, %C2%85, %C2%AD, %E2%80%8B, %EF%BB%BF) are rejected after the single decode. `IdFormat` uses `Doi.isCanonical` for the `doi:` namespace and `StableIds.workId` goes through `Doi.canonical`, so both reject; neither was edited. Compatibility note in the scaladoc (DOI values only; cites human decision 3).

Tests (agent-executed): `sbt core/test` 594 passed; `sbt check` exit 0: hadoop 209 (206 passed, 3 skipped), core 594, build 81. New tests cover raw and percent-encoded Cc/Cf characters through `Doi.canonical`, `Doi.isCanonical`, `StableIds.workId`, `IdFormat.isWorkId`, plus positives (`10.1234/abc-def_1(2)`, `10.1234/café`, `10.1234/CAF%C3%89`). Not run against the old code.

Assumptions / risks: all of Cf is rejected (also U+200E/U+200F, tag characters). `String.trim` (existing behaviour) strips every character at or below U+0020 from both ends, so a DOI like "10.1234/ab\u0000" is still trimmed to "10.1234/ab" and accepted; the new tests check interior placement for all characters and leading/trailing placement only above U+0020. Rejecting edge control characters too would need a decision to replace `trim` with a whitespace-only trim. Tightening: any record whose DOI holds Cc/Cf is now rejected as malformed by hadoop, entity-resolution, spark, rag and services.
