# Review of P15-WO-32 and P15-WO-33 (code-reviewer; condensed by the orchestrator)

VERDICT: APPROVE WITH CONDITIONS. No correctness defect blocks A attempt 5. Reviewed against HEAD `1c9c303`, uncommitted tree.

- Committer fix (WO-32) correct: `spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter` (`infra/terraform/modules/workflow/main.tf:485`) is set in the Hadoop configuration overlay, which `getProps` re-applies after resource loads (including the JobConf `mapred-site.xml` reload), so it wins over EMR's site file; executors get the serialized JobConf. Wrapper still has no `<`, `>`, `&`, `$${` (`offline.tftest.hcl:219-225`); new run `offline.tftest.hcl:259-279`; replay list `scripts/test/test-terraform-offline.sh:198-199`. No other EMR-only class evident on the remaining writes.
- WO-33 correct against the real formats: `worker_runs` (`experiments/lib/sc_summarize.py:393-447`) matches `BatchMain.scala:477-503` and `:915-964`, empty-counter runs excluded; `scaling_events` (`:324-379`) regex, window, sort, derived `from`; stored check (`experiments/embedding/backlog.py:184-205`) and `::fail::` (`:176-180`); redaction /3 (`experiments/derive/redact_raw.py:48-53, 82-107`) keeps 13- and 19-digit numbers; `CLUSTER_ID_RE` (`experiments/pipeline/collect_pipeline.py:128`); F (`failure.py:136-152`) needs no manifest change.
- Manifests as stated; record names fit `RECORD_RE` in `stage_run.py`; chain consistent.
- Vector cap confirmed: 1,000 + 0 + 300 + 300 + 3 = 1,603; B's loader cap min(8,600, 8,397) = 8,397; preflight and stage_run refuse anything over 10,000 in any order.
- Ownership and secrets clean; fixtures use placeholders 111122223333 and 123456789012.

Findings: F1 MEDIUM evidence (raw test output and sbt check not shown; condition C1). F2 MEDIUM sequencing (one commit and the Terraform apply before A1-r5; C2). F3 LOW `load-tests/query_load.py:128` calls `scaling_events` without window or baseline (C3; fix outside the A chain). F4 LOW committed rule-/2 copies not re-scanned exhaustively (C4). F5 LOW stored check exits 3 if a writing run's `batch_run` line is lost. F6 LOW undocumented EMR class names and the first live S3A job commit of the old-API committer are not verifiable offline (A3-r5 stderr is the check). F7 INFO `vectorCapShare` text still says 9903.

Conditions: C1 paste raw `experiments/tests/run_tests.sh --mutants`, terraform-test and `sbt check` output before the commit; C2 one commit of all WO-32 and WO-33 paths, then the human's plan and apply, before A1-r5; C3 route the D follow-up to experiment-engineer outside the A chain; C4 orchestrator re-scan of committed rule-/2 copies.

Guard blocks (reported verbatim by the reviewer, not rephrased): several `grep`/`git grep` commands not on the code-reviewer allowlist, and patterns containing a backslash, `$` or a quoted `|`; the reviewer used Read or `git show | grep` instead where allowed.
