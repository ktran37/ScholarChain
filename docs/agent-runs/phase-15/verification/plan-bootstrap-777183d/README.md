# Bootstrap plan at `777183d` (Phase 15)

Made by the human in their own terminal on 2026-11-21 (plan record `createdAt` 2026-11-21T13:41:05Z), after deploy-engineer's run was refused by the guard (deploy-engineer allowlist; leading `AWS_PROFILE=` assignment). Commands, in terminal tab 1:

```bash
eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"
AWS_REGION=us-east-1 scripts/plan.sh --env course --bootstrap
```

(The first attempt with `AWS_PROFILE=scholarchain-readonly` failed in Terraform with `failed to load assume role ... of profile scholarchain`, the known SDK limit in `infra/terraform/README.md`, "Running a plan"; nothing was planned.)

| Item | Value |
|---|---|
| Plan file (gitignored, not committed) | `target/plans/course/course-777183d9820b-bootstrap-20261121T134100Z.tfplan` |
| Plan sha256 | `37cc2af3b2bf0c40444e893b2ded27812f1160be07f7c4c5b843fa25a91f360a` (recomputed by the orchestrator with `shasum -a 256`; equals plan.sh's output) |
| git-sha / HEAD | `777183d9820b6d98e507e55bebf5fed0f2c1c128`, tree clean |
| Caller | `ScholarChainReadOnly`; account `********8009` (masked); Region us-east-1 |
| Counts | create 4, update 0, replace 0, delete 0, import 0; destructive 0; scale-down 0; IAM 0 |
| Resources | `module.runtime.aws_ecr_repository.this["batch"]`, `["services"]` (IMMUTABLE tags, scan on push, AES256, force_delete true) and their two lifecycle policies (untagged expire after 1 day; keep 5 most recent) |

Files here:

- `course-777183d9820b-bootstrap-20261121T134100Z.plan.log`: redacted copy of the plan log (original sha256 `fe6ee7034d2325aed0c08b0ab88ebc728ae3c837f2fb0019d4d64c2eaafcd419`). Redaction (`perl -pe`): the absolute repository path replaced by `<repo>`; 12-digit numbers and AROA IDs replaced (the original had 0 of each).
- `course-777183d9820b-bootstrap-20261121T134100Z.plan-record.json`: the plan record, byte-identical to the original (sha256 `0b9d676e9c903923b5b174b7848a40c300f2ffdc9f88165807659ff5befbd912`; it holds only the masked account).
