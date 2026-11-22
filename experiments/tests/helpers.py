"""Test helpers (offline only). The library under test is imported from SC_EXPERIMENT_LIB_DIR when
set (tests/mutants.py points it at a mutated copy), else from experiments/lib."""

import gzip
import json
import os
import shutil
import subprocess
import sys
import tempfile

TESTS = os.path.dirname(os.path.abspath(__file__))
EXPERIMENTS = os.path.dirname(TESTS)
REPO = os.path.dirname(EXPERIMENTS)
LIB = os.environ.get("SC_EXPERIMENT_LIB_DIR", os.path.join(EXPERIMENTS, "lib"))
# tests/mutants.py runs the end-to-end tests against a mutated COPY of experiments/ and load-tests/
SCRIPTS_ROOT = os.environ.get("SC_EXPERIMENT_TEST_SCRIPTS_ROOT", REPO)
SCRIPTS_EXPERIMENTS = os.path.join(SCRIPTS_ROOT, "experiments")
FAKES = os.path.join(TESTS, "fakes")
FIXTURES = os.path.join(TESTS, "fixtures")
if LIB not in sys.path:
    sys.path.insert(0, LIB)

TF_OUTPUTS = {
    "bucket_names": {"artifact": "fake-artifact", "curated": "fake-curated", "graph": "fake-graph", "logs": "fake-logs",
                     "rag": "fake-rag"},
    "emr_bounds": {"instance_type": "m6g.xlarge", "max_nodes": 3, "fixed_max_nodes": 2, "hadoop_client_heap_mb": 3072,
                   "execution_timeout_seconds": 3600},
    "pipeline_state_machine_arn": "arn:aws:states:us-east-1:111122223333:stateMachine:fake",
    "emr_log_uri": "s3://fake-logs/logs/emr/",
    "region": "us-east-1",
    "embedding_queue_url": "https://sqs.us-east-1.amazonaws.com/111122223333/scholarchain-course-embedding-jobs",
    "embedding_dlq_url": "https://sqs.us-east-1.amazonaws.com/111122223333/scholarchain-course-embedding-jobs-dlq",
    "ecs_cluster_name": "scholarchain-course",
    "embedding_worker_service_name": "embedding-worker",
    "ecs_service_name": "services",
    "ecs_events_log_group_name": "/aws/events/scholarchain-course-ecs",
    "cloudfront_url": "https://dfake.cloudfront.net",
    "batch_task_definition_arns": {"loader": "arn:aws:ecs:xx-offline-1:111122223333:task-definition/sc-loader:4",
                                   "entity-resolution": "arn:aws:ecs:xx-offline-1:111122223333:task-definition/sc-er:4"},
    "services_task_definition_arn": "arn:aws:ecs:xx-offline-1:111122223333:task-definition/sc-services:4",
    "vector_bucket_name": "fake-vectors",
    "vector_index_names": {"paper-abstract-v1": "paper-abstract-v1"},
}


def load_json(path):
    with open(path) as f:
        return json.load(f)


def read_bytes(path):
    with open(path, "rb") as f:
        return f.read()


def read_jsonl(path):
    with open(path) as f:
        return [json.loads(x) for x in f if x.strip()]


