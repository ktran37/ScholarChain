# Agent report: hadoop-engineer, P5-WO-POST-ACCEPT-M1

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript a4ae5a7e29b805785). The text below the rule is the agent's own words, unedited.

---

I rewrote the coarse-block paragraph in `/Users/ktran/Documents/GitHub/ScholarChain1/modules/hadoop/README.md`. It now says what a dropped coarse block loses, gives both cases, and keeps the "unmeasured" statement next to it. I also added the optional L1 note to the CJK section's "Known limits" sentence. No code, constants or tests were changed, and sbt was not run, as the work order asked.

**Do I agree with the reviewer: yes, on both cases and on the drop behaviour.**
- **Keys (`CjkNameKeys.scala`, lines 99–104):** WHOLE is emitted for 1 <= n <= 16. PREFIX2 and SUFFIX2 are only emitted when `n >= 3`. FIRST1_LEN (coarse) is emitted for `n >= 2`.
  - Case 1: 王伟 and 王偉 have different WHOLE keys and no PREFIX2/SUFFIX2 keys, so `王:2` is their only CJK link.
  - Case 2: 王小明 and 王大红 differ in WHOLE (王小明 / 王大红), PREFIX2 (王小 / 王大) and SUFFIX2 (小明 / 大红), so `王:3` is their only CJK link.
- **Drop (`BlockingLogic.scala`, lines 381–384, 446–450, 457–478):** for a coarse block the bound is `min(maxBlockSize, CoarseBlockSizeCap=200)`. When it is exceeded the buffer is cleared, nothing more is buffered, and no candidates are emitted. One `BLOCK_SUMMARY` row with `COARSE_BLOCK_DROPPED`, `candidatesEmitted: 0` is written and `NAME_CJK_COARSE_BLOCKS_DROPPED` is counted. So the drop is visible, but those pairs are lost unless some non-CJK block type also links them.
- **One extra correction in the same paragraph:** the bound is `min(maxBlockSize, 200)`, not always 200. The default `maxBlockSize` is 500 (`RunConfig.scala:113`), so the old wording ("more than 200", "exactly 200 is kept") was only right under the default. The new text says "the bound (200 with the default `maxBlockSize` of 500)".
- **L1, checked:** `CjkNameKeys.Version` appears only at `CjkNameKeys.scala:36`, and is referenced nowhere else in `modules/hadoop/src`. `PipelineDriver.RuleVersions` (lines 136–141) records only `BlockingLogic.RuleVersion` for the blocking job.

**Paragraph BEFORE (verbatim):**
```
Coarse block: the reducer buffers at most `min(maxBlockSize, 200)` members of a
`NAME_CJK_FIRST1_LEN` block. A block of more than 200 members is DROPPED, not chunked: no candidate
is emitted, `NAME_CJK_COARSE_BLOCKS_DROPPED` is counted (not `OVERSIZED_BLOCK`), and one
`BLOCK_SUMMARY` row with `reasonCode` `COARSE_BLOCK_DROPPED`, the size and `candidatesEmitted: 0` is
written to `block-overflow`. Nothing is lost: the same names remain in the WHOLE/PREFIX2/SUFFIX2
blocks. A block of exactly 200 is kept.
```

**Paragraph AFTER (verbatim):**
```
Coarse block: the reducer buffers at most `min(maxBlockSize, 200)` members of a
`NAME_CJK_FIRST1_LEN` block. A block of more than that bound (200 with the default `maxBlockSize`
of 500) is DROPPED, not chunked: no candidate is emitted, `NAME_CJK_COARSE_BLOCKS_DROPPED` is
counted (not `OVERSIZED_BLOCK`), and one `BLOCK_SUMMARY` row with `reasonCode`
`COARSE_BLOCK_DROPPED`, the size and `candidatesEmitted: 0` is written to `block-overflow`. A block
of exactly the bound is kept. The drop is counted, but its candidate pairs are LOST: the
WHOLE/PREFIX2/SUFFIX2 blocks still stand, yet a pair that only the coarse key links gets no
candidate from any CJK block (it can still come from another block type such as
`AFFILIATION_SURNAME`, `COAUTHOR_CONTEXT`, or a Latin key of a mixed name). Two cases:
(1) a 2-code-point name has no PREFIX2 or SUFFIX2 key (`n >= 3` only), so the coarse key is its
only CJK link to a differently spelled name of the same first character, for example the
simplified/traditional pair 王伟 / 王偉 listed under Known limits below; (2) names of 3 or more code
points that share only the first code point and the length (for example 王小明 and 王大红) share no
WHOLE, PREFIX2 or SUFFIX2 key and are linked only by the coarse key. For common surnames (王, 李,
张) at real DBLP or OpenAlex scale a `<first>:<n>` block will very likely exceed the bound, so the
coarse key will rarely produce candidates there. How many pairs this loses is unmeasured (see
"recall on real data is unmeasured" below; the committed samples contain no CJK author names).
```

