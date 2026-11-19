# Raw results (append-only)

Each rehearsal session writes one `<UTC>/` directory here (for example `20261119T150000Z/`). The human runs the session; no agent does. The layout is:

```
<UTC>/stage1/                 bin/stage1-apply.sh, bin/stage1-inventory.sh
<UTC>/iam-probe/              bin/stage1-iam-probe.sh
<UTC>/c-backlog/enqueue/      bin/c-enqueue.sh
<UTC>/c-backlog/depth/        bin/c-depth-collector.sh
<UTC>/c-backlog/consumer/     bin/c-standin-consumer.sh
<UTC>/f-poison/run/           bin/f-poison.sh
<UTC>/summary.md              bin/analyse.sh (derived tables, from the files above)
```

Rules (experiment-engineer laws 10 and 11; rail R4):

- A raw file is written once, through the redaction filter (`bin/lib/common.sh`, `emu_redact`), and is never edited, filtered or deleted afterwards. The scripts refuse to reuse an existing directory.
- A failed, partial or 501 run is kept and labelled. It is never dropped.
- Every stage directory has `provenance.json` (commit, script, endpoint, tool versions), `preflight.json`, `counters.json` (`{"totalQueries": 0}`) and `SHA256SUMS`.
- Run `bin/redact-check.sh <UTC>` before a commit. If it reports a finding, that run is not committed, and the finding is reported.
- These are emulator results. None of them is an AWS measurement.
