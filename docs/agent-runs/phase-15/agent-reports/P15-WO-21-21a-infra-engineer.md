# P15-WO-21 / P15-WO-21a infra-engineer report (condensed by the orchestrator, 2026-11-21)

P15-WO-21 (diagnosis, no edits): see `run-status.md` for the cause and file:line evidence (ER family always builds an embedder; provider local without the Voyage key; `voyage-4-lite` refused under local, `EmbeddingModels.scala:218-219`). Fix (a) Terraform only; (b) code change held as later hardening.

P15-WO-21a (implementation), STATUS DONE, no hook or permission block:
- `infra/terraform/modules/runtime/main.tf`: comment table :412; `local_embedding_model = "local.scholarchain-feature-hash-v1"` and `task_embedding_model` (roles without `voyage` in `role_secrets` get `SCHOLARCHAIN_MODELS_EMBEDDING_MODEL`) :445-459; merged last into `task_model_env` :463-464.
- `modules/runtime/tests/offline.tftest.hcl:256-304`: runs `task_embedding_model_matches_provider`, `task_embedding_model_without_common_model`.
- `envs/course/tests/deployment_env.tftest.hcl:203-222`: provider/model/key agreement over the 4 tasks and the worker (count 5); ER explicitly local.
- `scripts/test/test-terraform-offline.sh:25-36`: the Terraform literal must equal `EmbeddingModels.LocalHashId`.
- `infra/terraform/README.md:249-263`: note.
- Fail-before (`scripts/test/fail-before-terraform.sh --base-rev HEAD --split --only modules/runtime`): 3 runs FAIL-BEFORE (deployment_env `deployed_task_environments`, runtime `task_embedding_model_matches_provider`, `task_embedding_model_without_common_model`).
- Pass-after: `scripts/check.sh --only terraform-fmt --only terraform-init --only terraform-validate --only terraform-test --only trivy --only shell-syntax --only shell-lint --only script-tests`, exit 0; logs `target/check/20261121T152855Z/` (checked by the orchestrator): every step run PASSED; "PASS: 113 terraform test runs"; "modules/runtime local_embedding_model = rag EmbeddingModels.LocalHashId (local.scholarchain-feature-hash-v1)"; trivy clean; script tests 0 failed files; "PARTIAL RUN - NOT A PASS" by design (sbt and other non-Terraform steps skipped; no Scala change).
- Expected plan: ER task definition replaced (:6 -> :7), batch state machine updated in place; $0. (Plus the image-tag task-definition replacements of any new commit.)
