# P17-WO-15 code-reviewer: review of the 2026-11-28 additions

Saved by the orchestrator on 2026-11-28 from the reviewer's hand-back (the reviewer has no write tools). Command list condensed; findings and verdict as returned.

## Verdict: REQUEST CHANGES (small wording fixes)

Most of what the additions say checks out against the code and git history. One sentence in section 9 of `docs/architecture.md` says more than the code shows, and the path note in `agent-report.md` claims to cover every case but leaves one out. Nothing in the additions mentions a course grading or checking tool.

## Findings, most severe first

**F1, LOW-MEDIUM: the opening sentence of section 9 is not true for the files it names.** `docs/architecture.md:254` says the Region and similar deployment settings "come from configuration and Terraform outputs". Three of the files the section names write the Region, and one writes a secret name, in code: `HeldOutLlmEvaluationMain.scala:270` (`Region -> "us-east-1"` in the `Fixed` list); `held_out_env.py:45` (`REGION = "us-east-1"`) and `:47` (`KEY_STORE_NAME = "scholarchain-course/anthropic"`, called a constant in its header, lines 23-24); `build_manifest.py:336` and `:356` (`"region": "us-east-1"` in both manifests). Bullets 5 and 6 mention only the model. Failure scenario: a reader trusts the opening sentence and sets the Region to another value; the entry refuses with exit 3, the script with exit 2, and the manifests still record `us-east-1`. Fix (documentation-engineer): list the Region, and the key store name in `held_out_env.py`, in bullets 5 and 6, or qualify the opening sentence.

**F2, LOW: the path note leaves out absolute paths into an earlier checkout, so its closing claim is overstated.** Many agent reports and reviews in phases 05 to 08 name files by an absolute path in a different, earlier clone directory under the home folder (for example `phase-05/agent-reports/report-2026-11-10-entity-resolution-engineer-B1-NEGATIVES.md:12`, and the phase-06 `agent-reports/` and `repairs/` files; in commits `37bf476`, `30da482`, `eb65008`, `6ca2361`, `8e5fdd4`). They never appear as written in a commit, and none of the seven kinds covers them, so "Every such path the orchestrator found fits one of these kinds" is not quite true. The files themselves exist (for example `ReviewPairsNegativesSpec.scala` in `37bf476`, `30da482`, `9835ea9`). Fix (orchestrator): add a kind such as "absolute paths into the checkout used at the time", without repeating the home path.

**F3, LOW (provenance): the P17-WO-14 report is not saved** in `agent-reports/`, although `agent-report.md:3` says each work order's report is there and `run-status.md` records P17-WO-14 as DONE. Fix (orchestrator): save the report of each round.

**F4, NIT:** `architecture.md:259` says the registry entry is chosen by `models.embeddingProvider`. In the code the entry comes from `models.embeddingModel` plus `s3Vectors.dimension` and `distanceMetric` (`EmbeddingModels.scala:174-175`); the provider only picks the client path and must agree with the model (lines 205-264). Name `models.embeddingModel` as well.

**F5, NIT:** `architecture.md:258` calls the model IDs "the keys" of the price table; the lookup matches provider and model ID together (`ModelCallLog.scala:246`).

**F6, NIT:** the heading "Files outside the repository" (`agent-report.md:66`) does not fit its examples: `ProbeTmpSpec.scala` was created inside the working tree and deleted; `jdk17-src/` sits under `modules/services/target/`, inside the working tree but gitignored. "Not committed" is more exact. Phase 09 had two more temporary probes (`ZzProbeTmpSpec.scala` in `p9-repair-12`, `P9Repair06ExploreSpec.scala` in `p9-repair-06`) that fit the kind.

## Checked and found correct

- Section 9 values and lines: `validate_manifest.py:1115` with the reason at `:383-384`; `ConfigModel.scala:343`, `:344`, `:367`, `:368` and the variable names from the scaladoc (`:325`, `:331`, `:352`, `:356`) and `ConfigLoader.scala:42`; `ModelCallLog.scala:196`, `:200`, `:217`; `EmbeddingModels.scala:69`, `:71-73`; `HeldOutLlmEvaluationMain.scala:259` and its `Fixed` list at `:262-271`; `held_out_env.py:44` with the checks at `:71-76`; `build_manifest.py:357`.
- "Exit 3, before any key is read" is true: `MinimalEnv.compose` and `configProblems` return exit 3 (`:493-502`) before `precheck` and `clients()` (`:533`), and the key is read only inside the clients.
- `docs/architecture.md` changed only by section 9. All 7 links resolve.
- Path note examples: `ProbeTmpSpec.scala` (B1-NEGATIVES report, lines 13 and 42, never committed); `human-gate-emr-spark-run.md` (required by `scripts/run-bounded-spark.sh:129`, no commit contains it, deferral at `phase-06/run-status.md:15`); `jdk17-src/` and its GPL exclusion (`p10-repair-03-service-engineer-report.md`, lines 13 and 70); `wo02b/check.py` (`P17-WO-02b-documentation-engineer.md:7`); D3 at `prompt.md:59`; amendment B adds `reports/final-report.md` and is PROPOSED.
- Ranges and shortened paths exist as quoted (`run-1/2.log`, `mutation-M1/M2.log`, `M01..M22.log` with `M01` to `M22` committed in `63a162f`; `app/QueryService.scala`, `.../review/Wo29ReviewSpec.scala`).
- A sample of 30+ shortened paths and ranges from phases 05, 09, 10, 11 and 14 all resolve to committed files; none names missing work.
- `target/` is in `.gitignore`; `b84f7ba` and the working tree change no earlier phase's `agent-reports/`, `reviews/` or `repairs/` files.
- Gate draft lines 16 and 54 and the 2026-11-28 `run-status.md` entry are accurate.

