"""The committed redacted form keeps every raw metric value and timestamp (P15-WO-07a R1); only
identifiers in context are replaced. Synthetic raw inputs (labelled; no real account data)."""

import gzip
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers

SCRIPT = os.path.join(helpers.SCRIPTS_EXPERIMENTS, "derive", "redact_raw.py")
ACCT = "123456789012"  # synthetic account ID
METRIC = 987654321098  # a 12-digit metric value (for example MB_MILLIS_MAPS)
# The bare rule of scripts/archive-evidence.sh (REDACT_ACCOUNT, read-only reference, line 242)
ARCHIVE_RULE = re.compile(r"\b(?!127311923021\b|111122223333\b)[0-9]{12}\b")

RAW_JSON = {
    "Cluster": {"ClusterArn": "arn:aws:elasticmapreduce:us-east-1:%s:cluster/j-ABC" % ACCT,
                "Status": {"Timeline": {"CreationDateTime": "2026-11-22T10:00:00.123000+00:00"}}},
    "counters": {"MB_MILLIS_MAPS": METRIC, "PHYSICAL_MEMORY_BYTES": 123456789013, "ratio": 0.125, "zero": 0,
                 "flag": True, "none": None, "big": 1.5e12},
    "QueueUrl": "https://sqs.us-east-1.amazonaws.com/%s/scholarchain-course-embedding-jobs" % ACCT,
    "Account": ACCT, "image": "%s.dkr.ecr.us-east-1.amazonaws.com/scholarchain:abc" % ACCT,
    "host": "d1abcdefgh2ijk.cloudfront.net", "alb": "internal-sc-123.us-east-1.elb.amazonaws.com",
    "neptune": "sc-course.cluster-abc123.us-east-1.neptune.amazonaws.com", "privateIp": "10.0.12.34",
    "ec2": "ip-10-0-12-34.ec2.internal", "key": "AKIAABCDEFGHIJKLMNOP", "auth": "Bearer abcdefghijklmnopqrstuvwxyz012345",
    "mail": "someone@example.org", "requestId": "1a2b3c4d-0000", "epochMs": 1795093317166,
    "countAsString": str(METRIC),
}
RAW_LOG = ("2026-11-22T10:00:01Z INFO MB_MILLIS_MAPS=%d bytes=555555555555555 took 12.5 s\n"
           "2026-11-22T10:00:02Z arn:aws:iam::%s:role/x from 10.0.12.34\n" % (METRIC, ACCT))


def leaves(o, path=""):
    if isinstance(o, dict):
        for k in sorted(o):
            yield from leaves(o[k], path + "/" + k)
    elif isinstance(o, list):
        for i, v in enumerate(o):
            yield from leaves(v, "%s[%d]" % (path, i))
    else:
        yield path, o


class RedactTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="sc-exp-redact-")
        self.raw = os.path.join(self.tmp, "raw")
        os.makedirs(os.path.join(self.raw, "aws"))
        import sc_experiment as E
        store = E.RawStore(self.raw)
        store.write_json("aws/describe.json", RAW_JSON)
        store.write_text("samples.jsonl", "\n".join(json.dumps({"at": "2026-11-22T10:0%d:00Z" % i, "visible": METRIC + i,
                                                                "arn": "arn:aws:sqs:us-east-1:%s:q" % ACCT}) for i in range(3)) + "\n")
        store.write_text("steps/stdout.decompressed.txt", RAW_LOG)
        store.write_bytes("steps/stdout.gz", gzip.compress(RAW_LOG.encode()))
        store.seal()
        self.out = os.path.join(self.tmp, "out")

    def tearDown(self):
        for d, dirs, files in os.walk(self.tmp):
            for n in dirs + files:
                os.chmod(os.path.join(d, n), 0o755)
        shutil.rmtree(self.tmp, ignore_errors=True)

    def run_redact(self, *extra):
        return subprocess.run([sys.executable, "-I", SCRIPT, "--raw", self.raw, "--out", self.out] + list(extra),
                              capture_output=True, text=True)

    def read(self, rel):
        return helpers.read_bytes(os.path.join(self.out, rel)).decode()

    def test_identifiers_go_and_every_number_and_timestamp_stays(self):
        r = self.run_redact()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        red = json.loads(self.read("aws/describe.json"))
        self.assertEqual([(p, v) for p, v in leaves(RAW_JSON) if not isinstance(v, str)],
                         [(p, v) for p, v in leaves(red) if not isinstance(v, str)])
        self.assertEqual(red["Cluster"]["Status"]["Timeline"]["CreationDateTime"], "2026-11-22T10:00:00.123000+00:00")
        self.assertEqual(red["countAsString"], str(METRIC))
        self.assertEqual(red["requestId"], "1a2b3c4d-0000")
        blob = json.dumps(red)
        for ident in (ACCT, "d1abcdefgh2ijk.cloudfront.net", "internal-sc-123", "cluster-abc123", "10.0.12.34",
                      "ip-10-0-12-34", "AKIAABCDEFGHIJKLMNOP", "abcdefghijklmnopqrstuvwxyz012345", "someone@example.org"):
            self.assertNotIn(ident, blob)
        self.assertIn("arn:aws:elasticmapreduce:us-east-1:<ACCOUNT-ID>:cluster/j-ABC", blob)
        log = self.read("steps/stdout.decompressed.txt")
        self.assertIn("MB_MILLIS_MAPS=%d" % METRIC, log)
        self.assertIn("bytes=555555555555555", log)
        self.assertEqual(re.findall(r"\d{4}-\d\d-\d\dT[\d:]+Z", log), re.findall(r"\d{4}-\d\d-\d\dT[\d:]+Z", RAW_LOG))
        self.assertNotIn(ACCT, log)
        samples = [json.loads(x) for x in self.read("samples.jsonl").splitlines()]
        self.assertEqual([s["visible"] for s in samples], [METRIC, METRIC + 1, METRIC + 2])
        idx = json.loads(self.read("REDACTION-INDEX.json"))["files"]
        self.assertTrue(all(e["valueCheckPassed"] for e in idx.values() if e.get("copied")))
        self.assertFalse(idx["steps/stdout.gz"]["copied"])
        self.assertFalse(os.path.exists(os.path.join(self.out, "steps/stdout.gz")))

    def test_ipv4_like_value_outside_an_address_context_fails_the_check(self):
        sys.path.insert(0, os.path.dirname(SCRIPT))
        import redact_raw as R
        raw = '{"version": "1.2.3.4", "privateIp": "10.0.0.1"}'
        red, counts, _ = R.redact_text(raw)
        self.assertNotIn("10.0.0.1", red)
        self.assertEqual(counts.get(R.UNCLEAR_IPV4), 1)  # only "1.2.3.4" has no address word before it
        ok, why = R.value_check(raw, red, True, counts)
        self.assertFalse(ok)
        self.assertIn("IPv4-like value outside an address context", why)

    def test_a_changed_numeric_string_fails_the_check(self):
        sys.path.insert(0, os.path.dirname(SCRIPT))
        import redact_raw as R
        raw = json.dumps({"countAsString": "987654321098", "Account": ACCT})
        ok, _ = R.value_check(raw, json.dumps({"countAsString": "<ACCOUNT-ID>", "Account": "<ACCOUNT-ID>"}), True, {})
        self.assertFalse(ok)
        ok, why = R.value_check(raw, json.dumps({"countAsString": "987654321098", "Account": "<ACCOUNT-ID>"}), True, {})
        self.assertTrue(ok, why)

    def test_json_lines_with_a_number_and_text_at_one_path_pass_for_an_identical_copy(self):
        """P15-WO-27: experiment-redact/1 reported "a numeric string differs at /args[7]" for a
        byte-identical aws-calls.jsonl (line 1 holds "60" there, line 2 text)."""
        sys.path.insert(0, os.path.dirname(SCRIPT))
        import redact_raw as R
        lines = [{"args": ["a", "b", "c", "d", "e", "f", "--max", "60"]},
                 {"args": ["a", "b", "c", "d", "e", "f", "--key", "jars/x.jar"]}]
        raw = "\n".join(json.dumps(x) for x in lines) + "\n"
        ok, why = R.value_check(raw, raw, True, {})
        self.assertTrue(ok, why)
        changed = raw.replace('"60"', '"61"')
        ok, why = R.value_check(raw, changed, True, {})
        self.assertFalse(ok)
        self.assertIn("/args[7] (document 1)", why)
        ok, why = R.value_check(raw, raw + json.dumps(lines[0]) + "\n", True, {})
        self.assertFalse(ok)

    def test_raw_directory_is_not_an_absolute_home_path_and_offline_runs_are_flagged(self):
        os.chmod(self.raw, 0o755)
        with open(os.path.join(self.raw, "run-context.json"), "w") as f:
            json.dump({"offlineTestRun": True, "toolOverridesPresent": ["SC_EXPERIMENT_AWS_BIN"]}, f)
        r = self.run_redact()
        self.assertEqual(r.returncode, 1)
        self.assertIn("OFFLINE TEST", r.stdout)
        idx = json.loads(self.read("REDACTION-INDEX.json"))
        self.assertEqual(idx["rawDirectory"], "<outside the repository>/raw")
        self.assertTrue(idx["offlineTestRun"])

    def test_unredacted_sha256_of_every_raw_file_is_recorded(self):
        self.assertEqual(self.run_redact().returncode, 0)
        raw_sums = helpers.read_bytes(os.path.join(self.raw, "SHA256SUMS")).decode().splitlines()
        unred = self.read("UNREDACTED-SHA256SUMS").splitlines()
        for line in raw_sums:
            self.assertIn(line, unred)
        red_sums = self.read("REDACTED-SHA256SUMS").splitlines()
        self.assertTrue(any(l.endswith("  aws/describe.json") for l in red_sums))

    def test_a_bare_twelve_digit_rule_would_change_metric_values(self):
        """Reference finding for infra-engineer: the archive script's bare rule rewrites metrics."""
        self.assertNotEqual(ARCHIVE_RULE.sub("<ACCOUNT-ID>", json.dumps(RAW_JSON)), json.dumps(RAW_JSON).replace(ACCT, "<ACCOUNT-ID>"))
        self.assertIn("<ACCOUNT-ID>", ARCHIVE_RULE.sub("<ACCOUNT-ID>", "MB_MILLIS_MAPS=%d" % METRIC))

    def test_changed_raw_file_is_refused(self):
        p = os.path.join(self.raw, "samples.jsonl")
        os.chmod(p, 0o644)
        with open(p, "a") as f:
            f.write("{}\n")
        r = self.run_redact()
        self.assertNotEqual(r.returncode, 0)
        self.assertFalse(os.path.exists(os.path.join(self.out, "UNREDACTED-SHA256SUMS")))

    def test_non_empty_out_is_refused(self):
        os.makedirs(self.out)
        with open(os.path.join(self.out, "x"), "w") as f:
            f.write("x")
        self.assertNotEqual(self.run_redact().returncode, 0)


if __name__ == "__main__":
    unittest.main()
