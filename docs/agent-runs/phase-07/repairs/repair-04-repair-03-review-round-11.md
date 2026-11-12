# Repair 04: storage-engineer, repair 03 review round 11

Routed by the orchestrator on 2026-11-12. Source: `reviews/round-11-repair-03-code-reviewer.md`. Human decision: `run-status.md`, "Active-run activation" ("Loader on completion (Recommended)"). Owner: storage-engineer (modules/storage-api/**, modules/storage/**). Part B still not authorized; no library, no build file.

| Item | Action |
|---|---|
| Human "Loader on completion" | When a run reaches COMPLETED (after the report and registry record exist, review round 8 finding 7), write the ArtifactRegistry active-run pointer with an IfVersion conditional replace (IfAbsent the first time). A lost race re-reads the pointer and re-checks the order before retrying; never move the pointer to an older run. Activation must treat a non-empty `refusal` as not registered (round 11 N6) |
| Round 11 N1 | Replace the guard's reference with a loader-maintained high-water mark: the newest run that has started writing the graph, set with IfVersion under the graph-writer lease before any graph write. Refuse a run not newer than the high-water mark. Restate the graph read contract in Tables.scala and NeptuneLoad: the graph serves the latest loaded run; DynamoDB tables and vectors stay filtered by the active run |
| Round 11 N2 | One graph-wide writer lease (single item, IfVersion, owner and expiry) held across the Neptune phase, so two runs never write the graph at once |
| Round 11 N3 | Renew the lease before each Neptune set submit and inside the poll loop, or refuse settings where polling time plus margin is not below `leaseSeconds`; the test at LoadGuardSpec:62-81 must assert that no relationships submit happens after the lease is lost |
| Round 11 N4 | Skip embedding when the vector step is COMPLETED, and embed only after the lease is acquired |
| Round 11 N5 | Retry ledger calls (acquire, renew, release, step record and get) on transient errors with the existing policy |
| Round 11 N6 | ALREADY_LOADED with a failed registration check is reported so the caller (and activation) cannot treat it as registered |
| Round 11 finding 6 omission | Add to the recorded memory bound: CuratedEnrichment reads the whole enrichment export with no `maxFileBytes` check (add the check), and every embedding (dimension x 4 bytes) is held in memory |
| Round 11 LOW notes | Record (no code needed): same-snapshot re-runs are refused permanently (a human-authorized override naming the expected active run ID is a possible later addition); `provenance.sourceVersion` is not cross-checked with `location.snapshot` (add the cross-check if cheap); code version is ignored in ordering (state it); residual 2C (after a human graph repair the ledger says LOADED: human ledger reset, runbook) |

Gate: tests and a killed mutation per behaviour change; fresh `sbt check`; code-reviewer round 12. Then the README gate table is re-judged.
