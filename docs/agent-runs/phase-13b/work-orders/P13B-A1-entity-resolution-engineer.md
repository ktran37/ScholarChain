# Work order P13B-A1: ER stratified re-split, dry run only (entity-resolution-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part A. Decisions 3-7 of `docs/agent-runs/phase-13b/drafts/preparation.md` (sha256 `dfd9b3d9…39ab`), accepted by the human in chat on 2026-11-17 ("accept all decisions, implement bedrock client"). Binding condition: the professor's approval, `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` (sha256 `28045152…0291`), conditions 3 and 4.

Owner: `entity-resolution-engineer`. Territory: `modules/entity-resolution/**` only (main, test, module README). Do not write anywhere else, in particular not under `docs/`; the orchestrator assembles evidence there.

## Hard limits

1. **$0.** No AWS, Anthropic or Voyage call. No network.
2. **Dry run only.** No held-out metric of any kind is computed on the real gold set in this work order: no `evaluate`, no resolver run joined to the split, no precision, recall, F1 or confusion matrix on HELD_OUT real pairs. Metrics code is tested only on TEST-ONLY synthetic fixtures in temporary directories. The split is frozen only after the human approves it in `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (a later work order, P13B-A3).
3. **No tuning.** No threshold, policy, prompt or calibration change.
4. **Inputs are read-only.** Never edit `combined-labels-283.csv`, `rule2-labels-approved.csv`, `split-manifest-283.json`, `modules/entity-resolution/review-queue*/**` or `batch-labels-reviewed.csv`. Version `/6` manifests stay readable and verifiable (the Phase 5 split is history).
5. **Host rules.** One Bash command per call: no `;`, `&&`, `||` or pipes (they stall on permission prompts). Run long commands in the foreground, never in the background. Only one sbt at a time. Format with sbt (`entityResolution/scalafmt`, `entityResolution/Test/scalafmt`); scalafmt is not on PATH. Avoid the words "secret", "credentials" and ".key" in Bash commands (the guard blocks them). You cannot write report files: end with your report as your final message.

## Inputs (sha256 checked by the orchestrator, 2026-11-17T20:54Z)

| Input | sha256 |
|---|---|
| `modules/entity-resolution/review-queue/review-queue.jsonl` (651 pairs, `review-queue-rules/2`) | `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e` |
| `docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv` (283: 187 MATCH, 96 NON_MATCH) | `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16` |
| `docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv` (83 rule-2 labels; source of the "rule-2" stratum) | `41c321917d6560a131c9838515002faac461e575f530cc04b525d5e97e87ec11` |
| `docs/agent-runs/phase-05/verification/rule2-evaluation/split-manifest-283.json` (`/6`, history) | `b532ff17a589c692763022e9252147e1f8de7dfc99211ba91dcf16005e1cf58d` |

The source of each label (200-batch or rule-2) must come from a recorded file (for example the rule-2 label file's pairIds, or a queue field), never from a guess. Its sha256 goes into the manifest.

## Deliverables

### D1. Split `entity-work-grouped-split/7`, seed `scholarchain-er-split-seed/v2` (decision 3)

- Strata: task × label × source. The single rule-2 WORK_RESOLUTION MATCH joins the work MATCH stratum. Expected strata and 40 % HELD_OUT targets (round to nearest; the manifest records the rounding rule):

  | Stratum | Total | HELD_OUT target |
  |---|---:|---:|
  | RESEARCHER_IDENTITY MATCH (200-batch) | 159 | 64 |
  | RESEARCHER_IDENTITY NON_MATCH (200-batch) | 14 | 6 |
  | RESEARCHER_IDENTITY NON_MATCH (rule-2 hard negative) | 59 | 24 |
  | WORK_RESOLUTION MATCH (200-batch + 1 rule-2) | 28 | 11 |
  | WORK_RESOLUTION NON_MATCH (rule-2 hard negative) | 23 | 9 |
  | All | 283 | 114 (75 positive, 39 negative) |

  If your counts from the files differ from this table, do not adjust to fit: report the difference.
- Components are computed over the whole queue, as in `/5`-`/6`. Components other than the giant one (184 of 283 pairs) stay whole and are assigned to approach the per-stratum targets. The giant component is divided by a deterministic, seeded assignment that meets the per-stratum targets while minimising the number of entities (group keys) that appear in both splits. Document the algorithm in the `SplitDesign` scaladoc and the module README, including what "minimising" means (exact optimum, or a stated heuristic with its tie-breaks). The same inputs and seed must give byte-identical output.
- Acceptance tolerance: each stratum's HELD_OUT count equals its target or differs by at most 1, and the manifest reports target, achieved and difference per stratum. A stratum that cannot be met is reported, not hidden.
- Leakage under `/7`: the existing leakage check flags any shared key. For `/7` the manifest lists every shared group key (with its kind: entity or work, and the number of CALIBRATION and HELD_OUT labelled pairs carrying it), and verification must check that the listed set equals the recomputed set exactly. Leaks outside the divided component must still be refused. Duplicate or swapped-orientation pairs across splits must still be refused.
- **Leak-free subset:** the HELD_OUT pairs none of whose group keys appear on a CALIBRATION pair. The manifest gives its size per stratum and per task, and lists its pairIds (or a flag per assignment).
- Manifest status: the dry-run manifest carries an explicit status (for example `"status": "DRY_RUN"`), the input sha256 values and paths, the version, the seed, the rounding rule and the algorithm name. A DRY_RUN manifest must be refused by every command that computes held-out metrics (`evaluate`, candidate recall on held-out, and any other), with a clear message naming the missing human approval. Design, but do not run on the real data, the freeze step that turns it into a frozen manifest; it must require the path of the human approval record (`human-gate-er-split-v7.md`) to exist and record its sha256 and the dry-run manifest's sha256.
- A CLI subcommand (for example `ReviewCli dry-run-split --queue … --labels … --rule2-labels … --out …`) writes the manifest and a short human-readable report (Markdown) beside it: per-stratum table (total, target, achieved, difference), per-task and per-partition counts, number and list of shared entities, leak-free subset size per stratum, and a one-paragraph statement of the trade-off (the giant component had to be divided; some entities appear on both sides; metrics will be reported on all held-out and on the leak-free subset). Run it yourself once into a scratch directory under `modules/entity-resolution/target/` and report the exact command, the output sha256 values, and the counts. The orchestrator will re-run the same command into `docs/agent-runs/phase-13b/verification/` and compare bytes.

### D2. Firewall (decision 5)

The frozen manifest is the only input that names held-out pairs. Every calibration, threshold-selection, prompt or recheck path in the module that reads a split must read CALIBRATION pairs only. Inventory those paths in your report (file:line). Add a test that proves a calibration or threshold command refuses (non-zero exit, clear message, no output written) when given a HELD_OUT pair or labels that include HELD_OUT pairs; and a test that held-out evaluation is a separate, explicitly named command that refuses a DRY_RUN manifest. If no calibration command exists yet, state that, and put the guard in the shared code path that any future one must call (for example a `CalibrationInputs` function returning only CALIBRATION pairs and refusing otherwise), with its test.

### D3. Label-correction tooling (decision 6, professor condition 4)

- Log format: `label-corrections.csv`, columns exactly `pairId,oldLabel,newLabel,justification,evidence,date,reviewer,split`. The real log is human-written under `docs/agent-runs/<phase>/`; you write only TEST-ONLY fixtures in temporary directories.
- A CLI subcommand (for example `apply-corrections --labels … --corrections … --split-manifest … --out …`) that validates every row (pairId exists; oldLabel equals the current label; newLabel is a valid label and differs; date is ISO; split equals the pair's split in the manifest; reviewer non-empty) and writes a NEW versioned labels file plus a provenance manifest (input labels sha256, log sha256, split manifest sha256, output sha256, rows applied, per-split counts). It refuses to write over its input or over any existing file.
- A HELD_OUT correction must cite evidence independent of the model's predictions: refuse a held-out row whose evidence is empty or whose justification or evidence refers to a prediction (state the exact rule, for example a case-insensitive word list such as prediction, predicted, model, resolver, score, LLM, adjudicat…; test each word). State that this is a text rule and cannot prove independence; the human reviewer is the authority.
- A correction never moves a pair between splits: the frozen assignments stay keyed by pairId. Explain how an evaluation binds a corrected labels file to the frozen split (for example through the provenance manifest chain), and that corrected held-out labels are never an input to calibration (D2's guard applies to corrected files too).

### D4. Report format (decision 7, professor condition 3)

Code (and tests on TEST-ONLY data) for the evaluation report that the later frozen run will produce: per task and partition, precision, recall, F1 and the confusion matrix (TP, FP, TN, FN) with numerators and denominators; Wilson 95 % intervals (state z and the formula; test against hand-computed values); the same for the leak-free subset; a "before and after corrections" section when a correction manifest is supplied; a fixed sample-size limitations paragraph that is filled with the actual n per cell; and a line labelling any Phase 5 result as from the old `/6` split (23 held-out pairs). Reuse the existing `Evaluation` code where it fits; say what is new.

### D5. Tests and docs

Module tests for every behaviour change, each failing before and passing after (state how you checked fail-before, or say you did not). Update the module README (split section). Do not touch other modules.

## Commands you run

- `sbt entityResolution/scalafmt`, `sbt entityResolution/Test/scalafmt`
- `sbt entityResolution/test` (and `sbt entityResolution/scalafmtCheckAll`)
- The dry-run subcommand once, into `modules/entity-resolution/target/<scratch>/`.

The orchestrator runs the full `sbt check` afterwards; do not run it.

## Report

End with the report contract: STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN (exact), TEST RESULTS (real counts), VALIDATION RESULTS (dry-run counts per stratum, shared entities count and list, leak-free size, output sha256 values), ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE.
