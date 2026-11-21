# P15-WO-09 (infra-engineer): larger entity-resolution batch task for Experiment B

Owner: infra-engineer. Paths: `infra/terraform/**`, `scripts/**`. Main checkout. Human decision (chat, 2026-11-20, the human's words: "bigger ER task"), after the orchestrator's explanation: the ER job holds the whole Phase 4 export in memory, needs about 5.5-7.2 heap bytes per input byte (measured by service-engineer in child JVMs with the task's flags; `docs/agent-runs/phase-15/agent-reports/P15-WO-05-service-engineer.md`), so the 2 GB task (1.5 GB heap at `MaxRAMPercentage=75`) resolves about 30k works and refuses the ~50k-work export (about 403 MB, estimate) with exit 6.

## Do

1. Raise the `entity-resolution` batch task definition (`infra/terraform/modules/runtime/main.tf`, `entity-resolution = { cpu = 512, memory = 2048 }` near line 466) to 1 vCPU / 8 GB (cpu 1024, memory 8192), a valid Fargate combination (cite the ECS task-size doc). The heap follows from `-XX:MaxRAMPercentage=75.0` in `docker/batch/Dockerfile` (about 6 GB), so the services input limit `maxHeap / 8` (`EntityResolutionJob.scala:659-664`) becomes about 770 MB. Only the ER family changes; the loader and embedding worker stay as they are.
2. Update every place that states the old ER size or the 64 MiB input cap: `scripts/README.md` (about line 188), `scripts/run-batch-task.sh` text and its cost line (Fargate ARM $0.03238 per vCPU-hour and $0.00356 per GB-hour, verified 2026-11-20 in `docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md`: 1 vCPU / 8 GB = about $0.061/h), `infra/terraform/README.md` cost table.
3. Tests: the offline Terraform tests assert the new ER size and that the other families are unchanged; fail before, pass after. Re-run fmt, validate, `test-terraform-offline.sh`, `bash -n`, `shellcheck -x`, `scripts/test/run-all.sh`, trivy, in the foreground.
4. Plan effect, offline: say what a later plan would show against a live stack (a task-definition replacement only) and that idle cost is unchanged (the task runs only on demand).

## Do not

No AWS call, no plan or apply against AWS, no sbt. Edit/Write for file edits. Structured report contract.
