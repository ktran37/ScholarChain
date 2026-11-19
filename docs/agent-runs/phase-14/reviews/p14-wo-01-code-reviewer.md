# P14-WO-01 code-reviewer review (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

VERDICT: APPROVE WITH CONDITIONS.

Conditions (evidence only):
- C1: the orchestrator's `scripts/check.sh` (Terraform offline tests and `sbt check`) passes, with real output, before commit.
- C2: the human's real `scripts/plan.sh` shows only an in-place update of `module.runtime.aws_iam_role_policy.task["loader"]` among the non-image changes, with nothing else changed or destroyed.

Findings (none blocks):
1. LOW: assertion (b) of `task_role_s3_writes` collects resources only from statements whose Action literally contains `s3:PutObject`; a later `s3:Put*` or `s3:*` statement would widen access without failing it. Optional hardening (infra-engineer): also reject Allow statements matching those wildcards on the task roles.
2. LOW (informational, same pattern as existing prefixes): `s3:PutObject` also allows plain overwrites; create-only is enforced client-side only (`If-None-Match: *`, `S3ObjectStore.scala:97`), and the rag bucket is not versioned. Optional hardening (human decision): a rag-bucket Deny on PutObject without the conditional-write header (check the condition key in the AWS docs first).
3. INFO (pre-existing): HeadObject on a missing key returns 403 rather than 404 because ListBucket is prefix-conditioned; does not affect this write path (the 412 read-back runs only when the key exists).

Verified independently by code reading: the grant matches the exact bucket and prefix the code builds (`S3Layout.scala:83, 223-237`; `envs/course/main.tf:152, 203`; `runtime/main.tf:263`); no other role changed; the only S3 write API is `S3ObjectStore.putIfAbsent`; every main-source call site is allowed after the fix; the enrichment copy is unreachable from BatchMain's loader; embedding task and worker get no object store; no KMS, bucket-policy or endpoint-policy gap; ownership limited to infra-engineer paths. Hook blocks during the review were reported verbatim and not worked around (`git ls-files`, `git grep`, and compound `git show | grep` forms).
