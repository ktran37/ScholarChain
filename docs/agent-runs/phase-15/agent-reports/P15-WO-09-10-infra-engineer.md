# P15-WO-09 and P15-WO-10 infra-engineer (condensed excerpt of the final report; full text in the session transcript)

STATUS: DONE (both). No AWS call, no plan or apply, no sbt; Edit/Write only.

## P15-WO-09: entity-resolution task 1 vCPU / 8 GB

- `modules/runtime/main.tf` `batch_sizes`: `entity-resolution = { cpu = 1024, memory = 8192 }` (loader 512/2048 and embedding 256/1024 unchanged); valid Fargate size (https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-tasks-services.html).
- `run-batch-task.sh` dry run prints ER task size, input limit (`maxHeap / 8`, about 780 MB at a 6 GiB heap; estimate) and cost ($0.06086/h + IPv4 $0.005/h = $0.06586/h; about $0.033 at 30 minutes); a tie test binds the constants to Terraform, the Dockerfile's 75% and services `HeapPerInputByte`. `scripts/README.md` and `infra/terraform/README.md` updated (64 MiB text replaced).
- Fail-before: `batch_task_sizes` failed (24 passed, 1 failed) and the script test failed before; both pass after (107 Terraform runs; 102 script checks). Mutants `test-run-batch-task.sh`: 47/47 killed (stale V14 fixed).
- Live-plan effect (by code reading): ER task definition replaced and the batch state machine updated in place; nothing stateful.

## P15-WO-10: EvidenceLookup table and grant

- `modules/dynamodb/main.tf`: `"EvidenceLookup" = { hash = "lookupKey", range = null, ttl = "expiresAt", config_key = "evidenceLookup" }` (physical `scholarchain-course-evidence-lookup`, on-demand, PITR off by the TTL rule).
- `modules/runtime/main.tf`: runtime role statement `EvidenceLookup` with GetItem and PutItem on that ARN only; the general `ReadDynamoDb` excludes it; loader, embedding and ER roles do not name it. Config name passed like `evidenceBundle` (every task env carries the name; only the API role can use it; core ignores the variable until P15-WO-11).
- Fail-before (`fail-before-terraform.sh --only modules/dynamodb --only modules/runtime --split`): the new runs fail on HEAD, pass now. `test-terraform-offline.sh` PASS 111 runs; mock plan create 240 -> 241, `aws_dynamodb_table` 18 -> 19. fmt, validate, `bash -n`, shellcheck, `run-all.sh` 18 files 0 failed, trivy 0.
- Live-plan effect: 1 create (table), 1 IAM update, the 8 image-tag-like entries (5 task definitions replaced, services and the batch state machine updated in place). Teardown destroy count +1.
- Not run: Terraform mutants TX29-TX37 (about 13 minutes, over the 10-minute foreground limit); fail-before covers the same defects.
- One guard block (Write of a helper script into the scratchpad), quoted verbatim in the full report; replaced by a plain command.
- Human decisions: IAM security review of the new grant; accept applying this infra change before the Scala work orders.

## Orchestrator run of the Terraform mutants (2026-11-20)

`bash scripts/test/mutants.sh --log-dir scratchpad/mutants-tf-0910 test-terraform-offline.sh` (background, exit 0): "mutants: 39; killed: 39; problems (survived, not applied, failed baselines): 0". The new mutants TX29-TX37 were all killed (ER size kept at 2 GB; invalid Fargate size; loader resized too; API role may Query the lookup table; general read covers it; loader role gains it; no TTL; wrong config key; wrong partition key).
