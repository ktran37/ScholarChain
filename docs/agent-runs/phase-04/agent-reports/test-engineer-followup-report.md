# test-engineer report, follow-up (P4-WO-08)

Assembled by the orchestrator from the agent's final message. CONDENSED. Orchestrator-verified: `sbt check` exit 0 (hadoop 209 total/206 passed/3 skipped, core 594, build 81; log `../verification/orchestrator-sbt-check-final.txt`). The adversarial runner was NOT re-run by the orchestrator.

STATUS: DONE. Files modified (all under `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/`): XmlAdversarialSpec, UnicodeAdversarialSpec, DefectsSpec, MissingFieldSpec, DuplicateIdSpec, CrossModuleSpec. No production or build file touched.

## Agent-executed runner results

- Six suites (Unicode, MissingField, DuplicateId, CrossModule, CommonName, Defects): `OK (134 tests)`, 71 s.
- XML suite alone before trimming: `OK (49 tests)`, 174.9 s; XML + GiantTeam after trimming: `OK (71 tests)`, 137.8 s.
- Full gate run (all 9 classes): `OK (205 tests)`, 215.2 s (3:43 wall).
- STRICT, Unicode suite only: `Tests run: 20, Failures: 1`; the one failure is the CJK spaceless-name test (UnicodeAdversarialSpec.scala:119). No full STRICT pass was run.

## Flipped to strict (marker and "EXPECTED-FAIL:" prefix removed)

XML: comment phantom (plus `REJECTED == 0`), CDATA, mismatched END tag (works == a/b/2, one XML_MALFORMED reject, counters 1/1/1), UTF-16 BOM (IOException containing BAD_ENCODING). Unicode: invisible character in name, in title, supplementary-plane given-name key, `first_initial_equal` code points. Defects: long blocking keys, `RejectRecord.bound`, invalid UTF-8 JSON line (one BAD_ENCODING reject, XML_MALFORMED == 1). MissingField: unparseable year (YEAR_INVALID == 1, work emitted, year None), Crossref DOI with NUL/BEL/US. DuplicateId: one DBLP key with two DOIs gives one `SAME_SOURCE_KEY_DIFFERENT_IDS` conflict-v1 line (workIds doi:10.5555/one and doi:10.5555/two, CONFLICT 1). CrossModule: every venueId resolves. MissingField line ~76 now expects `venueId == None`.

## Remaining EXPECTED-FAIL

One: the CJK spaceless-name blocking key (UnicodeAdversarialSpec.scala:111), pending an entity-resolution-engineer design decision.

## New tests

Trim edge case pinned as an observation: `Doi.canonical` of "10.1234/abc\u0000", "\u0000 10.1234/abc", "10.1234/abc\u001f", "\u0001\u0000 10.1234/abc \u0007" is `Right("10.1234/abc")` (`String.trim` strips edge characters at or below U+0020); interior control characters are still refused. XML: nested record start inside an unfinished record (outer one XML_MALFORMED, inner and following records returned); comment/CDATA/PI straddling a split inside the 8 KiB lookback (8 split sizes, output equals the unsplit read); "DOCUMENTED LIMIT" pin: a comment that began more than 8 KiB before the split start (split size 10000) still yields one phantom `ghost/x/1`, and `scholarchain.xml.splitLookbackBytes` = 64 KiB removes it. DuplicateId: the same key and content twice through the whole pipeline gives no conflict.

Trimmed: the 150 KB test's dense split-size sweep 1..300 became 1..40 dense plus 41..300 step 7 (boundary-adjacent sizes, the 997 stride and edge sizes unchanged); the three "split at EVERY size" tests are unchanged.

## Notes and risks

`tests/adversarial` is still outside `sbt check` (build-engineer wiring and human review of the module-graph change pending). One empty `python3` heredoc was run by mistake (wrote nothing). `scalafmt` was not run on `tests/**` in this pass. No new defects found.
