# ER held-out evaluation report

Tool `er-held-out-report/3`. PAIRWISE DECISION METRICS per task and partition; CALIBRATION and HELD_OUT are never pooled.

- queueSha256: `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`
- labelsSha256: `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16`
- splitVersion: `entity-work-grouped-split/7`
- splitStatus: `FROZEN`
- splitManifestSha256: `bcba715715503e9084e695b9f9628c678a2e03d241ea37ed8c9c02d6235d9c90`
- splitManifestFileSha256: `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`
- approvalRecordPath: `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`
- approvalRecordSha256: `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`
- repositoryRootAnchor: `production`
- codeLocationRelativeToRoot: `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar`
- runId: `run-fc65c69d9ddb7f9b884834fb2265c152`
- runManifestSha256: `sha256:1f244d0355708d38b1343913b48eabd3bff6764b47755896818567b0f87cd4fc`
- llmEvaluation: `{"tool":"er-held-out-llm-evaluation/1","configSha256":"e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71","configVersion":"p16-held-out-llm/1","configStatus":"FROZEN","synthetic":false,"modelId":"claude-haiku-5-5","promptVersion":"rag-er-adjudication-prompt-v1@sha256:0c72e55b62a45b9d9fc5d03a4936516f33315c4b7ec23e0b18fee9db00703978","erPromptVersion":"adjudication-prompt/1","maxCalls":114,"maxFieldChars":200,"maxPromptChars":6000,"timeoutMillis":435000,"decidedAt":"2026-11-06T00:00:00Z","policies":{"RESEARCHER_IDENTITY":{"resource":"policy/researcher-identity-policy-2.json","hash":"sha256:aa734903d4e0701c0cfd032ecb30aa1ee0214f2c0017dcfdf93b9cfeadefe73b","accept":0.8,"reject":0.3},"WORK":{"resource":"policy/work-policy-2.json","hash":"sha256:94a7f09704c140bbaa49f0b4ea843fb54da6f6edd96385aef975e23eac51b635","accept":0.8,"reject":0.3}},"evaluationApprovalRecordPath":"docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md","evaluationApprovalRecordSha256":"b8d619ec9f869dfb9c29c98302e76c50cf0a137a505729d4bf877ddee85ede26","claimPath":"docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json","claimSha256":"b760369f054617a4cc85d9bdae15a83f13aad780a0ca78d67a42234f3b663293","gate":"held-out-llm-evaluation-gate/1(EVALUATION-ONLY, HELD_OUT pairs 114, keys 81b721cbf962dcda3e2a219774cf5441)","provider":"MODEL:claude-haiku-5-5;callTimeoutMs=435000;services-er-call-timeout/1","adjudicatorDescriptor":"MODEL:claude-haiku-5-5;callTimeoutMs=435000;services-er-call-timeout/1+firewall=held-out-llm-evaluation-gate/1(EVALUATION-ONLY, HELD_OUT pairs 114, keys 81b721cbf962dcda3e2a219774cf5441)","providerCalls":48,"adjudicationCounts":{"LLM_MALFORMED":7,"NOT_HELD_OUT_EVALUATION_GATE":77,"llmDecided":41,"llmFailedClosed":7,"llmSkipped":77},"runDirectory":"run/run-fc65c69d9ddb7f9b884834fb2265c152","sentPairs":"HELD_OUT gold pairs whose rule-path decision is UNRESOLVED (no identifier conflict, not cross-script guarded), at most maxCalls; every other pair is skipped by the evaluation gate before any prompt, cache read or call","noTuning":"evaluation only: no output of this run feeds calibration, a threshold, a prompt or a policy"}`

Intervals: Wilson score interval, z = 1.959963984540054: centre = (p + z^2/(2n)) / (1 + z^2/n); half = z/(1 + z^2/n) * sqrt(p(1-p)/n + z^2/(4n^2)); [centre - half, centre + half] clamped to [0, 1]; null when n = 0.

## Results

