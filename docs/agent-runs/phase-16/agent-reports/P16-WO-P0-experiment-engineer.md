# P16-WO-P0 experiment-engineer: local 10k preflight (condensed report)

Assembled by the orchestrator from the agent's final report (2026-11-23). Raw output: `target/p16-local-preflight/` (gitignored, 1.7 GB, 1,281 files; SHA256SUMS sha256 `c8d65123fa05b880dc53ab46055c7087c0e6bef3d3a6a6d93079d7c33ee7d069`); frozen small files: `../verification/p0-local-preflight/`.

STATUS: DONE. No AWS call, no model call; writes only under `target/p16-local-preflight/`; `git status --short` empty at the end.

## Commands (wall time)

- Input checks: DBLP extract `dblp-2026-11-01-head-496732.xml` sha256 `8fbededa…1280`, 4,446,033 bytes, equal to the A1-r5 manifest; enrichment samples, ORCID files and the DTD byte-equal to the A1-r5 S3 checksums; `target/spark-config/application.conf` (sha256 `0a858fbf…`) equal to the staged config; `modules/spark/conf/course/spark-analytics.conf` (`81e11a01…`) equal to the staged copy.
- `sbt -batch "export hadoop/Compile/fullClasspath" "export entityResolution/Compile/fullClasspath" "export sparkAnalytics/Compile/fullClasspath"`: exit 0, 3 s.
- Stage 1 Hadoop: `java -Xmx6g -cp <hadoop.cp> org.scholarchain.hadoop.PipelineDriver --local ...` with the A1-r5 hadoopArgs, local paths, `--attempt 5`: exit 0, 35 s. `jsonl selected-works.jsonl lines=10553`, `match-candidates.jsonl lines=518867`, `pair-candidates.jsonl lines=7250`, `works.jsonl lines=10585`; run `run-ffb7ec3c87d530292ca763cd9bc0b418`.
- Stage 2 ER: `java -Xmx6g -cp <er.cp> ...ResolveCli --repo-root <repo> --out-dir er/raw --decided-at 2026-11-21T23:02:19Z --phase4-works/--phase4-match-candidates/--phase4-pair-candidates <local export>` (includeCoauthorPairs=false, as the services ER batch job): exit 0, 32 s, peak RSS 5.36 GB. `RESEARCHER_IDENTITY input=52882 accepted=977 rejected=166 unresolved=24612 conflict=1 overflow=0 invalid=27126`; `WORK input=465985 accepted=0 rejected=11013 unresolved=181 conflict=88806 overflow=365963 invalid=22`; `reviewItems=113600`.
- Stage 3a Spark attempt `spark-a`: exit 1, 0 s, the agent's own invocation error (zsh passed the `--add-opens` string as one argument); kept and labelled.
- Stage 3a attempt `spark-a2`: `java -Xmx8g <14 --add-opens> -cp <spark.cp> org.scholarchain.spark.LocalRun ... --spark-config modules/spark/conf/course/spark-analytics.conf --attempt 5 --master local[*]`: exit 1, 15 s: `java.io.IOException: Incomplete HDFS URI, no host: hdfs:/user/hadoop/scholarchain/spark-checkpoints/...` at `SparkContext.setCheckpointDir`. Nothing written.
- Stage 3b: the same with `spark/config/spark-analytics.local-checkpoint.conf` (one line changed: `checkpointDir` to a scratch path; excluded from the config digest, `Pipeline.scala:46`): exit 0, 62 s, peak RSS 3.49 GB; run `run-1312cff6955d76b0bd27baf2978f972d`.
- Stage 4: `scripts/test/smoke-local.sh --build --report-dir target/p16-local-preflight/smoke-local`: exit 0, 8 s: healthz UP, readyz READY, the query returned evidence, the idempotency replay held, 401 UNAUTHENTICATED; `::ok:: local smoke test passed against the real services process`.

## Comparison with Phase 15 A (A1/A2/A3-r5)

- Hadoop: run ID EQUAL; all 66 rule counters EQUAL (INPUT_RECORDS 10,500, WORKS_EMITTED 10,500, SELECTED_WORKS_EMITTED 10,553, EMITTED_PAIRS 7,250, AUTHOR_PAPERS_EMITTED 11,702, MATCH_CANDIDATES_EMITTED 518,867, OVERSIZED_BLOCK 8); JSONL line counts EQUAL; JSONL sha256 EQUAL for all 4 after mapping local path prefixes to the A1 S3 prefixes (rule p16-path-normalize/1); config DIFFERENT only by two keys from commit 7adf538 (cap off at the default 0); REDUCE_SHUFFLE_BYTES 7,500,563 vs 7,501,366 (local runner vs YARN); cluster task counts NOT COMPARABLE.
- ER: decisions 125,756, canonical links 9,164, review items 113,600, invalid inputs 27,148, overflow 365,963 and every WORK counter EQUAL. RESEARCHER_IDENTITY accepted 983 vs 977, rejected 169 vs 166, unresolved 24,603 vs 24,612: exactly the 9 pairs Phase 15's model adjudicated (LLM_ADJUDICATED ACCEPTED 6, REJECTED 3), left unresolved on the local rule path. Run ID and model counters NOT COMPARABLE.
- Spark: configHash EQUAL (`sha256:0b5cbc8d…`); 242 of 337 fields EQUAL; every work and edge table EQUAL (Works 10,553; AUTHORED 11,702; PUBLISHED_IN 10,514; COAUTHORED_WITH 6,893; HAS_TOPIC 120); researcher, community, component and per-researcher counts DIFFERENT by a handful, all traced to the 9 pairs. `_table-digests.json` NOT COMPARABLE (not frozen for A3).
- `git log c7886db..HEAD -- modules`: only `c4e6530` (storage). No pipeline code change since the last Phase 15 plan.

## Deviation and risks

- Stage 3b's local checkpoint path is a local-only deviation (the course config needs cluster HDFS).
- Researcher counts on any rerun with the model differ by the number of pairs the model decides; a count change alone is not a regression signal.
- The Hadoop local runner left empty directories under `/tmp/hadoop-<user>/mapred/local/localRunner/` (0 B).
