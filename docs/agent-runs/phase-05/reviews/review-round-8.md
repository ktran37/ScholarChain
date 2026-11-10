# Review round 8 (code-reviewer; CONDENSED by the orchestrator from the agent's hand-back; the agent has no write tools)

Tree reviewed: orchestrator `sbt check` round 12 (`verification/round12-orchestrator-sbt-check.txt`, exit 0, fingerprint `d6a0f2faee6d006de769b106503504bef82b08531e2c11b6e0252b3ad8484894`: hadoop 267, core 632, entityResolution 387, adversarial 464, build 83, all Failed 0). The reviewer could not run sbt/shasum; queue hashes and fingerprints are the orchestrator's.

CODE/TECHNICAL VERDICT: APPROVE WITH CONDITIONS
FULL PHASE 5 GATE VERDICT: REQUEST CHANGES

Round-7 findings 1 to 5 verified FIXED (finding 6, run-status, was fixed after the reviewer read the file; repair/agent reports for rounds 7 to 9 are now saved under `repairs/`).

Guard review (er-resolve/4): ordering correct (only in the `IdVerdict.NONE`/no-rule branch, after exact-identifier and deterministic rules); decision validates; deterministic and symmetric; Han vs Han unchanged.

## Engineer-fixable findings
- F1 MEDIUM (entity-resolution-engineer, then test-engineer, docs): UNRESOLVED guarded decisions go to the LLM stage; with `--adjudicator double:threshold --llm-policy-override` a double can return REJECT on score alone (`LLM_ADJUDICATED` REJECTED), violating the stated invariant. Code reading, not run.
- F2 LOW-MEDIUM: the audit shadow (`idFree`, AGREE branch) ignores the guard, so a CJK-vs-Latin ORCID-accepted pair with low masked score raises `EVIDENCE_DISAGREEMENT` noise.
- F3 LOW: script sets computed on the raw name, name script on the NFKC-cleaned name (`Pipelines.scala` ~354-383); rare over-holding.
- F4 LOW: Han-vs-Han "unchanged" controls assert only absence of the guard reason, not the outcome; add pinned outcome and a mixed Han+Latin vs Han case.
- F5 LOW: guarded decisions are reported on the DETERMINISTIC_BIBLIOGRAPHIC path and inflate its unresolved count in per-path metrics; break out `RI-GUARD-CROSS-SCRIPT` or document.
- F6 LOW: `Evaluation.scala` ~579 `pairsInSplit` counts decisive pairs only (UNSURE excluded).
- F7 LOW (hadoop-engineer): `Phase4JsonlExport` `Files.list` streams not closed; manifest embeds the absolute input run directory.
- F8 LOW (documentation-engineer): stale text in docs/entity-resolution.md (lines ~22-28, 395-397, 648-652; README ~421 er-resolve/3 "new").
- F9 (orchestrator): run-status stale and no repair/agent report for rounds 7 to 9: addressed.
- F10 LOW: "pending human confirmation H3" is written into every run manifest's `knownLimits`; deciding H3 would change manifest bytes without a version bump.
- F11 LOW: `Features.scala` ~120 `x.length > 1` counts UTF-16 units vs code points in `NameParser`.

## Human decisions
H1 README:107 meta-line under Work-version convention; H2 confirm README:103 verbatim; H3 cross-script scope and whether a model verdict may reject a guarded pair; H4 reviewer-refusal list has no override; H6 RI-D3; H7 ratify the `adversarial` project in CLAUDE.md/docs/agents.md; H5 expansion record, labels, split, leakage review, metrics and gate record absent.

## Not covered
Real data, quality, recall, calibration, CJK recall, scale, reviewer authenticity, LLM behaviour beyond doubles, PipelineDriver/Phase4JsonlExport runs. Files still unread by any reviewer this round: Eval, Policy, Views, Outputs, Similarity, FeatureDefs, CjkNameKeys, Batch, QueueIO, Csv, ReviewPairs, SourceRecords, TextNorm, Split, EvaluateCli, IdRules (this round), other hadoop sources, build.sbt, VersionLedgerSpec, run-adversarial.sh, policy JSON, and many specs (BatchSpec, CandidateRecallToolSpec, ReviewQueueSpec, Round7/8ReviewSpec, TestSupport, ErpReviewToolsSpec, ErpKit, ErIdentifierAdversarialSpec, ErPositionAndIdAdversarialSpec, ErKit, FeaturesSpec, AdjudicationSpec, EndToEndSpec, IdRulesSpec, IntakeSpec, MetricsSpec, NormalizationSpec, PolicySpec, Round7Spec, ScaleBoundsSpec, CjkNameKeysSpec, GoldenVectors, hadoop adversarial and CjkGoldenParitySpec).
