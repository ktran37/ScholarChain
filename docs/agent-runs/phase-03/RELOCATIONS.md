# Phase 03 relocations and record types

Written by the orchestrator on 2026-11-05. Not a human gate, ratification or approval record.

Historical documents in this folder (agent reports, reviews, `verification/verification.md`, the decisions record) were **not** rewritten in the second reorganisation described below. Where they name a file by its old bare name or path, use the table here to find it.

## 1. Where things moved

Everything below is untracked, so a plain `mv` was used (no git history to preserve). Nothing was deleted, overwritten or edited in content, apart from the link and path updates listed in section 3.

| Old path (relative to `docs/agent-runs/phase-03/`) | New path | When |
|---|---|---|
| `build-engineer-report.md`, `dataset-engineer-report.md`, `dataset-engineer-rework-1-report.md`, `domain-engineer-report.md`, `domain-engineer-rework-1-report.md`, `domain-engineer-rework-2-report.md` | `agent-reports/<same name>` | First reorganisation |
| `review-phase3-round1.md`, `review-phase3-round2.md`, `review-phase3-round3.md` | `reviews/<same name>` | First reorganisation |
| `prompt.md` | `work-orders/prompt.md` | Second reorganisation |
| `decisions-round2-orchestrator-record.md` | `decisions/decisions-round2-orchestrator-record.md` | Second |
| `verification.md` | `verification/verification.md` | Second |
| `hocon-evidence/` (README, seven logs) | `verification/hocon-evidence/` | Second |
| (new) | `verification/final-gate/` (clean-copy gate and validator logs) | Second |
| (new) | `verification/ror/` (ROR correction: spec record, review record, raw logs) | Third update, after the ROR change |
| (new) | `verification/final-gate-2/`, `verification/web-check/`, `verification/cache-inventory/`, `verification/security-check/`, `handoff/` | Fourth update, after the human's decisions of 2026-11-05 |
| (new) | `INDEX.md`, `RELOCATIONS.md` | |

## 2. What deliberately did not move, and why

| Path | Reason |
|---|---|
| `ratification.md`, `commit.txt`, `human-gate-library-typesafeConfig.md` | Human-owned names (`ratification*.md`, `commit.txt`, `human-gate*.md`). Kept at their existing paths with contents unchanged. |
| `amendment-A-readme-rows.md`, `amendment-A-role-patch.patch`, `amendment-A.sha256`, `probe-amendment-A3.sh`, `probe-amendment-A3.log`, `review.md`, `factory-engineer-report.md`, `documentation-engineer-report.md` | Committed in `a7c24ad`. `docs/agents.md` (a constitutional file; only `factory-engineer` may change it, with ratification) cites several of them by path and sha256. Moving them would break those references. They form the "Amendment A (historical)" group in `INDEX.md`, by listing, not by folder. |
| `gate-assessment-evidence/` | Not created by this session's orchestrator or agents (files dated 2026-11-05 12:40 to 12:41, predating the reorganisation). It belongs to whoever ran it; left in place and linked from `INDEX.md`. |
| `orchestrator-summary.md`, `INDEX.md` | Entry points; stay at the top. |

## 3. Link and path edits made (the only content changes)

First reorganisation (earlier today): the **bare filenames** of the six agent reports and three round reviews were rewritten to `agent-reports/<name>` and `reviews/<name>` inside `orchestrator-summary.md`, `verification.md`, `decisions-round2-orchestrator-record.md`, and the agent-report and review files themselves. That did alter path strings inside those older documents (not their findings, numbers or quotations). The pre-edit text is not preserved except for the summary.

Second reorganisation: path and filename references to the moved files were updated **only** in `orchestrator-summary.md`, `INDEX.md` and `verification/hocon-evidence/README.md` (its two relative links, now `../../`). The pre-edit summary is saved outside the repository in the session scratchpad (`orchestrator-summary.before-relocation.md`, not committed).

## 4. Record types

| Type | Files | Meaning |
|---|---|---|
| Raw machine output (verbatim) | every `*.log`, `gate-assessment-evidence/*.log` and `web-check.json`, `probe-amendment-A3.log` | Unedited tool output. `verification/final-gate/*.log` are straight copies of the run output (the clean-copy log is the harness's `clean-check.log`). `web-check.py` and `probe-amendment-A3.sh` are scripts, not output |
| Assembled from an agent's final report ("kept in substance, layout adjusted", not byte-verbatim) | `agent-reports/*`, `reviews/review-phase3-round1.md` to `-round3.md` | The orchestrator assembled these from the agents' hand-back reports and added marked orchestrator notes. `reviews/review-phase3-round2.md` was additionally re-laid out into tables and sections on 2026-11-05 at the human's request; findings and wording were kept |
| **Condensed from the session transcript** | `verification/hocon-evidence/README.md` (the HOCON-addendum agent and reviewer reports); `verification/ror/README.md` (the ROR agent and reviewer reports); `verification/ror/ror-official-spec.md` (a web-fetch subagent's report, not a raw page capture) | Those hand-back reports were never saved as files. The README is a condensed account, not a verbatim copy |
| Orchestrator-authored | `orchestrator-summary.md`, `INDEX.md`, `RELOCATIONS.md`, `verification/verification.md` (pasted raw output plus commentary), `decisions/decisions-round2-orchestrator-record.md` (the human's answers D1 to D4 as recorded by the orchestrator) | The orchestrator's own words |
| **Raw captures** (verbatim downloads with sha256) | `verification/ror/raw-capture/raw files`, `verification/web-check/raw/*`, `verification/security-check/` (OSV, POM, metadata) | Unedited downloads; the READMEs beside them are orchestrator-authored comparisons |
| Orchestrator-authored inventories and notices | `verification/cache-inventory/*`, `handoff/later-phase-notices.md` | The orchestrator's own words. The notices file was written with the Write tool under the human's one-off exception after the guard blocked the Bash form (see the file's header); that exception is not a precedent |
| Human-written | `ratification.md`, `human-gate-library-typesafeConfig.md`, `commit.txt` | Never written or edited by an agent |
| Committed amendment A reports | `review.md`, `factory-engineer-report.md`, `documentation-engineer-report.md`, `amendment-A-*` | History from before Phase 3 work started |
