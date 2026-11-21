"""Offline unit tests: create-only raw writes, the query cap, counters and the
read-only AWS policy (no AWS, no network)."""

import json
import os
import stat
import threading
import unittest

import helpers  # noqa: F401  (sets sys.path to the library under test)
from helpers import Sandbox, REPO

import sc_experiment as E
import sc_tools as T


class RawStoreTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox()
        self.store = E.RawStore(self.sb.out)

    def tearDown(self):
        self.sb.close()

    def test_create_only_refuses_an_existing_file(self):
        self.store.write_text("a/raw.json", "first")
        with self.assertRaises(E.ExperimentError) as cm:
            self.store.write_text("a/raw.json", "second")
        self.assertIn("never overwritten", str(cm.exception))
        with open(self.store.path("a/raw.json")) as f:
            self.assertEqual(f.read(), "first")

    def test_create_only_refuses_a_file_written_by_someone_else(self):
        with open(os.path.join(self.sb.out, "pre.txt"), "w") as f:
            f.write("existing")
        with self.assertRaises(E.ExperimentError):
            self.store.write_text("pre.txt", "replacement")
        with open(os.path.join(self.sb.out, "pre.txt")) as f:
            self.assertEqual(f.read(), "existing")

    def test_journal_is_create_only_and_read_only_after_close(self):
        j = self.store.journal("s.jsonl")
        j.append({"a": 1})
        j.append({"a": 2})
        j.close()
        with self.assertRaises(E.ExperimentError):
            self.store.journal("s.jsonl")
        self.assertFalse(os.stat(self.store.path("s.jsonl")).st_mode & stat.S_IWUSR)
        with open(self.store.path("s.jsonl")) as f:
            self.assertEqual([json.loads(x)["a"] for x in f], [1, 2])

    def test_written_files_are_read_only(self):
        self.store.write_json("x.json", {"k": 1})
        self.assertFalse(os.stat(self.store.path("x.json")).st_mode & (stat.S_IWUSR | stat.S_IWGRP | stat.S_IWOTH))

    def test_seal_writes_sha256sums_once_and_refuses_later_writes(self):
        self.store.write_text("b.txt", "bee")
        self.store.write_text("a/c.txt", "sea")
        sums = self.store.seal()
        self.assertEqual(sorted(sums), ["a/c.txt", "b.txt"])
        with open(self.store.path("SHA256SUMS")) as f:
            lines = f.read().splitlines()
        self.assertEqual(lines, ["%s  a/c.txt" % E.sha256_bytes(b"sea"), "%s  b.txt" % E.sha256_bytes(b"bee")])
        with self.assertRaises(E.ExperimentError):
            self.store.write_text("late.txt", "x")
        with self.assertRaises(E.ExperimentError):
            self.store.seal()

    def test_path_traversal_and_absolute_paths_refused(self):
        for bad in ("../x", "/etc/x", "a/../b", "a//b", "./a"):
            with self.assertRaises(E.ExperimentError):
                self.store.write_text(bad, "x")


class QueryBudgetTest(unittest.TestCase):
    def test_cap_is_never_exceeded_under_concurrency(self):
        b = E.QueryBudget(37)
        got = []
        lock = threading.Lock()

        def worker():
            for _ in range(100):
                if b.acquire():
                    with lock:
                        got.append(1)

        ts = [threading.Thread(target=worker) for _ in range(20)]
        for t in ts:
            t.start()
        for t in ts:
            t.join()
        self.assertEqual(len(got), 37)
        self.assertEqual(b.issued, 37)
        self.assertEqual(b.refused, 2000 - 37)

    def test_level_caps_and_total_cap_both_hold(self):
        b = E.QueryBudget(5)
        b.set_level_cap(0, 3)
        b.set_level_cap(1, 10)
        self.assertEqual(sum(b.acquire(0) for _ in range(10)), 3)
        self.assertEqual(sum(b.acquire(1) for _ in range(10)), 2)
        self.assertEqual(b.issued, 5)
        self.assertFalse(b.acquire())

    def test_zero_cap_sends_nothing(self):
        b = E.QueryBudget(0)
        self.assertFalse(b.acquire())
        self.assertEqual(b.issued, 0)


class CountersAndContextTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox()

    def tearDown(self):
        self.sb.close()

    def test_counters_json_has_integer_total_queries(self):
        store = E.RawStore(self.sb.out)
        E.write_counters(store, 7, {"unit": "x"})
        doc = self.sb.json("counters.json")
        self.assertEqual(doc["totalQueries"], 7)
        with self.assertRaises(E.ExperimentError):
            E.write_counters(store, 8)  # create-only: a second counters.json is refused

    def test_counters_refuse_bad_values(self):
        store = E.RawStore(self.sb.out)
        for bad in (-1, 1.5, "3"):
            with self.assertRaises(E.ExperimentError):
                E.write_counters(store, bad)
        with self.assertRaises(E.ExperimentError):
            E.write_counters(store, 1, {"totalQueries": 99})

    def test_context_refuses_without_runner_variables(self):
        env = dict(self.sb.env)
        del env["SC_EXPERIMENT_MAX_TOTAL_QUERIES"]
        with self.assertRaises(E.ExperimentError) as cm:
            E.Context(env)
        self.assertEqual(cm.exception.code, 2)

    def test_context_records_tool_overrides(self):
        ctx = E.Context(self.sb.env)
        self.assertIn("SC_EXPERIMENT_AWS_BIN", ctx.overrides)
        self.assertTrue(ctx.offline_test)

    def test_overrides_in_a_live_run_are_refused(self):
        env = dict(self.sb.env)
        env.update({"SC_EXPERIMENT_REGION": "us-east-1"})
        del env["SC_EXPERIMENT_OFFLINE_TEST"]
        with self.assertRaises(E.ExperimentError) as cm:
            E.Context(env)
        self.assertIn("test-only override", str(cm.exception))

    def test_offline_sentinel_needs_the_offline_region_and_vice_versa(self):
        env = dict(self.sb.env)
        env["SC_EXPERIMENT_REGION"] = "us-east-1"
        with self.assertRaises(E.ExperimentError):
            E.Context(env)
        env = dict(self.sb.env)
        del env["SC_EXPERIMENT_OFFLINE_TEST"]
        with self.assertRaises(E.ExperimentError):
            E.Context(env)

    def test_live_run_without_overrides_is_accepted(self):
        env = {k: v for k, v in self.sb.env.items() if k not in E.TOOL_OVERRIDES and k != E.OFFLINE_SENTINEL}
        env["SC_EXPERIMENT_REGION"] = "us-east-1"
        ctx = E.Context(env)
        self.assertEqual((ctx.overrides, ctx.offline_test), ([], False))


class ToolPolicyTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox()
        os.environ.update({k: v for k, v in self.sb.env.items() if k.startswith(("SC_EXPERIMENT_", "SC_FAKE_"))})
        self.tools = T.Tools(E.RawStore(self.sb.out), "us-east-1", read_profile="ro")

    def tearDown(self):
        self.tools.close()
        self.sb.close()

    def test_mutating_aws_operations_are_refused_before_any_call(self):
        for svc, op in (("sqs", "delete-message"), ("sqs", "purge-queue"), ("ecs", "update-service"),
                        ("s3api", "put-object"), ("s3api", "delete-object"), ("emr", "terminate-clusters"),
                        ("sqs", "start-message-move-task"), ("stepfunctions", "start-execution"),
                        ("ecr", "get-login-password"), ("sts", "assume-role"), ("ssm", "get-parameter"),
                        ("ecs", "describe-task-definition"), ("sqs", "receive-message")):
            with self.assertRaises(E.ExperimentError):
                self.tools.aws_read(svc, op, [])
        with self.assertRaises(E.ExperimentError):
            self.tools.aws_read("s3", "cp", ["s3://b/k", "-"])
        self.assertEqual(self.sb.aws_calls(), [])

    def test_read_calls_use_the_read_profile_and_are_journalled(self):
        self.sb.aws("sqs.get-queue-attributes.json", {"Attributes": {"ApproximateNumberOfMessages": "0"}})
        os.environ["AWS_PROFILE"] = "someone-else"
        os.environ["AWS_ACCESS_KEY_ID"] = "AKIAIOSFODNN7EXAMPLE"
        try:
            rc, doc = self.tools.aws_read("sqs", "get-queue-attributes", ["--queue-url", "q"], raw_rel="q.json")
        finally:
            del os.environ["AWS_PROFILE"], os.environ["AWS_ACCESS_KEY_ID"]
        self.assertEqual(rc, 0)
        call = self.sb.aws_calls()[0]
        self.assertEqual((call["profile"], call["envProfile"], call["envKeyPresent"]), ("ro", None, False))
        self.tools.close()
        with open(self.tools.store.path("aws-calls.jsonl")) as f:
            self.assertEqual(json.loads(f.readline())["operation"], "get-queue-attributes")

    def test_only_approved_scripts_run(self):
        for s in ("scripts/cleanup.sh", "scripts/deploy.sh", "experiments/x.sh", "../scripts/run-batch-task.sh"):
            with self.assertRaises(E.ExperimentError):
                self.tools.run_approved(s, [], {}, "log.txt", 10)

    def test_send_requires_profile_and_at_most_ten_entries(self):
        with self.assertRaises(E.ExperimentError):
            self.tools.aws_send_jobs("q", [{"Id": "1"}], None)
        with self.assertRaises(E.ExperimentError):
            self.tools.aws_send_jobs("q", [{"Id": str(i)} for i in range(11)], "submit")

    def test_send_input_comes_from_a_private_temp_file_that_is_removed(self):
        """P15-WO-27: Experiment C raw-run-01 sent 0 of 300 (exit 252, "Invalid JSON received" for
        --cli-input-json file:///dev/stdin on the AWS CLI v2 on macOS). The fake refuses that form."""
        entries = [{"Id": str(i), "MessageBody": "{\"n\": %d}" % i} for i in range(10)]
        rc, res = self.tools.aws_send_jobs("https://sqs.example/q", entries, "submit")
        self.assertEqual(rc, 0)
        self.assertEqual((len(res["Successful"]), res["Failed"]), (10, []))
        calls = self.sb.aws_calls()
        self.assertEqual(len(calls), 1)  # one call per batch, never retried
        c = calls[0]
        ref = c["argv"][c["argv"].index("--cli-input-json") + 1]
        self.assertTrue(ref.startswith("file:///") and "/dev/" not in ref, ref)
        self.assertEqual((c["inputError"], c["inputMode"], c["inputDirMode"], c["stdinBytes"]), (None, "0o600", "0o700", 0))
        self.assertFalse(os.path.exists(c["inputPath"]))
        self.assertFalse(os.path.exists(os.path.dirname(c["inputPath"])))
        self.tools.close()
        with open(self.tools.store.path("aws-calls.jsonl")) as f:
            j = json.loads(f.readline())
        self.assertEqual((j["operation"], j["kind"], j["exitCode"], j["profile"]), ("send-message-batch", "write", 0, "submit"))

    def test_the_fake_cli_refuses_dev_stdin_like_the_real_one(self):
        import subprocess
        p = subprocess.run([T._aws_bin(), "sqs", "send-message-batch", "--cli-input-json", "file:///dev/stdin",
                            "--profile", "submit"], input=b'{"QueueUrl": "q", "Entries": [{"Id": "1"}]}',
                           capture_output=True, env=dict(os.environ))
        self.assertEqual(p.returncode, 252)
        self.assertIn(b"Invalid JSON received", p.stderr)


class ApiHeaderFileTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox()

    def tearDown(self):
        self.sb.close()

    def test_header_file_must_be_outside_the_repository_and_mode_600(self):
        T.Api("https://x.example", self.sb.header)  # accepted
        os.chmod(self.sb.header, 0o644)
        with self.assertRaises(E.ExperimentError):
            T.Api("https://x.example", self.sb.header)
        with self.assertRaises(E.ExperimentError):
            T.Api("https://x.example", os.path.join(REPO, "experiments", "p15-a1-hadoop-10k", "manifest.json"))
        with self.assertRaises(E.ExperimentError):
            T.Api("http://x.example", self.sb.header)


if __name__ == "__main__":
    unittest.main()
