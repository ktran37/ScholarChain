# P15-WO-11 (domain-engineer): config contract and lookup key for the shared evidence lookup

Owner: domain-engineer. Paths: `modules/core/**`. Main checkout. Design: `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md` (binding names).

## Do

1. Add the logical table `EvidenceLookup` with config key `evidenceLookup` to the DynamoDB configuration contract (`modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala`, `DynamoDbConfig.LogicalTableIds` and whatever enumerates "exactly the sixteen tables"), with the validator, schema and examples updated consistently; the count becomes seventeen.
2. Add one stable function in core that computes `lookupKey` from (principal, evidenceId), following the existing `StableIds` conventions (prefix, hash, format check), with contract tests (determinism, distinct principals give distinct keys, format).
3. Contract tests fail before and pass after. If any other module's code or test enumerates the tables and breaks, name each file and its owner under BLOCKED-ON OWNER rather than editing it.

## Do not

No storage, services or infra edits; no AWS call. sbt in the foreground, `pgrep -f sbt-launch` first; finish with `sbt check`. If `sbt check` fails only because another module pins sixteen tables, report it with the exact failing test and owner. Structured report contract.
