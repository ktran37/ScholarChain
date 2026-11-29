# P17-LATE-02 dataset-engineer: the dataset manifest status line

Issued by the orchestrator on 2026-11-28, at the human's request ("Yes, start them": the cheap fixes against the README's evaluation deductions). Branch `deduction-fixes`; it reaches `main` only after review and the human's approval.

## Problem

`datasets/dataset-manifest.yaml:20` still says `status: "DRAFT: not approved; gate is manifest review by the orchestrator and the human"`. README D05 records "The manifest's status line still says DRAFT". The Phase 3 human gate (`docs/agent-runs/phase-03/human-gate.md`, Decision: ACCEPTED) says "Acceptance covers Phase 3 contracts, configuration and bounded manifests/samples, with the explicit residual risks and downstream gates below. It does not authorize deployment, larger downloads, deletion, real ORCID bulk ingestion or untrusted config."

## Required change (owner: dataset-engineer; `datasets/**` only)

1. Find, from the git history of `datasets/dataset-manifest.yaml` (`git log --follow`) and the human gate records under `docs/agent-runs/phase-03/` and `docs/agent-runs/phase-05/` (for example `human-gate-data-expansion.md`, `human-gate-expanded-manifest.md`; read them, do not edit them), which human record accepted which version of this manifest, and whether the manifest changed after its last acceptance.
2. Replace the status value with an exact, honest statement: which record accepted it (path and decision), at which commit or date, what the acceptance does not authorize (quote the limit), and, if the file changed after that acceptance, which later changes are not covered by any human record. Do not write "approved" for anything a record does not cover. If no record covers this manifest, say so and stop (`BLOCKED-ON EVIDENCE`).
3. Change nothing else in the manifest except a dated note if your schema has a place for one. Do not touch the ORCID entries, samples or scripts.
4. Run the dataset validation tests that cover the manifest (find them; for example under `datasets/` or the scripts the README "verification commands" list for datasets) and paste the real output. If a test pins the old status string, update that test only if it is under `datasets/**`; otherwise report `BLOCKED-ON OWNER` with the owner.
5. List any `README.md` or `docs/**` line that says the status is DRAFT (README D05 and others) for a documentation-engineer follow-up; do not edit them.

No sbt unless a manifest test runs only through sbt (then wait until no sbt process has run for 60 s, `pgrep -f "[s]bt-launch|[F]orkMain"`, and never kill a process). No network access, no AWS call. Do not commit. End with the standard report contract.
