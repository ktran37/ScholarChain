# P5-WO-03 pass 1, entity-resolution-engineer (CONDENSED by the orchestrator; AGENT-RAN claims)

STATUS: PARTIAL. Draft code written but NOT compiled, NOT tested, NO sbt command run. No result, counter or hash is claimed.

Written (untested): tests `Fixtures, IdRulesSpec, NormalizationSpec, FeaturesSpec, PolicySpec, PipelineSpec, ClustererSpec, CjkNameKeysSpec, AdjudicationSpec, IntakeSpec, MetricsSpec, IndependenceSpec, EndToEndSpec`; main `ids/IdRules, norm/Normalizer, norm/NameParser, model/Views, blocking/CjkNameKeys, features/{FeatureDefs,Similarity,Features}, policy/Policy` + `resources/policy/{researcher-identity,work}-policy-1.json` (UNCALIBRATED defaults accept 0.80 / reject 0.30, LLM disabled), `resolve/Pipelines, cluster/Clusterer, adjudicate/Adjudication, run/Intake`.
Versions in code: id-rules/1, norm/1, features/1, name-keys-cjk/1, adjudication-prompt/1, adjudication-response/1, researcher-identity-policy/1, work-policy/1.
Not yet written: `run/Resolver, run/Outputs, run/ResolveCli`, `eval/*` (candidate recall, classification recall, metrics, threshold sensitivity), README section.
Pending hadoop-engineer change request (H2 key `name-keys-cjk/1`: WHOLE, PREFIX2, SUFFIX2, FIRST1_LEN, caps 16 code points / 200-member coarse block; counters NAME_KEYS_CJK_EMITTED, NAME_CJK_NAME_TOO_LONG, NAME_CJK_INVALID_TEXT, NAME_CJK_COARSE_BLOCKS_DROPPED) to be sent only after the key is verified by tests.
Assumption to review: distinct DOIs on two works are an authoritative CONFLICT (except 10.48550/arXiv), so proceedings-vs-journal DOIs go to human review.
