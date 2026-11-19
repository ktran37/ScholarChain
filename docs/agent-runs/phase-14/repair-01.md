# Phase 14 repair 01: the loader task role could not write the semantic-context text objects

**Defect (live evidence).** Loader batch attempt 5 (`human-gate-batch-loader-a5.md`, 2026-11-19T07:06-07:09Z, `scholarchain-course-loader:2`, image `8758b71`) ended INCOMPLETE (exit 5): 21 entries loaded, the vector entry FAILED, 0 vectors. Rejection report `reports/load-rejections/run-9e35908d2405e70f02d7e11b7fb56137/S3_VECTORS/semantic-summaries.JSON_LINES.5137596cde7f1c31.jsonl` (reports bucket): every summary `TEXT_STORE_FAILED`, "s3.PutObject: AccessDenied (HTTP 403)". Voyage returned 200 for all 49 calls, so the embeddings were not the cause.

**Diagnosis (orchestrator, by code reading).** The loader stores each summary's text at `semantic-context/<index>/<run>/<summary>.json` in the rag bucket before the vector put (`S3Layout.semanticContext`; `VectorLoad.scala` 360-380, 590-612). The loader task role's `s3_put.loader` (`infra/terraform/modules/runtime/main.tf`) had no `rag/semantic-context/*`; the prefix was only in its get and list maps. Offline tests ran against stubs that do not evaluate IAM. Retrying could not fix it. Recorded as BLOCKED on an infra-engineer change (`run-status.md`, "loader attempts 1-5").

**Human decision.** "Yes, fix it" (chat), keeping the stack up.

**Routed to.** infra-engineer, work order `work-orders/P14-WO-01-infra-engineer.md` (scope `infra/terraform/**`; no AWS call).

**Fix.** `s3_put.loader` gains `"${local.b["rag"]}/semantic-context/*"` (least privilege; no other role or prefix); new offline test run `task_role_s3_writes` pins each task role's exact write set and checks every put prefix is readable for the 412 read-back; audit of every S3 write in the code found no other gap (`agent-reports/p14-wo-01-infra-engineer-report.md`). Fail-before: "Failure! 23 passed, 1 failed"; after: 98 terraform test runs pass.

**Validated by.** code-reviewer APPROVE WITH CONDITIONS (`reviews/p14-wo-01-code-reviewer.md`); `scripts/check.sh` ALL GATES PASSED, 4,641 tests, 0 failed (`verification/p14-wo-01-check/`).

**Fix commit.** `5e0242b` ("phase-14 infra-engineer: loader task role may write rag semantic-context").

**Applied.** Plan `662acf5d…a23e` at `0f7a9e8` (one IAM in-place update + task-definition replacements, 0 destructive; review condition C2 met), record `human-gate-deploy-fix-0f7a9e8.md` (`30874a7`), `deploy.sh --execute` by the human: apply complete, revision `0f7a9e8` verified.

**Re-run in a fresh context.** Loader attempt 6 (`human-gate-batch-loader-a6.md`, `fe0b6cd`, new task definition `scholarchain-course-loader:3`): **SUCCEEDED** 08:01:16-08:03:19Z (exit 0); the active run pointer was set.
