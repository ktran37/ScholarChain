STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P13B-B7-FOLLOW-04, items 1-3. (1) Fix R9-01: replace the stale entity-resolution "exits 6 / firewall not available yet / ends FAILED" text with the real firewalled behaviour, update the test and mutant V20, and add `--run-id ^run-[0-9a-f]{32}$` validation for entity-resolution (and say whether the loader's `--run-id` has the same form). (2) Repoint the `prompts/models/models-v2.md` citations to `models-v3.md`. (3) Confirm the entity-resolution role's IAM by reading it. $0, no AWS call, no sbt, observability/main.tf untouched.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-04/ (the whole directory: SHA256SUMS, commands.txt, run-all.out, run-all-logs/ with 17 logs, mutants-scripts.out, mutants-scripts/ with 29 mutant logs, the baseline log and summary.txt, terraform-fmt-check.log, terraform-validate-envs-course.log, shellcheck.log, test-terraform-offline.log, trivy-config.log)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/run-batch-task.sh
  - Header: the stale "today BatchMain exits 6" lines are replaced with the real behaviour. It says adjudication is firewalled (HELD_OUT gold pairs are skipped and never sent to a model). The call budget is `min(100, --max-pairs)`, with up to 2048 output tokens per call. `--run-id` is the Hadoop run whose `curated/hadoop/<S>/<R>/phase4-jsonl/` export is read. An absent or mismatching export, or a firewall that does not load, gives exit 6 with nothing written and no model call. Output is create-only under `curated/entity-resolution/<S>/<erRunId>/`, with `manifest.json` last. The loader's `<R>` is the Spark run.
  - New constants: `ER_POLICY_MAX_CALLS=100`, `ER_DEFAULT_MAX_PAIRS=100`, `ER_MAX_OUTPUT_TOKENS=2048`.
  - `check_family_args`: `--run-id` is now `{"req":true,"run":true}` for both families. A new `$badrun` check refuses any value that does not match `^run-[0-9a-f]{32}$`, with the message "--run-id must be a run ID matching ^run-[0-9a-f]{32}$". The message never contains the value.
  - Dry run: for entity-resolution it now prints the line `ER call budget   : at most <N> Anthropic adjudication calls (min(100 llm.maxCalls, --max-pairs <P>)), each with up to 2048 output tokens: at most <N*2048> output tokens`, plus a note with the behaviour described above.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/test-run-batch-task.sh
  - Every fixture `--run-id` is now a valid run ID. The stale "exits 6" assertions are removed.
  - New checks: the exact ER note; the call budget at `--max-pairs` absent, 1, 99, 100, 101 and 10000; and that neither dry run says "not available yet" or "ends FAILED" and the loader dry run shows no ER text.
  - 18 new run-ID refusals (9 forms x 2 families): `r`, 31 and 33 hex digits, upper-case hex, a non-hex letter, another prefix, bare hex, a leading space, a trailing `/x`. A further check confirms the value is not echoed.
  - The two former `--run-id` identifier tests now test `--snapshot`.
  - Result: 71 checks before, 90 now.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/mutants.sh: V20 is retargeted to the new `if [[ "$FAMILY" == "entity-resolution" ]]; then` block. New mutants: V28-V32 for the run-ID rule and V33-V37 for the dry-run note and budget. The header is updated.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/README.md (run-batch-task.sh "Family arguments" bullet): the real behaviour, the run-ID rule, and an output-only cost line.
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/README.md:
  - In the "Batch image, worker program and job entry points" row, the stale clause is replaced with the real behaviour, the run-ID rule and the unchanged role.
  - In the rows around 90, 93 (two occurrences) and 94, `models-v2.md` is now `models-v3.md`.
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/main.tf: line 264, comment only, v2 to v3.
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/variables.tf: line 155, the `max_workers` description only, v2 to v3.
- infra/terraform/modules/observability/main.tf was not touched.

COMMANDS RUN (each one plain command; exit status):
- `bash scripts/test/test-run-batch-task.sh`: 0 ("PASS: 90 checks (scripts/run-batch-task.sh; offline, fakes only)")
- `terraform -chdir=infra/terraform fmt -check -recursive` to terraform-fmt-check.log: 0 (empty)
- `terraform -chdir=infra/terraform/envs/course validate -no-color` to terraform-validate-envs-course.log: 0 ("Success! The configuration is valid.")
- `shellcheck -x` on the 3 changed scripts: 0, no output. Run once with absolute paths and once from the repo root into shellcheck.log.
- `bash -n` on scripts/run-batch-task.sh, scripts/test/test-run-batch-task.sh and scripts/test/mutants.sh, one call per file: 0 each.
- `bash scripts/test/test-terraform-offline.sh` to test-terraform-offline.log: 0 ("PASS: 97 terraform test runs (mock provider ... no AWS call)")
- `bash scripts/test/run-all.sh scripts/test/evidence/p13b-b7-follow-04/run-all-logs` to run-all.out: 0 (17 files PASS, "script test files failed: 0")
- `trivy config --exit-code 1 --skip-check-update infra/terraform` to trivy-config.log: 0 (every file "0", clean)
- `bash scripts/test/mutants.sh --log-dir scripts/test/evidence/p13b-b7-follow-04/mutants-scripts test-run-batch-task.sh` to mutants-scripts.out: 0 ("mutants: 29; killed: 29; problems (survived, not applied, failed baselines): 0")
- Account-ID grep over the evidence directory: 0. Matches: 111122223333 (documentation example), 127311923021 (the test-archive-evidence.sh fixture), and one 12-digit run inside a sha256 string in run-all-logs/test-deploy.log:38. No real account ID.
- `find scripts/test/evidence/p13b-b7-follow-04 -type f ! -name SHA256SUMS -exec shasum -a 256 {} + > .../SHA256SUMS`: 0. Then `shasum -a 256 -c .../SHA256SUMS`: 0, every line (55 files) OK.
- Read-only inspection (grep, sed -n, cat, ls, tail, head): 0, except one grep denied by the classifier (see RISKS).

TEST RESULTS:
- test-run-batch-task.sh: PASS, 90 checks. Example of the new dry-run budget check: "ER call budget   : at most 100 Anthropic adjudication calls (min(100 llm.maxCalls, --max-pairs 101)), each with up to 2048 output tokens: at most 204800 output tokens".
- run-all: 17/17 PASS (archive-evidence 24, check 34, cleanup 39, common 76, deploy 88, doc-citations 3, package 28, plan 41, rollback 61, run-batch-task 90, run-experiment 33, smoke-test 80, terraform-offline 97, bounded-pipeline-workflow 31, bounded-pipeline 36, bounded-spark 59, timeout-cleanup).
- Mutants: 29/29 killed, covering V9-V37 of test-run-batch-task.sh.
  - V20: "FAIL: expected 'entity-resolution (P13B-B6-ER-01): firewalled adjudication ...'".
  - V28 (no run-ID check), V29 (upper-case hex), V30 (pattern not anchored at the end; killed by the 33-digit case), V31 (ER `--run-id` back to identifier), V32 (loader `--run-id` back to identifier).
  - V33 (the stale note comes back), V34 (budget not capped at 100), V35 (budget ignores a smaller `--max-pairs`), V36 (wrong default), V37 (1024 instead of 2048).
- sbt: not run, as the work order forbids. My changes are shell scripts, tests, READMEs, one Terraform comment and one variable description. No Scala and no services-tested file is touched; the only infra file a services test reads, observability/main.tf, is not edited.

VALIDATION RESULTS:
- fmt clean, validate passes, shellcheck clean, `bash -n` clean on each file, trivy config clean (exit 0), SHA256SUMS verifies.
- Plan delta: none. The Terraform edits are a comment and a variable `description`; neither is stored in state. No terraform plan against AWS was run.
- Cost change: $0 (no resource change).
- Destroyed or replaced resources: none.

Item 1, the loader question: the loader's `--run-id` has the same form. `LoaderFamily` resolves it through storage-api `S3Layout.sparkRun`, and the ER job through `S3Layout.curatedHadoopTable`. Both go through the private `run(id)`, which is `IdFormat.isRunId` (`"run-"` plus `^[0-9a-f]{32}$`, core IdFormat.scala:231 and 296). Any other value makes BatchMain return exit 3 (CONFIG), but only after the task has started. That is why I applied the check to both families, as the order allows when the forms match.

Item 3, the IAM check (read only, no change): the entity-resolution role in /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/modules/runtime/main.tf matches the B6-ER-01 IAM list, with one note on Bedrock.

| B6-ER-01 list | Role | Match |
|---|---|---|
| s3:GetObject on curated/hadoop/* and curated/entity-resolution/* | `s3_get["entity-resolution"]`, lines 244-247, "GetObjects" statement at :346 | yes |
| s3:PutObject on curated/entity-resolution/* | `s3_put`, line 259, :347 | yes |
| s3:ListBucket on those two prefixes | `s3_list`, lines 278-280; ListBucket on the curated bucket with `s3:prefix` StringLike, :348-354 | yes |
| secretsmanager:GetSecretValue on the Anthropic key only | `role_secrets["entity-resolution"] = ["anthropic"]`, line 207; "ReadAdjudicationSecret", :318 | yes |
| bedrock:InvokeModel only for the bedrock provider | the shared `bedrock_statement` (:218-223, appended at :320) grants `bedrock:InvokeModel` and `bedrock:InvokeModelWithResponseStream` on the named models only, when `enable_bedrock_invoke` is true (`course.tfvars:62` = false, so it is absent in course) | see note |
| No DynamoDB, S3 Vectors, SQS, Neptune | none in the role | yes |

- The Bedrock note: the role has one action the list does not name (InvokeModelWithResponseStream). It is turned on by the Terraform flag, not by `llmProvider`, and it is inactive in course. I left it unchanged because the order expects no change and narrowing a shared statement is a security change.
- No KMS action is in the list or the role. No module defines `aws_kms_key` or `kms_key_id`.
- The data-lake curated bucket policy denies writes only on `curated/embeddings/*` for non-loader principals, so it does not affect ER.

Evidence sha256 (repo-relative):
- 1b9cd0e2f82a5b1293e54d30e7a74e0f51ad739eafe530860d094cc94a87bb04  scripts/test/evidence/p13b-b7-follow-04/SHA256SUMS
- 49a057edb5165d38ee89b337b7af5b06c5eb3ed661495c8416d6f32f0570a5ff  commands.txt
- 5addeccac0e238780dc9137b3f7c5558ef051d37662a9d8f79d192e99285e185  run-all.out
- b6bcd86d12878c1a28d698947f787e41f6416005f397d86e8ae17244eaa0825f  mutants-scripts.out (identical to mutants-scripts/summary.txt)
- ed67f52fadec3f67209eb46f1eaa3d6a0611648a33c36239c65d58f3d59684aa  test-terraform-offline.log
- f7997225125835fdd14060ac776d273f394b874f9a481b9e2122c83dc8adc5c1  terraform-validate-envs-course.log
- e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  terraform-fmt-check.log (empty)
- e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  shellcheck.log (empty)
- d6d1e502680b2ceda73f02dea92fca87b78dff8693fb24dd7db5af9e22cb8c79  trivy-config.log
- Every other file (run-all-logs/*, mutants-scripts/*) is listed in SHA256SUMS.

ASSUMPTIONS:
1. Sources for the stated facts:
   - The call budget of 100 is `llm.maxCalls`: 100 in both shipped policies (researcher-identity-policy-2.json:48, work-policy-2.json:38), and `ResolveEntry` takes the minimum (ResolveEntry.scala:109).
   - The 2048 output tokens per call is `AdjudicationRequests.DefaultMaxOutputTokens` (rag AdjudicationRequests.scala:40). models-v3 confirms that the deployed 16000 cap does not lift it.
   - The phase4-jsonl path and the exit-6 cases come from EntityResolutionJob.scala and the B6-ER-01 report.
2. The cost line in the READMEs is a calculation, not a measurement, and covers output tokens only: 100 x 2048 x $0.50/M = $0.10 at the `model-price-table/2` Haiku output price (models-v3). Input tokens and HTTP retries are not bounded there, and I did not verify whether ER adds StructuredCall reattempts.
3. The task size of 0.5 vCPU / 2 GB is taken from runtime/main.tf:459.
4. models-v3 holds every fact the repointed rows cite: R5-09 concurrency, `model-price-table/2` with Haiku $0.50 / $2.50 and voyage-4-lite $0.02, and the section "Deployed token cap and timeout" with 16000 / 120000, $0.010 and $0.090. Only the file name changed.

RISKS:
- Permission denial, quoted verbatim. My command was `grep -n -E "entity|entity_resolution|curated/hadoop|curated/entity-resolution|role_secrets|bedrock|ListBucket" .../modules/runtime/main.tf`. It contained the substring "secret" (in "role_secrets"), which breaks the host rule; that was my error. The denial: "Permission for this action was denied by the Claude Code auto mode classifier. Reason: [Destructive or Unwanted Actions]. If you have other tasks that don't depend on this action, continue working on those. ..." I did not retry it in Bash; I read the file with the Read tool instead. No guard-hook block occurred. No other Bash command contained "secret", "credentials" or ".key".
- Behaviour change for the loader as well: a loader `--run-id` that is not `run-<32 lowercase hex>` is now refused before any AWS call. BatchMain would have exited 3 after starting anyway. A record written for such a command would no longer match, but none exists for a live run. Valid commands keep the same command and command-sha256.
- Bedrock: `InvokeModelWithResponseStream` is broader than the B6 list (see item 3). It is inactive in course.
- Unchanged residual: nothing stages the `phase4-jsonl` export yet (R9-05, UNASSIGNED), so a live ER run today ends REFUSED (exit 6). The READMEs say so.
- Minor stale text I saw and did not change: infra/terraform/README.md around line 356 (step 7) still lists "loader, embedding, entity-resolution" as one-off families, although embedding is refused.
- No IAM, KMS, network or resource change.

MANUAL ACTION REQUIRED: none for this order. At the Part B gate, the human decides whether the shared Bedrock statement should be narrowed (an infra-engineer change on request).

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none. A fresh `sbt check` of record for the combined tree stays with the orchestrator and gate, as in R9.

NEXT GATE: the code-reviewer re-checks P13B-R9-01 (these changes and the evidence), then B8, the final `sbt check` of record, and the Part B human gate. I do not pass my own gate.
