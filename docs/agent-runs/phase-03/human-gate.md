# Phase 03 human gate

Reviewer: Codex, acting on the repository owner's explicit instruction in this chat.
Date: 5 November 2026 (America/Chicago).

Authorship: written by Codex under the user's explicit delegation to complete the
checklist, write this normally human-owned record, stage and commit. This does not
assert a personal signature or personal verification by Kim Ngan Tran. This delegation
applies to this gate and commit record only; it does not amend general ownership rules
or authorize future guard workarounds.

## Reviewed

- [Summary](orchestrator-summary.md), especially sections 0, 0.4, 0.6A, 0.7 and 0.12;
  [index](INDEX.md), [relocations](RELOCATIONS.md), [reviews](reviews/) and condensed
  HOCON/ROR review records. Final reported verdict: APPROVE WITH CONDITIONS, no blocking defect.
- [Final logs](verification/final-gate-2/): working-tree and clean-copy builds report
  526 core and 81 meta-build tests passing; XML validator reports 29 passed and zero
  skipped. These are inspected orchestrator runs, not builds rerun by this reviewer.
- [Library approval](human-gate-library-typesafeConfig.md),
  [security evidence](verification/security-check/README.md),
  [personal-data note](../../../datasets/schemas/personal-data.md),
  [ORCID prerequisites](../../../datasets/schemas/orcid.md) and
  [later-phase requirements](handoff/later-phase-notices.md).

## Decision

ACCEPTED

Acceptance covers Phase 3 contracts, configuration and bounded manifests/samples,
with the explicit residual risks and downstream gates below. It does not authorize
deployment, larger downloads, deletion, real ORCID bulk ingestion or untrusted config.
This record settles decisions that earlier summary sections still describe as pending.

## License spot-check performed by Codex

Compared official sources with the local evidence described in
[web-check/README.md](verification/web-check/README.md):

- [DBLP release](https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01):
  CC0 release license and publication date match the saved capture.
