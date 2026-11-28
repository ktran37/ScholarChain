# P17-WO-14 documentation-engineer: fixed values in code

Issued by the orchestrator on 2026-11-28 at the human's request ("add the docs paragraph" explaining the model IDs and the S3 location written in code).

File: `docs/architecture.md` only. Add one short section at the end, `## 9. Values fixed in code`, so no existing section number changes. Do not edit any other file or any code.

Content: one opening sentence (deployment settings such as bucket names, account, region and endpoints come from configuration and Terraform outputs; the values below are written in code on purpose), then one bullet per location, each naming the file and line and the reason. Read each location yourself before writing; state only what the code shows. The orchestrator's reading, to be confirmed:

1. `datasets/scripts/validate_manifest.py:1115`: `s3://some-bucket/dblp/` is a deliberately invalid input in the validator's self-test (case "bucket name in S3 prefix"); the validator must reject a bucket name in a prefix.
2. `modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala:343`: `AnthropicModelConfig.DefaultModelId` is the default of the `modelId` field; configuration overrides it.
3. `modules/rag/src/main/scala/org/scholarchain/rag/clients/ModelCallLog.scala:200`: the model ID is the key of an entry in the versioned price table (`model-price-table/2`) used for cost estimates.
4. `modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingModels.scala:71` (and the lines next to it): the IDs are entries of the versioned embedding-model registry (`embedding-model-registry/2`); the provider is chosen by configuration.
5. `modules/services/src/main/scala/org/scholarchain/services/er/HeldOutLlmEvaluationMain.scala:259` and `experiments/p16-evaluation/held_out_env.py:44`: the required values of the single-use Phase 16 held-out run; the run refuses to start unless the environment matches the frozen config (see the code's `Fixed` list and the script's header).
6. `experiments/p16-evaluation/build_manifest.py:357`: the model is recorded in the `p16-er-held-out` experiment manifest as provenance.

Rules: plain, short sentences; no claim beyond the code; relative links that resolve; no mention of any grading or checking tool. End with the standard report contract (STATUS ... NEXT GATE), with the exact lines added.

## Round 2 (2026-11-28, human: "Yes, add them")

Same file and section. Extend bullets 2 and 3 instead of adding new ones, reading the code first:

- Bullet 2 (`ConfigModel.scala`): also `VoyageModelConfig.DefaultModelId` (`voyage-4-lite`, line 367), the default of the Voyage `modelId` field, with its override variable as the scaladoc names it. The default base URLs next to both defaults (lines 344 and 368) are defaults too, overridden by the variables the scaladoc names; say so in the same bullet.
- Bullet 3 (`ModelCallLog.scala`): also the Voyage entry (`modelId = "voyage-4-lite"`, line 217) of the same price table.

Report the exact changed lines.

## Round 3 (2026-11-28, code-reviewer P17-WO-15 findings F1, F4, F5)

Same file and section; read `reviews/P17-WO-15-code-reviewer.md` and the code first.

- F1: the opening sentence is too broad. Qualify it (the values below are the exceptions), and in bullets 5 and 6 also name the Region fixed in code: `HeldOutLlmEvaluationMain.scala:270` (`Fixed` list), `held_out_env.py:45` (`REGION`), `build_manifest.py:336` and `:356` (both manifests), and the key store name at `held_out_env.py:47` (`KEY_STORE_NAME`, a name only, no value). Say why only as far as the code and its header show it.
- F4: the registry entry is chosen by `models.embeddingModel` (with `s3Vectors.dimension` and `distanceMetric`, `EmbeddingModels.scala:174-175`); the provider only picks the client path and must agree with the model (lines 205-264). Correct the bullet.
- F5: the price lookup matches provider and model ID together (`ModelCallLog.scala:246`). Correct "the keys".

Report the exact changed lines.
