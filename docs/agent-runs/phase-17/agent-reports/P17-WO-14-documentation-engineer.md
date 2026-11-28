# P17-WO-14 documentation-engineer report (rounds 1 to 3)

Saved by the orchestrator on 2026-11-28 from the agent's three hand-backs, condensed to the report contract; the exact lines added are in `docs/architecture.md` section 9 and in the diff of the Phase 17 commit.

## Round 1

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P17-WO-14. Add a final section `## 9. Values fixed in code` to `docs/architecture.md` only, one bullet per location, each checked against the code.
FILES CREATED: none
FILES MODIFIED: `docs/architecture.md` (11 lines appended after section 8; no existing section number changed)
COMMANDS RUN: `sed -n` and `grep -n` reads of the 7 listed code locations; the section appended with a heredoc (`cat >> docs/architecture.md`); `git diff --stat` (`docs/architecture.md` +11); a `[ -f ]` check of every relative link (7 OK); `sed -n <line>p` on every cited line. All exit 0.
TEST RESULTS: not run; documentation only, no source or behaviour change.
VALIDATION RESULTS: all 7 relative links resolve; each cited line holds the stated value (`validate_manifest.py:1115` and the rule at `:384`; `ConfigModel.scala:343`; `ModelCallLog.scala:200` with the table version at `:196`; `EmbeddingModels.scala:71-73` with the registry version at `:69`; `HeldOutLlmEvaluationMain.scala:259`; `held_out_env.py:44`; `build_manifest.py:357`). No mention of a grading or checking tool.
Corrections to the orchestrator's reading: the registry IDs are on lines 71 to 73, not 71 only; the Scala entry refuses with exit 3 (`ExitConfig`) before any client is built or key is read when an environment value differs from its `Fixed` list, and the Python script refuses with exit 2 when the frozen config or `course.tfvars` names a different model, so the bullet says this instead of "unless the environment matches the frozen config"; "used for cost estimates" made specific (`estimatedCostUsd` of each logged model call). Not in the work order, so not documented in round 1: `ConfigModel.scala:367` (Voyage default) and `ModelCallLog.scala:217` (Voyage price entry).
ASSUMPTIONS: line numbers are written as text, not `#L` anchors; "Region" capitalised as elsewhere in the docs.
RISKS: the line numbers go stale if those files change. No hook or permission block.
MANUAL ACTION REQUIRED: none; nothing committed.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator link check and evidence review, then code-reviewer and the human gate.

## Round 2 (human: "Yes, add them")

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P17-WO-14 round 2. In section 9 only, extend bullet 2 with the Voyage default model ID and the two default base URLs with their override variables, and bullet 3 with the Voyage price entry.
FILES CREATED: none
FILES MODIFIED: `docs/architecture.md` (bullets 2 and 3 of section 9 replaced in place; no new bullet)
COMMANDS RUN: `sed -n` reads of the round 2 work order, `ConfigModel.scala` lines 350-370 and `ModelCallLog.scala` lines 212-232; the edit of the two bullets; `sed -n '343p;344p;367p;368p'` on `ConfigModel.scala`, `grep -n` for the four override variables, `sed -n '200p;217p'` on `ModelCallLog.scala`; `git diff --stat docs/architecture.md` (11 insertions, section 9 only); a `[ -f ]` check of the two links. All exit 0.
TEST RESULTS: not run; documentation only.
VALIDATION RESULTS: `ConfigModel.scala:343`, `:344`, `:367`, `:368` hold the two model IDs and two base URLs; the scaladoc names `SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID` (line 325), `SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL` (331), `SCHOLARCHAIN_MODELS_VOYAGE_MODEL_ID` (352) and `SCHOLARCHAIN_MODELS_VOYAGE_BASE_URL` (356); `ModelCallLog.scala:200` and `:217` hold the two price entries and `PriceTable.entries = Vector(ClaudeHaiku55, Voyage4Lite)`. Both links resolve. No correction to the work order.
ASSUMPTIONS: "for example through" kept, because the config file can also set each field.
RISKS: line numbers go stale if the files change. No hook or permission block.
MANUAL ACTION REQUIRED: none; nothing committed.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator checks, then code-reviewer and the human gate.

## Round 3 (code-reviewer P17-WO-15 findings F1, F4, F5)

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P17-WO-14 round 3. In section 9 only: F1 qualify the opening sentence and name the Region and the key store constant fixed in code in bullets 5 and 6; F4 correct how a registry entry is chosen; F5 correct "the keys" of the price table.
FILES CREATED: none in the repository (a pre-edit copy for the diff was kept in the session scratch folder).
FILES MODIFIED: `docs/architecture.md` (section 9 only: line 254 and lines 258 to 261; bullets 1 and 2 unchanged)
COMMANDS RUN: reads of the round 3 work order (first without the round 3 section, re-read after the orchestrator added it), the review and the cited code (`EmbeddingModels.scala` 150-264, `ModelCallLog.scala` 236-252, `HeldOutLlmEvaluationMain.scala` 241 and 259-271, `held_out_env.py` 20-25, 43-48 and 80, `build_manifest.py` 330-357); four Edit calls; `diff` of the pre-edit copy (exit 1, files differ as expected); `git diff --stat docs/architecture.md` (section 9 only); link check, 7 of 7 OK; a check that the key store value does not appear in section 9.
TEST RESULTS: not run; documentation only.
VALIDATION RESULTS: `HeldOutLlmEvaluationMain.scala:270` is `Region -> "us-east-1"` in `Fixed`, and line 241 says these are the Phase 15 entity-resolution task's values; `held_out_env.py:45` `REGION`, `:47` `KEY_STORE_NAME` (a constant per header lines 23-24), lines 71-76 refuse a different model or Region; `build_manifest.py:336` and `:356` record the Region in the `p16-evaluation` and `p16-er-held-out` manifests; `EmbeddingModels.scala:174-175` resolve the entry from `models.embeddingModel`, `s3Vectors.dimension` and `s3Vectors.distanceMetric`, and lines 205-264 require the provider to agree; `ModelCallLog.scala:246` finds a price by provider and model ID. No correction to the work order.
ASSUMPTIONS: the key store is named by its constant only; reasons are given only as far as the code and its header state them; "lines 205 to 264" as in the review.
RISKS: line numbers go stale if the files change. No hook or permission block in this round.
MANUAL ACTION REQUIRED: none; nothing committed.
BLOCKED-ON OWNER: none (F2, F3 and F6 were the orchestrator's).
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-read, then the human's Phase 17 gate.
