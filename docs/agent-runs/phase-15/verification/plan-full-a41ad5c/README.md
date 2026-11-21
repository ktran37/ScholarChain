# Full plan at `a41ad5c` (Phase 15)

Made by the human on 2026-11-21 (plan record `createdAt` 2026-11-21T13:53:02Z), after the bootstrap apply (`target/deployments/course-20261121T135024Z/deployment.json`, 4 added) and after adding `budget_alert_thresholds_usd = [13, 19, 22]` to the gitignored `course.local.tfvars` (then `terraform fmt` on that file, because the first attempt stopped at `fmt -check`). Command:

```bash
( eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)" && AWS_REGION=us-east-1 scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars )
```

| Item | Value |
|---|---|
| Plan file (gitignored) | `target/plans/course/course-a41ad5c276ce-infra-20261121T135256Z.tfplan` |
| Plan sha256 | `e42e76c34bdd9048e4766122879c3bf9dc8f2677108336d6dabe9f9d0216ae3b` (recomputed by the orchestrator) |
| git-sha / HEAD | `a41ad5c276ce0b22d263743639c210890b813850`, tree clean; differs from the A1 approval commit `777183d` only under `docs/agent-runs/` |
| Caller | `ScholarChainReadOnly`; account `********8009`; us-east-1 |
| Counts | create 238, update 1, replace 0, delete 0, import 3; no-op/read 14; destructive 0; task-definition replacements 0; scale-down 0 |
| No-op (already in state or imported unchanged) | the 4 bootstrap ECR resources; imported `module.foundation.aws_iam_role.readonly` and `aws_iam_role_policy_attachment.readonly` |
| The 1 update | imported `module.foundation.aws_iam_role_policy.readonly_s3vectors` (`ScholarChainReadOnly:ScholarChainPlanReadS3Vectors`, the inline policy the human added by hand in Phase 14, now codified, Phase 14 follow-up): same six actions, split in two statements; `s3vectors:ListVectorBuckets` stays on `*`, the five Get/List metadata actions are narrowed from `*` to `arn:aws:s3vectors:us-east-1:<account>:bucket/*`. A narrowing, no new action (no `s3vectors:ListVectors`: still an open decision before E). |
| IAM | 31 creates + that update (32) |
| Stateful | 48 creates (7 buckets, 19 DynamoDB tables incl. `EvidenceLookup`, Neptune cluster + writer, vector bucket + 5 indexes, 2 queues, 3 Secrets Manager entries without values, 9 log groups) |
| Budgets | `cost-before-credits` and `charges-after-credits`, limit $25.00, ACTUAL thresholds 13 / 19 / 22 |

Compared with Phase 14's first full plan (2 import, 237 add): +1 import (the inline policy above) and +1 create (the `EvidenceLookup` table, P15-WO-10).

Files here:

- `course-a41ad5c276ce-infra-20261121T135256Z.plan.log`: redacted copy of the plan log (original sha256 `64b2af629678f0fca7ec4a93e01caa5e5938ceacae3cb385f7df42bdb118bd79`). Redaction (`perl -pe`): repository path to `<repo>`; every 12-digit number except the public AWS Elastic Load Balancing account `127311923021` to `<account-redacted>` (the original had 25 occurrences of the project account); AROA IDs to `<aroa-redacted>` (1); e-mail addresses to `<email-redacted>` (8, the budget and alarm subscriber). 34 lines changed; afterwards no project account, AROA ID, e-mail or home path remains.
- `course-a41ad5c276ce-infra-20261121T135256Z.plan-record.json`: the plan record, unchanged (sha256 `3638ccec144156cc1b2ddbc345a3e817434dbb6e78bf8640d1d22d67efc448ce`; masked account only).
