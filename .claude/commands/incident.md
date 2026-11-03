---
description: Route ScholarChain incident diagnosis to incident-responder
argument-hint: <symptom, environment, time window>
---

Route this incident to the `incident-responder` subagent.

Arguments: $ARGUMENTS

Work order must include: symptom, environment, time window, log or alarm references, and the last known-good commit SHA.

Gates:

1. Diagnosis is read-only (logs, read-only AWS inspection, repository reading). Record every command and output in `docs/incidents/**`.
2. Allowed actions: write the incident record, and run `scripts/rollback.sh` or `scripts/smoke-test.sh` only if an approval record covers it.
3. Mandatory human escalation, with the agent stopping first: data deletion or repair, schema changes, security exposure (including any exposed secret), destructive or expensive actions.
4. Root causes are stated as evidenced hypotheses. Code fixes route through the orchestrator to the owning module agent; infrastructure fixes to `infra-engineer`; then `code-reviewer`.

After the run: present the incident record and escalations to the human, and ask `documentation-engineer` to reference it only from recorded evidence.
