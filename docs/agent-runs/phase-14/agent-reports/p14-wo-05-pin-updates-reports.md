# P14-WO-05a (service-engineer) and P14-WO-05b (test-engineer) reports (final messages, saved by the orchestrator; condensed excerpts, the full texts are in the session transcript)

## P14-WO-05a, service-engineer: STATUS DONE

FILES MODIFIED: `modules/services/src/test/resources/contract/explain-response.json`: `prompts[1].id` `rag-synthesis-prompt-v7` → `v8`; `prompts[1].sha256` → `sha256:8bb3f46c19146fe018d0d48b9fa0cc8ce9766216dea849a6145a89813a4ac2da`; the synthesis model `promptId` → v8; `counters.inputTokens` 5265 → 6322.
VALIDATION: sha256 recomputed from the v8 prompt text block (15573 bytes); the same method reproduces v7's `a6efa26a…846a` (11345 bytes); token estimate `(bytes + 3) / 4`: 2837 → 3894, +1057, one synthesis attempt, so 6322; no other v7 synthesis pin under `modules/services/src`; the fixture parses as JSON.
TEST RESULTS: `sbt -batch services/test` "Passed: Total 220, Failed 0" (ContractExamplesSpec 0 failed of 3); raw log `modules/services/target/p14-wo-05a/services-test.log`.
RISKS: `pgrep -f sbt-launch` can match a waiting shell's own command line; `pgrep -f "java.*sbt-launch"` matches only the JVM.

## P14-WO-05b, test-engineer: STATUS DONE

FILES MODIFIED: `tests/adversarial/.../runtime/P9Repair06Spec.scala` (R06-0 expected `rag-synthesis-prompt-v7` → `v8`, retitled, and a new runtime assertion: an answered coauthors question's audit names `PromptUse("rag-synthesis-prompt-v8", Prompts.Synthesis.sha256)` exactly once, tying the pin to what `AnswerSynthesis.request` sends); `P9Kit.scala` (doc comment only). Grep of `tests/**`: no other pin of synthesis v7 or planner v1 (P9Repair08Spec reads the constants from code).
TEST RESULTS: `sbt -batch "adversarial/Test/scalafmtCheck" "adversarial/testOnly …P9Repair06Spec"`: "Passed: Total 10, Failed 0".
RISKS: a first format check briefly overlapped another sbt JVM (about 1 s); the final run was alone. Fail-before inferred from the code (not shown by reverting production code).
