# Orchestrator probe, 2026-11-05. Run: python3 -I ror-checksum-probe.py
# Checks ROR identifiers against the ROR ID structure as the orchestrator recalls it
# (NOT verified against the ROR documentation in this session):
#   9 characters: '0' + 6 Crockford base32 characters (no i, l, o, u) + 2 decimal checksum digits;
#   checksum = 98 - ((base32 value of the 6 characters * 100) mod 97)  (ISO 7064 mod 97-10).
# Inputs: three real ROR ids from datasets/samples (cited in review round 2) and two ids that
# the core tests accept (NodeIdSpec.scala:50 and :110).
A = "0123456789abcdefghjkmnpqrstvwxyz"
SAMPLES = [("046rm7j60", "datasets/samples"), ("03bea9k73", "datasets/samples"),
           ("035gt5s03", "datasets/samples"), ("05gq02987", "NodeIdSpec.scala:110 accepts"),
           ("0exmpl000", "NodeIdSpec.scala:50, StableIdsSpec.scala:327 accept")]
for rid, src in SAMPLES:
    problems = []
    if not rid.startswith("0"):
        problems.append("does not start with 0")
    body, chk = rid[1:7], rid[7:]
    bad = [c for c in body if c not in A]
    if bad:
        problems.append("characters outside the Crockford alphabet: " + "".join(sorted(set(bad))))
    if not bad:
        n = 0
        for c in body:
            n = n * 32 + A.index(c)
        calc = f"{98 - ((n * 100) % 97):02d}"
        if calc != chk:
            problems.append(f"checksum {chk} != computed {calc}")
    print(f"{rid:10} [{src}] ->", "valid" if not problems else "INVALID: " + "; ".join(problems))
