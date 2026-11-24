<!-- Copy of work-orders/prompt.md, unchanged below this line, placed at the path the README names for the phase work order. Copied by the orchestrator on 2026-11-24, after the phase closed. -->

# Phase 6: build the temporal coauthorship graph and run Spark analytics until APPROVE

**STATUS: DRAFT, NOT AUTHORIZED.** Prepared by the orchestrator on 2026-11-10 for human review. Phase 6 runs only after the human records authorization in `docs/agent-runs/phase-06/human-gate-authorize.md` (human-written; agents never write it). Until then nothing below may be executed.

You are the ScholarChain orchestrator in a fresh session. Execute Phase 6: create the implementation, tests, configuration, module documentation and evidence files it needs, and keep them organized. This is an execution request, not a request for another plan.

## Authority and baseline

Read `CLAUDE.md`, `docs/agents.md`, `.claude/agents/spark-engineer.md` and the other role files named in `assignments.md`, the README Phase 6 work order and gate, "Research graph model", "Core data model", "What must be measured" and "Detailed Spark requirements". Read `docs/agent-runs/phase-05/human-gate.md`, `commit.txt`, `handoff-phase6.md` and `evaluation-summary.md`, plus `modules/hadoop/README.md` ("Pre-resolution identity", "Work and mention ID collisions across sources", "Run layout", "JSON-lines export") and `docs/entity-resolution.md` section 6. Check git history and status, the current contracts in `modules/core` and the empty `modules/spark` before changing anything. Accepted commits: Phase 5 `37bf476` and its record `30da482`. Verify them; don't take a hash as proof.

Use the named owner agents through hub-and-spoke routing. Each agent reads its role and edits only its own territory. The orchestrator assembles evidence under `docs/agent-runs/phase-06/`. Reviewers stay read-only and independent. Follow the hooks, and never use Bash or any other tool to get around ownership or protected-evidence rules. Without the applicable explicit approval: no constitutional edits, no dependency-graph changes, no new libraries, no dataset expansion, no cloud mutation, no paid endpoint calls, no staging, no commits.

**No new library is expected.** `spark-core` and `spark-sql` 3.5 are already declared (`Provided`, Scala 3 via `for3Use2_13`), and Parquet ships with Spark SQL. Implement graph algorithms with Spark Dataset/RDD operations, not GraphFrames or GraphX-on-Scala-3 workarounds. If an owner concludes that a library is unavoidable, it returns `BLOCKED-ON EVIDENCE` naming `group:artifact:version` and scope, and independent work continues.

## Inputs (consume through files and core contracts only)

`sparkAnalytics -> core` only. Spark must not import `hadoop` or `entity-resolution` code. It reads their files.

1. **Hadoop run directory** (`<outputRoot>/<snapshot>/<runId>/<export>/part-*`; ignore names starting with `_` or `.`): `selected-works` (one `WorkRecord` per work ID; the authoritative work set), `works` (all-source, endpoint lookup only, never keyed by work ID alone), `mentions`, `author-papers`, `pair-candidates` (`CoauthorPairCandidate` v2, one-based positions), `venues`, `topics`, `institutions` and the run manifest. The equivalent `Phase4JsonlExport` files are allowed for local fixtures.
2. **Entity-resolution run directory** (`resolution-output/run-<runId>`): accepted, rejected, unresolved and conflict decisions, `CanonicalLink` records and the run manifest, for both tasks (researcher identity and work). The reference shapes and volumes come from `run-0109b636da94fba846cb97d3dc893c64`.
3. **Configuration**: core `GraphConfig` (`policyVersion`, `windows`) plus any Spark analytics parameters, which must be a typed core config contract (iterations, seeds, sample sizes, benchmark pairs, path depth bound, partition counts).

## Identity rules (from the Phase 5 handoff; not negotiable)

