# P14-WO-01 (infra-engineer): loader task role cannot write the semantic-context text objects

Owner: infra-engineer. Paths: `infra/terraform/**` and, only if a script test must change, `scripts/**`. No other path.

## Evidence (live, Phase 14)

Loader batch attempt 5 (2026-11-19T07:06-07:09Z, `scholarchain-course-loader:2`, image `8758b71`) ended INCOMPLETE: every semantic summary was rejected with `TEXT_STORE_FAILED ... s3.PutObject: AccessDenied (HTTP 403)` (rejection report `reports/load-rejections/run-9e35908d2405e70f02d7e11b7fb56137/S3_VECTORS/semantic-summaries.JSON_LINES.5137596cde7f1c31.jsonl` in the reports bucket). Voyage returned 200 for all 49 calls. The loader writes each summary's text to `semantic-context/<index id>/<spark run>/<summary id>.json` in the rag bucket before the vector put (`modules/storage-api/.../schema/S3Layout.scala:30` and `semanticContext`; `modules/storage/.../load/VectorLoad.scala:360-380, 595-612`). `infra/terraform/modules/runtime/main.tf` `s3_put.loader` has no `rag/semantic-context/*`; that prefix is only in `s3_get.loader` and `s3_list.loader`. Details: `docs/agent-runs/phase-14/run-status.md`, "loader attempts 1-5".

## Do

1. Grant the loader task role `s3:PutObject` on `<rag bucket>/semantic-context/*` (the same statement shape as its other prefix-scoped puts). Least privilege: no other role, no other prefix, unless item 2 proves another write path is missing.
2. Audit, by reading the Scala code, every S3 object WRITE each ECS task role's process makes (runtime/services, loader, embedding task and embedding worker, entity-resolution): find every put / putIfAbsent / multipart / copy target key built from `S3Layout` (or elsewhere) in the code paths each family runs (`modules/services/.../batch/BatchMain.scala` families, the services runtime, `modules/storage/**`, `modules/rag/**`). Compare with `s3_put` (and any bucket-policy Deny, e.g. `data-lake` `EmbeddingCacheWriterIsTheLoaderOnly` on `curated/embeddings/*`). Report each write path with file:line and whether the role allows it. Fix only confirmed gaps, each with its citation.
3. Add an offline Terraform test (mock provider, the existing `tests/*.tftest.hcl` style) that fails before the fix and passes after: it asserts the loader role policy allows `s3:PutObject` on the rag bucket's `semantic-context/*`, plus any other write path fixed in item 2. Show the fail-before output.
4. Run, in the foreground, with real output in your report: `terraform fmt -check -recursive`, `terraform validate` (envs/course), the Terraform offline tests (`scripts/test/test-terraform-offline.sh` or `terraform test` as the repo runs them), and `scripts/test/run-all.sh`. The orchestrator runs `scripts/check.sh` (sbt check included) after review.
5. Update the `infra/terraform/README.md` text that lists the loader's S3 access, if any lists it.

## Do not

- No `terraform apply`, no `plan.sh`/`deploy.sh` (the human plans and applies), no AWS call of any kind, no credential use.
- Do not touch the `ScholarChainReadOnly` role in this work order (its hand-added s3vectors read policy is a separate follow-up).
- Do not edit application source, docs outside `infra/terraform/README.md`, or `docs/agent-runs/**`.

## Report

The structured contract (STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE), with the item-2 audit table.
