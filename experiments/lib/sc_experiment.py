"""Shared helpers for the Phase 15 experiment commands (owner: experiment-engineer).

Python 3.9 standard library only. Every experiment command is started by
scripts/run-experiment.sh, which sets the SC_EXPERIMENT_* variables, creates the (new, empty)
outputDir and runs the command once. This module gives the commands:

  * RawStore: create-only raw files (O_CREAT | O_EXCL, never overwritten, made read-only after
    writing) and an append-only journal for time series; SHA256SUMS is written once at the end.
  * QueryBudget: a thread-safe query cap that can never be exceeded (SC_EXPERIMENT_MAX_TOTAL_QUERIES
    and optional per-level caps).
  * Context: the run context read from SC_EXPERIMENT_*; refuses to run without them.
  * write_counters: <outputDir>/counters.json with totalQueries, written create-only in every
    outcome (run-experiment.sh checks totalQueries <= maxTotalQueries afterwards).

Rule version: experiment-lib/1. A change in behaviour is a new version.
"""

import datetime
import hashlib
import json
import os
import stat
import sys
import threading
import time

LIB_VERSION = "experiment-lib/1"

REQUIRED_ENV = (
    "SC_EXPERIMENT_ID",
    "SC_EXPERIMENT_OUTPUT_DIR",
    "SC_EXPERIMENT_MAX_TOTAL_QUERIES",
    "SC_EXPERIMENT_MAX_CLIENTS",
    "SC_EXPERIMENT_WALL_CLOCK_SECONDS",
    "SC_EXPERIMENT_COST_BOUND_USD",
    "SC_EXPERIMENT_REGION",
)

# Tool overrides used ONLY by the offline tests (fakes). Context() refuses a run in which any of
# them is set unless the explicit offline sentinel is set too (SC_EXPERIMENT_OFFLINE_TEST=1 AND the
# fake region OFFLINE_REGION, which is no AWS Region), so a live run can never use a fake tool or a
# redirected record, previous-stage or scripts root (review P15-WO-07-16 finding 3). A run that
# used overrides says so in run-context.json; combine_stages.py and redact_raw.py flag it.
TOOL_OVERRIDES = (
    "SC_EXPERIMENT_AWS_BIN",
    "SC_EXPERIMENT_CURL_BIN",
    "SC_EXPERIMENT_TF_OUTPUTS_FILE",
    "SC_EXPERIMENT_SCRIPTS_DIR",
    "SC_EXPERIMENT_SLEEP_SCALE",
    "SC_EXPERIMENT_GIT_BIN",
    "SC_EXPERIMENT_RECORD_ROOT",
    "SC_EXPERIMENT_PREVIOUS_ROOT",
)


class ExperimentError(Exception):
    """A refusal or failure with an exit code (2 usage, 3 refused, 4 failed)."""

    def __init__(self, message, code=4):
        Exception.__init__(self, message)
        self.code = code


def utc_now():
    return datetime.datetime.now(datetime.timezone.utc)


