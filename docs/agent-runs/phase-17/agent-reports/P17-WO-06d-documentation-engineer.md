# P17-WO-06d documentation-engineer (repair round 2) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE. All four findings assigned to me are fixed, and each was checked against its evidence first.

OWNER: documentation-engineer

WORK ORDER: P17-WO-06d, repair round 2: `README.md`; `docs/data-lineage.md` line 305 label only; `docs/evaluation.md` R2-6 wording only.

FILES CREATED: none

FILES MODIFIED (sha256 taken after the last edit):
- `README.md`: 7fedf068f3dbd7a520b878b0136c2cc12c9bba04d49d9372d1d0612351d527b8
- `docs/evaluation.md`: bebcb8498f0112f67541dc0a55c3fa0b45fc7780d7df201be5b88e73691152a4
- `docs/data-lineage.md`: 63a0f98a0a38c3478bb0377e606d9bd6929a63485fe78c2dc97562972a5db824

PER-FINDING TABLE

| Finding | Result | What changed and the evidence checked |
|---|---|---|
| R2-1 | fixed | README summary, two limitations and D05 say no DBLP work shared a DOI with an enrichment source in the Phase 15 A and B runs. I reran `doi_overlap.py`: output equals `doi-overlap.txt`; the A and B extract hashes match the A1-r5 manifest (A) and the staging table in `scripts/README.md` (B). The 32 shared IDs are labelled OpenAlex with Crossref (derived). The topic sentence is added: I counted 120 topics over the 40 OpenAlex works. |
| R2-1, scope | fixed | A separate limitation says where linkage is shown: the committed DBLP sample, run locally. From the archived manifest of `run-9e35908d…` (`phase-07/verification/p7-wo-02b`): 40 work IDs in several source records, 8 of 30 authors joined, 6 of 8 mentions mapped, 50 affiliation edges, 120 topic links. It adds that Phase 14 loaded that local output into AWS stores (release record `data`; deployment report section 6), and that the linking itself did not run on AWS. |
| R2-1, lineage | fixed | Only the row label at data-lineage line 305 changed. |
| R2-4 | fixed | The README ranking sentence carries the duplicate-work caveat. I confirmed in `08-ranking.json` that each of the top nine has two publications forming one of four ACM and IEEE DOI pairs, and in the OpenAlex sample that each pair is one OpenAlex record. |
| R2-5 | fixed | Seven placeholders replaced, plus the documentation-engineer row. No placeholder is left in the 18 rows. A note says named work orders are already done at HEAD and how to replay one. |
| R2-6 | fixed | evaluation section 9 item 14: "no record of it being raised was found". README software table lists `openssl` and `jq` for the API block. |

COMMANDS RUN (exit 0 unless noted):
- `python3 -I docs/agent-runs/phase-17/verification/doi_overlap.py`
- read-only `cat`, `sed -n`, `grep`, `ls`, `jq`, `git ls-files`
- two inline read-only Python checks: links, anchors, course text, catalog paths and shell syntax; and the four DOI pairs with the topic count
- `git diff --check` on README.md and evaluation.md; `shasum -a 256`

TEST RESULTS: not run (text only).

VALIDATION RESULTS:
- Links: README 183, evaluation 40, data-lineage 88; 0 broken.
- Course text identical to HEAD apart from the two dated notes; no old anchor missing, no collision.
- Every `.md` path in the catalog exists and is git-tracked.
- All shell blocks pass `bash -n` and `zsh -n`, with no trailing comments.

ASSUMPTIONS:
1. "Derived" rests on the review's arithmetic (40 + 40 + 5 - 32 = 53, and 10,553 and 47,757), which I checked, and on the DOI overlap of 0.
2. The sources of B's 113 accepted work pairs are stated as not recorded.

RISKS:
- `docs/data-lineage.md` is untracked, so `git diff --check` did not cover it.
- The DOI check covers DOIs in the XML only. The README says "by DOI", and no other identifier was compared.
- The README points to section 9 of the final report by number, and the other agent is editing that file. Section 9 and its "stay two works" line were there when I looked (lines 216 and 241).
- README "not run again as a whole" (API block) stays until the final P17-WO-09. D14, D17, D18, tag and video stay for P17-WO-10 and the human.
- The service-engineer and code-reviewer examples name P15-WO-49 and commit a909a40, which are done work.
- No guard block in this round.

MANUAL ACTION REQUIRED: the human records the dataset shortfall, as corrected by R2-1, at the gate.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: final P17-WO-09 (API block, `check.sh`, `sbt clean check`) and P17-WO-10.

NEXT GATE: code-reviewer re-read of the changed lines, then P17-WO-09 and P17-WO-10, then the human Phase 17 gate. These three files are ready for the commit freeze.
