# P16-WO-05 code-reviewer: final review of WO-03 and WO-04

Issued by the orchestrator on 2026-11-24. Read-only. Authority: README "Phase 16" (README.md:2119-2187), README.md:2212 and `docs/agent-runs/phase-16/prompt.md` (gates and the requirement table).

## Scope

- `docs/evaluation.md`, the README link, `verification/frozen/` (FROZEN-SHA256SUMS `224c5a95…ed2f6`), `verification/er-replay-fields/`, `verification/human-rating-sheet.csv`, `verification/inventory-cleanup/`, and `experiments/p16-evaluation/er_field_compare.py` with its test.
- Agent reports and Review D for context only; judge against the frozen files.

## Checks

1. **README work order, bullet by bullet.** A table with every bullet of groups 1-7, plus "freeze before conclusions", "confidence intervals or variability", "threats to validity and missing data": met, not applicable with a stated reason, missing with a stated reason, or NOT MET.
2. **Gate, four points**, each with evidence: data independence, versioned questions and labels, facts apart from interpretation, negative results kept.
3. **Numbers.** Check every table in `docs/evaluation.md` against the frozen JSON, CSV or log it cites. Say which rows you checked; report any wrong, unsupported or rounded-misleading number. Interpretation must not add numbers or claim more than the facts show.
4. **Claims.** No claim that the determinism steps of `p16-evaluation` hold; `p16-replay` claims within `knownLimit`; the post-hoc comparison labelled as such; single runs labelled; held-out results not used for tuning advice; the "none" human rewrite shown as the human's statement; the audit described as done by script.
5. **Evidence.** Redaction (no account ID, ARN, host, home path, key, personal path), checksums, the freeze holds everything the report cites, nothing is cited from local-only files without its checksum.
6. **er_field_compare.py**: correct, tested, read-only on frozen data, and labelled post-hoc.
7. **Consistency**: dates, run IDs, commit SHAs, the run table; the records' wrong dates are stated as they are.
8. **Ownership and leftovers**: no edit outside owners, no stray file, no binary or large file.

Report: verdict (APPROVE / APPROVE WITH CONDITIONS / REJECT), the README bullet table, numbered findings with severity and file:line, and what you could not verify. Condensed.
