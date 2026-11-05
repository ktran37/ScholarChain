# Phase 03 build-engineer report (review round 1, finding 1: `.gitignore`)

Assembled by the orchestrator from the agent's final report. Text is the agent's, shortened where it repeated command output; the substance is unchanged. Orchestrator verification notes are at the end and are marked as such.

```text
STATUS: DONE
OWNER: build-engineer
WORK ORDER: Phase 3 review rework, finding 1. Add one ignore entry for `datasets/.cache/` to
.gitignore, under a short comment, and change nothing else.
```

## FILES CREATED

none

## FILES MODIFIED

`.gitignore` (3 lines added at the end of the file: one blank separator line, one comment line, one ignore line).

```diff
+
+# Local, untracked dataset fetch cache and extract output; never commit
+datasets/.cache/
```

## COMMANDS RUN

All read-only except the one Edit. No sbt, `git add`, `git rm`, `git clean`, delete or move.

- Read `.gitignore` before the edit: 22 lines (sbt/build output, IDE and OS, Claude local state, `.env`, `.env.*`, `!.env.example`) and no `datasets` line.
- `git status --short` and `git ls-files datasets` (exit 0): no file under `datasets/` is tracked.
- Edit tool on `.gitignore` (ok).
- `git check-ignore -v datasets/.cache` (exit 0)
- `git check-ignore -v datasets/.cache/dblp/extract/dblp-2026-11-01-head-8388608.xml` (exit 0)
- `git check-ignore -v datasets/samples/dblp/dblp-2026-11-01-sample.xml` (exit 1, expected)
- `git status --short`, `grep -n datasets .gitignore`, `find . -name .gitignore` (excluding `target` and `.git`), `cat .git/info/exclude`, `git config --get core.excludesfile` (exit 1, so none set), `git diff -- .gitignore`, `git status --short -uall datasets`, `git status --short --ignored datasets`.

## TEST RESULTS

`sbt check` not run, by instruction (the domain-engineer was running sbt in parallel; the orchestrator runs it afterwards). The change is a `.gitignore` entry only, so no build or source file changed.

## VALIDATION RESULTS

```text
$ git check-ignore -v datasets/.cache
.gitignore:25:datasets/.cache/	datasets/.cache
exit=0

$ git check-ignore -v datasets/.cache/dblp/extract/dblp-2026-11-01-head-8388608.xml
.gitignore:25:datasets/.cache/	datasets/.cache/dblp/extract/dblp-2026-11-01-head-8388608.xml
exit=0

$ git check-ignore -v datasets/samples/dblp/dblp-2026-11-01-sample.xml
(no output)
exit=1        <- expected: the curated sample is NOT ignored
```

- Pre-existing rules under `datasets/`: none. The only `datasets` match after the edit is the new line 25. No negation rule touches `datasets/` (the only one is `!.env.example`). No nested `.gitignore` exists outside `target/` and `.git/`. `.git/info/exclude` has no active entries. `core.excludesfile` is not set.
- Effect on staging: `git status --short -uall datasets` now lists only `dataset-manifest.yaml`, `samples/**`, `schemas/**` and `scripts/**`. `git status --short --ignored datasets` shows `!! datasets/.cache/`. So `git add datasets/` or `git add -A` no longer stages the cache. The rest of `datasets/` is still untracked and would be staged by those commands, which is intended.

## ASSUMPTIONS

1. A directory-only pattern with a trailing slash (`datasets/.cache/`) anchored to the repo root is the intended form. It matches `datasets/.cache` and everything below it, and does not match `datasets/samples/**`.
2. The blank separator line before the new comment follows the file's existing section style and counts as part of the single entry.

## RISKS

- `.gitignore` only affects untracked files. It does not un-track anything already tracked. Here nothing under `datasets/` is tracked, so the rule takes full effect. `git add -f datasets/.cache/...` would still stage a file despite the rule.
- The change does not delete or move anything. The roughly 44 MB under `datasets/.cache/` stays on disk: the 85,720-record DBLP extract with real author names and ORCID iDs, the ORCID XSD copies with no recorded license header, and the material of unrecorded origin. The agent did not inspect, touch or classify it.
- The rule also hides `datasets/.cache/` from `git status`, so the 44 MB will no longer show as untracked and is easier to forget. That is another reason for the human decision below.
- No hook or permission block was hit. Graph change: none; no module dependency, `build.sbt` or `project/*` change.

## MANUAL ACTION REQUIRED

Human decision on what to do with the unknown-origin and license-unrecorded material in `datasets/.cache/` (for example delete it, record its provenance and license, or keep it local).

## BLOCKED-ON OWNER

none

## BLOCKED-ON EVIDENCE

none

## NEXT GATE

`sbt check` run by the orchestrator after the domain-engineer's parallel run completes, then `code-reviewer` re-review of review finding 1.

## Addendum: review round 2, finding 6 (second change to `.gitignore`)

The build-engineer was run again for one line, from `reviews/review-phase3-round2.md` finding 6: `__pycache__` was not git-ignored, and the dataset validator's tree check ignores it. Agent's report, shortened:

- STATUS: DONE. Files modified: `.gitignore` only. Appended a blank line, the comment `# Python bytecode produced by the dataset scripts (python3 -I datasets/scripts/...)`, and the entry `__pycache__/`. No other line touched. No sbt, `git add`, `git rm` or `git clean`; nothing under `datasets/` touched; no hook block.
- Agent's checks: `git check-ignore -v datasets/scripts/lib/__pycache__/x.pyc` printed `.gitignore:28:__pycache__/` (exit 0); `git check-ignore -v datasets/.cache/dblp` still ignored by line 25 (exit 0); the curated sample is not ignored (exit 1).
- Assumptions: `__pycache__/` has no leading slash, so it matches the directory at any depth, which is why no `*.pyc` line was added. The entry has repo-wide scope.
- Risks: `.gitignore` does not affect tracked files. The validator's tree check still ignores `__pycache__`, so `.gitignore` is now the only guard. Both `.gitignore` changes are uncommitted.
- Orchestrator rerun: `git diff -- .gitignore` shows the two additions (`datasets/.cache/` and `__pycache__/`, each under a comment). The `.pyc` path under `datasets/scripts/lib/__pycache__/` is ignored; `datasets/.cache/dblp` is still ignored; the curated sample is not ignored. `git add --dry-run datasets/` still lists 49 paths. The only modified tracked file is `.gitignore`. `sbt check` has not been rerun since this change; it is a `.gitignore`-only change and will be covered by the next `sbt check` after the final core rework.

## Orchestrator verification notes (not part of the agent's report)

Rerun by the orchestrator after the first report arrived:

- `git diff -- .gitignore` shows exactly the three added lines above and nothing else.
- `git check-ignore -v datasets/.cache` printed `.gitignore:25:datasets/.cache/	datasets/.cache` (exit 0). `git check-ignore -v datasets/samples/dblp/dblp-2026-11-01-sample.xml` printed nothing (exit 1), so the curated sample is not ignored.
- `git add --dry-run datasets/` (dry run only; it changes nothing in the index) lists 36 paths: 1 manifest, 15 under `samples`, 10 under `schemas`, 10 under `scripts`, and none under `.cache`. That equals the 36 committable files counted earlier. This count was taken before the `dataset-engineer` rework that adds evidence files, so it will change.
- `sbt check` has not yet been rerun after this change. It will be rerun once after both remaining reworks finish.
