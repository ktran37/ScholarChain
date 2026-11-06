# domain-engineer report, P4-WO-01 (MatchCandidate contract)

Assembled by the orchestrator from the agent's final message (the guard blocked the agent from writing this path). CONDENSED: the API listing and risks are kept; command output below is the agent's claim, not yet re-run by the orchestrator.

STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P4-WO-01, add `MatchCandidate` to modules/core only.

FILES CREATED: `modules/core/src/test/scala/org/scholarchain/core/MatchCandidateSpec.scala`
FILES MODIFIED (modules/core/src): main `WorkModel.scala`, `Enums.scala`, `StableIds.scala`, `IdFormat.scala` (`mc-v1` hashed + reserved namespace), `SchemaVersions.scala`, `Validator.scala`; test `Fixtures.scala`, `ContractWireSpec.scala`, `ValidationSpec.scala`, `NullPrimitiveSpec.scala`, `CodecSpec.scala`.

COMMANDS RUN (agent's account): `sbt core/test` (1 test-authoring failure, fixed, then pass); `sbt check` (scalafmtCheck failed on 2 files); `sbt core/scalafmtAll`; `sbt check` twice, exit 0; independent Python computation of two golden hashes.

TEST RESULTS (agent's claim): core 560 passed (MatchCandidateSpec 26, ValidationSpec 213, ContractWireSpec 22); build project 81 passed; "Recorded passing gate: .claude/.last-test-run". Fail-before: not run separately (tests cannot compile without the type).

VALIDATION: golden ids `mc-v1:6915a6c333eaf1c8edb9a920dd4b9bcc` (mentions M1,M0, NAME_INITIALS) and `mc-v1:73c8f46adc8b2e3db44d5ead8f9f6e69` (works, DOI_EXACT) match an independent Python computation. Negatives tested: reversed/self pair, nulls via read/write, bad ids, wrong-kind id, id mismatch, blockSize < 2, empty/blank/oversized blockKey, bad blockType, NaN/Inf, blank feature name/version, wrong schema version, unknown kind.

ASSUMPTIONS: constructor skips the order check on null ids so a JSON null yields MISSING_FIELD not NPE; blockType `[A-Z][A-Z0-9_]{0,63}`; blockKey <= 512; features default empty; id = hash32("match-candidate/v1", kind, left, right, blockType) so the same pair under two block types gives two candidates.

RISKS: guard blocked the agent's report write (verbatim: "domain-engineer may not write docs/agent-runs/phase-04/agent-reports/domain-engineer-report.md (outside its owned territory)"), not worked around. `mc-v1` is now a reserved work-id namespace. Constructor/apply/copy throw on reversed or equal pair; use `canonical` or `Contracts.read`.

BLOCKED-ON OWNER / EVIDENCE: none.
NEXT GATE: code-reviewer; hadoop-engineer may consume.

## Public API (package org.scholarchain.core)

```scala
enum MatchCandidateKind { case RESEARCHER_MENTION, WORK; def isValidId(id: String): Boolean }
final case class MatchCandidate(candidateId: String, kind: MatchCandidateKind, leftId: String, rightId: String,
  blockKey: String, blockType: String, blockSize: Int, features: Map[String, Double] = Map.empty,
  featureVersion: String, provenance: Provenance)
object MatchCandidate {
  val MaxBlockKeyLength = 512
  def isValidBlockType(s: String): Boolean
  def canonical(kind: MatchCandidateKind, x: String, y: String, blockKey: String, blockType: String,
    blockSize: Int, features: Map[String, Double], featureVersion: String, provenance: Provenance): Either[Violation, MatchCandidate]
}
StableIds.matchCandidateId(kind, x, y, blockType): Either[Violation, String]
SchemaVersions.MatchCandidate  // "match-candidate-v1"
```
Left/right ids: mention ids for RESEARCHER_MENTION, work ids for WORK. Ordering: UTF-16 `compareTo`, same as `PairOrder`. Field rules are checked by `Contracts.read/write`, not by `canonical`.
