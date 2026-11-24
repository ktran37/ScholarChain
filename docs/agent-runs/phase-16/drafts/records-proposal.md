# Phase 16 record proposal: four records for commit 2 (drafted by the orchestrator)

The orchestrator drafted this file (D11: the one record proposal). It is not a record. Copy each section below the `---` line into its own file at the path given. Check every line, tick or untick the checks, then sign. Commit all four together as commit 2, staged by path. No agent writes these files.

Bound to commit `dbd46337ef5e3bda072331e0a04b12695f7a699b`, which holds the reviewed code (commits 1 and 1b) and both manifests. The scripts accept a `git-sha` that is HEAD or an ancestor whose only differences from HEAD are under `docs/agent-runs/`, so commit 2 keeps it valid.

---

## 1. `docs/agent-runs/phase-16/human-gate-deploy-anthropic-secret-dbd4633.md`

```text
# Phase 16 deploy approval: the Anthropic key store only (D2b window)

approval: deploy
environment: course
git-sha: dbd46337ef5e3bda072331e0a04b12695f7a699b
plan-sha256: c7bde52a63d372e2ea1738d98da482a13de72c1a4eb5c9f5825e1d13bb8956db
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.02
max-cost-usd: 0.50

## What this approves

One apply of the targeted plan `target/plans/course/course-dbd46337ef5e-anthropic-secret-20261124T125444Z.tfplan`, made on 2026-11-24 at 12:54Z with `scripts/plan.sh --env course --anthropic-secret` as `ScholarChainReadOnly`, tree clean.

- Changes: 1 create (`module.identity.aws_secretsmanager_secret.this["anthropic"]`, name `scholarchain-course/anthropic`, recovery window 0 days, AWS-managed key `aws/secretsmanager`), 0 update, 0 replace, 0 delete. IAM changes 0, scale-down 0.
- No image, no push, no service, no smoke test. The entry is created empty; I put the key in afterwards.
- This is the only AWS change in Phase 16 (D1 exception D2b). I remove the entry the same day under the cleanup record.

## Cost

A secret costs $0.40 per month, prorated by the hour, plus $0.05 per 10,000 API calls. For a few hours this is well under $0.01. The estimate is $0.02 and the maximum is $0.50. The Anthropic model cost is separate, bounded by the held-out experiment record.

## My checks

- [x] `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] The plan creates only the one secret entry. No IAM change, no delete, no scale-down.
- [x] Apply path, run by me: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file target/plans/course/course-dbd46337ef5e-anthropic-secret-20261124T125444Z.tfplan --approval-record docs/agent-runs/phase-16/human-gate-deploy-anthropic-secret-dbd4633.md`, first as a dry run, then with `--execute`.

Approved by: Kim Ngan Tran
Date:2026-11-24
```

---

## 2. `docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md`

```text
# Phase 16 experiment approval: p16-evaluation (the offline suite, groups 1-7 except the held-out run)

approval: experiment
experiment-id: p16-evaluation
manifest: experiments/p16-evaluation/p16-evaluation.manifest.json
manifest-sha256: 3a15bbbac9cc5f31fd11549ecc3211b0804dfd8e22921abd2aa9a16041cc4da9
git-sha: dbd46337ef5e3bda072331e0a04b12695f7a699b
max-cost-usd: 0.01

## What this approves

One run of `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-evaluation.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md --execute`, run by experiment-engineer. It measures retrieval, answer quality, graph correctness, performance and elasticity, factory metrics and reproducibility on the frozen Phase 15 outputs and local runs. The definitions are in `experiments/p16-evaluation/suite.json` (sha256 `3a730617400d20048bdf315ab937b696c355797d04bbb4efa05f9a89a1f9b17a`, pinned twice in the manifest).

- No AWS call and no model call. The Region in the manifest is required by the schema and is unused. The cost bound of $0.01 is the schema minimum; the expected cost is 0.
- Benchmark: E query set `experiment-queryset/5` and its 42 labels; ER split `/7`. Both are pinned by sha256 in the manifest.
- The run is made once. Raw output is frozen with checksums before any conclusion is written, and nothing is tuned between runs.

## Labels (README Phase 16 gate 1)

The relevance labels are derived by rule from DBLP source keys, not by the prompt under evaluation. code-reviewer reviewed the label rule (P16-WO-02). I checked all 42 labels against their source keys on 2026-11-24 and they are all correct.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p16-evaluation/p16-evaluation.manifest.json` at `dbd4633`.
- [x] I checked all 42 labels.
- [x] No AWS call and no model call; cost cap $0.01.

