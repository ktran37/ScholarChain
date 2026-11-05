# Phase 03 evidence index (navigation entry point)

Written by the orchestrator, 2026-11-05. Start with [orchestrator-summary.md](orchestrator-summary.md) (gate summary, verification results, decisions, staging list). [RELOCATIONS.md](RELOCATIONS.md) maps old file names to the paths below and says which records are verbatim, assembled or condensed.

Final decision: [ACCEPTED gate record](human-gate.md), written by Codex under explicit
user delegation on 2026-11-05. It supersedes pending-decision labels below and in the
earlier summary; the gate identifies which checks were performed by Codex.

## 1. Phase 3 (contracts, configuration, dataset manifests)

| Group | Where | What it holds |
|---|---|---|
| Entry points | [orchestrator-summary.md](orchestrator-summary.md), this file, [RELOCATIONS.md](RELOCATIONS.md) | Orchestrator-authored |
| Work order | [work-orders/prompt.md](work-orders/prompt.md) | The verbatim work order, ID principles, gate, routing notes |
| Decisions | [decisions/decisions-round2-orchestrator-record.md](decisions/decisions-round2-orchestrator-record.md) | D1 to D4, recorded by the orchestrator (not a human-written record) |
| Agent reports | [agent-reports/](agent-reports/) | build-engineer; dataset-engineer (+ rework 1); domain-engineer (+ rework 1, 2). Assembled from the agents' final reports |
| Reviewer reports | [reviews/](reviews/) | `code-reviewer` rounds 1 to 3: [round 1](reviews/review-phase3-round1.md), [round 2](reviews/review-phase3-round2.md), [round 3](reviews/review-phase3-round3.md) |
| Verification | [verification/verification.md](verification/verification.md) | Orchestrator command output for the main Phase 3 work, sections 1 to 10 |
| Verification, final gate | [verification/final-gate/](verification/final-gate/) | Raw logs: clean-copy `sbt check` and the dataset validator with XML checks, run after the reorganisation |
| Verification, HOCON addendum | [verification/hocon-evidence/](verification/hocon-evidence/README.md) | Raw `sbt check` and mutation logs; **condensed** record of the HOCON agent and reviewer reports; N7 residual risk; process deviations |
| Verification, ROR correction | [verification/ror/](verification/ror/README.md) | Two rounds. `ror-official-spec.md` (**condensed** from a web-fetch, not a raw capture), the review records (**condensed** from the reviewer reports), raw `sbt check`, clean-copy, validator and mutation logs |
| Verification, ROR first-hand sources | [verification/ror/raw-capture/](verification/ror/raw-capture/README.md) | **Raw, unedited** downloads of ROR's identifier pages and generator source with sha256 (the two 132 KB HTML pages stay local and are not staged), and the orchestrator's comparison with the condensed report |
| Verification, final round | [verification/final-gate-2/](verification/final-gate-2/) | Raw logs of the last gate: working-tree and clean-copy `sbt check`, dataset validator (`--xml-checks`, `--self-test`), plus the agents' own logs |
| Verification, `Contracts.parse` null probe | [verification/parse-null-probe/](verification/parse-null-probe/agent-probe-contracts-parse-nulls.log) | The domain-engineer's executed probe of 19 null-field cases (raw log) and its `sbt check` after the scaladoc fix. Evidence for the pending decision on `Contracts.parse` |
| Verification, licence sources | [verification/web-check/](verification/web-check/README.md) | **Raw** captures of the DBLP, OpenAlex, ORCID and Crossref licence pages (`raw/`, sha256 in `capture-index.tsv`) and the orchestrator's comparison with the manifest. Only `openalex-LICENSE.txt` and the Figshare JSON are staged; the seven large HTML pages stay local (not staged). The README has your spot-check table (**pending**) |
| Verification, cache inventory | [verification/cache-inventory/](verification/cache-inventory/README.md) | Read-only origin inventory of `datasets/.cache/` (68 files); the finding that the validator's ORCID XSD check reads the cache |
| Verification, security evidence | [verification/security-check/](verification/security-check/README.md) | **Raw** OSV query, POM and Maven metadata for `com.typesafe:config:1.4.9`, with the limits of that evidence |
| Hand-off notices | [handoff/later-phase-notices.md](handoff/later-phase-notices.md) | Owner-by-owner notices, compatibility policy and deferred follow-ups; records the one-off Write exception |
| Gate assessment (not created by the orchestrator) | [gate-assessment-evidence/](gate-assessment-evidence/) | `manifest-check.log`, `sbt-check.log`, `web-check.json`, `web-check.py`. Left in place, linked here |

Outside this folder (HOCON addendum and ROR correction): [reports/dependency-updates/typesafe-config-1.4.9.md](../../../reports/dependency-updates/typesafe-config-1.4.9.md), [project/Dependencies.scala](../../../project/Dependencies.scala), [IdFormat.scala](../../../modules/core/src/main/scala/org/scholarchain/core/IdFormat.scala) (ROR rule, lines 58-60, 170, ~235-262), [RorIdSpec.scala](../../../modules/core/src/test/scala/org/scholarchain/core/RorIdSpec.scala), [README.md](../../../README.md) (line 2318 ROR placeholder; two 'Illustrative only' labels), [datasets/schemas/personal-data.md](../../../datasets/schemas/personal-data.md) (DRAFT personal-data note), [HoconDocumentParser.scala](../../../modules/core/src/main/scala/org/scholarchain/core/config/HoconDocumentParser.scala).

## 2. Human-owned records (left at their paths, contents unchanged by agents)

| File | Note |
|---|---|
| [human-gate-library-typesafeConfig.md](human-gate-library-typesafeConfig.md) | Your approval of `com.typesafe:config:1.4.9`. No agent wrote it |
| [ratification.md](ratification.md) | Amendment A ratification |
| [commit.txt](commit.txt) | Amendment A commit hash. Yours to write; this phase's commit hash is not recorded here |
| [human-gate.md](human-gate.md) | ACCEPTED; explicitly delegated gate record, with reviewer identity and evidence limits |

## 3. Amendment A (historical; committed in `a7c24ad`; not part of this phase's work)

Kept at their original paths because `docs/agents.md` cites them by path and sha256. Listed here as a group, not moved.

[ratification.md](ratification.md), [amendment-A-role-patch.patch](amendment-A-role-patch.patch), [amendment-A-readme-rows.md](amendment-A-readme-rows.md), [amendment-A.sha256](amendment-A.sha256), [probe-amendment-A3.sh](probe-amendment-A3.sh), [probe-amendment-A3.log](probe-amendment-A3.log), [review.md](review.md) (the amendment A review, not a Phase 3 review), [factory-engineer-report.md](factory-engineer-report.md), [documentation-engineer-report.md](documentation-engineer-report.md).
