# Work order P13B-B9 round 1: review of P13B-B1 and P13B-B2 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only review; you write nothing (the orchestrator saves your final message verbatim under `docs/agent-runs/phase-13b/reviews/`).

Scope (uncommitted working tree on `main`, HEAD `208f607`): `project/Versions.scala`, `project/Dependencies.scala`, `project/ClasspathFence.scala`, `build.sbt`, `project/src/test/scala/VersionLedgerSpec.scala`, `docker/batch/Dockerfile`, `reports/dependency-updates/aws-sdk-2.57.8.md`.

Read: the work orders `docs/agent-runs/phase-13b/work-orders/P13B-B1-dependency-updater.md` and `P13B-B2-build-engineer.md`; the agent reports `docs/agent-runs/phase-13b/agent-reports/p13b-b1-dependency-updater-report.md` and `p13b-b2-build-engineer-report.md`; the eight approval records `docs/agent-runs/phase-13b/human-gate-library-awsSdk-*.md` (use Read for the `secretsmanager` one: the guard blocks Bash commands containing "secret"); `CLAUDE.md` and `docs/agents.md` (amendment A, module graph); `docs/agent-runs/phase-13b/drafts/preparation.md` decisions 8-11.

Check at least:
1. Amendment A: each coordinate matches its own record (group, artifact, version, scope, module); constant equals 2.57.8; no AWS coordinate outside `project/Dependencies.scala`; nothing beyond the eight artifacts.
2. HTTP-client fence: does `httpClientFence` actually inspect the resolved Runtime classpath of storage, rag and services (and the AWS-free modules), is it in `gateCommands`, can it pass vacuously (for example an empty classpath, a renamed project, a skipped module), and is the demonstrated failure in the B2 report consistent with the code.
3. Module graph (decision 11): `services -> core, rag, storage, entityResolution`; `rag` still cannot reach `storage` directly or transitively; `entityResolution -> core` only; every `VersionLedgerSpec` assertion that flipped from rejecting to accepting is exactly what decision 11 requires and no wider. This is the change the human must review: list each flipped assertion with your verdict.
4. `docker/batch/Dockerfile`: pin equal to the services image, non-root, percentage heap, the `"$@"` contract, no shell injection beyond `$JAVA_OPTS`, and that the spec's negatives really cover it.
5. Assembly: no AWS SDK in Hadoop or Spark job jars; no merge rule hides a conflict.
6. B1 vulnerability review: are its claims supported by what it says it ran; what is not covered (third-party transitives such as `reactive-streams`).
7. Constitutional drift: `CLAUDE.md` "Module dependency boundaries" now disagrees with the build; state the consequence and whether it blocks.

Use only your allowlisted read-only Bash (`git status`, `git diff`, `git log`, `git show`, `ls`, `.claude/hooks/validate-agent-files.sh --all`), one plain command per call, plus Read, Grep, Glob. Do not run sbt (another agent's sbt may be running). Run `.claude/hooks/validate-agent-files.sh --all` once and report its output.

Report: verdict APPROVE, APPROVE WITH CONDITIONS, or REQUEST CHANGES; findings numbered `P13B-R1-NN` with severity (CRITICAL, MAJOR, MINOR, NIT), file and line, owner, and the fix; then the standard report contract (STATUS ... NEXT GATE).
