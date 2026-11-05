# Orchestrator link check, 2026-11-05. Run from the repository root: python3 -I <this file>
# 1. markdown links  [text](target)  in the four live documents (relative to the file's folder)
# 2. every path in the 'git add' staging block of orchestrator-summary.md (D=docs/agent-runs/phase-03 expanded)
# 3. backticked tokens that look like repository paths, resolved against: the file's folder, the phase folder, the repo root
import os, re, sys
P = "docs/agent-runs/phase-03"
DOCS = [f"{P}/INDEX.md", f"{P}/RELOCATIONS.md", f"{P}/orchestrator-summary.md", f"{P}/verification/hocon-evidence/README.md", f"{P}/verification/ror/README.md", f"{P}/verification/ror/ror-official-spec.md", f"{P}/verification/ror/raw-capture/README.md", f"{P}/verification/web-check/README.md", f"{P}/verification/cache-inventory/README.md", f"{P}/verification/security-check/README.md", f"{P}/handoff/later-phase-notices.md"]
bad = 0
def exists(path): return os.path.exists(path)
print("== 1. markdown links ==")
n = 0
for d in DOCS:
    base = os.path.dirname(d)
    for m in re.finditer(r"\[[^\]]*\]\(([^)]+)\)", open(d, encoding="utf-8").read()):
        t = m.group(1).split("#")[0]
        if not t or t.startswith(("http://", "https://", "mailto:")): continue
        n += 1
        if not exists(os.path.normpath(os.path.join(base, t))):
            bad += 1; print("BROKEN", d, "->", t)
print(f"checked {n} links")
print("== 2. staging paths ==")
s = open(f"{P}/orchestrator-summary.md", encoding="utf-8").read()
block = s[s.index("# build, version ledger"): s.index("# optional: not created")]
block = block.replace("\\\n", " ")
n = 0
for line in block.splitlines():
    line = line.strip()
    if not line.startswith("git add"): continue
    for tok in line.split("#")[0].split()[2:]:
        tok = tok.replace("$D", P)
        n += 1
        if not exists(tok):
            bad += 1; print("MISSING staging path", tok)
print(f"checked {n} staging paths")
print("== 3. backticked repository paths ==")
n = 0; miss = []
for d in DOCS:
    base = os.path.dirname(d)
    for tok in set(re.findall(r"`([A-Za-z0-9_./-]+\.[A-Za-z0-9]+|[A-Za-z0-9_.-]+/(?:[A-Za-z0-9_.-]+/?)*)`", open(d, encoding="utf-8").read())):
        if "/" not in tok and not tok.endswith((".md", ".log", ".py", ".sh", ".txt", ".patch", ".sha256", ".scala", ".sbt")): continue
        if tok.startswith(("http", "~", "<")) or "*" in tok or "<" in tok: continue
        n += 1
        if not any(exists(os.path.normpath(os.path.join(b, tok))) for b in (base, P, ".")):
            miss.append((d, tok))
for d, tok in sorted(miss): print("NOT FOUND (informational)", os.path.basename(d), "->", tok)
print(f"checked {n} backticked tokens; {len(miss)} not found")
print("RESULT: broken links + missing staging paths =", bad)
sys.exit(1 if bad else 0)
