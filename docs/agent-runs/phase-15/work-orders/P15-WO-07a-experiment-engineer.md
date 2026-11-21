# P15-WO-07a (experiment-engineer): apply the human's decisions to the manifests and scripts

Owner: experiment-engineer. Paths: `experiments/**`, `load-tests/**` only. Offline, no AWS, network or model call; no Scala. Source: `run-status.md` entry "Apply all recommendations" (human, 2026-11-20) and the orchestrator's README check below; your report `agent-reports/P15-WO-07-experiment-engineer.md`.

## Decisions to apply

1. C: embedding workers 0 -> 1 -> 0 (no Terraform change; `max_workers` stays 1). Scale-out and scale-in evidence still from C; throughput and drain time at one worker.
2. Executor: deploy-engineer runs `scripts/deploy.sh` and `scripts/smoke-test.sh` (guard allowlist); the HUMAN runs every `scripts/run-experiment.sh --execute`. Your README gives the exact commands per step.
3. A and B split into stage runs (Hadoop, ER, Spark, loader; or the split you judge cleanest), each its own manifest and `run-experiment.sh` run, each stage's approval record signed by the human after the previous stage finished (no mid-run timer). The stage manifests read the previous stage's run IDs from its committed or recorded output, never from a value typed during a run. README rule "do not tune the implementation during a run and report the result as one experiment": the stages of A (and of B) are ONE experiment, reported together, with no code or configuration change between stages; state this in each manifest.
4. E: the ablation (one fused query per question; graph, vector and fused lists scored separately), keeping the generated answers.
5. D: four levels 1/5/10/20, `maxTotalQueries` 200, `costBoundUsd` 3.00.
6. Demo: a 2-3 h live demo block at the end of the experiment day, recorded and narrated (README D19), then teardown that evening; no 24 h demo day. Reserve 30%.
7. Commit `queryset.json`.
8. Raw output in gitignored `target/experiments/<id>/raw-run-01`; the committed form is the redacted archive.
9. Snapshots A `snapshot-2026-11-20`, B `snapshot-2026-11-25`.

## Orchestrator README check: required adjustments

- R1, README D15 "Experiment package: ... raw metrics": the committed redacted archive must contain EVERY raw metric value; only identifiers (account IDs, ARNs, hostnames, tokens) are redacted, never numbers or timestamps. Record the sha256 of each unredacted raw file in the committed archive. Add a test that the redaction changes no numeric value or timestamp.
- R2, README Phase 16 (retrieval: Recall@K, precision@K, MRR, nDCG for graph-only, vector-only and fused; answer quality: claim support, identifier and numerical accuracy, contradiction rate, abstention quality): the stack is torn down after Phase 15, so E must capture, raw and frozen, everything Phase 16 needs offline: each answer, its explain record, its evidence items, and the per-source retrieval lists. Extend E's question set with a small labelled group (about 5-10) of questions the data cannot support (abstention and unsupported-claim cases); same provenance rules (not from ER data); state the cost.
- R3, README "Demonstration requirements" (shown "without relying only on prerecorded screenshots") items 11-16 and 18-22: write the demo block as an ordered checklist in your README (Neptune graph query, DynamoDB run record, S3 Vectors query returning source pointers, a complete API query, evidence and explain endpoints, one unsupported-claim test, deployed-resource evidence, CloudWatch elasticity dashboard, scale-out and scale-in evidence from C, the F failure and recovery, inventory before and after cleanup), each with its command or console page, the expected result and a time slot. Items 1-10 and 17 are offline and listed separately.
- R4, README "Cleanup requirements": the live-window plan ends with an inventory before cleanup, the signed cleanup, an inventory after, and an explanation of every retained resource; grading evidence (the archive, the inventories) is in the repository before the cleanup runs.

## Keep

Everything else from P15-WO-07: caps, create-only raw writes, checksums, `TEMPORARY FILES REMAIN` scan, `frameworkCounters` not recorded, evidence-lookup write lines in D, the gold-set firewall. Update the tests and mutants for every change (fail-before by mutation for new checks); rerun `experiments/tests/run_tests.sh --mutants` and paste the real output. Vector shares stay A 1,000 + C 300 + F 3 + B 8,600 <= 10,000; the loader change that lets a capped run COMPLETE (P15-WO-15, storage-engineer) is in progress: describe its expected withheld counter in A and B's collectors as "per P15-WO-15", and mark that part BLOCKED-ON EVIDENCE until it lands.

## Do not

No edit outside your paths; no commit; never touch the test marker. If the Stop hook blocks you because another agent's Scala change is pending, run in the foreground `python3 -I /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/f0ab18b3-b94c-4ac6-bfc7-f1f7e7f229c3/scratchpad/wait_gate.py 570` (read-only; repeat up to 8 times) and then stop. Structured report contract.
