# P13-WO-05 round 1: code-reviewer report (saved by the orchestrator)

Saved by the orchestrator from the reviewer's final message (2026-11-17T13:30Z); the reviewer has no write tools. Text as returned, in Markdown.

**Verdict: REQUEST_CHANGES.** Two MAJOR findings, both in `scripts/archive-evidence.sh` (owner `infra-engineer`), block approval. Its documented `--out` is `docs/agent-runs/<phase>/verification/evidence-<UTC>/`, which gets committed. It would put copies of Terraform state and the human's budget e-mail addresses there. Everything else meets the work order in code and in offline tests, with only MINOR and NIT issues. All five P12-R6 items are closed. Under my role contract this is REJECT until R1-01 and R1-02 are fixed; after that I expect APPROVE WITH CONDITIONS.

## Findings (most severe first)

**P13-R1-01 MAJOR: plan JSON is copied into the archive, and it contains the full state (owner: infra-engineer)**
- Where: the exclusion rule is `archive-evidence.sh:140`: `*.plan.json | plan.json`. Two other scripts write plan JSON under names that rule misses: `rollback.sh:178` writes `target/rollbacks/<run>/no-drift.json` (`terraform show -json`); `cleanup.sh:206` writes `"$1.json"`, so `target/cleanup/<run>/preview.destroy.tfplan.json` and `destroy.tfplan.json`. `archive-evidence.sh:257-259` gathers `target/rollbacks/*` and `target/cleanup/*`.
- Failure: `terraform show -json` of a plan includes `prior_state`, the whole state, with sensitive attributes in plain text. In Phase 14, after a rollback or a cleanup preview, archiving would commit a state copy. P13-WO-02 item 2 says it "never copies *.tfstate", and the script's own `--help` (`:36-39`) promises the same.
- Test gap: `test-archive-evidence.sh:35-41,88-95` checks only `plan.json` and `*.plan.json`. Mutant A10 covers only `plan.json`.
- Fix: exclude every plan JSON: add `*.tfplan.json` and `no-drift.json`, or better, refuse any JSON whose top level has `format_version` plus `prior_state`, `planned_values` or `values`. Alternatively, rename the writers to `*.plan.json`. Add test cases for all three names and a mutant for each.

**P13-R1-02 MAJOR: e-mail addresses are not redacted (owner: infra-engineer)**
- Where the addresses come from: `budget_alert_emails` (`envs/course/variables.tf:69`: "Personal data: never set in a committed file (I5)") feeds `aws_sns_topic_subscription.email` (`for_each = toset(var.budget_alert_emails)`, `modules/foundation/main.tf:79-83`). The address is therefore part of the resource address, and it is also in `subscriber_email_addresses` (`:117`).
- Where they would be copied from: plan logs (`*.plan.log`), deploy `plan.txt` and `apply.log`, the cleanup DESTROY list and plan logs, and the state inside R1-01's JSON. AWS CLI error logs can also hold one, for example `aws-errors.log` of the EMR scripts, where an SSO session name is often an e-mail address.
- Gap in the redaction: `archive-evidence.sh:148-150` redacts only 12-digit account IDs and AROA, AIDA, AKIA and ASIA IDs.
- What it contradicts: assignments rule 2 ("no … e-mail in source or output") and `scripts/README.md:14`. `README.md:14` also says no account ID or e-mail address appears in any output. That is not true for the plan and apply text that `plan.sh`, `deploy.sh`, `rollback.sh` and `cleanup.sh` print on purpose (P12-R1-12).
- Fix: add an e-mail rule, such as `[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}` → `<EMAIL>`, to both file contents and destination paths; count it in INDEX.md. Add a test with an SNS-subscription address line in a plan log and a cleanup DESTROY line, plus a mutant. Reword `README.md:14` so it names the terminal and gitignored-log residual.

**P13-R1-03 MINOR: compressed and binary files are copied without redaction (owner: infra-engineer)**
- `redact_file` (`archive-evidence.sh:153-158`) is a perl text substitution. CloudWatch log exports are `.gz`. `cleanup.sh` downloads them to `target/cleanup/<run>/preserved/log-exports/`, and the archive then gathers them with 0 redactions, so the account IDs inside stay. A substitution can also corrupt binary bytes.
- Fix: exclude non-text files (for example `grep -Iq . "$f"` fails) and list them as "not redactable", or decompress, redact and recompress. Add a test.

**P13-R1-04 MINOR: stale line citations in the least-privilege table (owner: infra-engineer)**
- `infra/terraform/README.md:380-391`, the deployer action → script line table (the P12-R2-01 evidence), still cites the old lines. Examples: `deploy.sh:229` (get-login-password) is now `:297`; `:233` (push) is now `:300`; `:219`/`:238` are now `:282`/`:304`; `:258,:260,:262,:264,:267` are now `:324,:326,:328,:330,:333`; `rollback.sh:149,:231,:232,:234` are now `:157,:244,:245,:247`; `smoke-test.sh:135` is now `:237`; `run-bounded-pipeline.sh` lines moved by +17 or more.
- Failure: a reviewer checking least privilege follows the wrong lines. Fix: update the citations, or cite step or function names.

