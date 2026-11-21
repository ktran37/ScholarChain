# P15-WO-16 (infra-engineer): run-day inputs for the experiments (Spark step keys, staging steps, API header helper)

Owner: infra-engineer. Paths: `infra/terraform/**`, `scripts/**`. Offline: no AWS call, no apply, no plan against the account. Source: `agent-reports/P15-WO-07-experiment-engineer.md` (BLOCKED-ON OWNER infra-engineer), human decision "Apply all recommendations" (2026-11-20): C stays at `max_workers = 1` (no change); the human runs every `run-experiment.sh --execute`.

## Do

1. Confirm or define the Spark step inputs the A and B stage runs need: the `AnalyticsRunner` flags (including the Hadoop output format), and the S3 keys under `bounded-run/course/inputs/` for the Spark configuration documents and the Spark assembly jar (experiment-engineer proposed `config/application.conf`, `config/spark-analytics.conf`, `jars/scholarchain-spark-assembly.jar`). Point to the code or script that fixes each value; if a value is not fixed anywhere, define it in the script that consumes it, with a test.
2. Document, in `scripts/README.md`, the ordered staging steps before Experiment A: both DBLP prefixes with `stage-dblp-prefix.sh`, the jars, DTD, bootstrap, samples and configuration documents, each with its command, the record it needs, and how to verify it read-only.
3. Optional: a script that writes the API Authorization header file (mode 600, outside the repository) the way `smoke-test.sh` obtains the token, printing no token value, for experiments D and E (`SC_API_AUTH_HEADER_FILE`).
4. Report whether `scripts/run-experiment.sh` needs any change for stage runs whose command reads a previous stage's recorded run ID from a file (it should not; say so with the line that shows it).

## Do not

No apply, no account call, no change to `max_workers`. Run the offline checks you ran in P15-WO-06 and P15-WO-09/10 (terraform fmt/validate/test, `scripts/test/run-all.sh`, shellcheck, trivy) and paste real output. No Scala. If the Stop hook blocks you because another agent's Scala change is pending, run in the foreground `python3 -I /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/f0ab18b3-b94c-4ac6-bfc7-f1f7e7f229c3/scratchpad/wait_gate.py 570` (read-only; repeat up to 8 times) and then stop. Structured report contract.
