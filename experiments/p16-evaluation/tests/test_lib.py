"""p16lib: percentile, Wilson, PRNG, bootstrap, redaction, create-only output."""

import os
import shutil
import stat
import tempfile
import unittest

import helpers  # noqa: F401
import p16lib as L


class Statistics(unittest.TestCase):
    def test_nearest_rank_percentile(self):
        self.assertEqual(L.percentile([100, 200, 300, 400], 50), 200)
        self.assertEqual(L.percentile([100, 200, 300, 400], 95), 400)
        self.assertEqual(L.percentile(list(range(1, 11)), 90), 9)
        self.assertIsNone(L.percentile([], 50))

    def test_wilson_matches_the_known_interval(self):
        w = L.wilson(5, 10)
        self.assertAlmostEqual(w["lower"], 0.236593, places=5)
        self.assertAlmostEqual(w["upper"], 0.763407, places=5)
        self.assertIsNone(L.wilson(0, 0))
        self.assertEqual(L.wilson(0, 5)["lower"], 0.0)

    def test_splitmix64_reference_value(self):
        self.assertEqual(L.SplitMix64(0).next(), 0xE220A8397B1DCDAF)

    def test_bootstrap_is_deterministic_and_brackets_the_estimate(self):
        xs = [0.0, 0.5, 1.0, 1.0, 0.0, 0.25]
        a = L.bootstrap(xs, L.mean, 7, 500)
        b = L.bootstrap(xs, L.mean, 7, 500)
        self.assertEqual(a, b)
        self.assertLessEqual(a["lower"], a["estimate"])
        self.assertGreaterEqual(a["upper"], a["estimate"])
        self.assertNotEqual(L.bootstrap(xs, L.mean, 8, 500)["lower"], None)
        self.assertEqual(L.bootstrap([], L.mean, 7, 10)["n"], 0)


class Redaction(unittest.TestCase):
    ctx = {"repo": "/Users/tester/repo", "home": "/Users/tester", "user": "tester"}

    def test_paths_user_host_ip_arn(self):
        t, c = L.redact("at /Users/tester/repo/x and /Users/tester/y by tester on Kims-MacBook-Pro.local "
                        "10.0.0.91 127.0.0.1 arn:aws:iam::123456789012:role/x java 17.0.20.1", self.ctx)
        self.assertNotIn("tester", t)
        self.assertIn("<REPO>/x", t)
        self.assertIn("<HOME>/y", t)
        self.assertIn("<HOST>", t)
        self.assertIn("<PRIVATE-IPV4>", t)
        self.assertIn("127.0.0.1", t)
        self.assertIn("arn:aws:iam::<ACCOUNT-ID>:role/x", t)
        self.assertIn("17.0.20.1", t)
        self.assertEqual(c["ipv4LikeKept"], 2)

    def test_a_file_name_with_dot_local_is_not_a_host(self):
        # Fail-before: the first pattern (\.local\b) redacted this file name of the P0 SHA256SUMS,
        # so the freeze refused to copy the sums byte for byte (P16-WO-01 run, 2026-11-23).
        name = "./spark/config/spark-analytics.local-checkpoint.conf"
        t, c = L.redact(name, self.ctx)
        self.assertEqual(t, name)
        self.assertNotIn("hostName", c)
        self.assertEqual(L.redact("host Kims-MacBook-Pro.local: up", self.ctx)[0], "host <HOST>: up")

    def test_credential_patterns_count_without_values(self):
        fake = "AKIA" + "A" * 16
        hits = L.credential_hits("key " + fake + " and -----BEGIN RSA PRIVATE KEY-----")
        self.assertEqual(hits, {"awsAccessKeyId": 1, "pemPrivateKey": 1})
        self.assertEqual(L.credential_hits("nothing here"), {})


class CreateOnlyOutput(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()

    def tearDown(self):
        for dp, dns, fns in os.walk(self.d):
            for n in dns + fns:
                os.chmod(os.path.join(dp, n), 0o755)
        shutil.rmtree(self.d)

    def test_new_directory_read_only_and_sums(self):
        o = L.Output(os.path.join(self.d, "o"))
        o.json("a.json", {"x": 1})
        o.text("sub/b.txt", "b\n")
        o.close()
        sums = L.read_sums(os.path.join(self.d, "o", "SHA256SUMS"))
        self.assertEqual(sorted(sums), ["a.json", "sub/b.txt"])
        mode = os.stat(os.path.join(self.d, "o", "a.json")).st_mode
        self.assertFalse(mode & stat.S_IWUSR)
        with self.assertRaises(L.SuiteError):
            L.Output(os.path.join(self.d, "o"))

    def test_a_file_is_written_once(self):
        o = L.Output(os.path.join(self.d, "p"))
        o.text("a", "1")
        with self.assertRaises(FileExistsError):
            o.text("a", "2")


if __name__ == "__main__":
    unittest.main()
