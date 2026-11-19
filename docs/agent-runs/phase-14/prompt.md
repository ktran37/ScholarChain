## Phase 14: apply and deploy through human approval

Purpose:

Create the approved cloud environment and deploy the validated application.

Why:

Authoring infrastructure and operating infrastructure are separate duties. The deployment agent executes approved machinery and reports reality; it does not improvise unreviewed resources.

Before starting:

- Human verifies the Terraform plan checksum.
- Human confirms the target AWS account and Region.
- Human confirms cost bounds.
- Human confirms no unexplained destroy or replacement.
- Human approves the documented deployment command and approved Terraform apply path.

Use this work order after approval:

```text
Use the deploy-engineer agent to deploy the exact approved ScholarChain commit and Terraform plan to the approved course environment.

Requirements:
- Refuse a dirty working tree.
- Record commit SHA, plan checksum, target account, Region, and environment.
- Execute only approved source-controlled deployment scripts.
- Do not edit Terraform, scripts, or application source.
- Wait for service stabilization with a bounded timeout.
- Verify deployed image digests and task revisions.
- Run smoke-test.sh.
- On failure, collect evidence and follow the approved rollback policy.
- Do not perform destructive data repair.
- Return a deployment report with outputs, health status, smoke results, revisions, alarms, and any rollback action.
```

Gate:

- Services are healthy and ready.
- Deployed image digests match the commit.
- Smoke query returns an evidence-backed response using bounded fixtures or loaded sample data.
- No critical alarm remains active.
- Deployment report is archived.


---

## Phase 14 record: inputs, acceptance tests and work orders issued

Phase number: 14. The text above is README.md lines 2004-2047, copied verbatim (sha256 of that block `62163c3c813322f775f7fbf2339013d136d348915d136706074badb3acc957dd`, also in `work-orders/prompt.md`).

Inputs: the accepted Phase 13b state (Part B commit `c6668b9`, hash record `8e3e748`); the Phase 12 Terraform and Phase 13 scripts; the human's AWS account (masked `********8009`, Region us-east-1) and approval records `human-gate-deploy-*.md` and `human-gate-batch-loader-a*.md` in this folder; the committed Phase 7 sample Spark run (`modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137/`) as the loaded sample data.

Acceptance tests: the five Gate items above, checked in `human-gate.md` against `test-report.md`, `review-report.md` and the deployment report `reports/deployments/phase-14-course-2026-11-19.md`.

Repair work orders issued during the phase (full text under `work-orders/`):

| Work order | Owner | Purpose |
|---|---|---|
| P14-WO-01 | infra-engineer | loader task role may write `rag/semantic-context/*` (repair-01) |
| P14-WO-02 | rag-engineer | planner prompt v2, `ModelFailureLog` (repair-02) |
| P14-WO-03 | service-engineer | failure-log line on the service log; contract pin (repair-02) |
| P14-WO-04 | rag-engineer | synthesis prompt v8 (repair-02) |
| P14-WO-05a / 05b | service-engineer / test-engineer | synthesis v8 pins (repair-02) |
| P14-WO-06 | documentation-engineer | prompt ids in `docs/rest-api.md`, `docs/runtime-agents.md` (repair-02) |
| P14-WO-07 | infra-engineer | smoke test accepts the documented 202 mode `"asynchronous"` (repair-03) |
| P14-WO-08 / 08a | deploy-engineer | deployment report and release record; corrections |