**Known-limits sentence, text appended** after "...byte-identical to before)":
```
; a dropped coarse block loses the pairs only it links (see
"Coarse block" above); `CjkNameKeys.Version` (`name-keys-cjk/1`) appears in no provenance field
or run-manifest entry (the blocking job records only `BlockingLogic.RuleVersion`
`hadoop-blocking/2`), so the CJK key-policy version of an output is implied by the blocking rule
version, not recorded on its own.
```

STATUS: DONE
OWNER: hadoop-engineer
WORK ORDER: P5-WO-POST-ACCEPT-M1. Reword the coarse-block paragraph of `modules/hadoop/README.md` "CJK name keys" so it states what a coarse-block drop loses, with the two cases, keeping "recall unmeasured" next to it; check the reviewer's reading against the code; optionally note L1 in the known limits. Documentation only.
FILES CREATED: none
FILES MODIFIED: /Users/ktran/Documents/GitHub/ScholarChain1/modules/hadoop/README.md
COMMANDS RUN:
- `grep -n ... modules/hadoop/README.md; find modules -name CjkNameKeys.scala -o -name BlockingLogic.scala` (exit 0)
- `sed -n 1,140p CjkNameKeys.scala; grep -n ... BlockingLogic.scala` (exit 0)
- `sed -n 375,480p BlockingLogic.scala; grep -rn "name-keys-cjk|CjkNameKeys.Version" modules/hadoop/src/main` (exit 0)
- `grep -rn "CjkNameKeys\.Version|name-keys-cjk" modules/hadoop; grep -n maxBlockSize README.md; sed -n 551,600p README.md` (exit 0)
- `grep -n` block-type constants in BlockingLogic.scala (exit 0)
- `grep -rn` maxBlockSize / RuleVersion in modules/hadoop/src/main; `git status --short modules/` (exit 0)
- `grep -n "DefaultMaxBlockSize *=" RunConfig.scala` (exit 0)
- `git diff --stat && git diff modules/hadoop/README.md` (exit 0)
- Edits were made with the Edit tool only (four edits, all to modules/hadoop/README.md).
TEST RESULTS: not run. This is a documentation-only change, and the work order said not to run sbt because another agent holds the sbt lock this round; the orchestrator runs the final `sbt check`.
VALIDATION RESULTS: I checked every claim in the new text against the source. CjkNameKeys.scala lines 36, 41, 99–104. BlockingLogic.scala lines 164–172, 381–384, 446–450, 457–478. RunConfig.scala line 113 (DefaultMaxBlockSize = 500). PipelineDriver.scala lines 136–141 (RuleVersions). `git diff` shows that only `modules/hadoop/README.md` changed among the paths I own. The root `README.md` diff and the `docs/agent-runs/**` diffs were already in the tree and are not mine.
ASSUMPTIONS:
1. The "Known limits:" sentence inside the CJK section is the right place for the L1 note, rather than the module-wide "## Known limits" list, because it sits next to the existing CJK limits.
2. "Very likely exceed the bound" for 王/李/张 at real scale is the reviewer's estimate, and the README keeps it as a likelihood with no measured number; this module has no measurement for it.
RISKS:
- The code string at `BlockingLogic.scala` line 474, `"fallback" -> "none: coarse last-resort key; the WHOLE/PREFIX2/SUFFIX2 blocks stand"`, is written into every `COARSE_BLOCK_DROPPED` summary row. It is literally true, but a reader may take it to mean nothing is lost. I left it alone because this work order forbids code changes; any change would be a separate hadoop-engineer work order with a test, and it would change `block-overflow` output bytes.
- No hook or permission blocks occurred.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of M1 (and the optional L1 note) against `review-post-accept-C-2026-11-10-code-reviewer.md`; the orchestrator's final `sbt check` for this round.
