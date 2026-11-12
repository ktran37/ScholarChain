Phase 06: temporal coauthorship graph and Spark analytics

Implements the README Phase 6 work order in modules/spark (jobs 1-11:
canonical tables, temporal weighted coauthorship graph, P/C/T/A/M/W
metrics, components, bounded BFS paths and distance estimates,
communities, bridge measures, k-core, temporal analysis, fact-only
semantic summaries, partitioned Parquet export, pass-through of
unresolved and conflict records, run and load manifests), with the
supporting core contracts in modules/core.

- Adversarial Spark suite under tests/adversarial (test-scope
  adversarial -> sparkAnalytics edge, human-approved).
- Dry-run-by-default bounded EMR Spark script (not run).
- docs/graph-analytics.md; docs/entity-resolution.md updated.
- Evidence in docs/agent-runs/phase-06: work orders, agent reports,
  repairs R1-R13, review rounds 1-4 (round 4: APPROVE), gate logs
  with tree identity and a determinism double run, and the human gate
  (ACCEPT WITH CONDITIONS).

sbt check: EXIT 0 (core 769, hadoop 682, entityResolution 292,
sparkAnalytics 67, adversarial 912, meta-build 83).
Bounded EMR Spark run: NOT RUN, deferred until Phase 11 (human decision).


