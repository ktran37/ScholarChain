# entity-resolution-engineer P5-WO-28 report: labeling wording restored (orchestrator saved)

Saved by the orchestrator from the agent's final report, 2026-11-07. The agent could not write this path itself.

STATUS: DONE. Documentation-only. No Scala or build file changed; sbt check not run.

FILES MODIFIED: modules/entity-resolution/README.md
- Line 3: the P5-WO-26 NOTE replaced by a provenance line (restored 2026-11-07 from the human's current instruction text, not recovered from a verified historical file).
- The RESTORE REQUIRED block under "Labeling instructions (for the human reviewer)" replaced by the labeling instruction as one plain paragraph, exact human text.
- "RESTORE REQUIRED" under "Work-version convention" replaced by the work-version convention as one plain paragraph, exact human text.
- No other lines touched.

VALIDATION (orchestrator re-checked 2026-11-07):
- README sha256 BEFORE 3645e540b34f0ba82aae874531ed5635f64155aa65c1e80ed6b74f5617d6e0a6
- README sha256 AFTER 4ee15a5325e3e9ecfb36f5d39765936394f3695994603a95e79c7cf8a98c2e2b (matches the orchestrator's re-hash)
- grep for "RESTORE REQUIRED", "do not label from this section", "RE-CREATED" in modules/entity-resolution/ and docs/entity-resolution.md: no matches.
- review-queue files: nine sha256 values unchanged before and after (the agent's list matches the run-status list).

RISKS / MANUAL ACTION:
- The restored text comes from the work order and the human's instruction, not a verified historical copy. The human must confirm the wording against the adopted 2026-11-06 text.
- The module directory is not under git; the hashes are the only change evidence.
- Line 69 still contains "restored" in an unrelated table cell (queue-directory rollback).
- Not yet reviewed: code-reviewer documentation review of the README is the next gate.
