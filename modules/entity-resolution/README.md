# ScholarChain entity-resolution module

## Human review tooling (P5-WO-02) - `org.scholarchain.entityresolution.review`

Everything in this package is HUMAN REVIEW tooling. It builds a source-traceable queue of candidate pairs,
a label template, a stratified labeling batch, a leakage-resistant calibration/held-out split and an
evaluation against human labels. A tool output is never a label: every queue entry is
`UNREVIEWED`; labels, reviewer and timestamp values come only from the label file; who performed the review is
attested in the signed provenance record for the evaluated file. Reviewer authenticity remains pending human verification.

### Commands (run from the repository root)

```text
# 1. Build the queue (deterministic; default output modules/entity-resolution/review-queue/)
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli queue"
#    optional: --repo-root DIR --out-dir DIR --with-suggestions (adds the unreviewed agent-suggestion field)
#    OPT-IN (P5-WO-43): --include-crossref-expansion --out-dir <NEW directory>
#      appends the 30 Crossref expansion works (datasets/samples/expansion/crossref-works-expansion.jsonl,
#      sha256 c09dec1b..., provenance sha256 089837a5...). Both files are pinned by sha256; a missing or
#      different file exits 2 and writes nothing. Needs an explicit --out-dir. Without the flag the output
#      is the historical queue, byte for byte.
#    REFUSAL (every `queue` run, default and opt-in; round 20 NEW-2): an explicit `--out-dir` whose target
#      lies in a directory named `review-queue` is refused with exit 2, before anything is read or written.
#      The name is compared case-insensitively, and the path is resolved the way the kernel resolves it
#      (symbolic links followed, `..` applied after the link target, dangling links followed too), so
#      `Review-Queue`, a symlink into `review-queue/`, and `link/..` through such a link are all refused.
#      For an output directory INSIDE the repository only the components below the repository root are
#      compared. For a directory OUTSIDE the repository the full resolved path is compared, so an outside
#      ancestor named `review-queue` is refused too (a conservative over-refusal, pinned by a test). A path
#      that cannot be resolved (a symbolic link loop, or more links than the limit of 40) is refused with
#      exit 2 ("cannot resolve --out-dir") and nothing is written; evaluate-held-out reports the review-queue refusal
#      with exit 1 and queue with exit 2, as before. The default regeneration (NO --out-dir) writes the
#      working-tree queue (untracked in git at the time of the check) as before.
#      Duplicates: an expansion work whose canonical DOI equals a non-synthetic DBLP, Crossref or OpenAlex
#      DOI, or an earlier expansion record's DOI, is not appended; the count is in the manifest `expansion`
#      block (duplicatesRemoved; 0 for the working-tree expansion, untracked in git at the time of the check). The rules are unchanged: the expansion
#      works reach candidates through R2 (surname block), R5 (surname block, incompatible given names) and
#      W2, W3, W4, W5 (title similarity, title band, venue and year, shared authors).
#    REFUSES (exit 1) when batch-manifest.json or a split manifest in --out-dir binds a different queue hash;
#    --force-regenerate overrides it and appends a line to regeneration-log.jsonl (only valid before any label exists)
#    ALSO REFUSES (exit 1, even with --force-regenerate) when a *label*.csv beside the queue has a non-empty
#    label, reviewer or reviewedAt cell (labelling has begun); freeze-batch applies the same rule when it would
#    replace a frozen batch, and a forced freeze-batch is appended to regeneration-log.jsonl too
#    The files of `queue` and of `freeze-batch` are written all-or-nothing (temporary files, then atomic moves
#    with rollback): a failure leaves the directory as it was.

# 2. After the human fills labels (copy labels-template.csv to a file you own):
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli validate-labels \
  --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels <your-labels.csv> \
  [--batch-manifest modules/entity-resolution/review-queue/batch-manifest.json]
# (with --batch-manifest it also prints labelledPairsOutsideBatch=N; report only, never refused)
# (P5-WO-42: the first stdout line is validatorVersion=review-label-validator/1, separate from toolVersion)
# (round 16 B-3, stdout: `validate-labels` prints `validatorVersion=<LabelFile.ValidatorVersion>` as its FIRST line,
#  then the accepted/rejected counts. `check-split` prints the verification problems, one per line, and on success
#  prints `labelValidatorVersion: <v>` followed by `split verified: no leakage, hashes match`; <v> is the recorded
#  `labelValidatorVersion` of a /6 split, or the not-recorded marker for a /5 split.)

# 3. Freeze the split (only over validated MATCH / NON_MATCH labels; refuses to overwrite a different frozen file)
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-split \
  --queue ... --labels ... --out <split-manifest.json> [--batch-manifest <batch-manifest.json>]"
# (--batch-manifest records batchManifestSha256 = sha256 of that file in the split manifest; absent otherwise)
# (P5-WO-26: refuses, exit 2 and nothing written, when the label file has NO decisive MATCH / NON_MATCH label,
#  for example an unfilled template: an empty frozen split would block the real freeze through the overwrite
#  protection. No other minimum count is enforced.)

# 4. Re-verify a frozen split (hashes, recomputed assignments, every descriptive field, leakage)
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli check-split \
  --queue ... --labels ... --manifest <split-manifest.json> [--batch-manifest <batch-manifest.json>]"
# (P5-WO-26: a supplied --batch-manifest must be the one the split records in batchManifestSha256, else exit 1)

# 5. Freeze the stratified labeling batch (reads the queue only; refuses to overwrite a different batch)
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-batch \
  --queue modules/entity-resolution/review-queue/review-queue.jsonl \
  --out-dir modules/entity-resolution/review-queue [--size 200]"

# 6, 7. RETIRED (P13B-A3a, human decision D-C (b) in docs/agent-runs/phase-13b/human-gate-er-split-v7.md):
#    `evaluate` and `candidate-recall` refuse EVERY split manifest outright (exit 1, nothing written, no flag
#    parsed). A FROZEN entity-work-grouped-split/7 split is evaluated only by `evaluate-held-out` (step 10).
#    /5 and /6 splits are history: their results stay in the committed Phase 5 reports and are not recomputed.
#    The report code stays as a LIBRARY over a verified frozen /7 split only (see "Evaluation" below).
#    `freeze-split` and `check-split` (/6) stay, to verify the Phase 5 history split.

# 8. P13B-A1: stratified split /7, DRY RUN (manifest + Markdown report beside it; no metric). See "Split /7" below.
#    P13B-A3c: every /7 command (8-10) anchors the repository root from the module's code location, which must lie
#    under modules/entity-resolution/. Plain `sbt runMain` runs a COPY of the module jar under target/bg-jobs/ at
#    the build root and is refused; "set ThisBuild / bgCopyClasspath := false" (a command-line setting, no build
#    change) keeps the module jar in place. Measured 2026-11-17 (P13B-A3e) by check-split-v7 of the dry run of
#    record with --approval-record, launched that way: the code location relative to the root is
#    modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar (anchor
#    production); NOT the classes directory, which only the forked test classpath uses. The jar name follows the
#    Scala and project versions. check-split-v7 of a DRY_RUN given --approval-record prints this value before any
#    freeze, then freeze line 4 verbatim (the same function).
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli dry-run-split-v7 \
  --queue <queue.jsonl> --labels <labels.csv> --rule2-labels <rule2-labels.csv> --out <dir>/<name>.json"
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli check-split-v7 \
  --queue ... --labels ... --rule2-labels ... --manifest <manifest.json> \
  [--approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md]"   # required for a FROZEN manifest;
#    for a DRY_RUN it adds two lines: the record loaded (sha256), the anchor kind and the code location a freeze
#    launched the same way records, then "code location <loc> relative to the repository root (anchor: <kind>)"
# 9. Freeze (ONLY after the human approval record exists; not run on real data in P13B-A1 or P13B-A3a)
#    Only the canonical record docs/agent-runs/phase-13b/human-gate-er-split-v7.md is accepted, resolved against
#    the anchored repository root, and it must hold the line
#    "APPROVED dry-run manifestSha256: <the dry-run manifestSha256>" (see "Approval record").
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-split-v7 \
  --queue ... --labels ... --rule2-labels ... --dry-run-manifest <dry-run.json> \
  --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --out <frozen.json>"
# 10. Calibration firewall, label corrections, held-out evaluation (all refuse a DRY_RUN manifest, and all
#     verify the frozen manifest IN FULL against the queue, the split's labels, the rule-2 labels and the record)
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli calibration-inputs \
  --queue ... --split-labels <labels the split was made from> --rule2-labels ... \
  --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --split-manifest <frozen.json> \
  --labels <CALIBRATION-only labels.csv> --out <calibration-inputs.json>"
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli apply-corrections \
  --queue ... --rule2-labels ... --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md \
  --labels <labels.csv> --corrections <label-corrections.csv> --split-manifest <frozen.json> --out <labels-vN.csv> \
  [--split-labels <labels the split was made from; default --labels>] \
  [--previous-provenance <labels-vN-1.provenance.json>]"
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli evaluate-held-out \
  --queue ... --labels <original labels> --rule2-labels ... --split-manifest <frozen.json> \
  --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --run-dir <run-dir> --out-dir <dir> \
  [--corrected-labels <labels-vN.csv> --corrections-provenance <labels-vN.provenance.json>]"
# 11. P13B-ER1: the production adjudication firewall artifact (pair IDs, endpoint keys, partitions only;
#     no label file read, no metric). See "Production adjudication firewall" below.
sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli firewall-artifact-v7 \
  --split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json \
  --queue modules/entity-resolution/review-queue/review-queue.jsonl \
  --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md \
  --out modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json"

sbt entityResolution/test
```

Each command accepts only its own flags (P5-WO-26): `queue` takes `--repo-root`, `--out-dir`, `--with-suggestions`, `--force-regenerate`; `validate-labels` takes `--queue`, `--labels`, `--batch-manifest`; `freeze-split` takes `--queue`, `--labels`, `--out`, `--batch-manifest`; `check-split` takes `--queue`, `--labels`, `--manifest`, `--batch-manifest`; `freeze-batch` takes `--queue`, `--out-dir`, `--size`, `--force-regenerate`. A flag that belongs to another command is a usage error (exit 2, nothing read or written). A repeated flag takes the LAST value in the `ReviewCli` commands (only `ResolveCli` refuses a repeated flag).

Exit codes (P5-WO-26 states them per command; this table replaces the one-line summary, which contradicted itself on `evaluate`/`candidate-recall` versus the other commands; P13B-A3a retired those two commands and with them exit code 3, the INVALID diagnostic). Rule: an INPUT path that cannot be read (missing, a directory, not UTF-8, an invalid path string) is always 2; a validation or binding rule that says no is 1; every command accepts only its own flags, and a flag that belongs to another command, an unknown flag, a flag without its value and a stray argument are 2 with nothing read or written.

| Command | 0 | 1 (refusal) | 2 (usage or input error) | 3 |
|---|---|---|---|---|
| `queue` | files written (all-or-nothing), or a byte-identical rerun | a label file beside the queue has a non-empty `label`, `reviewer` or `reviewedAt` cell (also with `--force-regenerate`); a batch or split manifest binds another queue hash and there is no `--force-regenerate` | usage; an explicit `--out-dir` inside a `review-queue` directory (case, symlink and `..` aware; round 20 NEW-2: refused on every run, default and opt-in, nothing written); source samples missing or unreadable; I/O error while writing (the directory is restored) | - |
| `validate-labels` | every row accepted | at least one row rejected (listed on stdout) | usage; unreadable `--queue`, `--labels` or `--batch-manifest`; queue, header or CSV invalid | - |
| `freeze-split` | split written, or the same bytes already at `--out` | leakage found; a DIFFERENT frozen split already at `--out` | usage; unreadable input; label file with rejected rows; **no decisive label** (nothing written); batch manifest unreadable or binds another queue; I/O error while writing | - |
| `check-split` | split verified | verification problems (hash, recomputed assignments, a recomputed descriptive field, leakage); the manifest reads but is not JSON, too deep or ill-typed; a supplied `--batch-manifest` is not the one the split records (or it records none) | usage; unreadable `--queue`, `--labels`, `--manifest` (a missing file is 2) or `--batch-manifest`; label file with rejected rows; batch manifest binds another queue | - |
| `freeze-batch` | batch written (all-or-nothing) | a DIFFERENT frozen batch exists, or filled label files sit beside it | usage; unreadable or malformed `--queue`; `--size` invalid; I/O error while writing | - |
| `evaluate`, `candidate-recall` (RETIRED, P13B-A3a) | - | EVERY invocation: any split manifest (`/5`, `/6`, a `/7` DRY_RUN or FROZEN), any flags, including a usage error; nothing is written. Only a `--split-manifest` that is a regular file of at most 16 MiB (`EvaluateCli.RetiredManifestMaxBytes`, 16777216 bytes) is read, to choose the explanation; a directory, FIFO, device or larger file is never read (P13B-A3c, round 4 finding 8) | - | - |
| `dry-run-split-v7`, `check-split-v7`, `freeze-split-v7`, `calibration-inputs`, `apply-corrections`, `evaluate-held-out` (P13B-A1), `firewall-artifact-v7` (P13B-ER1: also exit 1 for a `--split-manifest` that is not the canonical frozen manifest, a `--queue` that is not the queue it records, or a manifest or queue whose sha256 differs) | written or verified | label, rule-2, split, firewall, correction or binding rule; EVERY problem with the approval record FILE that `--approval-record` names (missing file, unreadable, a directory, an empty value, not the canonical path, not approving: the record is the human gate, never an input error; P13B-A3c makes the documentation agree); a FROZEN `check-split-v7` without `--approval-record` (the flag is optional for that command; P13B-A3e); a root that cannot be anchored (P13B-A3c); a DRY_RUN where a frozen split is needed; a pre-/7 manifest for `evaluate-held-out`; an existing different (or, for `calibration-inputs` and `apply-corrections`, any existing) output file; output inside `review-queue`; a HELD_OUT binding that is not valid (`evaluate-held-out` has no diagnostic mode); a run made from another queue; a malformed or too deeply nested split manifest or run manifest | usage (unknown or valueless flag, a missing REQUIRED flag, including a missing `--approval-record` FLAG for `freeze-split-v7`, `calibration-inputs`, `apply-corrections` and `evaluate-held-out` (P13B-A3e, review round 5b finding 5: the flag is exit 2, the file exit 1); `--allow-invalid-held-out` is unknown); an empty `--run-dir` (refused before any directory walk; P13B-A3c) or an empty `--out-dir` of `evaluate-held-out` (it would name the working directory; P13B-A3e, review round 5b finding 4); unreadable input other than the approval record (including a queue it cannot parse, `--run-dir` not a directory or without `manifest.json`); unresolvable output path | - |
| `ResolveCli` (resolve) | run written (or the identical run directory already exists) | processing error (policy, contract or invariant failure; an existing run directory with different content) | usage (every flag conflict listed under "Resolve CLI flags"); unreadable input file; invalid path string | - |

Note on output failures: an I/O error while WRITING is 2 in the `ReviewCli` commands (`queue`, `freeze-split`, `freeze-batch`: the caught `IOException`) and in the /7 commands; the retired `evaluate` and `candidate-recall` wrote with 1 (history).

Changes of an exit code in P5-WO-26 (every one): `check-split` with a missing or unreadable `--manifest` 1 -> 2; a flag of another command (for example `freeze-split --manifest m`, which used to exit 0 and write `./split-manifest.json`; `--with-suggestions` or `--force-regenerate` on a command that does not use them) 0/1 -> 2; `freeze-split` over a label file with no decisive label 0 -> 2; `check-split --batch-manifest` for a split that records another batch (or none) 0 -> 1; `candidate-recall --run-dir` of a run made from another queue 0 -> 1; `evaluate`/`candidate-recall` with an invalid `--out-dir` string uncaught exception -> 2; `evaluate` with an unrelated unreadable file in the run directory 2 -> 0 (only the needed files are read); `evaluate` with a symbolic link where a needed run file belongs 0 -> 2 (not followed); `evaluate` with a deeply nested queue, split manifest or run manifest StackOverflowError -> 1; `queue`/`freeze-batch` over a label file with only `reviewer` or `reviewedAt` filled 0 -> 1; `ResolveCli` with a duplicated flag, `--queue` plus `--phase4-*`, `--phase4-pair-candidates` alone, or `--phase4-include-coauthor-pairs` without works and candidates 0/1 -> 2; a queue line with an Int-overflowing coauthor prefix uncaught `NumberFormatException` (no manifest) -> 0 with the line read. Reviewer names such as `Open AI` or `G P T` are now rejected rows (`validate-labels` 1 instead of 0). The codes of every other refusal are unchanged.

The label guard of `queue` / `freeze-batch` is BEST EFFORT (R4-3): it sees only `*label*.csv` files (any case) in the queue directory whose header has a `label`, `reviewer` or `reviewedAt` column (any case, comma or semicolon separated) with a non-empty cell in it, and it fails closed on a file it cannot read as UTF-8 CSV. A label file saved elsewhere or under another name is not seen. A byte-identical rerun of `queue` writes nothing and succeeds even when label files exist.

### Queue files (`modules/entity-resolution/review-queue/`)

| File | Content |
|---|---|
| `review-queue.jsonl` | one JSON object per candidate pair, `review-queue-v1`, state `UNREVIEWED`, empty label fields; the machine queue (it keeps `categories`, marked `categoriesStatus`: tool-generated, unreviewed, not a label) |
| `review-queue-manifest.json` | provenance: input paths and sha256, loader counters, per-category and per-rule counts, output hashes |
| `review-sheet.csv` | read-only context for the human: `pairId,task,sideA,sideB,evidence` (no categories, no verdict wording) |
| `labels-template.csv` | the empty label template: pair IDs only (copy it and fill the copy) |
| `review-queue-synthetic-excluded.jsonl` | synthetic pairs (ORCID test records); excluded from the main queue and the label template |
| `batch-manifest.json`, `batch-labeling-sheet.csv`, `batch-labels-template.csv` | the frozen stratified labeling batch (below); selected from the RULE-1 queue, whose hash `batch-manifest.json` binds (see "Adopted rule-2 queue" below) |
| `batch-labels-reviewed.csv` | the 200 human-reviewed labels of that batch (subject of a signed human attestation; never rewritten by tooling) |
| `regeneration-log.jsonl` | one line per forced regeneration (appended, never replaced) |

#### Adopted rule-2 queue (P5-WO-ADOPT-RULE2, 2026-11-10)

The human decided (relayed by the orchestrator on 2026-11-10) to adopt the `review-queue-rules/2` queue as the
committed queue, so that the committed tree reproduces the Phase 5 rule-2 evaluation (whose
`evaluation-report.json` records `inputs.queueSha256` `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`).

- `review-queue/` now holds the rule-2 builder output: 651 main pairs (516 researcher-identity, 135 work),
  `pairRuleVersion` `review-queue-rules/2`, `toolVersion` `er-review-tooling/1`.
- How the files were produced: by the committed builder, not copied from the evaluation scratch directory.
  `sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli queue --repo-root <repo> --out-dir <scratch>/adopt-rule2"`
  (exit 0, "wrote 5 files ...; main pairs 651") into a scratch directory outside the repository, because the
  in-place run is refused (labels exist) and `--out-dir` refuses any `review-queue` directory. The five output
  files were then copied into `review-queue/`, and `cmp` showed them byte-identical both to the scratch output and
  to the evaluated `queue-v2` files. `HistoricalFixturesSpec` pins that a fresh build gives exactly the committed bytes.
- The rule-1 queue (568 pairs, `review-queue-rules/1`) is kept BYTE FOR BYTE under
  `modules/entity-resolution/review-queue-rule1/` (the five builder files, copied from `review-queue/` before the
  adoption; `cmp` identical). The current builder cannot regenerate it (it runs rule 2); it is a frozen record.
- Not changed: `batch-manifest.json`, `batch-labeling-sheet.csv`, `batch-labels-template.csv`,
  `batch-labels-reviewed.csv`, `regeneration-log.jsonl`. The batch files are the record of the batch selected from
  the rule-1 queue, and `batch-manifest.json` still binds `queueSha256` `07c89330...` (the rule-1 copy). It is NOT
  bound to the adopted queue: `freeze-split`, `check-split` and `evaluate` with
  `--batch-manifest review-queue/batch-manifest.json` against `review-queue/review-queue.jsonl` are refused
  ("the batch manifest binds queue sha256 07c89330..., not the queue 33532e28..."). Use the batch manifest with
  `review-queue-rule1/review-queue.jsonl`. The rule-2 evaluation did not use `--batch-manifest`.
- The adoption is not a `--force-regenerate`, so no line was appended to `regeneration-log.jsonl` (the log is
  written only by the tool); this section is the record of the adoption.
- All 200 signed labels validate against the adopted queue (200 accepted, 0 rejected), because rule 2 only ADDS
  pairs and every rule-1 pair is reproduced field for field except `ruleVersion` (`ReviewPairsNegativesSpec`).
- Limit: `review-queue-rule1/` is not named `review-queue`, so the `--out-dir` refusal of the CLI does not protect
  it. An overwrite would be caught by the sha256 pins of `HistoricalFixturesSpec` under `sbt check`.
- Historical measurements in this README dated before 2026-11-10 that name
  `modules/entity-resolution/review-queue/review-queue.jsonl` refer to the rule-1 bytes (sha256 `07c89330...`),
  now at `review-queue-rule1/review-queue.jsonl`.

The label file `review-labels-v1` is CSV (UTF-8, RFC 4180) with the header exactly
`pairId,label,reviewer,reviewedAt,adjudicationStatus,notes`. `label` is `MATCH`, `NON_MATCH` or `UNSURE`;
`adjudicationStatus` is `SINGLE_REVIEWER`, `ADJUDICATED` or `DISPUTED`; `reviewedAt` is an ISO-8601 instant not
in the future. A row is rejected for a reviewer value that names a tool, an agent or a placeholder (see
"Reviewer name rules" below), a tool-suggestion value in `label`, an unknown or duplicated pair ID, a synthetic
pair, a partly filled row or a wrong field count; a different header is refused as a whole. The validator
checks FORM only; reviewer authenticity is a human gate decision. `UNSURE` is human-reviewed but excluded from
calibration and metrics. A DISPUTED row with a decisive value (MATCH / NON_MATCH) is EXCLUDED from every
decisive metric of `evaluate` (precision, recall, F1, confusion, coverage, threshold sensitivity) and from the
gold of `candidate-recall`; it is counted in `labelCounts.disputedExcluded`. It re-enters the metrics only when
its label row carries a final status (for example ADJUDICATED, set by a human). No agent resolves a DISPUTED row.
The reports count labels per `adjudicationStatus` (`labelCounts.perAdjudicationStatus`, split
`countsByAdjudicationStatus`).

