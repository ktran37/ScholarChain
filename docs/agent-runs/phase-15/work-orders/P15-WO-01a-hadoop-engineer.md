# P15-WO-01a (hadoop-engineer): repair of the P15-WO-01 review findings

Owner: hadoop-engineer. Paths: `modules/hadoop/**` only. Inputs: `docs/agent-runs/phase-15/reviews/P15-WO-01-code-reviewer.md` (APPROVE WITH CONDITIONS), your report `docs/agent-runs/phase-15/agent-reports/P15-WO-01-hadoop-engineer.md`.

## Do

1. Finding 2 (C2), memory: bound the export's memory so it does not grow with the corpus. For example, validate every stream in a first streaming pass, then write each file in a second streaming pass, with sorted order still guaranteed (if sorting needs the whole stream, use the SequenceFile key order the parts already have, or an external merge; say which and prove the order matches today's). `verifyExportFs` must not hold all files either (compare by streaming or by digest). Output bytes must stay identical to today's. State the remaining heap need, and measure peak heap on the committed samples if you can (for example via a test that runs with a small `-Xmx`). If a bounded design is not possible without an algorithm change, stop and say why.
2. Finding 1 (C1): correct `modules/hadoop/README.md:495-499` and the contract text so it states the real IAM behaviour (the EMR role cannot delete `*.jsonl`; after a failed write the partial objects stay, the step exits 2 with "PARTIAL OUTPUT REMAINS", and recovery is a new `--attempt`, which gives a new run ID and a new export folder, or human cleanup). Make `FakeObjectStoreFs` deny file deletes the way the real policy does (or add a mode for it) and assert that path.
3. Finding 4: register a cleanup target only after `create` returns, so a file created by someone else is never deleted; test it.
4. Finding 7: state in the README contract that the export folder is keyed by (snapshot, runId) only.
5. Finding 8 (optional): make the fake's state per-instance or document the sequential-use limit.
6. Repeat the byte-identity evidence on the repaired code: standalone re-export of `target/local-pipeline/20261120T175603Z/snapshot-local-20261120/run-7a6c2d581998bf286138ebe84007a7e8` into a new scratch folder and `cmp` all five files against `target/local-pipeline/20261120T175603Z/phase4-jsonl/` (the old-code output); paste the result.

## Do not

- No algorithm, stream, counter or run-ID change. No AWS call. No edits outside `modules/hadoop/**`.
- sbt in the foreground only, one plain command per Bash call; `pgrep -f sbt-launch` first. Finish with `sbt check` and paste the real summary.

## Report

The structured contract (STATUS ... NEXT GATE), with the memory design and the item-6 `cmp` output.
