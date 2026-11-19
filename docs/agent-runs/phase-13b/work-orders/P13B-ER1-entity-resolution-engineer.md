# Work order P13B-ER1: production adjudication firewall (entity-resolution-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Basis: the human's chat decision of 2026-11-18 ("Do it in Part B (Recommended)") to make the `entity-resolution` batch family runnable in Part B; `agent-reports/p13b-b6-service-engineer-report.md` (BLOCKED-ON OWNER entity-resolution-engineer, items (a)-(d)); `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` condition 3 (the held-out set is never used for calibration, threshold selection or prompt optimization); Part A's frozen split `entity-work-grouped-split/7` (`docs/agent-runs/phase-13b/verification/split-manifest-v7.json`, frozen; its approval record `human-gate-er-split-v7.md` is pinned by sha256 and must not be edited); human decision H1 (no held-out evaluation until the final configuration after Part B).

**$0, no network, no model call.** Territory: `modules/entity-resolution/**`. Do not edit the frozen manifest, the approval records, the label files, or anything outside your territory. **Do not run any held-out evaluation, compute any metric, or print any label.** Reading the frozen manifest to derive pair partitions is the firewall's job and is allowed; reading the label files is not needed and is not allowed in this order.

## Problem (from B6)

`CalibrationInputs.requirePairs` needs a `StratifiedSplit.VerifiedSplit`, which only `verifiedFrozen` builds, from the repository label files, queue, rule-2 labels and approval record; `ApprovalRoot.production` anchors on `build.sbt`, `.git` and `CLAUDE.md`, which the batch container does not have. It also refuses every pair the split does not know, which includes every production pair. So the services `entity-resolution` family fails closed (exit 6) today.

## Changes

1. **(b) Firewall artifact.** A deterministic, offline command (in the existing `ReviewCli` style) that derives from the frozen `/7` manifest a firewall artifact holding only pair identifiers and their partition (no labels, no features), with the split version, the seed, the manifest's sha256 and its own content sha256. Bundle it as a resource of the entity-resolution module (so it ships in the services jar and needs no S3 read), and pin its sha256 in code; a module test recomputes it from the frozen manifest and fails on any difference. Every `/7` command that checks the approval root needs `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain ..."` (host pitfall).
2. **(a) Production firewall entry.** A public API, for example `AdjudicationFirewall.load(): Either[String, AdjudicationFirewall]` (from the bundled artifact, verifying its pinned sha256) and `firewall.admit(pairIds): Either[String, Vector[String]]`, which **refuses any HELD_OUT pair** (and states which count, never which pair texts), admits CALIBRATION pairs and pairs outside the gold set, and is separate from the named held-out evaluation path. Decide and document how a production pair is matched to a gold pair (same stable pair identifier rule as the gold set; if production pairs can describe a gold pair under a different identifier, say how the firewall catches that, for example by the group-key / mention identity, and test it).
3. **(c) Test constructor.** A synthetic constructor usable from services tests that cannot be fed the real manifest (for example it refuses any input whose sha256 equals the frozen manifest's or the bundled artifact's).
4. **(d) In-memory resolver entry.** A resolver entry over in-memory text inputs whose outputs come back as bytes (for services to upload through `ObjectStore` to `curated/entity-resolution/`), instead of `Outputs.write` to a local path; keep the existing CLI path working.
5. **Tests.** A HELD_OUT pair is refused; a CALIBRATION pair and an unknown pair are admitted; a tampered artifact is refused; the artifact contains no label field; the test constructor refuses the real inputs; the in-memory resolver output equals the file-based output for the same input (synthetic fixtures).
6. **Report** the exact API service-engineer will call, the artifact path and sha256, and what is not covered.

## Verification and report

`sbt -batch entityResolution/test` (with the `bgCopyClasspath` setting where needed), then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), real counts and exit codes.

Host rules: one plain Bash command per call (no `cd ... &&`, no `;`, `&&`, pipes or redirects); sbt in the foreground, one at a time; never `dangerouslyDisableSandbox`; no Bash command containing "secret", "credentials" or ".key".