**P13-R1-05 NIT: the "real run" claim for the local smoke test is older than the script (owner: infra-engineer for the text; orchestrator for evidence)**
- `scripts/test/smoke-local.sh` was modified at 12:50Z. Its only real run was at 12:38Z (`smoke-local.json` startedAt 12:38:29Z). The `--build` path has never run. So `scripts/README.md:139` ("a real run in P13-WO-02") describes an earlier version.
- Fix: cite the smoke-local step of the full `check.sh` run of record instead.

**P13-R1-06 NIT: the datasets step can pass without validating anything (owner: infra-engineer)**
- `check.sh:172-175` passes with "NOT PRESENT" when `datasets/` is missing, even though `datasets/` is tracked at HEAD (`git log -- datasets/scripts/validate_manifest.py` shows 6e6a5d3). A deleted `datasets/` tree still ends in "ALL GATES PASSED". `test-check.sh:213-221` asserts that this passes.
- Fix: fail when the validator exists at HEAD (`git cat-file -e HEAD:datasets/scripts/validate_manifest.py`) but not on disk.

**P13-R1-07 NIT: the committed mutation harness is incomplete (owner: infra-engineer)**
- `scripts/test/mutants.sh` holds only the 40 P13-WO-02 mutants. The 28 P13-WO-01 mutants exist only in gitignored `target/p13-wo-01/mutate.sh`, so a clean checkout cannot rerun them.
- Decision on the artifact: ACCEPTED. It is in infra-engineer territory and its design is sound: baseline first, exactly-once literal replacement, the test run against a copy. `run-all.sh` and `check.sh` do not run it.
- Fix: fold the 28 WO-01 mutants in, and add mutants for the R1-01 to R1-03 fixes.

**P13-R1-08 NIT: two test files are not executable (owner: infra-engineer)**
- `scripts/test/test-check.sh` and `test-package.sh` are mode 644; every other test file is 755. Nothing fails, because `run-all.sh` runs them with `bash`. Fix: `chmod +x` both.

**P13-R1-09 NIT: cleanup can refuse forever on some S3 keys (owner: infra-engineer)**
- `cleanup.sh:245-250,285-287`: `prefix_count` splits the `--output text` key list on whitespace and drops "None". A key with a space, or a zero-byte `folder/` marker object (console-created), makes the downloaded-file count differ from the listed count, so `--execute` refuses permanently. This fails closed, but blocks teardown.
- Fix: use `--output json` with `jq length`, leave out keys ending in `/` from both counts, and add a test.

**P13-R1-10 NIT: timeout details (owner: infra-engineer)**
- Every wrapper uses `timeout --foreground` without `-k`: `common.sh:88-91`, the EMR `aws()` wrappers, and the check.sh, package.sh and smoke-local.sh steps. With `--foreground`, the children of the command are not signalled. If the sbt launcher does not exec java, a timed-out sbt step leaves java running. Without `-k`, a command that ignores SIGTERM is never killed.
- Fix: add `-k 30`, and use `--foreground` only where a TTY prompt (MFA) needs it.

**P13-R1-11 NIT: deploy.sh does not check the image's own labels (owner: infra-engineer)**
- `check_package_manifest` (`deploy.sh:210-239`) and the image-ID check (`:293-296`) tie the manifest to the local image. They do not tie it to the source. A hand-edited copy of a `-dirty` package retagged as `<sha>` would pass.
- Fix: cheap hardening: also require the image labels `org.scholarchain.dirty=false` and `org.opencontainers.image.revision=<git-sha>` (`docker image inspect`).

## Phase 12 carry-overs P12-R6-01..05 (checked against the code)

| Item | Status | Evidence |
|---|---|---|
| R6-01 | closed | `plan.sh:17-21` and `deploy.sh:33-37` name the refused inputs and the workspace check; `infra/terraform/README.md:100` states max(bound+600, 1010) as the code computes it; `rollback.sh:78` "(step 4; P12-R4-01)" |
| R6-02 | closed offline | New run `no_drift_plan_at_revision_a` in `image_tag_change.tftest.hcl`. `test-terraform-offline.sh` requires 0 changes and errors if the run is missing (`normalize-plan-changes.jq` `--arg run`). The log `target/check/20261117T130313Z/11-terraform-test.log:2,17` shows it pass. Live-checks text at README `:174-178`. Mutants nodrift-plans-revision-b and nodrift-run-renamed are killed. |
| R6-03 | closed | `common.sh:374-382` fails closed. It is called after `tf_init` at `plan.sh:138` (the report says `:130`: line drift), `deploy.sh:168`, `rollback.sh:149` and `cleanup.sh:131`. Tests exist for all four; mutants ws-* are killed. |
| R6-04 | closed | `rollback.sh:150` (HEAD) and `:256-262` (`headSha`, `previousImageTag`); mutant killed |
| R6-05 | closed (code fix) | Drift check `rollback.sh:180-182`; filter `:210-220`. I checked the jq precedence: an importing entry is always unexpected. Mutants import-drift and import-filter are killed. |

