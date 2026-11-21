# P15-WO-06b (infra-engineer): close the P15-WO-06a re-review findings R1-R5

Owner: infra-engineer. Paths: `infra/terraform/**`, `scripts/**`. Main checkout. Input: `docs/agent-runs/phase-15/reviews/P15-WO-06-code-reviewer.md`, section "Re-review of P15-WO-06a".

Queued: runs while no Scala change is pending in the checkout (after the WO-01a/04/05 chain or between its steps), because the SubagentStop hook checks the whole tree.

## Do

1. R1: write every attempt claim also to one fixed ledger path in the repository (for example `build/bounded-run-report/claims/<env>/<snapshot>/attempt-<n>.json`), whatever `--report-dir` is, and scan that ledger; refuse a relative `--report-dir`; test both. This removes condition C4.
2. R2: tests for the direct engine's claim write, its `.engine == "direct"` filter, and its declared-heap fields, each failing if that line is removed (show it: run the test against a copy only if the guard allows it in your territory; otherwise argue by code).
3. R3: record an own earlier completed upload honestly (for example `already-present` with a note that this invocation wrote nothing and the object's checksum equals the record), without claiming who wrote it.
4. R4: test a malformed non-composite checksum value. R5: correct the header line about timeouts.
5. Spill directory (from P15-WO-01a, `docs/agent-runs/phase-15/agent-reports/P15-WO-01-hadoop-engineer.md`, last section): the export now spills sort runs to `scholarchain.jsonl-export.spill-dir` (default `java.io.tmpdir`), about 105 MB at 50k works (estimate). Check how the Hadoop step passes configuration to `PipelineDriver` (read `modules/hadoop/**` read-only) and, if the EMR primary's `/tmp` may be small, set the key to a directory on the instance data volume (cite the EMR doc for the volume layout of m6g.xlarge); record it like the heap. If it cannot be passed without a Hadoop change, say so and do nothing.
6. Re-run fmt, validate, `test-terraform-offline.sh`, `bash -n`, `shellcheck -x`, `scripts/test/run-all.sh`, trivy, in the foreground.

## Do not

No AWS call, no plan or apply, no sbt. Edit/Write for file edits. End with the structured report contract.