#### Reviewer name rules

Round 15 human decision 3 (NARROW), with the round 20 and 21 corrections. After removing invisible characters,
folding case, Cyrillic and Greek lookalikes, combining marks and separators, a reviewer value is refused when
it is one of the whole-value forms below, or it contains one of the FixtureTokens words anywhere in the value (see
the FixtureTokens sentence below). A real name that merely CONTAINS a tool, model or placeholder word is accepted.
Apart from the FixtureTokens rule, the rules are the whole-value rules plus the prefixed and agent-name-plus-role
forms; they are not "any word anywhere".

- A standalone tool or model identity, as the WHOLE value, with an optional version suffix: `Claude`,
  `Mistral`, `Bot`, `Agent`, `Tool`, `Gemini`, `Copilot`, `GPT-4`, `Mistral 7B`, `agent-1`.
- A single token that is a tool, model, agent-name or project word followed by an agent suffix word, with no
  separator: `buildengineer`, `codereviewer`, `agentengineer`. The prefix must be such a word, so surnames with a
  role-like ending (`Abbot`, `Kim`, `Lee`) are accepted.
- A multi-token value made only of tool or model words, role words, project words and version tokens, where at
  least one token is a tool or model word. Examples refused (round 20, all refused): `Claude Engineer`,
  `LLM Engineer`, `Mistral Engineer`, `Assistant Engineer`, `claude_engineer`, `Claude.Engineer`; also `LLM judge`,
  `AI assistant`, `GPT judge`, `Claude 3 Opus`, `Claude Updater`, `Mistral Responder`, and
  `entity-resolution-review-tool`. The role words are `RoleWords` (`judge`, `evaluator`, `grader`, `annotator`,
  `oracle`, `robot`, `chatbot`, `copilot`, `system`, `model`, `tool`, `service`, `auto`, `automatic`, `automated`,
  `agent`, `assistant`, `bot`, `reviewer`, `engineer`, `updater`, `responder`, `ai`); the project words are
  `ProjectWords` (`entity`, `resolution`, `review`).
- An agent name plus an agent role, in words, with a space, underscore or dot, or joined: the role words
  `AgentRoleWords` (`engineer`, `reviewer`, `updater`, `responder`) after a name word from `AgentNameWords`
  (`factory`, `build`, `domain`, `dataset`, `hadoop`, `entity`, `resolution`, `spark`, `storage`, `rag`, `service`,
  `test`, `code`, `infra`, `deploy`, `experiment`, `documentation`, `incident`, `dependency`). So `Test Engineer`,
  `Service Engineer`, `Storage Updater`, `build engineer`, `code_reviewer` and `entity resolution engineer` are
  refused. `Ilia Updater` and `Ilia Responder` are accepted (`Ilia` is not a name word).
- An agent slug (`build-engineer`), or a bare placeholder (`unknown`, `tbd`, `test`, `human`, `N/A` (the RAW value, any case, checked before folding;
`Na` is a surname and is accepted),
  `placeholder`, ...), tested on the whole value.

The FixtureTokens words `synthetic`, `fixture`, `fixtures`, `mock` and `dummy` are refused ANYWHERE in the value,
as a whole token. The TEST-ONLY markers are kept under decision 3's carve-out: `test` together with `only` (as a
token pair), and the joined `testonly` as a SUBSTRING match (Labels.scala `namesTool`, `whole.contains("testonly")`),
so `TEST-ONLY` and `XtestonlyY` are refused. The project name `entity resolution` is refused only as the whole
value `entityresolution` (`entity resolution`, `EntityResolution`).

Accepted examples: `Anna Mistral`, `Mistral Kim`, `Dana Opus`, `Anna Claude Lee`, `Ilia Judge`, `Ilia Engineer`,
`Ilia Updater`, `Resolution Kim`, `Ellen Entity`.

SURNAME POLICY (human decision D3, narrow, accepted 2026-11-07; AUTHOR-REPORTED, record `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`, not verified against the record in this README): the words `Na`, `Bard`, `Auto`, `Entity`,
`Resolution`, `System` and `Model` are NOT refused as whole values any more (`Na`, `Bard`, `Auto`, `Entity`,
`Resolution`, `System` and `Model` are accepted; `Na Kim`, `Bard Lee`, `Auto Ruiz`, `Entity Park`,
`Resolution Ortiz`, `System Wu`, `Model Ng` are accepted). The words that STAY refused as whole values are `Test`,
`Human`, `Name`, `Unknown`; `Claude`, `Mistral`, `Bot`, `Agent`, `Tool`, `Gemini`, `Copilot`; and `Opus`, `Haiku`
(AI model names). A residual cost is recorded by the human decision: a real person whose surname is `Opus` or
`Haiku` cannot sign labels until a human-override process exists. The FixtureTokens words (`Mock`, `Dummy`,
`Synthetic`, `Fixture`) stay token-level, refused anywhere. The TEST-ONLY rules are unchanged.

Trace for the decided words (Labels.scala): `Na` was in PlaceholderValues only; `Bard` was in ModelFamilies only;
`Auto`, `Entity`, `Resolution`, `System` and `Model` were in PlaceholderValues only (and `Auto`, `System`, `Model`
remain in RoleWords and `Entity`, `Resolution` in ProjectWords, where they refuse only with a tool word or an agent
role present). Removing them from the whole-value sets leaves no other rule that refuses them as a whole value.
The folded form `na` also covers `N/A` (both fold to `na`), so `N/A` is accepted as well.

KNOWN LIMIT (round 22 F-NEW-1, OPEN human decision; the behaviour is NOT changed by this text): `ai` is a role word
only (`RoleWords`), not a tool word, so it does not make a value a tool identity by itself. Examples:
`AI Bot` is REFUSED (`bot` is a tool word and `ai` a role word); `AIBot` is ACCEPTED (the prefix `ai` is not a tool,
model, agent-name or project word, so the suffix rule does not apply); `AI Engineer` is ACCEPTED (no tool word is
present). Whether `ai` counts as a tool word is a human decision; until then these three outcomes stand.

There is no override and no flag that relaxes the check; the test-only variant is `private[review]`.

What this guard CANNOT do: name validation cannot prove that a reviewer is a human. It is a best-effort guard
on the spelling of the reviewer value only. The human authenticity of every reviewer is a manual gate decision
(see the phase gate record).

### Round 15 decisions (human, 2026-11-07; AUTHOR-REPORTED, record `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`, not verified against the record in this README)

- Decision 1 (FORBID): two distinct author positions of ONE source record are different people even when
  they share an exact identifier. An identifier agreement between them is `CONFLICT` (path `EXACT_IDENTIFIER`,
  reason `SAME_RECORD_DISTINCT_POSITIONS_IDENTIFIER_AGREE`, shadow `REJECTED`, disagreement flagged): it is
  never ACCEPTED and never merged (the clusterer refuses a same-record merge as a cannot-link). An exact
  repeated copy of one author mention is NOT this case: it is one endpoint pair and collapses as a
  `DUPLICATE_PAIR` at intake, as before. Code version `er-resolve/9`.
- Decision 3 (NARROW): the reviewer name refusal applies only when the tool, model or placeholder word is the
  whole value (see "Reviewer name rules"). Best effort: name validation cannot prove human authenticity.
- The evaluation and candidate-recall versions are NOT changed by these decisions: `er-evaluation/5`
  (`review/Evaluation.scala`, `EvaluationTool.Version`) and `er-candidate-recall/5` (`review/CandidateRecallTool.scala`,
  `CandidateRecallTool.Version`), as in the versions table above; the /5 bump is the P5-WO-30 all-source change, not one of these decisions.
- Decision 4 (manifest format): the run manifest schema is `resolution-manifest-v2` (was `resolution-manifest-v1`).
  Readers: the run-manifest reader of `evaluate` and `candidate-recall` (`EvaluationTool.runManifestShape`)
  accepts v2 only. A v1 run is REFUSED with a message to re-run `resolve`; it is not migrated. The v2 manifest
  adds the fields of rounds 14 and 16 (`intake.invalidRecordsIncludingRunFailures`, `intake.runFailuresByReason`,
  `intake.invalidRecordsDefinition`, `llm.decisionBuildFailedByTask`, `input.sourceVersionDefinition`).

### Pair generation rules (`review-queue-rules/2`)

The rules decide nothing: every candidate is a question for the human. A category says why a pair was
proposed, not what the answer is.

| Rule | Task | Pair |
|---|---|---|
| `R1_SAME_WORK_SAME_POSITION` | researcher | two source records with the same canonical DOI, authors at the same one-based position |
| `R1B_SAME_WORK_NAME_AT_OTHER_POSITION` | researcher | same DOI, a name that matches at a different position |
| `R2_CROSS_WORK_SURNAME_BLOCK` | researcher | mentions of different works that share a folded surname and whose names are not plainly different |
| `R3_CROSS_WORK_SAME_ORCID` | researcher | same ORCID on different works |
| `R4_CROSS_WORK_SAME_OPENALEX_AUTHOR_ID` | researcher | same OpenAlex author id on different works |
| `R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN` | researcher | rule 2. Same folded surname on different works, given names present on both sides and incompatible (`NameRelation.DIFFERENT`), NO shared ORCID and NO shared OpenAlex author id, plus corroborating context: the same folded venue, or a year delta of at most `HardNegativeMaxYearDelta` (5) |
| `W1_DOI_EXACT` | work | same canonical DOI in two sources |
| `W2_TITLE_YEAR_SIMILAR` | work | similar title and year (title Jaccard at least `SimilarTitleMin`, 0.5) |
| `W3_TITLE_BAND_BELOW_THRESHOLD` | work | rule 2. Different work keys whose title Jaccard is in the band `[HardNegativeTitleMin, SimilarTitleMin)` = `[0.2, 0.5)` |
| `W4_SAME_VENUE_YEAR_PARTIAL_TITLE` | work | rule 2. Different work keys, the same folded venue, the same year, some title overlap but below `SimilarTitleMin` |
| `W5_SHARED_AUTHORS_DIFFERENT_TITLE` | work | rule 2. Different work keys sharing at least `SharedAuthorMin` (2) folded author names with a title Jaccard below `SimilarTitleMin` ("same team, different paper") |

#### Rule version 2: hard-negative candidates (P5-WO-B1-NEGATIVES)

Rule version 1 proposed no candidate that could be labelled NON_MATCH for the work task (every remaining
work pair was DOI-equal) and none for the held-out researcher-identity partition, so precision there was 1.0
by construction. `R5`, `W3`, `W4` and `W5` propose plausible non-matches for BOTH tasks. They only ADD
candidates: every rule-1 pair is still generated with the same `pairId`, features, categories and evidence
(`ReviewPairsNegativesSpec` pins this field for field against the frozen rule-1 queue under
`review-queue-rule1/`, so the human's
labels still join by `pairId`). A new rule that lands on an existing pair merges into `generationRules`, as
`R2` and `R3` already do.

Thresholds and their justification (measured on the committed samples, 2026-11-10; `PairBuilder`):

- `HardNegativeTitleMin = 0.2`. Of the 3916 representative work pairs, 2748 have title Jaccard 0 and 1149
  fall in `(0, 0.2)` sharing only one or two generic tokens; those are trivially distinct and would flood
  the queue. The band `[0.2, 0.5)` holds 11 representative pairs, 9 of them non-synthetic (the main queue),
  whose overlap is substantive (for example two different DAC proceedings volumes).
- `HardNegativeMaxYearDelta = 5`. A same-surname pair from the same venue, or from within five years, is a
  plausible confusion. Of the 74 cross-work same-surname pairs with incompatible given names, 59 are
  corroborated (56 by venue); the uncorroborated 15 are not proposed.
- `SharedAuthorMin = 2`. One shared coauthor is common and weak evidence; two or more shared folded author
  names is the shape that makes a work-resolution false positive tempting.

Measured yield on the committed samples (rule 2 adds 83 pairs; the queue goes from 568 to 651 pairs,
516 researcher-identity and 135 work): `R5` 59 (researcher), `W3` 9, `W4` 14, `W5` 1 (work; 24 distinct new
work pairs, no overlap between the three work rules). Every new pair is emitted `state: UNREVIEWED` with an
empty `label`; no agent labels anything and the categories stay machine-only (they never reach a human
sheet). With the opt-in Crossref expansion the same rules add 112 pairs instead of 98 (86 researcher: 84
`R2` + 2 `R5`; 26 work: 14 `W2` + 9 `W3` + 4 `W4` + 1 `W5`).

Before the adoption, regenerating the queue with rule 2 was REFUSED in place: `queue` with no `--out-dir`
(and even with `--force-regenerate`) exits 1 and writes nothing when the labelled directory holds a queue the
builder no longer reproduces, because `batch-labels-reviewed.csv` holds 200 labels and labelling has begun
(still pinned by `Wo29ReviewSpec`, round 20 NEW-5, on a temporary copy that holds the rule-1 bytes). In that
copy the binding guard would also refuse (`batch-manifest.json` binds the rule-1 hash), and its message also
contains "label", so since P5-WO-POST-ACCEPT-B (B1) the test asserts the label guard's own message
("labelling has begun") and the absence of the binding message, and two further `Wo29ReviewSpec` tests isolate
each guard: label files without a binding file, and a binding file without label files. The
human adopted the rule-2 queue on 2026-11-10 (see "Adopted rule-2 queue" above); since then the committed
queue is the builder output, and the default run over `review-queue/` is a byte-identical rerun that writes
nothing and exits 0 (also pinned by `Wo29ReviewSpec`). The 200 existing labels still join by `pairId`,
because every rule-1 pair is reproduced unchanged.

Sample limit: `datasets/samples/expansion/crossref-works-expansion.jsonl` (30 records) is read only under the
opt-in flag and is not part of the Phase 4 input set, so the default queue draws its negatives from the 156
non-synthetic sample works only. Folding that file into the default input set is a `hadoop-engineer` change
and a human decision; it is not done here.

Categories (the vocabulary the coverage figures use): `POSITIVE_CANDIDATE`, `HARD_NEGATIVE`, `AMBIGUITY`,
`COMMON_NAME`, `CJK`, `CONFLICTING_IDS`, `CROSS_SOURCE_DUPLICATE`. The human-facing sheets carry plain facts
only. For researcher pairs the "Names" line is data only: `Names: 'raw A' vs 'raw B'. Name words after case and
accent folding: [hugo de man] vs [h de man]`, with no equality verdict and nothing printed across scripts. Raw
ORCID, OpenAlex author id and DOI values, equal / not equal wording for work keys, titles (after case, accent and
punctuation folding) and years, and position numbers remain, as plain tool computations. Matching code never
reads categories (source-scan tests).

### Labeling instructions (for the human reviewer)

For each pair, decide whether the records describe the same person or the same work. Consider the source evidence together; identifiers, names, titles and author positions may contain errors. Label MATCH when the evidence supports the same entity, NON_MATCH when it supports different entities, and UNSURE when evidence is insufficient or contradictory. Record supporting evidence or checked sources in notes. Do not use resolver predictions as labels.

The reviewer-name guard refuses the listed tokens and placeholder values only (see "Reviewer name rules"). It is
NOT an authenticity check: a neutral reviewer name passes the form check, so a synthetic or fixture reviewer with a
neutral name is not caught by the guard. The validator's own note says it does not authenticate a reviewer
(`review/Labels.scala` lines 13-15), and the authenticity sentences in "Reviewer name rules" (about lines 199-201)
say the same. Reviewer authenticity is a manual gate decision.

#### Work-version convention

Label MATCH when source evidence establishes that both records describe the same intellectual work, including a preprint, accepted manuscript or published version. Do not assume conference and journal papers are the same work merely because they are related. Label NON_MATCH for separate works, including corrections, comments, replies, separate numbered parts, and a thesis versus an article derived from it. Label UNSURE when the relationship cannot be established or an extension may represent a separate work. Different DOIs alone do not determine the human label. Record the supporting evidence and version relationship in notes.

### Stratified labeling batch `labeling-batch/1` (F6, engineering part)

A pure function of the QUEUE (pair IDs, tasks, categories, group keys), the seed
`scholarchain-er-batch-seed/v1` and the size (default 200). It takes no label file and no resolver output, so
it cannot depend on a label or on a model decision, and it is frozen before any label exists by construction.
Strata (first match wins) over non-trivial pairs: `CONFLICTING_IDS`, `CJK`, `HARD_NEGATIVE`, `COMMON_NAME`,
`AMBIGUITY`, `OTHER_NON_TRIVIAL`; a pair whose categories are all trivial (`CROSS_SOURCE_DUPLICATE`,
`POSITIVE_CANDIDATE`, `EXACT_ID_AGREEMENT`) is a `TRIVIAL_CONTROL` and only a small documented control sample
(10 per task) is drawn. Selection: up to 5 pairs per non-empty task/stratum, preferring components not yet
covered; then round-robin over independent components; then the controls; if the non-trivial pool is too small,
trivial pairs fill up to the size and the shortfall is reported. Nothing is random: every ordering is by
SHA-256 of the seed and an ID. On the working-tree queue (untracked in git at the time of the check) the batch holds 200 pairs (researcher 173, work 27) over
the queue's 34 independent components, so the effective independent sample size is 34, not 200; the manifest
names five shortfalls (no CJK pair in either task; no work HARD_NEGATIVE, COMMON_NAME or OTHER_NON_TRIVIAL pair).
The batch only selects what to label. A frozen batch file is never overwritten by a different batch (exit 1). The batch is not a
split and not a label; the human decides expansion. Files: `batch-manifest.json`, `batch-labeling-sheet.csv`,
`batch-labels-template.csv`.

### Split /7: `entity-work-grouped-split/7`, stratified, DRY RUN first (P13B-A1)

Phase 13b decisions 3-7 and the professor's conditions 3 and 4
(`docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md`). Implementation
`review/StratifiedSplit.scala` (design summary also in the `SplitDesign` scaladoc, "Version 7"); commands
`review/SplitV7Cli.scala`. `/6` stays readable and verifiable unchanged (`freeze-split`, `check-split`,
`SplitDesign.verify`); the Phase 5 split is history.

- **Seed** `scholarchain-er-split-seed/v2`. **Strata** task x label x source: source `rule-2` when the pairId is in the
  rule-2 label file (`--rule2-labels`, its sha256 is in the manifest; every rule-2 pairId must be in `--labels` with the
  same label, else exit 1), otherwise `200-batch`. A MATCH of either source joins its task's MATCH stratum (source
  `all-sources`; the single rule-2 work MATCH joins the work MATCH stratum). NON_MATCH and UNSURE keep the source apart.
- **Targets** per stratum: round half up of 40 %, `(80n + 100) / 200` in integers (no tie can occur at 40 %).
  Acceptance: achieved = target or differs by at most 1; the manifest gives target, achieved and difference per stratum.
- **Components** over the whole queue (as in /5-/6). Every component stays whole except the DIVIDED one: the component
  with the most labelled pairs (ties: smallest key). Units: a whole component, or one labelled pair of the divided one.
- **"Minimising" is a stated heuristic, not an exact optimum.** Cost, lexicographic: (1) per-stratum deviation,
  (2) number of group keys (entity or work) carried by at least one CALIBRATION and one HELD_OUT labelled pair,
  (3) number of HELD_OUT pairs carrying such a key. For each of 8 restarts r: a greedy start (units in
  `SHA-256(seed NUL "order" NUL r NUL unitId)` order, ties by unitId; a unit goes HELD_OUT while every stratum it holds
  stays at or below its target), then 200,000 steps of simulated annealing (`java.util.Random` seeded by the first 8
  bytes of `SHA-256(seed NUL "anneal" NUL r)`, `StrictMath`) whose moves keep every per-stratum HELD_OUT count fixed:
  a same-stratum swap inside the divided component, or (probability 0.1) a whole-component flip compensated by
  divided-component pairs of the same strata. Annealing scalar `S x W + L` (W = labelled pairs + 1), temperature
  2 W -> 0.05 W geometric. The best state per restart is kept; the best restart wins by (deviation, S, L, r). Same inputs
  and seed give byte-identical output.
- **Leakage under /7.** `StratifiedSplit.leakage` refuses: a pair assigned twice, a component key that is not the
  queue's, a NON-divided component in both splits, a key shared outside the divided component, a duplicate or
  swapped-orientation pair in both splits (also inside the divided component). The manifest lists EVERY shared group key
  (`sharedGroupKeys`: key, kind entity/work, CALIBRATION and HELD_OUT labelled pairs carrying it); `verify` requires the
  listed set to equal the set recomputed from the recorded assignments, regenerates every field from the inputs, and
  runs the leakage check.
- **Leak-free subset**: HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair; size per stratum and per
  task, the pairId list, and a `leakFree` flag on every assignment.
- **Status.** `DRY_RUN` (from `dry-run-split-v7`) or `FROZEN` (only from `freeze-split-v7`; see "Approval record"
  below). The frozen manifest records `freeze.approvalRecordPath` (always the canonical path),
  `freeze.approvalRecordSha256`, `freeze.dryRunManifestSha256` (sha256 of the dry-run FILE bytes),
  `freeze.approvedManifestSha256` (the dry-run `manifestSha256` the record approves),
  `freeze.repositoryRootAnchor` (`production` or `TEST-ONLY temporary root`; P13B-A3a) and (P13B-A3c, human decision
  H2) `freeze.codeLocationRelativeToRoot`, the module's compiled-code location relative to the anchored root (under
  `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain ..."`, measured 2026-11-17 in
  P13B-A3e: `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar`; the
  forked test classpath gives `modules/entity-resolution/target/scala-3.3.9/classes`; for a TEST-ONLY root the fixed text
  `none (TEST-ONLY temporary root: the code does not lie under it)`). No absolute path is recorded: the P13B-A3a field
  `freeze.repositoryRoot` (the absolute real path) is removed, and a manifest that still carries it does not verify.
  Every held-out metric command refuses a
  DRY_RUN with a message naming the missing record: `evaluate-held-out`, `calibration-inputs`, `apply-corrections`,
  and the retired `evaluate` and `candidate-recall` (`EvaluationTool.retiredCommandRefusal`; they refuse EVERY manifest
  and name `evaluate-held-out`).

