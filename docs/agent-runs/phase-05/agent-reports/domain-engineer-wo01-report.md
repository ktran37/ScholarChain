# P5-WO-01 domain-engineer report (CONDENSED by the orchestrator from the agent's final message; AGENT-RAN claims)

STATUS: PARTIAL (core green; full `sbt check` failed on an entity-resolution file outside core)

Created: `modules/core/.../ExactIdentifiers.scala`, `ResolutionModel.scala`, test `ResolutionContractsSpec.scala` (26 tests).
Modified (additive): `IdFormat.scala` (`rd-v1`, `cl-v1` reserved namespaces), `StableIds.scala` (`resolutionDecisionId`, `canonicalLinkId`), `SchemaVersions.scala` (`ResolutionDecision`, `CanonicalLink`, `resolution`, `allKnown`; `all` unchanged so Phase 4 run IDs are unaffected), `Validator.scala`.

Agent-claimed results (not yet orchestrator-verified):
- H1 verified on current code: DoiSpec 15 passed.
- `sbt core/test`: 631 passed. `sbt hadoop/test`: 219 passed.
- `sbt check`: exit 1 at `entityResolution / Compile / scalafmtCheck` (`val given` in entity-resolution `review/SourceRecords.scala:235`, `given` is a Scala 3 keyword). That file belongs to the in-progress P5-WO-02 and is not core's.

Audit: `MatchOutcome` already has ACCEPTED/REJECTED/UNRESOLVED/CONFLICT. `MatchDecision` v1 cannot express task, missing evidence, path or thresholds, so new types were added and v1 left intact (pinned by a test). Human-label record deliberately NOT in core (belongs to entity-resolution).

New API: `ResolutionTask`, `ResolutionPath`, `FeatureStatus`, `LinkStatus`, `IdentifierNamespace`, `IdentifierKind`, `ExactIdentifier` + `ExactIdentifiers.parse`, `DecisionEvidence` (present/missing), `DecisionThresholds`, `ResolutionDecision` (`resolution-decision-v1`), `CanonicalLink` (`canonical-link-v1`). Validator rules include: missing evidence cannot carry a value; PROBABILISTIC needs score+thresholds with outcome in band (CONFLICT allowed at any score); LLM path needs model+prompt versions; a DOI on a researcher link is rejected (H5). Repository URL canonicalisation is intentionally non-destructive.

Risk: guard blocked an `ls` of the agent role directory (read-only); the agent stopped that path.
BLOCKED-ON OWNER: entity-resolution-engineer (rename `given` variable).
