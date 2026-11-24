# P17-WO-04 incident-responder: record of the safe incident exercise

File: one record under `docs/incidents/` (status CLOSED), written from archived evidence only; no shell action and no AWS. Common rules: `P17-COMMON-rules.md`.

README "Incident and rollback requirements" asks for at least one safe incident exercise. Phase 15 Experiment F (`experiments/p15-f-failure-recovery/`, `docs/experiments.md` section 2.7, `docs/agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/`) sent a malformed (poison) message to the embedding worker. Record every README field: incident ID, start and end time (UTC), detection source, user-visible impact, trace and run IDs, timeline, root cause, recovery action, data-integrity assessment, follow-up owner, preventive test or control. Say plainly that it was a planned exercise recorded afterwards, and that the record was written on 2026-11-24.

Add a second record for the unplanned B4 Neptune out-of-memory failure (`docs/experiments.md` section 5, `docs/agent-runs/phase-15/verification/b4-diagnose/`, `b4-rerun/`). Mark a field "not recorded" where the evidence does not support it.

## Round 2: exact evidence paths and output names (added by the orchestrator)

Round 1 returned BLOCKED-ON EVIDENCE: this file did not exist yet, and the agent had no Grep or Glob tool. Read these by exact path.

Outputs: `docs/incidents/INC-2026-11-21-embedding-poison-message.md` and `docs/incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md`.

Incident 1 (planned exercise, Experiment F):
- `docs/experiments.md` lines 425-448 (section 2.7), 449-474 (section 3), 544-612 (section 5)
- `docs/agent-runs/phase-15/run-status.md` lines 180-200
- `docs/agent-runs/phase-15/human-gate-experiment-p15-f-failure-recovery.md`
- under `docs/agent-runs/phase-15/verification/experiments/p15-f-failure-recovery/`: `summary.json`, `run-context.json`, `phases.jsonl`, `counters.json`, `runner/run-record.json`, `runner/command.log`, `aws/scaling-activities.json`, `aws/worker-run-summaries.json`, `aws/alarm-history-scholarchain-course-embedding-dlq-not-empty.json`, `aws/alarm-history-scholarchain-course-embedding-start.json`, `aws/alarm-history-scholarchain-course-embedding-queue-empty.json`
- `experiments/p15-f-failure-recovery/manifest.json`

Incident 2 (unplanned, B4 Neptune out of memory):
- `docs/experiments.md` lines 145-227 and 544-727
- `docs/agent-runs/phase-15/run-status.md` lines 278-400 and 406-510
- `docs/agent-runs/phase-15/verification/b4-diagnose/neptune-failure-steps.redacted.json`, `b4-diagnose/batch-task.redacted.json`, `b4-rerun/pass-1-batch-task.redacted.json`, `b4-rerun/pass-2-batch-task.redacted.json`, `b4-rerun/ledger-after-pass-2.redacted.json`
- `docs/agent-runs/phase-15/agent-reports/P15-WO-48-storage-engineer.md`, `P15-WO-50-storage-engineer.md`, `P15-WO-54-storage-engineer.md` (same folder)
