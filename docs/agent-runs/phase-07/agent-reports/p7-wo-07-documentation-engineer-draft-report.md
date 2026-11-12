# P7-WO-07 documentation-engineer DRAFT report (docs/storage.md)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator notes:
- The draft is a DRAFT; 22 statements are marked PENDING-REPAIR-03 and need an update pass from the repair 03 report.
- The agent's evidence gap "read-only graph credentials and parameterized openCypher queries: no evidence" is answered by code: `modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala:13-62` defines `ParameterizedQuery` (read-only clauses only, no string literals, every value a parameter; the runtime adapter is to connect with read-only credentials). The read-only credentials themselves are Part B and Terraform. To be cited in the update pass.
- Process: one batch of wording fixes to docs/storage.md was made with a python3 script through Bash (the agent's own file; disclosed).

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P7-WO-07 DRAFT. Write docs/storage.md strictly from Phase 7 evidence, with the status line, and mark every statement that depends on repair 03 PENDING-REPAIR-03. Add a short DRAFT note on the new optional config-v1 keys to the README "Configuration" section. Prose only, no sbt.

FILES CREATED: docs/storage.md
FILES MODIFIED: README.md ("Configuration" section only: 9 lines after "The values shown are examples...", above "## Observability requirements"; YAML example unchanged)

SECTIONS AND SOURCES (paths under docs/agent-runs/phase-07/):
- Status line and basis: work-order text verbatim; [05a] p7-wo-05a storage report, [r8] round-08 review, [rep03] repair-03
- 1 Evidence: table of 20 sources
- 2 Purpose and store roles (no OpenSearch, quoting "Skip it (Recommended)"; loaded and not-loaded edge types; module boundary): prompt.md, run-status.md, [01] AUDIT, [05a], [r8]
- 3 Input contract: 3.1 entries by target and format with counts (verification/p7-wo-02b/sample-run-manifests/_load-manifest.json, [02b], [02r2], [05a]); 3.2 part-file selection; 3.3 the 10 CSV headers and file rules ([01], repair-01, [01b], [01c], service-limits addenda 1, 2); 3.4 ID rules and the AFFILIATED_WITH join basis ([01], [01b], [01c], [stepC], run-status)
- 4 S3 key layout ([05a], [01e]; staging key and reports/logs switch-over PENDING)
- 5 Neptune bulk load: format and settings ([05a], [limits]); 5.3 staged-set hash and 5.4 status step PENDING ([r8] findings 1, 2; [rep03]); 5.5 latest run wins (human decision quoted; risks from [r8] finding 3; guard and "older" PENDING); 5.6 AFFILIATED_WITH (WITHHELD removal and invariant-presence check, [r8], [02b], [r10] finding 1; PENDING)
- 6 DynamoDB: tables, keys, access patterns, conditional writes ([05a], [r8]); lease and ConsistentRead PENDING; TTL lazy expiry ([limits] addendum 3); sample 1,946 items in 10 tables (with affiliation-edges PENDING)
- 7 S3 Vectors: five indexes, metadata, long text in S3 ([05a], [r8], [limits] addendum 4, [01e]); embedding-model key and config metric PENDING
- 8 Validation and refusal rules with the mutation testing each ([05a], [r8], repair-01); CONFIGURATION refusals PENDING
- 9 Idempotency (7 points), batch sizes, retry ([05a]); round 8 findings 5, 7, 10 PENDING
- 10 Rejected records and provenance ([05a], [r8]; field list not in evidence, not listed)
- 11 Service limits with AWS URLs (verification/p7-wo-00-service-limits.md, addenda 3, 4)
- 12 Cleanup, human only ([05a], [r8], docs/agents.md)
- 13 Not done yet: Part B SDK adapters (blocked on the four approval records), AWS integration suite (not written; NOT RUN), bounded load test (not run), full-scale memory condition, fakes gaps, Terraform, read-only graph credentials and parameterized queries (no evidence found)
- 14 Reproduction: the report's sbt commands, NOT REPLAYED
- 15 Read-only checks replayed, with outputs
README DRAFT paragraph: from [01e] and [r9]; links docs/storage.md; env variable names only where stated (logsBucket name not stated, not given).

COMMANDS RUN: read-only find/ls/wc/sed/cat/grep on docs/agent-runs/phase-07/** and README.md; jq on the p7-wo-02b manifests; shasum on the p7-wo-02b and p7-wo-02-r2 load manifests; head -1 on the 10 neptune part files and ls -a on AFFILIATED_WITH; grep on core NeptuneCsv.scala and verification/p7-wo-01e/config.diff; git status --short, git diff --stat; python3 -I heredoc with 9 exact-string wording fixes to docs/storage.md; ls link check; header comparison script (first attempt whitespace bug, fixed, 10/10 MATCH). All exit 0.

TEST RESULTS: not run (sbt forbidden; prose only).

VALIDATION RESULTS: all 20 reference definitions resolve; three README links resolve; flagged [0], [error], [pointer] are inside code spans. Replayed: load manifest run-9e35908d2405e70f02d7e11b7fb56137, coauthor-v1, 79 entries, 8 target-format groups match 3.1 and [02b]; run manifest invariantFailures []; load manifest hashes ddf45938... and 50077363... match [02b]; 10/10 CSV headers equal the sample part files. PENDING-REPAIR-03 appears 22 times.

ASSUMPTIONS: (1) vector counts 207 / 66 / 86 / 9 / 0 matched to indexes in the report's listing order (stated in the doc); (2) 22 selected = NEPTUNE CSV, DYNAMODB JSON_LINES, S3_VECTORS JSON_LINES; 57 NOT_SELECTED; (3) README note added below the YAML block; (4) the doc describes Part A as reported and reviewed, not the repair-03 working tree.

RISKS: python3-through-Bash edit of its own file (9 exact-string replacements); repair 03 visibly under way (RunOrder.scala, fixture folder p7-wo-02b/), the draft will go stale when its report lands; section 15's header replay reads gitignored Spark output; no hook or permission block. Discrepancies: repair-03 names its gate "round 9" but round 9 is the P7-WO-01e review (doc avoids the number); [01e] "stricter" regex claim contradicted by [r9] finding 3 (not repeated); no evidence found for read-only graph credentials and parameterized queries (section 13).

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: spark-engineer (optional one-line note in modules/spark/README.md that the Spark sample config needs none of the new keys).
BLOCKED-ON EVIDENCE: the repair 03 report; a fresh storage sbt total; the two sbt reproduction commands not replayed.
NEXT GATE: orchestrator and code-reviewer evidence review; documentation-engineer update pass from the repair 03 report.
```