## README Phase 13 work order and gate

| Item | Status | Evidence |
|---|---|---|
| 1 `check.sh` | met in code and offline; full run pending | 13 steps in order, stops at the first failure. A partial run always ends with exit 3 and "PARTIAL RUN - NOT A PASS". Each step runs under `set -e` in its own subshell (`check.sh:244-262`). `test-check.sh` has a fail case per step; mutants check-* are killed. Partial run `20261117T130313Z`: every step that ran passed. The full run `20261117T131300Z` was at sbt-check when I looked. NOT-RUN `[xml]` in the datasets step is documented. R1-06. |
| 2 `package.sh` | met | One sbt call for 3 jars, the image tagged with the full SHA, a dirty tree refused, `-dirty` tag, manifest and SHA256SUMS (`package.sh:91-209`); `test-package.sh`; a real `--allow-dirty` run. Clean-commit run: H4. |
| 3 `plan.sh` | met in code; live run pending (H1) | Plan record `plan.sh:175-192`: masked account, Region, IAM and stateful changes, `applied: false`. Never applies. |
| 4 `deploy.sh` | met offline | Dirty tree refused (`:141`); record and plan sha256 checked before any AWS call (`:146-162`); package and `-dirty` checks (`:210-247`); digest and revisions (`:304-335`); Region recorded (`:347`). R1-11. |
| 5 `smoke-test.sh` | met locally (O2) | Real process, a Bryant coauthor query, evidence fetched, replay, 401 path (`verification/p13-wo-02/smoke-local.log`). The token is never on argv or in output, and is searched for in the evidence. R1-05. |
| 6 `run-bounded-pipeline.sh` | met offline | `run-summary.json` item 6 fields; AWS wrappers under timeout; mutants R1-R3 and Q1-Q2 killed |
| 7 `run-experiment.sh` | met offline | Clean tree; manifest at HEAD; record named `human-gate-experiment-<id>.md` quoting the HEAD-blob sha256 and git-sha; schema validator refuses keywords it does not support; one run, no retry, `timeout -k`; run record. 33 checks; E1-E12 killed. |
| 8 `archive-evidence.sh` | **not met** | R1-01, R1-02, R1-03. Everything else works: redaction with the ELB and documentation-example accounts kept, absent items listed, SHA256SUMS, upload refused onto a non-empty prefix. |
| 9 `cleanup.sh` | met offline | Preserve list printed first; downloads and counts before `state rm`; Phase 12 record unchanged. H2. R1-09. |
| Strict mode | met | Every new script has `set -euo pipefail`; shellcheck clean on 42 files |
| No secrets in source or output | source: met; archive: open | R1-01, R1-02; a hygiene scan of untracked files is still needed (below) |
| Timeouts on cloud operations | met, with H3 | R1-10 |
| Retry only idempotent actions | met | No script retries anything |
| Step markers and exit codes | met | |
| Clean checkout | evidence missing | No run from a fresh clone yet |
| Gate: a clean checkout runs all non-cloud validation | pending | P13-WO-04, plus a fresh-clone run after the commit |
| Gate: planning reproducible, plan checksum archived | met in code | `plans/plan-checksums.txt`; H1 pending |
| Gate: no deployment without the documented human approval | met | deploy, rollback, cleanup and experiment tests |
| Gate: smoke tests use a real bounded collaboration query | met under O2 | as item 5 |
| Gate: the same scripts in the README and the demo | partial | `scripts/README.md` is done; the root README subsection is P13-WO-03 (out of scope) |

## Human decisions D1-D12 and overrides O1-O7

- Met: D1-D5, D7-D10 and D11 (the `scripts/README.md` part). D6: not met until R1-01 to R1-03 are fixed. D12: pending. O1-O7: applied as recorded.
- Ownership: every change is under `scripts/**` or `infra/terraform/**`, so no other owner's file was touched. No constitutional file changed, and `validate-agent-files.sh --all` passed.

## The owner's assumptions

