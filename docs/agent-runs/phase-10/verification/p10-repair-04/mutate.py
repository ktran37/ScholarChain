"""P10-repair-04 fault injection: each mutation reverts or bends one repair (exact, unique
replacements in one file), runs the named specs with sbt, expects every named test to FAIL, then
restores the file byte for byte (sha256 compared; plain write of the original bytes, no cp -p).
Writes mutation/<id>.log and appends to mutation/summary.tsv. Run from the repository root:
    python3 -I modules/services/target/p10-repair-04/mutate.py [ID ...]
"""
import hashlib, os, subprocess, sys

ROOT = os.getcwd()
SVC = os.path.join(ROOT, "modules/services")
OUT = os.path.join(SVC, "target/p10-repair-04/mutation")
Q = "src/main/scala/org/scholarchain/services/app/QueryService.scala"
P = "org.scholarchain.services."
R3, R4 = "ReviewRound3Spec", "ReviewRound4Spec"

CANCEL = "                    case _: CancellationException => cancelledAtDeadline.get\n"
WATCHDOG_TEST = "R4-1: a keyed sync timeout ended by the deadline watchdog"

MUTATIONS = [
    ("M44", "R4-1 fix reverted: a cancellation is never the timeout case", Q,
     [(CANCEL, "                    case _: CancellationException => false\n")],
     [R4], [WATCHDOG_TEST]),
    ("M44r", "R4-1 fix reverted (rerun: the seam makes the watchdog win every time)", Q,
     [(CANCEL, "                    case _: CancellationException => false\n")],
     [R4], [WATCHDOG_TEST]),
    ("M45", "R4-1 watchdog never sets its flag", Q,
     [("    if (!slot.isDone) { cancelled.set(true); slot.cancel(true) }",
       "    if (!slot.isDone) { slot.cancel(true) }")],
     [R4], [WATCHDOG_TEST]),
    ("M46", "R4-1 every cancellation is a timeout (shutdown's too)", Q,
     [(CANCEL, "                    case _: CancellationException => true\n")],
     [R4], ["R4-1: shutdown cancelling a queued keyed sync query"]),
    ("M47", "R4-1 reviewer variant: a watchdog cancellation during shutdown is not a timeout", Q,
     [(CANCEL, "                    case _: CancellationException => cancelledAtDeadline.get && !stopping.get\n")],
     [R4], ["R4-1: a watchdog-ended sync timeout during shutdown"]),
    ("M48", "R4-2 reverted: a failed job read always says same key", Q,
     [("        case Left(e)     => Left(unrecorded(e))", "        case Left(e)     => Left(pending(e))")],
     [R3, R4], ["R3-3: a failed read of the job after a sync timeout",
                "R4-2: a failed job read after a watchdog-ended sync timeout",
                "R4-1: a watchdog-ended sync timeout during shutdown"]),
    ("M49", "R4-2 overshoot: a failed job read always says new key", Q,
     [("        case Left(e)     => Left(unrecorded(e))", "        case Left(e)     => Left(keyed(e))")],
     [R4], ["R4-2: a failed job read outside a timeout"]),
]


def sha(b):
    return hashlib.sha256(b).hexdigest()


def main(ids):
    os.makedirs(OUT, exist_ok=True)
    summary = os.path.join(OUT, "summary.tsv")
    if not os.path.exists(summary):
        with open(summary, "w") as f:
            f.write("id\tmutation\tfile\tspecs\tverdict\tsbt\tsha256_before\tsha256_after\trestore\n")
    for mid, what, rel, pairs, specs, frags in MUTATIONS:
        if ids and mid not in ids:
            continue
        path = os.path.join(SVC, rel)
        with open(path, "rb") as f:
            orig = f.read()
        before = sha(orig)
        text = orig.decode("utf-8")
        bad = [old for old, _ in pairs if text.count(old) != 1]
        rc = -1
        if bad:
            verdict = "PATTERN-NOT-UNIQUE"
        else:
            mutated = text
            for old, new in pairs:
                mutated = mutated.replace(old, new)
            log = os.path.join(OUT, mid + ".log")
            try:
                with open(path, "wb") as f:
                    f.write(mutated.encode("utf-8"))
                with open(log, "wb") as lf:
                    lf.write(("# %s %s\n# file %s sha256 %s\n# specs %s tests %s\n"
                              % (mid, what, rel, before, specs, frags)).encode())
                    lf.flush()
                    cmd = "services/testOnly " + " ".join(P + s for s in specs)
                    rc = subprocess.run(["sbt", "-batch", cmd], cwd=ROOT, stdout=lf,
                                        stderr=subprocess.STDOUT).returncode
                with open(log, "rb") as lf:
                    out = lf.read().decode("utf-8", "replace")
                failed = [l for l in out.splitlines() if "==> X" in l]
                hit = [fr for fr in frags if any(fr in l for l in failed)]
                if "Compilation failed" in out or "[error] (services / Compile" in out:
                    verdict = "COMPILE-ERROR"
                elif len(hit) == len(frags):
                    verdict = "CAUGHT (all %d targeted tests failed)" % len(frags)
                elif hit:
                    verdict = "PARTLY CAUGHT (%d of %d targeted tests failed)" % (len(hit), len(frags))
                else:
                    verdict = "SURVIVED (targeted tests passed)"
            finally:
                with open(path, "wb") as f:
                    f.write(orig)
        with open(path, "rb") as f:
            after = sha(f.read())
        restored = "RESTORED" if after == before else "RESTORE-MISMATCH"
        row = (mid, what, rel, "+".join(specs), verdict, "sbt exit %d" % rc, before, after, restored)
        with open(summary, "a") as f:
            f.write("\t".join(row) + "\n")
        print(mid, verdict, restored, flush=True)


if __name__ == "__main__":
    main(set(sys.argv[1:]))
