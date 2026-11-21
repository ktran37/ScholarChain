# P15-WO-10 (infra-engineer): DynamoDB table and grants for the shared evidence lookup

Owner: infra-engineer. Paths: `infra/terraform/**`, `scripts/**`. Main checkout. Design: `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md` (binding names).

## Do

1. Add the `EvidenceLookup` table to `modules/dynamodb` (hash `lookupKey`, no range, TTL `expiresAt`, config key `evidenceLookup`, on-demand, the module's encryption and tags; PITR per the module's existing TTL rule).
2. Grant the API task role GetItem and PutItem on that table only; no other role (loader, ER, embedding worker, read-only role beyond its existing describe-level read) gains access. Pass the physical name into the API task configuration the same way as `evidenceBundle`.
3. Teardown: the table is disposable and destroyed by `cleanup.sh` like the job tables; confirm the destroy count the human will see changes by the right number, and update any counted expectation in scripts and tests.
4. Tests: offline Terraform tests for the table attributes, the grant scope (API role only, two actions, this ARN), and the config wiring; fail before, pass after. Re-run fmt, validate, `test-terraform-offline.sh`, `bash -n`, `shellcheck -x`, `scripts/test/run-all.sh`, trivy, foreground.
5. Cost: on-demand with no traffic is $0; a write and a read per answered query at $0.625 / $0.125 per million (verified 2026-11-20).

## Do not

No AWS call, plan or apply against AWS; no sbt; no change outside the two paths. This is an IAM change: list it under "Human decisions needed" for the human's security review. Structured report contract.
