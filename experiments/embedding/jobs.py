"""Embedding-job messages for Experiments C and F (owner: experiment-engineer; rule
experiment-embedding-jobs/1).

Builds `embedding-job-v1` bodies (prompts/schemas/embedding-job-v1.schema.json, consumer
modules/rag worker/EmbeddingJob.scala, read-only reference) from a committed chunks file of real
DBLP titles (release 2026-11-01; titles and years only, no author names; see make_chunks.py).

Isolation from the served data: every job uses a dedicated run ID derived from the experiment ID
(`run-` + the first 32 hex of sha256(experiment id + "/1")), never the run that the API serves.
The semantic retriever filters every vector query on the active run's runId
(modules/rag SemanticRetriever, MetadataFilter.Eq("runId", ...)), so these vectors are never
returned to a query. They are still real vectors in the paper-abstract index and count against
the 10,000-vector cap (one vector per distinct vectorKey).
"""

import hashlib
import json

from sc_experiment import ExperimentError, sha256_file

JOBS_VERSION = "experiment-embedding-jobs/1"
INDEX = "paper-abstract-v1"
DOCUMENT_TYPE = "paper-abstract"  # VectorIndexes: the paper-abstract-v1 spec's documentType
SCHEMA_ATTRIBUTE = "schemaVersion"
SCHEMA_VERSION = "embedding-job-v1"
CHUNK_SCHEMA = "p15-experiment-chunk-v1"


def experiment_run_id(experiment_id):
    return "run-" + hashlib.sha256((experiment_id + "/1").encode("utf-8")).hexdigest()[:32]


def summary_id(prefix, dblp_key):
    return "%s-%s" % (prefix, hashlib.sha256(dblp_key.encode("utf-8")).hexdigest()[:32])


def text_hash(text):
    return "sha256:" + hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_chunks(path, expected_sha256):
    """The committed chunks file, checked against the sha256 the manifest quotes."""
    got = sha256_file(path)
    if got != expected_sha256:
        raise ExperimentError("chunks file sha256 %s differs from the manifest's %s" % (got, expected_sha256), 3)
    chunks = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            if line.strip():
                chunks.append(json.loads(line))
    keys = [c["dblpKey"] for c in chunks]
    texts = [c["text"] for c in chunks]
    if len(set(keys)) != len(keys) or len(set(texts)) != len(texts):
        raise ExperimentError("chunks must have distinct DBLP keys and distinct texts", 3)
    for c in chunks:
        if not c["text"].strip() or len(c["text"]) > 8192:
            raise ExperimentError("chunk %s text is empty or longer than 8,192 characters" % c["chunkId"], 3)
    return chunks


def job_body(experiment_id, prefix, chunk, job_id, chunks_rel, model):
    run_id = experiment_run_id(experiment_id)
    sid = summary_id(prefix, chunk["dblpKey"])
    metadata = {
        "documentType": DOCUMENT_TYPE,
        "runId": run_id,
        "summaryId": sid,
        "textRef": "experiment:%s#%s" % (chunks_rel, chunk["chunkId"]),
        "schemaVersion": CHUNK_SCHEMA,
        "sourceDataset": "dblp",
        "sourceVersion": "2026-11-01",
    }
    if isinstance(chunk.get("year"), int):
        metadata["year"] = chunk["year"]
    body = {
        "schemaVersion": SCHEMA_VERSION,
        "jobId": job_id,
        "index": INDEX,
        "vectorKey": "%s/%s" % (run_id, sid),
        "embeddingModel": model,
        "text": chunk["text"],
        "textHash": text_hash(chunk["text"]),
        "metadata": {k: metadata[k] for k in sorted(metadata)},
    }
    return body


def poison_body(experiment_id, prefix, chunk, job_id, chunks_rel, model):
    """A well-formed-looking job whose textHash does not match its text: EmbeddingJob.read refuses
    it (EMBEDDING_JOB_TEXT_HASH), the worker counts it `invalid` and leaves it on the queue, and the
    redrive policy moves it to the DLQ after maxReceiveCount (3) receives. It never reaches the
    embedder, so it costs no model call and writes no vector."""
    body = job_body(experiment_id, prefix, chunk, job_id, chunks_rel, model)
    body["textHash"] = "sha256:" + "0" * 64
    return body


def entry(entry_id, body):
    """One SendMessageBatch entry (standard queue: no group or deduplication ID)."""
    return {"Id": entry_id, "MessageBody": json.dumps(body, separators=(",", ":"), ensure_ascii=False),
            "MessageAttributes": {SCHEMA_ATTRIBUTE: {"DataType": "String", "StringValue": SCHEMA_VERSION}}}
