# P5-WO-03 final report, entity-resolution-engineer (CONDENSED by the orchestrator; supersedes pass 1)

STATUS: DONE (agent claim). Orchestrator verification: `sbt check` exit 0, see [../verification/wo03-orchestrator-sbt-check.txt](../verification/wo03-orchestrator-sbt-check.txt) (entityResolution 246, hadoop 219, core 631, adversarial 205, build 83; all Failed 0).

Delivered in `modules/entity-resolution`: `ids/IdRules`, `norm/{Normalizer,NameParser}`, `model/Views`, `blocking/CjkNameKeys`, `features/{FeatureDefs,Similarity,Features}`, `policy/Policy` + two policy JSON resources, `resolve/Pipelines`, `cluster/Clusterer`, `adjudicate/Adjudication`, `eval/Eval`, `run/{Intake,Resolver,Outputs,ResolveCli}`, 13 test files, README section "Resolution pipelines (P5-WO-03)".

Versions: id-rules/1, features/1, norm/1, name-keys-cjk/1, adjudication-prompt/1, adjudication-response/1. Policies (UNCALIBRATED, accept 0.80 / reject 0.30): researcher-identity-policy/1 sha256 529b8457...65a8c, work-policy/1 sha256 34eed691...c2bd.

Agent-run end-to-end (twice, `ResolveCli --out-dir`): run id `run-4b2baa4c...`, manifest sha256 `f4b99756...678e`, all 15 output files identical. Counters on the 568-pair queue (model outputs, NOT correctness metrics): researcher 457 = accepted 369 + rejected 9 + unresolved 75 + conflict 4; work 111 = accepted 104 + conflict 7. 298 researcher accepts come from hand-written rule RI-D3 (same DOI work, same position, compatible names), not yet validated against labels.

Test repairs the agent disclosed: one fixture bug, three exact-double comparisons relaxed to 1e-6 tolerance for documented 6-decimal rounding, IndependenceSpec threshold 20 -> 15 and label-key rule exempts only `Resolver.scala` empty writes, one real code bug (Longs stored as strings in the manifest) fixed. The reviewer must check these were not weakenings.

Limits: no CJK and no similar-title/different-DOI work negatives in samples; different DOIs of one work are CONFLICT by design (only 10.48550/arXiv exempt); LLM = deterministic doubles only, real providers refused, real-model metrics NOT RUN.

Hadoop change request (H2, `name-keys-cjk/1`): for names with CJK code points, NFKC, keep CJK letters only, if 1..16 code points emit NAME_CJK_WHOLE; for n>=3 NAME_CJK_PREFIX2 and NAME_CJK_SUFFIX2; for n>=2 NAME_CJK_FIRST1_LEN (`<first>:<n>`, dropped if block > 200 members); at most 4 keys/name, each <= 64 UTF-16 units; counters NAME_KEYS_CJK_EMITTED, NAME_CJK_NAME_TOO_LONG, NAME_CJK_INVALID_TEXT, NAME_CJK_COARSE_BLOCKS_DROPPED; keep MENTIONS_WITHOUT_NAME_KEY.
