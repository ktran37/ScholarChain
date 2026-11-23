"""External tools for the experiment commands: the AWS CLI, Terraform outputs, curl, git and the
approved scripts (owner: experiment-engineer; rule experiment-tools/1).

Policy enforced here, not only documented:
  * AWS CLI calls are READ-ONLY by allowlist: aws_read() accepts only the (service, operation)
    pairs in READ_ALLOW; no read that returns access material (Secrets Manager, STS, ECR login) is
    in it (review finding 11). The only mutating AWS call any experiment makes directly is SQS
    SendMessageBatch (aws_send_jobs, Experiments C and F), under the submitter profile. Deletes,
    purges, desired-count changes and redrives are not implemented at all.
  * Every call names its profile on the command line (--profile), and every AWS_* variable of
    the caller's environment except AWS_KEEP is removed for the call, so an exported access key
    cannot silently replace the named profile.
  * Every AWS call runs under a client timeout (120 s) and is never retried by this code; each
    call is journalled (argv with the profile NAME, exit code, duration) to aws-calls.jsonl.
  * Terraform outputs are read one name at a time (terraform output -json <name>), never all
    outputs at once (an all-outputs read could print values that are not needed).
  * The approved scripts (scripts/run-bounded-pipeline.sh, scripts/run-batch-task.sh) are the
    only programs run with --execute; run_approved() refuses any other script.
  * SendMessageBatch input goes to the CLI as --cli-input-json file://<private temp file> (mode 600,
    in a mode-700 temp dir, removed after the call). Never file:///dev/stdin: the AWS CLI v2 on
    macOS answered "Invalid JSON received" for it (Experiment C raw-run-01, P15-WO-27).
  * No credential or token is read, printed or stored here. The API bearer header file is passed
    to curl by path (--header @file); its content never enters this process.
"""

import json
import os
import shutil
import subprocess
import tempfile
import time

from sc_experiment import ExperimentError, iso

TOOLS_VERSION = "experiment-tools/2"  # 2: SendMessageBatch input from a private temp file, not /dev/stdin
AWS_TIMEOUT_SECONDS = 120
READ_ALLOW = frozenset([
    ("sqs", "get-queue-attributes"), ("ecs", "describe-services"),
    ("emr", "describe-cluster"), ("emr", "list-instance-fleets"), ("emr", "list-instance-groups"),
    ("emr", "list-instances"), ("emr", "list-steps"), ("stepfunctions", "get-execution-history"),
    ("s3api", "list-objects-v2"), ("s3api", "head-object"), ("s3api", "get-object"),
    ("cloudwatch", "get-metric-data"), ("cloudwatch", "describe-alarm-history"), ("logs", "filter-log-events"),
    ("application-autoscaling", "describe-scaling-activities"), ("s3vectors", "list-vectors"),
])
# Kept for every call; everything else starting with AWS_ (access keys, AWS_PROFILE) is removed.
AWS_KEEP = ("AWS_REGION", "AWS_DEFAULT_REGION", "AWS_PAGER", "AWS_MAX_ATTEMPTS", "AWS_RETRY_MODE", "AWS_CONFIG_FILE",
            "AWS_CA_BUNDLE")


def scrubbed_env(extra=None):
    """The caller's environment without AWS_* variables other than AWS_KEEP, plus extra."""
    env = {k: v for k, v in os.environ.items() if not k.startswith("AWS_") or k in AWS_KEEP}
    if extra:
        env.update(extra)
    return env
APPROVED_SCRIPTS = ("scripts/run-bounded-pipeline.sh", "scripts/run-batch-task.sh")
REPO_ROOT = os.path.realpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def _aws_bin():
    return os.environ.get("SC_EXPERIMENT_AWS_BIN", "aws")