| Cell | n | TP | FP | TN | FN | UNRESOLVED | CONFLICT | No decision | Ambiguous join | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|---:|
| CALIBRATION RESEARCHER_IDENTITY | 138 | 76 | 0 | 14 | 0 | 47 | 1 | 0 | 0 | 1.0000 (76/76; 95 % CI [0.9519, 1.0000]) | 0.8000 (76/95; 95 % CI [0.7086, 0.8681]) | 0.8889 |
| CALIBRATION WORK_RESOLUTION | 31 | 13 | 0 | 1 | 0 | 0 | 17 | 0 | 0 | 1.0000 (13/13; 95 % CI [0.7719, 1.0000]) | 0.7647 (13/17; 95 % CI [0.5274, 0.9044]) | 0.8667 |
| HELD_OUT RESEARCHER_IDENTITY | 94 | 56 | 0 | 27 | 0 | 9 | 2 | 0 | 0 | 1.0000 (56/56; 95 % CI [0.9358, 1.0000]) | 0.8750 (56/64; 95 % CI [0.7723, 0.9353]) | 0.9333 |
| HELD_OUT WORK_RESOLUTION | 20 | 7 | 0 | 5 | 0 | 0 | 8 | 0 | 0 | 1.0000 (7/7; 95 % CI [0.6457, 1.0000]) | 0.6364 (7/11; 95 % CI [0.3538, 0.8483]) | 0.7778 |
| HELD_OUT leak-free RESEARCHER_IDENTITY | 57 | 50 | 0 | 1 | 0 | 6 | 0 | 0 | 0 | 1.0000 (50/50; 95 % CI [0.9287, 1.0000]) | 0.8929 (50/56; 95 % CI [0.7853, 0.9500]) | 0.9434 |
| HELD_OUT leak-free WORK_RESOLUTION | 20 | 7 | 0 | 5 | 0 | 0 | 8 | 0 | 0 | 1.0000 (7/7; 95 % CI [0.6457, 1.0000]) | 0.6364 (7/11; 95 % CI [0.3538, 0.8483]) | 0.7778 |

## Ambiguous joins

a labelled pair is an ambiguous join when the run holds more than one decision for its pairId (multipleDecisions) or exactly one decision of another task (wrongTaskDecision); it is never scored and is counted here and under ambiguousJoin in its cell, not under noDecision.

- CALIBRATION RESEARCHER_IDENTITY: 0 (multipleDecisions 0, wrongTaskDecision 0)
- CALIBRATION WORK_RESOLUTION: 0 (multipleDecisions 0, wrongTaskDecision 0)
- HELD_OUT RESEARCHER_IDENTITY: 0 (multipleDecisions 0, wrongTaskDecision 0)
- HELD_OUT WORK_RESOLUTION: 0 (multipleDecisions 0, wrongTaskDecision 0)

## Metrics by matching path

| Cell | n | TP | FP | TN | FN | UNRESOLVED | CONFLICT | No decision | Ambiguous join | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|---:|
| CALIBRATION RESEARCHER_IDENTITY EXACT_IDENTIFIER | 21 | 20 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1.0000 (20/20; 95 % CI [0.8389, 1.0000]) | 0.9524 (20/21; 95 % CI [0.7733, 0.9915]) | 0.9756 |
| CALIBRATION RESEARCHER_IDENTITY DETERMINISTIC_BIBLIOGRAPHIC | 70 | 56 | 0 | 14 | 0 | 0 | 0 | 0 | 0 | 1.0000 (56/56; 95 % CI [0.9358, 1.0000]) | 1.0000 (56/56; 95 % CI [0.9358, 1.0000]) | 1.0000 |
| CALIBRATION RESEARCHER_IDENTITY PROBABILISTIC | 47 | 0 | 0 | 0 | 0 | 47 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | 0.0000 (0/18; 95 % CI [0.0000, 0.1759]) | n/a |
| CALIBRATION RESEARCHER_IDENTITY LLM_ADJUDICATED | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |
| CALIBRATION WORK_RESOLUTION EXACT_IDENTIFIER | 30 | 13 | 0 | 0 | 0 | 0 | 17 | 0 | 0 | 1.0000 (13/13; 95 % CI [0.7719, 1.0000]) | 0.7647 (13/17; 95 % CI [0.5274, 0.9044]) | 0.8667 |
| CALIBRATION WORK_RESOLUTION DETERMINISTIC_BIBLIOGRAPHIC | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |
| CALIBRATION WORK_RESOLUTION PROBABILISTIC | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |
| CALIBRATION WORK_RESOLUTION LLM_ADJUDICATED | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |
| HELD_OUT RESEARCHER_IDENTITY EXACT_IDENTIFIER | 5 | 3 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 1.0000 (3/3; 95 % CI [0.4385, 1.0000]) | 0.7500 (3/4; 95 % CI [0.3006, 0.9544]) | 0.8571 |
| HELD_OUT RESEARCHER_IDENTITY DETERMINISTIC_BIBLIOGRAPHIC | 43 | 38 | 0 | 5 | 0 | 0 | 0 | 0 | 0 | 1.0000 (38/38; 95 % CI [0.9082, 1.0000]) | 1.0000 (38/38; 95 % CI [0.9082, 1.0000]) | 1.0000 |
| HELD_OUT RESEARCHER_IDENTITY PROBABILISTIC | 9 | 0 | 0 | 0 | 0 | 9 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | 0.0000 (0/7; 95 % CI [0.0000, 0.3543]) | n/a |
| HELD_OUT RESEARCHER_IDENTITY LLM_ADJUDICATED | 37 | 15 | 0 | 22 | 0 | 0 | 0 | 0 | 0 | 1.0000 (15/15; 95 % CI [0.7961, 1.0000]) | 1.0000 (15/15; 95 % CI [0.7961, 1.0000]) | 1.0000 |
| HELD_OUT WORK_RESOLUTION EXACT_IDENTIFIER | 15 | 7 | 0 | 0 | 0 | 0 | 8 | 0 | 0 | 1.0000 (7/7; 95 % CI [0.6457, 1.0000]) | 0.6364 (7/11; 95 % CI [0.3538, 0.8483]) | 0.7778 |
| HELD_OUT WORK_RESOLUTION DETERMINISTIC_BIBLIOGRAPHIC | 2 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |
| HELD_OUT WORK_RESOLUTION PROBABILISTIC | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |
| HELD_OUT WORK_RESOLUTION LLM_ADJUDICATED | 3 | 0 | 0 | 3 | 0 | 0 | 0 | 0 | 0 | n/a (0/0; 95 % CI n/a) | n/a (0/0; 95 % CI n/a) | n/a |

