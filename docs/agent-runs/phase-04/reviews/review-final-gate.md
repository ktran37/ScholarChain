# code-reviewer final gate review (with the human's approval record)

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only review. Record under review: `human-gate-library-hadoop-hadoop-mapreduce-client-common.md`, sha256 `2b1eff5757bc86e940ff6725b860125aebd73b95754e1db6c4b61f23830ea7a9`, 3146 bytes, mtime 2026-11-06 00:32 (the orchestrator recomputed the hash; the reviewer could not run `shasum`). The record was saved by the human, who states they completed it personally; no agent wrote it. Authorship rests on that statement and on the guard's protection of the file name, which the reviewer did not adjudicate.

## Verdicts
(a) Library-approval gate item: **MET.** (b) Overall Phase 4 gate: **APPROVE WITH CONDITIONS.**

## Record versus the declared coordinate (CONFIRMED by Read)
- `org.apache.hadoop:hadoop-mapreduce-client-common`: matches `project/Dependencies.scala:15-16`.
- Version 3.4.1: matches `Versions.hadoop` (reference, no literal).
- Module `modules/hadoop`: declared only in the `hadoop` project (`build.sbt` ~134); the `adversarial` project does not declare it. Orchestrator check after the review: `show adversarial/Test/fullClasspath` contains no `hadoop-mapreduce-client-common` jar (0 hits), and neither do core or entity-resolution (ORCH-RAN).
- Scope `Provided`: matches.
- File name and location: matches amendment A (`human-gate-library-hadoop-hadoop-mapreduce-client-common.md` in the phase folder; constant `hadoop` exists, so no new-constant step).
- The draft and the PREFILLED copy under `drafts/` remain non-authoritative and unsigned.

## Advisory weaknesses of the record (none blocking)
- Body is the orchestrator's prefilled text adopted with two changes (status line and signature "KNT"); no independent edits of substance.
- No `Approved by: name, date` line; no date beside the signature; stale "Prepared for ... confirm before signing" text; a heading "Proposed decisions for personal confirmation" above "Yes" answers.
- The approval is narrow by its own words: local Phase 4 use only; not production approval; no AWS execution authorised; it does not accept Phase 4, the `adversarial` graph change, or any deviation other than the dependency-ordering exception (item 2).
- The human may tidy these; any edit is a human edit.

## Conditions still OPEN (human)
1. Accept or reject the `adversarial` module-graph change (the record excludes it; CLAUDE.md does not list it; recording it would be a `factory-engineer` constitutional change).
2. Accept or reject the recorded Bash edits and the Codex session's out-of-matrix edits (the record accepts only the dependency-ordering deviation).
3. Resolve the empty `ratification.md`; write `human-gate.md` and `commit.txt`.
4. Evidence documents refreshed to show the record exists (done by the orchestrator after this review, see summary section 0f).
5. Keep visible: EMR 7.12.0 / Hadoop 3.4.1-amzn-4 cluster behaviour, MapReduce client jars on the cluster and release-label acceptance (UNVERIFIED, no AWS run); H1 DOI normalization; H2 spaceless-CJK blocking; H3 to H5; Phase 6 Spark/Scala vs EMR. The local job runner demonstrates in-process behaviour only.

## Other
- The reviewer read no findings of overstated approval; the old statements that the record is absent were stale, not overstated (fixed).
- `scripts/` untracked: no git baseline for the EMR change (unchanged caveat).
- Three reviewer shell calls were blocked by its allowlist and not worked around.