class Tools:
    """One instance per run; journals every external call into the raw store."""

    def __init__(self, store, region, read_profile=None, journal_name="aws-calls.jsonl"):
        self.store = store
        self.region = region
        self.read_profile = read_profile
        self.journal = store.journal(journal_name)
        self.calls = 0
        self.failures = 0
        self.last_call = None

    def close(self):
        self.journal.close()

    # ------------------------------------------------------------------ AWS CLI
    def _run_aws(self, service, op, args, profile, kind, timeout=AWS_TIMEOUT_SECONDS):
        if not profile:
            raise ExperimentError("refused: every AWS call names its profile (%s %s)" % (service, op), 3)
        argv = [_aws_bin(), service, op] + list(args) + ["--region", self.region, "--output", "json",
                                                        "--profile", profile]
        env = scrubbed_env({"AWS_PAGER": "", "AWS_MAX_ATTEMPTS": "1" if kind == "write" else "3"})
        started = time.monotonic()
        at = iso()
        try:
            p = subprocess.run(argv, stdin=subprocess.DEVNULL, capture_output=True, timeout=timeout, env=env)
            rc, out, err = p.returncode, p.stdout, p.stderr
        except subprocess.TimeoutExpired:
            rc, out, err = 124, b"", b"client timeout"
        except FileNotFoundError:
            raise ExperimentError("the AWS CLI was not found", 4)
        self.calls += 1
        if rc != 0:
            self.failures += 1
        # the journalled exit code and stderr head of the latest call, for a caller of aws_read that must
        # say WHY a read failed (stage_run's input-checksum check, P15-WO-53); the same text as the journal
        self.last_call = {"exitCode": rc, "stderrHead": err.decode("utf-8", "replace")[:600]}
        self.journal.append({
            "at": at, "service": service, "operation": op, "kind": kind,
            "args": [a for a in args], "profile": profile or "(caller default)",
            "exitCode": rc, "elapsedMs": int((time.monotonic() - started) * 1000),
            "stderrHead": self.last_call["stderrHead"],
        })
        return rc, out, err

    def aws_read(self, service, op, args, raw_rel=None, profile=None):
        """A read-only AWS CLI call. Returns (exitCode, parsed JSON or None). With raw_rel the
        exact stdout bytes are stored create-only."""
        if (service, op) not in READ_ALLOW:
            raise ExperimentError("refused: %s %s is not in the read allowlist" % (service, op), 3)
        rc, out, err = self._run_aws(service, op, args, profile or self.read_profile, "read")
        if raw_rel is not None:
            self.store.write_bytes(raw_rel, out if rc == 0 else err)
        if rc != 0:
            return rc, None
        try:
            return rc, json.loads(out.decode("utf-8")) if out.strip() else {}
        except ValueError:
            return rc, None

    def s3_get_object(self, bucket, key, raw_rel, profile=None):
        """s3api get-object into the raw store (create-only target). Returns the exit code."""
        target = self.store.path(raw_rel)
        if os.path.lexists(target):
            raise ExperimentError("raw file already exists: %s" % raw_rel, 3)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        rc, out, err = self._run_aws("s3api", "get-object", ["--bucket", bucket, "--key", key, target],
                                     profile or self.read_profile, "read")
        if rc == 0 and os.path.exists(target):
            os.chmod(target, 0o444)
        return rc

    def aws_send_jobs(self, queue_url, entries, profile):
        """SQS SendMessageBatch (at most 10 entries): the ONLY direct mutating AWS call. Sent once;
        AWS_MAX_ATTEMPTS=1 (a lost answer is not resent; the collector reports what SQS shows)."""
        if not profile:
            raise ExperimentError("the submitter profile is required for SendMessageBatch", 2)
        if not 1 <= len(entries) <= 10:
            raise ExperimentError("SendMessageBatch takes 1..10 entries", 4)
        payload = json.dumps({"QueueUrl": queue_url, "Entries": entries}).encode("utf-8")
        tmp_dir = tempfile.mkdtemp(prefix="sc-exp-sqs-")  # mode 700
        try:
            path = os.path.join(tmp_dir, "send-message-batch.json")
            fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0), 0o600)
            with os.fdopen(fd, "wb") as f:
                f.write(payload)
            rc, out, err = self._run_aws("sqs", "send-message-batch", ["--cli-input-json", "file://" + path],
                                         profile, "write")
        finally:
            shutil.rmtree(tmp_dir, ignore_errors=True)
        parsed = None
        if rc == 0:
            try:
                parsed = json.loads(out.decode("utf-8"))
            except ValueError:
                parsed = None
        return rc, parsed

    # ------------------------------------------------------------------ approved scripts
    def run_approved(self, script, args, env_extra, log_rel, timeout):
        """Runs one approved script (dry run or --execute) with stdout+stderr stored create-only."""
        if script not in APPROVED_SCRIPTS:
            raise ExperimentError("refused: %s is not an approved script" % script, 3)
        base = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR", REPO_ROOT)
        argv = [os.path.join(base, script)] + list(args)
        env = scrubbed_env(env_extra)  # the script's AWS_PROFILE comes only from env_extra
        started = time.monotonic()
        at = iso()
        try:
            p = subprocess.run(argv, capture_output=True, timeout=timeout, env=env, cwd=REPO_ROOT)
            rc, out, err = p.returncode, p.stdout, p.stderr
        except subprocess.TimeoutExpired as e:
            rc, out, err = 124, e.stdout or b"", (e.stderr or b"") + b"\nclient timeout"
        self.store.write_bytes(log_rel, b"$ " + " ".join([script] + list(args)).encode() + b"\n--- stdout\n"
                               + out + b"\n--- stderr\n" + err)
        self.journal.append({"at": at, "script": script, "args": list(args), "exitCode": rc,
                             "elapsedMs": int((time.monotonic() - started) * 1000), "log": log_rel})
        return rc, out.decode("utf-8", "replace"), err.decode("utf-8", "replace")


