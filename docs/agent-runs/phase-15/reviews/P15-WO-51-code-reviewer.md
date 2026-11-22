# P15-WO-51 code-reviewer: larger Neptune instance for the B4 reload (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. Changing `neptune_instance_class` from `db.t4g.medium` to `db.r6g.large` should update the writer in place. The cluster, its storage volume and every other resource are untouched. Choosing r6g over r7g/r8g is defensible. The conditions concern evidence and operations; no file has to change before the apply.

## Checks

1. **In place, data kept.** `var.neptune_instance_class` reaches only `aws_neptune_cluster_instance.writer.instance_class` (`modules/neptune/main.tf:127`). In provider 6.x, `instance_class` is updatable (`ModifyDBInstance`). The fields that force a new resource (`identifier`, `identifier_prefix`, `cluster_identifier`, `engine`, AZ) do not change. The cluster resource, the parameter groups (`neptune1.4`) and the data volume are not affected. `apply_immediately = true` on the writer (`:132`) applies the change during the apply.
2. **Justification.** Nothing sits between 4 GiB and the 16 GiB `.large` r-classes. With the same 2 vCPU, memory per thread is about 4x. The engineer's 1.4x estimate (records processed) is weak, because memory need may not grow in a straight line, but 4x headroom plus LOW parallelism makes "likely fits" reasonable. r6g support is inferred from the 1.1.0.0 notes. Skipping r7g/r8g (about $0.25 cheaper over a few hours) is a fair trade. The $0.0930 t4g price matches `verification/public-pricing-2026-11-20.md:11`; the r6g price was not checked independently.
3. **Side effects.** None found:
   - no validation on the variable;
   - the only Neptune alarm is the CPU-percentage alarm;
   - budgets are absolute dollar amounts;
   - no output depends on the class;
   - `plan.sh` lists the writer under `statefulChanges` as an update. It is not destructive and not a scale-down (`common.sh:311, 369-381`).
   - No test or committed doc outside `infra/` pins the class. The class was a Phase 12 gate decision.
4. **Wording.** Accurate, except finding 6.

## Findings

1. **MEDIUM: the expected plan is understated.** `plan.sh` defaults `image_tag` to HEAD, so the plan at the WO-50 and WO-51 commit also replaces the task definitions and updates the services. That is how WO-50's loader code gets deployed. `deploy.sh` needs `--push-image`.
2. **MEDIUM: the larger class stays in the committed `course.tfvars`.** Any later re-create would start at $0.3287/h. **C4** covers this.
3. **MEDIUM: Experiment B is no longer like-for-like with A.** B's Neptune load time, cost and post-B4 query latency come from db.r6g.large, while A ran on db.t4g.medium. Route to experiment-engineer and documentation-engineer (**C5**).
4. **LOW: engine and AZ support for db.r6g.large on 1.4.8.1 is inferred.** If the class is not orderable, `ModifyDBInstance` fails during the apply; that is not destructive, but the ECS changes in the same apply would already be applied. An optional read-only `describe-orderable-db-instance-options` call would settle it.
5. **LOW (existing gap): no validation bounds Neptune capacity**, yet the README row is titled "Bounded default capacity". Optional: an allowlist validation.
6. **LOW: `modules/neptune/main.tf:2` says "default db.t4g.medium".** The module variable has no default; the default is `envs/course/variables.tf:423`. The course.tfvars value written into the comment will go stale when it is reverted.
7. **LOW (process, law 7): a guard block was routed around.** "command references secret material: .key" fired on a jq filter over the public AWS Price List file. The engineer then got the same data with grep and sed. No secret was involved, and the orchestrator's brief told agents to use Read and Grep. The human decides. The `.key` false positive inside a jq filter could be a factory-engineer follow-up.
8. **LOW (evidence): no raw check output.** **Closed by the orchestrator (C2):** `verification/test-logs/terraform-checks-wo51.log` holds:
   - `terraform -chdir=infra/terraform fmt -check -recursive`, exit 0, rerun by the orchestrator;
   - `terraform -chdir=infra/terraform/envs/course validate -no-color`, exit 0, rerun by the orchestrator;
   - the engineer's `scripts/test/test-terraform-offline.sh` log, copied, with "PASS: 124 terraform test runs".

   The log contains no account number and no e-mail. No offline test proves "update, not replace", because the mocks plan from an empty state.
9. **INFO (existing): `infra/terraform/README.md:70` still says "EMR … 60 minutes worst case"**, while `course.tfvars:84` gives 8,940 s. infra-engineer follow-up.

## Conditions

- **C1:** In the human's `plan.sh` output, `module.neptune.aws_neptune_cluster_instance.writer` shows actions `["update"]` and changes only `instance_class` (db.t4g.medium → db.r6g.large). Nothing changes on `aws_neptune_cluster`, the parameter groups or the subnet group. Destructive entries are 0, and the task-definition replacements are listed separately.
- **C2:** raw check output saved (closed, finding 8).
- **C3:** the deploy approval record names the class change, its cost (+$0.2357/h at list price, or $0.3287/h if a free trial covered the t4g hours) and the departure from the Phase 12 t4g decision.
- **C4:** a recorded follow-up to revert `course.tfvars` to `db.t4g.medium` after B4 and teardown (a commit only, no apply after teardown), or an explicit human acceptance of keeping it.
- **C5:** route finding 3 to experiment-engineer and documentation-engineer.

## Manual actions before the apply

- Confirm that no Neptune load is running or queued and no batch task is active. The diagnostic pass resubmitted loads with RESUME.
- The writer is the only instance, so Neptune is fully unavailable for minutes during the class change.

## Guard blocks (reported, not worked around)

- "command not on the code-reviewer read-only allowlist" for `git grep -n -i -E "t4g …"`.
- "piped command not allowed for code-reviewer: instance_class": an `-E "a|b"` regex was parsed as a pipe. The reviewer re-ran it with separate `-e` options, which the allowlist permits.
- "command not on the code-reviewer read-only allowlist" for `grep -rn -i -e t4g -e r6g -e instance_class …`.

After these blocks, only tracked files were searched, via `git show` and `git log -S`.
