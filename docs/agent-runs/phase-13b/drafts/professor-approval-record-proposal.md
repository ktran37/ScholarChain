# Course approval: reduced scales, gold set and models (professor, 2026-11-17)

Recorded by: (your name)
Date recorded: 2026-11-17
How received: (for example: course channel reply / e-mail)

This is my record of the professor's approval of my request. Both texts below are copied verbatim from what I received and sent; nothing is paraphrased. Later phases (13b, 14, 15, 16, 17) and the final report cite this file.

## My request (as sent)

> ScholarChain: approval for two scale changes and gold-set questions
>
> Hi Professor,
> To keep ScholarChain under the $25 limit, may I make these changes?
>
> 1. Integrated run: real DBLP at about 10k and 50k works instead of 100k, comparing runtime, resources and cost between the two sizes.
> 2. S3 Vectors: at most 10,000 real vectors, reporting the actual count and showing ingestion and retrieval.
>
> Gold set: my ER gold set has 283 manually reviewed pairs (187 match / 96 non-match, including 83 hard negatives), split 60/40 into calibration and held-out. Is that sufficient, or do you expect a minimum number of held-out or non-match pairs? And if a recheck finds a wrong label, may I correct it with a logged change and report results before and after?
> Models: I’ll use Claude Haiku 5.5 via the Anthropic API (synthesis and ER adjudication) and Voyage voyage-4-lite (embeddings), with Bedrock kept configurable and both costs counted in the $25.
> Thanks,
>
> Kim Ngan Tran

## The professor's reply (verbatim)

> Hi
> Tran, Kim Ngan, your proposed adjustments are approved, subject to the following conditions.
>
> 1. Integrated experiment: Running the pipeline on approximately 10K and 50k real DBLP works instead of 100k is acceptable. Please compare execution times, resource utilization, costs, and performance at both scales. The experiments should demonstrate that the integrated cloud pipeline operates correctly on real data.
> 2. S3 Vectors: Using up to 10k real vectors is acceptable. Document the actual number of vectors, their generation process, and the successful execution of ingestion and retrieval operations.
> 3. Entity-resolution gold set: Your 283 manually reviewed pairs exceed the original requirement of 200 and are sufficient. The 187 positive matches and 96 non-matches, including 83 hard negatives, provide a reasonable basis for evaluation. A 60/40 calibration and held-out split is acceptable, provided that it is stratified to preserve representative proportions of positive matches, negative matches, and hard negatives. This would produce approximately 113 held-out pairs, including 75 positive and 38 negative examples. No additional minimum number of held-out or negative pairs is required.
>
> Please ensure that the held-out set is not used for model calibration, threshold selection, or prompt optimization. Otherwise, the evaluation would no longer provide an independent estimate of performance. Report precision, recall, F1, and the confusion matrix, and explain the limitations associated with the sample size.
>
> 4. Label corrections: You may correct incorrectly labeled pairs discovered during rechecking. In fact, correcting verified labeling errors is preferable to retaining them merely to preserve the original dataset. However, maintain an audit trail recording each correction, its justification, and the date of modification. Reporting evaluation results before and after corrections is appropriate and will help demonstrate their effects. Any correction to held-out data must be justified independently of the model's predictions, and the corrected labels must not be used to tune the model.
> 5. Models: Using Claude Haiku 5.5 through the Anthropic API for synthesis and entity-resolution adjudication, together with Voyage voyage-4-lite for embeddings, is approved. Keep Bedrock integration configurable, document the models and their configurations, and include external API expenses in the $25 project budget. AWS resource consumption, including usage covered by credits, also counts toward this limit.
>
> For your remaining work, prioritize completing and validating the integrated cloud deployment, followed by the two-scale experiments, vector ingestion and retrieval, and the final evaluation. Document the actual experimental sizes, measurements, costs, and limitations in your report.
>
> Your final evaluation will emphasize implementation correctness, completeness, reproducibility, and the quality of your experimental analysis rather than simply the volume of processed data.
>
> Your approach is acceptable. Please proceed with the proposed experiments while keeping resource consumption within the approved budget.

## What this approval binds (my summary, for agents; the verbatim text above governs)

- Scales: integrated pipeline on about 10k and about 50k real DBLP works (not 100k), compared on execution time, resource use, cost and performance; at most 10,000 real vectors, with the actual count, how they were generated, and successful ingestion and retrieval documented.
- Gold set: 283 pairs (187 MATCH, 96 NON_MATCH, 83 hard negatives) are sufficient. The 60/40 split must be stratified by positives, negatives and hard negatives (about 113 held-out: 75 positive, 38 negative). The held-out set is never used for calibration, threshold selection or prompt optimization. Report precision, recall, F1 and the confusion matrix, with the sample-size limits.
- Label corrections: allowed, with an audit trail (each correction, its justification, the date); results reported before and after; a held-out correction must be justified independently of model predictions and never used for tuning.
- Models: Claude Haiku 5.5 (Anthropic API) for synthesis and ER adjudication; Voyage voyage-4-lite for embeddings; Bedrock stays configurable; models and configurations documented; Anthropic, Voyage and all AWS usage (including credit-covered) count toward $25.
- Priority: integrated cloud deployment, then the two-scale experiments, then vector ingestion and retrieval, then the final evaluation.

---

How to make this your record (the guard protects `human-gate*` names against agent writes, so only you can create it):

```bash
mkdir -p docs/agent-runs/phase-13b && cp docs/agent-runs/phase-13b/drafts/professor-approval-record-proposal.md docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md
```

Then open it, fill in "Recorded by" and "How received", check both quoted texts against your originals, delete this last section, and save.