## HELD_OUT errors

decisive HELD_OUT pairs (UNSURE and DISPUTED labels excluded): falseMatches = NON_MATCH scored ACCEPTED; falseNonMatches = MATCH scored REJECTED; missedMatches = MATCH scored UNRESOLVED or CONFLICT; each with the decision it was scored from (features, score, thresholds, rules, reason codes, path). Pairs with no decision or an ambiguous join are counted in their cell, not listed. No cause class is assigned.

### falseMatches (0)


### falseNonMatches (0)


### missedMatches (12)

- `pair-119a3caf37bb6d802bdf625b8c325b87` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.5722; name.similarity=0.8875, name.exact=0.0000, name.initials=0.5000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=MISSING, external.ids=MISSING, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-4ffc0a205ecbd94430d54fd102556b29` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.5590; name.similarity=0.9000, name.exact=0.0000, name.initials=0.0000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=1.0000, external.ids=MISSING, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-5ffa945d002091c62613dc33c87e2e1f` RESEARCHER_IDENTITY gold MATCH, CONFLICT on EXACT_IDENTIFIER, score n/a; name.similarity=1.0000, name.exact=1.0000, name.initials=1.0000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=1.0000, external.ids=0.0000, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-69664dfa046c39427ddfe97c9fef55b4` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.4736; name.similarity=0.4417, name.exact=0.0000, name.initials=0.0000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=1.0000, external.ids=MISSING, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-73aeb4edf0e9d973fcccc54b1e3e7578` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.5583; name.similarity=0.7964, name.exact=0.0000, name.initials=0.5000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=MISSING, external.ids=MISSING, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.9000
- `pair-8aa5bf75ebe007fa1a6be0c2f228057e` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.7174; name.similarity=0.9733, name.exact=0.0000, name.initials=1.0000, author.order=MISSING, coauthor.overlap=1.0000, affiliation.compatibility=MISSING, external.ids=MISSING, title.similarity=1.0000, year.distance=1.0000, venue.similarity=0.1667, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-e18d9c0c2f6348baf80487a8c34b3144` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.5965; name.similarity=0.8514, name.exact=0.0000, name.initials=0.5000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=1.0000, external.ids=MISSING, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-f7cc280e2ebef4570df2f0a9b69c8dd8` RESEARCHER_IDENTITY gold MATCH, UNRESOLVED on PROBABILISTIC, score 0.5570; name.similarity=0.8062, name.exact=0.0000, name.initials=0.5000, author.order=1.0000, coauthor.overlap=MISSING, affiliation.compatibility=MISSING, external.ids=MISSING, title.similarity=MISSING, year.distance=MISSING, venue.similarity=MISSING, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-2d37de8f70f316e2118273db7c2249bc` WORK_RESOLUTION gold MATCH, CONFLICT on EXACT_IDENTIFIER, score n/a; title.similarity=1.0000, year.distance=1.0000, venue.similarity=0.1667, author.overlap=1.0000, author.count=1.0000, external.ids=0.0000, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-2e2d6eff5de22462c3b253e649457ce1` WORK_RESOLUTION gold MATCH, CONFLICT on EXACT_IDENTIFIER, score n/a; title.similarity=1.0000, year.distance=1.0000, venue.similarity=0.1667, author.overlap=1.0000, author.count=1.0000, external.ids=0.0000, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-a593443c31d4da3a17ebcefaf76a24f2` WORK_RESOLUTION gold MATCH, CONFLICT on EXACT_IDENTIFIER, score n/a; title.similarity=1.0000, year.distance=1.0000, venue.similarity=0.1667, author.overlap=1.0000, author.count=1.0000, external.ids=0.0000, citation.neighbourhood=MISSING, source.reliability=0.8000
- `pair-b6c0ea71577617e33c55dd8efd301e04` WORK_RESOLUTION gold MATCH, CONFLICT on EXACT_IDENTIFIER, score n/a; title.similarity=1.0000, year.distance=1.0000, venue.similarity=0.1667, author.overlap=1.0000, author.count=1.0000, external.ids=0.0000, citation.neighbourhood=MISSING, source.reliability=0.8000

## LLM adjudication outcomes

- CALIBRATION RESEARCHER_IDENTITY: sent 0 (accept 0, reject 0, abstain 0, failed closed 0 [], decision build failed 0); skipped 47 [NOT_HELD_OUT_EVALUATION_GATE 47]
- CALIBRATION WORK_RESOLUTION: sent 0 (accept 0, reject 0, abstain 0, failed closed 0 [], decision build failed 0); skipped 0 []
- HELD_OUT RESEARCHER_IDENTITY: sent 45 (accept 15, reject 22, abstain 1, failed closed 7 [LLM_MALFORMED 7], decision build failed 0); skipped 1 [CROSS_SCRIPT_GUARD_NO_LLM 1]
- HELD_OUT WORK_RESOLUTION: sent 3 (accept 0, reject 3, abstain 0, failed closed 0 [], decision build failed 0); skipped 0 []

## Limitations

Sample-size limitations. These figures come from 283 decisive human-labelled pairs. HELD_OUT: RESEARCHER_IDENTITY n = 94 (64 MATCH, 30 NON_MATCH); WORK_RESOLUTION n = 20 (11 MATCH, 9 NON_MATCH). Leak-free HELD_OUT subset: RESEARCHER_IDENTITY n = 57 (56 MATCH, 1 NON_MATCH); WORK_RESOLUTION n = 20 (11 MATCH, 9 NON_MATCH). CALIBRATION: RESEARCHER_IDENTITY n = 138 (95 MATCH, 43 NON_MATCH); WORK_RESOLUTION n = 31 (17 MATCH, 14 NON_MATCH). HELD_OUT denominators: RESEARCHER_IDENTITY precision 56, recall 64; WORK_RESOLUTION precision 7, recall 11. Leak-free HELD_OUT denominators: RESEARCHER_IDENTITY precision 50, recall 56; WORK_RESOLUTION precision 7, recall 11. With denominators this small one pair moves a HELD_OUT ratio by up to 14.3 percentage points (the smallest denominator is 7, HELD_OUT WORK_RESOLUTION precision), so the Wilson 95 % intervals are wide; read the interval, not the point value. The pairs are not independent trials: they are clustered, because pairs share entities and works (group keys) and whole-queue components. The Wilson intervals assume independent trials, so for these figures they are optimistic (too narrow). The pairs were chosen by the review-queue generation rules and labelled by one reviewer (adjudication status SINGLE_REVIEWER 283; no label was reviewed a second time), not sampled at random from DBLP, so the figures describe this gold set and are not population estimates. F1 has no interval because it is not a binomial proportion. Differences smaller than the interval widths, including before-and-after differences from label corrections, are not evidence of a real change.

## History

Phase 5 results were computed on the OLD split entity-work-grouped-split/6 (seed scholarchain-er-split-seed/v1, not stratified, 23 HELD_OUT pairs: 18 identity, all MATCH, and 5 work). They are history and are not comparable with the entity-work-grouped-split/7 figures.
