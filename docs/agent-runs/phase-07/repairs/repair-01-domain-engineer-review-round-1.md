# Repair 01: domain-engineer, P7-WO-01 review round 1

Routed by the orchestrator on 2026-11-12. Source: `reviews/round-01-p7-wo-01-code-reviewer.md`. Owner: domain-engineer (modules/core/** only). Re-review: code-reviewer.

| Finding | Severity | Routed action |
|---|---|---|
| 1 | MEDIUM | Add per-layout cross-field row checks in core (the one place): recompute COAUTHORED_WITH `:ID` from the row with StableIds; `:START_ID` < `:END_ID` in canonical pair order and no self-loop; `evidencePointer` (or its renamed column) equal to `EdgeSupportRecord.pointer(:ID)`; `windowLabel` matches the window years; first year <= last; representativeWorkIds entries are work IDs. Recompute AUTHORED `:ID` (needs the graph policy as an argument) and PUBLISHED_IN `:ID` |
| 2 | MEDIUM, evidence | Closed by the orchestrator: `verification/p7-wo-00-service-limits.md` addendum. Empty Int/Double, CR/LF inside quotes and exponent form are documented on the openCypher page; LF terminators are documented on the Neptune CSV specification (Gremlin page), so partly evidenced for openCypher. Keep LF. New: the same section says surrounding spaces between delimiters are ignored, so quote any field with leading or trailing whitespace |
| 3 | LOW | One name for the support-pointer property across the CSV layout and the core docs (AnalyticsTablesModel, GraphModel, Validator); choose and justify |
| 4 | LOW | Byte-array `validateFile` overload with a strict UTF-8 decoder (java.nio only) |
| 5 | LOW | Detect duplicate `:ID` values within one file |
| 6 | LOW | Distinct-path rule for load and output entries |
| 7, 8 | LOW | Not this repair: 7 goes to spark-engineer in P7-WO-02; 8 is stated by the orchestrator in P7-WO-06 |
| 9 to 12 | NIT | Fix: trim check for required values; consistent quoted-header handling; precise error path in `authoredRow`; added tests (`1.0E-4`, `-0.0`, Int overflow, AUTHORED and PUBLISHED_IN endpoint negatives). Keeping the Python ID script is not required (Scala cross-checks exist) |
