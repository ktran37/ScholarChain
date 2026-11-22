#!/usr/bin/env python3
"""Fail-before evidence for the experiment code (owner: experiment-engineer; rule
experiment-mutants/1). The code is new, so "before" is shown by mutation: each mutant is ONE
literal change in a temporary copy of experiments/ and load-tests/ that removes one guarantee
(the query cap, create-only writes, "not recorded", the TEMPORARY FILES REMAIN check, the
read-only AWS policy, ...). The guarding tests must pass on the unmodified copy (baseline) and
fail on every mutant (killed). Offline; the repository is never modified.

Usage: python3 -I experiments/tests/mutants.py [--only M1,M3]
Prints one line per mutant and a summary; exit 0 when the baseline passes and every mutant is killed.
"""

import argparse
import os
import shutil
import subprocess
import sys
import tempfile

TESTS = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(TESTS))

# id, file (relative to the copy root), exact old text, new text, guarding tests
MUTANTS = [
    ("M1", "experiments/lib/sc_experiment.py", "if self.issued >= self.max_total:", "if False:",
     ["test_lib.QueryBudgetTest"]),
    ("M2", "experiments/lib/sc_experiment.py", "if cap is not None and self._level.get(level, 0) >= cap:", "if False:",
     ["test_lib.QueryBudgetTest.test_level_caps_and_total_cap_both_hold"]),
    ("M3", "experiments/lib/sc_experiment.py", "os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644",
     "os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o644", ["test_lib.RawStoreTest"]),
    ("M4", "experiments/lib/sc_experiment.py", "            self._sealed = True", "            pass",
     ["test_lib.RawStoreTest.test_seal_writes_sha256sums_once_and_refuses_later_writes"]),
    ("M5", "experiments/lib/sc_summarize.py", "            framework[name] = NOT_RECORDED",
     "            framework[name] = {k: 0 for k in FRAMEWORK_KEYS}",
     ["test_summarize.HadoopSummaryTest", "test_stages.StageTest.test_four_stages_form_one_experiment"]),
    ("M6", "experiments/lib/sc_summarize.py", "if TEMP_FILES_MARKER in line]", "if False]",
     ["test_summarize.StepLogTest", "test_stages.StageTest.test_four_stages_form_one_experiment"]),
    ("M7", "experiments/lib/sc_summarize.py", "enumerate(stderr_text.splitlines(), 1) if TEMP_FILES_MARKER",
     "enumerate((stdout_text or '').splitlines(), 1) if TEMP_FILES_MARKER", ["test_summarize.StepLogTest"]),
    ("M8", "experiments/lib/sc_tools.py", "        if (service, op) not in READ_ALLOW:", "        if False:",
     ["test_lib.ToolPolicyTest.test_mutating_aws_operations_are_refused_before_any_call"]),
    ("M10", "experiments/lib/sc_experiment.py", "if not isinstance(total_queries, int) or total_queries < 0:", "if False:",
     ["test_lib.CountersAndContextTest.test_counters_refuse_bad_values"]),
    ("M11", "load-tests/query_load.py", "if not budget.acquire(level=level_idx):", "if not budget.acquire():",
     ["test_e2e.QueryLoadTest.test_level_and_total_caps_hold_exactly"]),
    ("M12", "load-tests/query_load.py", "if sum(q for _, q in levels) > ctx.max_total_queries:", "if False:",
     ["test_e2e.QueryLoadTest.test_levels_above_total_cap_refused_before_any_request"]),
    ("M13", "experiments/embedding/backlog.py", "if a.count > ctx.max_total_queries:", "if False:",
     ["test_e2e.EmbeddingBacklogTest.test_query_cap_below_count_is_refused_before_any_send"]),
    ("M14", "load-tests/query_load.py", "            if not gate.reserve():", "            if False:",
     ["test_e2e.QueryLoadTest.test_cost_stop_rule_stops_without_explain"]),
    ("M15", "experiments/pipeline/stage_run.py", "            if lines.get(k) != [want]:", "            if False:",
     ["test_stages.StageTest.test_er_refuses_a_record_with_another_command"]),
    ("M16", "experiments/pipeline/stage_run.py", "        if not git_record_ready(a.record):", "        if False:",
     ["test_stages.StageTest.test_untracked_record_refuses_before_any_script"]),
    ("M17", "experiments/pipeline/stage_run.py", "            if not os.path.isfile(fp) or sha256_file(fp) != h:",
     "            if False:", ["test_stages.StageTest.test_er_refuses_when_previous_raw_file_changed"]),
    ("M18", "experiments/pipeline/stage_run.py",
     "        if not unchanged_since(prev[\"headSha\"], a.experiment, previous_root()):", "        if False:",
     ["test_stages.StageTest.test_er_refuses_when_code_changed_since_previous_stage"]),
    ("M19", "experiments/pipeline/stage_run.py", "            if self.tf.get(k) != v:", "            if False:",
     ["test_stages.StageTest.test_terraform_output_change_between_stages_is_refused"]),
    ("M20", "experiments/pipeline/stage_run.py", "    if rr.get(\"status\") != \"SUCCEEDED\":", "    if False:",
     ["test_stages.StageTest.test_er_refuses_without_a_succeeded_run_record"]),
    ("M21", "experiments/derive/redact_raw.py", "    (\"ipv4\",",
     "    (\"bare12\", re.compile(r\"\\b\\d{12}\\b\"), \"<ACCOUNT-ID>\"),\n    (\"ipv4\",",
     ["test_redact.RedactTest.test_identifiers_go_and_every_number_and_timestamp_stays"]),
    ("M22", "experiments/retrieval/modes.py", "    m[\"mrr\"] = 1.0 / (first + 1) if first is not None else 0.0",
     "    m[\"mrr\"] = 1.0 / max(first, 1) if first is not None else 0.0", ["test_retrieval.MetricsTest"]),
    ("M23", "load-tests/query_load.py", "        questions = [q for q in json.load(f)[\"queries\"] if q[\"kind\"] in kinds]",
     "        questions = list(json.load(f)[\"queries\"])", ["test_e2e.QueryLoadTest.test_level_and_total_caps_hold_exactly"]),
    ("M24", "experiments/retrieval/modes.py", "    if len(queries) > ctx.max_total_queries:", "    if False:",
     ["test_e2e.RetrievalModesTest.test_query_set_larger_than_cap_is_refused"]),
    ("M25", "experiments/pipeline/combine_stages.py", "        if not prev or not os.path.realpath(d0).endswith(prev):",
     "        if False:", ["test_stages.StageTest.test_combine_reports_a_broken_chain"]),
    ("M26", "experiments/lib/sc_summarize.py", "                 else NOT_RECORDED,",
     "                 else 0,", ["test_stages.LoaderSummaryTest"]),
    ("M27", "experiments/lib/sc_experiment.py", "    if present and not offline:", "    if False:",
     ["test_lib.CountersAndContextTest.test_overrides_in_a_live_run_are_refused"]),
    ("M28", "experiments/lib/sc_tools.py",
     "        env = scrubbed_env({\"AWS_PAGER\": \"\", \"AWS_MAX_ATTEMPTS\": \"1\" if kind == \"write\" else \"3\"})",
     "        env = dict(os.environ)", ["test_lib.ToolPolicyTest.test_read_calls_use_the_read_profile_and_are_journalled"]),
    ("M29", "experiments/lib/sc_summarize.py", "if (b.get(\"provenance\") or {}).get(\"runId\") == hadoop_run_id and",
     "if True and", ["test_summarize.CapacityAndScalingTest.test_chain_run_pickers",
                     "test_stages.ChainTest.test_second_er_and_spark_runs_under_one_snapshot_pick_this_chain"]),
    ("M30", "experiments/lib/sc_summarize.py", "    return hadoop_run_id in ins and er_run_id in ins", "    return True",
     ["test_stages.ChainTest.test_second_er_and_spark_runs_under_one_snapshot_pick_this_chain"]),
    ("M31", "experiments/pipeline/stage_run.py", "            if got != want:", "            if False:",
     ["test_stages.ChainTest.test_staged_input_changed_between_stages_is_refused"]),
    ("M32", "experiments/lib/sc_vectors.py", "    if led[\"used\"] + this_run_max > PROJECT_CAP:", "    if False:",
     ["test_e2e.EmbeddingBacklogTest.test_vector_cap_preflight_refuses_before_any_send"]),
    ("M33", "experiments/lib/sc_vectors.py", "    eff = min(manifest_cap, PROJECT_CAP - led[\"used\"])", "    eff = manifest_cap",
     ["test_stages.ChainTest.test_loader_cap_comes_from_the_remaining_vector_budget"]),
    ("M34", "experiments/pipeline/stage_run.py", "    except Exception as e:  # review finding 6",
     "    except ExperimentError as e:  # review finding 6",
     ["test_stages.ChainTest.test_a_crash_after_the_script_ran_is_failed_and_sealed"]),
    ("M35", "experiments/lib/sc_query.py", "    if rec.get(\"postStatus\") in (400, 401, 403, 404, 409, 413, 415, 422, 429):",
     "    if rec.get(\"postStatus\") in (0, 500, 502, 503, 504, 400, 401, 403, 404, 409, 413, 415, 422, 429):",
     ["test_retrieval.ModelCostTest"]),
    ("M36", "experiments/lib/sc_summarize.py", "        totals[k] = (sum(int(v) for v in vals) if counted and all(",
     "        totals[k] = (sum(int(v or 0) for v in vals) if True or all(",
     ["test_summarize.CapacityAndScalingTest.test_drain_time_and_worker_runs"]),
    ("M37", "experiments/retrieval/modes.py", "            if got != NOT_RECORDED and got != expected:", "            if False:",
     ["test_e2e.RetrievalModesTest.test_another_served_run_stops_e_after_the_first_answer"]),
    ("M38", "experiments/retrieval/modes.py", "            if q.get(\"kind\") == \"text-style\":", "            if False:",
     ["test_retrieval.MetricsTest.test_text_style_relevance_is_by_work_identity_not_by_name"]),
    ("M39", "experiments/derive/redact_raw.py", "            if kind == \"ipv4\" and not ADDRESS_HINT.search(",
     "            if False and not ADDRESS_HINT.search(",
     ["test_redact.RedactTest.test_ipv4_like_value_outside_an_address_context_fails_the_check"]),
    ("M40", "experiments/derive/redact_raw.py", "                if sb.get((i, p)) != v:", "                if False:",
     ["test_redact.RedactTest.test_a_changed_numeric_string_fails_the_check"]),
    ("M41", "experiments/pipeline/combine_stages.py", "    if offline and not a.allow_offline_test_run:", "    if False:",
     ["test_stages.StageTest.test_four_stages_form_one_experiment"]),
    ("M42", "experiments/lib/sc_summarize.py", "EVIDENCE_LOOKUP_COUNTERS = (\"created\", \"unchanged\", \"replaced\", ",
     "EVIDENCE_LOOKUP_COUNTERS = (\"created\", \"unchanged\", ", ["test_summarize.CapacityAndScalingTest.test_evidence_lookup_writes"]),
    ("M43", "experiments/retrieval/modes.py", "                if tools.s3_get_object(b, k, rel) == 0:", "                if False:",
     ["test_e2e.RetrievalModesTest.test_runs_frozen_set_once_each_and_scores_three_views"]),
    ("M44", "experiments/lib/sc_vectors.py", "    if pinned is not None:", "    if False:",
     ["test_stages.ChainTest.test_a_rerun_of_the_same_spark_run_reuses_its_pinned_cap"]),
    ("M45", "experiments/lib/sc_vectors.py", "            k = key if key[1] else (\"loader-dir\", d)",
     "            k = (\"loader-dir\", d)", ["test_stages.ChainTest.test_a_rerun_of_the_same_spark_run_reuses_its_pinned_cap"]),
    ("M46", "experiments/pipeline/stage_run.py",
     "\"--max-vectors\", str(a.loader_max_vectors), \"--vector-cap\", str(vector_cap)]",
     "\"--max-vectors\", str(a.loader_max_vectors)]", ["test_stages.StageTest.test_four_stages_form_one_experiment"]),
    ("M47", "experiments/lib/sc_summarize.py", "\"vectorCap\": cap if cap is not None else \"absent (the load ran without a cap)\",",
     "\"vectorCap\": cap if cap is not None else 0,", ["test_stages.LoaderSummaryTest"]),
    # P15-WO-07c: F1 retry rule, F2 withheld of an ALREADY_LOADED pass, F3 ledger under-counts
    ("M48", "experiments/pipeline/stage_run.py", "        if _strip_flags(cmd) != _strip_flags(o.get(\"command\") or []):",
     "        if False:", ["test_retry.RetryRuleTest.test_a_retry_that_changes_anything_else_is_refused"]),
    ("M49", "experiments/pipeline/stage_run.py", "        if status != \"A\":", "        if False:",
     ["test_retry.RetryRuleTest.test_other_changes_are_refused"]),
    ("M51", "experiments/lib/sc_summarize.py", "    if not wrote:", "    if False:",
     ["test_stages.LoaderSummaryTest.test_an_already_loaded_pass_never_reports_zero_withheld",
      "test_retry.RetryRunTest.test_a4_retry_resumes_and_reports_withheld_from_the_writing_pass"]),
    ("M52", "experiments/pipeline/combine_stages.py", "    w = loader.get(\"withheldFromWritingPass\")", "    w = None",
     ["test_retry.RetryRunTest.test_a4_retry_resumes_and_reports_withheld_from_the_writing_pass"]),
    ("M53", "experiments/lib/sc_vectors.py", "        n = max(int(w or 0), min(int(sent if sent is not None else 3), 3))",
     "        n = int(w) if w is not None else 3", ["test_retry.LedgerFixesTest.test_c_and_f_count_max_of_written_and_accepted"]),
    ("M54", "experiments/lib/sc_vectors.py", "    if res is None and \"--stage\" in argv",
     "    if False and \"--stage\" in argv",
     ["test_retry.LedgerFixesTest.test_a_loader_dir_without_stage_result_counts_the_cap_it_ran_with"]),
    ("M55", "experiments/lib/sc_vectors.py", "    if lost:", "    if False:",
     ["test_retry.LedgerFixesTest.test_a_run_record_without_its_raw_dir_refuses"]),
    # P15-WO-07d (review of P15-WO-07c findings 1-4, 7)
    ("M56", "experiments/pipeline/stage_run.py", "if out == o.get(\"outputDir\") or not OUT_RE.match(out) or not out.startswith(",
     "if out == o.get(\"outputDir\") or not out.startswith(",
     ["test_retry.RetryRuleTest.test_a_retry_outputdir_outside_the_ledger_form_is_refused"]),
    ("M57", "experiments/lib/sc_vectors.py", "            if os.path.isdir(d) and all(", "            if False and all(",
     ["test_retry.LedgerFixesTest.test_a_run_record_outputdir_of_any_form_is_counted"]),
    ("M58", "experiments/pipeline/stage_run.py", "        same = [o for o in originals if o.get(\"id\") == canonical and ",
     "        same = [o for o in originals if ",
     ["test_retry.RetryRuleTest.test_a_second_retry_is_compared_with_the_canonical_manifest"]),
    ("M59", "experiments/lib/sc_vectors.py", "    if not summ and prog == \"backlog.py\":", "    if False:",
     ["test_retry.LedgerFixesTest.test_c_counts_messages_sent_and_runs_without_summary_count_their_upper_bound"]),
    ("M60", "experiments/lib/sc_vectors.py", "        n = max(int(w or 0), int(sent or 0), int(acc or 0))",
     "        n = max(int(w or 0), int(acc or 0))",
     ["test_retry.LedgerFixesTest.test_c_counts_messages_sent_and_runs_without_summary_count_their_upper_bound"]),
    ("M61", "experiments/lib/sc_summarize.py",
     "    base.update({\"vectorsWithheldByCap\": withheld if isinstance(withheld, (int, float)) and not isinstance(withheld, bool)",
     "    base.update({\"vectorsWithheldByCap\": withheld if True",
     ["test_retry.LedgerFixesTest.test_a_null_withheld_counter_is_not_recorded"]),
    # P15-WO-25: the staged Spark-runtime objects (bounded-run/<env>/inputs/spark-runtime/, P15-WO-24)
    ("M62", "experiments/pipeline/stage_run.py", "        if not spark_runtime_subset(cur):", "        if False:",
     ["test_retry_a_r3.AAttempt3ChainTest.test_a_spark_run_without_runtime_checksums_is_failed"]),
    ("M63", "experiments/pipeline/stage_run.py", "                self.require_spark_runtime(self.last_summary)",
     "                pass", ["test_retry_a_r3.AAttempt3ChainTest.test_a_spark_run_without_runtime_checksums_is_failed"]),
    ("M64", "experiments/pipeline/stage_run.py",
     "if isinstance(k, str) and k.startswith(SPARK_RUNTIME_PREFIX)}", "if isinstance(k, str)}",
     ["test_retry_a_r3.SparkRuntimeScriptCheckTest.test_subset_matches_by_prefix_only",
      "test_retry_a_r3.AAttempt3ChainTest.test_the_attempt3_chain_is_one_experiment_and_compares_the_runtime"]),
    ("M65", "experiments/pipeline/stage_run.py", "            return SPARK_RUNTIME_SCRIPT_MARK in f.read()",
     "            return True", ["test_retry_a_r3.SparkRuntimeScriptCheckTest"]),
    ("M66", "experiments/pipeline/stage_run.py",
     "        self.stage_checksums = cs if isinstance(cs, dict) and cs else NOT_RECORDED",
     "        self.stage_checksums = NOT_RECORDED",
     ["test_retry_a_r3.AAttempt3ChainTest.test_the_attempt3_chain_is_one_experiment_and_compares_the_runtime",
      "test_retry_a_r3.AAttempt3ChainTest.test_a_spark_run_without_runtime_checksums_is_failed"]),
    # P15-WO-27: SendMessageBatch input from a private temp file (C raw-run-01: /dev/stdin, 0 of 300 sent),
    # the per-document numeric-string check, and A's attempt-4 restart
    ("M67", "experiments/lib/sc_tools.py", "[\"--cli-input-json\", \"file://\" + path]",
     "[\"--cli-input-json\", \"file:///dev/stdin\"]",
     ["test_lib.ToolPolicyTest.test_send_input_comes_from_a_private_temp_file_that_is_removed",
      "test_e2e.EmbeddingBacklogTest.test_sends_exactly_count_messages_and_sees_scale_out_and_in",
      "test_e2e.FailureRecoveryTest"]),
    ("M68", "experiments/lib/sc_tools.py", "getattr(os, \"O_NOFOLLOW\", 0), 0o600)", "getattr(os, \"O_NOFOLLOW\", 0), 0o644)",
     ["test_lib.ToolPolicyTest.test_send_input_comes_from_a_private_temp_file_that_is_removed"]),
    ("M69", "experiments/lib/sc_tools.py", "            shutil.rmtree(tmp_dir, ignore_errors=True)", "            pass",
     ["test_lib.ToolPolicyTest.test_send_input_comes_from_a_private_temp_file_that_is_removed"]),
    ("M70", "experiments/derive/redact_raw.py",
     "            sb = {(i, p): v for i, d in enumerate(rb) for p, v in _leaves(d)}",
     "            sb = {(0, p): v for i, d in enumerate(rb) for p, v in _leaves(d)}",
     ["test_redact.RedactTest.test_json_lines_with_a_number_and_text_at_one_path_pass_for_an_identical_copy"]),
    ("M71", "experiments/derive/redact_raw.py", "            if len(ra) != len(rb):", "            if False:",
     ["test_redact.RedactTest.test_json_lines_with_a_number_and_text_at_one_path_pass_for_an_identical_copy"]),
    ("M72", "experiments/p15-a2-er-10k-r4/manifest.json", "\"target/experiments/p15-a1-hadoop-10k-r4/raw-run-01\",",
     "\"target/experiments/p15-a1-hadoop-10k-r3/raw-run-01\",",
     ["test_retry_a_r4.AAttempt4ManifestsTest.test_the_chain_reads_only_the_r3_outputs"]),
    ("M73", "experiments/p15-a3-spark-10k-r4/manifest.json", "    \"4\",\n", "    \"3\",\n",
     ["test_retry_a_r4.AAttempt4ManifestsTest", "test_retry_a_r4.AAttempt4ChainTest"]),
    # P15-WO-27: ledger /2 (C sends the CLI refused before any request) and C's retry manifest
    ("M74", "experiments/lib/sc_vectors.py", "        refused = min(never_sent(d), cnt)", "        refused = 0",
     ["test_retry.LedgerFixesTest.test_c_sends_the_cli_refused_before_any_request_count_zero",
      "test_retry_c_r2.CRetryRunTest"]),
    ("M75", "experiments/lib/sc_vectors.py", "    if len(rows) > len(sends):", "    if False:",
     ["test_retry.LedgerFixesTest.test_c_sends_that_may_have_reached_sqs_still_count"]),
    ("M76", "experiments/lib/sc_vectors.py",
     "                and \"ParamValidation\" in str(call.get(\"stderrHead\") or \"\") and isinstance(",
     "                and isinstance(", ["test_retry.LedgerFixesTest.test_c_sends_that_may_have_reached_sqs_still_count"]),
    ("M77", "experiments/p15-c-embedding-backlog-r2/manifest.json",
     "  \"outputDir\": \"target/experiments/p15-c-embedding-backlog-r2/raw-run-01\"",
     "  \"outputDir\": \"target/experiments/p15-c-embedding-backlog/raw-run-01\"", ["test_retry_c_r2.CRetryManifestTest"]),
    # P15-WO-33: worker batch_run runs, scaling events, the stored check, redaction rule 3, the cluster ID, r5 and C-r3
    ("M78", "experiments/lib/sc_summarize.py", "        elif not c:", "        elif False:",
     ["test_wo33_fixes.WorkerRunsTest.test_an_excluded_run_does_not_turn_the_totals_into_not_recorded"]),
    ("M79", "experiments/lib/sc_summarize.py",
     "        if t0 is not None and started is not None and started < t0:", "        if False:",
     ["test_wo33_fixes.WorkerRunsTest.test_a_run_that_started_before_the_experiment_is_listed_apart"]),
    ("M80", "experiments/lib/sc_summarize.py",
     "        if window and (t is None or (lo and t < lo) or (hi and t > hi)):", "        if False:",
     ["test_wo33_fixes.ScalingEventsTest.test_activities_outside_the_window_are_left_out",
      "test_e2e.EmbeddingBacklogTest.test_sends_exactly_count_messages_and_sees_scale_out_and_in"]),
    ("M81", "experiments/lib/sc_summarize.py", "        elif m and prev is not None:", "        elif False:",
     ["test_wo33_fixes.ScalingEventsTest.test_c_r2_activities_count_one_scale_out_and_one_scale_in",
      "test_e2e.EmbeddingBacklogTest.test_sends_exactly_count_messages_and_sees_scale_out_and_in"]),
    ("M82", "experiments/lib/sc_summarize.py", "    rows.sort(key=lambda r: (r[0] is None, ",
     "    rows.sort(key=lambda r: (str(r[1].get('StartTime')), ",
     ["test_wo33_fixes.ScalingEventsTest.test_the_order_is_by_parsed_time_not_by_text"]),
    ("M83", "experiments/lib/sc_summarize.py", "        if to is not None and a.get(\"StatusCode\") == \"Successful\":",
     "        if to is not None:", ["test_wo33_fixes.ScalingEventsTest.test_a_failed_activity_does_not_move_the_derived_count"]),
    ("M84", "experiments/embedding/common.py",
     "WORKER_RUN_FILTER = '\"batch_run\"'",
     "WORKER_RUN_FILTER = '\"embedding_worker_run\"'",
     ["test_wo33_fixes.CollectAfterTest", "test_e2e.EmbeddingBacklogTest.test_sends_exactly_count_messages_and_sees_scale_out_and_in"]),
    ("M85", "experiments/embedding/backlog.py", "          and stored[\"result\"] != \"fail\")", "          )",
     ["test_e2e.EmbeddingBacklogTest.test_a_recorded_stored_mismatch_exits_3"]),
    ("M86", "experiments/embedding/backlog.py", "    if not ok:", "    if False:",
     ["test_e2e.EmbeddingBacklogTest.test_no_scaling_seen_exits_3_with_the_failing_values"]),
    ("M87", "experiments/embedding/backlog.py", "        missing = w + a < accepted",
     "        missing = w < accepted",
     ["test_e2e.EmbeddingBacklogTest.test_already_stored_counts_toward_the_stored_check"]),
    ("M94", "experiments/embedding/backlog.py", "        result = \"fail\" if (missing or over_written) else \"pass\"",
     "        result = \"fail\" if (w + a != accepted) else \"pass\"",
     ["test_e2e.EmbeddingBacklogTest.test_a_sum_above_accepted_from_redelivery_is_reported_not_failed"]),
    ("M95", "experiments/embedding/backlog.py", "        over_written = w > accepted", "        over_written = False",
     ["test_e2e.EmbeddingBacklogTest.test_more_written_than_accepted_exits_3"]),
    ("M96", "experiments/lib/sc_summarize.py",
     "        if doc.get(\"event\") == \"batch_run\" and doc.get(\"family\") == family:",
     "        if doc.get(\"event\") == \"batch_run\":",
     ["test_wo33_fixes.CollectAfterTest", "test_wo33_fixes.WorkerRunsTest.test_other_families_and_the_old_invented_line_are_not_worker_runs"]),
    ("M88", "experiments/derive/redact_raw.py", "    known = [(\"known-account-id\",", "    known = [] and [(\"known-account-id\",",
     ["test_wo33_fixes.RedactEscapedAccountTest.test_the_account_goes_from_escaped_account_fields_and_known_account_runs"]),
    ("M89", "experiments/derive/redact_raw.py",
     "\\\\*\"\\s*:\\s*\\\\*\")'", "\"\\s*:\\s*\")'",
     ["test_wo33_fixes.RedactEscapedAccountTest.test_an_escaped_account_field_alone_makes_the_account_known"]),
    ("M90", "experiments/derive/redact_raw.py", "r\"(?<!\\d)%s(?!\\d)\" % re.escape(a)", "r\"%s\" % re.escape(a)",
     ["test_wo33_fixes.RedactEscapedAccountTest.test_the_account_goes_from_escaped_account_fields_and_known_account_runs"]),
    ("M91", "experiments/pipeline/collect_pipeline.py", "j-[0-9A-Z]{8,}(?![0-9A-Za-z])", "j-[0-9A-Z]{8,14}(?![0-9A-Za-z])",
     ["test_wo33_fixes.ClusterIdTest.test_the_whole_cluster_id_is_kept"]),
    ("M92", "experiments/p15-a2-er-10k-r5/manifest.json", "\"target/experiments/p15-a1-hadoop-10k-r5/raw-run-01\",",
     "\"target/experiments/p15-a1-hadoop-10k-r4/raw-run-01\",",
     ["test_retry_a_r5.AAttempt5ManifestsTest.test_the_chain_reads_only_the_r3_outputs"]),
    ("M93", "experiments/p15-c-embedding-backlog-r3/manifest.json",
     "  \"outputDir\": \"target/experiments/p15-c-embedding-backlog-r3/raw-run-01\"",
     "  \"outputDir\": \"target/experiments/p15-c-embedding-backlog-r2/raw-run-01\"", ["test_retry_c_r3.CRetry3ManifestTest"]),
    # P15-WO-37: D's scaling window and baseline (review F3/C3; M97 restores the exact pre-fix call), E's
    # vector subset, query-set rule /4 (SAFE names)
    ("M97", "load-tests/query_load.py",
     "S.scaling_events(acts or {}, baseline_desired=baseline_desired, window=(s0, s1),\n"
     "                                            not_before=baseline_at)", "S.scaling_events(acts or {})",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_scaling_is_counted_in_the_window_from_the_baseline"]),
    ("M98", "load-tests/query_load.py", "baseline_desired=base.get(\"desired\", NOT_RECORDED),\n",
     "baseline_desired=NOT_RECORDED,\n",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_scaling_is_counted_in_the_window_from_the_baseline"]),
    ("M99", "load-tests/query_load.py", "    base = service_sample(tools, tf, samples, \"baseline\")\n",
     "    base = {}\n",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_the_service_is_sampled_before_the_first_level_and_around_each_level"]),
    ("M100", "load-tests/query_load.py", "                    budget_stops[clients] = budget_stops.get(clients, 0) + 1",
     "                    pass", ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_clients_stopped_by_the_model_budget_are_counted_per_level"]),
    ("M101", "experiments/retrieval/modes.py", "or not ld.get(\"passWroteVectors\"):", ":",
     ["test_wo37_d_e_on_a.ERetrievalOnATest.test_a_vector_cap_source_that_wrote_no_vectors_is_refused_before_any_query"]),
    ("M102", "experiments/retrieval/modes.py",
     "            limits.append(\"vectors-only and fused scores measure retrieval over a capped SUBSET",
     "            (\"vectors-only and fused scores measure retrieval over a capped SUBSET",
     ["test_wo37_d_e_on_a.ERetrievalOnATest.test_e_r1_records_the_vector_subset_forms_and_controls"]),
    ("M103", "experiments/retrieval/modes.py", "if (v.get(\"metadata\") or {}).get(\"runId\") == run_id]", "]",
     ["test_wo37_d_e_on_a.ERetrievalOnATest.test_e_r1_records_the_vector_subset_forms_and_controls"]),
    ("M104", "experiments/retrieval/build_queryset.py", "and counts.get(toks[-1], 0) == 1\n", "\n",
     ["test_wo37_d_e_on_a.QuerySetRule4SyntheticTest.test_only_records_whose_every_author_is_safe_are_used"]),
    ("M105", "experiments/retrieval/build_queryset.py", "                and toks[-1] not in words)", "                )",
     ["test_wo37_d_e_on_a.QuerySetRule4SyntheticTest.test_only_records_whose_every_author_is_safe_are_used"]),
    ("M106", "experiments/retrieval/build_queryset.py", "PERSON_RE = re.compile(r\"<(?:author|editor)[^>]*>(.*?)</(?:author|editor)>\")",
     "PERSON_RE = re.compile(r\"<(?:author)[^>]*>(.*?)</(?:author)>\")",
     ["test_wo37_d_e_on_a.QuerySetRule4SyntheticTest.test_only_records_whose_every_author_is_safe_are_used"]),
    ("M107", "experiments/retrieval/build_queryset.py", "        if hashlib.sha256(data).hexdigest() != want:", "        if False:",
     ["test_wo37_d_e_on_a.QuerySetRule4SyntheticTest.test_a_changed_enrichment_sample_is_refused"]),
    # P15-WO-37a: C1 cost settle and call-log sum, C3 rule /5, finding 4 pre-baseline window, finding 5 subset checks
    ("M108", "experiments/lib/sc_query.py", "        why = counters_clean(ex)", "        why = None",
     ["test_retrieval.ModelCostTest.test_only_clean_model_calls_settle_at_the_counters",
      "test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_retried_model_calls_settle_at_the_worst_case_and_the_call_log_is_summed"]),
    ("M109", "experiments/lib/sc_query.py", "        if m.get(\"attempts\") != 1:", "        if False:",
     ["test_retrieval.ModelCostTest.test_only_clean_model_calls_settle_at_the_counters",
      "test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_retried_model_calls_settle_at_the_worst_case_and_the_call_log_is_summed",
      "test_wo37_d_e_on_a.ERetrievalOnATest.test_e_settles_retried_queries_at_the_worst_case"]),
    ("M110", "load-tests/query_load.py",
     "out[\"modelCallCosts\"] = (S.model_call_costs(events, workflows=workflows) if events is not None",
     "out[\"modelCallCosts\"] = (NOT_RECORDED if True",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_retried_model_calls_settle_at_the_worst_case_and_the_call_log_is_summed"]),
    ("M111", "experiments/lib/sc_summarize.py", "        if nb is not None and (t is None or t < nb):", "        if False:",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_activities_before_the_baseline_are_listed_apart_and_never_seed_from"]),
    ("M112", "experiments/lib/sc_summarize.py", "\"kindNotRecorded\": sum(1 for e in out if e[\"kind\"] == NOT_RECORDED),",
     "\"kindNotRecorded\": 0,", ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_events_of_an_underivable_kind_are_counted"]),
    ("M113", "load-tests/query_load.py", "                                            not_before=baseline_at)",
     "                                            not_before=None)",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_activities_before_the_baseline_are_listed_apart_and_never_seed_from"]),
    ("M114", "experiments/retrieval/modes.py", "        if run != expected_run:", "        if False:",
     ["test_wo37_d_e_on_a.ERetrievalOnATest.test_a_vector_cap_pass_of_another_spark_run_is_refused_before_any_query"]),
    ("M115", "experiments/retrieval/modes.py",
     "subset[\"listedMatchesPut\"] = (total == subset[\"vectorsPut\"]) if isinstance(total, int) else NOT_RECORDED",
     "subset[\"listedMatchesPut\"] = True", ["test_wo37_d_e_on_a.ERetrievalOnATest.test_listed_vectors_are_compared_with_the_vectors_put"]),
    ("M116", "experiments/retrieval/modes.py",
     "share_text = (\"%.2f%%\" % (100.0 * share)) if isinstance(share, (int, float)) else \"share not recorded\"",
     "share_text = \"%.2f%%\" % (100.0 * share)",
     ["test_wo37_d_e_on_a.ERetrievalOnATest.test_a_share_that_is_not_recorded_is_reported_not_formatted"]),
    ("M117", "experiments/retrieval/build_queryset.py", "              if (v.get(\"metadata\") or {}).get(\"runId\") == run_id}",
     "              }", ["test_wo37_d_e_on_a.QuerySetRule5SyntheticTest.test_only_loaded_works_of_the_served_run_not_used_by_rule_4"]),
    ("M118", "experiments/retrieval/build_queryset.py",
     "if w[\"type\"] in TYPES and w[\"authors\"] and w[\"key\"] not in used_keys:",
     "if w[\"type\"] in TYPES and w[\"authors\"]:",
     ["test_wo37_d_e_on_a.QuerySetRule5SyntheticTest.test_only_loaded_works_of_the_served_run_not_used_by_rule_4"]),
    ("M119", "experiments/retrieval/build_queryset.py", "    if hashlib.sha256(data).hexdigest() != listing_sha256:",
     "    if False:", ["test_wo37_d_e_on_a.QuerySetRule5SyntheticTest.test_a_listing_that_is_not_the_pinned_one_is_refused"]),
    ("M120", "experiments/retrieval/modes.py", "            calllog = collect_call_log(tools, ctx.started_at, ended,",
     "            calllog = NOT_RECORDED or collect_call_log(tools, ctx.started_at, ended,", ["test_wo37_d_e_on_a.ERetrievalOnATest.test_e_settles_retried_queries_at_the_worst_case"]),
    # P15-WO-37b: N1 planner record, N2 missing lines and lower bound
    ("M121", "experiments/lib/sc_query.py",
     "    if ex.get(\"plannerFailure\") and not any(isinstance(m, dict) and m.get(\"stage\") == \"planner\" for m in models):",
     "    if ex.get(\"plannerFailure\"):",
     ["test_retrieval.ModelCostTest.test_a_rejected_plan_after_a_one_attempt_planner_call_settles_at_the_counters",
      "test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_a_rejected_plan_after_a_clean_planner_call_settles_at_the_counters"]),
    ("M122", "experiments/lib/sc_summarize.py", "    missing = not recs and isinstance(workflows, int) and workflows > 0",
     "    missing = False", ["test_retrieval.ModelCallCostsTest",
                            "test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_clean_model_calls_settle_at_the_counters"]),
    ("M123", "experiments/lib/sc_summarize.py", "\"isLowerBound\": len(costs) != len(nums),", "\"isLowerBound\": False,",
     ["test_retrieval.ModelCallCostsTest.test_a_line_without_a_cost_makes_the_sum_a_lower_bound"]),
    ("M124", "load-tests/query_load.py", "        sleep(a.log_settle_seconds)\n", "        pass\n",
     ["test_wo37_d_e_on_a.DCollectorScalingWindowTest.test_logs_are_read_after_the_settle_delay_and_the_note_is_recorded"]),
    # P15-WO-37c: E-r2 headroom and rule /5's loaded titles
    ("M125", "experiments/p15-e-retrieval-modes-r2/manifest.json", "    \"0.66\",\n", "    \"0.55\",\n",
     ["test_wo37c_e_r2.ER2ManifestTest.test_headroom_of_three_worst_case_settles_and_the_bound"]),
    ("M126", "experiments/retrieval/build_queryset.py", "        text = text + loaded\n", "        text = text\n",
     ["test_wo37c_e_r2.ER2RebuildTest"]),
    # P15-WO-37d C5: rule /5's own firewall text
    ("M127", "experiments/retrieval/build_queryset.py", "        firewall = (\"built only from the DBLP A prefix extract, A's enrichment samples and the read-only S3 Vectors \"",
     "        firewall = firewall or (\"built only from the DBLP A prefix extract, A's enrichment samples and the read-only S3 Vectors \"",
     ["test_wo37c_e_r2.ER2RebuildTest"]),
    # P15-WO-40: --hadoop-max-candidates-per-member (K = 0 passes nothing; hadoop stage only; the record quotes K)
    # and the B manifests (K = 5 on B1, bounds to match P15-WO-39, cost arithmetic, B4 cap 8,397)
    ("M128", "experiments/pipeline/stage_run.py", "                args += [CANDIDATE_CAP_FLAG, str(a.candidate_cap)]",
     "                pass", ["test_wo40_b_cap.CandidateCapStageTest.test_b1_passes_k5_to_the_script_and_records_it",
                             "test_wo40_b_cap.BChainTest.test_the_b_chain_is_one_experiment_with_k5_and_the_8397_cap"]),
    ("M129", "experiments/pipeline/stage_run.py", "            if a.candidate_cap > 0:  # K = 0", "            if True:  # K = 0",
     ["test_wo40_b_cap.CandidateCapStageTest.test_k0_command_line_is_exactly_the_one_without_the_flag",
      "test_wo40_b_cap.CandidateCapStageTest.test_an_explicit_zero_passes_nothing"]),
    ("M130", "experiments/pipeline/stage_run.py",
     "            raise ExperimentError(\"%s belongs to the hadoop stage only\" % CANDIDATE_CAP_FLAG, 2)", "            pass",
     ["test_wo40_b_cap.CandidateCapArgsTest.test_the_flag_belongs_to_the_hadoop_stage_only",
      "test_wo40_b_cap.CandidateCapStageTest.test_a_flag_on_a_later_stage_is_refused_before_anything_runs"]),
    ("M131", "experiments/pipeline/stage_run.py", "        if a.hadoop_max_candidates_per_member < 0:", "        if False:",
     ["test_wo40_b_cap.CandidateCapArgsTest.test_a_negative_or_non_integer_k_is_refused"]),
    ("M132", "experiments/pipeline/stage_run.py",
     "            if record_lines(a.record).get(CANDIDATE_CAP_RECORD_KEY) != [str(a.candidate_cap)]:", "            if False:",
     ["test_wo40_b_cap.CandidateCapStageTest.test_b1_refuses_before_any_script_when_the_record_does_not_quote_k"]),
    ("M133", "experiments/pipeline/stage_run.py", "            return CANDIDATE_CAP_FLAG in f.read()", "            return True",
     ["test_wo40_b_cap.CandidateCapScriptCheckTest"]),
    ("M134", "experiments/pipeline/stage_run.py", "            \"hadoopMaxCandidatesPerMember\": args.candidate_cap,",
     "            \"hadoopMaxCandidatesPerMember\": None,",
     ["test_wo40_b_cap.CandidateCapStageTest.test_b1_passes_k5_to_the_script_and_records_it",
      "test_wo40_b_cap.CandidateCapStageTest.test_k0_is_recorded_as_0"]),
    ("M135", "experiments/pipeline/combine_stages.py",
     "\"hadoopMaxCandidatesPerMember\": by.get(\"hadoop\", ({}, {}))[0].get(\"hadoopMaxCandidatesPerMember\", NR),",
     "\"hadoopMaxCandidatesPerMember\": NR,",
     ["test_wo40_b_cap.BChainTest.test_the_b_chain_is_one_experiment_with_k5_and_the_8397_cap", "test_wo40_b_cap.BChainTest.test_a_combined_a_chain_reports_k0"]),
    ("M136", "experiments/pipeline/next_record.py", "            print(\"%s: %s\" % (stage_run.CANDIDATE_CAP_RECORD_KEY, k))",
     "            pass", ["test_wo40_b_cap.BChainTest.test_the_b_chain_is_one_experiment_with_k5_and_the_8397_cap"]),
    ("M137", "experiments/p15-b1-hadoop-50k/manifest.json", "\"--hadoop-max-candidates-per-member\",\n    \"5\"",
     "\"--hadoop-max-candidates-per-member\",\n    \"0\"",
     ["test_wo40_b_cap.BManifestsTest.test_only_b1_passes_k5_and_every_b_manifest_states_the_deviation",
      "test_wo40_b_cap.CandidateCapStageTest.test_b1_passes_k5_to_the_script_and_records_it"]),
    ("M138", "experiments/p15-b4-loader-50k/manifest.json", "\"--vector-cap\",\n    \"8397\"",
     "\"--vector-cap\",\n    \"8600\"", ["test_wo40_b_cap.BManifestsTest.test_b4_cap_is_what_the_ledger_leaves_and_the_chain_shares_the_budget",
                                         "test_wo40_b_cap.BChainTest.test_the_b_chain_is_one_experiment_with_k5_and_the_8397_cap"]),
    ("M139", "experiments/p15-b3-spark-50k/manifest.json", "\"--pipeline-max-minutes\",\n    \"150\"",
     "\"--pipeline-max-minutes\",\n    \"60\"", ["test_wo40_b_cap.BManifestsTest.test_bounds_to_match_p15_wo_39"]),
    ("M140", "experiments/p15-b2-er-50k/manifest.json", "  \"costBoundUsd\": 0.6,", "  \"costBoundUsd\": 0.5,",
     ["test_wo40_b_cap.BManifestsTest.test_cost_bounds_follow_their_arithmetic"]),
    # P15-WO-40a: review F3 (deployed state machine before a capped run; the run records the cap) and F2 (B4 cost)
    ("M141", "experiments/pipeline/stage_run.py", "            if got != CANDIDATE_CAP_EXECUTION_TIMEOUT_SECONDS:",
     "            if False:", ["test_wo40_b_cap.CandidateCapStageTest.test_b1_refuses_before_any_aws_call_while_the_p15_wo_39_state_machine_is_not_deployed"]),
    ("M142", "experiments/pipeline/stage_run.py", "                    self.check_candidate_cap()", "                    pass",
     ["test_wo40_b_cap.CandidateCapStageTest.test_b1_whose_run_does_not_record_the_cap_is_failed"]),
    ("M143", "experiments/pipeline/stage_run.py", "    if rule != CANDIDATE_CAP_BLOCKING_RULE:", "    if False:",
     ["test_wo40_b_cap.CandidateCapProblemsTest", "test_wo40_b_cap.CandidateCapStageTest.test_b1_whose_run_does_not_record_the_cap_is_failed"]),
    ("M144", "experiments/pipeline/stage_run.py", "isinstance(got, bool) and got == k):", "isinstance(got, bool)):",
     ["test_wo40_b_cap.CandidateCapProblemsTest"]),
    ("M145", "experiments/pipeline/stage_run.py", "        if problems:\n            raise ExperimentError(\"hadoop stage: the run",
     "        if False:\n            raise ExperimentError(\"hadoop stage: the run",
     ["test_wo40_b_cap.CandidateCapStageTest.test_b1_whose_run_does_not_record_the_cap_is_failed"]),
    ("M146", "experiments/p15-b4-loader-50k/manifest.json", "  \"costBoundUsd\": 4.01,", "  \"costBoundUsd\": 3.45,",
     ["test_wo40_b_cap.BManifestsTest.test_cost_bounds_follow_their_arithmetic", "test_manifests.ManifestTest"]),
    # P15-WO-40b: the attempt-keyed Hadoop output root (B1 attempt 1 refused by the script; B moves to attempt 6)
    ("M147", "experiments/pipeline/stage_run.py", "            if used:\n                raise ExperimentError(\"hadoop stage: attempt",
     "            if False:\n                raise ExperimentError(\"hadoop stage: attempt",
     ["test_wo40b_attempt.AttemptPreflightStageTest.test_b1_at_attempt_1_after_a1_is_refused_before_any_script",
      "test_wo40b_attempt.AttemptPreflightStageTest.test_b1_is_refused_when_another_stage_or_a_claim_used_attempt_6"]),
    ("M148", "experiments/pipeline/stage_run.py", "\n                and isinstance(doc.get(\"window\"), dict)):", "):",
     ["test_wo40b_attempt.HadoopAttemptUsesTest.test_what_does_not_count"]),
    ("M149", "experiments/pipeline/stage_run.py", "\"attempt-%d.json\" % attempt))):", "\"attempt-%d.json\" % (attempt + 100)))):",
     ["test_wo40b_attempt.HadoopAttemptUsesTest.test_a_claim_of_any_snapshot_counts_and_must_be_a_claim",
      "test_wo40b_attempt.AttemptPreflightStageTest.test_b1_is_refused_when_another_stage_or_a_claim_used_attempt_6"]),
    ("M150", "experiments/pipeline/stage_run.py", "doc.get(\"stage\") == \"hadoop\" and _same_int",
     "doc.get(\"stage\") in (\"hadoop\", \"spark\") and _same_int", ["test_wo40b_attempt.HadoopAttemptUsesTest.test_what_does_not_count"]),
    ("M151", "experiments/pipeline/stage_run.py", "    return isinstance(v, int) and not isinstance(v, bool) and v == n",
     "    return v == n", ["test_wo40b_attempt.HadoopAttemptUsesTest.test_what_does_not_count"]),
    ("M152", "experiments/pipeline/stage_run.py", "        if skip and os.path.realpath(os.path.dirname(p)) == skip:",
     "        if False:", ["test_wo40b_attempt.HadoopAttemptUsesTest.test_the_own_output_dir_is_excluded"]),
    ("M153", "experiments/pipeline/next_record.py", "        if used:\n            sys.exit(", "        if False:\n            sys.exit(",
     ["test_wo40b_attempt.AttemptPreflightStageTest.test_next_record_refuses_a_used_attempt_before_printing_a_record"]),
    ("M154", "experiments/p15-b1-hadoop-50k/manifest.json", "\"--attempt\",\n    \"6\"", "\"--attempt\",\n    \"1\"",
     ["test_wo40b_attempt.BAttemptManifestsTest.test_b1_to_b4_are_attempt_6_and_chained_through_b1_raw_run_02",
      "test_wo40_b_cap.BManifestsTest.test_stage_run_accepts_each_b_command"]),
    ("M155", "experiments/p15-b2-er-50k/manifest.json", "\"target/experiments/p15-b1-hadoop-50k/raw-run-02\",\n    \"--previous-id\"",
     "\"target/experiments/p15-b1-hadoop-50k/raw-run-01\",\n    \"--previous-id\"",
     ["test_wo40b_attempt.BAttemptManifestsTest.test_b1_to_b4_are_attempt_6_and_chained_through_b1_raw_run_02",
      "test_wo40_b_cap.BChainTest.test_the_b_chain_is_one_experiment_with_k5_and_the_8397_cap"]),
    ("M156", "experiments/p15-b1-hadoop-50k/manifest.json", "  \"outputDir\": \"target/experiments/p15-b1-hadoop-50k/raw-run-02\"",
     "  \"outputDir\": \"target/experiments/p15-b1-hadoop-50k/raw-run-01\"",
     ["test_wo40b_attempt.BAttemptManifestsTest.test_b1_to_b4_are_attempt_6_and_chained_through_b1_raw_run_02",
      "test_wo40_b_cap.BManifestsTest.test_the_four_validate_and_are_updated_in_place", "test_manifests.ManifestTest"]),
]


def copy_tree(dst):
    for d in ("experiments", "load-tests"):
        shutil.copytree(os.path.join(REPO, d), os.path.join(dst, d),
                        ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))


def run_tests(root, targets):
    env = dict(os.environ)
    env["SC_EXPERIMENT_LIB_DIR"] = os.path.join(root, "experiments", "lib")
    env["SC_EXPERIMENT_TEST_SCRIPTS_ROOT"] = root
    env["PYTHONDONTWRITEBYTECODE"] = "1"
    p = subprocess.run([sys.executable, "-m", "unittest"] + targets, cwd=TESTS, env=env, capture_output=True,
                       text=True, timeout=600)
    tail = (p.stderr.strip().splitlines() or [""])[-1]
    return p.returncode, tail


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--only", default="")
    a = ap.parse_args()
    only = set(x for x in a.only.split(",") if x)
    chosen = [m for m in MUTANTS if not only or m[0] in only]
    all_targets = sorted({t for m in chosen for t in m[4]})
    tmp = tempfile.mkdtemp(prefix="sc-exp-mutants-")
    problems = killed = 0
    try:
        base = os.path.join(tmp, "baseline")
        copy_tree(base)
        rc, tail = run_tests(base, all_targets)
        print("baseline: exit %d (%s)" % (rc, tail))
        if rc != 0:
            problems += 1
        for mid, rel, old, new, targets in chosen:
            root = os.path.join(tmp, mid)
            copy_tree(root)
            path = os.path.join(root, rel)
            with open(path) as f:
                src = f.read()
            if src.count(old) != 1:
                print("%s: NOT APPLIED (%d matches of the old text in %s)" % (mid, src.count(old), rel))
                problems += 1
                continue
            with open(path, "w") as f:
                f.write(src.replace(old, new))
            rc, tail = run_tests(root, targets)
            ok = rc != 0
            killed += ok
            problems += not ok
            print("%s: %s %s | %r -> %r | %s | %s" % (mid, "KILLED" if ok else "SURVIVED", rel, old.strip(), new.strip(),
                                                    " ".join(targets), tail))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    print("mutants: %d; killed: %d; problems (baseline failures, survivors, not applied): %d" % (len(chosen), killed, problems))
    return 0 if problems == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
