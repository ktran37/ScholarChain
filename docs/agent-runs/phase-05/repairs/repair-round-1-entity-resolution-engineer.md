# Repair round 1, entity-resolution-engineer (CONDENSED by the orchestrator; AGENT-RAN claims unless marked ORCH-RAN)

Addresses [../reviews/review-round-1.md](../reviews/review-round-1.md). Edited only `modules/entity-resolution/**`.

| Finding | Status (agent) | Evidence named by the agent |
|---|---|---|
| F2 preprint-DOI exception in clusterer | FIXED | ClustererRepairSpec, ResolverRepairSpec; failed before on old code (CHAIN_AUTHORITATIVE_CONFLICT). Two DIFFERENT preprint DOIs: pair level "no verdict", cluster refuses the join; id-rules/1 unchanged, documented. |
| F3 hard cannot-link | FIXED | Same source record and RI-D1/RI-D2/RI-D4 rejects, direct or transitive; counter `clusterMergesRefusedCannotLink`; review reason CLUSTER_CANNOT_LINK. Real effect on the committed queue: 1 RI-D3 ACCEPTED edge (Crossref 10.1145/996566.996691#1 with DBLP conf/dac/KravetsK04#1) is now refused; EndToEndSpec accounting test updated to count refusals (agent: not weakened; reviewer to confirm). |
| F9 canonical ID stability | FIXED (policy documented) | Run-scoped min-member id unless a single external id; `canonicalBasis` recorded. |
| F10 originating path | FIXED | EvaluationTool attributes by origin; tests. |
| F11 LLM edge priority | FIXED | EdgePriority exact 0, rules/scores 1, LLM 2. |
| F12 dead llm policy block | FIXED | llm.enabled=false makes `--adjudicator` exit 2 unless `--llm-policy-override` (recorded). |
| F14 reviewer deny-list | FIXED | ReviewerNameSpec; Na Hong etc. accepted; claude, agent-1, tool slugs, "Auto" alone refused. |
| README lines 184-185 | FIXED | |
| F1 evaluation tooling | FIXED (engineering); NO METRIC CLAIMED | `ReviewCli evaluate` / `EvaluateCli` in the review package; per partition x task x path confusion, P/R/F1, coverage, rates with denominators, empty -> null, FP/FN lists, calibration-only sensitivity (HELD_OUT sensitivity refused), predictions file with hashes; `IndependenceSpec` extended (4 tests, pin >= 17). Tested only with TEST-ONLY synthetic labels in temp dirs. |
| F4 Phase 4 intake | PARTIAL | `run/Phase4Intake.scala` reads selected-works, match-candidates, pair-candidates v2 as JSON lines via core Contracts; fixture decoded from a real local Phase 4 run (133 candidates -> 82 pairs + 51 invalid: 44 duplicate pairs, 7 invalid synthetic-ORCID ids). NOT done: SequenceFile reading (no Hadoop dependency allowed; export to text first). arXiv/OpenAlex/S2/repository-URL kinds wired where source records carry them; Phase 4 records do not carry venue name, repository URLs, S2 ids in the sample. |
| F6 stratified batch (engineering) | FIXED | `ReviewCli freeze-batch`: 200 distinct pairs, all 34 components covered (effective independent sample size 34); researcher 173 (10 control), work 27 (10 control; only 17 non-trivial work pairs exist). batch-manifest.json sha256 `06cbbf48...9f44`, queue sha256 `800186d6...1553`. Shortfalls: no CJK pair, no work HARD_NEGATIVE / COMMON_NAME / OTHER_NON_TRIVIAL. |
| F13 scale | PARTIAL | clusterer at full bounds ~0.6 s; resolver NOT run at 100,000 pairs, no memory budget claimed. |
| F8 parity (engineering part) | FIXED | `golden/cjk-name-keys-golden-1.jsonl` (27 vectors); Hadoop-side parity test NOT written (hadoop-engineer/test-engineer). Candidate recall can read real match-candidates export. Real-data recall NOT RUN. |

Resolver CodeVersion bumped er-resolve/1 -> er-resolve/2. Sample-run counters after repair (agent): researcher input 457 = accepted 369 + rejected 9 + unresolved 75 + conflict 4 (cannot-link refusals 1, chain conflicts converted 2); work 111 = accepted 104 + conflict 7. ResolveCli twice: identical run id `run-63f1491b...` and tree hash.

ORCH-RAN: `sbt check` exit 0 with tree identity unchanged before and after: [../verification/round1-repair-orchestrator-sbt-check.txt](../verification/round1-repair-orchestrator-sbt-check.txt) (hadoop 233, core 632, entityResolution 315, adversarial 257, build 83, all Failed 0; tree-id `5efe5ca2...4a09`).

Open from this repair: F5 (build edge, human), F7 (rule-version bump, human), F8 hadoop-side parity test, F15 docs update, labels/metrics, dataset expansion.