def iso(ts=None):
    t = ts or utc_now()
    return t.strftime("%Y-%m-%dT%H:%M:%S.") + "%03dZ" % (t.microsecond // 1000)


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def canonical_json(obj):
    """Compact JSON with sorted keys (the form whose sha256 is recorded)."""
    return json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def log(msg):
    sys.stdout.write("%s %s\n" % (iso(), msg))
    sys.stdout.flush()


def sleep(seconds):
    """time.sleep scaled by SC_EXPERIMENT_SLEEP_SCALE (tests set 0)."""
    scale = float(os.environ.get("SC_EXPERIMENT_SLEEP_SCALE", "1"))
    if seconds > 0 and scale > 0:
        time.sleep(seconds * scale)


def _check_rel(rel):
    if not rel or rel.startswith("/") or "\\" in rel:
        raise ExperimentError("raw path must be relative: %r" % rel, 3)
    parts = rel.split("/")
    if any(p in ("", ".", "..") for p in parts):
        raise ExperimentError("raw path must not contain empty, '.' or '..' segments: %r" % rel, 3)


class RawStore:
    """Create-only raw result files under one root directory.

    write_* refuses an existing path (os.O_EXCL): a raw file is written once and never replaced.
    Each file is made read-only (0444) as soon as it is written. seal() writes SHA256SUMS (also
    create-only) over every regular file under the root, in sorted order, shasum -a 256 format.
    """

    def __init__(self, root):
        if not os.path.isdir(root) or os.path.islink(root):
            raise ExperimentError("output directory does not exist or is a symlink: %s" % root, 3)
        self.root = os.path.realpath(root)
        self._lock = threading.Lock()
        self._sealed = False

    def path(self, rel):
        _check_rel(rel)
        return os.path.join(self.root, *rel.split("/"))

    def _open_new(self, rel):
        if self._sealed:
            raise ExperimentError("raw store is sealed; no file may be added: %s" % rel, 3)
        p = self.path(rel)
        parent = os.path.dirname(p)
        os.makedirs(parent, exist_ok=True)
        if os.path.realpath(parent) != parent:
            raise ExperimentError("raw path has a symlinked parent: %s" % rel, 3)
        try:
            fd = os.open(p, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
        except FileExistsError:
            raise ExperimentError("raw file already exists and is never overwritten: %s" % rel, 3)
        return p, fd

    def write_bytes(self, rel, data):
        with self._lock:
            p, fd = self._open_new(rel)
            try:
                view = memoryview(data)
                while view:
                    n = os.write(fd, view)
                    view = view[n:]
                os.fsync(fd)
            finally:
                os.close(fd)
            os.chmod(p, stat.S_IRUSR | stat.S_IRGRP | stat.S_IROTH)
            return sha256_bytes(data)

    def write_text(self, rel, text):
        return self.write_bytes(rel, text.encode("utf-8"))

    def write_json(self, rel, obj):
        return self.write_text(rel, json.dumps(obj, indent=2, sort_keys=True, ensure_ascii=False) + "\n")

    def exists(self, rel):
        return os.path.lexists(self.path(rel))

    def journal(self, rel):
        with self._lock:
            p, fd = self._open_new(rel)
        return Journal(p, fd)

    def seal(self):
        """Writes SHA256SUMS once; returns {relative path: sha256}."""
        with self._lock:
            sums = {}
            for dirpath, dirnames, filenames in os.walk(self.root):
                dirnames.sort()
                for name in sorted(filenames):
                    full = os.path.join(dirpath, name)
                    rel = os.path.relpath(full, self.root).replace(os.sep, "/")
                    if rel == "SHA256SUMS" or os.path.islink(full):
                        continue
                    sums[rel] = sha256_file(full)
            text = "".join("%s  %s\n" % (sums[k], k) for k in sorted(sums))
        self.write_text("SHA256SUMS", text)
        with self._lock:
            self._sealed = True
        return sums


class Journal:
    """An append-only JSON-lines file: created once (O_EXCL), lines appended and fsynced, never
    rewritten. close() makes it read-only."""

    def __init__(self, path, fd):
        self.path = path
        self._f = os.fdopen(fd, "a", encoding="utf-8")
        self._lock = threading.Lock()
        self.lines = 0

    def append(self, obj):
        with self._lock:
            self._f.write(json.dumps(obj, sort_keys=True, ensure_ascii=False) + "\n")
            self._f.flush()
            os.fsync(self._f.fileno())
            self.lines += 1

    def close(self):
        with self._lock:
            if not self._f.closed:
                self._f.close()
                os.chmod(self.path, stat.S_IRUSR | stat.S_IRGRP | stat.S_IROTH)


class QueryBudget:
    """Thread-safe query cap. acquire() returns True and counts the query only while the total cap
    (and the optional level cap) has room; it never lets the count pass a cap."""

    def __init__(self, max_total):
        if not isinstance(max_total, int) or max_total < 0:
            raise ExperimentError("max_total must be a non-negative integer", 2)
        self.max_total = max_total
        self.issued = 0
        self.refused = 0
        self._level = {}
        self._level_cap = {}
        self._lock = threading.Lock()

    def set_level_cap(self, level, cap):
        with self._lock:
            self._level_cap[level] = cap
            self._level.setdefault(level, 0)

    def acquire(self, level=None):
        with self._lock:
            if self.issued >= self.max_total:
                self.refused += 1
                return False
            if level is not None:
                cap = self._level_cap.get(level)
                if cap is not None and self._level.get(level, 0) >= cap:
                    self.refused += 1
                    return False
                self._level[level] = self._level.get(level, 0) + 1
            self.issued += 1
            return True

    def level_issued(self, level):
        with self._lock:
            return self._level.get(level, 0)


OFFLINE_SENTINEL = "SC_EXPERIMENT_OFFLINE_TEST"
OFFLINE_REGION = "xx-offline-1"


def check_overrides(env):
    """[] for a live run without overrides; the override names for a sentinel offline test run;
    refuses every other combination."""
    present = sorted(k for k in TOOL_OVERRIDES if env.get(k))
    offline = env.get(OFFLINE_SENTINEL) == "1"
    region = env.get("SC_EXPERIMENT_REGION", "")
    if offline and region != OFFLINE_REGION:
        raise ExperimentError("%s=1 needs SC_EXPERIMENT_REGION=%s (no live run is an offline test)" % (
            OFFLINE_SENTINEL, OFFLINE_REGION), 3)
    if region == OFFLINE_REGION and not offline:
        raise ExperimentError("region %s is the offline test region; set %s=1 only in the offline tests" % (
            OFFLINE_REGION, OFFLINE_SENTINEL), 3)
    if present and not offline:
        raise ExperimentError("test-only override variable(s) %s are set in a live run; unset them" % ", ".join(present), 3)
    return present


class Context:
    """The run context from scripts/run-experiment.sh (SC_EXPERIMENT_*)."""

    def __init__(self, env=None):
        env = os.environ if env is None else env
        missing = [k for k in REQUIRED_ENV if not env.get(k)]
        if missing:
            raise ExperimentError(
                "missing %s: run this command through scripts/run-experiment.sh" % ", ".join(missing), 2
            )
        self.experiment_id = env["SC_EXPERIMENT_ID"]
        self.output_dir = env["SC_EXPERIMENT_OUTPUT_DIR"]
        try:
            self.max_total_queries = int(env["SC_EXPERIMENT_MAX_TOTAL_QUERIES"])
            self.max_clients = int(env["SC_EXPERIMENT_MAX_CLIENTS"])
            self.wall_clock_seconds = int(env["SC_EXPERIMENT_WALL_CLOCK_SECONDS"])
            self.cost_bound_usd = float(env["SC_EXPERIMENT_COST_BOUND_USD"])
        except ValueError:
            raise ExperimentError("an SC_EXPERIMENT_* bound is not a number", 2)
        self.region = env["SC_EXPERIMENT_REGION"]
        self.started_monotonic = time.monotonic()
        self.started_at = iso()
        self.overrides = check_overrides(env)
        self.offline_test = bool(env.get(OFFLINE_SENTINEL) == "1")
        self.store = RawStore(self.output_dir)

    def seconds_left(self, reserve=0):
        return self.wall_clock_seconds - reserve - (time.monotonic() - self.started_monotonic)

    def record_start(self, argv, extra=None):
        doc = {
            "schema": "experiment-run-context-v1",
            "libVersion": LIB_VERSION,
            "experimentId": self.experiment_id,
            "argv": list(argv),
            "startedAt": self.started_at,
            "region": self.region,
            "bounds": {
                "maxTotalQueries": self.max_total_queries,
                "maxClients": self.max_clients,
                "wallClockSeconds": self.wall_clock_seconds,
                "costBoundUsd": self.cost_bound_usd,
            },
            "toolOverridesPresent": self.overrides,
            "offlineTestRun": self.offline_test,
            "clock": "local system clock, UTC, millisecond ISO-8601 (NTP-synchronised host assumed); "
            "AWS-side series keep their own server timestamps",
        }
        if extra:
            doc.update(extra)
        self.store.write_json("run-context.json", doc)


def write_counters(store, total_queries, extra=None):
    """<outputDir>/counters.json, create-only. totalQueries is the integer the runner checks."""
    if not isinstance(total_queries, int) or total_queries < 0:
        raise ExperimentError("totalQueries must be a non-negative integer", 4)
    doc = {"schema": "experiment-counters-v1", "totalQueries": total_queries}
    if extra:
        for k, v in extra.items():
            if k == "totalQueries":
                raise ExperimentError("extra counters may not redefine totalQueries", 4)
            doc[k] = v
    return store.write_json("counters.json", doc)


NOT_RECORDED = "not recorded"

def install_term_handler():
    """SIGTERM (scripts/run-experiment.sh's wall-clock timeout sends TERM, then KILL 30 s later)
    becomes an ExperimentError in the main thread, so every `finally` writes its summary, counters
    and SHA256SUMS before the KILL (review finding 8)."""
    import signal

    def handler(signum, frame):
        raise ExperimentError("terminated by SIGTERM (the wall-clock bound); partial results sealed", 4)

    signal.signal(signal.SIGTERM, handler)


def main_wrapper(fn):
    """Runs fn(); maps ExperimentError to its exit code; any other exception exits 4."""
    install_term_handler()
    try:
        rc = fn()
        sys.exit(0 if rc is None else rc)
    except ExperimentError as e:
        sys.stderr.write("::fail:: %s\n" % e)
        sys.exit(e.code)
