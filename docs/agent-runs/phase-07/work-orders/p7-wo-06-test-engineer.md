# P7-WO-06 work order: test-engineer, cross-module adversarial tests (as sent 2026-11-12)

Saved by the orchestrator (review round 13 finding 6). Owner: test-engineer, tests/adversarial/** test sources only (no tests/adversarial/src/main). No production edits: a production defect is reported with a failing test and its owner.

Context given: the adversarial project sees core, hadoop, entityResolution, sparkAnalytics and storage (including test helpers and the storage in-memory fakes), human-approved test scope. Inputs: prompt.md, assignments.md (row P7-WO-06), run-status.md, the core, Spark and storage reports, reviews rounds 10-12.

Items (numbering as sent; assignments.md lists the same content in a different order):
1. Neptune IDs equal Spark IDs end to end (Spark loader export -> storage loader with fakes); for AUTHORED, (:START_ID, :END_ID, mentionId) equal the Parquet row and :ID equals StableIds.authoredEdgeId with the manifest graph policy (review round 1 finding 8).
2. Every loaded COAUTHORED_WITH edge traces to its supporting works through exactly jointPublicationCount edge-support items.
3. Idempotent reload across modules; changed inputs caught (tampered CSV byte, changed content hash, shifted ID, swapped columns, added part file, _SUCCESS or .crc present).
4. Duplicate vector keys; long text refused in vector metadata; missing and malformed vector metadata.
5. DynamoDB conditional-write behaviour across two loaders (lease contention, graph-writer lease, older run after a newer high-water mark, same-snapshot run).
6. AFFILIATED_WITH: a MENTION_MAPPING edge whose named works position lacks the author ID is caught by Spark's invariant and the loader refuses; a manifest lacking the Work-position invariant text withholds AFFILIATED_WITH.
7. Neptune failure path: FAILED nodes or relationships load leaves the run PARTIAL, resubmitted with RESUME, never active until LOADED.

Rules: adversarial, deterministic, fast; show key tests would fail if the property did not hold (mutations of TEST inputs or assertions only), logs under tests/adversarial/target/p7-wo-06/; Edit and Write only; only sbt user; sbt -batch adversarial/test then sbt -batch check in the background; report the exact pass and fail per test and any production defect with its owner.
