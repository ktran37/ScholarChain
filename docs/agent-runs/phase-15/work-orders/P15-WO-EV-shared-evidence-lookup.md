# Shared evidence lookup: design shared by P15-WO-10, P15-WO-11, P15-WO-04a item 6 and P15-WO-05a item 4

Human decision (chat, 2026-11-20, the human's words: "Shared lookup table"), after P15-WO-05 found that `GET /v1/evidence/{evidenceId}` reads only the per-task `EvidenceIndex` (`ReadServices.scala:81-105`) and no shared record is keyed by evidence ID (`docs/agent-runs/phase-15/agent-reports/P15-WO-05-service-engineer.md`, `reviews/P15-WO-05-code-reviewer.md`).

One fixed design, so the four owners agree without calling each other:

- Logical table `EvidenceLookup`; config key `evidenceLookup` (the same pattern as `EvidenceBundle` / `evidenceBundle`, `infra/terraform/modules/dynamodb/main.tf:30`).
- Partition key `lookupKey` (string) = a stable hash of (caller principal, evidenceId), computed by one function in `modules/core` (domain-engineer) so the writer and the reader cannot disagree; no sort key.
- Attributes: `bundleId` (the `EvidenceBundle` key, `eb-...`), `expiresAt` (epoch seconds, DynamoDB TTL attribute), `schemaVersion`.
- TTL: at least the job TTL (`jobTtlSeconds`), so a lookup lives as long as the job it belongs to.
- Write rule: IfAbsentOrEqual(bundleId): one evidence ID under one principal maps to one bundle.
- Disposable: yes (operational, like the job tables); the bundle itself stays in `EvidenceBundle`.
- Access: the API task role gets GetItem and PutItem on this table only; no other role gets access.
- Billing: on-demand, like the other tables; PITR off (disposable, TTL table), matching the existing rule "PITR on tables without TTL".

**Amendment 1 (human, chat, 2026-11-20: "Fix and 1 demo day"; source: `reviews/P15-WO-EV-code-reviewer.md` finding 1).** The write rule above is replaced by: absent -> write (`Created`); stored `bundleId` equal -> nothing written (`Unchanged`); stored `expiresAt` strictly less than the new item's `expiresAt` (this includes an expired item that DynamoDB has not yet deleted) -> the item is replaced (`Replaced`); otherwise -> `ConditionFailed` (kept). One atomic conditional put, so concurrent writers converge on the longest-lived bundle. Authorization is unchanged (the key fixes the principal; every read still checks bundle -> query -> job -> principal). Implemented as P15-WO-13 (storage-engineer: a new `PutCondition` in storage-api, the DynamoDB adapter, the fake store) then P15-WO-14 (service-engineer: the writer, the services memory store and tests); one `sbt check` by the orchestrator after both.

Order: P15-WO-10 (infra, no Scala) -> P15-WO-11 (domain, core config + key function) -> P15-WO-04a item 6 (storage-api schema and registry) -> P15-WO-05a item 4 (services write and read). Each owner checks that the names above match exactly; a mismatch is BLOCKED-ON EVIDENCE naming this file.
