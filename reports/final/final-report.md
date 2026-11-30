# ScholarChain final report

Temporal coauthorship analytics with evidence-backed Graph-RAG, built by a controlled agentic software factory.

Student: Kim Ngan Tran. Course: CS 441. Written under P17-WO-05 on 2026-11-24, at commit `ad262f3`; the final test run at `b84f7ba` was added under P17-WO-11. The report adds no new AWS measurement. Phase 15 results come from [experiments.md][exp]; Phase 16 results come from [evaluation.md][eval]; other numbers name the file they come from. The results of the Phase 17 redeploy (2026-11-29 to 2026-11-30: deploy, two rollback legs, Experiment G and the teardown) were added under P17-RD-WO-06 from their recorded evidence ([run status][rs17], [experiments.md][exp] sections 2.8, 4.4, 5 and 7). Times are UTC unless stated.

Every claim about the system is in one of three classes, and the words are used in this sense throughout:

- **on AWS**: shown on the live course stack in us-east-1 with real DBLP data, 2026-11-21 to 2026-11-23, or in the Phase 17 redeploy of 2026-11-29 on the committed Phase 7 sample (real DBLP records with OpenAlex and Crossref samples); no EMR run took place in that window. The inputs also include three synthetic ORCID records, so the counts include a few synthetic ORCID works (5 in the local rebuild of A's graph, [evaluation.md][eval] section 3.1);
- **locally**: shown by tests, fixtures or a run on one machine;
- **designed**: built or configured, but not exercised.

**State of the system.** No stack is live. 242 resources were destroyed on 2026-11-23 ([inventory][inv15]), and the one Phase 16 resource was removed on 2026-11-24 ([inventory][inv16]). The Phase 17 redeploy ran from 2026-11-29T09:31:30Z and its 251 resources were destroyed on 2026-11-30, leaving Terraform state at 0 and the read-only role ([cleanup log][cexe17], [inventory after][inva17]).

### Summary of outcomes

| Question | Outcome |
|---|---|
| Does the pipeline run on AWS with real data? | Yes, at about 10,500 works (A) and about 50,000 works (B). **B as designed FAILED at its last stage**, the Neptune load; a separate follow-up run completed it |
| Are the three research questions answered? | Spark computed the metrics for all three on AWS. The live API answered coauthor and connection questions about **named** researchers. It answered **no ranking** question, and no live bridge question is recorded (section 2) |
| Are answers trustworthy? | Every edge, path, publication, identifier and number checked in verified claims **agreed with the project's own data**: edges, paths, publications and identifiers with the local rebuild of the graph, numbers with the cited evidence. They were not checked against Neptune or an outside source. 19 of 60 claims failed the system's own wording check, and whether they were true is unknown (section 18) |
| Is entity resolution good? | No wrong decision on the held-out set. Recall is 0.875 (identity) and 0.636 (works), on small sets; a human condition on the held-out report was not met (section 8) |
| Were three real enrichment datasets linked? | **No.** Two real ones (OpenAlex, Crossref) were processed on AWS. **None of their records joined a DBLP work by DOI in the A and B runs**; they do join locally, on the committed DBLP sample. The ORCID records are synthetic and link to nothing by design; a bounded real subset of 63 public ORCID records was used in one local rerun only, with its people not identity-resolved (section 3) |
| Did it scale? | EMR and the embedding worker scaled out and in. The API never scaled out in Phase 15's D; **in Phase 17's G it scaled out 1 to 3 and back in to 1**. **The graph service did not scale** in G (section 17) |
| What did it cost? | $6.89 billed at the last reading (2026-11-30, read by the human), a lower bound, against a $25 cap; $4.41 at the 2026-11-23 reading. The Phase 17 redeploy is estimated at about $3.5 to $4.4 from public prices; the billed change between the two readings is +$2.48 (section 20) |

### Where the Phase 17 items are

| Phase 17 item of the [course assignment][p17c] | Section |
|---|---|
| problem, motivation | 1, 2 |
| architecture | 4, 10, 12, 13, 14; diagrams in [architecture.md][arch] |
| implementation | 7 to 15 |
| agentic workflow | 4, 5, 6, 19 |
| experiments, results | 8, 9, 17, 18, 19 |
| costs | 20 |
| failures | 21 |
| lessons | 24 |
| limitations | 22, 23 |

## 1. Problem and motivation

Publication counts do not describe collaboration. A researcher with one hundred papers and the same three coauthors is structurally different from one with thirty papers and eighty coauthors, and a researcher with few coauthors can still be the only bridge between two groups ([course assignment][capc], "Required final capability"). Answering such questions needs three things at once: decisions about which records are the same person, graph computation at a scale where one large author team expands into many pairs, and answers that a reader can check.

The last need is the reason for the design. A language model can phrase an answer, but it cannot be the source of a count or a path. In ScholarChain every count, path and score is computed by batch code and stored with its run ID. The identities under those numbers are not fully deterministic: entity resolution lets a model decide a bounded set of pairs (91 in each of the A and B runs, section 8), and other verdicts give other researcher IDs ([answer quality][aq], rule on model-adjudicated pairs). At query time the model chooses an operation from an allowlist and words the result. A verifier that is not a model then compares each claim with the stored record and removes what it cannot support. A question without stored evidence is refused.

The second motivation is the method. The software was written by agents under a constitution in which one agent owns each artifact, hooks enforce what prose cannot, and a human holds every gate. The report treats this factory as a system to be measured, with its own failures (sections 4 to 6 and 19).

## 2. The three collaboration research questions and required metrics

The metrics are `P_r` (publications), `C_r` (distinct coauthors), `T_r` (coauthor occurrences), `A_r` and `M_r` (average and maximum coauthors per paper) and `W_r` (weighted degree). Each is stored per researcher and time window, and no composite score exists. Edges carry the joint count, first and last year and supporting works. Paths, components, communities, the participation coefficient, sampled betweenness and coreness are stored with their algorithm names. Definitions are in [graph-analytics.md][ga], sections 3 and 5.

**What the batch pipeline and the live system each gave:**

| Research question | Batch, on AWS (Spark) | Live API, on AWS (A's data) |
|---|---|---|
| 1. Breadth and team size | Computed: 11,271 researcher-window rows (A) and 86,575 (B) | **Named researchers only.** Answers carry `C_r`, `W_r`, `A_r`, `M_r` and the largest-team works. **No ranking was answered**: one 504, then abstentions |
| 2. Connectivity | Computed: components, distance estimates, benchmark paths | Coauthor questions: 13 of 15 answered. Connection questions: 8 of 9 answered, but 3 of the 8 (p03, p07, p08) lost the connection claim itself |
| 3. Bridges | Computed: 8,356 bridging researchers and 17,770 cross-community edges in B | **Not asked.** No question of the E set and no recorded live run asks for a bridge ranking |

Locally, the Phase 9 benchmark asks 46 questions of the 86-work sample with a deterministic model and in-memory stores, and 44 pass ([Phase 9 gate][g09]). In that sample communities equal components, so its bridge scores are 0 ([graph-analytics.md][ga] section 10) and it shows the machinery, not a finding about bridges.

Sources: rows and edges, [combined A][ca] and [combined B][cb] (`spark.entries`); bridges, [B3 run manifest][b3man] (`jobs`, `bridges`, `bridgingResearchers/*`); live counts, [experiments.md][exp] section 2.6 and [evaluation.md][eval] section 5; rankings, [run log][rs] lines 190 to 194.

Three causes of the missing rankings are recorded ([run log][rs] lines 190 to 194). A ranking reads at most 500 candidates, but A's windows 1996-2009 and 2010-2029 hold 4,939 and 6,306 researchers, so the stage truncates and the workflow abstains. A topic ranking has no candidates, because the run holds only 120 topic links, all on OpenAlex works that are not DBLP works (section 3). In the 1960-1995 window (26 researchers) the ranking ran, but the model's sentence was not the canonical rendering, so the verifier removed it. The course assignment's representative query (top ten in distributed systems since 2015) was therefore **not answered on AWS**. The names ranked first in A and B are not recorded in the repository: the result tables were in S3 and were destroyed at teardown.

## 3. Dataset selection and licenses

DBLP is the seed, because it gives clean ordered author lists. Four datasets are in the manifest and the pipeline: DBLP and three enrichment sources (OpenAlex, Crossref, ORCID). In the committed samples and every AWS run **only two of the enrichment sources, OpenAlex and Crossref, supplied real records**. The course asks for at least three additional real datasets to be linked, so **this requirement is not met**, and no instructor approval of the shortfall is recorded. The ORCID input of the committed samples and of every AWS run is "three invented researchers" that "deliberately reference no real DBLP, OpenAlex or Crossref work" ([manifest][dm], ORCID `subset_rule.sample`), a privacy choice, and links to nothing. In those runs real ORCID iDs enter only as identifiers already present in the other sources. A bounded real subset was used once, locally (P17-LATE-04): 63 public ORCID records fetched on 2026-11-28 for iDs that the committed samples publish, held only in a git-ignored cache. The human deletes that cache and the local run outputs that hold real ORCID data after the course grade is final and no later than 2026-12-31 ([approval][orgate]). They were processed in one local rerun of the committed-sample pipeline, not on AWS. There, work IDs in several source records went from 40 to 45, but ORCID people were not identity-resolved, so the rise in researchers (205 to 3,576) is inflation, not linkage. No instructor approval of the subset is recorded ([manifest][dm], ORCID `subset_rule.integrated_run`; [report][l04c]; [README][readme], "Known limitations"). A "strong" portfolio of five or more was not reached either, because no license was read for a fifth ([manifest][dm], `selection.gap_to_strong_submission`).

| Dataset | Version | License as recorded | What the AWS runs used |
|---|---|---|---|
| DBLP | release 2026-11-01 | CC0 1.0; ODC-By 1.0 secondary | real head prefixes: 4,446,033 bytes (A), 25,315,029 bytes (B) |
| OpenAlex | snapshot 2026-10-14 | CC0 1.0 | a bounded real sample of works and authors |
| Crossref | public data file 2026-03; REST sample | metadata public domain (CC0 as described by Crossref); abstracts stay under copyright and are removed from committed records | a bounded real sample |
| ORCID | 2026-10-13 | CC0 for the public data file; individuals' privacy and publicity rights not waived | **three synthetic records only**; no real ORCID record is committed |

Sources: [manifest][dm] (`license`, `snapshot` of each entry); prefixes and inputs, [experiments.md][exp] section 1.2. The manifest validator was replayed for this report: 25 passed, 0 failed, 1 not run (XML validation), 37 values marked NOT-OBSERVED with a reason. The handling of personal data is in [personal-data.md][pd].

**On AWS, no enrichment record joined a DBLP work by DOI in the A and B runs.** The OpenAlex and Crossref samples were requested for the first 40 DOIs of the committed DBLP *sample*, and the A and B prefixes hold other records. A check of the inputs finds 0 shared DOIs between either prefix and either sample ([output][doi], [script][doipy]; replayed for this report, same output). The two prefix files are untracked, so a fresh clone can check only the committed sample; their sha256 values in the output equal the run inputs' (A: [scripts/README.md][scr] "Staging before Experiment A"; B: [combined B][cb] `inputChecksums`, in base64):

| DBLP input | DOIs in it | Shared with OpenAlex | Shared with Crossref |
|---|---|---|---|
| A prefix (`head-496732`) | 9,664 | 0 | 0 |
| B prefix (`head-4340672`) | 55,218 | 0 | 0 |
| committed DBLP sample (76 records) | 69 | 32 | 40 |

| Linkage counter, A and B runs on AWS | A | B |
|---|---|---|
| Work rows that are not from DBLP | 53 of 10,553 | 53 of 47,757 |
| Work IDs found in several source records: **all OpenAlex with Crossref, none with DBLP** (derived) | 32 | 32 |
| Enrichment authors joined to a researcher | 0 of 30 | 0 of 30 |
| Author mentions with an enrichment ID | 8, all NOT_LINKED | 8, all NOT_LINKED |
| Topic links exported, all on the 40 OpenAlex works (derived) | 120 | 120 |
| WORK pairs accepted by entity resolution | 0 | 113 |
| Works merged away | 0 | 71 |

Source: [A3][a3man] and [B3][b3man] run manifests (`jobs` `canonical-tables` and `loader-edges`); accepted pairs, [combined A][ca] and [combined B][cb] (`er.decisionsPerTask.WORK`). Derivations: the first row is all selected works minus `WORKS_EMITTED.dblp-extract`. The 85 enrichment rows (`WORKS_EMITTED.source-normalize`; 40 OpenAlex, 40 Crossref and 5 synthetic ORCID) minus the 32 DOIs that both samples hold give the same 53, which leaves no overlap with DBLP. The OpenAlex sample holds exactly 120 topics on its 40 works. So in the A and B runs no topic reaches a DBLP work, and A shows no work, topic or enrichment-author link between DBLP and an enrichment source. Which sources the accepted identity pairs (983 in A) and B's 113 accepted WORK pairs join is **not recorded**.

**Where linking is shown.** Locally, on the committed real DBLP sample: 40 of its 69 DOIs occur in the enrichment samples, and the local Hadoop pipeline reads 158 work records and selects 86 works ([comparison][hcmp]). Phase 14 loaded Spark output made locally from that sample into the AWS stores and answered a query from it ([release record][rel14], `data.kind`; [Phase 14 report][rep14]). That shows the stores serving linked sample data. It is not the A or B pipeline, and the linking itself ran on a laptop.

Two properties of the data limit every later result. Both DBLP prefixes hold `reference/` and `data/` records, with no conference or journal papers. And B is a longer prefix of the same file, not a random sample ([experiments.md][exp] sections 2.3 and 6).

## 4. Agentic software factory architecture

The main Claude Code session is the orchestrator. It routes work orders to 18 subagents, which cannot call one another. Each works in a fresh context, writes only its own paths and returns a fixed report contract. Four hooks act as policy: a guard that blocks destructive commands, secret reads and out-of-territory writes; a formatter; a Stop hook that refuses to finish while source is newer than the last passing `sbt check`; and a validator of the agent files. The diagram is in [architecture.md][arch] section 1, and the ownership map is [docs/agents.md][agents].

This shape was chosen because prose rules alone are weak: a role file can say "never apply Terraform", but the guard can refuse it. The limits are stated in the repository: the guard is a text matcher, and `Bash` can write files that the write fences protect. The human accepted those gaps in writing ([docs/agents.md][agents], "Known gaps").

## 5. Authority and ownership design

Each artifact class has one writer ([docs/agents.md][agents], "Ownership map"). An agent asked for another agent's file declines, names the owner and returns `BLOCKED-ON OWNER`; missing proof returns `BLOCKED-ON EVIDENCE`. `code-reviewer` has no write tools. The constitution is written only by `factory-engineer`, takes effect after human ratification and a restart, and cannot be self-ratified. One ratified amendment split the version ledger so that a new library needs a human-written record before any agent may add it ([ratification][rat3]).

The boundaries were exercised in this phase too: the incident agent returned `BLOCKED-ON EVIDENCE` because its work order did not exist yet, and guessed nothing ([report][wo04r1]).

**Instances where the boundaries did not hold**, disclosed in the records:

- A separate **Codex** session, not bound by this repository's hooks, edited build files, `modules/core`, `modules/hadoop`, tests and scripts in Phase 4, and added a dependency before its approval record existed. The human accepted this as a recorded exception ([Phase 4 gate][g04], section 3).
- The Phase 3 gate record was written by Codex under the owner's explicit delegation, and says so ([Phase 3 gate][g03]).
- Claude subagents sometimes edited source with `Bash` and Python, which the fences do not cover; each case was disclosed and accepted ([Phase 4][g04], [6][g06] and [7][g07] gates).

## 6. Human gates and repair loops

Nothing moved to the next phase without a human decision. The `--execute` runs that apply a plan, stage input, or run the pipeline, a batch task, an experiment or a cleanup each needed a signed record committed before the run; Phase 15 alone has 72 such records ([Phase 15 gate][g15]). **Other AWS activity ran without one**: plans and read-only reads, smoke tests (which call the paid model), two extra smoke queries recorded as "exploration, not a recorded experiment" ([run log][rs] line 196), and the human's hand changes in Phase 14, including the upload of the sample run and the secret values ([Phase 14 gate][g14]), and the human's hand uploads of the other pipeline inputs in Phase 15 ([staging steps][scr]; [run log][rs] lines 102, 125, 142 and 224). Agents never ran `--execute` on AWS; the human did.

| Phase | Decision | Accepted commit |
|---|---|---|
| [00][g00], [01][g01], [02][g02] | accepted | `5977412`, `b37c1e0`, `7e4fd00` |
| [03][g03] (record written by Codex under delegation) | accepted | `6e6a5d3` |
| [04][g04] | accepted, with documented exceptions | `5d6506a` |
| [05][g05], [06][g06], [07][g07] (Part A), [08][g08] | with conditions | `37bf476`, `eb65008`, `6ca2361`, `8e5fdd4` |
| [09][g09], [10][g10], [11][g11], [12][g12], [13][g13] | with conditions | `820ee3d`, `63a162f`, `46955da`, `a2e262c`, `f0a1f84` |
| 13b [Part A][g13a], [Part B][g13b] | with conditions | `9835ea9`, `c6668b9` |
| [14][g14], [15][g15], [16][g16] | with conditions | `224d41b`, `294d968`, `7ab9d62` |

A defect goes to the owner, the fix is tested and reviewed, and the human decides again. The Phase 15 repairs are the fullest example: [pipeline][rep1], [Experiment B restarts][rep2] and [the Neptune load][rep3]. Repair counts by phase are in [evaluation.md][eval] section 7.1 (M5).

### 6.1 The four authorship classes

The repository holds no per-file register of these classes, so the table says what the records support and where they are silent.

| Class | What the records show |
|---|---|
| Agent-generated, accepted without code change | Work orders with no repair or follow-up unit: by the linked-only rule, between 0.667 and 1.000 of first-pass units for every agent except `deploy-engineer` (0 of 1); by the strict rule much lower (section 19). **A per-file list is not recorded** |
| Agent-generated, repaired by another agent | Findings came from `code-reviewer`, `test-engineer` or a live run; the repair was then written by the owning agent, not by the finder ([15.1][rep1], [15.2][rep2], [15.3][rep3], [16][rep16]). The Phase 4 Codex edits to agent-written files are the case where a different tool changed them |
| Agent-generated, manually edited | The gates that record this state "none" to repository files, apart from signing. The exceptions stated are a date typo fixed with `sed` in the B2 records, and test files parked with `git stash` ([15][g15]). The human stated that no agent artifact needed a substantial rewrite ([Phase 16 run log][rs16]; a statement, not a script count) |
| Human-authored | The decisions and the signed approval and gate records. Most were copied from drafts the orchestrator prepared ([15][g15]), and **the Phase 3 gate record is an exception: Codex wrote it under delegation, and it does not assert the human's signature or verification** ([03][g03]). Also the professor's approval request, the review of all 283 gold labels (the 83 part-2 labels had suggestions, 71 of them from fixed templates, [addendum][lab]), the check of 42 retrieval labels and 21 answer ratings ([16][g16]) |

Phase prompts were assembled by the orchestrator from the human's start message and the phase work order of the [course assignment][course]. The `agent-report.md` and `prompt.md` indexes of several phases were assembled **after** those phases closed and are labelled so ([Phase 17 prompt][p17], decision D6).

### 6.2 Contribution statement

The repository is the work of one student. All 194 commits up to `ad262f3` have one author (`git log --format=%an`). The signed records name one person, except the Phase 3 gate above. The instructor's announcement of individual or team mode is not recorded in the repository.

| Area | Contribution |
|---|---|
| Architecture and decisions | Kim Ngan Tran (decisions, scope and budget); agents drafted options |
| Prompting and ratification | Kim Ngan Tran; the orchestrator assembled prompts and drafts |
| Implementation | Claude Code subagents, by owner; Codex in Phase 4 as disclosed above |
| Implementation review | `code-reviewer` verdicts; the human decided at each gate |
| Datasets | `dataset-engineer`; license spot-check in Phase 3 by Codex under delegation; label review by Kim Ngan Tran |
| Experiments | prepared by `experiment-engineer`; run on AWS by Kim Ngan Tran |
| Documentation | `documentation-engineer`, reviewed by `code-reviewer` |
| Demonstration | Kim Ngan Tran (recorded by the human on 2026-11-30 from archived evidence and the results of 2026-11-29, with no live stack; [demo script][demo]; video: <https://youtu.be/5lEImj1jUN8>) |

## 7. Hadoop pipeline

**Why Hadoop MapReduce.** First-stage ingestion is record-at-a-time parsing followed by grouping on a key. A custom input format keeps XML records whole across byte splits, the shuffle groups candidates without one machine holding them, and counters and reject files come with the model. Identity is **not** decided here.

Five jobs run in order: `dblp-extract`, `source-normalize`, `identifier-join`, `team-pair` and `blocking`. Their inputs, keys, reducers, counters, reject codes and idempotency rules are in the [Hadoop module README][had]. A malformed record is counted and written to `rejects`; it is never dropped silently. Oversized blocks become overflow records with no pairs emitted. A team above `maxTeamSize` (default 100) gets a `team-overflow` record and no `pair-candidates` row. Since late fix P04-LATE-01 (commit `0571b51`, 2026-11-28) the `team-pair` job also writes all n(n-1)/2 canonical pairs of such a team, streamed, with the record, key and provenance of `pair-candidates`, to `team-pair/large-team-pairs`, up to 10,000 members; above that only the overflow record is written and `LARGE_TEAM_PAIRS_SKIPPED` is counted. `pair-candidates`, the export and Spark are unchanged, so Spark never reads these pairs ([Hadoop module README][had], streams table, `overflow-v1` and bounds). The change is shown **locally** only: by tests (`sbt check` exit 0, 4,986 tests, 0 failed, 1 skipped) and by the local job runner. The human's approval plans no EMR run for it ([approval][gl04], [report][l04]), and none took place in the Phase 17 redeploy ([redeploy plan][rplan17], EMR row; [deployment report][dep17]). The AWS runs A and B predate it, so their pair counts below are `pair-candidates` only (B had 38 oversized teams; [data-lineage.md][lin] section 9).

| Counter, on AWS | A (A1-r5) | B (B1 attempt 8) |
|---|---|---|
| Works extracted | 10,500 | 47,704 (2,295 rejected) |
| Selected works, all sources | 10,553 | 47,757 |
| Coauthor pairs | 7,250 | 370,176 |
| Match candidates | 518,867 | 774,173 (cap K=5; 3,193,055 dropped) |
| Failed map and reduce tasks | 0 | 0 |

Source: [combined A][ca] and [combined B][cb] (`hadoop.workCounters`); dropped candidates, [experiments.md][exp] section 2.2. A's counters were identical in all five attempts ([experiments.md][exp] section 2.1). The cap K=5 is a deviation: without it B's entity-resolution input measured about 4.30 GB locally and would not fit the task limit ([experiments.md][exp] section 2.3).

## 8. Entity-resolution method and evaluation

**Method.** Two tasks, researcher identity and work, share one path order: exact identifiers, then deterministic bibliographic rules, then a probabilistic score, then a bounded model adjudication. Conflicting authoritative identifiers are never merged. A missing feature is never read as 0 or as agreement. Scores between 0.30 and 0.80 stay unresolved. The policy files call these values uncalibrated defaults ([entity-resolution.md][er], section 5). The model (Claude Haiku 5.5) can accept, reject or abstain, and a failed call leaves the pair unresolved.

**Evaluation.** The gold set has 283 pairs reviewed by the human, 187 match and 96 non-match. The professor approved it with a 60/40 stratified split and a held-out set never used for tuning ([approval][prof]). The held-out set was scored **once**. An earlier launch of the same command, by a test at about 04:27 on 2026-11-24, was refused at the precheck before any client or claim, and no second scored run is recorded ([Phase 16 gate][g16]). A pair is **leak-free** when none of its group keys (names, works) appears on a calibration pair.

| Held-out cell | n (match / non-match) | TP | FP | TN | FN | Unresolved | Conflict | Precision [95 % CI] | Recall [95 % CI] | F1 |
|---|---|---|---|---|---|---|---|---|---|---|
| Researcher identity | 94 (64 / 30) | 56 | 0 | 27 | 0 | 9 | 2 | 1.0000 [0.9358, 1.0000] | 0.8750 [0.7723, 0.9353] | 0.9333 |
| Work | 20 (11 / 9) | 7 | 0 | 5 | 0 | 0 | 8 | 1.0000 [0.6457, 1.0000] | 0.6364 [0.3538, 0.8483] | 0.7778 |
| Identity, leak-free | 57 (56 / 1) | 50 | 0 | 1 | 0 | 6 | 0 | 1.0000 [0.9287, 1.0000] | 0.8929 [0.7853, 0.9500] | 0.9434 |

Source: [held-out report][held] (`results.HELD_OUT`, `leakFreeHeldOut`, `definitions.leakFree`), tabulated with paths in [evaluation.md][eval] section 2. Unresolved and conflict pairs count as misses. F1 has no interval.

Precision is perfect on small sets, so the lower bounds matter more than the point values; for works the bound is 0.65. Recall is lost to refusals, not to wrong merges: 5 malformed model replies, 1 model abstention, 1 cross-script guard and 5 identifier conflicts (1 ORCID, 4 DOI). The model's own row is right 40 times out of 40 **on the pairs it decided**, which says nothing about the 8 it did not. The leak-free identity cell has one non-match, so it cannot measure false positives.

**A condition the human set on this run was not met.** At the Phase 13b Part A gate the human required, before the one held-out run, per-source cells (24 rule-2 hard negatives apart from the 6 other identity negatives) and a fixed caveat sentence in the report ([gate][g13a], G1 (a) and condition 2). Neither was implemented: the frozen report is `held-out-report-v3` and has no per-source cell and no such sentence. The set was not run again. What can still be said is this:

- All 30 identity negatives have 0 false matches, so the 24 hard negatives have 0 too. How they divide between true negative, unresolved and conflict is **not reported**.
- The caveat (decision D-B (a), [split record][split]): every held-out identity hard negative shares a name or work key with calibration pairs, 0 of 24 are leak-free, and the leak-free subset measures matches only.
- Committed Phase 5 reports already held per-pair outcomes for 92 of the 114 held-out pairs. The human accepted that they must not inform a threshold or prompt ([gate][g13a], condition 5); that rests on discipline.
- The report's own limits: one reviewer labelled all 283 pairs, the pairs are clustered, and they are not a random sample of DBLP ([held-out report][held], `limitations`).

**On real data the resolver is cautious, and much of the input was never decided.** Coverage is the accepted and rejected share of the pairs that were decided, not of the input:

| Run, task | Input pairs | Invalid | Over the cap | Decided (share of input) | Accepted or rejected, of decided | Accepted or rejected, of input |
|---|---|---|---|---|---|---|
| A2-r5, identity | 52,882 | 27,126 | 0 | 25,756 (48.7 %) | 4.47 % | 2.2 % |
| A2-r5, work | 465,985 | 22 | 365,963 | 100,000 (21.5 %) | 11.01 % | 2.4 % |
| B2, identity | 718,765 | 264,810 | 353,955 | 100,000 (13.9 %) | 69.49 % | 9.7 % |
| B2, work | 55,408 | 6 | 0 | 55,402 (99.99 %) | 15.24 % | 15.2 % |

Source: [combined A][ca] and [combined B][cb] (`er.decisionsPerTask`), tabulated with intervals in [evaluation.md][eval] section 2.1; the shares of input are derived. The model was asked about at most 100 pairs in each run (91 decided, 9 failed closed); 24,693 (A) and 23,440 (B) further candidates were skipped for the call budget. Most of A's decided identity pairs stayed unresolved, and 84 % to 89 % of decided work pairs are identifier conflicts. No gold labels exist for these pairs, so whether the conflicts are right is not measured.

## 9. Spark coauthorship graph, collaboration metrics, paths, communities, bridge analysis, and temporal analytics

**Why Spark.** Components, communities and k-core are fixed-point loops over one adjacency. Spark keeps that adjacency partitioned and checkpoints each round; MapReduce would reread it from storage every round. The code uses the RDD API only, because Scala 3 has no Spark product encoders ([graph-analytics.md][ga], section 2).

Components use hash-min propagation. Paths use a bounded breadth-first search over configured pairs, and say NO_PATH or BEYOND_DEPTH_BOUND rather than guess. Communities use a monotone label propagation that always converges but depends on the order of researcher IDs. Bridges use the participation coefficient, with betweenness from at most 64 sampled sources. Coreness uses a distributed h-index iteration. Distances are estimated per component from at most 16 sources.

| Result, on AWS | A3-r5 | B3 |
|---|---|---|
| Researchers; works | 11,090; 10,553 | 86,395; 47,757 |
| AUTHORED; COAUTHORED_WITH; edge-support rows | 11,702; 6,893; 7,250 | 120,440; 280,150; 368,768 |
| Researchers in 2010-2029 | 6,306 | 74,569 |
| Largest component in 2010-2029 | 15 | **4,864** |
| Components in 2010-2029 (of them singletons) | 4,177 (2,821) | 21,747 (11,958) |
| Cross-community edges | 69 | 17,770 |
| Bridging researchers, 2010-2029 | 37 | 8,356 |
| Maximum coreness, 2010-2029 | 14 | 98 |
| Temporal: researchers in both 1996-2009 and 2010-2029 | 180 | 180 |
| Invariant violations | 0 | 0 |

Source: [A3 run manifest][a3man] and [B3 run manifest][b3man] (`jobs[].counters`; `invariantsChecked`, 110 each); counts of invariants, [evaluation.md][eval] section 3. The works include the 53 non-DBLP rows of section 3, and among them a few synthetic ORCID works (5 in the local rebuild of A; not counted in B).

Coauthor edges grew 40.64 times while works grew 4.54 times ([experiments.md][exp] section 2.3). The structure changed as well as the size: at 10k the largest component of the last window has 15 of 6,306 researchers, and at 50k it has 4,864 of 74,569, 6.5 % (derived). At 10k the communities are close to the components (4,188 against 4,177 in the last window), so A says little about bridging. B's manifest notes that communities equal components in 1 of its 3 windows. Only 180 of B's researchers appear in both later windows, so the temporal results rest on few people.

The run manifests list what the figures cannot support ([B3][b3man], `knownLimitations`):

- 46,505 WORK conflicts stay two works, and 8,664 coauthor edges rest on both records of a conflict pair, so joint counts are overcounted.
- 23,013 identity decisions stay unresolved, which can split one person and inflate the coauthors' degrees.
- No AFFILIATED_WITH edge exists in A or B (0 rows), so **institution questions cannot be answered**.
- 30.28 % of works have no author edge in the 10k graph (measured on the local P0 graph, [evaluation.md][eval] section 3).
- Benchmark paths: in B, 1 FOUND, 2 NO_PATH, 6 with an endpoint outside the window.

## 10. Storage architecture

| Store | Role | Why this store |
|---|---|---|
| S3 | raw, curated, graph, semantic-context, reports and logs; immutable run-keyed files | create-only objects make reruns safe, and files are the contract between modules |
| Neptune | 5 node labels, 5 relationship types, loaded with the openCypher bulk loader | coauthor and path questions are bounded traversals |
| DynamoDB | 19 tables: metrics, edge support, ledger, jobs, idempotency, sessions, evidence | single-key reads and conditional writes; a lease needs compare-and-set |
| S3 Vectors | 5 indexes; text stays in S3 | durable vectors with no cluster to keep running |

Sources: roles and contracts, [storage.md][sto] section 2; 19 tables, [Terraform README][inf]; reasons, [architecture.md][arch] section 5. The loader is idempotent: it holds a lease, records every step in a run ledger, refuses changed content under the same run ID and reuses a stored embedding by text hash. A run becomes active only when it is COMPLETED. Graph reads do not filter by run, so the graph is the latest loaded run ([storage.md][sto] section 5.5). One record is followed from source to answer in [data-lineage.md][lin], and the service limits are in [service-limits.md][lim].

| Load, on AWS | Evidence |
|---|---|
| A: 3 passes, COMPLETED; 1,000 of 28,976 vectors (cap) | [combined A][ca]; [experiments.md][exp] section 2.1 |
| B: 975,287 DynamoDB items, 8,397 of 164,071 vectors; **Neptune load FAILED**; one of its loads recorded OUT_OF_MEMORY_ERROR | [combined B][cb]; [incident][inc22] |
| B follow-up, outside the experiment, with lower parallelism and a larger class: Neptune COMPLETED, 455,790 and 4,158,154 records | [ledger][ledger]. Neptune counts property values too, so these are not element counts |

## 11. S3 Vectors and optional OpenSearch design

Exact counts and paths never come from vectors. Vectors supply descriptive context to the synthesis step and are labelled so in an answer. The embedder is Voyage `voyage-4-lite`, 256 dimensions, cosine ([models-v4][models]); Titan, the Phase 8 target ([Phase 8 gate][g08]), was not used. Bedrock stays a configurable language-model provider: it was tested offline, never called, and must not be enabled yet ([runtime-agents.md][ra], section 0B). Vectors are keyed by run and summary ID and filtered to the served run. Chunking, templates and reuse are in [embeddings.md][emb].

The professor approved at most 10,000 real vectors ([approval][prof]). The ledger stood at 10,000 of 10,000 after B ([experiments.md][exp] section 6, item 6). **OpenSearch was not built** (decision of [Phase 12][g12]), so no hot or hybrid tier was evaluated.

In Experiment E, the vector side added nothing measurable: the vector list was empty for 24 of 25 headline questions, and fused retrieval equalled graph-only (section 18). Only a capped subset was loaded, so this measures that subset, not vector retrieval in general.

## 12. Runtime collaboration-analysis agents

The workflow has ten stages: planner, researcher resolver, metrics, path finder, community analyst, semantic context, evidence builder, synthesis, claim verification and audit ([runtime-agents.md][ra], section 4). Only the planner and synthesis call a model. User text never becomes Cypher: the planner fills typed fields, and nine parameterised templates run the graph.

The safety of an answer rests on four rules. An ambiguous or missing name makes the system abstain, not guess. Every claim cites evidence IDs. A claim's text must be the canonical rendering of its verified assertions, or it is removed. And a question with no stored evidence is refused. `GET /v1/explain/{queryId}` returns the plan, templates, prompt hashes, models, rule versions, score components and verdicts, and no hidden reasoning.

**Why a model at all.** It understands a question in free form and words the facts; both jobs are bounded, schema-checked and checked again by code. Its non-determinism shows: the same ER run on the same data failed closed on 5, 7, 5 and 9 calls in A2-r2 to A2-r5 ([experiments.md][exp] section 6, item 4).

## 13. Microservice architecture and API

One JVM process serves the API: 11 routes, bearer-token scopes, typed errors with trace IDs, bounded queues and timeouts, idempotency keys, health and readiness ([api-reference.md][api], [rest-api.md][rest]). A query not answered within the synchronous deadline is handed off as a job with 202.

**Deviation.** The course baseline ([course assignment][basec], "Baseline submission") asks for at least three independently deployable runtime services. What was deployed in Phases 14 and 15 is two ECS services (the API and the embedding worker), plus one-off task families for the loader, embedding and entity resolution; graph retrieval, vector retrieval and synthesis ran in-process in the API ([Terraform README][inf], "Deviations and limitations"). **No instructor approval of this deviation is recorded.** The recorded reason is that the services module is one process and one service bounds the runtime cost ([Phase 12 run log][rs12], O2). It is also why experiment D cannot show per-stage elasticity. Late fix P10-LATE-01 (2026-11-28) moved graph retrieval to its own service, `graph`, running the same image in role `graph`. The Phase 17 redeploy ran all three, `services`, `graph` and `embedding-worker` (idle at 0 tasks) ([describe-services][desc17]); the graph service answered its routes live (smoke step 4b and Experiment G) but did not scale (section 17). Vector retrieval and synthesis still run in the API, and the graph task holds the API's task role.

**Why the compute, orchestration and model services.** The reasons for Hadoop, Spark, the four stores, a model at all and Terraform are in sections 7, 9, 10, 12 and 14; the rest, from [architecture.md][arch] section 5:

| Technology | Why it is used | What it costs or limits |
|---|---|---|
| EMR | Clusters exist only during a step, and managed scaling adds a node under YARN pressure | Start-up takes minutes; the added node arrived late in B ([architecture.md][arch] section 7) |
| Fargate (ECS) | The API waits on other services (ECS CPU peaked at 33 % under 10 clients, D); batch tasks run for minutes (A2 379 s, B2 561 s) | Start-up delay on each scale-out; the public-subnet egress deviation (section 14) |
| Step Functions | Bounded, inspectable cloud runs that always stop the cluster or task | Not used for queries, which are in-process |
| SQS | A backlog signal to scale on, redelivery and a dead-letter queue | One worker only, because its look-up-then-write assumes one writer |
| Claude Haiku 5.5, Voyage | Understand a question; phrase verified facts; adjudicate ambiguous pairs; embed short text | Non-deterministic, so every output is schema-checked and verified by code (sections 8 and 12) |

## 14. Terraform architecture

Everything on AWS came from one Terraform root and 12 modules ([Terraform README][inf]), because a plan can be reviewed and a destroy can be counted. Agents plan with a read-only role; only the human applies, and `deploy.sh` applies only the plan file whose checksum and source commit a signed record names. Each plan leaves a record with its checksum, commit and destructive count; the one for [`3bdbe31`][plan], for example, has 0 destructive actions. Public ECS subnets without a NAT gateway, a plain-HTTP hop from CloudFront to the internal ALB, and local state are stated deviations made for cost or course scope.

**One departure from "Terraform only" was the human's.** Before the first deploy the human changed the account by hand: Paid Plan, advanced features, an organization service-control policy edit and an inline policy on the read-only role ([Phase 14 gate][g14], "Hand changes").

## 15. Build, deployment, experiment, and reproduction automation

The scripts are the interface; there is no CI server ([scripts/README.md][scr]). `scripts/check.sh` runs 13 gates; a fresh clone at `ad262f3` ended "ALL GATES PASSED (13 steps)", with `sbt check` taking 1,748 s ([baseline log][base]). The final run used a fresh clone of `b84f7ba`, whose code is the same (git diff check, [run status][rs17]). There `sbt clean check` **attempt 1 FAILED** (exit 1): 1 of 4,850 tests, `RepairR2Spec` F3, ran into its 30 s limit, and `VersionLedgerSpec` did not run. The machine slept during the run, which is the likely cause and not proven. **Attempt 2 passed** (4,977 tests, 4,975 passed, 0 failed, 2 skipped), and `scripts/check.sh` passed all 13 gates ([totals][wo09t], [report][wo09]). The Phase 16 fresh clone recorded 4,977 tests, 0 failed, 2 skipped ([frozen log][flog]; the total is the sum of its ten summary lines). `deploy.sh`, `rollback.sh`, `stage-dblp-prefix.sh`, `run-bounded-pipeline.sh`, `run-batch-task.sh` and `run-experiment.sh` are dry runs without `--execute`, `cleanup.sh` without it only lists, and with it each refuses without a matching record. `check.sh`, `package.sh`, `plan.sh`, `smoke-test.sh` and `archive-evidence.sh` need no record: they build or check locally, plan under a read-only role, send a query, or archive evidence ([scripts/README.md][scr], "Human approval" of each script). `rollback.sh` was not needed in Phases 14 and 15 ([Phase 14 gate][g14], process notes). In the Phase 17 redeploy the human ran it **on AWS** twice on 2026-11-29 as a planned exercise, from `da9fe95` back to `188caf2` and forward again, each under its own record, with an empty no-drift plan, a plan that only replaced task definitions and updated the three services and the batch state machine, and a passing smoke test. The two commits run the same code, so this shows the mechanism, not a change of behaviour ([runbook][rb] section 5).

Reproducibility evidence: the derived tables regenerate byte for byte (56 of 56 files), the evaluation tables do too (27 of 27), and two local replays of the 10k pipeline ended with equal counts ([evaluation.md][eval] section 8). For this report `derive_all.py` was replayed offline: 54 files and an `INDEX.json`, and `diff -r` against the committed set was empty. The raw inputs exist only in the checkout that ran the experiments.

## 16. Security and threat model

The threats, controls and residual risks are in [threat-model.md][tm]. The four that shaped the code are prompt injection (retrieved text is data, and no user text reaches a query), provenance tampering (content hashes, conditional writes, create-only objects), credential exposure (secrets live in Secrets Manager, and scripts pass tokens through files, never on a command line), and destructive actions by agents (guard, permission rules, human-only records).

Disclosed weak points: the guard is a text matcher with known bypasses ([threat-model.md][tm] section 5); bearer tokens cross one hop unencrypted inside AWS; there is no NAT gateway, WAF or customer-managed key; OpenTelemetry was not built, so trace IDs stop at HTTP ([architecture.md][arch] section 6). An Anthropic key pasted into a chat was raised at the Phase 14 gate, and the human's confirmation that it was deleted is not ticked in that record ([Phase 14 gate][g14]); before the Phase 17 redeploy the human confirmed in chat, "yes, the Phase 14 key was revoked" ([redeploy plan][rplan17], section 0). The stack and its stored secrets no longer exist, but a key is only safe once the provider has revoked it.

## 17. Elasticity experiments

Six experiments ran on AWS in Phase 15, and a seventh, G, in the Phase 17 redeploy. The scaling rules, plots and every timestamp are in [experiments.md][exp] sections 2 and 3.

**Scale comparison of the integrated pipeline.** Required by the professor's condition 1, which names execution times, resource utilization, costs and performance at both scales ([approval][prof]). Query performance (experiment D) was measured on A's data only, so **performance is not compared at B's scale** beyond the stage times below.

| Measure | A (10k) | B (50k) | B / A |
|---|---|---|---|
| Works extracted | 10,500 | 47,704 | 4.54 |
| Coauthor edges | 6,893 | 280,150 | 40.64 |
| Hadoop window (s) | 789.4 | 1,280.8 | 1.62 |
| ER window (s) | 469.3 | 650.2 | 1.39 |
| Spark window (s) | 970.5 | 1,670.3 | 1.72 |
| EMR nodes | 2, fixed | 2 to 3, managed | |
| Estimated compute cost, EMR and task time only | $0.1695 | $0.4083 | 2.41 |

Source: [combined A][ca] and [combined B][cb], tabulated in [experiments.md][exp] section 2.3. **B as designed FAILED at B4**; the B4 fix is a separate run and is not part of B's experiment. The load is not like-for-like with A's: B's completed on `db.r6g.large` with bulk-load parallelism LOW, and A's completed on `db.t4g.medium` before either change. Time per stage grew less than the data did. Two recorded factors fit this, the node added by managed scaling and the fixed start-up time in each window, and the tables do not separate them.

**What scaled and what did not.**

| Component | Result on AWS | Evidence |
|---|---|---|
| EMR | scaled 2 to 3 in B1 (attempts 7 and 8) and B3; scaled in to 2 before the end in B1. Provisioning took 144.458 to 146.843 s over two attempts | [capacity, attempt 8][cap8]; [evaluation.md][eval] section 6 |
| Embedding worker (ECS) | 0 to 1 to 0 in C-r2, C-r3 and F; 300 messages drained in 291.9 s and 267.0 s | [C-r3 timeline][c3t]; [F timeline][ft] |
| **API service** | **D (Phase 15): never scaled out**: one task throughout D, with a configured target of 60 requests per task per minute and a peak of 174 per minute in the 10-client level. Why is **not verified**; no alarm history was collected. **G (Phase 17): scaled out 1 to 3** at 11:34:38 on 2026-11-29, about 6 minutes into a 10-minute burst of about 247 requests per minute (evidence and explain reads, Idempotency-Key replays and 11 real queries), and **back in** to 2 at 11:56:26 and to 1 at 11:59:26. 0 % 5xx and 429; burst p50 / p95 / p99 113 / 248 / 703 ms at the client | [D-r1 levels][dlev]; [experiments.md][exp] sections 2.5 and 2.8; [G summary][gsum17] |
| **Graph service** (Phase 17 only) | **did not scale** in G: one task throughout, CPU average at most 48.0 % against its 60 % target, while it answered 12,823 burst requests, all 200 (p50 / p95 185 / 403 ms). So it has no scale-out evidence | [experiments.md][exp] section 2.8; [G summary][gsum17] |
| DynamoDB | on demand, 0 write throttles in D | [experiments.md][exp] section 2.5 |
| Neptune | fixed instance, not elastic. The only attempt-8 stage that failed at B's size; one load recorded OUT_OF_MEMORY on `db.t4g.medium`, and the later fix changed class and parallelism together | [incident][inc22] |

**Query load (D-r1, one run, A's data).** 154 of 154 queries answered, 0 errors at 1, 3, 5 and 10 clients. Throughput rose to 0.3068 then 0.3113 queries per second and stayed flat between 5 and 10 clients, while p50 rose from 13.8 s to 31.0 s ([levels][dlev]). These are the collector's values: queries over the time from the first submission to the last completion. [evaluation.md][eval] section 6 shows 0.3035 and 0.3092 for the same levels, because it divides by the whole wall time of the level. Levels above 10 clients (the course assignment suggests 50 and 100) were not run, for budget; the human accepted that ([experiments.md][exp] section 2.5). The embedding worker is capped at one task, so no one-to-N worker step was shown. G is one run on the small Phase 7 sample graph, from one client host, and its API load was mostly reads and replays, so it does not show the API scaling under query load ([experiments.md][exp] section 6, items 7 and 19). Its first attempt failed on a stale API token: every request answered 401, at no model cost; the retry added a fail-fast on 401 and 403 ([experiments.md][exp] section 5). The node that EMR added peaked at an average CPU of 14.2 % and 8.9 % in B1's two attempts and 22.6 % in B3, well below the original core node, so the larger cluster was not shown to help ([experiments.md][exp] section 2.2).

## 18. Retrieval and answer evaluation

**Retrieval (E-r2, one run, 34 labelled questions).** Graph-only, vectors-only and fused are three views of one fused retrieval, not three independent systems. Recall@5 for the headline questions (25): graph-only 0.600 [0.400, 0.800], vectors-only 0.000, fused 0.600 [0.400, 0.800]. By form: coauthors (15) 1.000 for graph-only and fused; text-style (10) 0.000 in every mode, because title questions are refused at planning; connection questions (9) reach recall 1.000 **near-trivially**, because their labels are the two people named in the question. Source: [retrieval metrics][rm], tabulated in [evaluation.md][eval] section 4.

**Answers (42 questions; script checks and one rater, no LLM judge).**

| Measure | Result [95 % CI] |
|---|---|
| Returned claims supported | 41/53 = 77.36 % [64.47, 86.55] |
| Verifier claims supported, abstained answers included | 41/60 = 68.33 % [55.77, 78.69] |
| Contradictions | 0/60 [0, 6.02 %] |
| Graph paths cited by verified claims, valid **against the local rebuilt graph** | 5/5 [56.55 %, 100 %] |
| Coauthor edges; supporting publications, same reference | 20/20; 29/29 |
| Identifiers: in the cited evidence; in the local graph | 69/69; 66/66 |
| Numerical values, **against the cited evidence** | 144/144 |
| Unsupported-by-design questions refused | 8/8 [67.56 %, 100 %] |
| False abstentions on answerable graph questions | 3/24 = 12.50 % [4.34, 31.00] |
| Human ratings of the 21 answered questions, 1 to 5 (equal for usefulness and clarity) | mean 3.905, median 4 |

Source: [answer quality][aq]; ratings [sheet][sheet]; both tabulated with definitions in [evaluation.md][eval] section 5. The validity rows compare answers with the project's own data (the local P0 graph, close to the deployed one but not identical, and the evidence in the answer itself). They were not checked against Neptune or an outside source, so they show consistency, not truth about the world. The only check beyond the graph is a sample: 11 of 20 sampled evidence items carry a work, and all 11 were traced to the pinned DBLP extract ([evaluation.md][eval] section 3.1). The support rates are measured by the system's **own** verifier. All 19 unsupported claims failed one rule, that the text be the canonical rendering of its assertions; the removed text is not kept, so whether any was true is unknown. For p03, p07 and p08 the path was in the bundle and the claim about it was removed, which is why they received the lowest ratings.

**Which answers the live system gave.** Of 42 questions, 21 were answered: 13 of 15 coauthor questions, 8 of 9 connection questions (each group includes one control), and none of the 10 text-style or 8 unsupported questions ([evaluation.md][eval] section 5). Ranking and bridge questions were outside the set (section 2).

## 19. Agentic factory evaluation

These counts come from a text rule over the project's own records, Phases 0 to 15 (679 files, 307 report units, 68 review units). They are counts, not quality, and the agents wrote the records.

| Metric | Result |
|---|---|
| BLOCKED-ON events | 224: 98 owner, 126 evidence |
| Ownership lines | 63 matched lines; 0 declined units |
| Reviewer findings | 1,144 in 156 review files: 1 critical, 40 high, 151 medium, 568 low, 384 info |
| Review verdicts by file | 22 approve, 85 approve with conditions, 27 request changes, 22 not recorded |
| Manual interventions | 146 human-written records |
| Hook or test lines that prevented an action | 369 and 6, upper bounds |
| Substantial human rewrite of an agent artifact | "none" (the human's statement) |

Source: [factory metrics][fm], tabulated with per-agent acceptance and per-phase counts in [evaluation.md][eval] section 7. Strict first-pass acceptance ranges from 0 of 11 (`entity-resolution-engineer`) to 4 of 4 (`factory-engineer`), and linked-only acceptance from 0.667 (`spark-engineer`, 2 of 3) to 1.000, with `deploy-engineer` at 0 of 1. 65 report units have no readable owner (63 in Phase 15), so agents should not be ranked. Phase 15's 0 repair units are an artefact of file naming, not evidence of no repairs.

## 20. Cost analysis

**Two itemised billed readings exist, both read by the human from the bills: 2026-11-23 and 2026-11-30.** For 2026-11-23 a second statement also exists and differs: the Phase 16 prompt quotes the human as "about $6 billed". All are lower bounds. The itemised readings are used below because their parts are recorded.

| Line | Billed, 2026-11-23 (spend to date) | Billed, 2026-11-30 (spend to date) | Change (derived) | Estimate |
|---|---|---|---|---|
| AWS | $3.78 | $6.18 | +$2.40 | A $0.1695 and B $0.4083 for EMR and task time only (sum $0.5778, derived); idle stack about $0.14 to $0.20 per hour, or about $0.55 with the larger Neptune class |
| Anthropic | $0.63 | $0.71 | +$0.08 | D $0.381754, E $0.064107 by call log; Phase 16 held-out run $0.0156798 by per-call estimate |
| Voyage | $0 | $0 | $0 | not recorded separately |
| **Total** | **$4.41 of the $25 cap (17.6 %)** | **$6.89 of the $25 cap (27.56 %)** | **+$2.48** | about $8 to $10 including unbilled use (the run log's own estimate, 2026-11-22) |

Source: billed readings, [experiments.md][exp] section 4.1, [Phase 15 README][p15r] (2026-11-23) and the [Phase 17 run status][rs17] (2026-11-30 entry; the human, in chat; no agent made a cost call); estimates by experiment and drivers, [performance.json][perf] and [experiments.md][exp] section 4.2; the Phase 16 model cost, [evaluation.md][eval] section 12; the $6 statement, [Phase 16 prompt][p16p]. Each reading is a **lower bound**: AWS billing lags up to about a day; the 2026-11-23 reading may not include B's fix, the reruns and the hours to teardown, and the 2026-11-30 reading may not include the last hours before the Phase 17 cleanup ended at about 06:47Z that day. The Phase 16 key store's actual bill is not recorded separately (estimated $0.02, record cap $0.50). No final bill is recorded. The cap is the professor's: it counts credit-covered AWS use, Anthropic and Voyage ([approval][prof]).

**Estimated cost by major experiment, and drivers.**

| Experiment | Estimate (USD) | Largest part |
|---|---|---|
| B, 50k chain | 0.4083 | Spark EMR 0.220599; Hadoop EMR 0.138574 |
| D, query load | 0.381754 | model calls |
| A, 10k chain | 0.1695 | Spark EMR 0.090903; Hadoop EMR 0.069094 |
| E, retrieval | 0.064107 | model calls |
| C-r2, C-r3, F | not estimated (bounds 0.30, 0.30, 0.10) | not recorded |

Source: [performance.json][perf] (`estimatedCost`). These leave out ER model calls, Voyage, Neptune I/O, S3, DynamoDB and CloudWatch. Model calls for the query load and EMR hours are the two largest drivers among the runs. The idle stack is larger than any of them: it was up from 2026-11-21 14:03 to about 2026-11-23 00:47, and at $0.14 per hour that is about $4.9 (derived from public prices, [experiments.md][exp] section 4.3, not a bill). It was torn down after Phase 14 and after Phase 15, but kept up overnight for B.

**Phase 17 redeploy (an estimate, and the billed change).** No account cost call was made by any agent. The stack was up about 21.3 hours, from the bootstrap apply at 2026-11-29T09:31:30Z to the end of the cleanup at about 2026-11-30T06:47Z, because the human extended the window for the demonstration and then decided to tear down. At the plan's idle price of about $0.16 per hour (planned at $0.20) that is about $3.4 to $4.3, plus about $0.15 of one-off use and model calls by the orchestrator's estimate, so **about $3.5 to $4.4**, derived from public prices. G's model calls were $0.04309 by the explain counters. 20 real queries were sent in the window, of a planned cap of 30. With the "about $6 to $10" the plan counted before the window, the project is at about $9.5 to $14.4 by estimate, inside the $25 cap ([experiments.md][exp] section 4.4; [redeploy plan][rplan17], section 2; [run status][rs17]). Idle hours were again the largest cost by estimate. Compared with the bills (derived): the billed change from 2026-11-23 to 2026-11-30 is +$2.48, below the window estimate of about $3.5 to $4.4, and the billed total of $6.89 is below the estimated $9.5 to $14.4. Neither billed figure is the window's exact cost: the readings are lower bounds because billing lags by up to about a day, and the change also holds anything else billed between the two readings.

## 21. Failures and incident analysis

Every failed run is kept, labelled and listed in [experiments.md][exp] section 5 and [evaluation.md][eval] section 9. The ones with a lesson:

| Failure | Cause found | Resolution |
|---|---|---|
| A3-r2 to A3-r4 | Scala 2.12 Spark on EMR against a 2.13 jar; a wrong filesystem in a copy; a committer class | staged Spark 3.5.9, then two fixes; A3-r5 succeeded |
| B2 attempt 7 | a 32-bit array overflow in resolution at 1,249 MB of input | fixed; B restarted at attempt 8 |
| **B4: the Neptune bulk load FAILED** | one load, attributed to pass r3, recorded OUT_OF_MEMORY_ERROR on `db.t4g.medium`; the error texts of B4 and r2 were overwritten, and the diagnostic pass failed on another file with no error log. Out of memory is the supported hypothesis, not a proven cause | parallelism LOW and `db.r6g.large` **together**, in a separate, approved follow-up, so the fix cannot be attributed to either |
| `p16-evaluation` FAILED | an ERR trap stopped both local replays | kept as FAILED; replays rerun once as `p16-replay` |
| C attempt 1 | the AWS CLI refused a piped JSON file | send path fixed |
| Smoke test after A4: one 504, then five abstentions | a first query after the load, then rankings the data or the verifier could not support | the seventh run passed with a named-coauthor question |
| Phase 17: first full deploy, "service graph did not become stable" | the graph tasks started before the model keys were in place and exited 2; the circuit breaker stopped the rollout | the image-only deploy made a new task definition, and the service came up |
| Phase 17: G attempt 1, every request HTTP 401 | a stale API token file from the Phase 15 stack | kept as FAILED; the retry G-r1 added a fail-fast on 401 and 403 and SUCCEEDED |

Source: [experiments.md][exp] section 5, [evaluation.md][eval] section 9, repairs [15.1][rep1], [15.2][rep2], [15.3][rep3], [16][rep16]; Phase 17 rows, [run status][rs17].

**Incidents.** Two records exist. The first is a [planned poison-message exercise][inc21] (Experiment F on AWS): the poison was received three times, refused before any model call, moved to the dead-letter queue, and a corrected message was written; the duplicate was not written again (idempotency). The second is the [Neptune bulk-load failure][inc22] (unplanned), which was discovered because a loader resubmitted work, not by an alarm. It lists its causes as hypotheses. Both records were written afterwards from archived evidence, and each marks what it could not see. No rollback was needed for either; the only rollbacks run were the planned Phase 17 exercise (section 15).

## 22. Threats to validity

The full list is in [evaluation.md][eval] section 11. In short:

- **Construct.** Support and contradiction rates come from the verifier that is part of the system. The retrieval labels are a fixed rule, and the connection labels make recall 1.0 near-trivial.
- **Sample.** 42 questions and 114 held-out pairs; the work task has 20. One person labelled every pair, and one rater built the system and gave equal scores on both scales. The per-source held-out cells the human required were not produced (section 8).
- **Data.** Head prefixes of DBLP without conference or journal papers. A 10k graph measured locally, close to the deployed one but not identical (11,096 against 11,090 researchers). Synthetic ORCID works are in the graphs, locally (5 measured) and in A and B (they read the same three files); their effect on the rates was not computed.
- **Comparison.** A and B differ in candidate cap, ER task size, EMR capacity mode, code revision and Neptune class. They are two scales, not a controlled experiment.
- **Dates.** Four signed records carry wrong dates; the run records give the real ones. They were left as signed.

## 23. Limitations

- **The live system answered no ranking or bridge question**, and the course assignment's representative query was not answered on AWS (section 2).
- **Two real enrichment datasets, not three, and none of their records joined a DBLP work by DOI in A or B**: the samples match another part of DBLP, 0 of 30 enrichment authors joined, every topic link is on a non-DBLP work, and ORCID is synthetic; a bounded real subset of 63 ORCID records was used in one local rerun only. Linking is shown locally on the committed sample. No instructor approval of the shortfall is recorded (section 3).
- **Most entity-resolution input was never decided** in B's identity task (13.9 % decided) and A's work task (21.5 %), and the model saw at most 100 pairs per run (section 8).
- **A human condition on the held-out report was not met**: no per-source cells and no fixed caveat (section 8).
- **A title question is refused** by design of the planner; there is no title lookup.
- **Institution questions cannot be answered**: there is no affiliation edge in the served graph.
- **The API did not scale in D**, and the reason is not verified. In Phase 17's G it scaled out 1 to 3 and back, under a load that was mostly reads and replays. **The graph service did not scale** in G, so it has no scale-out evidence. Workers scaled 0 to 1 only.
- **B did not complete as designed**, and B's load is not like-for-like with A's. B's graph has 428,776 edge rows, against the course assignment's recommendation of 1,000,000.
- **Two long-running services in Phases 14 and 15**, instead of at least three independently deployable runtime services; the Phase 17 redeploy ran three (API, graph, embedding worker), with vector retrieval and synthesis still inside the API (section 13). **OpenSearch was not built**; Bedrock was never called; OpenTelemetry was not built.
- **Vectors are a capped subset**: 1,000 of 28,976 for A. The retrieval result is about the subset.
- **No final bill.** The last billed reading, $6.89 on 2026-11-30 read by the human, is a lower bound, and the Phase 17 window's own cost is known only as an estimate (the billed change of +$2.48 since 2026-11-23 also holds anything else billed in between). No account-wide inventory was taken before the Phase 15 cleanup; the Phase 17 cleanup has a tagged inventory before (259 entries) and after (154) ([before][invb17], [after][inva17]). **No live stack to demonstrate**: the video was recorded by the human on 2026-11-30 from archived evidence and the results of 2026-11-29 (<https://youtu.be/5lEImj1jUN8>). No EMR run took place in the Phase 17 window, and the API's refusal of graph paths is shown by offline tests only.
- Open follow-ups: the verifier's wording-binding check, which removed claims whose truth is unknown (`rag-engineer`), and the Phase 15 and 16 follow-ups listed in those gates ([15][g15], [16][g16]).

### 23.1 Instructor-approved deviations

Approved by the professor on 2026-11-17, quoted verbatim in the [approval record][prof]. Each condition and where it is met:

| Approved change | Condition | Where |
|---|---|---|
| About 10k and 50k works, not 100k | compare execution times, resource utilization, costs **and performance** at both scales | sections 9 and 17; query performance at A's scale only |
| At most 10,000 real vectors | document count, generation, ingestion and retrieval | sections 11 and 18; [embeddings.md][emb] |
| 283-pair gold set, 60/40 | stratified; held-out not used for tuning; P, R, F1, confusion matrix and size limits | section 8; [evaluation.md][eval] section 2. The human's own further condition, per-source cells, was not met (section 8) |
| Label corrections | audit trail, before and after | tooling built and tested; **no correction was made** at the Part A gate ([13b Part A][g13a]), and none is recorded later |
| Claude Haiku 5.5 and Voyage; Bedrock configurable | count external API cost in the $25 | sections 11, 12 and 20 |

Not covered by that record: one API service, the omitted optional OpenSearch tier, the candidate cap K=5, the synthetic ORCID inputs, the B4 direct tasks, and D's client levels. The human accepted each as a documented deviation or limitation ([Phase 12][g12], [Phase 15][g15]). **No instructor approval of them is recorded.**

## 24. Lessons learned

1. **Rehearse the data load, not only the code, and change one thing at a time.** B4 loaded 86,395 Researcher rows against A's 11,090 on the same class, and no check of Neptune memory against the load size was recorded before it. Parallelism and class were then changed together, so the run that completed cannot say which was needed ([incident][inc22]).
2. **Keep the error text.** B4's first passes overwrote the Neptune error, so the cause took hours to find; a create-only failure ledger then paid for itself at once.
3. **A verifier that is strict on wording must keep what it removes.** All 19 rejections were wording failures, and the removed text was not kept. So it is not known whether it blocked any false claim or only true ones. Keep the text next time, so strictness can be judged.
4. **Test on the platform's real runtime early.** Three Spark attempts in a row failed on differences from the local runtime: the Scala version, S3 file systems and an output committer class. The Scala mismatch had been noted in Phases 4 and 6 and not closed ([run log][rs]).
5. **Rules must be enforceable.** What the hooks did not reach (a Codex session outside them, `Bash` edits) is exactly what had to be disclosed (section 5).
6. **Freeze before looking, and keep the failed run.** Freezing Phase 16 output before conclusions made it safe to report a FAILED run and a post-hoc comparison honestly.
7. **Bound every number in the claim.** Wide intervals on small sets changed how this report states entity resolution.
8. **A stack that can be destroyed in one command is a feature.** Idle hours cost more than any run (section 20), and each teardown was one reviewed script.
9. **A credential belongs to one stack.** G's first attempt reused the auth header of the Phase 15 stack and measured only 401s for about 11 minutes; the retry stops itself when its first 3 answers are 401 or 403 ([experiments.md][exp] section 5).

## 25. Reproduction and cleanup instructions

**From a clean checkout, without AWS.** Prerequisites and exact commands are in the [README][readme] and [scripts/README.md][scr].

```bash
scripts/check.sh
scripts/test/smoke-local.sh --build
```

`check.sh` runs every non-cloud gate and ends with `ALL GATES PASSED (13 steps; ...)`. It was run from a fresh clone at `ad262f3` on 2026-11-24 ([baseline log][base]) and takes about half an hour. At `b84f7ba` it passed again (exit 0, 2,408 s); section 15 gives both `sbt clean check` attempts there, of which the first failed. `smoke-local.sh --build` builds the services jar and runs the local API flow; it is a step of both runs.

The other local commands were replayed the same day in clean clones at `ad262f3` (P17-WO-09a, [report][wo09a], [evidence][wo09ae]):

| Command | Result |
|---|---|
| `sbt fmt`; `sbt Test/compile` | exit 0 each; no file changed |
| the local Hadoop pipeline on the committed samples, twice | exit 0 each; the same run ID `run-b0a79192d40ed5333bdd078e11be8650` and 4,531 decoded records. The records are equal after masking the output root; without masking they are not byte-identical |
| `sbt services/assembly`, then the service by hand with query, evidence, bundle, explain and neighbours | HTTP 200; without a token, 401. At `b84f7ba` the README's two API blocks, run as printed, gave the same codes ([codes][wo09c]) |
| the bounded agent replay (`7399653`, tests of `a909a40`) | 17 of 78 failed before the fix and 78 of 78 passed after it, as archived. The model step was not replayed |
| `scripts/package.sh`, no push | exit 0; the services jar equals the one from the other clone |

These are local runs on samples and fixtures, not AWS. The network clone from GitHub was not tested. The [demo script][demo] films the Hadoop run and the hand-started service.

To regenerate the result tables, make the derived tables with `python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out <new dir>` (needs the raw directories under `target/experiments/`, which exist only where the experiments ran), and verify the frozen Phase 16 checksums with `(cd docs/agent-runs/phase-16/verification/frozen && shasum -a 256 -c FROZEN-SHA256SUMS)`, replayed for this report with 320 OK. Replays of the local 10k pipeline and the compare rule are in [evaluation.md][eval] section 8.

**With AWS (human only).** Packaging, plan, deploy, smoke, pipeline and experiments are in the [runbook][rb] and [scripts/README.md][scr]. Each live command needs a signed record and cost bound; none was run for this report, and they are documented from archived runs. The Phase 17 redeploy is the latest such run: [deployment report][dep17] and [run status][rs17].

**Cleanup.** List mode, then execute, under a record that counts the resources: `scripts/cleanup.sh --env course`. The Phase 15 run destroyed 242 resources and the Phase 17 run 251, each leaving only the free read-only role ([inventory][inv15], [cleanup log][cexe17], [runbook][rb] section 8). Revisions, digests and run IDs are in the [release manifest][relman]; the final test run is in section 15.

[readme]: ../../README.md
[course]: ../../docs/course-assignment.md
[capc]: ../../docs/course-assignment.md#required-final-capability
[basec]: ../../docs/course-assignment.md#baseline-submission
[p17c]: ../../docs/course-assignment.md#phase-17-produce-documentation-final-review-and-release
[exp]: ../../docs/experiments.md
[eval]: ../../docs/evaluation.md
[arch]: ../../docs/architecture.md
[agents]: ../../docs/agents.md
[ga]: ../../docs/graph-analytics.md
[er]: ../../docs/entity-resolution.md
[sto]: ../../docs/storage.md
[emb]: ../../docs/embeddings.md
[ra]: ../../docs/runtime-agents.md
[rest]: ../../docs/rest-api.md
[api]: ../../docs/api-reference.md
[lin]: ../../docs/data-lineage.md
[lim]: ../../docs/service-limits.md
[tm]: ../../docs/threat-model.md
[rb]: ../../docs/runbook.md
[demo]: ../../docs/demo-script.md
[had]: ../../modules/hadoop/README.md
[gl04]: ../../docs/agent-runs/phase-04/human-gate-late-fix-large-team-pairs.md
[l04]: ../../docs/agent-runs/phase-04/agent-reports/P04-LATE-01-hadoop-engineer.md
[orgate]: ../../docs/agent-runs/phase-17/human-gate-orcid-real-subset.md
[l04c]: ../../docs/agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md
[inf]: ../../infra/terraform/README.md
[scr]: ../../scripts/README.md
[models]: ../../prompts/models/models-v4.md
[dm]: ../../datasets/dataset-manifest.yaml
[pd]: ../../datasets/schemas/personal-data.md
[doi]: ../../docs/agent-runs/phase-17/verification/doi-overlap.txt
[doipy]: ../../docs/agent-runs/phase-17/verification/doi_overlap.py
[hcmp]: ../../docs/agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-comparison.txt
[rel14]: ../../releases/course-54260c8.json
[rep14]: ../../reports/deployments/phase-14-course-2026-11-19.md
[p17]: ../../docs/agent-runs/phase-17/prompt.md
[p16p]: ../../docs/agent-runs/phase-16/prompt.md
[p15r]: ../../docs/agent-runs/phase-15/README.md
[base]: ../../docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log
[wo04r1]: ../../docs/agent-runs/phase-17/agent-reports/P17-WO-04-incident-responder-round-1.md
[wo09a]: ../../docs/agent-runs/phase-17/agent-reports/P17-WO-09a-test-engineer.md
[wo09ae]: ../../docs/agent-runs/phase-17/verification/p17-wo-09a/
[wo09]: ../../docs/agent-runs/phase-17/agent-reports/P17-WO-09-test-engineer.md
[wo09t]: ../../docs/agent-runs/phase-17/verification/p17-wo-09/08-test-totals.txt
[wo09c]: ../../docs/agent-runs/phase-17/verification/p17-wo-09/api/api-http-status.txt
[rs17]: ../../docs/agent-runs/phase-17/run-status.md
[rplan17]: ../../docs/agent-runs/phase-17/redeploy-plan.md
[gsum17]: ../../docs/agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/summary.json
[desc17]: ../../docs/agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt
[cexe17]: ../../docs/agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt
[invb17]: ../../docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-before-20261130T062407Z.json
[inva17]: ../../docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-after-20261130T0650Z.json
[dep17]: ../../reports/deployments/phase-17-course-2026-11-29.md
[relman]: ../../releases/release-manifest.json
[flog]: ../../docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/logs/fresh-clone-sbt-clean-check.stdout
[rs]: ../../docs/agent-runs/phase-15/run-status.md
[rs12]: ../../docs/agent-runs/phase-12/run-status.md
[rs16]: ../../docs/agent-runs/phase-16/run-status.md
[ca]: ../../docs/agent-runs/phase-15/verification/derived/combined/combined-a/experiment-summary.json
[cb]: ../../docs/agent-runs/phase-15/verification/derived/combined/combined-b/experiment-summary.json
[a3man]: ../../docs/agent-runs/phase-15/verification/experiments/p15-a3-spark-10k-r5/spark/_run-manifest.json
[b3man]: ../../docs/agent-runs/phase-15/verification/experiments/p15-b3-spark-50k/raw-run-01/spark/_run-manifest.json
[cap8]: ../../docs/agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.csv
[c3t]: ../../docs/agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r3_raw-run-01/timeline.svg
[ft]: ../../docs/agent-runs/phase-15/verification/derived/runs/p15-f-failure-recovery_raw-run-01/timeline.svg
[dlev]: ../../docs/agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels.csv
[plan]: ../../docs/agent-runs/phase-15/verification/plan-full-3bdbe31/course-3bdbe31e97e9-infra-20261122T080644Z.plan-record.json
[ledger]: ../../docs/agent-runs/phase-15/verification/b4-rerun/ledger-after-pass-2.redacted.json
[inv15]: ../../docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md
[inv16]: ../../docs/agent-runs/phase-16/verification/inventory-cleanup/README.md
[held]: ../../docs/agent-runs/phase-16/verification/frozen/p16-er-held-out/raw/held-out/held-out-evaluation-report.json
[rm]: ../../docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/suite-run-01/3-retrieval/retrieval-metrics.csv
[aq]: ../../docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/suite-run-01/4-answer-quality/answer-quality.json
[perf]: ../../docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/suite-run-01/5-performance-elasticity/performance.json
[fm]: ../../docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/suite-run-01/6-agentic-factory/factory-metrics.json
[sheet]: ../../docs/agent-runs/phase-16/verification/human-rating-sheet.csv
[rep1]: ../../docs/agent-runs/phase-15/repair-01.md
[rep2]: ../../docs/agent-runs/phase-15/repair-02.md
[rep3]: ../../docs/agent-runs/phase-15/repair-03.md
[rep16]: ../../docs/agent-runs/phase-16/repair-01.md
[inc21]: ../../docs/incidents/INC-2026-11-21-embedding-poison-message.md
[inc22]: ../../docs/incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md
[prof]: ../../docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md
[lab]: ../../docs/agent-runs/phase-05/human-gate-label-provenance-283-addendum.md
[split]: ../../docs/agent-runs/phase-13b/human-gate-er-split-v7.md
[rat3]: ../../docs/agent-runs/phase-03/ratification.md
[g00]: ../../docs/agent-runs/phase-00/human-gate.md
[g01]: ../../docs/agent-runs/phase-01/human-gate.md
[g02]: ../../docs/agent-runs/phase-02/human-gate.md
[g03]: ../../docs/agent-runs/phase-03/human-gate.md
[g04]: ../../docs/agent-runs/phase-04/human-gate.md
[g05]: ../../docs/agent-runs/phase-05/human-gate.md
[g06]: ../../docs/agent-runs/phase-06/human-gate.md
[g07]: ../../docs/agent-runs/phase-07/human-gate.md
[g08]: ../../docs/agent-runs/phase-08/human-gate.md
[g09]: ../../docs/agent-runs/phase-09/human-gate.md
[g10]: ../../docs/agent-runs/phase-10/human-gate.md
[g11]: ../../docs/agent-runs/phase-11/human-gate.md
[g12]: ../../docs/agent-runs/phase-12/human-gate.md
[g13]: ../../docs/agent-runs/phase-13/human-gate.md
[g13a]: ../../docs/agent-runs/phase-13b/human-gate-part-a.md
[g13b]: ../../docs/agent-runs/phase-13b/human-gate-part-b.md
[g14]: ../../docs/agent-runs/phase-14/human-gate.md
[g15]: ../../docs/agent-runs/phase-15/human-gate.md
[g16]: ../../docs/agent-runs/phase-16/human-gate.md