#### Approval record (P13B-A1 repair, review finding 1; P13B-A3a, review round 2 findings 2 and 3)

`freeze-split-v7`, `check-split-v7` of a FROZEN manifest, `evaluate-held-out`, `calibration-inputs` and
`apply-corrections` accept ONLY the canonical record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`
(`StratifiedSplit.ApprovalRecord.load`). `--approval-record` is resolved against the ANCHORED repository root (an
absolute path, or a path relative to that root), normalized, and its root-relative form must equal that path exactly
(case included). It is refused when any component below the root is a symbolic link, when it is not a regular file, or
when it has more than one hard link. A file with the right NAME anywhere else (for example under
`modules/entity-resolution/target/`, inside this agent's territory) is refused. The guard protects
`docs/agent-runs/**/human-gate*.md` against agent writes (`EVIDENCE_RE`), so the path check is what makes the record
human-written; the guard's limits (Bash writes, non-normalized paths, the human override) are in `docs/agents.md`,
Known gaps.

- **Anchored root (P13B-A3a, round 2 finding 2).** The production root (`StratifiedSplit.ApprovalRoot.production`) is
  derived from the CODE SOURCE LOCATION of this module (its compiled classes or jar), never from the working directory
  or a flag: the first ancestor holding `build.sbt` must also hold `.git` (a directory or a worktree file),
  `CLAUDE.md` and `docs/agents.md`, else it is refused (a directory holding only `build.sbt` and a same-named record is
  not a root), and the working directory must lie inside it. The only other root is a TEST-ONLY one
  (`ApprovalRoot.forTests`, reached only through `SplitV7Cli.runForTests`, which no command line reaches): a directory
  under `java.io.tmpdir`, never the repository or a directory inside it. The anchor kind and the code location relative
  to the root are recorded in `freeze` and in the held-out report `inputs` (`repositoryRootAnchor`,
  `codeLocationRelativeToRoot`; P13B-A3c, human decision H2: no absolute path). Verify requires the recorded anchor
  kind to equal the kind of the root the record was loaded from (a manifest frozen against a TEST-ONLY root never
  verifies in production); the recorded code location must be relative (no leading `/`, no `..`) and, for a
  production freeze, lie under `modules/entity-resolution/`; it is for audit and is not compared with the verifying
  checkout's, so another checkout or build layout of the same commit still verifies.
- **Shadow root (P13B-A3c, round 4 finding 2).** Production REFUSES an anchored root whose code location relative to
  it is not under `modules/entity-resolution/` (`ApprovalRoot.productionAnchorOf`; option "refuse", not "outermost
  marked ancestor"). Marker files (`build.sbt`, `.git`, `CLAUDE.md`, `docs/agents.md`) written into, for example,
  `modules/entity-resolution/target/` make that directory the FIRST ancestor holding `build.sbt`; the code location
  relative to it then does not start with `modules/entity-resolution/` (for example `scala-3.3.9/<module jar>` under
  `runMain`, or `scala-3.3.9/classes` on the test classpath), and the root is refused, so no record is resolved against
  it. sbt's background-job copy (plain `sbt runMain`: the module jar under `target/bg-jobs/sbt_<id>/...` at the build
  root) is refused the same way, with a message naming the fix: run the /7 commands as
  `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain ..."` (`ApprovalRoot.BgCopyOff`).
- **What the prefix rule does NOT close (P13B-A3e, review round 5b finding 2; by code reading, not run).** The prefix
  rule refuses the simple shadow root above and the bg-jobs copy. It does NOT refuse a constructed shadow root with a
  relocated target: marker files and a fake record written under a directory D (for example
  `modules/entity-resolution/target/shadow/`, through Bash), with the module code placed at
  `D/modules/entity-resolution/target/scala-3.3.9/...` (an sbt `target` setting, or a copied jar run with `java -cp`)
  and the JVM started inside D. D is then the first ancestor holding `build.sbt`, the relative code location is the
  same as from the real root, and a freeze or `evaluate-held-out` would run against the fake record. Because no
  absolute path is recorded (H2), no recorded field tells such a freeze from a real one. The residual rests on
  `freeze.approvalRecordSha256` (a fake record has another sha256 unless it is byte-identical to the human's record,
  and then the freeze is equivalent to a real one) and on `check-split-v7 --approval-record` run from the real root,
  which refuses a manifest whose recorded record sha256 is not the real record's. The human decides whether to accept
  this residual.
- **One root per command (P13B-A3c, round 4 finding 3).** The same anchored root is used for every root-relative path
  of a /7 command: the recorded input and output paths, the review-queue output check (only the components below the
  anchored root are compared) and the relative paths of a provenance chain. The working directory is not used (in
  production it must lie inside the root). A command that needs the root and cannot anchor it is refused (exit 1);
  `check-split-v7` without `--approval-record` needs no root.
- **No absolute path on success (P13B-A3c, human decision H2).** The success lines of `dry-run-split-v7`,
  `freeze-split-v7`, `check-split-v7`, `calibration-inputs`, `apply-corrections` and `evaluate-held-out` print paths
  in their recorded (root-relative) form; `freeze-split-v7` line 4 reads
  `code location <codeLocationRelativeToRoot> relative to the repository root (anchor: <kind>)`, and `check-split-v7`
  of a DRY_RUN given `--approval-record` prints the same line (the same function) as its last line, before any
  freeze (P13B-A3e, review round 5b finding 1). A path the user gives
  outside the root is echoed as given. Refusal messages about the root or the record no longer print the root path.
- **Fixed approval line (P13B-A3a, round 2 finding 3).** The record approves a dry run only through a line that is
  exactly `APPROVED dry-run manifestSha256: <64 lower-case hex>` (trailing whitespace, including a CR, allowed; no
  leading whitespace, one space after the colon). The hash elsewhere in the text (prose, a quotation, an indented or
  quoted line) is not an approval; a line that starts with `APPROVED dry-run manifestSha256:` but is not in that exact
  form, or names another hash, refuses the record (`StratifiedSplit.approvalProblem`). The human's record has this line
  at its line 5 for `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`.
- **Freeze** requires that line for the dry run it approves, and the dry-run file bytes to equal the rendered
  regenerated dry run (review finding 5: a reformatted file with equal fields would freeze and then never verify). It
  then verifies the frozen manifest it is about to write.
- **Verify (FROZEN)** requires the record (none given: refused), re-checks the canonical path of the given record and of
  `freeze.approvalRecordPath`, the record's CURRENT sha256 against `freeze.approvalRecordSha256` (a record edited after
  the freeze is refused), the approval line inside it, `freeze.dryRunManifestSha256` against the regenerated dry-run
  file, `freeze.approvedManifestSha256` against the regenerated `manifestSha256`, `freeze.repositoryRootAnchor`
  against the root, and the form of `freeze.codeLocationRelativeToRoot` (above). A forged FROZEN manifest (status edited, a `freeze` object added, rehashed) therefore needs the
  canonical, human-written record to approve the dry run.
- A FROZEN manifest becomes a `StratifiedSplit.VerifiedSplit` only through `verifiedFrozen` (full `verify`). The
  calibration firewall, `apply-corrections` and `evaluate-held-out` take that type (review finding 3), so a manifest that
  merely hashes to itself (for example HELD_OUT rows flipped to CALIBRATION and rehashed) is refused by all of them.
- **Paths** in the manifest are relative to the anchored root when the file is inside it (P13B-A3c: the anchored
  root, not the working directory; in production the two are the same directory, so the dry run of record is
  byte-identical); the output path is not recorded, so the same command into another directory gives the same bytes.
- **Trade-off** (also in every dry-run report): the giant component holds most labelled pairs and every identity hard
  negative, so no whole-component split can be stratified; dividing it lets the listed entities and works appear on both
  sides; held-out metrics are reported on all HELD_OUT pairs and on the leak-free subset.

#### Firewall (decision 5)

The frozen /7 manifest is the only input that names HELD_OUT pairs. Inventory of module paths that read a split
(corrected in the P13B-A1 repair, review finding 2):

- **`/6` and earlier are HISTORY, superseded by `/7`, and their CALIBRATION partition is NOT a firewall under `/7`.**
  Measured 2026-11-17 on split assignments only (no label, prediction or metric read; `jq` over
  `docs/agent-runs/phase-05/verification/rule2-evaluation/split-manifest-283.json`, sha256 `b532ff17…cf58d`, and the dry
  run of record `docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json`, sha256 `2b2549bc…b7a4fa`):
  92 of the 114 `/7` HELD_OUT pairs are `/6` CALIBRATION pairs and the other 22 are `/6` HELD_OUT pairs (/6: 260
  CALIBRATION, 23 HELD_OUT). Therefore (P13B-A3a, human decision D-C (b)) `evaluate` and `candidate-recall` are
  RETIRED: they refuse every split manifest outright, `/5`, `/6` and `/7` alike (exit 1, nothing written, the message
  names `evaluate-held-out` and says that `/5`-`/6` results stay in the committed Phase 5 reports). No command in this
  module evaluates a `/6` (or earlier) split any more; `freeze-split` and `check-split` still verify it. The
  CALIBRATION sections and sensitivity tables of the Phase 5 evaluation reports already cover most `/7` HELD_OUT pairs
  and must not inform any threshold or prompt decision; the Phase 5 HELD_OUT per-pair listings cover 22 `/7` HELD_OUT
  pairs and are held-out results, not tuning inputs either.
- The report code of the retired commands is a LIBRARY (`er-evaluation/7`, `er-candidate-recall/7`):
  `EvaluationTool.prepare` and `prepareLabelsOnly` take only a `StratifiedSplit.VerifiedSplit`, so no `/6` manifest can
  reach them; `EvaluationTool.evaluate` and `CandidateRecallTool.report` report the HELD_OUT partition only: no
  CALIBRATION metric section, no threshold-sensitivity table (`calibrationThresholdSensitivity` is a `withheld` marker),
  no prediction line, score or error listing of a CALIBRATION pair (`calibrationWithheld`). One exception, by design and
  without any score or outcome: with a supplied batch manifest, `batchBinding.outsideBatchPairIds` lists the labelled
  pair IDs outside the batch (capped at 100) from EITHER partition; a `/7` manifest records no batch, so such a report is
  always INVALID. `BatchBinding.problems` also marks INVALID a supplied batch whose sha256 is not the
  `batchManifestSha256` the split records (P13B-A3c, test-engineer A3b RISK 4; reachable only from Scala code that
  builds `Inputs` by hand, the same exact comparison as `suppliedBatchManifestMatches`). No command calls the library
  today.
- `EvaluationTool.CalibrationLabels.from`, `sensitivityScored` and `sensitivity` remain library functions; NO command
  uses them. `sensitivityScored` is THE input rule of any threshold-sensitivity table (restated in P13B-A3a, round 2
  finding 5): only CALIBRATION pairs whose ORIGINATING path is PROBABILISTIC, not CONFLICT, with a score, and NOT a
  guarded in-band cross-script decision (`GUARD_<class>` reason code) are re-thresholded. `requirePartition` words the
  HELD_OUT refusal without naming any flag value (round 3 finding 3).
- `PolicyLoader` (`policy/Policy.scala`): a CALIBRATED policy must record `calibration.partition = CALIBRATION`;
  `PolicyBinding` refuses a CALIBRATED policy bound to another split (it cannot detect thresholds read off a `/6` table
  and then recorded against `/7`; the withheld tables close that path in this module).
- No calibration, threshold-selection, prompt or recheck COMMAND exists (every policy is UNCALIBRATED). Any future one
  must take its pairs from `CalibrationInputs.require` / `requirePairs` (`review/CalibrationInputs.scala`), which take a
  `StratifiedSplit.VerifiedSplit` (a FROZEN /7 manifest that passed the FULL verification, see "Approval record"), and
  refuse the whole input when one pair is HELD_OUT (or unknown), original or corrected file alike.
  `calibration-inputs` is its command (exit 1, message, nothing written on refusal); it needs `--split-labels` (the
  label file the split was made from, read only to verify the split; nothing from it is written), `--rule2-labels`,
  `--queue` and `--approval-record`, besides the CALIBRATION-only `--labels`.

#### Production adjudication firewall (P13B-ER1, condition 3)

The services `entity-resolution` batch family adjudicates production pairs with a real model, inside a container
that has no repository, label file or approval record. `CalibrationInputs` cannot serve it (it needs a
`VerifiedSplit` and refuses every pair the split does not know), so a separate, label-free firewall exists
(`review/AdjudicationFirewall.scala`):

- **Artifact** `adjudication-firewall-v1` (code `adjudication-firewall/1`), class-path resource
  `firewall/adjudication-firewall-split-v7.json` (file
  `modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json`), written by
  `firewall-artifact-v7` (command 11) on 2026-11-18. sha256 `5d9c8052983b1b6d9bd477fbd36f66707eeda0cbd7b9f87d2d4ca7218a032caf`
  (pinned in `AdjudicationFirewall.PinnedArtifactSha256`), contentSha256
  `7f550db6d700d3fb55e004cfb71ffcb2b6aea2b55a3b0efc2dafe08725e9b85b`; 283 pairs, 169 CALIBRATION, 114 HELD_OUT.
  Derived from the frozen manifest (file sha256 `5425fc49…52bb`, pinned in `FirewallArtifact.FrozenManifestFileSha256`;
  manifestSha256 `bcba7157…9c90`) and the queue it records (sha256 `33532e28…bc2e`). Each row is `pairId`,
  `endpointKey`, `partition`; no label, stratum, source, component, group key, feature or side text. The command
  also checks the approval record's sha256 (`439596a8…aad5`) and its approval line. It is NOT a full split
  verification (that needs the label files): the manifest file sha256 pin is what binds it to the frozen split.
  `AdjudicationFirewallSpec` recomputes the artifact from the frozen manifest and the queue and compares bytes
  and both pins.
- **Matching rule.** A production pair is a gold pair when (1) its pair ID is the gold pair ID (`review-pair/v1`
  over task and side references), or (2) its endpoint key `ek-v1:` + hash32(`adjudication-firewall-endpoint/v1`,
  task, smaller endpoint ID, larger endpoint ID) equals the gold pair's. The endpoint IDs are the resolver's view IDs
  (`am-v1:` mention IDs, source-record work IDs), computed from each gold pair's queue line by `Intake.readQueue`,
  so rule 2 catches a gold pair under any other pair ID, in either orientation, or with a reference spelling that
  the ID rules normalise (padding, URL prefixes). A pair that shares only one endpoint, or only a group key, with a
  HELD_OUT pair is a different pair and is admitted.
- **API** (`org.scholarchain.entityresolution.review`; the firewall reads the split, so it is on the review
  side of the `IndependenceSpec` leakage rule, and the matching side sees only `adjudicate.AdjudicationGate`):
  `AdjudicationFirewall.load(): Either[String,
  AdjudicationFirewall]` (bundled resource, pinned sha256, schema, content hash, FROZEN `/7`, frozen manifest
  sha256); `firewall.admit(pairIds): Either[String, Vector[String]]` (rule 1); `firewall.admitPairs(queries:
  Seq[FirewallQuery]): Either[String, Vector[FirewallQuery]]` (rules 1 and 2); `firewall.refuses(task, leftId,
  rightId)` (rule 2, the `AdjudicationGate`). A HELD_OUT pair is refused; CALIBRATION pairs and pairs outside the
  gold set are admitted; a refusal names counts only, never a pair ID or text. The class returns no
  `VerifiedSplit`, no label and no HELD_OUT list, so it cannot feed `evaluate-held-out` or any calibration path.
- **Adjudication gate.** `BoundedAdjudicator.firewalled(cfg, provider, cache, firewall)`: a pair the gate refuses
  (or a gate that throws) is `Skipped("HELD_OUT_FIREWALL")` before any prompt, cache read or provider call; the
  pair stays UNRESOLVED, the skip is an `adjudications.jsonl` record and a manifest `llm.counts` entry, and the
  firewall descriptor is part of the adjudicator's `describe` (so of the configuration digest, the run ID and the
  manifest `llm.provider`). Without a gate nothing changes.
- **Test constructor.** `AdjudicationFirewall.synthetic(entries)` / `syntheticFromText(text)`: TEST-ONLY (refused
  unless MUnit is on the class path), marked `synthetic` with a TEST-ONLY descriptor, and refused for the frozen
  manifest text, the bundled artifact text, a re-hashed copy that names the frozen manifest, and any entry whose pair
  ID or endpoint key is a real gold pair.
- **Large texts** (`run/LargeText.scala`, `er-large-text/1`; P15-WO-43, `er-resolve-entry/2`). On JDK 17,
  `String.getBytes(UTF_8)` of a String with any char above U+00FF allocates `new byte[length * 3]`, which wraps
  negative past 715,827,882 chars (`NegativeArraySizeException`). Experiment B2 hit it in `ResolveEntry.prepare`
  hashing `match-candidates.jsonl` (about 813 M chars). The input hashes (`ResolveEntry.prepare`), the output hashes
  (`Resolver` manifest `outputs[].sha256`) and the output bytes (`ResolveEntry.files`, `Outputs.write`) are now
  encoded at most 1,048,576 chars per call, never splitting a surrogate pair, so every value is identical to the
  whole-text call. An output text over 2,147,483,639 UTF-8 bytes is refused by name (`LargeText.TooLarge`). A run
  that throws is refused with the root cause's class, message and frames (at most 300 chars), not only the class
  name. Tests: `LargeTextSpec`, `LargeInputOverflowSpec` (its size test needs a 3 GiB test heap and is skipped,
  with a message, below that).
- **In-memory resolver entry** (`run/ResolveEntry.scala`, `er-resolve-entry/2`): `ResolveEntry.runInMemory(src:
  ResolveSource, decidedAt, adjudicator, llmPolicyOverride): Either[String, InMemoryRun]` over a
  `ResolveSource.Queue(text, name)` or `ResolveSource.Phase4(works, matchCandidates, pairCandidates,
  includeCoauthorPairs, name)`; `InMemoryRun.files` are the exact bytes `Outputs.write` writes under
  `<out>/<runId>/`. It refuses an adjudicator that is not firewalled, applies the CLI's LLM-policy rule, and reads
  or writes no file. `ResolveCli` now prepares its input through the same `ResolveEntry.prepare` and `input`, so its
  outputs are unchanged and equal the in-memory bytes (tested for a queue and a Phase 4 input).
- **The `ResolveCli` adjudicator path accepts test doubles only** (P13B-ER1-REPAIR-01, review round 9 finding
  R9-03). `--adjudicator` takes only `Doubles.Names` (`none`, `double:abstain`, `double:threshold`); every other
  name, including every real provider name in any spelling, is a usage error (exit 2, nothing read or written; the
  message ends with `ResolveCli.AdjudicatorScope`). That path is NOT firewalled: it wraps the double in a plain
  `BoundedAdjudicator` with no held-out gate, and its default input is the gold review queue, so it is safe only
  because no real provider can be named there. A real model provider must come through
  `BoundedAdjudicator.firewalled` with the production `AdjudicationFirewall` (the services `entity-resolution`
  batch job; `ResolveEntry.runInMemory` refuses anything else), never through `ResolveCli`. Pinned by
  `ResolveCliDoublesOnlySpec`.
- **Endpoint-key agreement of the two intakes** (P13B-ER1-REPAIR-01, finding R9-02). `EndpointKeyAgreementSpec`
  writes the same SYNTHETIC pairs as review-queue lines (`Intake.readQueue`, what the derivation reads) and as a
  Phase 4 export (`Phase4Intake`, what the batch job reads): DBLP vs OpenAlex and DBLP vs Crossref
  (RESEARCHER_IDENTITY; the OpenAlex and Crossref records carry DOI work IDs, as the real export does) and DBLP vs
  Crossref (WORK). The endpoint keys are equal on both paths, also for the swapped orientation and a URL-prefixed
  OpenAlex record ID, and a synthetic firewall built from the queue-path key refuses the Phase 4 pair (whose pair ID
  is the candidate ID, so only rule 2 can catch it). The same spec runs the real firewall over the committed
  `phase4-sample` export and prints counts only (no pair ID, key or text; no label file read, no adjudicator).

#### Label corrections (decision 6, condition 4)

Log `label-corrections.csv`, header exactly `pairId,oldLabel,newLabel,justification,evidence,date,reviewer,split`,
human-written under `docs/agent-runs/<phase>/`. `apply-corrections` checks every row (pairId in the label file and once
in the log; oldLabel = current label; newLabel a label and different; justification non-empty; date `YYYY-MM-DD`, not in
the future; reviewer passes the validator's reviewer rule; split = the pair's split in the FROZEN manifest) and writes a
NEW `<out>.csv` plus `<out>.provenance.json` (input labels, log and split manifest sha256, `originalLabelsSha256`, output
sha256, rows applied, per-split counts, every change). It never writes over an input or any existing file. HELD_OUT
rule (TEXT RULE ONLY; it cannot prove independence, the human reviewer is the authority): evidence non-empty, and
justification + evidence lower-cased must not contain `predict`, `model`, `resolver`, `score`, `llm`, `adjudicat`,
`classifier`, `threshold`, `assistant`, `suggest`, `agent`, nor (review finding 7) a model or product name: the
families of `LabelFile.ModelFamilies` minus its generic tool and test words (which as substrings would refuse ordinary
text: `bot` in `both`, `script` in `manuscript`), that is `anthropic`, `chatgpt`, `claude`, `copilot`, `deepseek`,
`gemini`, `gpt`, `grok`, `haiku`, `llama`, `mistral`, `openai`, `opus`, `qwen`, `sonnet`, plus `bedrock`, `titan`,
`voyage`, and the words `embedding`, `similarity`, `confidence` (`LabelCorrections.PredictionWords`). A person's name
that contains one of these (for example a cited author named Claude) is refused too; rephrase the row. A correction
never moves a pair between splits (assignments are keyed by pairId). `apply-corrections` needs `--queue`,
`--rule2-labels` and `--approval-record` and verifies the frozen split in FULL before it trusts a pair's split (review
finding 3); `--split-labels` (default `--labels`) names the label file the split was made from.

