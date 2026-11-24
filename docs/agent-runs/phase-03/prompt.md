<!-- Copy of work-orders/prompt.md, unchanged below this line, placed at the path the README names for the phase work order. Copied by the orchestrator on 2026-11-24, after the phase closed. -->

# Phase 03 work order: define contracts, configuration, and dataset manifests

Source: README.md, "Phase 3: define contracts, configuration, and dataset manifests" (lines 1051-1105). Recorded verbatim by the orchestrator.

Note on this directory: `docs/agent-runs/phase-03/` already holds the amendment A (version ledger split) ratification evidence, committed as `a7c24ad`. This work order is the project Phase 3 that amendment A was a prerequisite for. Both sets of files live here.

Purpose: freeze the shared data and wire contracts before distributed jobs and services depend on them.

```text
Use the dataset-engineer and domain-engineer, in separate delegated work orders, to create the ScholarChain data contracts and dataset manifest.

Dataset-engineer work:
- Create datasets/dataset-manifest.yaml for DBLP and every selected enrichment dataset.
- Include source, license, snapshot, format, size estimate, S3 prefixes, checksums, subset rule, schema, linkage keys, update method, limitations, privacy notes, and validation commands.
- Create bounded download and sample-generation scripts under datasets/scripts.
- Create representative legal sample files under datasets/samples, small enough for the repository.
- Create schema notes under datasets/schemas.
- Scripts must be idempotent and must not download a full corpus by default.

Domain-engineer work:
- Create immutable Scala domain records for WorkRecord, AuthorMention, CanonicalResearcher, AuthorshipRecord, PublicationTeam, CoauthorPairCandidate, CoauthorEdge, ResearcherMetrics, Venue, Institution, Topic, Provenance, MatchDecision, GraphNode, GraphEdge, EvidenceItem, EvidenceBundle, QueryPlan, AnswerClaim, and AnswerResponse.
- Define stable researcher, work, edge, evidence, and run ID functions.
- Define enums for source type, match outcome, evidence type, collaboration metric, query operation, and verification status.
- Define a configuration loader using environment variables plus versioned HOCON or YAML files. Do not hardcode bucket names, endpoints, thresholds, model IDs, AWS account IDs, graph windows, or bridge-algorithm parameters.
- Create serialization and schema-version tests.
- Freeze representative JSON wire examples in contract tests.
- Add validation that rejects missing provenance, invalid confidence ranges, unsupported schema versions, malformed stable IDs, invalid undirected pair ordering, and time windows where start year exceeds end year.

Run sbt check.
Report sample serialized records, stable ID formulas, pair canonicalization rule, configuration precedence, schema versions, and known unresolved dataset questions.
```

Required stable ID principles (README):

```text
work ID: namespace plus authoritative source ID when available
researcher ID: canonical external identifier when validated, otherwise a versioned ScholarChain identity ID
coauthor edge ID: hash of canonical ordered researcher IDs plus graph-window and policy version
chunk or profile ID: hash of entity ID, source version, document type, ordinal when needed, and text hash
graph edge ID: hash of edge type, canonical endpoints, policy version, and source evidence
run ID: timestamp-independent unique identifier stored with an immutable run manifest
```

Gate (README):

- Every record has provenance.
- Wire-format contract tests pass.
- Dataset manifest validation passes.
- Sample scripts do not silently fetch large files.
- Pair ordering and time-window tests pass.
- The reviewer verifies that no dataset license, identifier, or source is invented.

## Orchestrator routing notes (not part of the README work order)

- Two separate delegated work orders, to disjoint owners: `dataset-engineer` (`datasets/**`) and `domain-engineer` (`modules/core/**`).
- Pre-flight finding: the configuration loader needs a HOCON or YAML parsing library. None is in the version ledger (`project/Versions.scala`) or declared in `build.sbt`. Under ratified amendment A, a new library needs a human-written approval record `docs/agent-runs/phase-03/human-gate-library-<constant>.md` before `dependency-updater` adds the constant and `build-engineer` declares the coordinate. No such record exists at the start of this phase. The file-reading part of the loader is therefore deferred; the rest of the work order is not blocked.
- Pre-flight finding: `datasets/.cache/` exists untracked at the start of the phase (about 1.3 MB: dblp, orcid, crossref, openalex sample material with `.provenance.json` files dated 2026-11-04). It is not in `.gitignore`. Its origin is not recorded in `docs/agent-runs/`.
