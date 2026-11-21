"""Embedding-job bodies against the consumer's rules (a re-statement, for the offline test, of
modules/rag worker/EmbeddingJob.read and VectorIndexes.checkMetadata for paper-abstract-v1; read
from the Scala source, not executed)."""

import hashlib
import json
import os
import re
import sys
import unittest

import helpers

sys.path.insert(0, os.path.join(helpers.EXPERIMENTS, "embedding"))
import jobs  # noqa: E402

KEYS = {"schemaVersion", "jobId", "index", "vectorKey", "embeddingModel", "text", "textHash", "metadata"}
REQUIRED_META = ("documentType", "runId", "summaryId", "textRef", "schemaVersion")
DECLARED = {"documentType": 40, "runId": 40, "embeddingModel": 128, "sourceDataset": 32, "sourceVersion": 128,
            "templateId": 64, "templateVersion": None, "summaryId": 48, "textRef": 256, "textHash": 71,
            "schemaVersion": 40, "workId": 256, "year": None, "source": 32, "venueId": 128}


def read_like_worker(body):
    """Returns the worker's rule code for a body, or None when it would accept it."""
    o = json.loads(body)
    if set(o) != KEYS:
        return "EMBEDDING_JOB_KEYS"
    if o["schemaVersion"] != "embedding-job-v1":
        return "EMBEDDING_JOB_SCHEMA_VERSION"
    if not re.match(r"^[A-Za-z0-9._:-]{1,128}$", o["jobId"]):
        return "EMBEDDING_JOB_ID"
    if o["index"] != "paper-abstract-v1":
        return "EMBEDDING_JOB_INDEX"
    if not o["text"].strip() or len(o["text"]) > 8192:
        return "EMBEDDING_JOB_TEXT"
    if o["textHash"] != "sha256:" + hashlib.sha256(o["text"].encode()).hexdigest():
        return "EMBEDDING_JOB_TEXT_HASH"
    m = o["metadata"]
    if "embeddingModel" in m or "textHash" in m:
        return "EMBEDDING_JOB_METADATA_RESERVED"
    if any(not m.get(k) for k in REQUIRED_META):
        return "EMBEDDING_JOB_METADATA_REQUIRED"
    if not re.match(r"^run-[0-9a-f]{32}$", m["runId"]):
        return "EMBEDDING_JOB_RUN_ID"
    if o["vectorKey"] != "%s/%s" % (m["runId"], m["summaryId"]):
        return "EMBEDDING_JOB_VECTOR_KEY"
    if m["documentType"] != "paper-abstract":
        return "DOCUMENT_TYPE"
    for k, v in m.items():
        if k not in DECLARED:
            return "UNDECLARED_KEY %s" % k
        if DECLARED[k] and isinstance(v, str) and len(v.encode()) > DECLARED[k]:
            return "TOO_LONG %s" % k
    return None


class JobsTest(unittest.TestCase):
    def setUp(self):
        self.chunks = jobs.load_chunks(os.path.join(helpers.EXPERIMENTS, "p15-c-embedding-backlog", "chunks.jsonl"),
                                       "20c027ebadfb867fe67302f01c861bcdf3623c5b80aefe4f062002f472e75575")

    def test_every_c_job_is_accepted_by_the_worker_rules(self):
        keys = set()
        for i, c in enumerate(self.chunks, 1):
            e = jobs.entry("e%d" % i, jobs.job_body("p15-c-embedding-backlog", "x15c", c, "p15c-%04d" % i,
                                                   "experiments/p15-c-embedding-backlog/chunks.jsonl", "voyage-4-lite"))
            self.assertIsNone(read_like_worker(e["MessageBody"]), c["chunkId"])
            self.assertEqual(e["MessageAttributes"]["schemaVersion"]["StringValue"], "embedding-job-v1")
            keys.add(json.loads(e["MessageBody"])["vectorKey"])
        self.assertEqual(len(keys), 300)  # distinct keys: at most 300 vectors

    def test_poison_is_refused_by_text_hash_only(self):
        c = self.chunks[0]
        p = jobs.poison_body("p15-f-failure-recovery", "x15f", c, "p15f-poison", "f.jsonl", "voyage-4-lite")
        self.assertEqual(read_like_worker(json.dumps(p)), "EMBEDDING_JOB_TEXT_HASH")
        ok = jobs.job_body("p15-f-failure-recovery", "x15f", c, "p15f-v3", "f.jsonl", "voyage-4-lite")
        self.assertEqual(ok["vectorKey"], p["vectorKey"])  # V3 is the corrected job for P's key
        self.assertIsNone(read_like_worker(json.dumps(ok)))

    def test_experiment_run_id_is_never_a_served_run_and_is_stable(self):
        r = jobs.experiment_run_id("p15-c-embedding-backlog")
        self.assertRegex(r, r"^run-[0-9a-f]{32}$")
        self.assertEqual(r, "run-" + hashlib.sha256(b"p15-c-embedding-backlog/1").hexdigest()[:32])
        self.assertNotEqual(r, jobs.experiment_run_id("p15-f-failure-recovery"))

    def test_chunks_sha_mismatch_is_refused(self):
        with self.assertRaises(Exception):
            jobs.load_chunks(os.path.join(helpers.EXPERIMENTS, "p15-c-embedding-backlog", "chunks.jsonl"), "0" * 64)

    def test_c_and_f_chunks_are_disjoint_and_carry_no_author_field(self):
        f = jobs.load_chunks(os.path.join(helpers.EXPERIMENTS, "p15-f-failure-recovery", "chunks.jsonl"),
                             "b02259a3decaeeaf69b1600d5d4a6f31885730fe8d401c0d5393ff9466bc8fd2")
        self.assertFalse({c["dblpKey"] for c in f} & {c["dblpKey"] for c in self.chunks})
        for c in self.chunks + f:
            self.assertEqual(set(c), {"chunkId", "dblpKey", "recordType", "year", "text", "rule", "source"})


if __name__ == "__main__":
    unittest.main()