# ---------------------------------------------------------------------- Terraform outputs
def tf_output(name, root=None):
    """One Terraform output (terraform output -json <name>) from the local state; no AWS call.
    Tests point SC_EXPERIMENT_TF_OUTPUTS_FILE at a JSON object of fixture outputs."""
    fixture = os.environ.get("SC_EXPERIMENT_TF_OUTPUTS_FILE")
    if fixture:
        with open(fixture, "r", encoding="utf-8") as f:
            outputs = json.load(f)
        if name not in outputs:
            raise ExperimentError("no Terraform output %s" % name, 3)
        return outputs[name]
    root = root or os.path.join(REPO_ROOT, "infra", "terraform", "envs", "course")
    try:
        p = subprocess.run(["terraform", "-chdir=%s" % root, "output", "-json", name],
                           capture_output=True, timeout=120)
    except (FileNotFoundError, subprocess.TimeoutExpired):
        raise ExperimentError("terraform output %s failed" % name, 3)
    if p.returncode != 0:
        raise ExperimentError("no Terraform output %s (is the stack deployed?)" % name, 3)
    return json.loads(p.stdout.decode("utf-8"))


# ---------------------------------------------------------------------- git (record checks)
def record_root():
    """Where human records are looked up: the repository (tests point SC_EXPERIMENT_RECORD_ROOT at
    a temporary directory; the override is recorded in run-context.json like every tool override)."""
    return os.environ.get("SC_EXPERIMENT_RECORD_ROOT", REPO_ROOT)


def git_record_ready(rel_path):
    """True when rel_path is tracked by git and unmodified in the working tree (the state the
    approved scripts require of a human-written record)."""
    git = os.environ.get("SC_EXPERIMENT_GIT_BIN", "git")
    root = record_root()
    full = os.path.join(root, rel_path)
    if not os.path.isfile(full) or os.path.islink(full):
        return False
    a = subprocess.run([git, "-C", root, "ls-files", "--error-unmatch", "--", rel_path],
                       capture_output=True)
    if a.returncode != 0:
        return False
    b = subprocess.run([git, "-C", root, "diff", "--quiet", "HEAD", "--", rel_path], capture_output=True)
    return b.returncode == 0


def head_sha():
    git = os.environ.get("SC_EXPERIMENT_GIT_BIN", "git")
    p = subprocess.run([git, "-C", REPO_ROOT, "rev-parse", "HEAD"], capture_output=True)
    return p.stdout.decode().strip() if p.returncode == 0 else "unknown"


# ---------------------------------------------------------------------- HTTP through curl
class Api:
    """HTTPS calls to the deployed API through curl. The bearer header lives in a mode-600 file
    OUTSIDE the repository, made by the human before the run (the same Authorization line that
    scripts/smoke-test.sh builds); this class passes its PATH to curl and never reads it."""

    def __init__(self, base_url, header_file, max_seconds=60):
        if not base_url.startswith("https://"):
            raise ExperimentError("the API base URL must be https", 2)
        self.base_url = base_url.rstrip("/")
        self.header_file = header_file
        self.max_seconds = max_seconds
        self._check_header_file()

    def _check_header_file(self):
        hf = self.header_file
        if not hf or not os.path.isfile(hf) or os.path.islink(hf):
            raise ExperimentError("the API header file is missing or a symlink (SC_API_AUTH_HEADER_FILE)", 2)
        real = os.path.realpath(hf)
        if real == REPO_ROOT or real.startswith(REPO_ROOT + os.sep):
            raise ExperimentError("the API header file must be outside the repository", 2)
        if os.stat(real).st_mode & 0o077:
            raise ExperimentError("the API header file must be mode 600", 2)

    def call(self, method, path, body=None, extra_headers=()):
        """Returns (http status int, body bytes, elapsed ms, response headers text). Status 0 means
        curl itself failed (timeout, connection)."""
        curl = os.environ.get("SC_EXPERIMENT_CURL_BIN", "curl")
        argv = [curl, "--silent", "--show-error", "--max-time", str(self.max_seconds), "--request", method,
                "--header", "Accept: application/json", "--header", "@" + self.header_file,
                "--dump-header", "-", "--write-out", "\n__SC_STATUS__%{http_code}"]
        for h in extra_headers:
            argv += ["--header", h]
        data = None
        if body is not None:
            argv += ["--header", "Content-Type: application/json", "--data-binary", "@-"]
            data = json.dumps(body).encode("utf-8")
        argv.append(self.base_url + path)
        t0 = time.monotonic()
        try:
            p = subprocess.run(argv, input=data, capture_output=True, timeout=self.max_seconds + 15)
            out = p.stdout
        except subprocess.TimeoutExpired:
            out = b""
        elapsed = int((time.monotonic() - t0) * 1000)
        marker = out.rfind(b"\n__SC_STATUS__")
        if marker < 0:
            return 0, b"", elapsed, ""
        status_txt = out[marker + len(b"\n__SC_STATUS__"):].strip()
        head_body = out[:marker]
        while head_body.startswith(b"HTTP/") and b" 100" in head_body[:16]:
            cut = head_body.find(b"\r\n\r\n")
            if cut < 0:
                break
            head_body = head_body[cut + 4:]
        sep = head_body.find(b"\r\n\r\n")
        if sep < 0:
            sep = head_body.find(b"\n\n")
            hdr, payload = (head_body[:sep], head_body[sep + 2:]) if sep >= 0 else (b"", head_body)
        else:
            hdr, payload = head_body[:sep], head_body[sep + 4:]
        try:
            status = int(status_txt)
        except ValueError:
            status = 0
        return status, payload, elapsed, hdr.decode("utf-8", "replace")