class Sandbox:
    """A temporary directory with an empty outputDir, fake tool directories and an environment."""

    def __init__(self, experiment_id="p15-test", max_queries=10, max_clients=1, wall=3600, cost=1.0):
        self.root = tempfile.mkdtemp(prefix="sc-exp-test-")
        self.out = os.path.join(self.root, "out")
        os.makedirs(self.out)
        self.aws_dir = os.path.join(self.root, "aws")
        os.makedirs(os.path.join(self.aws_dir, "head"))
        os.makedirs(os.path.join(self.aws_dir, "objects"))
        self.curl_dir = os.path.join(self.root, "curl")
        os.makedirs(self.curl_dir)
        self.records = os.path.join(self.root, "records")
        os.makedirs(self.records)
        self.tf_file = os.path.join(self.root, "tf.json")
        with open(self.tf_file, "w") as f:
            json.dump(TF_OUTPUTS, f)
        self.header = os.path.join(self.root, "auth.header")
        with open(self.header, "w") as f:
            f.write("Authorization: Bearer not-a-real-value-used-only-by-the-fake\n")
        os.chmod(self.header, 0o600)
        self.env = dict(os.environ)
        self.env.update({
            "SC_EXPERIMENT_ID": experiment_id, "SC_EXPERIMENT_OUTPUT_DIR": self.out,
            "SC_EXPERIMENT_MAX_TOTAL_QUERIES": str(max_queries), "SC_EXPERIMENT_MAX_CLIENTS": str(max_clients),
            "SC_EXPERIMENT_WALL_CLOCK_SECONDS": str(wall), "SC_EXPERIMENT_COST_BOUND_USD": str(cost),
            "SC_EXPERIMENT_REGION": "xx-offline-1", "AWS_REGION": "xx-offline-1", "SC_EXPERIMENT_OFFLINE_TEST": "1",
            "SC_EXPERIMENT_AWS_BIN": os.path.join(FAKES, "aws"), "SC_EXPERIMENT_CURL_BIN": os.path.join(FAKES, "curl"),
            "SC_EXPERIMENT_GIT_BIN": os.path.join(FAKES, "git"), "SC_EXPERIMENT_TF_OUTPUTS_FILE": self.tf_file,
            "SC_EXPERIMENT_SCRIPTS_DIR": os.path.join(FAKES, "scripts"), "SC_EXPERIMENT_RECORD_ROOT": self.records,
            "SC_EXPERIMENT_SLEEP_SCALE": "0", "SC_FAKE_AWS_DIR": self.aws_dir,
            "SC_FAKE_AWS_LOG": os.path.join(self.root, "aws-calls.log"), "SC_FAKE_CURL_DIR": self.curl_dir,
            "SC_FAKE_SCRIPT_LOG": os.path.join(self.root, "scripts.log"),
            "SC_API_AUTH_HEADER_FILE": self.header, "SC_EXPERIMENT_PREVIOUS_ROOT": self.root,
        })

    def stage_dir(self, experiment_id, out_rel=None):
        """A runner-style outputDir under <root>/target/experiments/<id>/raw-run-01 (for stage runs), or the
        manifest's outputDir out_rel (P15-WO-44: B1 runs in raw-run-04, B2 in raw-run-02)."""
        rel = out_rel or "target/experiments/%s/raw-run-01" % experiment_id
        d = os.path.join(self.root, *rel.split("/"))
        os.makedirs(d)
        return d

    def stage_env(self, experiment_id, out_rel=None, **extra):
        env = {"SC_EXPERIMENT_ID": experiment_id, "SC_EXPERIMENT_OUTPUT_DIR": self.stage_dir(experiment_id, out_rel),
               "SC_EXPERIMENT_PREVIOUS_ROOT": self.root}
        env.update(extra)
        return env

    def run_record(self, experiment_id, status="SUCCEEDED", out_rel=None, stamp="20261122T100000Z"):
        """What scripts/run-experiment.sh writes after a run (target/experiments/<id>/<UTC>/run-record.json)."""
        d = os.path.join(self.root, "target", "experiments", experiment_id, stamp)
        os.makedirs(d)
        with open(os.path.join(d, "run-record.json"), "w") as f:
            json.dump({"schema": "experiment-run-v1", "experimentId": experiment_id, "status": status,
                       "outputDir": out_rel or "target/experiments/%s/raw-run-01" % experiment_id}, f)

    def aws(self, name, doc):
        with open(os.path.join(self.aws_dir, name), "w") as f:
            json.dump(doc, f)

    def head(self, key, length):
        self.aws(os.path.join("head", key.replace("/", "__") + ".json"), {"ContentLength": length})

    def obj(self, key, data):
        with open(os.path.join(self.aws_dir, "objects", key.replace("/", "__")), "wb") as f:
            f.write(data)

    def gz(self, key, text):
        self.obj(key, gzip.compress(text.encode()))

    def record(self, rel, text, tracked=True):
        p = os.path.join(self.records, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w") as f:
            f.write(text)
        if tracked:
            with open(os.path.join(self.records, ".fake-tracked"), "a") as f:
                f.write(rel + "\n")

    def run(self, script_rel, args, extra_env=None, timeout=120):
        env = dict(self.env)
        if extra_env:
            env.update(extra_env)
        return subprocess.run([sys.executable, os.path.join(SCRIPTS_ROOT, script_rel)] + list(args), env=env,
                              capture_output=True, text=True, timeout=timeout)

    def aws_calls(self):
        p = self.env["SC_FAKE_AWS_LOG"]
        if not os.path.exists(p):
            return []
        with open(p) as f:
            return [json.loads(x) for x in f]

    def posts(self):
        p = os.path.join(self.curl_dir, "posts.log")
        if not os.path.exists(p):
            return 0
        with open(p) as f:
            return sum(1 for _ in f)

    def json(self, rel):
        with open(os.path.join(self.out, rel)) as f:
            return json.load(f)

    def close(self):
        for dirpath, dirnames, filenames in os.walk(self.root):
            for n in dirnames + filenames:
                try:
                    os.chmod(os.path.join(dirpath, n), 0o755)
                except OSError:
                    pass
        shutil.rmtree(self.root, ignore_errors=True)
