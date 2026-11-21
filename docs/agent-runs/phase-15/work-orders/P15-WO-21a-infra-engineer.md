# P15-WO-21a infra-engineer: per-task local embedding model for roles without the Voyage key (live-day repair)

Owner: infra-engineer. Routed by the orchestrator on 2026-11-21 on the human's decision "Yes, fix and restart" (after P15-WO-21's diagnosis).

## Evidence

A2 (`p15-a2-er-10k`) failed: the ER task (`scholarchain-course-entity-resolution:6`, image `f7c5517`) exited 4 (DEPENDENCY) after 2.4 s, "model clients not built: voyage-4-lite needs models.embeddingProvider = voyage" (`target/experiments/p15-a2-er-10k/raw-run-01/er/batch-run-events.json`). P15-WO-21 (your diagnosis, summarised in `run-status.md`) confirmed the cause and proposed fix (a).

## Task

1. Implement fix (a) in `infra/terraform/modules/runtime/main.tf` exactly as you proposed in P15-WO-21: `local_embedding_model = "local.scholarchain-feature-hash-v1"` (rag `EmbeddingModels.LocalHashId`, `EmbeddingModels.scala:72`), `task_embedding_model` derived from `role_secrets` (a role without `voyage` gets `SCHOLARCHAIN_MODELS_EMBEDDING_MODEL = local.local_embedding_model`), merged last into `task_model_env`. Comments cite P15-WO-21 and the code lines.
2. Tests, each shown to fail before the fix and pass after:
   - `modules/runtime/tests/offline.tftest.hcl`: run `task_embedding_model_matches_provider` (ER env has the local model ID, no EMBEDDING_PROVIDER and no Voyage key ID; services, loader and embedding carry no per-task EMBEDDING_MODEL; `task_model_env["embedding"]` has none; with `config_env` holding `SCHOLARCHAIN_MODELS_EMBEDDING_MODEL = voyage-4-lite`, ER gets the local ID and the others keep `voyage-4-lite`).
   - `envs/course/tests/deployment_env.tftest.hcl`: in `deployed_task_environments`, provider voyage implies model `voyage-4-lite` and the Voyage key ID present; otherwise the local model ID and no Voyage key ID; ER explicitly local; the worker included.
   - The optional grep in `scripts/test/test-terraform-offline.sh` that the Terraform literal equals `LocalHashId` in `EmbeddingModels.scala`: include it if it fits the existing script cleanly.
3. A one-paragraph note in `infra/terraform/README.md` next to the P15-WO-19 paragraph (cause, fix, least privilege unchanged).
4. Offline checks only: `scripts/check.sh --only terraform-fmt --only terraform-init --only terraform-validate --only terraform-test --only trivy --only shell-syntax --only shell-lint`, plus `--only script-tests` if you touched `scripts/`. No sbt (no Scala change), no AWS call, no `terraform plan` (the human runs it).
5. Touch only `infra/terraform/**` and, for test 3, `scripts/test/**`. Not `modules/**`, `experiments/**` or `docs/agent-runs/**`.

If the guard blocks a command, report it verbatim and do not rephrase around it; use Edit/Write for file changes.

## Report

Structured report contract: diff summary (file:line), fail-before and pass-after output with counts, check.sh summary lines and log paths, and the expected next-plan effect.
