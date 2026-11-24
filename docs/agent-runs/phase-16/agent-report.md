# Phase 16 agent report (assembled by the orchestrator from the agents' final reports)

The combined Phase 16 report, in the report contract. Each work order's report is under `agent-reports/`; the chronology is [`run-status.md`](run-status.md); the results are in [`docs/evaluation.md`](../../evaluation.md).

STATUS: COMPLETE for the work orders, with a FAILED run kept. The main offline suite `p16-evaluation` FAILED (12 of 14 steps exited 0; both local replays stopped on a script bug); `p16-replay` was run once under a new record and SUCCEEDED; the held-out run SUCCEEDED; raw output is frozen; `docs/evaluation.md` is written and reviewed.

OWNER: experiment-engineer, entity-resolution-engineer, infra-engineer, service-engineer, storage-engineer, documentation-engineer, code-reviewer
- `code-reviewer` reviewed only. The human ran every AWS command, the held-out run, and the records.

WORK ORDER: README "Phase 16: evaluate data quality, retrieval, answers, and the agentic factory" (README.md:2119-2187; `prompt.md`), as P16-WO-P0, WO-01, WO-01b, WO-01c, WO-01d, WO-01e, WO-02, WO-03, WO-03b, WO-03c, WO-04 and WO-05 under `work-orders/` and `agent-reports/`. WO-03b, WO-03c and WO-01e were routed in agent prompts and have no separate work order file.

The file lists are from git: commits `a7ac013`, `dbd4633`, `d1fe6fd` and commit 3, excluding `docs/agent-runs/`. The areas are summarised under "Main areas changed" at the end.

FILES CREATED:
- `docs/evaluation.md`
- `experiments/p16-evaluation/answer_quality.py`
- `experiments/p16-evaluation/build_manifest.py`
- `experiments/p16-evaluation/classpath_check.py`
- `experiments/p16-evaluation/determinism_compare.py`
- `experiments/p16-evaluation/er_field_compare.py`
- `experiments/p16-evaluation/er_summary.py`
- `experiments/p16-evaluation/evidence_checks.py`
- `experiments/p16-evaluation/factory_metrics.py`
- `experiments/p16-evaluation/freeze_p0.py`
- `experiments/p16-evaluation/freeze_stage_b.py`
- `experiments/p16-evaluation/graph_correctness.py`
- `experiments/p16-evaluation/held_out_env.py`
- `experiments/p16-evaluation/p16-er-held-out.manifest.json`
- `experiments/p16-evaluation/p16-evaluation.manifest.json`
- `experiments/p16-evaluation/p16-replay.manifest.json`
- `experiments/p16-evaluation/p16graph.py`
- `experiments/p16-evaluation/p16lib.py`
- `experiments/p16-evaluation/performance.py`
- `experiments/p16-evaluation/replay_local_10k.sh`
- `experiments/p16-evaluation/retrieval_metrics.py`
- `experiments/p16-evaluation/run_er_held_out.sh`
- `experiments/p16-evaluation/run_p16_evaluation.sh`
- `experiments/p16-evaluation/run_suite.py`
- `experiments/p16-evaluation/suite.json`
- `experiments/p16-evaluation/tests/fixtures.py`
- `experiments/p16-evaluation/tests/helpers.py`
- `experiments/p16-evaluation/tests/run_tests.sh`
- `experiments/p16-evaluation/tests/test_er_field_compare.py`
- `experiments/p16-evaluation/tests/test_factory_repro.py`
- `experiments/p16-evaluation/tests/test_freeze_stage_b.py`
- `experiments/p16-evaluation/tests/test_groups.py`
- `experiments/p16-evaluation/tests/test_held_out_and_replay.py`
- `experiments/p16-evaluation/tests/test_lib.py`
- `experiments/p16-evaluation/tests/test_manifests_scripts.py`
- `experiments/p16-evaluation/tests/test_round3.py`
- `infra/terraform/envs/course/tests/anthropic_secret_target.tftest.hcl`
- `modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/HeldOutLlmEvaluation.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/HeldOutLlmEvaluationSpec.scala`
- `modules/services/src/main/scala/org/scholarchain/services/er/HeldOutLlmEvaluationMain.scala`
- `modules/services/src/test/scala/org/scholarchain/services/HeldOutLlmEvaluationMainSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/HeldOutLlmEvaluationMinimalEnvSpec.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/aws/LiveSecretReader.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/aws/SecretReaderFactorySpec.scala`

FILES MODIFIED:
- `README.md`
- `infra/terraform/envs/course/outputs.tf`
- `modules/entity-resolution/README.md`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudicate/Adjudication.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/HeldOutReport.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/ReviewCli.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/SplitV7Cli.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/StratifiedSplit.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/aws/LiveClients.scala`
- `scripts/README.md`
- `scripts/cleanup.sh`
- `scripts/deploy.sh`
- `scripts/lib/common.sh`
- `scripts/plan.sh`
- `scripts/test/fakes/terraform`
- `scripts/test/test-cleanup.sh`
- `scripts/test/test-common.sh`
- `scripts/test/test-deploy.sh`
- `scripts/test/test-plan.sh`
- `scripts/test/test-terraform-offline.sh`

COMMANDS RUN: the deterministic gates and runs named in `test-report.md`; each agent's report pastes its own output. No agent ran an AWS, model or deployment command.

TEST RESULTS: see [`test-report.md`](test-report.md). Last `sbt check` after the last Scala change: exit 0 (2026-11-24 04:16 local); fresh-clone `sbt clean check` exit 0 inside `p16-evaluation`; suite tests 109 OK.

VALIDATION RESULTS: see [`review-report.md`](review-report.md). Frozen output: 320 checksums verified by the orchestrator before and after placing; leak scans clean.

ASSUMPTIONS: labels are rule-derived (`labelRule`), checked by the human (42 of 42); the human's ratings are theirs, 21 of 21, with the `rater` column blank; the human says no agent artifact needed a substantial human rewrite.

RISKS: single rater; single-use held-out set of 114 pairs; support and contradiction rates come from the system's own verifier; post-hoc ER comparison; local replays only; record dates written wrong; the disclosures in `agent-reports/P16-WO-03-experiment-engineer.md`; a WO-01 test launched the real held-out command once at about 04:27 on 2026-11-24 with no credentials, refused before any client, claim or pass (Review C); accepted limits in `docs/evaluation.md` sections 9 to 12.

MANUAL ACTION REQUIRED: the human signs `human-gate.md`, commits, and writes `commit.txt`.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none for the gate; missing data is listed in `docs/evaluation.md` section 12.

NEXT GATE: the human's Phase 16 gate.

## Main areas changed

- `experiments/p16-evaluation/**` (suite, manifests, scripts, tests; commit 3 adds `er_field_compare.py` and its test)
- `modules/entity-resolution/**` (`HeldOutLlmEvaluation`, `ReviewCli`, `HeldOutReport`, `SplitV7Cli`, `Adjudication`, `StratifiedSplit`, the frozen config, README, spec)
- `modules/services/**` (`HeldOutLlmEvaluationMain`, two specs), `modules/storage/**` (`LiveClients`, `LiveSecretReader`, spec)
- `infra/terraform/envs/course/outputs.tf` and a Terraform test; `scripts/**` (`plan.sh`, `deploy.sh`, `cleanup.sh`, `lib/common.sh`, tests, README)
- `docs/evaluation.md`, `README.md` (one link)
