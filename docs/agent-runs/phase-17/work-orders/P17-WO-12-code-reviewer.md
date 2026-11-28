# P17-WO-12 code-reviewer: final re-read (fresh context)

Read-only. Rules: `P17-COMMON-rules.md`. Commit 1 is `b84f7ba`; the change under review is the uncommitted tree on top of it (`git status --short`, `git diff`).

Read first: `reviews/P17-WO-08-code-reviewer-A-round-3.md` (and `-A-round-2.md`), `reviews/P17-WO-08-code-reviewer-B-round-2.md`, then `run-status.md`.

Decide each open condition, with evidence you read yourself:

- **A C4 and B C3**: final test run at `b84f7ba`, README API blocks as printed, step logs archived with checksums and per-project totals. Evidence `verification/p17-wo-09/`, report `agent-reports/P17-WO-09-test-engineer.md`. Is the failed attempt 1 stated together with attempt 2 wherever the result is stated, and the sleep cause worded as likely and not proven? Do totals equal the logs?
- **A C5 and B C2**: `releases/release-manifest.json` and `releases/README.md` (orchestrator checks: 23 file checksums recomputed, 0 differ; a field diff against the first pass shows only the ordered fields and their sources and notes changed). Sample at least 25 values against their named sources, including the image digests in `verification/deployment-digests.tsv` against the abbreviated ones in the run logs, the six deploy records named in `notInTheList`, dataset pins, run IDs, prompt and model versions.
- **Edits of P17-WO-11** (`git diff` of `README.md`, `docs/demo-script.md`, `reports/final/final-report.md`; report `agent-reports/P17-WO-11-documentation-engineer.md`): every new claim supported; course text untouched; no claim of an approval or gate that does not exist.
- **One owner per artifact**, no code change since `ad262f3`, no account ID, secret, home path or private data in any changed or new file.
- **A C6** (human items): list which remain open; they do not block your verdict but must be visible.
- Anything that contradicts the README's Phase 17 gate ("Final review and release gate").

Verdict: APPROVE, APPROVE WITH CONDITIONS or REQUEST CHANGES, with findings (severity, file:line, evidence). Conditions that only the human can meet are listed separately and do not by themselves stop APPROVE. If a command is blocked, report it and do not rephrase it.