Binding (review finding 4: REPLAYED, not trusted). `--labels` must be the split's labels (`labelsSha256`), or the
REPLAYED output of `--previous-provenance`. `evaluate-held-out --corrected-labels F --corrections-provenance P` replays
the chain: for `P` and every `previousProvenance` it names (path and sha256), back to the original label file of the
frozen manifest, it reads the correction log (`corrections.path`, which must still have `corrections.sha256`), checks
`splitManifest.sha256` (the frozen manifest file), `originalLabelsSha256` and `inputLabels.sha256` (the replayed input),
validates the log again with `LabelCorrections.validate` against the VERIFIED frozen split (independence rule, split,
oldLabel), applies it again and requires the recorded `output.sha256`; the final replayed text must equal `F` byte for
byte. A hand-edited labels file with a hand-written provenance carrying matching hashes is refused. Relative paths in a
provenance file are relative to the anchored repository root (new files record root-relative paths when inside it;
P13B-A3c: replay resolves them against the same anchored root, never the working directory). The chain is capped at 64 links. The report records `correctionsReplayed = true` and shows before and after.

#### Held-out report (decision 7, condition 3)

`review/HeldOutReport.scala`, written by `evaluate-held-out` as `held-out-evaluation-report.json` and `.md`: per task and
partition the confusion (TP, FP, TN, FN, UNRESOLVED and CONFLICT per gold label, no-decision counts), precision, recall,
end-to-end recall (numerators, denominators, Wilson 95 % intervals) and F1 (no interval: not a proportion); the same
for the leak-free HELD_OUT subset; a before-and-after section when corrections are supplied; a fixed limitations
paragraph filled with the n of every cell; and a line labelling Phase 5 results as from the old /6 split (23 HELD_OUT
pairs). The limitations paragraph (review finding 6) derives its reviewer statement from the label rows (the number of
distinct reviewer values and the count per adjudication status; no name is printed), says that pairs are clustered
(they share entities, works and whole-queue components), so the Wilson intervals, which assume independent trials, are
optimistic, and gives the "one pair moves up to X points" figure for the smallest positive precision or recall
denominator over the HELD_OUT AND the leak-free HELD_OUT cells, naming that cell. Wilson, z = 1.959963984540054: centre = (p + z^2/2n)/(1 + z^2/n), half = z/(1 + z^2/n) sqrt(p(1-p)/n + z^2/4n^2),
clamped to [0, 1], null for n = 0. Reused: `eval.Confusion`, `eval.StratumMetrics`, `EvaluationTool.loadRun`,
`PolicyBinding`, the exclusion of UNSURE and DISPUTED labels. New: Wilson, leak-free cells, before/after,
limitations, history line, Markdown. Tested only on TEST-ONLY rows and TEST-ONLY synthetic labels. The report
`inputs` record the approval record path and sha256, `repositoryRootAnchor` (P13B-A3a) and
`codeLocationRelativeToRoot` (P13B-A3c, human decision H2; the absolute `repositoryRoot` is removed).

Ambiguous joins (`er-held-out-report/2`, `held-out-report-v2`; P13B-A3c, review round 4 finding 4). A labelled pair
is scored only from EXACTLY ONE run decision of its task (joined by `provenance.sourceRecordId`). A pair with more than
one decision (`multipleDecisions`) or with one decision of another task (`wrongTaskDecision`) is an ambiguous join: it
is never scored, it is counted in its cell under `ambiguousJoin` (`MATCH`, `NON_MATCH`, and per kind) and NOT under
`noDecision`, and `recallEndToEnd` counts an ambiguous MATCH as a miss (denominator: MATCH with a decision + MATCH with
no decision + MATCH with an ambiguous join). The report section `ambiguousJoins` gives the counts per partition and
task and lists the HELD_OUT pairs (pairId, task, kind; CALIBRATION pairs are counted, never listed); the Markdown has an
"Ambiguous join" column and an "Ambiguous joins" section; `evaluate-held-out` prints
`HELD_OUT ambiguous joins: N (multipleDecisions M, wrongTaskDecision W); never scored, listed in the report`. It does
not invalidate the report. `/1` (P13B-A1) folded such pairs silently into `noDecision`; it was never produced on real
data.
`evaluate-held-out` validates the labels before it loads the record (so the production reviewer check refuses
TEST-ONLY labels first). It has no diagnostic mode and no batch-manifest or threshold-sensitivity option; the rules
of the retired `evaluate` that it does not carry (by-path breakdown, guard breakout, candidate-generation coverage,
error listings, predictions file, label counts, INVALID marking) are proved on the library (`EvaluationTool.evaluate`).

#### Evaluation-only LLM path of the single held-out run (P16-WO-01b, Phase 16 D2b)

`review/HeldOutLlmEvaluation.scala`, command `evaluate-held-out-llm`, reached ONLY through
`HeldOutLlmEvaluation.run(args, EvaluationProvider(adjudicator, modelId, promptVersion, callTimeoutMillis))`, which a
services main supplies with its model-backed adjudicator (entity-resolution builds no provider and reads no key).
`ReviewCli evaluate-held-out-llm` is refused (exit 1); the command is not in `SplitV7Cli.Commands`. Flags: those of
`evaluate-held-out` without `--run-dir`, plus `--evaluation-approval-record`. Order of checks, all before any provider
call: the provider names equal the frozen config; the shared `evaluate-held-out` checks (FROZEN status, inputs, split
approval record, FULL split verification, replayed corrections); the split manifest file sha256, queue sha256, HELD_OUT
count (114) and task policies (hash and thresholds) equal the config; `maxCalls <= HELD_OUT count`; the evaluation gate
holds every HELD_OUT pair and (production) agrees with the bundled firewall; the human record at the canonical path
`docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md` holds exactly the line
`APPROVED held-out LLM evaluation config sha256: <config sha256>` and is tracked by git and equal to HEAD (`git ls-files
--error-unmatch`, `git diff --quiet HEAD`); the output directory holds no report or `run/`. Then the once-only claim
`docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json` is created (create-new; an existing claim
refuses the run: a second run needs a new human decision), the queue is resolved with a bounded adjudicator behind the
`HeldOutOnlyGate` (`evaluationOnly`: HELD_OUT gold pairs only; every other pair is skipped with
`NOT_HELD_OUT_EVALUATION_GATE`), and `er-held-out-report/3` (`HeldOutReport.buildWithPaths`: the `/2` sections plus
`byPath` per partition, task and matching path, and in the `LLM_ADJUDICATED` cell `adjudicationOutcomes`: sent,
accept, reject, abstain, failedClosed and skipped by code; and `heldOutErrors`: every decisive HELD_OUT false match,
false non-match and missed match (UNRESOLVED or CONFLICT on a MATCH label) with the decision it was scored from:
features, score, thresholds, rules, reason codes and path; no cause class is assigned) is written with the run files
under `--out-dir/run/<runId>/`.

Repair round 1 (code-reviewer review A):

- F2: `HeldOutLlmEvaluation.precheck(args): Either[String, Unit]` runs every pre-claim check with no provider (a
  services composition calls it before it builds any model client, so a refused run never reads the key).
- F3: the run checks (run input, policy binding, adjudication records) also run on a rule-only in-memory run before
  the claim. After the claim, `run/<runId>/**` is written as soon as the resolver returns, before any report step. A
  failure after the claim writes `held-out-llm-evaluation.FAILED.json` into `--out-dir` and `run-claim.FAILED.json`
  beside the claim (both create-new; status FAILED, run ID, provider calls, counts, reason); the claim stays.
- F4: the run is refused when the claim path is tracked by git (`git ls-files --error-unmatch`; any git failure
  refuses), and plain `evaluate-held-out` is refused while the claim exists.
- F6: the record must be committed in HEAD (`git cat-file -e HEAD:<path>`), not only staged; the report records
  `llmConsistency` (`sent + sentExcludedUnsureOrDisputed == providerCalls`, `consistent` false on a mismatch, which is
  also printed).

Frozen config: `src/main/resources/evaluation/held-out-llm-evaluation-p16.json`, sha256
`e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71` (`HeldOutLlmEvaluation.PinnedConfigSha256`):
model `claude-haiku-5-5`, prompt `rag-er-adjudication-prompt-v1@sha256:0c72e55b…3978`, candidate prompt
`adjudication-prompt/1`, maxCalls 114, maxFieldChars 200, maxPromptChars 6000, timeout 435000 ms, policies
`researcher-identity-policy-2` and `work-policy-2` (accept 0.8, reject 0.3, hashes pinned), decidedAt
`2026-11-06T00:00:00Z`. Firewall: an adjudicator behind the evaluation gate is not `BoundedAdjudicator.firewalled`, so
`ResolveEntry.runInMemory` (the services batch path) refuses it; the held-out firewall is unchanged everywhere else.
`evaluate-held-out` keeps writing `/2`, byte for byte unchanged. Tested on TEST-ONLY splits with local doubles only
(`HeldOutLlmEvaluationSpec`).

### Split design `entity-work-grouped-split/6`

P5-WO-42 (split version /5 -> /6, metadata and provenance ONLY). The manifest adds the field
`labelValidatorVersion`, the validator version the labels were accepted with (`LabelFile.ValidatorVersion`,
`review/Labels.scala:50`, currently `review-label-validator/1`). It is written right after `labelsSha256`
(`review/Split.scala`, `SplitDesign.manifest`). Seed, `calibrationPercent`, the bucket function, component keys and
every assignment are UNCHANGED: the same labels and queue give the same assignments under /5 and /6. The artifact
`toolVersion` (`er-review-tooling/1`) is a separate identifier and is not changed.

Compatibility (checked by `ValidatorVersionSpec`):

| Manifest | Written by | `labelValidatorVersion` | `check-split` / `SplitDesign.verify` |
|---|---|---|---|
| `entity-work-grouped-split/6` | `freeze-split` (this tool) | required; must equal `review-label-validator/1` | verifies; prints `labelValidatorVersion: review-label-validator/1` |
| `entity-work-grouped-split/6`, field absent (re-hashed) | not written by this tool | refused: `'labelValidatorVersion' is required for entity-work-grouped-split/6` | exit 1 |
| `entity-work-grouped-split/6`, wrong value (re-hashed) | not written by this tool | refused: `labelValidatorVersion '<v>' is not the validator version 'review-label-validator/1' this tool implements` (the only reported problem) | exit 1 |
| `entity-work-grouped-split/5` | the /5 tool (no field) | not recorded; the field is refused if present (`... is not defined for splitVersion ...`) | verifies; prints `labelValidatorVersion: validator version not recorded` |

The field is never regenerated from the current validator for a /5 manifest. `verify` regenerates the body with the
RECORDED value, so a wrong value is reported once, by the explicit check, and not twice. A v6 manifest without the
field is reported twice: the explicit `required` message and the descriptive-field comparison.

Historical manifests are not rewritten. No /5 or /6 split is frozen in the repository.

Seed `scholarchain-er-split-seed/v1`, `calibrationPercent` 60. Group keys per pair (stored in the queue as
`groupKeys`): `work:<canonical DOI | source record>` for every side; for researcher mentions also
`orcid:<iD>`, `oaauthor:<id>`, `name:<folded name + DBLP suffix>`. Pairs that share any key, across both
tasks, form one connected component over the WHOLE queue (Version 5: an unlabelled pair that shares a key with two labelled pairs joins them) and are assigned together, so one entity, one work or one duplicate pair
(including the swapped orientation) cannot sit in both splits. Component key = smallest group key.
Bucket = unsigned first 8 bytes of SHA-256(`seed` NUL `componentKey`) mod 100; < 60 means CALIBRATION, else
HELD_OUT. Not stratified; class balance and empty strata are reported (`countsByTaskAndSplit`, with zeros).
The frozen `split-manifest-v1` records seed, percent, queue and label sha256, every assignment, the
`UNSURE` pairs (assigned, excluded from metrics), per task/split and per task/stratum/split counts of reviewed,
decisive and UNSURE pairs (zero strata included), the task/stratum label coverage, the counts per
`adjudicationStatus` (version 4) and `manifestSha256` (the hash of the document without that field).
`check-split` (and `evaluate`, `candidate-recall`) fail if the manifest hash, the label file or the queue changed,
if the assignments differ on recomputation, if ANY descriptive field differs from the value recomputed from the
labels and the queue (P5-WO-26: `SplitDesign.verify` regenerates the whole manifest body and compares it;
`splitVersion` and `batchManifestSha256` are taken as recorded, see below), or if the independent leakage check
finds a shared key across splits. Calibrate only on CALIBRATION; never tune on HELD_OUT.

Version history: /1 (first design), /2 (UNSURE grouped with its component, excluded from metrics), /3 (round 11:
optional `batchManifestSha256`), /4 (P5-WO-26: adds `countsByAdjudicationStatus`; assignments are unchanged, the
same labels give the same assignments under /3 and /4), /5 (P5-WO-29, review round 11 F1: components are computed over
the whole queue, every entry, every group key and both tasks, not over the labelled pairs only; the component key is
the smallest group key of the queue component; the leakage check also runs on queue-level components). ASSIGNMENTS
CHANGE under /5 for any queue with an unlabelled bridge pair. A /4 manifest with such a bridge does not recompute and
`check-split`, `evaluate` and `candidate-recall` refuse it. No /4 split is frozen in the repository. A new split must
be frozen only after the human confirms this design change. `countsByAdjudicationStatus` is required for a manifest
whose `splitVersion` is the current one and optional for other values; an earlier frozen split without it
verifies against a body regenerated without it. /6 (P5-WO-42, metadata and provenance only): adds
`labelValidatorVersion` (see the compatibility table above); seed, percentage, bucket, component keys and assignments
are unchanged.

Manifest field checks (P5-WO-14), shared by `check-split`, `evaluate` and `candidate-recall` through `SplitDesign.verify` (`SplitDesign.structureProblems`): `splitVersion` must be a string (its value is NOT compared with the current version: a frozen split of another version stays readable, pinned characterization), `seed` a string equal to the frozen design seed, `calibrationPercent` an integer equal to 60 (a self-consistent manifest recomputed for another seed or percentage is refused), `assignments` an array of objects whose `pairId`, `task`, `split`, `label` and `componentKey` are strings (`task` and `split` valid enum names), and no duplicated `pairId`.

#### UNSURE handling (human decision 2026-11-06)

AUTHOR-REPORTED: the decision is recorded in `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`; that record's content was not checked against this README in this pass.

An `UNSURE` pair is human-reviewed. It takes part in the grouping and is assigned with its component (so its
entity or work cannot sit in both splits); it is excluded from calibration and from every metric. All reports
give reviewed (decisive + UNSURE), decisive (MATCH + NON_MATCH) and UNSURE counts apart.

### Label validator `review-label-validator/1` (what it accepts today)

P5-WO-42 decision 4: this section states the rules exactly as the code has them on this date. The identifier is
`LabelFile.ValidatorVersion` (`review/Labels.scala:50`). It is printed by `validate-labels` as the first line
`validatorVersion=review-label-validator/1` (`review/ReviewCli.scala:970`), and recorded in the split manifest
(`labelValidatorVersion`, split /6). It is separate from the artifact `toolVersion` (`er-review-tooling/1`,
`review/ReviewCli.scala`, `QueueBuilder.ToolVersion`). The validator does not authenticate a reviewer
(`review/Labels.scala`, doc comment of `Label`); the name rules below are a best-effort guard.

Line numbers were checked against the files on 2026-11-09. A change to any rule must bump the identifier.

**Label file header and rows** (`review/Labels.scala`):
- Format `review-labels-v1`: CSV (RFC 4180, UTF-8). The header row, each cell trimmed, must equal exactly
  `pairId,label,reviewer,reviewedAt,adjudicationStatus,notes` (`Header`, line 51; header check at line 385). Any other
  header, including a column with agent suggestions, refuses the whole file.
- A row whose cells are all blank is skipped (line 391). A row must have exactly six fields (line 405).
- `pairId` (trimmed) must be a queue pair (lines 407-408). A `pairId` that appears more than once in the file rejects
  every occurrence (lines 409-410). A pair that is synthetic or does not count toward the target is rejected (lines 411-412).
- If `label`, `reviewer`, `reviewedAt` and `adjudicationStatus` are all empty: with empty `notes` the row is
  unlabelled (counted, not accepted); with non-empty `notes` it is rejected as partly filled (lines 415-421).
- A `label` whose upper-case form is `LIKELY_MATCH`, `LIKELY_NON_MATCH` or `NO_SUGGESTION` is a tool suggestion and is
  rejected (`SuggestionValues`, line 61; check at line 422).
- **Label grammar:** `label` (trimmed) must be exactly `MATCH`, `NON_MATCH` or `UNSURE`, case-sensitive
  (`enum LabelValue`, lines 9-11; `LabelValue.valueOf`, line 425). Any other value is rejected.
- Every problem in a row is joined with `; ` and the row is rejected (line 440). An accepted row stores the trimmed
  reviewer and trimmed notes (line 442).

**Adjudication status set** (`AdjudicationStatuses`, line 53; check at lines 436-438): exactly one of
`SINGLE_REVIEWER`, `ADJUDICATED`, `DISPUTED`, case-sensitive. An empty or any other value is rejected. The split
manifest counts reviewed labels per status (`countsByAdjudicationStatus`), and the split manifest's own
`decisivePairs` count still includes DISPUTED rows. The evaluation and candidate-recall exclude them (see the
label-file paragraph above); the split manifest format is unchanged.

**Date and time rules** (`review/Labels.scala`):
- `reviewedAt` (trimmed) is parsed by `parseInstant` (lines 362-363): first `Instant.parse` (ISO-8601 instant, with a
  `Z` offset), then `OffsetDateTime.parse(...).toInstant` (ISO-8601 with any offset, for example `+01:00`). Anything
  else is refused as `reviewedAt is not an ISO-8601 instant` (line 433). A value with no offset and a date-only value
  are refused.
- An empty `reviewedAt` is refused as `reviewedAt is missing` (line 432).
- A parsed instant later than `now` is refused as `reviewedAt is in the future` (line 434). `now` is `Instant.now()`
  at the CLI (`review/ReviewCli.scala:953` and `:992`). An instant equal to `now` is accepted. There is no lower bound:
  any parsed past instant is accepted.

**Reviewer-name rules** (`LabelFile.reviewerProblem`, `review/Labels.scala` lines 345-360; the whole-value helper
`namesTool`, lines 313-337):
- A trimmed empty reviewer is refused as `reviewer is missing` (line 347). The raw value `n/a` (any case, trimmed) is
  refused as a placeholder (`RawPlaceholders`, line 343; check at line 348).
- Before the checks the text is normalised: invisible format and control characters are removed and NFKC applied
  (`stripInvisible`, line 213); Cyrillic and Greek lookalikes are folded to Latin (`Confusables`, line 169); combining
  marks are removed for a further check (`unmarked`, line 227). The checks run on the trimmed value, the cleaned value,
  the folded value and both unmarked forms (line 356).
- A value with no letters or digits is refused as `reviewer has no letters or digits` (line 355).
- `namesTool` refuses the value when any of these holds:
  1. a token is a fixture word: `synthetic`, `fixture`, `fixtures`, `mock`, `dummy` (`FixtureTokens`, line 238). This
     applies to ANY token, so `Jane Doe Synthetic` is refused;
  2. the whole value (its tokens joined) is one tool or model word, optionally followed by a version
     (`ToolIdentityTokens`, lines 66-95; `ModelFamilies`, from line 125; for example `gpt4o`, `agent1`);
  3. a single token ends with an agent role suffix (`engineer`, `reviewer`, `updater`, `responder`, `agent`, `bot`,
     `assistant`, `judge`, `evaluator`, `grader`, `annotator`, `oracle`; `AgentSuffixWords`, line 281) and its prefix
     is a tool word, a project word or an agent-name word (`prefixedAgentToken`, line 293);
  4. every token is a tool word, a role word (`RoleWords`, line 249), a project word (`ProjectWords`, line 305) or a
     version token, and at least one token is a tool word (for example `Claude 3 Opus`);
  5. two or more tokens whose last token is `engineer`, `reviewer`, `updater` or `responder` and an earlier token is
     an agent-name word (`AgentNameWords`, line 141; for example `build engineer`);
  6. the value matches the agent-slug pattern `^[a-z]+(-[a-z]+)*-(engineer|reviewer|updater|responder)$` (line 119);
  7. the tokens contain `test` and `only`, the whole value contains `testonly`, or the whole value is `entityresolution`;
  8. the whole value (or its tokens joined by spaces) is a placeholder: `unknown`, `anonymous`, `none`, `tbd`, `todo`,
     `test`, `example`, `placeholder`, `human`, `reviewer`, `name`, `your name`, `reviewer name` (`PlaceholderValues`,
     lines 103-117).
- Names that only CONTAIN a tool-like or placeholder word are accepted, for example `Anna Mistral` and `Na Kim`.
- This is a best-effort guard. It cannot prove that a reviewer is a human.

**Not decided by this section:** the reviewer-name rules and the grammar above are the code of
`review-label-validator/1` as it is; any change to them is a new validator identifier and needs a human decision.

### Historical reproducibility fixtures (P5-WO-42)

`HistoricalFixturesSpec` pins the sha256 of the committed review-queue files. It reads each file and compares
its hash; it never regenerates a committed file. These pins are NOT an invariant for future datasets; the
expansion outputs get their own manifests and hashes.

P5-WO-42 pinned three files under `review-queue/` as they were BEFORE `review-label-validator/1` existed. P5-WO-ADOPT-RULE2
(2026-11-10) moved the rule-1 queue pin to the frozen copy and added pins for the adopted queue, the rest of the
rule-1 copy, the batch labeling sheet and the signed labels:

| File | sha256 | Pin before P5-WO-ADOPT-RULE2 |
|---|---|---|
| `review-queue/review-queue.jsonl` (adopted, rule 2) | `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e` | was `07c89330...` at this path |
| `review-queue/review-queue-manifest.json` (adopted) | `cbf280b0602a3e5c3df21250d017eff8c8e64be0ecbe8d8acd5d20d55b122024` | not pinned |
| `review-queue/labels-template.csv` (adopted) | `d7500ced8a7aa867882ad5069a2548dd2371a33619dac894b3222642a08f5cdc` | not pinned |
| `review-queue/review-sheet.csv` (adopted) | `365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357` | not pinned |
| `review-queue/review-queue-synthetic-excluded.jsonl` (adopted) | `2e40230bedc10597b2c5aa1b58ab2bc5e805eb73c7f5c1a467953190f00f5c6f` | not pinned |
| `review-queue-rule1/review-queue.jsonl` (rule 1) | `07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3` | same value, then at `review-queue/` |
| `review-queue-rule1/review-queue-manifest.json` | `092b1bff0804b127e9ceb223c73dcd7d377aa005e8a2188b5531627b52b6c439` | not pinned |
| `review-queue-rule1/labels-template.csv` | `5b4352d27b9d0ce98810fe1bdc75767be888f8be59c6bbdd40f5e896aa6cd6f8` | not pinned |
| `review-queue-rule1/review-sheet.csv` | `ab81f1539c27a846e751aa21733e4f9c55c9ce1e0962076f482b5b1df57e006f` | not pinned |
| `review-queue-rule1/review-queue-synthetic-excluded.jsonl` | `72e66961464c9b86f2888a116255c7e7b6e246e1dedbc41ed12b4e80d37a80db` | not pinned |
| `review-queue/batch-manifest.json` | `80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e` | same |
| `review-queue/batch-labels-template.csv` | `5678da85103ba2aad81fc98a3871be79db00adf6bcfbe1ab63fe45fd903f39be` | same |
| `review-queue/batch-labeling-sheet.csv` | `4dc682daa709b40c05645a1165d9d0fd136c3a6b68692c413c3224dd4d5371d0` | not pinned here (pinned as freeze-batch output by `ExpansionQueueSpec`) |
| `review-queue/batch-labels-reviewed.csv` (signed) | `14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c` | not pinned |

The spec also checks that a fresh build gives exactly the committed adopted bytes (manifest included); that the
batch manifest binds the rule-1 copy and is refused against the adopted queue; that all 200 batch pairs are in the
adopted queue; and that the 200 signed labels validate against both queues.

## Resolution pipelines (P5-WO-03) - packages `ids`, `norm`, `features`, `policy`, `resolve`, `cluster`, `adjudicate`, `blocking`, `run`, `eval`

Resolves candidate pairs for two SEPARATE tasks: RESEARCHER_IDENTITY (are two author mentions one person?) and
WORK (are two source records one work?). It reads source facts only: no label, no split, no suggestion.
Decisions are core `resolution-decision-v1` records; uncertain decisions stay UNRESOLVED or CONFLICT and are
never forced. Local, deterministic, no network.

### Run it (from the repository root)

```text
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli"
#   --repo-root DIR  --queue PATH  --out-dir DIR  --decided-at ISO  --adjudicator none|double:abstain|double:threshold
#                                              (TEST DOUBLES ONLY; this path is not firewalled, a real provider
#                                              must come through BoundedAdjudicator.firewalled, see
#                                              "Production adjudication firewall")
#   --llm-policy-override                      (needed for --adjudicator while a policy has llm.enabled=false)
#   --phase4-works F --phase4-match-candidates F [--phase4-pair-candidates F] [--phase4-include-coauthor-pairs]
#                                              read Phase 4 exports INSTEAD OF --queue (below)
```

Default input `modules/entity-resolution/review-queue/review-queue.jsonl` (read for source facts only:
categories, features, evidence text, labels and agent suggestions are never read; the queue sides carry
DOI, ORCID, OpenAlex author id and the record's own OpenAlex work id, no arXiv, repository or Semantic Scholar
fields, which the intake reads when present: `arxiv`, `repoUrls`, `s2PaperId`). Default output
`modules/entity-resolution/resolution-output/run-<runId>/`. Exit 0 ok, 1 processing error, 2 usage error.
Replay is idempotent: the same input and configuration give the same run directory and byte-identical files;
an existing run directory with different content is never overwritten.

#### Resolve CLI flags (P5-WO-26)

Usage errors (exit 2, nothing read or written): an unknown flag; a flag without its value; a flag given more than
once; `--queue` together with any `--phase4-*` flag (two inputs); `--phase4-works` without
`--phase4-match-candidates` or the reverse; `--phase4-pair-candidates` or `--phase4-include-coauthor-pairs`
without both; `--adjudicator` with `llm.enabled=false` and no `--llm-policy-override`; a `--decided-at` that is not
an ISO-8601 UTC instant; an invalid `--out-dir` or `--repo-root` path string. Path resolution: `--repo-root`
(default: the nearest ancestor of the working directory that holds `build.sbt`) is the base of every INPUT path
(`--queue`, `--phase4-*`): a relative path is resolved against it, an absolute path is used as given and `..` is
ACCEPTED (the CLI is a local tool run by its owner; inputs are not confined to the root; chosen over refusing them
because the Phase 4 exports live outside the repository). `--out-dir` is NOT resolved against the root: a
relative `--out-dir` is relative to the process working directory, its default is
`modules/entity-resolution/resolution-output` under the root. The manifest records the input path as given.

### Versions

| Item | Value |
|---|---|
| exact-ID rules | `id-rules/2` (`ids/IdRules.scala`; was `id-rules/1`) |
| normalisation | `norm/1` |
| features | `features/1` (`features/FeatureDefs.scala` documents each feature) |
| policies | `policy/researcher-identity-policy-2.json`, `policy/work-policy-2.json` (resources; policy versions `researcher-identity-policy/2`, `work-policy/2`: the policy JSON names `id-rules/2`); version + sha256 of the file bytes are recorded in every manifest; P5-WO-26 leaves both files byte-identical (not checked here against a committed baseline: `modules/entity-resolution/` is untracked in git except two 0-byte `.gitkeep` placeholders, so no committed baseline exists) |
| resolver / clustering | `er-resolve/10` (P11-REPAIR-07, finding P11-R1-12, human decision "Flag it": LINKED links of a cluster that contains a REJECTED pair carry the uncertainty `CLUSTER_CONTAINS_REJECTED_PAIR`; clustering and decision outcomes are unchanged, link bytes and manifest counters differ, so run IDs and `ruleVersion` differ from `er-resolve/9` runs; see "Cluster rejected-pair flag"). Earlier text: `er-resolve/9` (round 15 human decision 1: two distinct author positions of one source record that share an identifier are a CONFLICT for review, not ACCEPTED; a run made with `er-resolve/8` decides those pairs differently, so its decisions carry the old `ruleVersion`). The run manifest is `resolution-manifest-v2` (round 15 decision 4); see "Round 15 decisions". Earlier text: `er-resolve/8` (P5-WO-26: see "Round 12 changes"; the text that follows describes `er-resolve/7`, round 15) (round 15: H3 option b, see "Round 15 changes"; `er-resolve/6` was bumped from `er-resolve/5` in P5-WO-09 round 11: no cross-script pair that no identifier or rule decided is sent to the LLM stage, also not inside the unresolved band; new counters `crossScriptInBand`, `crossScriptInBandSkippedLlm`; the manifest policy entries carry `calibration`; see "Round 11 changes"; `er-resolve/5` was bumped from `er-resolve/4` in P5-WO-09 round 10: guarded pairs skip the LLM stage, the audit shadow applies the guard, script sets are computed on the cleaned name, initials count code points, new guard counters and a reworded manifest limit, see "Cross-script guard scope" below; `er-resolve/4` was bumped from `er-resolve/3` for the all-scripts cross-script guard; `er-resolve/3` was bumped from `er-resolve/2` for id-rules/2 DOI handling and the RI-D2 script restriction; `er-resolve/2` was bumped from `er-resolve/1`: hard cannot-links, preprint DOI exception, LLM merge priority, kept path of chain conflicts, canonical-id basis; run IDs differ from `er-resolve/1` runs) |
| Phase 4 intake | `phase4-intake/2` (P5-WO-26: every invalid record names its `file`; a `pair-candidates` line is unattributed unless the coauthor pairs are included; identical duplicate work lines are one record; was `phase4-intake/1`) |
| labeling batch / evaluation | `labeling-batch/1`, `er-evaluation/7`, `er-candidate-recall/7` (P13B-A3a: the commands are retired and refuse every split manifest; the libraries take a verified frozen /7 split and report HELD_OUT only, see the superseding note in "Evaluation"; `/6` was the P13B-A1 repair) and `entity-work-grouped-split/6` (the current `freeze-split` design; `/6` is `SplitDesign.Version`). The stratified `entity-work-grouped-split/7` (`StratifiedSplit.Version`) has `calibration-inputs/2`, `label-corrections/2` and `er-held-out-report/2` (P13B-A3c: ambiguous joins counted apart; `/1` was P13B-A1). Earlier identifiers and the changes made with each are in "Version bumps" and the round sections; they are not repeated here |
| CJK name keys (H2) | `name-keys-cjk/1` |
| LLM prompt / response schema | `adjudication-prompt/1` / `adjudication-response/1` |

Both policies are `UNCALIBRATED` initial defaults (accept 0.80, reject 0.30). They may become `CALIBRATED`
only with the labels hash, split manifest hash and partition `CALIBRATION` named in the file.

### Decision paths and rules

`EXACT_IDENTIFIER` (authoritative ID agreement accepts; a different value of one authoritative kind is a
CONFLICT, never rejected or merged; work IDs are never researcher evidence; repository URL is weak evidence
only); `DETERMINISTIC_BIBLIOGRAPHIC` (`RI-D1..D5`, `WK-D1..D2`, documented in `resolve/Pipelines.scala`);
`PROBABILISTIC` (coverage-weighted mean pulled toward the neutral score by missing evidence, thresholds
accept/reject, band between = UNRESOLVED); `LLM_ADJUDICATED` (UNRESOLVED band only, off by default; a pair held by `RI-GUARD-CROSS-SCRIPT` is never sent, see "Cross-script guard scope").
Missing features are `MISSING`, never 0 or agreement. Ties: fixed rule order; scores rounded to 6 decimals;
pair order canonical; edges merged by (priority, score desc, ids asc).

### Outputs (`run-<runId>/`)

| File | Content |
|---|---|
| `decisions/task=T/outcome=O/decisions.jsonl` | core `resolution-decision-v1`, sorted by (leftId, rightId); all 8 files always exist |
| `links/task=T/canonical-links.jsonl` | core `canonical-link-v2` (written since `er-resolve/10`; `canonical-link-v1` files stay readable, with `uncertainty` read as empty, meaning not assessed), one per endpoint: LINKED, SINGLETON, UNRESOLVED or CONFLICTED; a LINKED link may carry `uncertainty` `CLUSTER_CONTAINS_REJECTED_PAIR` (see "Cluster rejected-pair flag") |
| `review/resolution-review-queue.jsonl` | `resolution-review-v1` items for UNRESOLVED, CONFLICT, chain conflicts, evidence disagreements, LLM-decided and size-refused pairs; label fields empty |
| `invalid/invalid-input.jsonl`, `overflow/overflow-input.jsonl`, `adjudication/adjudications.jsonl` | every non-decided input line with a reason code; LLM calls with untrusted rationale text |
| `manifest.json` | versions, policy hashes, input sha256, counters, invariants, output sha256, known limits |

Invariant, asserted at run time and in tests, per task: `input = accepted + rejected + unresolved +
conflict + overflow + invalid`. Chain safety: an accepted pair whose merge would join incompatible
authoritative IDs is re-issued as CONFLICT (`CHAIN_AUTHORITATIVE_CONFLICT`) and the clusters stay separate.
Bounds (policy `bounds`): pairs per run, items, pairs per item (overflow outcomes, counted) and cluster size.
`ScaleBoundsSpec` runs the clusterer at the full bounds (200,000 items, 100,000 edges; about 1 s on the
development machine) and the resolver overflow rules at the per-item and pair bounds. The resolver itself was
MEASURED once at 30,000 disjoint pairs (60,000 mentions): 6.2 s with the decisions indexed by id, 25.2 s with
the removed per-view scan (R4-2; one machine, one run each, synthetic pairs, the test fails above 15 s). It is
NOT run at 100,000 pairs or at 200,000 items, and no memory budget is claimed (it holds all views and
decisions of a task in memory): run a bounded pipeline before relying on the bound.

#### Clustering rules (`er-resolve/2`)

Accepted pairs are merged in the order (priority, score desc, ids asc), priority 0 exact identifier, 1 rules
and scores, 2 LLM-accepted (lowest: a model verdict never pre-empts an identifier or a rule). A merge is
refused when: (a) the clusters carry incompatible authoritative IDs (`CHAIN_AUTHORITATIVE_CONFLICT`, the pair
becomes CONFLICT and keeps its ORIGINATING decision path; the origin is also in `chain-conflict.from=`);
(b) a hard cannot-link would end up in one cluster, directly or transitively: two mentions of the same
source record (different positions of one author list), or a pair REJECTED by `RI-D1`, `RI-D2` or `RI-D4`
(counter `clusterMergesRefusedCannotLink`, review reasons `CLUSTER_CANNOT_LINK` and `CLUSTER_CANNOT_LINK:<kind>` (kind = the rule, for example RI-D2, or SAME_RECORD), the pair stays ACCEPTED
pairwise and the clusters stay apart); (c) the cluster would exceed `maxClusterSize` (`CLUSTER_SIZE_LIMIT`).
DOI exception, as in `IdRules` and the core link validator: one preprint DOI (`10.48550/arxiv.`) and one other
DOI may share a cluster; a second publisher DOI is a conflict. Two DIFFERENT preprint DOIs are no pair-level
verdict under `id-rules/1`; under `id-rules/2` they CONFLICT at pair level and the cluster refuses to join them (core allows one preprint DOI per link).

#### Cluster rejected-pair flag (`er-resolve/10`, P11-REPAIR-07)

Finding P11-R1-12; human decision "Flag it" (`docs/agent-runs/phase-11/run-status.md`, "Human decisions in the
repair loop"; Phase 5 open item U2). A cluster is formed transitively through ACCEPTED decisions, so A~B
ACCEPTED and B~C ACCEPTED put A and C in one cluster even when A~C is REJECTED. The clusterer does NOT split such
a cluster and no decision outcome changes. Instead every LINKED link of the cluster carries one entry
`uncertainty: [{"reason": "CLUSTER_CONTAINS_REJECTED_PAIR", "decisionIds": [...]}]` listing the IDs of every
REJECTED decision between two members of that cluster (distinct, ascending; the same entry on every link of the
cluster). Those IDs are removed from the link's `decisionIds` (core rule: a rejected pair does not support the
link); the other decisions of the member, including REJECTED decisions with members outside the cluster, stay.
SINGLETON, UNRESOLVED and CONFLICTED links are never flagged. The pair also stays a `CLUSTER_NEGATIVE_EDGE`
review item, as before.

Which decisions can produce the flag (by code reading of `resolve/Pipelines.scala` and `run/Resolver.scala`):
the hard rules `RI-D1`, `RI-D2` and `RI-D4` are cannot-links (and `RI-D1` is also a same-record refusal), so
their pairs never share a cluster. The flag therefore comes only from a PROBABILISTIC rejection (score at or
below the reject threshold, either task), an LLM_ADJUDICATED rejection (verdict REJECT, either task), or a WORK
`WK-D2` rejection (unrelated titles, DETERMINISTIC_BIBLIOGRAPHIC path; `WK-D2` is not a cannot-link).
EXACT_IDENTIFIER never rejects (a disagreement is CONFLICT), and a guarded cross-script pair is UNRESOLVED. With
the current hand-set weights a triangle whose three decisions are all PROBABILISTIC (two accepts, one reject) is
not expected: the features are similarities, and an accept needs a feature mean of about 0.92 or more while a
reject needs about 0.22 or less, so the reachable cases have at least one accept by an identifier, a rule or a
model verdict. That is reasoning, not a measurement; the code flags any REJECTED decision inside a cluster,
whatever its path.

Counters, per task in the manifest `counters` (and `TaskCounters`): `clustersWithRejectedPair`,
`linksFlaggedRejectedPair` (asserted at run time to equal the number of members of those clusters) and
`rejectedDecisionsInCluster`. The manifest block `linkUncertainty` names the reason, the link schema and the
definition. Tests: `ClusterRejectedPairFlagSpec`.

#### Canonical ID stability policy

Run-level invariant (N1, in the manifest as `canonicalIdUniqueness` and asserted at run time): one canonical ID maps to one cluster. Clusters kept apart by a cannot-link or size refusal that share one external identifier each get the cluster-unique smallest-member-ID basis instead (`canonicalBasisWithheldCollision=1`, counted per task); the run fails if the invariant is ever broken.

Known limit (N3): the cannot-link between two positions is keyed on the source record. The same work, different positions, in different source records can join through a cross-work bridge; no work+position cannot-link is enforced because author positions are not comparable across sources. Pinned by `RepairRound2Spec`; listed in the manifest `knownLimits`; a cluster holding two mentions of one work key at different positions in different source records raises the review reason `CLUSTER_SAME_WORK_MULTI_POSITION` on its accepted pairs (a review item, never a refusal).

Human sheets (R3-1): the evidence column holds raw names, the Names line "Names: 'raw A' vs 'raw B'. Name words after case and accent folding: [..] vs [..]" (data only, no equality verdict), raw ORCID/OpenAlex-author/DOI values, equal/not-equal wording for titles and years, and position numbers. It holds no tool enum token (EXACT, SAME_SURNAME_INITIAL, EQUAL, DIFFERENT, ONE_SIDED, NONE, ...); a test pins this.

A canonical ID rests on a single external identifier when the cluster has one (researcher: ORCID, OpenAlex or
Semantic Scholar author id; work: DOI or OpenAlex work id): then it is stable under added members. Otherwise it
is derived from the smallest member ID and is RUN-SCOPED: it changes when a lower-sorting member joins, and
every `cl-v1` link ID of the cluster changes with it. Persist member IDs (mention and source-record work IDs),
not canonical IDs, across runs. Link provenance counter `canonicalBasisExternalId` (1/0) and the manifest key
`canonicalIdPolicy` say which applies. Tested in `ResolverRepairSpec` (F9).

#### Policy `llm` block

Honored. `maxCalls`, `maxFieldChars`, `maxPromptChars` and `timeoutMillis` bound the adjudicator (the stricter
value of the two task policies applies) and are recorded per task in the manifest; `enabled=false` (shipped)
makes `--adjudicator` a usage error (exit 2) unless `--llm-policy-override` is given, which the manifest
records (`llm.policyOverride`). No adjudicator runs by default.

#### Phase 4 intake (`run/Phase4Intake.scala`, `phase4-intake/1`)