- Map provisional researcher IDs (`scid-v1:` singleton of one mention) to canonical researcher IDs **only** through `CanonicalLink` records produced from ACCEPTED identity decisions. Do not recluster, re-score or re-decide anything in Spark.
- A mention without an accepted canonical link stays its own singleton researcher node, labelled with its resolution status (`UNLINKED`, `UNRESOLVED`, `CONFLICT`). It is never merged, dropped, or joined to another node to make the metrics look complete.
- Conflict and unresolved records pass through to separate outputs, unchanged.
- The LLM adjudication path is empty and must not be used. The probabilistic path accepts nothing at the shipped thresholds; do not change thresholds in Phase 6.
- Use `selected-works` for one record per work. Never build a map keyed by work ID from the all-source `works` stream.
- Two mentions on one source record never become one researcher (human decision F1). Test that a canonical mapping that would put two positions of one author list on the same researcher is rejected and counted as an integrity violation, not silently consolidated.

## Required jobs (README Phase 6, with ScholarChain specifics)

1. **Canonical researcher and authorship builder.** Researcher, Work, AUTHORED, Topic, Institution and Venue tables, using core `CanonicalResearcher`, `AuthorshipRecord`, `WorkRecord`, `Venue`, `Topic` and `Institution`. Every AUTHORED edge points to existing nodes; dangling references go to a rejected-integrity output with a counter.
2. **Temporal weighted coauthorship graph.** Remap pair candidates to canonical IDs and drop self-pairs created by resolution (count them). Re-canonicalize order with `PairOrder` / `CoauthorEdge.build` (never the throwing constructor on unchecked IDs), aggregate per pair and window, and emit core `CoauthorEdge` with `jointPublicationCount`, `firstCollaborationYear`, `lastCollaborationYear`, sorted `representativeWorkIds` (a bounded list plus a stable pointer to the full support set) and the edge ID from `StableIds`. Works with no year are counted and excluded from windowed outputs, with that limitation stated.
3. **Breadth and team-size statistics** per researcher and window, as core `ResearcherMetrics`. `P_r` comes from authorships, not pairs, so single-author works count. `C_r`, `T_r`, `A_r`, `M_r` (with `maximumTeamWorkIds`) and `W_r` are defined exactly as in the README. Document whether `A_r` and `M_r` count coauthors (`teamSize - 1`) or authors, and use one definition everywhere. No composite score.
4. **Connected components.** Distributed min-label propagation or large-star/small-star, with checkpointing. Output `componentId` and `componentSize`, the fraction of researchers in the largest component and the singleton count.
5. **Paths.** Distributed bounded BFS (frontier joins, depth bound from config) for the configured benchmark researcher pairs. Materialize path evidence with every hop's edge ID, weight, supporting work IDs and years. Estimate per-component average path length or effective diameter from seeded sampled-source BFS, recording the seed and sample size. Never compute all-pairs paths or collect the graph on the driver.
6. **Communities.** Label propagation with a deterministic tie-break, a maximum iteration count and a recorded convergence status. Output membership, community size and cross-community edges.
7. **Bridge measures.** Required: participation coefficient and cross-community degree (exact), plus the number of distinct communities each researcher touches directly. Optional: betweenness approximated from seeded sampled sources, with its parameters and error caveat recorded. Write each measure's definition and limitations next to the output (`bridgeAlgorithm` names the one stored in `ResearcherMetrics.bridgeScore`).
8. **K-core.** Iterative distributed peeling to coreness, tested against hand-checkable graphs.
9. **Temporal analysis.** Recompute the job 3–8 outputs per configured window and report per-window changes in `C_r`, team sizes, component, community and bridge behaviour. State plainly that community IDs are not comparable across windows unless they are matched; match them by member overlap or say that no matching was done.
10. **Semantic-context preparation.** Structured, fact-only summary records (researcher profile, community, collaboration path, representative paper or topic), each built from a versioned deterministic template from computed values and source fields only. No LLM, no invented metrics. Every record carries the IDs and values it states, so Phase 8 (`rag-engineer`) can re-render it.
11. **Export.** Partitioned Parquet for nodes, edges, metrics, components, communities, bridge, coreness, path evidence, semantic summaries, rejected integrity records and uncertainty tables. Load manifests for Neptune, DynamoDB, S3 Vectors and ordinary S3 in a core-defined manifest contract (Phase 7 `storage-engineer` consumes it). Output root is a parameter: local path now, S3 URI later.

## Uncertainty and disclosure (required in outputs and reports)

