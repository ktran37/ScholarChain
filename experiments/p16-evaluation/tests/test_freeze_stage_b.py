"""Offline tests of freeze_stage_b.py (P16-WO-03 stage B; rule p16-freeze-b/3). Temporary directories only."""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers

L = helpers.p16lib
SCRIPT = os.path.join(helpers.SUITE, "freeze_stage_b.py")
ACCT = "1234" + "56789012"
PUBLIC = "2109" + "87654321"   # a public (AWS-owned) account number: only ever in prose


def rd(p, mode="r"):
    with open(p, mode) as fh:
        return fh.read()


def seal(d):
    lines = []
    for dp, _, fns in os.walk(d):
        for n in fns:
            rel = os.path.relpath(os.path.join(dp, n), d)
            if rel != "SHA256SUMS":
                lines.append("%s  ./%s\n" % (L.sha256_file(os.path.join(dp, n)), rel))
    with open(os.path.join(d, "SHA256SUMS"), "w") as fh:
        fh.write("".join(sorted(lines, key=lambda s: s.split("  ", 1)[1])))


class FreezeStageB(unittest.TestCase):
    def setUp(self):
        self.root = os.path.realpath(tempfile.mkdtemp(prefix="p16-fb-"))
        self.raw = os.path.join(self.root, "target", "raw")
        self.runner = os.path.join(self.root, "target", "runner")
        os.makedirs(os.path.join(self.raw, "big"))
        os.makedirs(self.runner)
        self.w("counters.json", json.dumps({"n": 48, "arn": "arn:aws:iam::%s:role/x" % ACCT, "ok": True,
                                            "at": "2026-11-24T13:09:20Z"}))
        self.w("sbt.stdout", "".join("line %d /Users/tester/repo ip-10-0-0-1 at 2026-11-24T13:09:20Z\n" % i
                                     for i in range(500)))
        self.w("big/part-0.jsonl", "x" * 5000)
        self.w("keep/plain.txt", "account %s and host abc.neptune.amazonaws.com mail a.b@example.org\n" % ACCT)
        seal(self.raw)
        with open(os.path.join(self.runner, "run-record.json"), "w") as fh:
            json.dump({"status": "SUCCEEDED", "exitCode": 0, "dir": "/Users/tester/x"}, fh)
        self.claim = os.path.join(self.root, "docs", "claim.json")
        os.makedirs(os.path.dirname(self.claim))
        with open(self.claim, "w") as fh:
            fh.write('{"claimedAt": "2026-11-24T13:09:28Z"}\n')

    def tearDown(self):
        for dp, dns, fns in os.walk(self.root):
            for n in dns + fns:
                os.chmod(os.path.join(dp, n), 0o755)
        shutil.rmtree(self.root, ignore_errors=True)

    def w(self, rel, s):
        p = os.path.join(self.raw, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w") as fh:
            fh.write(s)

    def freeze(self, *extra):
        out = os.path.join(self.root, "target", "freeze")
        cmd = [sys.executable, "-I", SCRIPT, "--root", self.root, "--home", "/Users/tester", "--out", out,
               "--run", "r1=%s@%s" % (self.raw, self.runner), "--local-only", "r1:big/",
               "--extra", "r1:docs/claim.json", "--max-bytes", "100000"] + list(extra)
        return out, subprocess.run(cmd, capture_output=True, text=True)

    def test_stages_redacts_and_lists_local(self):
        out, p = self.freeze()
        self.assertEqual(p.returncode, 0, p.stderr)
        idx = json.loads(rd(os.path.join(out, "REDACTION-INDEX.json")))
        self.assertEqual(idx["runs"]["r1"]["rawFilesLocalOnly"], 1)
        self.assertEqual(idx["runs"]["r1"]["localOnlyFiles"],
                         [{"path": "big/part-0.jsonl", "sha256": L.sha256_file(os.path.join(self.raw, "big/part-0.jsonl")),
                           "bytes": 5000, "reason": "under local-only prefix big/"}])
        self.assertEqual(idx["knownAccountIdCount"], 1)
        local = rd(os.path.join(out, "r1", "LOCAL-ONLY-SHA256SUMS"))
        self.assertIn("big/part-0.jsonl", local)
        self.assertFalse(os.path.exists(os.path.join(out, "r1", "raw", "big", "part-0.jsonl")))
        for dp, _, fns in os.walk(out):
            for n in fns:
                s = rd(os.path.join(dp, n))
                self.assertNotIn(ACCT, s)
                self.assertNotIn("/Users/tester", s)
                self.assertNotIn("neptune.amazonaws.com", s)
                self.assertNotIn("ip-10-0-0-1", s)
        log = rd(os.path.join(out, "r1", "raw", "sbt.stdout"))
        self.assertEqual(len(log.splitlines()), 500)
        c = json.loads(rd(os.path.join(out, "r1", "raw", "counters.json")))
        self.assertEqual((c["n"], c["ok"]), (48, True))
        self.assertTrue(os.path.isfile(os.path.join(out, "r1", "runner", "run-record.json")))
        self.assertTrue(os.path.isfile(os.path.join(out, "r1", "extra", "claim.json")))
        sums = L.read_sums(os.path.join(out, "FROZEN-SHA256SUMS"))
        self.assertIn("REDACTION-INDEX.json", sums)
        for rel, h in sums.items():
            self.assertEqual(L.sha256_file(os.path.join(out, rel)), h)
        self.assertEqual(rd(os.path.join(out, "r1", "raw", "SHA256SUMS"), "rb"),
                         rd(os.path.join(self.raw, "SHA256SUMS"), "rb"))

    def test_a_public_account_number_in_prose_is_redacted(self):
        self.w("matches.jsonl", json.dumps({"line": "keep the public ELB account `%s`; done" % PUBLIC, "n": 1}) + "\n")
        self.w("keep/later.txt", "principal %s, sha " % PUBLIC + "a" + PUBLIC + "b" * 51 + "\n")
        self.w("metrics.json", json.dumps({"cpuNanos": 123123123123, "ratio": 0.123123123123}))
        seal(self.raw)
        out, p = self.freeze()
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(rd(os.path.join(out, "r1/raw/matches.jsonl")),
                         '{"line": "keep the public ELB account `<ACCOUNT-ID>`; done", "n": 1}\n')
        # every other standalone run of that number too; a hash that holds the digits is kept
        self.assertEqual(rd(os.path.join(out, "r1/raw/keep/later.txt")), "principal <ACCOUNT-ID>, sha a" + PUBLIC + "b" * 51 + "\n")
        self.assertEqual(rd(os.path.join(out, "r1/raw/metrics.json")), rd(os.path.join(self.raw, "metrics.json")))
        idx = json.loads(rd(os.path.join(out, "REDACTION-INDEX.json")))
        self.assertEqual(idx["files"]["r1/raw/matches.jsonl"]["replacements"], {"account-prose": 1})
        self.assertEqual(idx["files"]["r1/raw/keep/later.txt"]["replacements"], {"known-account-id": 1})
        self.assertIn("account-prose", idx["redactionRule"])
        self.assertIn("twelveDigits", idx["leftoverScan"]["checks"])

    def test_an_unexplained_12_digit_number_stops_the_freeze(self):
        for rel, text in (("x.txt", "value " + PUBLIC + "\n"), ("x.json", json.dumps({"k": "v " + PUBLIC}))):
            self.w(rel, text)
            seal(self.raw)
            out, p = self.freeze()
            self.assertEqual(p.returncode, 3, p.stderr)
            self.assertIn("twelveDigits", p.stderr)
            self.assertNotIn(PUBLIC, p.stderr)
            self.assertFalse(os.path.exists(out))
            os.remove(os.path.join(self.raw, rel))

    def refused(self, why, *extra):
        out, p = self.freeze(*extra)
        self.assertEqual(p.returncode, 2, p.stdout + p.stderr)
        self.assertIn(why, p.stderr)
        self.assertNotIn("Traceback", p.stderr)
        self.assertFalse(os.path.exists(out))

    def test_duplicate_labels_and_destinations_are_refused(self):
        self.refused("duplicate --run label", "--run", "r1=" + self.raw)
        other = os.path.join(self.root, "docs", "other", "claim.json")
        os.makedirs(os.path.dirname(other))
        shutil.copy(self.claim, other)
        self.refused("twice", "--extra", "r1:docs/other/claim.json")

    def test_a_non_regular_runner_entry_is_refused(self):
        p = os.path.join(self.runner, "sub")
        os.mkdir(p)
        self.refused("not a regular file")
        os.rmdir(p)
        os.symlink(self.claim, p)
        self.refused("not a regular file")

    def test_a_non_regular_or_missing_extra_is_refused(self):
        os.symlink(self.claim, os.path.join(self.root, "docs", "link.json"))
        for rel in ("docs", "docs/link.json", "docs/absent.json"):
            self.refused("not a regular file", "--extra", "r1:" + rel)

    def test_an_undecodable_runner_or_extra_file_is_refused(self):
        bad = os.path.join(self.root, "docs", "bad.bin")
        for data in (b"\xff\xfe\x00", b"a\0b"):
            with open(bad, "wb") as fh:
                fh.write(data)
            self.refused("not UTF-8 text", "--extra", "r1:docs/bad.bin")
        shutil.copy(bad, os.path.join(self.runner, "command.log"))
        self.refused("not UTF-8 text")
        shutil.rmtree(self.runner)
        self.refused("not a directory")

    def test_the_user_name_with_digits_and_link_local_ipv6_are_redacted(self):
        self.w("keep/plain.txt", "by tester70 at fe80::1c2b:3dff%en0, digest fe80" + "0" * 60 + " sha256:fe80:12 xtester70 12:34:56\n")
        seal(self.raw)
        out, p = self.freeze()
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(rd(os.path.join(out, "r1/raw/keep/plain.txt")),
                         "by <USER> at <LINK-LOCAL-IPV6>, digest fe80" + "0" * 60 + " sha256:fe80:12 xtester70 12:34:56\n")

    def test_value_check(self):
        sys.path.insert(0, helpers.SUITE)
        import freeze_stage_b as F
        ok = lambda raw, red, js=False, ids=(): F.value_check(raw, red, js, ids)[0]
        self.assertTrue(ok("a /x/1 b 7", "a <HOME> b 7"))
        self.assertTrue(ok("7", "7"))
        self.assertFalse(ok("a 1 b 7", "a <HOME> b 8"))          # a number outside a placeholder
        self.assertFalse(ok("a 7", "a 7 <HOME> 8"))
        self.assertFalse(ok("12", "1"))
        self.assertFalse(ok("x 1 x 1", "x <HOME> x 1 x"))
        self.assertTrue(ok('{"k":"12"}', '{"k":"12"}', True))
        self.assertFalse(ok('{"k":"12"}', '{"k":"<USER>"}', True))   # a numeric string
        self.assertTrue(ok('{"k":"%s"}' % ACCT, '{"k":"<ACCOUNT-ID>"}', True, {ACCT}))
        self.assertTrue(ok('{"account":"%s"}' % ACCT, '{"account":"<ACCOUNT-ID>"}', True))
        self.assertFalse(ok('{"k":1}', '{"k":2}', True))
        self.assertFalse(ok('not json 1', 'not json 2', True))

    def test_a_raw_file_failing_its_sum_is_refused(self):
        self.w("counters.json", "{}")
        out, p = self.freeze()
        self.assertEqual(p.returncode, 2, p.stderr)
        self.assertFalse(os.path.exists(out))

    def test_the_index_holds_no_path_of_an_outside_extra(self):
        outside = os.path.realpath(tempfile.mkdtemp(prefix="p16-fb-outside-"))
        self.addCleanup(shutil.rmtree, outside, True)
        with open(os.path.join(outside, "runner.out"), "w") as fh:
            fh.write("done\n")
        out, p = self.freeze("--extra", "r1:" + os.path.join(outside, "runner.out"))
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertNotIn(outside, rd(os.path.join(out, "REDACTION-INDEX.json")))
        self.assertTrue(os.path.isfile(os.path.join(out, "r1", "extra", "runner.out")))

    def test_a_nested_sums_file_is_staged_and_named(self):
        self.w("keep/SHA256SUMS", "0" * 64 + "  x\n")
        out, p = self.freeze()
        self.assertEqual(p.returncode, 0, p.stderr)
        idx = json.loads(rd(os.path.join(out, "REDACTION-INDEX.json")))
        self.assertEqual(idx["runs"]["r1"]["nestedSumsNotInRunSums"], ["keep/SHA256SUMS"])
        self.assertTrue(os.path.isfile(os.path.join(out, "r1", "raw", "keep", "SHA256SUMS")))

    def test_an_unlisted_raw_file_is_refused(self):
        self.w("extra.txt", "new")
        out, p = self.freeze()
        self.assertEqual(p.returncode, 2, p.stderr)
        self.assertFalse(os.path.exists(out))

    def test_credential_material_stops_the_freeze(self):
        self.w("keep/plain.txt", "leaked " + "AKIA" + "B" * 16 + "\n")
        seal(self.raw)
        out, p = self.freeze()
        self.assertEqual(p.returncode, 3, p.stderr)
        self.assertNotIn("AKIA", p.stderr)
        self.assertFalse(os.path.exists(out))

    def test_existing_out_is_refused(self):
        os.makedirs(os.path.join(self.root, "target", "freeze"))
        _, p = self.freeze()
        self.assertEqual(p.returncode, 2, p.stderr)


if __name__ == "__main__":
    unittest.main()
