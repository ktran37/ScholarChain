# Work order P13B-B4-REPAIR-01: stub identity, P11-R4-01 window, DynamoDB numbers (storage-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `docs/agent-runs/phase-13b/reviews/part-b-round-04-b4-b7r-b1r-code-reviewer.md` findings P13B-R4-03, -04, -06. All limits and host rules of `work-orders/P13B-B4-storage-engineer.md` apply ($0, no AWS call, territory `modules/storage/**` and `modules/storage-api/**`, one plain Bash command per call, sbt in the foreground one at a time, never `dangerouslyDisableSandbox`, no Bash command containing "secret", "credentials" or ".key").

## Changes

1. **R4-03: stub identity.** Replace `AwsAccess.Stub(credentials: AwsCredentialsProvider)` with a storage-owned stub identity type (for example `StubIdentity(keyId, region)` with fixed synthetic values) from which storage builds a `StaticCredentialsProvider` itself, so no SDK type appears in storage's public API and stub mode cannot be handed `DefaultCredentialsProvider`. Update your specs and `StubKit`. If service-engineer's B6 has already started using `LiveClients.stubbed` (check `modules/services/src/test/**` read-only), keep a compatible signature or list the exact change B6 must make.
2. **R4-04: close the window.** Before scanning, note any load ID that the Neptune step holds and no attempt record owns into the open NOT_ACCEPTED attempts of the same folder (idempotent through the existing `ids.contains`). Test with a ledger fault on the note write, and the FAILED → RESUME → failed-listing sequence the reviewer describes; show it fails before the change.
3. **R4-06: DynamoDB numbers.** Canonicalise `N` values on write in `DynamoKeyValueStore` (the form DynamoDB returns), and add a stub case that normalises numbers, showing a retried put whose response was lost is reported as the same item, not ConditionFailed.

Keep the rule version `storage-loader/10` unless a record shape changes; if it changes, bump and say why.

## Verification and report

`sbt -batch storageApi/test`, `sbt -batch storage/test`, then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED per finding, real counts and exit codes.