- P13-WO-01: assumption 1 reasonable, the human decides (H2); 2 accepted (sbt writes the marker, as D3 allows); 3 reasonable (H3), but add `-k` (R1-10); 4 accepted, with the residual in R1-11; 5 and 6 accepted.
- P13-WO-02: 1 accepted (the first evidence fetched was an identity-resolution ID; the claims cite coauthor-edge evidence); 2 reasonable, the human decides; 3 accepted; 4 accepted (the only hard stop is the wall-clock bound, so the Phase 15 command must enforce the query cap itself); 5 intent right, implementation incomplete (R1-01); 6-8 accepted.

## Open items for the human

1. H2: confirm what D7's preserve list means.
2. H3: accept that `terraform apply` runs without a timeout.
3. H1 and H4: the review-only plan and the clean-commit package run.
4. Masked account: accept `********<last 4>` as meeting "target account" (WO-02 assumption 2).
5. Datasets XML: accept that the DTD/XSD checks stay NOT-RUN in `check.sh` (network).
6. Plan text on screen: accept that the plan and apply text shown on the terminal and kept in gitignored logs includes the account ID and any budget e-mail addresses (R1-02 residual).

## Report contract

STATUS: DONE. OWNER: code-reviewer. WORK ORDER: P13-WO-05 round 1. FILES CREATED: none. FILES MODIFIED: none.

COMMANDS RUN: `git log --oneline -3 -- datasets/scripts/validate_manifest.py`; `git diff --stat` and `git diff` on deploy.sh, rollback.sh, the EMR scripts, run-batch-task.sh, the tftest, test-terraform-offline.sh, the normalize jq, infra README, fakes, test-cleanup.sh, test-deploy.sh; `git show HEAD:` of envs/course/variables.tf, foundation/main.tf, envs/course/main.tf piped to grep; `ls` on scripts/, target/check, target/p13-wo-02, verification/p13-wo-02, agent-reports, infra/terraform; `.claude/hooks/validate-agent-files.sh --all` (VALIDATION PASSED); `git status --porcelain --untracked-files=all`; Read of the work order, decisions, run status, assignments, the round-6 review, both owner reports, every new script, schema, jq validator, fixtures and new test, lib.sh, common.sh, plan.sh, cleanup.sh, smoke-test.sh, scripts/README.md, infra README `:368-397`, both mutation logs, smoke-local evidence, check logs 130313Z and 131300Z. All exit 0.

TEST RESULTS: not run (outside the reviewer allowlist). From the evidence: run-all inside check 130313Z 16 files, 0 failed; mutants 28/28 (WO-01) and 40/40 (WO-02) killed; offline terraform test 48 runs pass, including the no-drift run; local smoke run passed (12:38Z, an earlier smoke-local.sh); full `check.sh` / `sbt check` of record not available (131300Z was at sbt-check).

VALIDATION RESULTS: validate-agent-files.sh --all passed. Checked by hand: the check.sh errexit and partial-mode logic, the R6-05 jq precedence, the bash 3.2 empty-array guards, the BSD tool usage, the record bindings (deploy, experiment), the package/dirty chain, and the archive exclusion and redaction rules against every writer of plan JSON.

ASSUMPTIONS: (1) files under target/ and docs/agent-runs/phase-13/ are faithful; (2) from own knowledge, not checked against docs: `terraform show -json` of a plan includes `prior_state` with sensitive values in plain text; GNU timeout `--foreground` does not signal children; CloudWatch log exports are gzip; (3) the mtimes are local time at UTC-6.

RISKS: six blocked calls, reported verbatim and not worked around, each redone only in an allowlisted form or with the Read tool: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain ls-files datasets/scripts Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."; the same block for `git -C … diff --stat`, for `git grep -n -i "email" -- infra/terraform`, and for the absolute-path validator; "What: compound, substituting, redirecting, or escaping command for code-reviewer" for a `grep` with `\|`; "What: piped command not allowed for code-reviewer: sed -n 40,70p". The reviewer could not grep untracked files for account IDs or e-mail addresses (guard family 4b). README.md was being edited in parallel during the check.sh run.

MANUAL ACTION REQUIRED: decide open items 1-6.

BLOCKED-ON OWNER: infra-engineer: R1-01 to R1-04 (required); optional NITs R1-05 to R1-11.

BLOCKED-ON EVIDENCE: the full `scripts/check.sh` run (target/check/20261117T131300Z) result including smoke-local `--build` and `sbt check`; after the commit, `scripts/check.sh` from a fresh `git clone` and `scripts/package.sh` from the clean commit (H4); an orchestrator hygiene grep of the untracked files.

NEXT GATE: P13-WO-06 repair by infra-engineer, then code-reviewer round 2 with the full check.sh result, then the human gate.

---

Orchestrator note (13:32Z): hygiene grep done over the 64 untracked and modified paths under `scripts/`, `infra/` and `docs/agent-runs/phase-13/`: 12-digit runs found only in the query ID `qry-179491911083…`, the documentation example 111122223333, AWS's ELB account 127311923021, and a `000000000000` test value; 0 e-mail addresses.