`--phase4-works` (selected-works), `--phase4-match-candidates` and optionally `--phase4-pair-candidates` read
JSON lines (a `hadoop fs -text` line, `key<TAB>json`, is accepted; SequenceFile parts must be exported to text
first, there is no Hadoop dependency) through the core contracts: `WorkRecord`, `MatchCandidate`,
`CoauthorPairCandidate` v2 (v1 refused). `RESEARCHER_MENTION` candidates become RESEARCHER_IDENTITY pairs and
`WORK` candidates WORK pairs; the pair ID is the candidate ID (the decision's `provenance.sourceRecordId`).
A mention ID found in two different source records (the `works` export, not `selected-works`) is refused as
`AMBIGUOUS_MENTION_ID`; the same endpoint pair found by several block types is kept once (smallest candidate
ID, the rest `DUPLICATE_PAIR`); a source record whose ID is not a valid source-qualified work ID (the synthetic
ORCID records `orcid:<iD>/work/<n>`) is `INVALID_MENTION` / `INVALID_WORK`; every line is a pair or an invalid
line with a reason. Coauthor pairs are two different positions of one work, hence two different people: they
are validated (provisional researcher id = `identityId(mentionId)`, one-based positions = ordinal + 1) and
returned apart; `--phase4-include-coauthor-pairs` adds them as distinct-people controls (RI-D1 REJECT, or
CONFLICT where the two carry different identifiers). Identifier kinds wired: DOI (`WorkRecord.doi`), arXiv
(`WorkRecord.arxivId`), OpenAlex work id (an OpenAlex record's `sourceRecordId`), Semantic Scholar paper id (a
Semantic Scholar record's 40-hex `sourceRecordId`), ORCID, OpenAlex author id (`externalIds.openalex` of an
OpenAlex mention). NOT carried by the Phase 4 records, so missing, never invented: venue NAME (only
`venueId`), repository URLs, Semantic Scholar IDs in the sample. Pair generation of the review queue (rule R1)
mirrors RI-D3, so a measurement on queue pairs says nothing about pair-generation recall; use
`candidate-recall` (below). Fixture: `src/test/resources/phase4-sample/` (the full JSON-lines export of a real local Phase 4 run, see its `SOURCE.txt`).

#### Evaluation (`review/Evaluation.scala`, `review/EvaluateCli.scala`; reads labels, so it is in the review package)

**Superseding note, P13B-A3a (human decision D-C (b); `er-evaluation/7`, `er-candidate-recall/7`).** The
`evaluate` and `candidate-recall` COMMANDS are retired: they refuse every split manifest outright (exit 1, nothing
written, no flag parsed; `EvaluationTool.retiredCommandRefusal` names `evaluate-held-out` and says that `/5`-`/6`
results stay in the committed Phase 5 reports). A FROZEN `/7` split is evaluated only by `evaluate-held-out`. The
report code stays as a LIBRARY: `EvaluationTool.prepare` (and `prepareLabelsOnly`) take only a
`StratifiedSplit.VerifiedSplit`, plus the label file and queue the split was made from; `EvaluationTool.evaluate` and
`CandidateRecallTool.report` return the reports below, HELD_OUT partition only (`results` has no `CALIBRATION` key,
`calibrationThresholdSensitivity` is `{"withheld": true, ...}`, the predictions have no CALIBRATION line,
`calibrationWithheld` replaces `splitHistory`). An invalid binding gives only the `*.INVALID.*` artifacts, marked
throughout; no command writes them (the `--allow-invalid-held-out` diagnostic, its exit code 3, `--batch-manifest`
binding on a command and `--sensitivity-partition` went with the retired commands). Where the text below describes
command flags, exit codes, CALIBRATION sections, CALIBRATION prediction lines or the threshold-sensitivity table, it
describes `er-evaluation/6` and earlier (history). The specs that proved those rules were migrated onto the `/7`
path (`evaluate-held-out` over TEST-ONLY frozen `/7` fixtures in temporary roots) or onto the library; the migration
table is in the P13B-A3a report.

```text
# history only (P13B-A3a): `evaluate` refuses every manifest; use evaluate-held-out on a FROZEN /7 split
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli --out-dir <resolution-output>"
sbt "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli evaluate-held-out \
  --queue <queue.jsonl> --labels <labels.csv> --rule2-labels <rule2-labels.csv> --split-manifest <frozen.json> \
  --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md \
  --run-dir <resolution-output>/run-<runId> --out-dir <evaluation-dir>"
```

Labels are taken from the validated label file; `check-split`/`evaluate` fail when the label recorded in a split manifest differs from the file, even if the manifest hash was recomputed (N4).

Join key: a decision joins a queue pair and its label through `provenance.sourceRecordId == pairId`. Refused
(exit 1): label file with rejected rows, split manifest that does not verify against these labels and queue,
a run made from a different queue, an `--out-dir` inside a `review-queue` directory, an existing different
output file, an invalid HELD_OUT binding (without `--allow-invalid-held-out`, see "Round 15 changes"), and `--sensitivity-partition HELD_OUT` (held-out labels are never used for tuning; the
sensitivity code takes the type `CalibrationLabels`, built from CALIBRATION rows only). Outputs:
`evaluation-report.json` and `predictions.jsonl` (first line a header with queue, labels, split-manifest,
run-manifest and policy hashes; one line per labelled pair with decision, partition, label, reported and
originating path, score). Per partition (CALIBRATION and HELD_OUT, never pooled), task and path
(`EXACT_IDENTIFIER`, `DETERMINISTIC_BIBLIOGRAPHIC`, `PROBABILISTIC`, `LLM_ADJUDICATED`; a chain-converted
conflict is attributed to its ORIGINATING path): confusion matrix with abstentions (UNRESOLVED) and CONFLICT
shown by gold class, precision, recall, recall among decided, end-to-end recall, F1, coverage, unresolved and
conflict rates, each with numerator and denominator (PAIRWISE decision metrics, not cluster metrics; the report header `metricScope` says so; labelled MATCH pairs that ended UNRESOLVED or CONFLICT are listed apart as `abstainOrConflictMisses`, not as false negatives) (denominators are written into the report); an empty
denominator is `null`, never 0. False positives and false negatives are listed (cap 100) with their true counts. The threshold-sensitivity table (accept/reject grid) uses CALIBRATION labels and PROBABILISTIC decisions only. `candidateGeneration` there only says whether a labelled MATCH pair reached the
classifier; candidate-generation recall measured on the labelled pairs in the labels file (`batch-labels-reviewed.csv`; its reviewer and reviewedAt values are recorded attribution, see provenance item (1) below) (the 200 labelled pairs evaluated here) is the separate `candidate-recall` command (labelled MATCH pairs
whose Phase 4 IDs are in a `match-candidates` export, via the Phase 4 `works` export (the WINNERS, selected-works export, not the all-source stream) as a crosswalk; pairs that
Phase 4 collapses to one ID are counted separately. Comparing lookup modes, a pair counted as collapsed with all-source lookup can appear in the winners-mode missing-lookup count). The result is a count of the labelled pairs in the labels file (`batch-labels-reviewed.csv`) (the 200 labelled pairs evaluated here; numerator and denominator), not a population estimate. P5-WO-30: `--all-source-works <file>` names an ALL-SOURCE
`works` file that is meant to be the all-source stream of the same Phase 4 run (JSON lines, one core `WorkRecord` per line, read through `Contracts.read`). The tool checks only that every winners record (`--works`) is present in that file with the same workId and author mention IDs; it cannot verify that the file came from the same run. The file's sha256 is recorded in the report's `inputs.allSourceWorks` block. The all-source input used for the all-source counts in this section is the scratch file `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/c43c1a88-24bc-484d-8e6d-cefbbff2f512/scratchpad/recall-allsource/all-source-works.jsonl` (sha256 `68bb4b1f865fc435feb16a49b451d855f3a603bf225915ea7d07eaf9c4bea958`, 158 lines). The repository has no exporter for this file, so it is reproducible only with a scratch helper; its regeneration record is `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/c43c1a88-24bc-484d-8e6d-cefbbff2f512/scratchpad/allsource-repro/REGENERATION-RECORD.md`.
When it is given, every endpoint is looked up in that stream instead of the winners export, so a cross-source
loser that the winners omit resolves; `--works` is then only checked (each winners record must be in the
all-source stream with the same workId and author mention IDs, else the command is REFUSED). The scoring input
is still `--match-candidates`. Without the option the winners export is the lookup. Provenance of the candidate-recall figures in this paragraph (the figures were computed on these inputs; no batch manifest is an input to `candidate-recall`): (0) queue input `modules/entity-resolution/review-queue/review-queue.jsonl` (sha256 `07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3`, checked on 2026-11-09); (1) labels file `modules/entity-resolution/review-queue/batch-labels-reviewed.csv` (sha256 `14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c`; 200 labelled pairs, counted on 2026-11-09; the file has 201 lines, a header and 200 rows). Attribution, as RECORDED in the file and read on 2026-11-09: all 200 rows carry reviewer `Kim Ngan Tran`, reviewedAt `2026-11-08T23:00:00Z` and adjudicationStatus `SINGLE_REVIEWER`. The labeler attested to authorship and review time for this exact file in the [signed provenance record](../../docs/agent-runs/phase-05/human-gate-label-provenance.md) (sha256 `10e00eaa4047b740e242a2a47a4e74b9538af31ea89f652484c715013396f894`). Reviewer authenticity remains pending human verification. The human labeler confirmed that all 39 flagged rows should retain their baseline labels. A [verification note and worksheet](../../docs/agent-runs/phase-05/verification/flagged-label-supporting-evidence.md) document local evidence and follow-up checks ([flagged-label-evidence-worksheet.csv](../../docs/agent-runs/phase-05/verification/flagged-label-evidence-worksheet.csv)). The signed CSV still contains its original notes, and the evidence review remains open for the retained labels. The figures remain on hold; (2) split manifest `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/c43c1a88-24bc-484d-8e6d-cefbbff2f512/scratchpad/er-phase5/split/split-manifest.json` (file sha256 `45201c7041e369436c8c1cad75e224d537b4ccfac2a05ac8d424299a309476e3`; split version `entity-work-grouped-split/6`; the `manifestSha256` recorded inside it is `56382234fa2ee67cc9e340e2c44235085a70f0542ef896dd023915d1aeb12c63`; the body hash and the file hash are different values); (3) winners export (`--works`, selected works) `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/c43c1a88-24bc-484d-8e6d-cefbbff2f512/scratchpad/hadoop-batch-export/jsonl/selected-works.jsonl` (sha256 `864958fb720ad124241be1f768c2ce4a4c6c22e96f936c236700acadcc4abc86`); (4) match candidates (`--match-candidates`) `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/c43c1a88-24bc-484d-8e6d-cefbbff2f512/scratchpad/hadoop-batch-export/jsonl/match-candidates.jsonl` (sha256 `1d60363631f1aad8094182601e392e1535bf06e5377c093cc90ab9d14202827a`). Items (3) and (4) are scratch outputs of the Phase 4 run `run-b0a79192d40ed5333bdd078e11be8650` (snapshot-2026-11-05); the command that produced them is not recorded in the repository (the commands under "Phase 4 end-to-end intake" are documented there, but this README does not record that they produced these two files); (5) run manifest of resolve run `run-d5b096f6e1416874d9a46f7484cbf73f` `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/c43c1a88-24bc-484d-8e6d-cefbbff2f512/scratchpad/er-phase5/resolve/run-d5b096f6e1416874d9a46f7484cbf73f/manifest.json` (sha256 `fa6bcd870218f22d72638c65fb36d6cda377911613e69acc97742e69f4a282fb`). The all-source input and the labels are cited in this paragraph. The winners-only default was checked on these labels: its run (`lookupSource = winners`) has 113, 21, 45 and 6 PAIRS with at least one side missing from the winners lookup in the four cells (CALIBRATION RESEARCHER_IDENTITY, CALIBRATION WORK_RESOLUTION, HELD_OUT RESEARCHER_IDENTITY, HELD_OUT WORK_RESOLUTION), which are 144, 25, 57 and 7 missing SIDES (`endpointNotInWorksByReason`; the only reason present in those four sections is `recordNotInLookup`), and one evaluable pair in total across the four winners cells (CALIBRATION RESEARCHER_IDENTITY). In that cell, all-source lookup identifies 81 collapsed pairs. Those same pairs are included in the 113 pairs missing at least one side in winners mode, where the collapsed count is zero. These counts describe overlapping sets across lookup modes and must not be added. The all-source cells are not given here as rates, because the labelled pairs in the labels file (`batch-labels-reviewed.csv`) are not a population sample, and a rate from them is not a validated estimate. The evaluable counts are stated as counts (winners CALIBRATION RESEARCHER_IDENTITY 1 evaluable pair, 1/1; all-source CALIBRATION WORK_RESOLUTION 5 evaluable pairs, 4/5; all-source HELD_OUT WORK_RESOLUTION 2 evaluable pairs, 2/2). For reference only, the all-source COUNTS (scratch report `recall-final-tree/with/candidate-recall-report.json`, sha256 `616b1acc731079f086e0f574af4b0b5176839e2ff23318e1f596af0fbc257e83`; these are counts, not rates) are: CALIBRATION RESEARCHER_IDENTITY 25 of 33; CALIBRATION WORK_RESOLUTION 4 of 5; HELD_OUT RESEARCHER_IDENTITY 7 of 7; HELD_OUT WORK_RESOLUTION 2 of 2. No git baseline exists for this module's content, which is untracked in git except two 0-byte placeholders (`modules/entity-resolution/src/main/scala/.gitkeep` and `modules/entity-resolution/src/test/scala/.gitkeep`, tracked by commit e745c6b), so the default is not compared with an earlier build. The
report states `lookupSource` (`winners` or `allSource`), `inputs.allSourceWorks` (path and sha256, null when not
given), `endpointNotInWorks` (the number of PAIRS with at least one side that has no Phase 4 ID, for one of four reasons: `refUnparseable`, `recordNotInLookup`, `noPosition` or `positionOutOfRange`),
`endpointNotInWorksByReason` (the missing SIDES by reason) and `endpointNotInWorksPairs` (the pairs, capped at 100),
and `goldMatchPairsNotInQueue` (labelled MATCH pairs with no queue entry; they are counted in `goldMatchPairs` and
in no other count), and `recalledByBlockType` (per section and task: block-type MEMBERSHIPS among the recalled pairs; a recalled pair counts once under each distinct block type of its `MatchCandidate`s; this is NOT a pair count, and the values do not sum to `recalled`). The option does not change the labels, the split or any threshold. The candidate-recall figures in this README (see the `candidate-recall` paragraph above) are counts on the labelled pairs in the labels file (`batch-labels-reviewed.csv`), numerator and denominator; no population or validated rate is claimed. The labeler's signed provenance attests to reviewer and review time for the evaluated file. Reviewer authenticity and supporting evidence for the 39 retained flagged labels remain pending (see provenance item (1) above). The tests use obviously synthetic `TEST-ONLY` labels generated into temporary directories.


### H2, H3, H4, H5

H2: `blocking/CjkNameKeys.scala` (pure function, bounds in code) and the separate hooks
`eval/CandidateRecall` and `eval/ClassificationRecall`. Hadoop (`hadoop-engineer`, P5-WO-04) holds its own
copy of the policy (`modules/hadoop/.../CjkNameKeys.scala`); this module does not depend on it. The two copies
are tied only by the golden vectors in `golden/cjk-name-keys-golden-1.jsonl` (data: input as UTF-16 hex,
expected keys, reason; regenerated by `GoldenVectorsGen`, drift-checked here); a Hadoop test can load the same
file by repository path, and the Hadoop-side parity test file exists (`modules/hadoop/src/test/scala/org/scholarchain/hadoop/CjkGoldenParitySpec.scala`; owner test: hadoop-engineer's parity spec, `CjkGoldenParitySpec`). AUTHOR-REPORTED, not evidenced in this README pass: the claim that it passes against all 27 vectors, with 28 tests, is the author's report; no test output is recorded here and this pass did not run it. Changing the golden file is a deliberate change that must be made on both sides (this module's `GoldenVectorsSpec` and the Hadoop `CjkGoldenParitySpec`). H3: positions are one-based, ordinals zero-based, converted only through core `AuthorPosition`.
H4: `coauthor-pair-candidate-v1` is refused. H5: mention IDs are source-qualified (`dblp:`, `crossref:`,
`openalex:` source-record work IDs); a shared work or position is evidence, never proof.

### LLM adjudication

Interface plus strict JSON schema; accept/reject/abstain; IDs and evidence must be the candidate's; size,
call and time bounds; malformed or unavailable means UNRESOLVED stays; an authoritative conflict is never
sent. Cache key = canonical input hash + prompt, model and policy version; failures are not cached. Only
deterministic local doubles ship. Doubles do not demonstrate model accuracy. Real-model metrics: NOT RUN.

### Known limits recorded in review round 4

- R4-5: `RI-D2` applies to names in `NameScript.LATIN`, which covers Latin, Greek and Cyrillic. A Latin and a Cyrillic name that share no token are hard-rejected by `RI-D2` (the Kravets case); superseded by the 2026-11-06 decision below (RI-D2 now fires only for same-script pairs; guard scope extended to all scripts in `er-resolve/4`).
- R4-6 (fixed): before `id-rules/2`, a record that carried both an arXiv DOI and a publisher DOI was flagged self-inconsistent before the preprint exception applied, so it CONFLICTed on DOI with everything, even an identical twin. No input ever carried two DOIs per record. **Fixed by `id-rules/2` (`er-resolve/3`):** one arXiv-preprint DOI plus one publisher DOI on a record is no longer self-inconsistent; see "Review decisions of 2026-11-06 (part A)".
- Evaluation coverage, unresolved and conflict rates: in `overall` the denominator includes labelled pairs with no decision (overflow, invalid, absent); in `byPath` it is the pairs with a decision on that path (R4-4).

### Current review-queue file hashes (sha256; checked 2026-11-10 with `shasum -a 256` against the files in the working tree, untracked in git at the time of the check)

After P5-WO-ADOPT-RULE2 (see "Adopted rule-2 queue"). Until 2026-11-10 `review-queue/` held the rule-1 files that
are now under `review-queue-rule1/`.

| File under `review-queue/` | sha256 |
|---|---|
| review-queue.jsonl (rule 2, 651 pairs) | 33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e |
| review-queue-manifest.json | cbf280b0602a3e5c3df21250d017eff8c8e64be0ecbe8d8acd5d20d55b122024 |
| review-sheet.csv | 365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357 |
| review-queue-synthetic-excluded.jsonl | 2e40230bedc10597b2c5aa1b58ab2bc5e805eb73c7f5c1a467953190f00f5c6f |
| labels-template.csv | d7500ced8a7aa867882ad5069a2548dd2371a33619dac894b3222642a08f5cdc (empty) |
| batch-manifest.json | 80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e (unchanged; binds the rule-1 queue) |
| batch-labeling-sheet.csv | 4dc682daa709b40c05645a1165d9d0fd136c3a6b68692c413c3224dd4d5371d0 (unchanged) |
| batch-labels-template.csv | 5678da85103ba2aad81fc98a3871be79db00adf6bcfbe1ab63fe45fd903f39be (unchanged, empty) |
| batch-labels-reviewed.csv | 14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c (unchanged; signed) |
| regeneration-log.jsonl | 04b45feb64ab261a59e1e2fc7f4d5e42dd9a9b695c3cdb72df21af3249f23645 (unchanged) |

| File under `review-queue-rule1/` | sha256 |
|---|---|
| review-queue.jsonl (rule 1, 568 pairs) | 07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3 |
| review-queue-manifest.json | 092b1bff0804b127e9ceb223c73dcd7d377aa005e8a2188b5531627b52b6c439 |
| review-sheet.csv | ab81f1539c27a846e751aa21733e4f9c55c9ce1e0962076f482b5b1df57e006f |
| review-queue-synthetic-excluded.jsonl | 72e66961464c9b86f2888a116255c7e7b6e246e1dedbc41ed12b4e80d37a80db |
| labels-template.csv | 5b4352d27b9d0ce98810fe1bdc75767be888f8be59c6bbdd40f5e896aa6cd6f8 (empty) |

### Review decisions of 2026-11-06 (part A) (AUTHOR-REPORTED, record `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`, not verified against the record in this README)

- **DOI handling (`id-rules/2`, `er-resolve/3`).** One record may carry one arXiv-preprint DOI (`10.48550/arxiv.*`) plus one publisher DOI (fixes R4-6: it is no longer self-inconsistent); two non-preprint DOIs, or two different preprint DOIs, on one record are. Between records: a shared DOI agrees; preprint vs publisher DOI gives no verdict; two different publisher DOIs (or two different preprint DOIs) CONFLICT. One helper (`IdRules.doiSelfInconsistent` / `doiClash`) serves the pair rules, the self-consistency check and the clusterer, so a pair accepted pairwise is not later refused as a chain conflict for the same reason. **CONFLICT on different publisher DOIs is an automated, conservative outcome, not a claim of different works**; the evaluation counts CONFLICT as abstention/conflict, never as a predicted NON_MATCH (tested). Core's `CanonicalLink` validator already allows one preprint plus one other DOI per link; no core change is needed.
- **RI-D2 (name hard reject)** now fires only when both names are alphabetic and written in the same single script (Latin with Latin, Greek with Greek, Cyrillic with Cyrillic). A cross-script pair (Latin vs Greek vs Cyrillic, or a mixed-script name) is never rejected by script difference alone; with no other rule and no independent evidence it stays UNRESOLVED (a would-be probabilistic REJECT is held at UNRESOLVED with reason `CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE`, recorded on the deterministic path with rule `RI-GUARD-CROSS-SCRIPT`, because the core contract needs a PROBABILISTIC UNRESOLVED score strictly inside the band). Existing rules (shared identifier, same record/position, ORCID) decide as before. No special case for any person. The former Kravets `CLUSTER_CANNOT_LINK:RI-D2` refusal no longer arises from script difference alone (test in `ResolverRepairSpec`).
- **RI-D3 is kept as it is: provisional, accuracy unestablished** (it accepts same work, same position, equal author count, equal surname and compatible given names; no accuracy has been measured).
- **TEST-ONLY reviewers** can never enter the real gold set (see Labeling instructions above).
- Superseded expectations replaced in tests, not weakened: `id-rules/1` text, the fixture reviewer accepted by form, UNSURE left out of the split.

### Acknowledged limitations of the local evaluation (human decisions, 2026-11-06) (AUTHOR-REPORTED, record `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`, not verified against the record in this README)

These are the human's acknowledged decisions, also part of the known limits above:

1. Canonical IDs are run-scoped (and a colliding external-ID cluster gets a run-scoped min-member ID).
2. The label guard of `queue` / `freeze-batch` is best effort (name, location and header based).
3. Reviewer authenticity is a manual check (the validator checks form; `evaluate` lists the reviewers).
4. Cross-record bridge review flags (`CLUSTER_SAME_WORK_MULTI_POSITION`, `CLUSTER_CANNOT_LINK:<kind>`, `CLUSTER_NEGATIVE_EDGE`) are review items, not refusals. Since `er-resolve/10` (Phase 11, P11-R1-12) a `CLUSTER_NEGATIVE_EDGE` cluster is also flagged on its links (`uncertainty` `CLUSTER_CONTAINS_REJECTED_PAIR`, see "Cluster rejected-pair flag"); it is still not split.
5. Measured scale limit: 30,000 pairs (60,000 mentions) resolved in 6.2 s on one machine; 100,000 pairs, 200,000 items and memory are NOT measured.
6. Phase 6 must consume `CanonicalLink`s (never ACCEPTED decisions: accepted pairs can have endpoints in different canonical entities) and must retain the review flags.
7. Real-model (LLM) metrics are NOT RUN; only deterministic doubles exist.

### Cross-script guard scope (HISTORICAL, SUPERSEDED IN FULL by `er-resolve/7`; kept for the version history of `er-resolve/4` and `er-resolve/5`)

**SUPERSEDED.** Everything in this section describing the guard scope is history. The current text is "Round 15 changes" (`er-resolve/7`, H3 decided, option b) below: script sets are computed on the NFKC-cleaned name (`Normalizer.clean`, since `er-resolve/5`, not on the raw name), a name with no classifiable script is guarded as `UNKNOWN_SCRIPT`, and a model verdict is never independent evidence for a guarded pair. Where a sentence below disagrees with "Round 15 changes", "Round 15 changes" is right.

Human decision 6: cross-script spelling alone must not hard-reject; uncertain transliteration stays unresolved. Until `er-resolve/3` the guard knew only the Latin/Greek/Cyrillic class, so a low-score pair of a Han, Kana, Hangul, Arabic, Hebrew, Thai or Devanagari name against a Latin name could still be REJECTED by the score. From `er-resolve/4` a pair whose two names are in different script classes is never REJECTED by score or name similarity: it is held UNRESOLVED (reason `CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE`, rule `RI-GUARD-CROSS-SCRIPT`, deterministic path, the withheld REJECT as shadow outcome) unless an exact identifier or another rule decides, as before. Script classes (as of `er-resolve/4`): Latin, Greek and Cyrillic names are one alphabetic class only when both names use exactly one and the same script (unchanged); every other script is its own class, compared by the set of letter scripts of each name (the raw name in `er-resolve/4`; the NFKC-cleaned name since `er-resolve/5`) (so Han vs Hangul, or Han vs Cyrillic, is cross-script; Han vs Han is not; a name with no letters is never cross-script [superseded: since `er-resolve/7` a name with no classifiable script IS guarded, `UNKNOWN_SCRIPT`]). The WORK task has no names, so nothing changes there. Tests: `Round9ScriptSpec` (11 cross-script cases in both orders, an ORCID control and two same-script controls). The scope question (H3) is decided (option b, `er-resolve/7`, "Round 15 changes"). Same-script non-alphabetic pairs (Han vs Han) are NOT guarded and may still be REJECTED by score (pinned in `Round9ScriptSpec`: `山田 太郎` vs `鈴木 次郎`, low score, REJECTED on the PROBABILISTIC path, both orders). A mixed Han+Latin name against a Han name has letter-script sets {Han, Latin} and {Han}, so it IS cross-script and is held UNRESOLVED (pinned, both orders).

Version/run-id change on the working-tree review queue (untracked in git at the time of the check) (`ResolveCli` default input, run twice, identical): old `run-37825dcbe2a20812dada7c7b9667beaf` (`er-resolve/3`) -> new `run-2acd2a379dc58250e2380a4400350489` (`er-resolve/4`), manifest `sha256:011f3690e82759f5328acd87292c75112cacab4c3da146f5236b3a10a45814c2`; counts unchanged (researcher accepted 369 / rejected 8 / unresolved 76 / conflict 4; WORK accepted 104 / conflict 7), because the queue holds no CJK/Arabic-vs-Latin pair that scored at or below reject. The policy files are unchanged (the rule is code, as for RI-D2 before), so the policy versions stay `/2`. The Phase 4 intake run id changed with this bump: the `er-resolve/3` value `run-2986e59e...` is superseded by `run-037ac26881fc2792f959867f9ed7ca7d` (`er-resolve/4`, manifest `sha256:13e48139...b44e69`, measured below; counts unchanged).

#### Round 10 changes (`er-resolve/5`, review round 8 findings F1 to F6, F10, F11)

- **F1: a guarded pair never goes to the LLM stage** (round 11 extends this to every cross-script pair that no identifier or rule decided, see "Round 11 changes"). A decision held by `RI-GUARD-CROSS-SCRIPT` (`PairResult.crossScriptGuarded`) is skipped by the adjudication stage whatever the adjudicator: before this change `--adjudicator double:threshold --llm-policy-override` could turn it into an `LLM_ADJUDICATED` REJECTED on the score alone (red test: obtained REJECTED, expected UNRESOLVED), contradicting human decision 6 ("uncertain transliteration stays unresolved"). Per task the manifest counters now carry `crossScriptGuarded` (all guarded decisions) and `crossScriptGuardSkippedLlm` (guarded decisions that would have been offered to an adjudicator, 0 when none runs), and `adjudication/adjudications.jsonl` gets a `SKIPPED` record with code `CROSS_SCRIPT_GUARD_NO_LLM` for each, with no adjudicator call (test: `double:threshold`, a guarded pair stays UNRESOLVED, the double gets 0 calls). **A model verdict never counts as independent evidence for such a pair (H3 decided, `er-resolve/7`).**
- **F2: audit shadow.** The identifier-free shadow outcome used for an exact-identifier decision applies the same guard, so an ORCID-accepted CJK-vs-Latin pair with a low masked score has shadow UNRESOLVED and raises no `EVIDENCE_DISAGREEMENT`. A same-script pair with the same evidence still disagrees (control).
- **F3:** `ResearcherRules.letterScripts` works on `Normalizer.clean(raw)` (NFKC), as `NameParser` does, so mathematical alphanumerics or fullwidth Latin are Latin, not Common, and a Latin-vs-Latin pair using them is not held as cross-script.
- **F5:** the evaluation report (`er-evaluation/2`) keeps `byPath` unchanged (guarded decisions are recorded on `DETERMINISTIC_BIBLIOGRAPHIC`, a core-contract constraint, no contract change) and adds, per partition and task, `crossScriptGuardHeld` (the guarded decisions as a stratum) and `byPathExcludingCrossScriptGuard` (the per-path view without them). The working-tree queue (untracked in git at the time of the check) holds no guarded decision; the test mutates a COPY of the queue in a temporary directory.
- **F6:** `counts.pairsInSplit` is every assigned pair including UNSURE (equals `labelCounts.totalReviewed`); `counts.decisivePairsInSplit` is the MATCH + NON_MATCH count.
- **F10:** the manifest `knownLimits` text no longer says "pending human confirmation H3" (that status is stated here only), so deciding H3 later does not by itself change run bytes; a change of the guard behaviour would be a new version.
- **F11:** the initial detection in `ResearcherFeatures.initialsAgreement` counts code points and compares first code points, consistent with `NameParser.givenIsInitialOnly` (a one-code-point astral Han given name is an initial; two astral characters sharing a high surrogate are not a matching initial).

Version/run-id change (`ResolveCli` default input, run twice, `diff -r` identical, counts unchanged: researcher accepted 369 / rejected 8 / unresolved 76 / conflict 4, 94 review items; WORK accepted 104 / conflict 7): old `run-2acd2a379dc58250e2380a4400350489` (`er-resolve/4`) -> new `run-89ca96992481b63b08d29e209feb4112` (`er-resolve/5`), manifest `sha256:a71da0cada4e34cfc955eeb75533289313cdf66b2c7cf759ceaed2dfdc9096f2`. Phase 4 intake fixture (repository-relative paths, run twice, identical, counts unchanged): old `run-037ac26881fc2792f959867f9ed7ca7d` -> new `run-726e19ba14e028fd62c6401e1e3a7bef`, manifest `sha256:30ba58071210ee1c54699679d9e125bb488a697a16fd9f067f28a17ee2572ba4`. Both inputs contain no guarded decision (`crossScriptGuarded` = 0 for both tasks). The `review-queue/` files are unchanged (hashes as in "Current review-queue file hashes" below); not checked against a committed baseline: review-queue/ is untracked in git.

#### Round 11 changes (`er-resolve/6`, review round 9 findings R9-1 to R9-6)

- **R9-2: no cross-script pair that nothing decided goes to the LLM stage (human decision 6; H3 remains for the human).** Round 10 skipped only pairs held by `RI-GUARD-CROSS-SCRIPT` (score at or below reject). A cross-script pair with a score strictly INSIDE the unresolved band is PROBABILISTIC UNRESOLVED, not guarded, and `--adjudicator double:threshold --llm-policy-override` (reject at or below 0.4) could turn one with a score in (0.30, 0.40] into `LLM_ADJUDICATED` REJECTED on the score alone (red test: the double got 1 call). Now `PairResult.crossScriptInBand` marks such a pair (cross-script, no exact-identifier verdict, no deterministic rule, outcome UNRESOLVED, not guarded); the adjudication stage skips it with the same `SKIPPED` / `CROSS_SCRIPT_GUARD_NO_LLM` record and no adjudicator call, and its decision is unchanged (UNRESOLVED, PROBABILISTIC). New per-task manifest counters: `crossScriptInBand` (all such pairs) and `crossScriptInBandSkippedLlm` (those that would have been offered to an adjudicator); `crossScriptGuarded` and `crossScriptGuardSkippedLlm` keep their meaning (guarded decisions only). The manifest `knownLimits` text now says exactly this and derives its version from `CodeVersion`. Test: `Round11Spec` (an in-band Han-vs-Latin pair, `double:threshold`, 0 provider calls, stays UNRESOLVED; counters; a same-script in-band control still reaches the adjudicator). The working-tree review queue (untracked in git at the time of the check) contains exactly one such in-band cross-script pair (`crossScriptInBand` = 1, no adjudicator in the default run, so no decision changes).
- **R9-3: evaluation is bound to the run's policy calibration.** The run manifest policy entries now carry `calibration` (`status`, and for a CALIBRATED policy `partition`, `labelsSha256`, `splitManifestSha256`). `evaluate` reports, per task, `policyCalibration` (status, recorded binding, evaluated labels and split hashes, `bindingMatchesInputs`, `invalidReason`) and `heldOutValid`; each HELD_OUT section carries `valid` and `invalidReason`; `warnings` lists the problems and the command prints each to stderr. A CALIBRATED policy whose `labelsSha256` or `splitManifestSha256` differs from the evaluated labels / split, or whose binding is not recorded, makes the HELD_OUT numbers of that task INVALID (a policy calibrated on another split may have seen these pairs). (Superseded in `er-evaluation/4`: an invalid binding is refused by default, see "Round 15 changes".) `candidate-recall` accepts an optional `--run-dir` and writes the same `policyCalibration` / `heldOutValid` keys. Both policy files are still `UNCALIBRATED`, so today every run reports `bindingMatchesInputs` true with status `UNCALIBRATED`. Tests: `Round11ReviewSpec` (a fabricated copy of a run directory in a temporary directory with a CALIBRATED policy bound to the right split, another split, other labels and no binding).
- **R9-4: the split is bound to the frozen batch.** `freeze-split --batch-manifest FILE` records `batchManifestSha256` (sha256 of the file bytes) in the split manifest (absent when not supplied; `entity-work-grouped-split/3`, assignments unchanged). `validate-labels --batch-manifest FILE` and `evaluate --batch-manifest FILE` report the labelled pairs that are outside the batch (`labelledPairsOutsideBatch`, listed up to 100 in the report); this is report-only. `evaluate` refuses (exit 1, hard error, nothing written) a supplied batch manifest whose hash differs from the `batchManifestSha256` the split recorded. The exception is a split frozen WITHOUT a batch manifest (no recorded hash): there is nothing to compare, so no hash-mismatch error arises; a batch manifest supplied then makes the binding INVALID (`er-evaluation/4`: refused by default, diagnostic `evaluation-report.INVALID.json` with `--allow-invalid-held-out`, exit 3; see "HELD_OUT refusal"). `evaluate` always writes a `batchBinding` section (`recordedBatchManifestSha256`, `batchManifestSupplied`, `suppliedBatchManifestMatches`, `suppliedBatchQueueMatchesQueue`, `labelledPairsOutsideBatch`, `outsideBatchPairIds`).
- **R9-5: `QueueIO.read` is strict.** `synthetic` and `countsTowardTarget` must be booleans, `categories` and `groupKeys` arrays of strings; a missing or mistyped field fails the read with `queue line N: key 'K' must be ...` instead of defaulting (a missing `groupKeys` made a pair its own split component). The working-tree queue (untracked in git at the time of the check) reads unchanged.
- **R9-6:** the stale `id-rules/1` header comment in `IdRules.scala` now points to the `Version` constant (`id-rules/2`); the `knownLimits` guard text derives `er-resolve/N` from `CodeVersion`; the `Evaluation.scala` "no clock" wording says that the report is a pure function of its inputs while the command line validates `reviewedAt` against the current time.
- **R9-1 (module part):** the directory streams in `EvaluateCli.runFiles`, `Outputs.write` and `QueueBuilder.run` are closed (`Using`); the two `try/finally` stream closes in `QueueGuard` were already correct. No output change.

Persisted bytes change (counters and `policies.*.calibration` in every run manifest), so `er-resolve/5` became `er-resolve/6`. Old / new `ResolveCli` run ids (run twice each, `diff -r` identical): review queue `run-89ca96992481b63b08d29e209feb4112` -> `run-d6c20e8fc15fd6643b130a7d6dfc146f` (manifest sha256 `df18d1585b95d1f593c18c47f125cac7b6a17b4e7b4ee4b27709572b839039f3` as a file); Phase 4 fixture (repository-relative paths) `run-726e19ba14e028fd62c6401e1e3a7bef` -> `run-f59ffeb2fea5b5ff70cfdb22cc4db35b` (manifest file sha256 `44d06b830a2712e9e269babe56b10fbba3b834694bede979d1729bc9abe971b8`). Counts unchanged: review queue researcher accepted 369 / rejected 8 / unresolved 76 / conflict 4, WORK accepted 104 / conflict 7; Phase 4 fixture researcher accepted 1 / rejected 2 / unresolved 43 / invalid 49, WORK conflict 36 / invalid 2. The `review-queue/` files are unchanged; not checked against a committed baseline: review-queue/ is untracked in git.

#### Round 15 changes (`er-resolve/7`, `er-evaluation/4`, `er-candidate-recall/3`; P5-WO-09, human decisions of 2026-11-06)

**Cross-script safety guard, option (b).** The guard covers ALL supported scripts, mixed-script names and names of unknown script. Script difference alone never forces a rejection, and a score alone never accepts a guarded pair. Rule table (RESEARCHER_IDENTITY; `ResearcherRules.scriptGuard`, `Engine`):

| Input class | Outcome |
|---|---|
| Authoritative identifier CONFLICT (for example two different valid ORCIDs), any script | CONFLICT (`EXACT_IDENTIFIER`); takes precedence over everything |
| Not guarded, exact identifier AGREE (see the qualifying list) | ACCEPTED (`EXACT_IDENTIFIER`) |
| Guarded, exact identifier AGREE with no conflict | ACCEPTED (`EXACT_IDENTIFIER`): the only way a guarded pair is accepted |
| Guarded, RI-D1 (distinct positions of one source record) or RI-D4 (different DBLP homonym suffixes) | REJECTED (structural rules, not name evidence; not held). Whether RI-D1/RI-D4 should reject guarded pairs is OPEN for a human decision |
| Guarded, RI-D3 (same DOI, same position, compatible names) or RI-D5 | UNRESOLVED, `RI-GUARD-CROSS-SCRIPT`, withheld rule recorded (`guard.withheld=ACCEPTED(RI-D3)`); a shared work DOI and an equal author position are not researcher identity |
| Guarded, no rule, score at or above accept or at or below reject | UNRESOLVED on the DETERMINISTIC path (`RI-GUARD-CROSS-SCRIPT`, reason `CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE` + `GUARD_<class>`), withheld outcome in the shadow outcome |
| Guarded, no rule, score strictly inside the band | UNRESOLVED on the PROBABILISTIC path (as before; counter `crossScriptInBand`) |
| Guarded, UNRESOLVED, LLM stage | never offered to an adjudicator (`SKIPPED` / `CROSS_SCRIPT_GUARD_NO_LLM`); a model verdict is not independent evidence and cannot turn a guarded UNRESOLVED into ACCEPTED or REJECTED, whatever the adjudicator and with `--llm-policy-override` |
| Not guarded | scored, rules and LLM stage exactly as before (Han vs Han and Han+Latin vs Han+Latin are not guarded) |

Guard classes (`ScriptGuard`): `DIFFERENT_SCRIPT_SETS` (the sets of classifiable letter scripts of the two NFKC-cleaned names differ: Latin vs Han, Han vs Kana, Han+Latin vs Han, Han+Latin vs Latin); `MIXED_ALPHABETIC_SCRIPT` (both names alphabetic and one set holds several scripts, for example Latin+Cyrillic homoglyphs; kept from `er-resolve/3`); `UNKNOWN_SCRIPT` (a name with no classifiable script: digits, symbols, emoji, unassigned, only Common or Inherited letters). `Common`, `Inherited` and `Unknown` letters are not scripts (`effectiveScripts`), so the Katakana prolonged sound mark no longer makes a Katakana name differ from another Katakana name. The scripts are computed on the cleaned name for the guard and for `RI-D2` (finding F3, consistent).

**Qualifying identifiers (exact list).** For a RESEARCHER_IDENTITY pair, only an AGREEMENT of one of the exact researcher identifiers the code already compares (`IdRules`, namespace RESEARCHER_IDENTITY, AUTHORITATIVE): (1) ORCID, checksum-valid (an ORCID that fails its checksum is an invalid identifier and is never compared); (2) OpenAlex author id; (3) Semantic Scholar author id. Nothing was added. A WORK identifier (DOI, arXiv, OpenAlex work id, ...) is never researcher evidence; a shared work DOI and an equal author position are not (RI-D3 never accepts a guarded pair).

**Work pairs.** The guard applies to the names of RESEARCHER_IDENTITY mentions only. The WORK task is not script-guarded: work titles and author lists are compared by `title.similarity`, `author.overlap` and the WORK rules (WK-D1, WK-D2) whatever their script, and a work pair is decided by work identifiers, those rules and the score. That is a limit, not a decision that cross-script work titles are safe; no work-title script guard was invented.

**Counters and manifest.** New per-task counter `crossScriptGuardWithheldAccept` (guarded decisions whose withheld outcome was ACCEPTED, by score or by RI-D3/RI-D5). `crossScriptGuarded` now counts every guarded decision held on the deterministic path (withheld ACCEPT or REJECT); `crossScriptInBand`, `crossScriptGuardSkippedLlm` and `crossScriptInBandSkippedLlm` keep their meaning. Decision `rulesFired` of a guarded decision adds `guard.class=<class>` and `guard.withheld=<OUTCOME>(<rule or score>)`; `reasonCodes` adds `GUARD_<class>`. The persisted `knownLimits` states the scope, the qualifying identifiers and that no accuracy is established; the wording "pending human confirmation H3" is gone. `Resolver.CodeVersion` was `er-resolve/7` at the time of this round (historical; the current value is in the "Versions" table, `resolver / clustering` row). The working-tree review queue (untracked in git at the time of the check) and the working-tree Phase 4 fixture (untracked in git at the time of the check) contain no guarded decision (`crossScriptGuarded` 0, `crossScriptGuardWithheldAccept` 0; the queue has one in-band cross-script pair), so their counts are unchanged (queue: researcher accepted 369 / rejected 8 / unresolved 76 / conflict 4, WORK accepted 104 / conflict 7; Phase 4 fixture: researcher accepted 1 / rejected 2 / unresolved 43 / invalid 49, WORK conflict 36 / invalid 2); the run ids change with the version (measured 2026-11-06 into a scratch directory, run twice, `diff -r` identical: review queue `run-75d4f9e2896b1b91f330b5a56f6d3804`, manifest sha256 `c21772155fad01fb8e8fc1eaebc33581061e771cf7c02e9d2ab70ea0d6e2bbf4`; Phase 4 fixture `run-be0dc2aa21e8e8ea2830a16bb2143d2d`, manifest sha256 `3a912a40829d2e35ceb13ae1fad172838a5ec5a5425a89af54581a54bbdce061`). The policy JSON files are unchanged (the guard is code).

**Review findings folded in.** F2 audit shadow: the identifier-free shadow outcome applies the same guard to ACCEPT as well as REJECT (a guarded pair's shadow is UNRESOLVED, so an ORCID-accepted cross-script pair raises no `EVIDENCE_DISAGREEMENT`); F3 script sets from the NFKC-cleaned name and on a single definition; F5 `RI-GUARD-CROSS-SCRIPT` is broken out of the per-path metrics as `crossScriptGuardHeld` / `byPathExcludingCrossScriptGuard` (already present since `er-evaluation/2`; a guarded pair inside the band is a PROBABILISTIC decision and stays in `byPath`, counted by `crossScriptInBand`); F6 `counts.pairsInSplit` (every assigned pair incl. UNSURE) and `counts.decisivePairsInSplit`; F11 code-point initials in `Features.scala` (already code points since `er-resolve/5`; pinned by `Round10Spec`).

**HELD_OUT refusal (`er-evaluation/4`, `er-candidate-recall/3`).** When the HELD_OUT binding is not valid, `evaluate` REFUSES: exit 1, the reasons on stderr, nothing written (no overall, by-path, error-list or prediction artifact). Invalid means: the run manifest's policy status is missing or unknown; a CALIBRATED policy whose `labelsSha256` or `splitManifestSha256` differs from the evaluated labels or split, is not recorded, or whose recorded `partition` is not `CALIBRATION`; a recorded policy hash that is not the hash of the policy bundled with this build (or absent); a supplied `--batch-manifest` that binds another queue (`suppliedBatchQueueMatchesQueue = false`) or for a split that was frozen without a batch manifest. `--allow-invalid-held-out` is the only way to get output in that case: the files are named `evaluation-report.INVALID.json` and `predictions.INVALID.jsonl` (never the ordinary names), the report has `status = INVALID` and `invalidReasons`, every metrics node (overall, each by-path stratum, guard breakouts, error lists) and every section carries the same fields, every `predictions.INVALID.jsonl` line (header included) carries `status = INVALID` and `invalidReasons`, and the exit code is 3. A valid report has `status = VALID` (report and every prediction line). `EvaluationTool.passesGate(report)` is the only gate predicate: INVALID, a missing `status`, a missing `heldOutValid` or one that is not the JSON boolean `true` (false, "false", 0, null, an array: P5-WO-14; an absent key fails since P5-WO-17, so a `candidate-recall` report made without `--run-dir` never passes the gate) and non-empty `invalidReasons` all fail. `candidate-recall --run-dir` follows the same rule (`candidate-recall-report.INVALID.json`, exit 3). With a valid binding the flag changes nothing.

Limits of the binding check, on purpose: it compares RECORDED metadata (the run manifest is a file; a forged manifest that records the right hashes passes; the check catches mistakes, not tampering); the policy is re-hashed against the policy bundled with THIS build, not against the policy file the run actually used; `calibration.splitManifestSha256` is compared with the split manifest's `manifestSha256` field (the body hash `SplitDesign.verify` recomputes), not the hash of the split manifest file bytes; numbers a CALIBRATED policy records under CALIBRATION are in-sample, never an accuracy estimate; an UNCALIBRATED policy has no calibration to bind, so only the re-hash applies. No accuracy is established by any of this.

**Remaining LOW findings.** `freeze-split --batch-manifest` refuses (exit 2, nothing written) a batch manifest whose `queueSha256` is not the queue's; every command line (`ReviewCli` commands, `evaluate`, `candidate-recall`, `ResolveCli`) treats a flag without its value, an unknown flag and a stray argument as a usage error (exit 2) instead of ignoring them; a wrong-typed `batchManifestSha256`, `splitVersion` or assignment field in a re-hashed split manifest is a clean error (exit 1), not an uncaught exception; `check-split` reports an unreadable split manifest as a clean error.

Tests: `GuardOptionBSpec` (the guard table, script matrix, mixed and unknown scripts, identifiers, RI-D3, LLM doubles, determinism and symmetry, counters, `knownLimits`), `HeldOutRefusalSpec`, `Round15ReviewSpec`. Updated for the new behavior: `Round11ReviewSpec` (four R9-3 tests: an invalid binding is refused, the diagnostic is read with `--allow-invalid-held-out`).

### Phase 4 end-to-end intake (JSON lines)

Human decision: JSON-lines Phase 4 intake is accepted for this phase; native SequenceFile reading is deferred. The commands, from the Phase 4 job to the resolver (repository root; `<out>` and `<jsonl>` are new scratch directories; `<runId>` is printed by the first command):

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local --output-root <out> \
  --snapshot snapshot-2026-11-05 --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
sbt "hadoop/Test/runMain org.scholarchain.hadoop.Phase4JsonlExport \
  --run-dir <out>/snapshot-2026-11-05/<runId> --output <jsonl>"
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli \
  --phase4-works <jsonl>/selected-works.jsonl --phase4-match-candidates <jsonl>/match-candidates.jsonl \
  --phase4-pair-candidates <jsonl>/pair-candidates.jsonl --out-dir <resolution-output>"
```

HISTORICAL, SUPERSEDED: this paragraph describes an earlier measurement made on 2026-11-06 over the working-tree fixture (untracked in git at the time of the check) (the full export of run `run-b0a79192d40ed5333bdd078e11be8650`, `hadoop-blocking/2`; the fixture is `src/test/resources/phase4-sample/`): the `ResolveCli --phase4-*` run (under `er-resolve/4`, SUPERSEDED by `er-resolve/5` run `run-726e19ba14e028fd62c6401e1e3a7bef`, itself SUPERSEDED by `er-resolve/6` run `run-f59ffeb2fea5b5ff70cfdb22cc4db35b`, see "Round 10 changes" and "Round 11 changes"; re-measured 2026-11-06 with repository-relative fixture paths, `diff -r` of two runs identical) was `run-037ac26881fc2792f959867f9ed7ca7d` (historical, not the current fixture run), manifest `sha256:13e48139fb028828ed5c3df744a81761a93cb694d0d7dfe74b1b6109e0b44e69`. The later runs for the same fixture that this README names are `run-f59ffeb2fea5b5ff70cfdb22cc4db35b` (`er-resolve/6`, repository-relative fixture paths, see line 696) and `run-8f76b05d2a75aba19e888bfcce8d7cc1` (`er-resolve/8`, manifest sha256 `e5b21813b687a8f5bc1d0e7f0351cb93908fd5c354bfc04a60925f762803f7f2`, Round 12 changes, lines 874-875); the `er-resolve/8` run is the later of the two and is not the current resolver version; this README does not record a fixture run under `er-resolve/9` or under the current resolver version `er-resolve/10` (see "Versions"), so the current fixture run is not recorded in this README. The manifest hash depends on the fixture paths as passed: absolute paths give the same run id but a different manifest hash, so compare manifest hashes only for runs made with the same (repository-relative) paths. SUPERSEDED (`er-resolve/3`, not current): run `run-2986e59e5724de71549a338c0393bef4`, manifest `sha256:98185cf3b7d0370b3ea4cc51092dcac4efafef4b6b3999f1525f865eb470d3eb`. The counts are unchanged by the bump: RESEARCHER_IDENTITY input=95 accepted=1 rejected=2 unresolved=43 conflict=0 invalid=49; WORK input=38 accepted=0 rejected=0 unresolved=0 conflict=36 invalid=2; review items 79; the disposition invariant holds for both tasks and the 133 candidates are all accounted for. (The 36 WORK conflicts are different DOIs of the same normalized pair: an automated conservative outcome, not a claim of different works.) The test `Phase4IntakeSpec` (second class, "Phase 4 end-to-end intake") asserts the exit code, the invariants, the 133-candidate accounting and identical outputs on a repeat.

Versions changed on 2026-11-06: Phase 4 `hadoop-blocking/1` -> `hadoop-blocking/2` (every Phase 4 run id changes: old `run-c9388290e8065f09adda6c98c98a9af5`, new `run-b0a79192d40ed5333bdd078e11be8650` on the committed samples); this module `er-resolve/2` -> `er-resolve/3`, `id-rules/1` -> `id-rules/2`, policies `/1` -> `/2`, split `entity-work-grouped-split/1` -> `/2`. Review-queue path (`ResolveCli` default) run after the change: old `run-0f0da7774a5faee9d2f99aa67207c910` (manifest `sha256:e0a9bc0ac89b783f8ca8d7a23486702dc6e77623d4bc1210486b230d81933512`; researcher accepted 369 / rejected 9 / unresolved 75 / conflict 4, 95 review items) -> new `run-37825dcbe2a20812dada7c7b9667beaf` (manifest `sha256:ca0fff86e71b404bd369af8c9bf2d379c76392169cd6e048989c10694be6ee49`; researcher accepted 369 / rejected 8 / unresolved 76 / conflict 4, 94 review items; WORK unchanged: accepted 104, conflict 7), run twice, identical. The one pair that moved from REJECTED to UNRESOLVED is the cross-script (Latin vs Cyrillic) pair formerly rejected by RI-D2.

### Documentation boundary: queue-path quality is not Phase 4 recall

Quality measured on the review-queue path (pairs generated by this module's own rules R1, R1B, R2, W1, W2, ...) is **NOT** Phase 4 candidate-generation recall and must not be presented as such. Candidate-generation recall is measured only by the `candidate-recall` command against real Phase 4 `match-candidates` output, and it needs human labels. Phase 4 pairs cannot be evaluated against queue labels: their pair ids are `mc-v1:...` and the input hash differs from the queue's, so `evaluate` refuses such a run. The `candidateGeneration` block of the evaluation report only says whether a labelled MATCH pair reached the classifier.

#### P5-WO-17 (review round 11, module fixes; no version bump, valid-input output bytes unchanged)

- The split manifest `seed` and `calibrationPercent` must equal the frozen design (`SplitDesign.Seed`, 60); `check-split`, `evaluate` and `candidate-recall` refuse a self-consistent, re-hashed manifest recomputed for another seed or percentage.
- A truncated, non-JSON or wrong-typed run `manifest.json` (`runId`, `input.sha256`, `labelsRead` present and not the boolean `false`) is a clean refusal (exit 1, nothing written) in `evaluate` and `candidate-recall --run-dir`; since P5-WO-22 both tools share one check (`EvaluationTool.runManifestShape`). A `--run-dir` with no `manifest.json` is an unreadable input (exit 2) in both.
- `Resolver.runPairs` records a same-endpoint pair under another `pairId` as `DUPLICATE_PAIR` (the first pair id in sort order is kept). `Intake.readQueue` and `Phase4Intake` already dedupe; the guard covers a caller-supplied `ResolveInput.intake`.
- The module tests are `Wo17ReviewSpec` and `Wo17ResolverSpec`.

### Round 12 changes (P5-WO-26: review round 12 parts A and B; `er-resolve/8`, `phase4-intake/2`, `er-evaluation/5`, `er-candidate-recall/4`, `entity-work-grouped-split/4`)

Pinned human decisions are untouched: `ResearcherRules.StructuralRules`, RI-D1, RI-D4, the bridge cluster, the
qualifying-identifier list, RI-D3 provisional, and the reviewer-name restrictions (no override). The policy JSON
files and every file under `review-queue/` are described as byte-identical to before (their sha256 are unchanged). This is not checked against a committed baseline: the files are untracked in git, so no committed baseline exists, and this text does not re-verify the claim.

**Resolve side (part A).**

- A1: a queue coauthor prefix is compared with the position only when it fits an Int (`toIntOption`), so
  `99999999999. Bob` is a name, not an abort. No line may abort a run: every per-line failure (any non-fatal
  exception included) is an invalid-input record (`INVALID_LINE`).
- A2: two lines that name one endpoint id (mention id, or source-record work id) with DIFFERENT content (names,
  identifiers, affiliations, coauthors, work facts; `sourcePath` and `locator` do not count) are resolved
  deterministically: pairs are taken in (line, pair id) order, the first occurrence fixes an endpoint's content,
  and a later pair whose endpoint differs is refused whole with reason `CONFLICTING_ENDPOINT` (an endpoint of a
  refused pair fixes nothing). The manifest counts them in `intake.conflictingEndpointLines`; the refused line
  counts as `invalid` of its task, so the disposition invariant holds. The check runs for a queue and for a
  caller-supplied intake (`Intake.refuseConflictingEndpoints`, idempotent).
- A3: an `ordinal` that is present and is not an integer (string, fraction, boolean, array, object, out of Int
  range) is refused (`INVALID_ORDINAL`); absent or `null` still means "the position decides". A researcher side
  whose `work.workKey` is not `doi:` + the canonical work DOI is refused (`WORK_KEY_DOI_MISMATCH`); the key is NOT
  re-derived (a queue is never silently read with another key than it was written with, and `Phase4Intake`, which
  derives the key from the DOI, is consistent with this). The check applies only when the DOI is a valid DOI; with no
  DOI any key is accepted. All 914 researcher sides of the working-tree queue (untracked in git at the time of the check) satisfy it.
- A4: see "Resolve CLI flags" above. A5: every invalid record carries `file` (`queue`, `selected-works`,
  `match-candidates`, `pair-candidates`) and a line number WITHIN that file; `invalid-input.jsonl` has a `file`
  key. COUNTER DEFINITION (all intake paths): per task, `input` = valid pairs of that task + invalid records
  attributed to that task; a record with no task is `unattributedInvalid`. A bad `pair-candidates` line is an
  identity input only when `--phase4-include-coauthor-pairs` asks for the coauthor pairs: without it the record is
  reported unattributed (`asIntake`), with it it counts for RESEARCHER_IDENTITY (`asIntakeWithCoauthorPairs`). Identical
  duplicate work lines (equal after dropping `provenance.counters`, `outputPath`, `textHash`) are one record, like
  identical duplicate mention lines; lines that differ stay `AMBIGUOUS_WORK_ID`. Manifest `input.lines` =
  valid pairs + invalid records after intake (NOT a file line count; blank lines skipped); the manifest now
  carries `input.linesDefinition` and an `intake` block (valid pairs, invalid records, by reason,
  `conflictingEndpointLines`, the counter definition).
- A6: the provenance `ruleVersion` of every decision and canonical link is
  `<policy>+<features>+<id-rules>+<Resolver.CodeVersion>+<norm>+<cjk key>` (`DecisionBuilder.ruleVersionOf`), for
  example `researcher-identity-policy/2+features/1+id-rules/2+er-resolve/8+norm/1+name-keys-cjk/1`. The core contract
  only requires a non-blank `ruleVersion`, so `modules/core` needs no change. The decision ID is still a function
  of task, endpoints and policy version, so decision IDs are unchanged by a code bump; the run ID and the
  `ruleVersion` change.
- A7 (no scoring change): `ResearcherFeatures.nameSimilarity` (`features/Features.scala`) scores the flipped order
  from the FIRST argument only: the swapped term is `jaroWinkler(flip(a), b.looseFull) * orderPenalty`, where
  `flip(a)` is `a.surname` followed by `a.givenNames`, and the reverse call computes
  `jaroWinkler(flip(b), a.looseFull)`. The term is computed whenever both sides have given names (on the non-CJK
  branch; when either side has none it is 0), and the two strings it compares differ between the two orders, so it
  is not symmetric in general, WHATEVER THE TOKEN COUNT. (CORRECTED 2026-11-10, P5-WO-POST-ACCEPT-B, after the
  post-acceptance code review: an earlier version of this item scoped the asymmetry to names of three or more
  tokens; that was wrong.) The name score is `max(inOrder, swapped)`, so the asymmetry reaches the score only when
  the swapped term exceeds the in-order term in at least one order. An exact token swap (`Min Su` vs `Su Min`)
  scores `orderPenalty` in both orders; that is a special case, not symmetry. Examples pinned in `Round12ResolveSpec`:
  three tokens per side (`Kim Min Su` vs `Su Kim Min`) and two tokens per side (`Fangxin Liu` and `Fangzhou Liu`,
  each vs `Qi Liu`, the names of the two adopted-queue pairs below), all order-sensitive. The pipeline orders the two views by id, so the order
  is the arbitrary id order and the result is deterministic. Measured on the 457
  researcher pairs of the working-tree queue (untracked in git at the time of the check) (`Round12ResolveSpec`): 0 pairs differ in the name score and 0 pairs
  differ in the score outcome (ACCEPT / REJECT / UNRESOLVED) between the two orders, so no decision in the working-tree queue
  depends on it. That measurement was on the rule-1 queue, now `review-queue-rule1/`, and is still pinned there.
  RE-MEASURED 2026-11-10 (P5-WO-ADOPT-RULE2) on the 516 researcher pairs of the adopted rule-2 queue: 2 pairs differ in
  the name score, both new `R5` hard-negative candidates (`pair-59f95d9e46ea759fd9727e5f22e69782`, `Fangxin Liu` vs
  `Qi Liu 0017`; `pair-d6b926826513eb3dcefbf5a1b8314278`, `Fangzhou Liu 0005` vs `Qi Liu 0017`), and 0 pairs differ in
  the score outcome, so no decision in the adopted queue depends on the order either. Both pins are in `Round12ResolveSpec`.
  Why these two pairs are order-sensitive (closed 2026-11-10 by reading the code, P5-WO-POST-ACCEPT-B): both are
  two-token names with given names on both sides; the in-order term is the same in both orders (asserted in
  `Round12ResolveSpec` on the names without the DBLP suffix), so the name score differs because the swapped term
  wins `max(inOrder, swapped)` in at least one order; no token-count condition is involved. No scoring
  change was made: making the similarity symmetric is a scoring and feature-version change and goes to
  match-policy review.
- A8: policy parameters are range-checked at parse time (not truncated or clamped later): `orderPenalty` in (0, 1];
  `nameHardRejectBelow`, `titleHardRejectBelow` in [0, 1]; `minSharedCoauthors`, `minSharedCoauthorsCommonSurname`
  integers in [1, 1000]; `yearWindow` an integer in [1, 1000] (a fraction is refused, no silent `toInt`);
  `titleAcceptYearGap` an integer in [0, 1000]. Each weight is at most 1000 (so the sum, mean and score stay finite),
  an empty `weights` object is refused, a non-string `commonSurnames` element is an error, and `Similarity.round6`
  returns a non-finite value unchanged instead of throwing. The shipped files satisfy all of it.
- A9: `SafeJson` (`model/SafeJson.scala`) rejects JSON nested deeper than 100 levels or longer than a cap before the
  recursive parse (a `StackOverflowError` is not caught by `Try`). A queue line over 1 MiB (the longest line in the working-tree queue, untracked in git at the time of the check,
  has 7434 characters) is `TOO_LARGE`, a deeper one `NOT_JSON`; the Phase 4 files use the same guard; the review
  package reads queue, split, batch, run and candidate files through it.

**Review side (part B).**

- B1/B2: the exit-code table above; per-command flag sets (`ReviewCli.CommandFlags`); `check-split
  --batch-manifest` compares the batch hash with the split's recorded `batchManifestSha256`.
- B3: in an INVALID report EVERY JSON object under `results` and `calibrationThresholdSensitivity` (and under
  `results` of a candidate-recall report) carries `status = INVALID` and `invalidReasons`, including
  `candidateGeneration`, the by-path containers, the partition containers and the sensitivity rows. A consumer that
  iterates a container must skip its `status` and `invalidReasons` keys.
- B4: `labelCounts.perAdjudicationStatus` / `perAdjudicationStatusDecisive` and the split manifest's
  `countsByAdjudicationStatus`. DISPUTED rows currently count as decisive; nothing reads `adjudicationStatus`
  (human decision pending).
- B5: `SplitDesign.verify` regenerates the whole manifest body from the verified inputs and compares every field
  except `assignments` (checked on their own) and `manifestSha256`; the problem names the differing fields.
  `splitVersion` is regenerated as recorded (pinned: `splitVersion` "x" is accepted) and `batchManifestSha256` as
  recorded (the callers compare it with a supplied batch manifest).
- B6: see step 3 of "Commands". B7: see "Reviewer name rules". B8: `filledLabelFiles` also looks at `reviewer` and
  `reviewedAt`; `AtomicFiles.writeAll` (temp files, atomic moves, rollback of the moves already made, temp files
  removed); the regeneration log line is appended after the files are in place.
- B9: `evaluate` reads only the manifest, the decision files and the overflow / invalid-input records of the run
  directory, does not follow symbolic links, and refuses a run whose needed files total more than 256 MiB
  (`EvaluateCli.MaxRunBytes`); an invalid `--out-dir` / `--run-dir` string is exit 2; a deeply nested file is a clean
  refusal.
- B10: the F1 denominator is documented (`denominators.f1`) and each stratum lists `f1Denominators`: F1 uses
  precision (tp / (tp + fp)) and `recall` (tp / labelled MATCH pairs WITH a decision); pairs with no decision are not
  in it (`recallEndToEnd` includes them). The sensitivity table does not re-threshold an in-band cross-script row:
  `er-resolve/8` adds a `GUARD_<class>` reason code to such a decision (and `excludedCrossScriptInBand` counts them
  per task in the sensitivity table). A run made before `er-resolve/8` has no such code and its in-band rows
  cannot be told apart. On the working-tree queue (untracked in git at the time of the check) one CALIBRATION researcher row is excluded (62 scored instead of 63).
- B11: `candidate-recall` without `--run-dir` writes `candidate-recall-report.json` with `status = "UNBOUND"` (and
  `statusNote`; no `heldOutValid`), which never satisfies `passesGate`; with `--run-dir` the run manifest's
  `input.sha256` must equal the queue's, as for `evaluate` (a run of another input, for example a Phase 4 run,
  is refused with exit 1).
- B12: a non-zero number of ambiguous join keys (one pair id, several decisions) adds `warnings` and
  `ambiguousJoinPairs` to every HELD_OUT section; it does not invalidate. `missedPairIds` (cap 100) comes with
  `missedPairIdsTotal` and `missedPairIdsTruncated`.

**Version bumps.** `Resolver.CodeVersion` `er-resolve/7` -> `/8`; `Phase4Intake.Version` `phase4-intake/1` -> `/2`;
`EvaluationTool.Version` `er-evaluation/4` -> `/5`; `CandidateRecallTool.Version` `er-candidate-recall/3` -> `/4`, then `/4` -> `/5` (P5-WO-30, see the note below);
`SplitDesign.Version` `entity-work-grouped-split/3` -> `/4` (the manifest bytes change: new field). Unchanged:
`id-rules/2`, `features/1`, `norm/1`, `name-keys-cjk/1`, `labeling-batch/1`, `review-queue-rules/1`,
`er-review-tooling/1`, both policy versions. Split format, a separate item and not a tool identifier: `SplitDesign.Version` `entity-work-grouped-split/5` -> `/6` (P5-WO-42), with `SplitDesign.PreviousVersion` = `entity-work-grouped-split/5` (constant values: `review/Split.scala` lines 64-65). The `/6` header comment (`review/Split.scala` lines 54-57, a comment, not code) says "metadata and provenance ONLY" and "Seed, percentage, bucket function, component key and every assignment are UNCHANGED"; the field it adds is `labelValidatorVersion`. The changes made in /5 are not described in this item; see "Version history" in the split design section.

**`er-candidate-recall/5` (P5-WO-30, all-source change).** The report carries the top-level keys `lookupSource` (`winners` or `allSource`), `allSourceRecords` (null without `--all-source-works`) and `inputs.allSourceWorks` (path and sha256, null when not given), and, in every section, `endpointNotInWorksByReason`, `endpointNotInWorksPairs` and `goldMatchPairsNotInQueue`. Measured on 2026-11-09 (scratch evidence under the session scratchpad, not repository files; the settled `/5` reports are `recall-final-tree/with/candidate-recall-report.json` (all-source, sha256 `616b1acc731079f086e0f574af4b0b5176839e2ff23318e1f596af0fbc257e83`) and `recall-final-tree/winners/candidate-recall-report.json` (winners-only, sha256 `f732388eb6bbf354e281355cf1cb8395f7d0263a19ee5f34e8dd64466198b3f8`); the `/4` reports are scratch files, not settled evidence: `recall-allsource/out/candidate-recall-report.json` and `recall-winners-only/candidate-recall-report.json`, both under the session scratchpad), AUTHOR-REPORTED, not re-run in this pass: the winners-only comparison was a sorted-key JSON text diff (`jq -S`) of `recall-final-tree/winners/candidate-recall-report.json` (sha256 `f732388eb6bbf354e281355cf1cb8395f7d0263a19ee5f34e8dd64466198b3f8`) against `recall-winners-only/candidate-recall-report.json` (sha256 `c2755a497f96c9e1f25966e773702e49cd34f1b987d8b4ca51a17a9355e3dbe5`): the only differing lines are `reportPath` (a scratch path) and `tool` (`er-candidate-recall/5` against `er-candidate-recall/4`), so the winners-only `/4` report differs from the `/5` report in no other key or value. The all-source `/4` comparison was NOT re-run in this pass; the differences recorded for it are as follows, apart from `reportPath` (a scratch location): (a) the `tool` identifier, `er-candidate-recall/4` to `/5`; (b) `goldMatchPairsNotInQueue`, present in all four sections of the `/5` all-source report (value 0 in each) and absent from the `/4` all-source report; the earlier `/4` winners-only report already has it in all four sections, with the same values. The path strings `inputs.queue.path` and `inputs.labels.path` are not a difference: both are repo-relative and unchanged between the `/4` reports and the `/5` reports (`modules/entity-resolution/review-queue/review-queue.jsonl` and `modules/entity-resolution/review-queue/batch-labels-reviewed.csv`). The other input paths (split manifest, works, all-source works, match candidates, run manifest) and `reportPath` are absolute scratch paths. The earlier `/4` all-source report already has `lookupSource`, `allSourceRecords`, `inputs.allSourceWorks`, `endpointNotInWorksByReason` and `endpointNotInWorksPairs`. Tests: `CandidateRecallToolSpec` has a version pin (`er-candidate-recall/5`) with key-presence checks, which cannot by themselves distinguish `/4` from `/5`, and a characterization test (AUTHOR-REPORTED, not re-run in this README pass) that a malformed JSON line in `--works` or `--all-source-works` exits 1 and the ordinary report file is not written.

**Measured on 2026-11-06** into a scratch directory, each run twice with `diff -r` identical: review queue run
`run-6e6708078a0b7994feb76c7e05c666c1`, manifest sha256 `d6ac0f19bd632d41b4b400af8f0246071fa186925c37f85c584b517093542d96`
(was `run-75d4f9e2896b1b91f330b5a56f6d3804` under `er-resolve/7`); counters unchanged: researcher input 457,
accepted 369, rejected 8, unresolved 76, conflict 4, invalid 0; WORK input 111, accepted 104, conflict 7; 94 review
items. Phase 4 fixture (repository-relative paths, pair-candidates read but not included) `run-8f76b05d2a75aba19e888bfcce8d7cc1`,
manifest sha256 `e5b21813b687a8f5bc1d0e7f0351cb93908fd5c354bfc04a60925f762803f7f2` (was `run-be0dc2aa21e8e8ea2830a16bb2143d2d`); counters
unchanged: researcher input 95, accepted 1, rejected 2, unresolved 43, invalid 49; WORK input 38, conflict 36, invalid 2; 79 review
items.

Tests: `Round12ResolveSpec` (A1 to A10, B10 marker), `Round12ReviewSpec` (B1 to B12), `Round12FilesSpec` (atomic writes with an
injected failure, run-directory reader); `HeldOutRefusalSpec` now walks every object under the INVALID subtrees.
