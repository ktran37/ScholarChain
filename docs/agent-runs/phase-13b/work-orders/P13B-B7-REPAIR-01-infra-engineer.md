# Work order P13B-B7-REPAIR-01: rollback batch-image check, evidence, endpoint-override defence (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `docs/agent-runs/phase-13b/reviews/part-b-round-03-b2r-b7-code-reviewer.md` (APPROVE WITH CONDITIONS), findings P13B-R3-01, -02, -05, -06. All limits and host rules of `work-orders/P13B-B7-infra-engineer.md` apply: $0, no AWS call of any kind (no plan against AWS, no apply or destroy, no AWS CLI, no aws-api MCP), no sbt, territory `infra/terraform/**` and `scripts/**`, one plain Bash command per call, no Bash command containing "secret", "credentials" or ".key".

The per-family argument lists (B7 item 9) are **not** in this order; they follow P13B-B6.

## Changes

1. **R3-01 (MEDIUM): rollback checks the batch image.** `scripts/rollback.sh` also checks `<batch repository>:<target>` (describe-images, through the fake `aws` in tests). If the tag is missing it refuses, unless the approval record carries an explicit key (for example `allow-missing-batch-image: yes`) that the human writes. Tests for present, missing-refused, missing-allowed. Document it in `scripts/README.md` and `infra/terraform/README.md`.
2. **R3-05 (LOW): defence in depth.** Add `^AWS_ENDPOINT_URL` (with and without a service suffix) and `^JAVA_(TOOL_)?OPTS$` to the `config_env` refusal regex in `modules/runtime` and `modules/embedding-worker`, and to the "no override" asserts; keep the existing `JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=/tmp"` that the runtime module itself sets (refuse only caller-supplied values, and assert that the module's own value contains no `-Daws.`). Negative tests.
3. **R3-06 (NIT, optional):** pass `role_secrets["embedding"]` into the embedding-worker module instead of `var.voyage_secret_arn`, if it is a small change; otherwise say why not.
4. **R3-02 (LOW): evidence.** Save raw outputs, one file per run, under `scripts/test/evidence/p13b-b7/` (your territory; the orchestrator copies them to `docs/agent-runs/phase-13b/part-b/verification/` with sha256): `test-terraform-offline.sh`, `run-all.sh`, the offline trivy scan, `shellcheck -x` on the changed scripts, the mutant runs, and a fail-before run on a HEAD copy for **every** changed module (runtime, embedding-worker, dynamodb, identity, batch-runner, envs/course), listing which runs fail at HEAD and pass now. Use `tee`-free plain redirection only if your guard allows it; otherwise use the scripts' own `--log-dir` options. Do not include any real ARN, account ID or key in a saved file (the tests use mock values; check the files with a grep for 12-digit account IDs and `arn:aws:` with a real-looking account before saving, and report the result).

## Report

Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED per finding, the list of saved evidence files with sha256, real output and exit codes.
