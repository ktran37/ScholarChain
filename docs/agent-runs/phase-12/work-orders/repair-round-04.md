# Phase 12 repair round 4 (P12-WO-05 round 4)

Source: `../reviews/round-04-p12-wo-04-code-reviewer.md` (REQUEST_CHANGES; 1 MAJOR, 5 NIT for infra-engineer; R4-07 orchestrator cosmetic, fixed in `../run-status.md`). Routed by the orchestrator on 2026-11-17.

## P12-REPAIR-04 (infra-engineer)

Same limits as the earlier rounds: write only `infra/terraform/**` and `scripts/**`; no AWS call; no apply, destroy, import or `--execute` against AWS; no sbt; no credential export; no account ID, e-mail or secret value in any file.

| Finding | Required |
|---|---|
| P12-R4-01 MAJOR | A rollback plan (only `image_tag` changed) must pass `rollback.sh`'s filter. Prefer making the batch-runner IAM policy independent of task-definition revisions (family-name ARNs with `:*`), and allow exactly the resources an image-tag change must touch, by address, with every other change still refused. Add a realistic test: a `terraform test` that applies the configuration on the mock provider, then plans with a different `image_tag`, and asserts the exact set of changed addresses and actions; and a `test-rollback.sh` fixture with that same set (derive it from the terraform test if you can). Show the new test fails on the current code |
| P12-R4-02 NIT | After a RunTask error, retry the StartedBy lookup (Wait and ListTasks, bounded N) before failing, or correct the "always stops its task" claims |
| P12-R4-03 NIT | Cite the supported parameters of the optimized `ecs:runTask` integration (`mcp__aws-docs`), or switch to `aws-sdk:ecs:runTask`; add to README "Live checks" |
| P12-R4-04 NIT | `cleanup.sh` calls `require_no_ignored_tf_inputs` and `refuse_terraform_identity` before any Terraform call; tests |
| P12-R4-05 NIT | `plan.sh`, `deploy.sh`, `rollback.sh` and `cleanup.sh` refuse when any `TF_VAR_*` or `TF_CLI_ARGS*` variable is set; tests |
| P12-R4-06 NIT | README `--var-file` path from the repository root; align `embedding_scale_in_minutes` validation with the module precondition |

Gate: rerun and paste fmt -check, init `-lockfile=readonly`, validate, bash -n and shellcheck on every script, trivy `--exit-code 1`, `scripts/test/run-all.sh`, labelled hygiene counts, mock-plan counts, and the mutation evidence. Report each finding fixed or justified with file:line.
