# P17-WO-03 documentation-engineer: threat model, runbook, API reference

Files: `docs/threat-model.md`, `docs/runbook.md`, `docs/api-reference.md`. Common rules: `P17-COMMON-rules.md`.

- `docs/threat-model.md`: assets, trust boundaries (diagram), and for each of prompt injection, data poisoning, credential exposure, over-permission, denial of service, destructive commands and provenance tampering: the attack, the control (code or Terraform link), the test that shows it (spec file), and the residual risk. Include the guard's known gaps from `docs/agents.md`, stated plainly.
- `docs/runbook.md`: deployment (bootstrap, package, plan, approval record, human apply, smoke test), smoke tests, common failures (from the archived Phase 14 and 15 failures, with the real symptom and fix), rollback, incident escalation, token rotation, and cleanup with the README "Cleanup requirements" list (each resource class; inventories before and after and where they are archived, or "not recorded"; every retained resource and why; the planned cleanup date or state). Commands are those of `scripts/README.md`.
- `docs/api-reference.md`: one compact route reference: method, path, auth, headers, request and response fields, status codes, error model, pagination, idempotency, one example each taken from tests, fixtures or archived smoke evidence. Link `docs/rest-api.md` for depth.
