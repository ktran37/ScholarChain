# P16-WO-01c infra-engineer: targeted plan and cleanup for the Anthropic secret only

Issued by the orchestrator on 2026-11-23. Authority: `docs/agent-runs/phase-16/prompt.md`, D2b (human, chat 2026-11-23: "i can quick deploy").

## Goal

Phase 16 needs, for a few hours, only the Anthropic API key in AWS Secrets Manager so the single held-out evaluation run (run by the human from their own terminal) can read it. Nothing else is deployed: no Neptune, EMR, ECS, ALB, S3 data buckets, DynamoDB, S3 Vectors. The live state is empty (local state 0 resources; `ScholarChainReadOnly` exists outside state and comes back in through the import blocks in `infra/terraform/envs/course/main.tf` only on a full plan).

## What to build (your territory `infra/terraform/**`, `scripts/**`)

1. A targeted plan kind in `scripts/plan.sh`, in the same style as `--bootstrap` (an explicit `-target` list with the reason in a comment): it plans ONLY the Anthropic secret (`module.identity.aws_secretsmanager_secret.this` instance for Anthropic, or whatever the configuration names) and the resources it strictly needs (its KMS key and alias if it uses a customer key, its policy). Name the exact targets and justify each. If the configuration makes this impossible without a Terraform change, make the smallest change and say why.
2. `scripts/deploy.sh` support for applying that kind (no image, no push, no smoke), with the same record checks as every plan (git-sha, plan sha256, allow-destructive, cost bounds).
3. A matching targeted teardown in `scripts/cleanup.sh` (list mode and `--execute` under a signed record), which leaves `ScholarChainReadOnly` alone and leaves state empty. State the KMS pending-deletion window and the secret's recovery window, and make the secret deletable with no recovery window, as in Phase 15.
4. The identity the human uses to READ the secret at run time: the read-only role likely lacks `secretsmanager:GetSecretValue` and `kms:Decrypt`; name the profile the human should use (no new IAM unless strictly needed; any IAM change is a security change for the human).
5. Offline tests in `scripts/test/` and Terraform offline tests where they exist (fail-before and pass-after), `shellcheck`, `terraform fmt -check` and `validate`.
6. A one-page runbook section in your report (not a new file): the exact command sequence for the human (plan, record keys to sign, deploy, put-secret-value without printing the key, cleanup list, cleanup execute), with an estimated cost.

## Limits

- Plan only; never apply, never deploy, no AWS mutation. No AWS call at all is needed for this work order (offline tests only).
- Write only under `infra/terraform/**` and `scripts/**`.
- `scripts/check.sh` steps that cover your files must pass; paste real output. If you run `sbt`, check `pgrep -f sbt-launch` first and wait if another agent is running it.
- Report with the standard contract (STATUS ... NEXT GATE).