Approved by: Kim Ngan Tran
Date:20226-11-24
```

---

## 3. `docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md`

The entry reads this exact path. The `APPROVED` line must stay a line of its own, starting at column 0, exactly as written, with no other line starting with `APPROVED held-out LLM evaluation config sha256:`. Save the file with LF line endings.

```text
# Phase 16 experiment approval: p16-er-held-out (the single held-out ER run with the D2b LLM path)

approval: experiment
experiment-id: p16-er-held-out
manifest: experiments/p16-evaluation/p16-er-held-out.manifest.json
manifest-sha256: 7b999e0d24299dd827cb27586e9bc7c9e5966383aa00a70b4058cf06fee0653d
git-sha: dbd46337ef5e3bda072331e0a04b12695f7a699b
max-cost-usd: 0.30

APPROVED held-out LLM evaluation config sha256: e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71

## What this approves

One run, once only, of `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-er-held-out.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md --execute`, run by me in my own terminal. The manifest calls `experiments/p16-evaluation/run_er_held_out.sh`, which runs `HeldOutLlmEvaluationMain evaluate-held-out-llm` on the FROZEN split `/7` (114 HELD_OUT pairs; split record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`).

- The pairs that the rules leave unresolved go to Claude Haiku 5.5 (`claude-haiku-5-5`), Anthropic API. There are at most 114 model calls, under $0.30.
- The frozen config is `modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json`, with the sha256 on the APPROVED line. The prompt and thresholds are frozen. Nothing is tuned afterwards, and no output feeds calibration, threshold selection or prompt changes.
- This changes the Phase 13b held-out firewall for this one evaluation only (D2b, my decision on 2026-11-23: "Accept, with D2b"). Every other path keeps the firewall.
- The only AWS use is one Secrets Manager read of `scholarchain-course/anthropic` in us-east-1.
- The run claim `docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json` makes the run once only. A failed run is kept and labelled, not repeated.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p16-evaluation/p16-er-held-out.manifest.json` at `dbd4633`.
- [x] The config sha256 on the APPROVED line equals `shasum -a 256` of the frozen config file.
- [x] The key is stored as the plain key in `SecretString`, not JSON. A wrong format fails with 401 after the claim, which uses up the run.
- [x] In the shell for the run: short-lived environment credentials exported from my own profile (`aws configure export-credentials --profile scholarchain-tf --format env`), `AWS_PROFILE` set, no `AWS_ENDPOINT_URL*` and no other `SCHOLARCHAIN_*` variable set. `ScholarChainReadOnly` cannot read the key.
- [x] Model cost cap $0.30; at most 114 calls.

Approved by: Kim Ngan Tran
Date:2026-11-24
```

---

## 4. `docs/agent-runs/phase-16/human-gate-cleanup-anthropic-secret.md`

```text
# Phase 16 cleanup approval: remove the Anthropic key store (end of the D2b window)

approval: cleanup
environment: course
scope: anthropic-secret
destroy-count: 1
data-loss-acknowledged: yes

## What this approves

One run of `scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record docs/agent-runs/phase-16/human-gate-cleanup-anthropic-secret.md`, the same day as the deploy, after the held-out run.

- It destroys only `module.identity.aws_secretsmanager_secret.this["anthropic"]` (`scholarchain-course/anthropic`) and its stored key. With a recovery window of 0 days, the deletion is immediate and cannot be undone.
- The script refuses unless the state holds exactly that entry. Its saved destroy plan must name only that address, delete only, with `recovery_window_in_days = 0`. The state must be empty afterwards.
- Kept: the local Terraform state file, this run's logs under `target/cleanup/`, the `ScholarChainReadOnly` role (not in this state), and the held-out run's output.

## My checks

- [x] The destroy list is known from the deploy plan: 1 entry. Before `--execute` I run list mode (`scripts/cleanup.sh --env course --anthropic-secret`), and I stop unless it prints DESTROY count 1, recovery window 0 days, and "nothing changed".
- [x] I accept that the key store and its value are deleted with no recovery. I keep my own copy of the key outside the repository.
- [x] I run `--execute` with `AWS_PROFILE=scholarchain-tf`, after unsetting the exported keys, not as `ScholarChainReadOnly`.

Approved by: Kim Ngan Tran
Date:2026-11-24
```

---

## Window order (for the human; not part of any record)

1. Commit 2: the four records, staged by path. Then experiment-engineer dry-runs both manifests and runs `p16-evaluation --execute` (offline).
2. `deploy.sh` dry run, then `--execute`, as in record 1.
3. Put the key in place from a local file outside the repository that holds only the key, with no trailing newline: `aws secretsmanager put-secret-value --profile scholarchain-tf --region us-east-1 --secret-id scholarchain-course/anthropic --secret-string file://<that file>`. Do not print it.
4. In a fresh shell, export the environment credentials and run the held-out experiment once, as in record 3. Tell the orchestrator when it exits, whatever the result.
5. The claim and the run output are committed (experiment-engineer freezes the output).
6. `cleanup.sh --anthropic-secret` list mode, then `--execute` the same day, as in record 4.

---

## 5. `docs/agent-runs/phase-16/human-gate-experiment-p16-replay.md`

Added by the orchestrator on 2026-11-24, after the `p16-evaluation` run FAILED. Bound to commit `d1fe6fd312235a77a58db6e7f98c904293095ecf`.

```text
# Phase 16 experiment approval: p16-replay (two local replays, after the FAILED replays of p16-evaluation)

approval: experiment
experiment-id: p16-replay
manifest: experiments/p16-evaluation/p16-replay.manifest.json
manifest-sha256: 1b972cbc247028d28c280e6f786353ad9f66c6a5571023dfe6620c3646628417
git-sha: d1fe6fd312235a77a58db6e7f98c904293095ecf
max-cost-usd: 0.01

## What this approves

One run, once only, of `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-replay.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-replay.md --execute`, run by experiment-engineer. It runs only the two local pipeline replays and their comparison with the pinned local run (README Phase 16 group 7).

- Why: in the approved `p16-evaluation` run (2026-11-24, 15:02:59Z to 16:07:18Z) both replays stopped on a bug in `replay_local_10k.sh` before the Spark stage. That run stays FAILED, frozen and reported as a negative result. Its two determinism steps compared replays with no Spark output and are not cited.
- The bug is fixed, with tests, and code-reviewer approved the fix (P16-WO-03b). The suite definitions (`suite.json`) and the two earlier manifests are unchanged.
- Stated before the run (my decision on 2026-11-24, "State the limit"): Spark run IDs, record digests and Parquet files are expected to differ by construction. Equal row counts alone do not show determinism. The manifest's `knownLimit` says which measures can show equality.
- The Java stages run under LC_ALL=en_US.UTF-8; in the failed run they ran under C.
- No AWS call and no model call. The cost bound of $0.01 is the schema minimum; the expected cost is 0.
- A failed run is kept and labelled, not repeated.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p16-evaluation/p16-replay.manifest.json` at `d1fe6fd`.
- [x] I accept that `p16-evaluation` stays FAILED and is reported as a negative result.
- [x] No AWS call and no model call; cost cap $0.01.

Approved by: Kim Ngan Tran
Date:2026-11-24
```
