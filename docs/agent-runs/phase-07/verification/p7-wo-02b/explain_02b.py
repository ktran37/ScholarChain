"""Read-only: why non-Parquet files differ between the P7-WO-02b run and the repair 02 step B run.
Compares each differing file with its output root masked, and the same pair for repair 02's own
two runs (same code) as the noise baseline. Writes stdout only."""
import difflib, json, os, re, sys

ROOT = sys.argv[1]
RUN = "run-9e35908d2405e70f02d7e11b7fb56137"
PAIRS = {
    "02b-vs-r2": (f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run", f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run"),
    "r2-vs-r2run2": (f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run", f"{ROOT}/modules/spark/target/p7-wo-02-r2/sample-run-2"),
    "02b-vs-02brun2": (f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run", f"{ROOT}/modules/spark/target/p7-wo-02b/sample-run-2"),
}


def text(root, rel):
    s = open(f"{root}/{RUN}/{rel}", encoding="utf-8", errors="replace").read()
    s = s.replace(root, "<ROOT>")
    return s


def norm_lineage(s):
    # RDD ids and plan ids are numbering only
    s = re.sub(r"\[\d+\]", "[N]", s)
    s = re.sub(r"#\d+", "#N", s)
    return s


def nonparquet(root):
    out = set()
    for base, _, names in os.walk(f"{root}/{RUN}"):
        for n in names:
            rel = os.path.relpath(os.path.join(base, n), f"{root}/{RUN}")
            if not (rel.endswith(".parquet") or rel.endswith(".parquet.crc") or rel.endswith(".crc")):
                out.add(rel)
    return out


for name, (a, b) in PAIRS.items():
    print(f"==== {name}")
    rels = sorted(nonparquet(a) & nonparquet(b))
    raw = [r for r in rels if open(f"{a}/{RUN}/{r}", "rb").read() != open(f"{b}/{RUN}/{r}", "rb").read()]
    masked = [r for r in raw if text(a, r) != text(b, r)]
    print("non-Parquet, non-crc files differing raw:", len(raw), "after masking the output root:", len(masked))
    lin = [r for r in masked if r.startswith("_lineage/")]
    lin_left = [r for r in lin if norm_lineage(text(a, r)) != norm_lineage(text(b, r))]
    print("  _lineage files differing after masking:", len(lin), "after also normalizing RDD/plan ids:", len(lin_left), lin_left)
    for r in [r for r in masked if not r.startswith("_lineage/")]:
        ta, tb = text(a, r), text(b, r)
        try:
            ja, jb = json.loads(ta), json.loads(tb)

            def leaves(x, p=""):
                if isinstance(x, dict):
                    for k in sorted(x):
                        yield from leaves(x[k], f"{p}.{k}")
                elif isinstance(x, list):
                    for i, v in enumerate(x):
                        yield from leaves(v, f"{p}[{i}]")
                else:
                    yield p, x

            la, lb = dict(leaves(ja)), dict(leaves(jb))
            dk = sorted(k for k in set(la) | set(lb) if la.get(k) != lb.get(k))
            kinds = sorted({re.sub(r"\[\d+\]", "[i]", k) for k in dk})
            print(f"  {r}: {len(dk)} differing leaves; leaf kinds: {kinds[:12]}{' ...' if len(kinds) > 12 else ''}")
        except ValueError:
            d = list(difflib.unified_diff(ta.splitlines(), tb.splitlines(), lineterm="", n=0))
            print(f"  {r}: not JSON; {len(d)} diff lines")
