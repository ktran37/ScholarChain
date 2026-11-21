# P15-WO-06 (infra-engineer): Phase 15 infrastructure, build pass (replaces the blocked P15-WO-02 attempt)

Owner: infra-engineer. Paths: `infra/terraform/**`, `scripts/**`. Work in the MAIN checkout `/Users/ktran/Downloads/cs441/ScholarChain` (not a worktree: the guard treats `.claude/worktrees/**` as constitutional). Phase prompt: `docs/agent-runs/phase-15/prompt.md`.

## Inputs

- `docs/agent-runs/phase-15/work-orders/P15-WO-02-infra-engineer.md` (the original items 1-6; still binding).
- `docs/agent-runs/phase-15/agent-reports/P15-WO-02-infra-engineer-attempt-1.md`: your own design from attempt 1. Build it as designed unless reading the code shows a defect; say so if you change it.
- `docs/agent-runs/phase-15/agent-reports/P15-WO-01-hadoop-engineer.md`, section "Contract for P15-WO-06".

## Do

1. Build P15-WO-02 items 1, 2 and 4 from your attempt-1 design (capacity modes; `scripts/stage-dblp-prefix.sh` plus `--dblp-object`/`--dblp-sha256` in `run-bounded-pipeline.sh`; the Phase 14 follow-ups including `ScholarChainPlanReadS3Vectors`, README deploy-order step 2, region-SCP cause, `credential_process` profile, `deploy.sh` smoke options, `archive-evidence.sh` fixes). Item 3 needs no change. Put the item-5 price table into `infra/terraform/README.md` with each figure marked record or UNVERIFIED, with its URL.
2. Wire the WO-01 contract into BOTH engines that run the Hadoop step (`scripts/run-bounded-pipeline.sh` direct and `--engine workflow`, and the workflow input validation if needed): add `--export-jsonl-root s3://<curated bucket>/curated/hadoop` to the driver arguments; check `WORKFLOW_MAX_ARGS` and the state machine's `$args` bound accept them; confirm the EMR role's `curated/hadoop/*` grants by reading `infra/terraform/modules/workflow/main.tf:160-218`; record the expected export URI and, after the step, the four `jsonl ... lines= sha256=` lines from the step log in `run-summary.json` if the script already reads step output (otherwise say where an experiment collector finds them). Make sure the snapshot validation in the scripts accepts `snapshot-YYYY-MM-DD` and is no looser than `^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$`.
3. Client heap: the export holds four streams in the step's client JVM on the master (WO-01 risk 1; unmeasured; estimate about 135 MB of files at 10k works, about 670 MB at 50k). Make the step's client heap a bounded, recorded setting (for example `HADOOP_CLIENT_OPTS=-Xmx<n>` in the constant step script, or the documented EMR way; cite the doc) with a default you justify from the instance type's memory, and say whether it can differ between A and B without an apply.
4. Update `scripts/README.md:169` and `scripts/run-batch-task.sh` text that still says nothing stages `phase4-jsonl`.
5. Tests for every behaviour change (fail before, pass after; your attempt-1 scratch copy at `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/f0ab18b3-b94c-4ac6-bfc7-f1f7e7f229c3/scratchpad/pre` is the pre-change tree). Run `terraform fmt -check -recursive`, `terraform validate` (offline init), the offline `terraform test` suites you touched, `bash -n`, `shellcheck -x`, `scripts/test/run-all.sh`, and trivy on `infra/terraform`, in the foreground, with real output.

## Do not

- No `terraform apply`, `destroy`, or `plan` against AWS; no deploy; no AWS call; no credentials. No edits outside `infra/terraform/**` and `scripts/**`. Do NOT run sbt (another agent will). If a guard rule blocks a command because of words inside file text (attempt 1: a python heredoc matched the Terraform rule), use the Edit or Write tool for file edits; never reword a shell command to get past a block, and quote any block verbatim.

## Report

The structured contract (STATUS ... NEXT GATE), the list of changed files, and a short "Human decisions needed" section (for example: the IAM policy for security review; the step timeouts before B; the zero-target Spot fleet risk).