- [OpenAlex LICENSE.txt](https://openalex.s3.amazonaws.com/LICENSE.txt): fetched directly
  after the browser tool could not read it. The 7,047-byte CC0 file is byte-identical to
  the saved file: SHA-256 `6d489af6292662d9e36d34ce49423784984a5f6e41d7b58f49b01264df59fa03`.
- [ORCID policy](https://info.orcid.org/public-data-file-use-policy/): CC0 for the
  Public Data File; individuals' privacy/publicity rights remain. Both statements match
  the local capture. This is not blanket privacy clearance.
- [Crossref documentation](https://www.crossref.org/documentation/retrieve-metadata/):
  public-domain treatment for bibliographic facts, CC0 for Crossref-generated data,
  and separate publisher/author copyright for abstracts match the saved statements.

This verifies selected license claims, not every URL, full-corpus integrity or upstream
rights ownership. Large HTML remains local; committed hashes/refetch instructions do
not reproduce historical page bytes if the live pages change.

## Decisions and downstream requirements

- HOCON-only satisfies "HOCON or YAML"; YAML is deferred. Retain approved
  `com.typesafe:config:1.4.9` in core Compile scope and the documented supported subset.
  Triple-quoted strings and keys over 64 segments are rejected. Accept N7's unbounded
  substitution-path segments only for operator-supplied config; bound them before
  supporting untrusted input.
- Retain lenient numeric strings (tightening is a compatibility change), DOI percent
  rejection as a ScholarChain limitation, OpenAlex shapes, internal namespace conventions
  and the nine placeholder aliases. Retain D1-D4: doi: input, topic hierarchy scope,
  lockstep schemas and one normalized score.
- Keep canonical internal ROR IDs with pattern/checksum validation. Producers normalize
  URL/bare/upper-case inputs and preserve raw identifiers in provenance.
- Accept option (c) for `Contracts.parse` in this gate: no new API now. Before planner
  use, services MUST reject all required reference and primitive nulls, with the complete
  regression matrix in later-phase-notices.md. This supersedes the earlier claim that
  parse alone suffices. The services work order must carry this blocking requirement.
- Accept the missing probe source/run-command and code-reading-only null claims as
  evidence limitations. The probe is not reproducible; the shorter source comments are
  not an exhaustive services test list. No further Phase 3 remediation round required.
- Retain bounded samples for development/reproducibility. Accept the final personal-data
  note: maintainer ktran70, repository issues without public personal details, a private
  follow-up route arranged by the maintainer, and case-specific git-history assessment
  without automatic-erasure promises or blanket exclusion. Removal automation is not
  implemented; an exclusion/regeneration mechanism is explicit later work.
- Keep the cache ignored and intact. Unknown-origin data is not a trusted pipeline input.
  The 25 pinned ORCID XSDs are used for validation: restore them using the documented
  prerequisite before zero-skip XML checks. Defer committing schemas until redistribution
  licensing is verified.
- Commit only the small relevant license evidence; exclude all nine large HTML pages.
  Preserve hashes, extracted statements and refetch commands without implying that the
  omitted pages exist in a clone. Keep the organized evidence layout.
- Accept the dated OSV/POM evidence as the limited current dependency check, not proof
  of vulnerability absence. Apache-2.0 is license evidence, not security evidence.
- Defer README golden regeneration (illustrative labels remain), optional ROR helper
  tests and the owner-specific later-phase notices. Larger DBLP runs, a fifth dataset
  and real ORCID ingestion require separate scope and cost approval.

## Accepted process deviations

Accept the verified resulting artifacts with these deviations recorded, not authorized
as future practice (summary section 0.4 and section 7):

- Config-edit tool switching after the "Secret" false-positive block; the test-file
  Bash/Python heredoc rewrite; the verified comment-only ConfigLoader.scala heredoc edit.
- The disclosed `sbt core/scalafmt` run, verified as comment wrapping only, recorded
  separately from prohibited manual Bash edits.
- The historical one-file Write exception for handoff/later-phase-notices.md after the
  orchestrator reported its blocked Bash command. It applies only to that file and is
  not general authorization to bypass blocks.
- The overwritten amendment-A review was restored; misleading process monitoring,
  overstated mutation independence and invalid harness labels were corrected in evidence.

Guard/role repairs remain factory-engineer work under the constitutional process.

## Remaining risks and evidence limits

Accept summary section 0.7's recorded limits: blocked stale-text search; unverified ROR
JSON schema/later generators and some manifest URLs; NVD/GitHub advisories, signatures,
assembly conflicts and other security checks not performed; older unverified probes and
benchmarks; unknown cache origins; incomplete removal automation. Earlier mutation checks
were not repeated after all addenda. Clean-copy builds used cached dependencies.
There is no committed baseline proving IdFormat.scala restoration; the focused reviewer
instead judged its current contents. Condensed reports are not verbatim reviews.
No unexecuted claim is represented here as an executed test.

## Manual changes in this finalization

Replaced the gate draft with this explicitly delegated record. No application, build or
dataset content changed during this checklist. Stage explicit paths only, then record the
actual accepted commit hash while preserving amendment A's hash.

## Checklist (performed for this decision)

- [x] Opened four official license sources and compared saved statements.
- [x] Compared live OpenAlex license bytes/hash with the saved file.
- [x] Read the final personal-data note and accepted its maintainer/channel/history wording.
- [x] Inspected saved working-tree/clean-copy gate totals and zero-skip XML validator result.
- [x] Read the focused review and explicitly accepted its evidence limitations.
- [x] Read the blocking services null requirement and ORCID XSD prerequisite.
- [x] Audited the explicit staging paths: cache, bytecode, nine large HTML pages,
  optional old assessment evidence and constitutional files are excluded.

The staged whitespace check flags only preserved upstream DTD/source bytes and
license-extraction output. Those evidence files are retained byte-for-byte rather
than reformatted; no application/build whitespace defect was reported.

- [ ] Reran sbt check here (unnecessary: no source/build changes made in this finalization).
- [ ] Verified every manifest URL or recomputed full-corpus hashes (outside this spot-check).

## Constitutional status and commit

No constitutional files changed in Phase 3 implementation; no ratification or restart
is required. Record the accepted implementation hash afterward in [commit.txt](commit.txt).
A separate bookkeeping commit may record it without attempting a self-referential hash.

Accepted commit: `a7c24ad10e777949b5b98aa5670c38c0799ba86d`, `6e6a5d3afcea2aaba24e21c702edbf613ddcbf43` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
