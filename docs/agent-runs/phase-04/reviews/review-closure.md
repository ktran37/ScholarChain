# code-reviewer closure review (edits after review-final.md)

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-05. Read-only review; the reviewer ran no sbt and read the orchestrator's log `verification/final2-orchestrator-sbt-check.txt` (sha256 5e6bf2be864421e8bac58e06063fb5adf995ef5e15806e11d1217ce2d2a61cf3). Several `git`/`grep` calls were blocked by the reviewer allowlist and not worked around.

## Verdicts

(a) Code quality: **APPROVE WITH CONDITIONS**. (b) Gate acceptance: **REJECT**, solely because the human-written approval record does not exist.

## Findings

- F1 HIGH, CONFIRMED, gate blocker: `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` is absent (`ls` exit 1). The draft is not a record; the reviewer did NOT compare any record to the coordinate because none exists.
- F2 MEDIUM, README claims needed evidence. Orchestrator evidence (ORCH-RAN, after the review): `git ls-files | grep -iE "pair-cand|pair_cand|candidates"` returns nothing (no tracked pair output); `git grep -l authorPosition` outside core/hadoop/tests/docs returns nothing, and no match in entity-resolution, spark, storage, storage-api, rag, services; v1 refusal comes from `Validator.scala:117` (`UNSUPPORTED_SCHEMA_VERSION`), tested in `PairPositionSpec`. Claim about external consumers stays hedged ("not verified outside the repo").
- F3 LOW, CONFIRMED: `TeamLogic.scala:208` (`m.ordinal + 1`) and `LocalJobRunnerSpec.scala:138` still use raw `+ 1`, while the `AuthorPosition` scaladoc says joins must use the helper and the README says "join via ordinal + 1". Numerically correct; the convention text is inconsistent. OPEN, optional: hadoop-engineer uses the helper, or the docs say `+ 1` is acceptable.
- F4 LOW, CONFIRMED: `AuthorPosition.fromOrdinal` also rejects `Int.MaxValue`; scaladoc omits it. OPEN, cosmetic (domain-engineer).
- Item 1 (`LocalJobRunnerSpec` tests 1, 3): CONFIRMED meaningful; expected counters match the log's sample-run counters; non-empty checks precede equality. Minor: test 2 position check uses `.toMap` (a duplicate key could mask rows); not part of this change.
- Item 2 (`DefectsSpec` BOM): CONFIRMED adequate; consistent with `BoundedLineInputFormat` and the README. Does not cover a BOM at a later split start (not claimed).
- Item 3 (`AuthorPosition` + spec): CONFIRMED correct. Scaladoc edits in `CollaborationModel.scala` and `WorkModel.scala` not read in detail by the reviewer (PLAUSIBLE).
- Item 6 (ownership): edits routed to owners with Write/Edit; the orchestrator ran `sbt scalafmtAll` once on `modules/core` (format only; mention in the commit message).
- Reviewer asked who edited `build.sbt` / `project/Dependencies.scala` and when: both are uncommitted, mtime 2026-11-05 23:07, no commit since Phase 03; authorship is not provable from git (the earlier summary attributes it to the Codex session).
