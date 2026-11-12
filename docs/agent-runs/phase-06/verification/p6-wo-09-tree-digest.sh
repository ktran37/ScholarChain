#!/bin/bash
# Tree identity for the Phase 6 gate: HEAD, digest of tracked changes, digest of untracked source files.
# docs/agent-runs/phase-06/ (evidence written during the gate) and ignored paths are excluded.
cd "$(git rev-parse --show-toplevel)" || exit 1
echo "HEAD $(git rev-parse HEAD)"
echo "tracked-diff-sha256 $(git diff HEAD --binary -- . ':(exclude)docs/agent-runs/phase-06' | shasum -a 256 | cut -c1-64)"
echo "untracked-files $(git ls-files --others --exclude-standard | grep -v '^docs/agent-runs/phase-06/' | wc -l | tr -d ' ')"
echo "untracked-sha256 $(git ls-files --others --exclude-standard | grep -v '^docs/agent-runs/phase-06/' | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "$f"; done | shasum -a 256 | cut -c1-64)"
