# Repair rounds 7 to 9 and test follow-ups (CONDENSED by the orchestrator from agent hand-backs; AGENT-RAN claims, covered by orchestrator `sbt check` rounds 10 to 12)

## test-engineer P5-WO-06b (module-level suites)
New `tests/adversarial/.../erpipeline/` (ErpKit, ErpResolvePipelineSpec, ErpLlmBoundarySpec, ErpPolicyAndIntakeSpec, ErpReviewToolsSpec); 163 tests at first; 5 EXPECTED-FAIL tests recorded F1 reviewer-name evasion (zero-width, homoglyph, TESTONLY), F2 `CalibrationLabels.from` maps UNSURE to NON_MATCH, F3 `freeze-batch` throws on a queue line without `evidence`. Strict mode (`-Dadversarial.strict=true`) turned those red. Its claim that earlier defect D1 was open was stale (see domain-engineer-d1-repair-report.md).

## entity-resolution-engineer round 7 (F1 to F4)
`Labels.scala` (format/control chars stripped, NFKC, Cyrillic/Greek confusable folding, de-separated form), `Evaluation.scala` (`CalibrationLabels.from` filters UNSURE), `ReviewCli.scala` (`rawQueueLines` validates each queue line, exit 2, nothing written), `Split.scala` comment `/2`. Module tests `Round8ReviewSpec` (4). Before-red not captured (module untracked, no stash); the strict adversarial tests were the before evidence. `entityResolution` 368 passing at agent run.

## test-engineer P5-WO-06c
All 5 EXPECTED-FAIL tests passed strictly after the repair and were converted to plain tests; new probes found 2 further defects (combining marks; wrong-typed `evidence`), held EXPECTED-FAIL.

## entity-resolution-engineer round 8
D1 combining marks (NFKD + `\p{M}` removal as an extra checked form; human names such as Cláudia, José, Zoë, CJK, Cyrillic, Greek still accepted), D2 type validation of every queue line key in `freeze-batch`. `Round9ReviewSpec` (4 tests); before-fix red excerpt: 2 failed of 4 on the unchanged code (`cláude` accepted; `"evidence":"just a string"` exit 0 for an unselected line). Module 372 passing at agent run. Queue hashes unchanged. test-engineer P5-WO-06d then converted the last 4 EXPECTED-FAIL tests (strict 185 passed, 0 failed) and added probes (nested/number/null evidence, split-mark+zero-width names, NFD/NFKD Hangul/kana names accepted).

## entity-resolution-engineer round 9 (review round 7 findings 2, 3, 4)
Cross-script guard extended to every script (two names with differing Unicode letter-script sets, would-be probabilistic REJECT is held UNRESOLVED, CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE, RI-GUARD-CROSS-SCRIPT, shadow REJECT recorded; exact identifiers still decide; Han vs Han still scored). `er-resolve/3` -> `er-resolve/4`; policy files unchanged (/2). `Round9ScriptSpec` (14 tests); before-fix red: 11 of 14 failed (all non-Latin-class cross-script cases, e.g. `山田 太郎 vs Victor N. Kravets: Vector(SCORE_AT_OR_BELOW_REJECT) Obtained REJECTED`), 3 controls green; after: 0 failed. Queue ResolveCli run, twice identical: old run-37825dcb... -> run-2acd2a379dc58250e2380a4400350489, manifest sha256:011f3690e82759f5328acd87292c75112cacab4c3da146f5236b3a10a45814c2; counters unchanged (researcher 369/8/76/4, work 104/7, 94 review items). `RepairRound2ReviewSpec` evaluate refusal now uses a real split manifest and asserts the refusal text; `EvaluationSpec` and `Round9ReviewSpec` assertions tightened. Scope extension is for human confirmation H3.

## test-engineer P5-WO-06e
Low-score fixtures for 9 script pairs (Han spaced/spaceless, Kana, Hangul, Arabic, Hebrew, Thai, Devanagari vs Latin; Han vs Cyrillic), both orders, UNRESOLVED with reason/rule codes; controls (same-script low-score REJECTED, ORCID across scripts ACCEPTED); `ErpPolicyAndIntakeSpec` hostile Phase 4 test now asserts exit 0 and empty decisions. adversarial 464 at the orchestrator's round 12.

## documentation-engineer P5-WO-08b, 08c and entity-resolution-engineer README re-measure
`docs/entity-resolution.md` and the module README brought to code behavior; Phase 4 end-to-end intake replayed twice identical under er-resolve/4 with repository-relative paths: run-037ac26881fc2792f959867f9ed7ca7d, manifest sha256:13e48139fb028828ed5c3df744a81761a93cb694d0d7dfe74b1b6109e0b44e69 (counters unchanged: researcher 95 = 1+2+43+49 invalid, work 38 = 36 conflict + 2 invalid, 79 review items); absolute paths give the same run id and a different manifest hash. Old er-resolve/3 figures marked SUPERSEDED.
