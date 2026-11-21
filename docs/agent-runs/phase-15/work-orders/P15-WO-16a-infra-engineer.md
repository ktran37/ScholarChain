# P15-WO-16a (infra-engineer): repairs from the run-day scripts review

Owner: infra-engineer. Paths: `infra/terraform/**`, `scripts/**`. Offline: no AWS call, no plan against the account, no apply. Input: `docs/agent-runs/phase-15/reviews/P15-WO-07-16-code-reviewer.md` findings 2b, 12 and the INFO on step timeouts; evidence item "execution_timeout_seconds".

## Do

1. Finding 2b: every staging upload in `scripts/README.md` "Staging before Experiment A" uses `--checksum-algorithm SHA256`; `run-bounded-pipeline.sh` reads each input's `ChecksumSHA256` with `head-object --checksum-mode ENABLED` (read-only) and records it in `run-summary.json` as `inputs.checksumsSha256`, a map from S3 key to the base64 value (experiment-engineer compares this field across stages, P15-WO-07b); an input without a SHA-256 checksum is refused with `--execute`. Optionally the pipeline record may carry expected values; your call, say which.
2. Finding 12: `archive-evidence.sh` refuses `target/experiments/**/raw-run-*` with a message naming `experiments/derive/redact_raw.py` (experiment raw output is redacted only there), instead of a second implementation of the same rules; keep the 12-digit metric test meaningful for the paths it still archives.
3. Step timeouts: report the state machine's `execution_timeout_seconds` and the course Hadoop (900 s) and Spark (840 s) step timeouts against `--max-minutes 60`; state whether B at 50k is likely to hit them, by reading (no change to `course.tfvars` now: B's timeouts are re-set from A's measured durations before B's record, a human decision already listed).
4. Staging step 7 waits for P15-WO-17 (spark-engineer, cloud configuration documents); leave it pointing at the fixtures, marked "replaced by P15-WO-17 before A3".

Use Edit or Write for file changes (not Bash), per the review's recommendation. Run the offline checks (fmt, validate, offline Terraform tests, `scripts/test/run-all.sh`, shellcheck, trivy, mutants for new checks with fail-before) and paste real output. No Scala.

## Do not

No apply, no account call. If the Stop hook blocks you because another agent's Scala change is pending, run in the foreground `python3 -I /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/f0ab18b3-b94c-4ac6-bfc7-f1f7e7f229c3/scratchpad/wait_gate.py 570` (read-only; repeat up to 8 times) and then stop. Structured report contract.