- A per-researcher, per-window uncertainty table: the number of coauthors and edges whose other endpoint is `UNLINKED`, `UNRESOLVED` or `CONFLICT`, and the share of `C_r` and `W_r` that rests on them.
- Every run manifest and report carries the four handoff disclosures:
  1. Results depend on uncalibrated resolution thresholds.
  2. The unresolved and conflict rates for both tasks, with their denominators.
  3. Graph metrics inherit the uncertainty of entity resolution.
  4. Each metric that depends on accepted links names the partition whose precision supports it.
- The known undercount sources from the Phase 5 false-negative analysis (ACM/IEEE DOI pairs raised as CONFLICT; initials-only names that abstain) are listed as limitations.

## Operational requirements

- Document the partitioning key and every shuffle boundary per job (module README plus a run-time explain-plan capture).
- Nothing collects the full graph, edge set or node set to the driver. Bounded `take` and `count` calls for counters and samples are allowed, and each is listed.
- Checkpoint every iterative algorithm (components, communities, k-core, BFS). Checkpoint directory comes from config.
- Every job emits counters (input, output, dropped by reason) and invariant failures to the run manifest. The run manifest records input run IDs and hashes, config hash, code and rule versions, window set, seeds, output paths and counters (CLAUDE.md rule 3). The same manifest and inputs give logically identical outputs; check this with two runs.

## Verification

1. Hand-checkable fixture graphs, each with an expected-value table in the test: a triangle plus a pendant vertex; two cliques joined by one bridge researcher; a disconnected graph with singletons; a star; a large-team paper (for example 12 authors); a repeated pair across years spanning two windows; a self-pair produced by resolution; an unresolved endpoint; and a work without a year. Cover `C_r`, `W_r`, `T_r`, `A_r`, `M_r`, pair weights, component counts and sizes, path lengths and hops, community behaviour, participation coefficient, cross-community degree and coreness.
2. Local Spark integration test in `local[4]` with `spark.sql.shuffle.partitions` above 1, run end to end on the committed Phase 4 and Phase 5 sample outputs. Regenerate those outputs from the committed sample commands if they are not committed, and record the commands used.
3. `sbt check` on the final tree, raw output saved with exit status, timestamp and tree identity.
4. Report: stage DAG or explain plans, partition counts, shuffle read/write metrics (from a `SparkListener` or the event log), graph counts, component and community counts, metric distributions, path-test results, windows, rejected integrity violations and output paths.
5. **Bounded EMR Spark run.** README requires one. No Terraform environment exists yet (Phases 12 and 14), and `scripts/run-bounded-pipeline.sh` covers the Hadoop step only. Route a dry-run-by-default Spark step extension to `infra-engineer` (P6-WO-06). Execute only if the human writes `docs/agent-runs/phase-06/human-gate-emr-spark-run.md` naming the account, Region, instance bounds, runtime bound and cost bound. Otherwise record it as **NOT RUN, deferred to after Phase 14**, and present it to the human as a gate condition. Never claim it ran.

## Review loop

Submit the complete current diff, the scope, the checklist, test logs, run manifests and known limits to a fresh, independent `code-reviewer`. The reviewer checks correctness of every metric definition, driver collection, shuffle and partition claims, the identity rules above, module boundaries, provenance, determinism and every Phase 6 gate item. Save each report verbatim with its round number.

- Classify every finding with severity, path, owner and the evidence needed to accept it. Route each repair to its owner, save the repair record and its validation, rerun the affected tests and `sbt check`, and ask for a fresh review of the resulting tree.
- Repeat until the current-tree verdict is exactly APPROVE.
- **Schedule guard (submission deadline 2026-11-25):** if round 4 still has open findings, stop and send the human a short escalation listing each open finding with its severity and proposed handling (fix, accept as a condition, defer). Resume only on the human's decision. Never claim APPROVE that was not returned.

When only human decisions, credentials or inaccessible resources remain, finish all independent work, record the blocker as a concrete reviewable request and checkpoint as BLOCKED. Don't busy-loop.

## Closeout

After APPROVE, assemble `orchestrator-summary.md`, ending with a short "For Phase 7" section (what storage may consume, which ID and manifest contracts to trust, what it must not assume; no separate handoff file), and a prepared human-gate worksheet under `drafts/`. Link them to current evidence, residual limits and reproduction commands. Set status to AWAITING HUMAN APPROVAL. Do not start Phase 7 automatically.