## Report contract

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P17-WO-15, read-only review of the 2026-11-28 additions.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: `git diff`, `git diff --stat`, `git status --short`, `git log --all --oneline [--name-only] [-S <term>]`, `git show <commit>:<file>` piped to `grep`, `ls` on the phase folders; all exit 0 except one zsh "no matches found" (redone with quoted pathspecs) and three early empty results from wrong pathspecs (redone with `:/`).
TEST RESULTS: not run (documentation-only review; `sbt` outside the allowlist).
VALIDATION RESULTS: section 9 matches the code except the F1 omission; 7 of 7 links resolve; path note 7 kinds, one kind missing (F2); 30+ sampled paths resolve to committed files; no mention of a grading or checking tool.
ASSUMPTIONS: "configuration" includes `course.tfvars`; F1 judged only for the code paths section 9 names; variable names from the scaladoc and `ConfigLoader.scala:42`.
RISKS: hook blocks of the reviewer's own malformed commands, none retried in another form: one `git -C` call (not on the allowlist), four compound or escaping commands (a `\|` pattern, three `.\{80\}` patterns, a backticked `-S` term), one piped `"A|B|C"` pattern (repeated `-e` used instead). Family 4b applied (`agent_type` supplied).
MANUAL ACTION REQUIRED: none from this review; the human's choice on gate draft line 54 stays open.
BLOCKED-ON OWNER: documentation-engineer for F1, F4, F5; orchestrator for F2, F3, F6.
BLOCKED-ON EVIDENCE: none
NEXT GATE: re-review of the F1 to F3 fixes, then the human's Phase 17 gate.

## Re-review (2026-11-28): APPROVE WITH NITS

All six findings are fixed and nothing new overstates the code. F1: `architecture.md:254` calls the listed values the exceptions; line 260 names `HeldOutLlmEvaluationMain.scala:259` and `:270` and `held_out_env.py:44`, `:45`, `:47`, with the reason from `HeldOutLlmEvaluationMain.scala:239-241` and the refusal from `held_out_env.py:71-76`; line 261 names `build_manifest.py:336`, `:356`, `:357`; the key store value is not printed. F4 matches `EmbeddingModels.scala:174-175` and `:205-264`; F5 matches `ModelCallLog.scala:246`. F2: the new kind (`agent-report.md:67`) prints no home path; "phases 05 to 08" matches the history (`37bf476`, `30da482`, `eb65008`, `6ca2361`, `8e5fdd4`); 10 more absolute paths from `p8-wo-02-rag-engineer-report.md:26-38` are committed in `8e5fdd4`. F6: the heading, the two Phase 09 probes and the gitignored `modules/services/target/` match. The removed sentence narrows the note. F3: the saved P17-WO-14 report holds rounds 1 to 3 and matches the code; this file is a faithful condensed copy of the first review.

Nits:
- **N1** (orchestrator), `agent-report.md:67`: some absolute paths point into gitignored `target/` folders (for example `p8-wo-02-rag-engineer-report.md:39`, `p6-wo-02-spark-engineer-report.md:42`). They fit "Local build logs", so the closing claim holds. Suggested wording: "Apart from paths under `target/` ... the files are committed".
- **N2** (orchestrator): the first 2026-11-28 `run-status.md` entry and gate draft line 16 say "two rounds", and the draft does not cite this review.
- **N3** (documentation-engineer, optional): "the exceptions" fits bullet 2 only loosely, but bullets 1 and 2 say so themselves; no change needed.

STATUS: DONE. OWNER: code-reviewer. FILES CREATED and MODIFIED: none. COMMANDS RUN: `git show HEAD:<report> | grep -n -o -e ...` on three reports, `git show 8e5fdd4 --name-only` with 11 patterns, two `git show`/`git log` checks of the sbt test marker, `ls -la reviews`, `git diff`, `git diff --stat`; all exit 0; Read on the changed lines. TEST RESULTS: not run (documentation only). VALIDATION RESULTS: section 9 matches the code, 7 links resolve, `architecture.md` changed only in section 9; the path note has 8 kinds, each real. ASSUMPTIONS: a test-marker path in the phase-08 report is pasted sbt output, not a claimed file; first-review citations not re-checked except the changed lines. RISKS: no hook or permission block. MANUAL ACTION REQUIRED: none. BLOCKED-ON OWNER: none for the verdict. BLOCKED-ON EVIDENCE: none. NEXT GATE: the human's Phase 17 gate.

Orchestrator, after the re-review: N1 and N2 fixed with the suggested wording; N3 not taken.
