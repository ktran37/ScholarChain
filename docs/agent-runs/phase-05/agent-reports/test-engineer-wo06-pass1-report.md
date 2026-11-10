# P5-WO-06 pass 1, test-engineer (CONDENSED by the orchestrator; AGENT-RAN claims)

STATUS: PARTIAL.

Created (tests/adversarial/src/test/scala/org/scholarchain/adversarial/er/): `ErKit`, `ErIdentifierAdversarialSpec` (15), `ErDecisionAdversarialSpec` (20), `ErPositionAndIdAdversarialSpec` (16). Core-API black-box only.
Agent-claimed: er.* normal mode 51 passed; STRICT mode 50 passed / 1 failed (the expected-fail D1 below). Full adversarial project: 256 total, 1 failure = existing hadoop-side `XmlAdversarialSpec` 150 KB split-size test timed out at 180 s (237 s) while another agent was compiling; not investigated. `sbt check` was red at that moment from hadoop-engineer's unformatted in-progress files.

SHORTFALL: the `adversarial` project depends only on core and hadoop (build.sbt), so module-level adversarial suites (Unicode/CJK normalisation, conflict chains through the real clusterer, LLM fail-closed/injection, cache invalidation, bounds/overflow, unresolved-retention sums, label authenticity, split leakage, output-hash determinism) are NOT written. Needs a build-graph edge `adversarial -> entityResolution % "compile->compile;test->test"`: build-engineer change that needs human review (CLAUDE.md module graph rule).

DEFECT D1 (medium, owner domain-engineer): `CanonicalLink` validator accepts a LINKED link whose `exactIdentifiers` hold two different ORCIDs. Recorded as `expectedFail` per the existing convention (green in normal mode, fails in STRICT).
Not mutation-tested: passing assertions are not proven to fail against a broken validator.
