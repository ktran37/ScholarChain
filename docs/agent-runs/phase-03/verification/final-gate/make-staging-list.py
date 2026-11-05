# Orchestrator helper, 2026-11-05. Regenerates the 'git add' staging block in orchestrator-summary.md from the
# filesystem, so no untracked evidence file can be missed. It only edits the summary text; it never runs git add.
# Run from the repository root:  python3 -I docs/agent-runs/phase-03/verification/final-gate/make-staging-list.py
import os, subprocess
P = "docs/agent-runs/phase-03"
human_or_history = {f"{P}/{n}" for n in (
    "ratification.md", "commit.txt", "human-gate-library-typesafeConfig.md", "human-gate.md",
    "amendment-A-readme-rows.md", "amendment-A-role-patch.patch", "amendment-A.sha256",
    "probe-amendment-A3.log", "probe-amendment-A3.sh", "review.md",
    "factory-engineer-report.md", "documentation-engineer-report.md")}
tracked = set(subprocess.run(["git", "ls-files", P], capture_output=True, text=True).stdout.split())
files = []
for d, _, fs in os.walk(P):
    for f in fs:
        p = os.path.join(d, f)
        if f == ".DS_Store" or p in human_or_history or p in tracked or p.startswith(f"{P}/gate-assessment-evidence/"):
            continue
        files.append(p)
groups = {}
for p in sorted(files):
    rel = p[len(P) + 1:]
    groups.setdefault(os.path.dirname(rel) or ".", []).append(rel)
lines = [
    "# build, version ledger, library (HOCON addendum)",
    "git add .gitignore build.sbt project/Versions.scala project/Dependencies.scala project/src/test/scala/VersionLedgerSpec.scala",
    "git add reports/dependency-updates/typesafe-config-1.4.9.md", "",
    "# source and datasets (core now includes HoconDocumentParser, the ROR rule and RorIdSpec; datasets includes schemas/personal-data.md)",
    "git add modules/core/src/main/scala/org modules/core/src/test/scala/org",
    "git add datasets                                   # none from the ignored cache", "",
    "# README: one ror line and two 'Illustrative only' labels (documentation-engineer)",
    "git add README.md", "",
    "# evidence (every untracked file under docs/agent-runs/phase-03 except the human-owned records and gate-assessment-evidence)",
    "D=docs/agent-runs/phase-03"]
for g in sorted(groups, key=lambda x: (x != ".", x)):
    items = groups[g]
    for i in range(0, len(items), 3):
        chunk = items[i:i + 3]
        lines.append("git add " + " ".join(f"$D/{c}" for c in chunk))   # one complete command per line, no continuations
lines += ["", "# yours to stage (human-written; the orchestrator does not list these as staged work)",
          "git add $D/human-gate-library-typesafeConfig.md    # your approval record",
          "# git add $D/human-gate.md                          # when you write it",
          "# git add $D/commit.txt                             # only after you record this phase's hash", "",
          "# optional: not created by the orchestrator; stage only if you want it committed",
          "# git add $D/gate-assessment-evidence"]
block = "\n".join(lines) + "\n"
path = f"{P}/orchestrator-summary.md"
s = open(path, encoding="utf-8").read()
a = s.index("# build, version ledger")
b = s.index("```", a)
open(path, "w", encoding="utf-8").write(s[:a] + block + s[b:])
print(f"{len(files)} evidence files listed")
