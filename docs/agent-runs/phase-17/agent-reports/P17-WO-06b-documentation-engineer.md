# P17-WO-06b documentation-engineer (repair round 1) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE for this repair round. Every finding assigned to me is fixed, three of them with a wording note. Findings 6 and 13 wait, as ordered.

OWNER: documentation-engineer

WORK ORDER: P17-WO-06b, repair round 1 for `README.md` and `docs/evaluation.md`, from review P17-WO-08 A. Text only, no new result. The review file was missing when I first looked (13:59 CST). I read evidence until it appeared and edited only after reading it.

FILES CREATED: none

FILES MODIFIED:
- `README.md`: sha256 in the last line of VALIDATION RESULTS; 442 lines added against HEAD, 0 deleted
- `docs/evaluation.md`: sha256 08d13af31ccc6eaf7f64bfc5053f28604d1735727ae34b10806d1f9d3308a2f1; 15 added, 2 changed. It was accepted at the Phase 16 gate, so a dated note near the top lists what was added afterwards.

PER-FINDING TABLE

| Finding | Result | What changed and the evidence checked |
|---|---|---|
| 1 | fixed | README summary and Factory limitation name the Codex edits (Phase 4 gate, section 3 item 2), the Codex-written Phase 3 gate, and records copied from drafts (Phase 15 gate line 83; the Part A gate and split records also carry the `cp` from drafts). "No per-file authorship register exists" added. |
| 2 | fixed | D05 is partial. The summary no longer says records are linked to ORCID. Two limitations added: the dataset shortfall and thin linkage. Counts read from both run manifests: 0 of 30 authors joined, 8 mentions NOT_LINKED, 120 topic links, 32 work IDs; ER work accepted 0 with 0 merged (A) and 113 with 71 merged (B). |
| 3 | fixed, one wording note | README limitation, plus evaluation sections 1.2 (leak-free definition), 9 item 14, 11 item 13 and 12. Confirmed: the report has no per-source cell; its keys are byPath, heldOutErrors and so on. Instead of "never mentioned anywhere" I wrote that a search of the Phase 16 Markdown records for "G1 (a)", "per-source" and "D-B (a)" finds nothing, which is what I checked. |
| 4 | fixed | README coverage limitation has the denominators and the model-budget skips. I recomputed 13.9, 48.7, 21.5 and 9.7 % from evaluation 2.1. |
| 5 | fixed, one wording note | One results row and one limitation. The default smoke question is "Who are the most collaborative researchers in distributed systems?" since 2015 (`scripts/smoke-test.sh` line 125), not the course's representative query. README therefore says the representative query was not answered and that no recorded AWS run asks it in full. |
| 7 | fixed | Results row and Scale limitation follow the incident record: one load recorded OUT_OF_MEMORY_ERROR; class and parallelism changed together, so neither gets the credit. |
| 12 | fixed, one wording note | The 10,500 and 47,704 works are `dblp-extract` counts, so they contain no synthetic works. The 53 extra works in each graph are stated, with "5 in the local 10k rebuild, not counted on AWS". |
| 17 | fixed | evaluation 6.1 and 6.2 now state the release times from `capacity.csv` of both B1 attempts, and that the suite computed no delay from them. |
| 20 | fixed | README says which calls were made by hand for the demo script (P17-WO-05 report), that the jar's source commit is not proven, and that the bundle route and the printed lines were not replayed. |
| 21 | fixed | One sentence: the last-entry pointer is in neither commit (checked 7399653 and a909a40), use b4-diagnose, ignore pid 30229. |
| 22 | fixed | Phase 14 teardown (241 destroyed, 2026-11-19, run-status lines 129 to 131) added in three places; D05 notes the manifest still says DRAFT (dataset-engineer, after release). |
| 6, 13 | waits | P17-WO-09a and P17-WO-10. Labels not touched. |

COMMANDS RUN (exit 0 unless noted): read-only `cat`, `sed -n`, `grep`, `ls`, `jq`; `git show`, `git grep` and `git diff` (numstat, check, full diff of evaluation.md); `shasum -a 256`; an inline read-only Python link, anchor and course-text check. Three lookups failed on paths I guessed wrong (a split report, a decisions README, the A3 manifest directory); I found the A3 manifest at `p15-a3-spark-10k-r5/spark/_run-manifest.json`. One command used a pipe (`git show ... | tail`).

TEST RESULTS: not run. This is a text-only round; no sbt, check.sh or Docker.

VALIDATION RESULTS (the script ran before my last two one-sentence edits, which add no link or heading):
- README: 168 relative links, 0 broken. The three targets missing last time now exist.
- evaluation.md: 40 relative links, 0 broken.
- Course text byte-identical to HEAD apart from the two earlier dated notes; no old anchor missing, no collision; no home path.
- `git diff --check` clean, run before the last README sentence edit.
- README sha256 before that edit (one sentence: "No instructor approval of this shortfall is recorded"): 534fd836…9729de. The final value was printed by the `shasum` call in the same batch as this report, so please recompute it before relying on it.

ASSUMPTIONS:
1. The 24 hard negatives are a subset of the 30 identity negatives (split strata 64/6/24/11/9), so 0 false matches over 30 implies 0 over 24.
2. Adding dated text to `docs/evaluation.md` after its gate is in scope, because the work order names it. I found no Phase 16 record or experiment manifest that pins that file's sha256.

RISKS: no guard block in this round. The README now depends on the demo script's replay statements, which the other agent is editing at the same time; please re-read finding 20 against the final demo script. Finding 18's throughput note is in the other agent's files; I did not touch evaluation section 6's throughput.

MANUAL ACTION REQUIRED: the human records the unmet Part A G1 (a) condition and the dataset shortfall at the Phase 17 gate.

BLOCKED-ON OWNER: none. The manifest's DRAFT status line is dataset-engineer's, after release.

BLOCKED-ON EVIDENCE: P17-WO-09a replay results and the P17-WO-10 manifest, for findings 6 and 13.

NEXT GATE: code-reviewer re-read of the changed lines, then P17-WO-09 and P17-WO-10, then the human Phase 17 gate
