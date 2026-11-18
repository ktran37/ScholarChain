# ER split entity-work-grouped-split/7: DRY_RUN report

Status: **DRY_RUN**. DRY_RUN: not frozen. No held-out metric may be computed from this manifest; evaluate, candidate-recall and evaluate-held-out refuse it. It is frozen only by freeze-split-v7 with the human approval record docs/agent-runs/phase-13b/human-gate-er-split-v7.md.

No metric of any kind is in this report or in the manifest.

- Seed: `scholarchain-er-split-seed/v2`; algorithm: `stratified-divided-component-anneal/1`
- Rounding rule: HELD_OUT target = round-half-up(n x 40 / 100), computed in integers as (80n + 100) / 200 with integer division; with 40 % no exact tie can occur
- Acceptance: each stratum's HELD_OUT count equals its target or differs by at most 1
- Manifest `manifestSha256`: `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`
- Input queue: `modules/entity-resolution/review-queue/review-queue.jsonl` sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`
- Input labels: `docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv` sha256 `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16`
- Input rule2Labels: `docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv` sha256 `41c321917d6560a131c9838515002faac461e575f530cc04b525d5e97e87ec11`

## Strata

| Stratum | Total | In divided component | Target | Achieved | Difference | Within ±1 | Leak-free HELD_OUT |
|---|---:|---:|---:|---:|---:|---|---:|
| RESEARCHER_IDENTITY\|MATCH\|all-sources | 159 | 95 | 64 | 64 | 0 | yes | 56 |
| RESEARCHER_IDENTITY\|NON_MATCH\|200-batch | 14 | 6 | 6 | 6 | 0 | yes | 1 |
| RESEARCHER_IDENTITY\|NON_MATCH\|rule-2 | 59 | 59 | 24 | 24 | 0 | yes | 0 |
| WORK_RESOLUTION\|MATCH\|all-sources | 28 | 14 | 11 | 11 | 0 | yes | 11 |
| WORK_RESOLUTION\|NON_MATCH\|rule-2 | 23 | 10 | 9 | 9 | 0 | yes | 9 |

## Per task and partition

| Task | Partition | Pairs | MATCH | NON_MATCH | UNSURE | Leak-free |
|---|---|---:|---:|---:|---:|---:|
| RESEARCHER_IDENTITY | CALIBRATION | 138 | 95 | 43 | 0 | 0 |
| RESEARCHER_IDENTITY | HELD_OUT | 94 | 64 | 30 | 0 | 57 |
| WORK_RESOLUTION | CALIBRATION | 31 | 17 | 14 | 0 | 0 |
| WORK_RESOLUTION | HELD_OUT | 20 | 11 | 9 | 0 | 20 |

Labelled pairs: 283; CALIBRATION 169; HELD_OUT 114.

Divided component: `name:andrzej j strojwas` with 184 labelled pairs (41 HELD_OUT, 143 CALIBRATION). Whole components: 19 (14 HELD_OUT).

## Shared entities and works

Shared group keys: 15 (7 entity, 8 work).

| Key | Kind | CALIBRATION pairs | HELD_OUT pairs |
|---|---|---:|---:|
| `name:fangxin liu` | entity | 3 | 5 |
| `name:fangzhou liu 0005` | entity | 6 | 4 |
| `name:jiawei liu 0006` | entity | 6 | 5 |
| `name:jiwen liu` | entity | 7 | 5 |
| `name:kang liu 0017` | entity | 6 | 4 |
| `name:zihao liu 0015` | entity | 3 | 5 |
| `orcid:0009-0008-9370-4504` | entity | 6 | 4 |
| `work:doi:10.1109/dac.1997.597148` | work | 8 | 1 |
| `work:doi:10.1109/dac18072.2020.9218675` | work | 31 | 5 |
| `work:doi:10.1109/dac63849.2025.11132646` | work | 16 | 13 |
| `work:doi:10.1109/dac63849.2025.11132843` | work | 6 | 3 |
| `work:doi:10.1145/266021.266071` | work | 11 | 4 |
| `work:doi:10.1145/3489517.3530592` | work | 16 | 15 |
| `work:doi:10.1145/3649329.3656243` | work | 10 | 6 |
| `work:doi:10.1145/3770743.3803897` | work | 10 | 9 |

## Leak-free subset

HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair: 77 of 114 HELD_OUT pairs.

| Task | HELD_OUT | Leak-free |
|---|---:|---:|
| RESEARCHER_IDENTITY | 94 | 57 |
| WORK_RESOLUTION | 20 | 20 |

| Stratum | HELD_OUT | Leak-free |
|---|---:|---:|
| RESEARCHER_IDENTITY\|MATCH\|all-sources | 64 | 56 |
| RESEARCHER_IDENTITY\|NON_MATCH\|200-batch | 6 | 1 |
| RESEARCHER_IDENTITY\|NON_MATCH\|rule-2 | 24 | 0 |
| WORK_RESOLUTION\|MATCH\|all-sources | 11 | 11 |
| WORK_RESOLUTION\|NON_MATCH\|rule-2 | 9 | 9 |

The leak-free pairIds are listed in the manifest (`leakFree.pairIds`, and `leakFree` per assignment).

## Trade-off

The giant component had to be divided: it holds most of the labelled pairs and every identity hard negative, so no split that keeps whole components together can give a stratified 40 % HELD_OUT set. Dividing it lets some entities and works (the shared group keys listed here) appear on both sides. The search minimises their number, but it cannot remove them. Held-out metrics will therefore be reported twice: on all HELD_OUT pairs, and on the leak-free subset (HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair).
