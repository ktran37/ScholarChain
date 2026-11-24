# P17-WO-02b documentation-engineer: docs/service-limits.md

File: `docs/service-limits.md` only. Common rules: `P17-COMMON-rules.md`.

Source: `docs/agent-runs/phase-17/verification/service-limits-evidence.md` (infra-engineer, read 2026-11-24). Write the README Phase 17 page "recording the current verified limits and Region availability used by the implementation":

- A Region and availability table (us-east-1 per service, with what is not verified, the `use1-az3` exception included).
- Per service: limit, value, documentation URL, date read, where the repository uses it (file:line, repaired to full repository paths), inside or not, and how (enforced in code, or only by configuration). Keep the limits that matter; link the evidence file for the rest.
- The eight findings of the evidence file, stated plainly as limitations (EC2 and Fargate default vCPU, S3 Vectors index mode, AZ IDs, the Neptune out-of-memory result, the rest).
- Limits that are defaults, not applied quotas; what the human should read before a redeploy.
- Recorded provider limits for Anthropic and Voyage, marked as recorded and not re-read.

Spot-check at least ten file:line citations by reading the file, and at least the ones you quote in prose. Do not add a limit that is not in the evidence file. Where `docs/storage.md` section 11 disagrees, name the difference (do not edit it).
