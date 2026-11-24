# P16-WO-04 documentation-engineer: docs/evaluation.md

Issued by the orchestrator on 2026-11-24, after the raw output was frozen (`docs/agent-runs/phase-16/verification/frozen/`, FROZEN-SHA256SUMS `224c5a9549b50bcc0e8b2de132221765da6ce9a43fe00ff4eebb7dd8013ed2f6`). Authority: README "Phase 16" (work order and gate, README.md:2119-2187), README.md:2212 (content of `docs/evaluation.md`), and `docs/agent-runs/phase-16/prompt.md` D1-D9b.

## Deliverables

1. `docs/evaluation.md`: methods, raw-result pointers, tables, plots (link the existing derived SVGs; make no new numbers), uncertainty, threats to validity, missing data.
2. One README link to it (and nothing else in README.md).

## Structure

- Short summary and how to read it: benchmark versions (E query set `experiment-queryset/5`, 42 labels; ER split `/7`), run table (run, record, commit, UTC, status, frozen path), and the freeze.
- One section per README group 1-7, and within each, two separate parts: **Measured facts** (tables; every number with its file and JSON field or CSV column) and **Interpretation** (clearly marked, no new number). Every README bullet of a group is answered, or named as not applicable or missing with the reason.
- Negative results in one list, and in the section where they belong. At least: D9b's list; `p16-evaluation` FAILED and the two replays that stopped; the not-citable `determinism-replay-*` of `p16-evaluation`; Parquet digests that differ by design; whatever the frozen files show (poor metrics, held-out errors, abstentions, unverified absent IDs, false abstentions).
- Uncertainty: intervals as the suite computed them; single runs labelled as one run; sample sizes next to every rate.
- Threats to validity, at least: small labelled set (42) and held-out set (114 pairs); rule-derived labels and their known bias (Review B); the held-out set is single-use; one rater who is also the system's builder, `rater` column blank in the file, 21 answers; the disclosures in `agent-reports/P16-WO-03-experiment-engineer.md` (files written and tests run during the measured run, held-out outcomes printed before the freeze, the Terraform provider install under a "network none" manifest, the locale difference); 10k sample; local rather than AWS replays; the agentic counts come from the project's own records; the factory numbers are counts by rule, not quality.
- Missing data: OpenSearch comparison; graded nDCG; API scale-out; no new AWS replay or deployment; the before-cleanup inventory gap.
- Cost: Phase 15 by major experiment and drivers (cite), and Phase 16's own line (the key store's few cents, the held-out model cost from the run record).

## Rules

- Facts only from `verification/frozen/`, `verification/human-rating-sheet.csv`, `verification/p0-local-preflight/`, and the Phase 15 frozen and derived files, each cited. Never from memory or an agent's prose. The p16-evaluation determinism steps are not citable; the p16-replay ones are, within the manifest's `knownLimit` (equal row counts alone are not determinism).
- Ratings: report n, the distribution, mean or median of usefulness and clarity per kind of question, computed with a one-line command that you paste; do not alter the sheet.
- The held-out results are reported once as they are. No tuning advice based on them.
- Keep it readable: about 350 to 500 lines, plain words, coherent paragraphs (README "Final report structure"). No account ID, ARN, host, home path or key.
- Write only `docs/evaluation.md` and the README link. Do not edit `docs/agent-runs/**`. No commit. No AWS or model call, no sbt.
- Verify: every cited path exists; every number in a table was read from the file (list your extraction commands in the report); links resolve. Report with the standard contract, condensed.
