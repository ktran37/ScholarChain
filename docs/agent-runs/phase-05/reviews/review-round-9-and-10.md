# Review rounds 9 and 10 (code-reviewer; CONDENSED by the orchestrator from the agents' hand-backs; the agent has no write tools)

## Round 9 (tree: round 13, fingerprint `141f1c623f0512373e159c3f0af597937c2ad084c29203300fa139a66dbb91b3`)
CODE/TECHNICAL VERDICT: APPROVE WITH CONDITIONS. FULL PHASE 5 GATE VERDICT: REQUEST CHANGES.
Round 8 F1 to F6, F10, F11 verified fixed. New findings: (1) hadoop `Phase4JsonlExport` `Files.list` fix claimed by hadoop-engineer was NOT in the code (`listAll` dead); orchestrator grep confirmed; redone and grep-verified; (2) in-band cross-script pairs (score inside the unresolved band) still reached the LLM stage; (3) evaluation did not bind the run's policy calibration to the split; (4) split manifest not bound to the frozen batch; (5) lenient `QueueIO.read`; (6) stale id-rules header comment, hard-coded version string; (7) docs staleness; (8) run-status staleness. Human items: H1 to H7, plus observation that `docs/agent-runs/phase-03/human-gate.md` is modified in the working tree.

## Round 10 (tree: round 14, fingerprint `b309d85eb6f77c8d06e6d87f50b773afe55925fe199a8fb2e3711e6ac23040f3`; entityResolution 414, core 632, hadoop 267, adversarial 631, build 83)
CODE/TECHNICAL VERDICT: APPROVE WITH CONDITIONS. FULL PHASE 5 GATE VERDICT: REQUEST CHANGES.
All round-9 findings verified fixed in code and pinned by tests (Round11Spec, Round11ReviewSpec, ErpRound11CrossScriptBandSpec 34, ErpRound11BindingSpec 82). No path found where a binding mismatch yields heldOutValid=true.

Open, engineer-fixable (none blocks labeling; several fold into the H3 decision so only one version bump is spent):
1. MEDIUM: invalid HELD_OUT numbers are FLAGGED (`valid`, `invalidReason`, top-level `heldOutValid`/`warnings`, stderr WARNING, exit 0) but not withheld; `overall`/`byPath`/error lists and every `predictions.jsonl` line carry no marker. Design call: refuse unless `--allow-invalid-held-out`, or embed an INVALID marker. Also document: heldOutValid checks recorded manifest metadata (policy not re-hashed), `splitManifestSha256` is compared with the split manifest's `manifestSha256` field not the file hash, `recordedPartition` is not compared, CALIBRATED policy CALIBRATION numbers are in-sample.
2. LOW: batch binding report-only in places (`suppliedBatchQueueMatchesQueue=false` no warning; `freeze-split` does not compare batch `queueSha256` with the queue; option parsing silently ignores a valueless flag; non-string `batchManifestSha256` in a rehashed manifest throws).
3. LOW (hadoop-engineer): `--output` pointing at an existing regular file throws `NotDirectoryException` outside `Try`; manifest still embeds absolute `inputRunDirectory` (documented limitation).
4. LOW (test-engineer): no test pins a cross-script pair scoring at or above accept.
5. LOW (documentation-engineer): docs/entity-resolution.md ~24-34 still names round 13 as latest; README ~313 evaluate usage omits `--batch-manifest`.
6. LOW: persisted manifest `knownLimits` silent that ACCEPT-by-score is not guarded (fold into any H3 change).
7. orchestrator: this record and run-status header (done in this commit of the evidence).
8. INFO: `CLAUDE.md`/`docs/agents.md` do not list the `adversarial` project (factory-engineer + ratification, H7).

H3 assessment: the guard implements the no-reject clause of human decision 6 but not "uncertain transliteration stays unresolved" for ACCEPT by score. Options: (a) accept and keep wording honest (docs already state it), (b) hold cross-script ACCEPT-by-score at UNRESOLVED unless independent evidence exists (new `er-resolve/7`), (c) keep decision and add a review flag. Human decides.

Not read by this reviewer (cumulative gaps, see round 8 list): Batch, Csv, ReviewPairs, SourceRecords, TextNorm, Intake, Phase4Intake, ResolveCli, cluster/*, features/* (FeatureDefs, Similarity, Scoring), IdRules, norm/*, model/*, adjudicate/*, Eval, policy JSON, golden files, queue data files, most module specs (BatchSpec, CandidateRecallToolSpec, ReviewQueueSpec, EvaluationSpec, LabelsAndSplitSpec, Repair*/Round7-9 specs, TestSupport, IndependenceSpec, etc.), several adversarial specs, other hadoop sources, core diffs, `run-adversarial.sh`, docs/entity-resolution.md from line 331, repair/agent reports. Some of these were read by earlier rounds (rounds 3 to 8 and 9); none is covered by the round 10 verdict.
