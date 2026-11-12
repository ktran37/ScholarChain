# Code review round 10: P7-WO-02b (spark-engineer Work-position author-ID invariant)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** No Spark edit needed. Nothing HIGH or MEDIUM. Finding 1 (LOW) belongs to repair 03 step 3.

## Checks (all PASS unless noted)

| Check | Evidence |
|---|---|
| Enforces `externalIds(source.id) == sourceAuthorId` for the position named by `joinMentionId` | LoaderEdgesJob.scala:291-303 (cogroup by mention ID; `linkedTo` :271-273; `ids.get(s.id).contains(a)` :298, :300) |
| Positions keyed as rule 2 keys them | Both use `t.works` (:248-249, :504-509); (mention ID, work ID) via `ms.find(_.workId == work)` :520 and `w == m.workId` :300; `authorPositions(t.works)` passed at :904 |
| Fails closed | No source or author ID (:295-299; test "nosource" :784); no LINKED state, wrong link or node (test :713-717); empty `joinMentionId` (:274) |
| Reaches `invariantFailures` with a count | `ledger.invariant` (:896-907); `Ledger.invariant` (SparkSupport.scala:388-397); manifest copies `l.invariantFailures` (RunOutputs.scala:789 at HEAD); test count 1 (LoaderEdgesSpec.scala:876-892) |
| Producer-bug test is round 6 finding 1 | Unit (LoaderEdgesSpec.scala:759-779); end-to-end on real job 1 output (:812-873), exactly `{edgeId|authorId}`, no `|mapping` (:873) |
| Mutations | m1 3 of 12 (mutation-m1.log:2-5, :85-86); m2 2 of 12 (mutation-m2.log:2-5, :55-56); reverts OK; logs now include the mutated hunk (closes round 6 NIT 4) |
| sbt check | Started 09:50:28Z after the last edit; `[success]` sbt-check.log:1423; spark 88/88 :1418; `SBT_CHECK_EXIT=0` :1438 |
| IDs and digests unchanged | sample-run-compare.txt:2-3, :7-11, :14 |
| 248 differing files explained | SOUND: 126 Parquet + 8 JSON/crc + 114 lineage/crc; Parquet noise baseline (explain.txt:12); load manifest only `paths` and 49 PARQUET hashes (explain2.txt:3, explain3.txt); +3 stages match new shuffles; run manifest only the invariant name (compare.txt:427-432) |
| LoaderEdgesRule not bumped | ACCEPTABLE with finding 1 (`ruleVersions` equal, compare.txt:24) |
| Scope | Only LoaderEdgesJob.scala, LoaderEdgesSpec.scala, README.md changed; no works export, no new table |

## Findings

1. **LOW.** A run with the new check is indistinguishable from an older-code run except by invariant text (SparkSupport.scala:76 `spark-loader-edges/2` unchanged; same runId and ruleVersions). The repair-02 run has `invariantFailures []` but never ran `|authorId`; once step 3 removes WITHHELD, a loader checking only "invariantFailures empty" would load AFFILIATED_WITH from such a run. Fix: (a) storage requires `invariantsChecked` to contain the exact `MentionMappingInvariant` text, or (b) bump LoaderEdgesRule to `/3`; a core constant would be cleaner. **Orchestrator chose (a); sent to the running repair 03 step 3 (one named constant mirroring Spark's text; core constant noted as a later improvement).**
2. **LOW (scale, optional).** The check shuffles every author position and `t.mentions` twice to check 27 edges (LoaderEdgesJob.scala:248-249, :291-292). Fix: filter `a.externalIds.nonEmpty`, narrow to the edges' mention IDs, or merge cogroups. **Recorded with round 8 finding 6 as a full-scale condition.**
3. **NIT.** No test for a LINKED state with no position (LoaderEdgesSpec.scala:672-674, :769-774); code fails closed today (:300). Optional.
4. **NIT.** Lineage claim names fewer normalizations than explain2_02b.py:19 applies (also masks `MemorySize`/`DiskSize`); not load-bearing (data equality by recordDigests and text hashes).
5. **INFO.** Invariant count is per edge and side (up to 3 keys per edge).
6. **INFO.** The check is slightly stricter than rule 2's string key (exact namespace lookup vs `"$ns/$v"`, :298 vs :507): false refusal possible, never a false pass.

Assumption 1 (files equal baseline.sha256): **confirmed by the orchestrator** (shasum of LoaderEdgesJob.scala and LoaderEdgesSpec.scala equals `verification/p7-wo-02b/baseline.sha256`).

## Blocks (verbatim; none retried in the blocked form)

Seven allowlist or escaping blocks on grep, `git -C ... status`, and `git grep` / piped grep patterns with backslashes or `|` (blocks 1-5 the reviewer's own allowlist errors); Read or a plain form used instead.
