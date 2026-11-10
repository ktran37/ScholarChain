# D1 repair, domain-engineer (CONDENSED by the orchestrator; AGENT-RAN claims)

STATUS: PARTIAL. D1 fixed in core and verified at module level; full `sbt check` was red at that moment for hadoop-side reasons outside core.

Modified: `modules/core/.../ResolutionModel.scala`, `modules/core/src/test/.../ResolutionContractsSpec.scala`.
Rule: for LINKED, SINGLETON and UNRESOLVED links (skipped for CONFLICTED), `exactIdentifiers` grouped by kind (REPOSITORY_URL excluded as weak) may hold at most one distinct canonical value per kind. DOI exception mirroring entity-resolution `IdRules`: one `10.48550/arxiv.`-prefixed DOI plus one other DOI is allowed. Violation: INCONSISTENT_RECORD at `exactIdentifiers`. New test covers CONFLICTED accepted, the other statuses rejected, single, different kinds, two OPENALEX_AUTHOR rejected, two DOIs rejected unless CONFLICTED, preprint+published accepted, two repository URLs accepted.
Agent-claimed: `core/test` 632 passed; `entityResolution/test` 246 passed; adversarial `ErIdentifierAdversarialSpec` 15/15 after the test-engineer converted the old expectedFail.
Risk: tightening of the `canonical-link-v1` validation contract (wire format unchanged); the preprint prefix constant is duplicated between core and entity-resolution `IdRules`.
Last agent `sbt check` (concurrent with other agents): failures only in hadoop-side `XmlAdversarialSpec` (timeout) and `LocalJobRunnerSpec`. Needs an orchestrator re-run on an idle machine to tell load from regression.
