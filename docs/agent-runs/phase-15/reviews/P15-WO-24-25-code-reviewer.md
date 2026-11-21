# Review of P15-WO-24 (Spark runtime on EMR, submitter trust) and P15-WO-25 (A attempt-3 chain) (condensed by the orchestrator, 2026-11-21)

Verdict: APPROVE WITH CONDITIONS. No code defect blocks the commit.

Verified by reading: the Spark wrapper checks all three sha256 values (exit 3) before the app-jar copy, `tar` and spark-submit (`modules/workflow/main.tf:473-501`; asserted by tftest and the rendered-wrapper test with fakes); no shell injection (constant wrapper text, quoted positional parameters; Validate requires three `^[0-9a-f]{64}$` strings when runSpark, `main.tf:574,580`); Args order maps $1-$6 (`main.tf:719`); step timeout 840, kill-after 120, ActionOnFailure, command-runner, class, jar, sparkArgs, task and execution bounds unchanged; s3a settings (S3A for `s3://`, instance profile, regional endpoint, markers kept, bucket probe 0), dynamic allocation with shuffle tracking, shuffle service off, maxAppAttempts 1; committer deletes inside `emr_delete`; runtime keys under `emr_ro`; `run-bounded-pipeline.sh` refuses malformed (no AWS call), unset (`--execute`) and mismatching (before start-execution) values and records them; submitter trust names one role, no root, no MFA, no wildcard, ecs-tasks / SendMessage-only / 3600 s unchanged; key names agree across Terraform, the script and `stage_run.py` (`SPARK_RUNTIME_PREFIX`); r3 manifests differ from canonical only in the allowed fields; the r3 chain is accepted if everything is ONE commit before the plan and the apply happens before A1-r3.

Conditions and findings:
1. MEDIUM, C1 evidence: the infra-engineer's raw test output and the raw experiment test output. Met by the orchestrator: `verification/test-logs/p15-wo-24-*` (check.sh all steps PASSED, 115 runs; fail-before 3 runs; workflow script tests fail before, 107 checks after; pipeline tests 71), `p15-wo-25-experiment-tests.log` (141 tests OK, 64/64 mutants), and after P15-WO-24a `p15-wo-24a-*` (119 runs; 7 FAILS-BEFORE).
2. MEDIUM, C2: S3A HEADs missing keys and S3 returns 403 without `s3:ListBucket`; the EMR role's ListBucket had an `s3:prefix` condition a HEAD does not carry (`main.tf:254-260`). Human decision "yes": an unconditioned ListBucket on the four project buckets (P15-WO-24a).
3. MEDIUM, C3: the $0 local probe before the commit. Met (exit 0 with `--hadoop-format jsonl`; no Scala linkage error).
4. LOW-MEDIUM: the 840 s step bound now also covers copying about 0.7 GB, `tar`, the Spark jar upload to HDFS and the YARN AM start; a timeout is a possible A3-r3/B3 failure mode (information).
5. LOW: `stage_run.py` accepts at least one runtime key by prefix and checks the script text for `spark-runtime/` (`:320-335, 437-447`); the live path checks all three files; follow-up.
6. LOW: the expected sha256 values come only from the `SC_*_SHA256` environment; the human should write them into the A3-r3 pipeline record.
7. LOW: README commands: the probe's `| tee` hides the exit code; check 2 prints nothing on failure; Maven `.sha1` is weak (HTTPS; gpg optional).
8. LOW, C4: the submitter ARN assumed no IAM path; the human's `get-role` showed `role/managed/AccountFullAccessRole`; fixed in P15-WO-24a.

Plan expectation: the P15-WO-24/24a changes are in-place updates only; a plan at the new commit also replaces the 5 task definitions (image tag) and updates what references them; accept only those. Knock-on: ER and loader records come from `next_record.py` after the deploy; C's draft must be redrafted at the new git-sha.

Reviewer guard blocks (not rephrased): two `grep` forms with `\|` were refused for code-reviewer as compound commands; the reviewer used the Read tool and a plain grep.
