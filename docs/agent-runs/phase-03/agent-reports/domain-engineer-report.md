# Phase 03 domain-engineer report (project Phase 3: contracts and configuration)

Assembled by the orchestrator from the agent's final report. Text is the agent's, copied without a change of meaning; only layout was adjusted. Orchestrator verification notes are at the end and are marked as such. This report is the agent's claim, not an approval.

```text
STATUS: PARTIAL
  (Everything in the order is done and `sbt check` passes, except the file-reading half of the
  configuration loader. That half is a marked seam and is blocked on a library approval record,
  listed under BLOCKED-ON EVIDENCE.)

OWNER: domain-engineer

WORK ORDER: Phase 3 domain-engineer part. Create the 20 immutable domain records with provenance,
the six required enums, stable ID functions, a typed configuration contract with the pure
precedence logic and a file-parser seam, and validation for the six rules (missing provenance,
confidence range, unsupported schema version, malformed stable ID, undirected pair order, start
year after end year). Add serialization and schema-version tests, freeze one JSON golden per
top-level contract, run `sbt check`, and report.
```

## FILES CREATED

All under `modules/core/src`, package `org.scholarchain.core`.

- `main/scala/org/scholarchain/core/`: Violation, Hashing, Enums, TimeWindow, PairOrder, IdFormat, StableIds, SchemaVersions, ScholarPickler, Provenance, WorkModel, CollaborationModel, GraphModel, AnswerModel, Validator, Contracts (`.scala`)
- `main/scala/org/scholarchain/core/config/`: ConfigModel, ConfigSchema, ConfigValidator, ConfigResolver, ConfigLoader (`.scala`)
- `test/scala/org/scholarchain/core/`: TestSupport, Fixtures, StableIdsSpec, PairOrderSpec, TimeWindowSpec, ValidationSpec, CodecSpec, ContractWireSpec (`.scala`)
- `test/scala/org/scholarchain/core/config/`: ConfigFixtures, ConfigResolverSpec, ConfigSchemaSpec, ConfigLoaderSpec (`.scala`)

## FILES MODIFIED

none. `build.sbt`, `project/*`, `datasets/**`, `docs/**`, `.claude/**` untouched. `git status` showed only the new untracked core trees, plus the earlier untracked `datasets/` and phase-03 files that were not the agent's.

## COMMANDS RUN

- `timeout 580 sbt ...`: exit 127 (`timeout` is not installed); rerun without it.
- `sbt -batch core/test`, several times. The first run was the red run; the last runs were green.
- `sbt -batch core/compile`: success.
- `python3 -I <scratchpad>/golden.py`, an independent Python implementation of the hash formulas: exit 0. Used to compute and cross-check the golden IDs.
- `javap` on the uPickle jars, to find the config hooks (`optionsAsNulls`, `allowUnknownKeys`, `serializeDefaults`).
- Two temporary dump/message test classes, run once to capture wire JSON and uPickle error shapes. Both deleted.
- `sbt -batch core/scalafmt core/Test/scalafmt`, then `core/scalafmtCheck core/Test/scalafmtCheck`: success.
- `python3 -I <scratchpad>/mutate.py`: nine temporary source mutations, each restored afterwards.
- `sbt -batch check`: EXIT=0, run once. Log: `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/32c09674-d6ff-4246-8d57-c5ce6798f628/scratchpad/sbt-check.log`. The gate wrote `.claude/.last-test-run` itself, as designed.
- No sbt lock, no hook block, and no permission denial occurred.

## TEST RESULTS

`sbt -batch check` (final, whole repo), EXIT=0, ANSI stripped:

- `[info] scalafmt: Checking 6 Scala sources (.../modules/core)...`
- `[info] scalafmt: Checking 3 Scala sources (.../ScholarChain1)...` and `Checking 2 Scala sources`
- core: `[info] Passed: Total 305, Failed 0, Errors 0, Passed 305`
- meta-build: `Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 76 total` and `[info] Passed: Total 76, Failed 0, Errors 0, Passed 76`
- `[info] Recorded passing gate: .../.claude/.last-test-run`

Per spec (core, 305 tests): StableIdsSpec 36, TimeWindowSpec 8, PairOrderSpec 7, ValidationSpec 137, CodecSpec 43, ContractWireSpec 21, ConfigResolverSpec 38, ConfigSchemaSpec 7, ConfigLoaderSpec 8.

Red before green, foundation (ids, pair order, time window): the first `sbt core/test` ended `10 errors found ... (core / Test / compileIncremental) Compilation failed`, because the API did not exist. After implementation: `Passed: Total 47, Failed 0`.

Red before green, records and validation: tests ran against a stub validator that accepts everything. Result: `Failed: Total 252, Failed 110, Errors 0, Passed 142` (106 rule tests in ValidationSpec, 4 in CodecSpec). 4 of the 110 were error-translation tests (uPickle wraps errors in a trace exception); `Contracts.translate` was fixed for those. After the real validators: `Passed: Total 252, Failed 0`. ContractWireSpec was already green in the red run, which the agent says shows the goldens were exact.

Configuration (cycle 3): tests were written first, but the agent implemented before running them, so there was no separate red run. Instead nine one-rule mutation checks were run and each was caught:

| Mutation | Failures caught |
|---|---|
| pair order `<` to `<=` | 1 |
| confidence bound 1.0 to 1.5 | 6 |
| schema-version check removed | 20 |
| window order loosened | 8 |
| hash truncated to 15 bytes | 19 |
| unknown keys allowed on read | 1 |
| duplicate check disabled | 5 |
| overlay ignored | 6 |
| later document no longer overrides | 5 |

All nine files were restored; the final `sbt check` ran after the restore.

## VALIDATION RESULTS

**A. Record coverage and the provenance gate**

- All 20 records exist: WorkRecord, AuthorMention, CanonicalResearcher, AuthorshipRecord, PublicationTeam, CoauthorPairCandidate, CoauthorEdge, ResearcherMetrics, Venue, Institution, Topic, Provenance, MatchDecision, GraphNode, GraphEdge, EvidenceItem, EvidenceBundle, QueryPlan, AnswerClaim, AnswerResponse.
- Every record except Provenance carries a mandatory `provenance`. Nested value types (AnswerBody, ResearcherAnswer, QueryConstraints, ...) are covered by their parent.
- Enums: SourceType, MatchOutcome, EvidenceType, CollaborationMetric, QueryOperation, VerificationStatus, plus GraphNodeType and GraphEdgeType.
- Per-contract tests for null provenance, an absent `provenance` key in JSON, and an unsupported schema version cover 19 of the 20 records (ValidationSpec, one test per record per rule). Provenance has no provenance of its own, but its own validator is tested.
- Each of the six named rules has rejecting and accepting tests; boundary confidences 0 and 1 are accepted.

**B. Sample serialized records** (exact output of the frozen goldens, synthetic data)

CoauthorEdge:

```json
{"edgeId":"coedge-v1:0f6040a2acf3a29174aa85c7479aca13","researcherA":"openalex:A123","researcherB":"orcid:0000-0002-1825-0097","window":{"startYear":2015,"endYear":2026},"policyVersion":"coauthor-v1","jointPublicationCount":1,"firstCollaborationYear":2024,"lastCollaborationYear":2024,"representativeWorkIds":["dblp:conf/example/Example2024"],"provenance":{"schemaVersion":"coauthor-edge-v1","sourceDataset":"derived","sourceVersion":"2026-08-01","sourceRecordId":"edges/1","inputPath":"s3://example-curated/inputs/snapshot_date=2026-08-01/","ruleVersion":"derive-v1","runId":"run-085ea38cc16fcc8aa08f3268dfdf6c92","outputPath":"s3://example-graph/output/run_id=run-085ea38cc16fcc8aa08f3268dfdf6c92/","counters":{"recordsIn":2,"recordsOut":1},"textHash":null}}
```

EvidenceItem, mirroring the README `GET /v1/evidence` example:

```json
{"evidenceId":"ev-text-chunk-ba8e78a008453912df8bee3fd1f0acf6","evidenceType":"TEXT_CHUNK","workId":"doi:10.1234/example","sourceDataset":"s2orc","sourceRecordId":"s2:abc","snapshot":"2026-08-01","sourceUri":null,"chunkId":"chunk-v1:daca61cdb3bf45c34110da47929b85a7","graphPath":null,"score":0.842,"text":"A bounded supporting excerpt or generated path summary.","textS3Uri":"s3://example-rag/chunks/0","provenance":{"schemaVersion":"evidence-v1","sourceDataset":"s2orc","sourceVersion":"2026-08-01","sourceRecordId":"s2:abc","inputPath":"s3://example-raw/s2orc/snapshot_date=2026-08-01/","ruleVersion":"chunk-v1","runId":"run-085ea38cc16fcc8aa08f3268dfdf6c92","outputPath":null,"counters":{},"textHash":"sha256:be9e9d9349cbdde2ed5202269f73a3505df06a75cc8d7a9f0def04f85e2686df"}}
```

MatchDecision (provenance object abbreviated by the agent as "as above, schemaVersion match-decision-v1"):

```json
{"sourceId":"am-v1:67b6447164b6248c71bda1c4fcbff566","targetId":"orcid:0000-0002-1825-0097","features":{"orcidExact":1},"rulesFired":["exact-orcid"],"decision":"ACCEPTED","confidence":0.99,"reasonCodes":["EXACT_ORCID_MATCH"],"policyVersion":"er-v1","modelVersion":null,"promptVersion":null,"decidedAt":"2026-08-02T00:00:00Z","runId":"run-085ea38cc16fcc8aa08f3268dfdf6c92","provenance":{...}}
```

AnswerClaim (provenance object abbreviated):

```json
{"claimId":"claim-1","text":"The researcher has 1 distinct coauthor in the selected 2015 to 2026 window.","evidenceIds":["ev-metric-record-57e8100d3b089436ad1ffa0fca04abbc"],"verificationStatus":"VERIFIED","uncertainty":"The value depends on the identity-resolution policy and dataset snapshot.","provenance":{...}}
```

Wire rules: `None` is written as `null`. Defaults are always written. Map keys are ascending and fields are in declaration order. Unknown keys and unknown enum strings are rejected. Whole-valued doubles print as `211`, matching the README.

All 20 goldens, plus a METRIC_RECORD evidence golden, are in ContractWireSpec. Each is checked by byte-exact write and by read-back equality.

README agreement tests in CodecSpec: the README `constraints`, `analysis`, `retrieval` and `output` objects decode field for field into the plan parts; the README researcher object decodes and re-encodes identically; every key of the README evidence example and the README synchronous response is present; every field of the README core data model is present for WorkRecord, MatchDecision, GraphEdge, EvidenceItem, CoauthorEdge, ResearcherMetrics and AnswerClaim.

**C. Stable ID formulas**

Common construction: `hash32(tag, p1..pn)` = lowercase hex of the first 16 bytes of SHA-256(`enc(tag) ++ enc(p1) ++ ... ++ enc(pn)`), where `enc(s) = uint32_be(len(utf8 s)) ++ utf8 s`. Every part is length-prefixed, so part boundaries cannot be forged. `textHash(t) = "sha256:" + hex(SHA-256(utf8 t))`. No clock, no randomness. The golden values in StableIdsSpec were computed by the independent Python script.

| ID | Formula |
|---|---|
| work | `<ns>:<percent-encoded sourceId>`, with DOIs lower-cased and validated as `10.<4-9 digits>/...`. Fallback: `scw-v1:hash32("work-fallback/v1", normalizedTitle, year-or-"-", firstAuthorKey)` |
| researcher | `orcid:NNNN-NNNN-NNNN-NNNX` (ISO 7064 mod 11-2 check digit validated), `openalex:A<digits>`, `s2author:<digits>`, or the ScholarChain identity `scid-v1:hash32("scid/v1", anchorKey)` |
| mention | `am-v1:hash32("mention/v1", workId, ordinal)` |
| coauthor edge | `coedge-v1:hash32("coauthor-edge/v1", a, b, "<start>-<end>", policyVersion)`, with (a, b) in canonical order. The function accepts either argument order. |
| graph edge | `ge-v1:hash32("graph-edge/v1", edgeType, from, to, policyVersion, n, e1..en)`. Endpoints are canonicalized for COAUTHORED_WITH only; the evidence keys are sorted and de-duplicated. |
| evidence | `ev-<type slug>-hash32("evidence/v1", type, datasetId, sourceRecordId, snapshot, textHash)` |
| chunk or profile | `chunk-v1:hash32("chunk/v1", entityId, sourceVersion, documentType, ordinal-or-"-", textHash)` |
| bundle | `eb-hash32("bundle/v1", queryId, n, sorted evidence IDs)` |
| run | `run-hash32("run/v1", jobName, codeVersion, inputDigest, configDigest, attempt)`. No timestamp; a rerun is `attempt+1`. |
| venue, institution, topic (no external ID) | `<kind>-v1:hash32("synthetic-entity/v1", kind, normalizedName)` |
| snapshot node | `snapshot:<datasetId>@<encoded version>` |

Validators also recompute coauthor edge, graph edge, evidence, bundle and mention IDs from the record fields. A well-formed ID that does not match its recomputed value is rejected as MALFORMED_ID. `qry-<8..64 alphanumeric>` is format-validated only (assigned by services). `claim-<n>` is response-scoped. The README placeholders `ev-work-33`, `ev-metric-17`, `run-...` and `qry-01J...` are rejected by design; a test says so.

**D. Pair canonicalization rule**

- A pair (a, b) is canonical iff `a.compareTo(b) < 0`. That is UTF-16 code-unit lexicographic order, equal to byte order because the ID grammar is ASCII.
- The order is case-sensitive and not numeric (`openalex:A10` sorts before `openalex:A9`). Equal IDs are a self pair and are invalid.
- Enforced in three places: the CoauthorPairCandidate and CoauthorEdge constructors throw `ContractViolationException(INVALID_PAIR_ORDER)`; the GraphEdge validator checks COAUTHORED_WITH endpoints; the ID functions canonicalize.
- `CoauthorPairCandidate.canonical` and `CoauthorEdge.build` order the two IDs for producers (`build` also computes the edge ID).
- A reversed pair in JSON is rejected on read with exactly INVALID_PAIR_ORDER.

**E. Configuration**

Precedence, highest first (`ConfigSchema.precedence`):

1. `SCHOLARCHAIN_<FIELD_PATH>` environment variable, per field. An empty value counts as unset. Example: `neptune.queryTimeoutMs` becomes `SCHOLARCHAIN_NEPTUNE_QUERY_TIMEOUT_MS`. `schemaVersion` is not overridable.
2. A later document over an earlier one. Objects deep-merge, a list replaces whole, and `null` unsets.
3. An earlier document.
4. No built-in default. A required field that is still unset is MISSING_FIELD, and the message names the environment variable that can supply it.

`${NAME}` placeholders in document strings come from the environment (the README style). An unset or empty variable gives UNRESOLVED_PLACEHOLDER, reported by name only. An overlay on the same field wins and its placeholder is skipped.

Schema checks: schema version per layer; unknown keys rejected with the layer name and path; values type-checked, with numeric strings accepted; semantic checks for region, 12-digit account ID, S3 bucket naming, endpoint as a host name with no scheme, port range, index names distinct, thresholds as confidences with reject <= llmBandMin <= llmBandMax <= accept, at least one graph window with start <= end and no duplicates, positive bridge and retrieval parameters, secret fields as a Secrets Manager name or ARN.

Violations never echo a configuration or environment value; a test asserts this. Required fields have no defaults; a test resolves with no documents and no environment and requires every required field to be reported missing. The only defaults are the two optional secret references (None). The 38 required fields include bucket names, endpoint, AWS account ID, thresholds, model IDs, graph windows and bridge parameters. There are no secret values or placeholder credentials anywhere. A schema test proves the field list matches the typed `ScholarChainConfig` exactly.

**F. Schema versions** (carried in `provenance.schemaVersion`)

`work-v1`, `author-mention-v1`, `researcher-v1`, `authorship-v1`, `publication-team-v1`, `coauthor-pair-candidate-v1`, `coauthor-edge-v1`, `researcher-metrics-v1`, `venue-v1`, `institution-v1`, `topic-v1`, `match-decision-v1`, `graph-node-v1`, `graph-edge-v1`, `evidence-v1` (README), `evidence-bundle-v1`, `query-plan-v1`, `answer-claim-v1`, `answer-response-v1`, and `config-v1` (root `schemaVersion` of configuration documents). Each kind accepts only its own version; another kind's version or an unknown version is rejected.

**G. Known unresolved dataset questions** (core-side; the agent did not read dataset-engineer's output)

1. SourceType wire ids (`dblp`, `openalex`, `opencitations`, `crossref`, `arxiv`, `orcid`, `semantic-scholar`, `s2orc`, `papers-with-code`, `derived`) must equal the dataset keys in `datasets/dataset-manifest.yaml`. Unconfirmed.
2. Whether DBLP person identifiers count as a canonical external researcher ID. They are not in the researcher namespaces today.
3. Whether the selected DBLP snapshot carries ORCID on author elements (`AuthorMention.orcid` assumes it may).
4. Which institution ID scheme (ROR or OpenAlex) the manifest selects. Core accepts any `ns:value` ID.
5. Snapshot or version string format per dataset (dates versus release names). Core treats it as an opaque non-blank string.
6. Whether licenses permit retaining `text` in EvidenceItem for S2ORC and other full-text sources. Only a pointer, `textS3Uri`, may be allowed.
7. Semantic Scholar author IDs (`s2author:`) are untested against real data.

## ASSUMPTIONS

1. The README says exact fields may differ. "Agree with the wire shapes" was taken to mean every README key exists with the same name and meaning. Additions are additive: `provenance` on every record, `sourceUri`, `chunkId`, `graphPath`, and `window` on AnswerResponse. Consequently the README's illustrative claim and evidence JSON do not validate as written (missing provenance, placeholder IDs); tests state exactly that.
2. Provenance carries `schemaVersion` (README evidence example). Mandatory fields: schemaVersion, sourceDataset, sourceVersion, sourceRecordId, inputPath, ruleVersion, runId. outputPath, counters and textHash are optional.
3. Evidence `score` is a normalized relevance within [0, 1]. The README example is 0.842; a rag fusion step that emits raw cosine values would be rejected.
4. CoauthorPairCandidate endpoints are researcher IDs (per the order). Whether Hadoop J08 pairs are researcher-level or mention-level is open; mention-level pairs would need a contract addition.
5. `MatchDecision.decidedAt` is the only timestamp. Producers wanting byte-identical reruns must pass a fixed time.
6. `identityId(anchorKey)` leaves the anchor choice to the entity-resolution policy (for example, the smallest mention ID in the cluster). The ID is stable only as far as that choice is.
7. Venue, institution and topic IDs use the generic `ns:value` grammar. A distinct namespace per kind is advised (for example `dblp-venue:`), since node IDs are global in Neptune.
8. uPickle accepts numeric strings for numeric fields (for example `"2024"` for an Int). Left lenient.
9. Fixtures are synthetic (`Example ...`, `example-*` buckets, `.invalid` host, AWS documentation account ID `123456789012`, ORCID's documented example iD `0000-0002-1825-0097`). Nothing is a real dataset record.
10. The configuration field set goes beyond the README example: `graph.*`, `bridge.*`, `secrets.*` and `application.awsAccountId` were added per the order. Adding fields later is a `config-v2` change.

## RISKS

Contract change (law 12). This is the initial contract, but every consuming module is affected and should confirm shape and codec needs before building on it:

- hadoop: WorkRecord, AuthorMention, PublicationTeam, CoauthorPairCandidate, IDs, `Contracts.read` / `parse`. Reject counters can use ViolationCode.
- entity-resolution: MatchDecision, CanonicalResearcher, AuthorshipRecord, `identityId`, `config.entityResolution`.
- spark: CoauthorEdge, ResearcherMetrics, GraphNode, GraphEdge, `config.graph` and `config.bridge`. Scala 3 enums and uPickle codecs are not Spark 2.13 encoders, so map them to string columns.
- storage-api: all persisted records and the config types.
- storage: Neptune, DynamoDB, S3 Vectors and S3 loaders over GraphNode, GraphEdge, EvidenceItem, EvidenceBundle and `config.storage/neptune/s3Vectors`.
- rag: QueryPlan, EvidenceItem, EvidenceBundle, AnswerClaim, `config.retrieval/models`.
- services: AnswerResponse, the request-to-QueryPlan mapping, `config.operations`, and wiring the loader plus a file reader.

Other risks:

- Constructors for TimeWindow, CoauthorPairCandidate and CoauthorEdge throw `ContractViolationException`. Use `Contracts.read`/`parse` or the `canonical` / `build` factories to get violations instead of exceptions.
- Config fields not in the README shape and not modelled: DynamoDB table names, OpenSearch endpoint, KMS key ARNs, EMR parameters, community-algorithm parameters. Adding them is a `config-v2` change.
- Only the documented `${...}` placeholder syntax exists. A different convention in the future parser needs agreeing.
- No hook block and no permission denial occurred. The `timeout` command is missing on this host (exit 127).

## MANUAL ACTION REQUIRED

A human must write the library approval record if config files are to be read in core (see BLOCKED-ON EVIDENCE). Also confirm that the dataset-manifest keys equal the SourceType ids in item G.1.

## BLOCKED-ON OWNER

none. (The parser library chain, `dependency-updater` then `build-engineer`, only starts once the approval record exists.)

## BLOCKED-ON EVIDENCE

- Missing: a human-written approval record at `docs/agent-runs/phase-03/human-gate-library-<constant>[-<artifact>].md`, naming `group:artifact:version` and scope for a HOCON or YAML parsing library. Config-file loading needs it.
- Sequence once it exists: (1) `dependency-updater` adds the version constant; (2) `build-engineer` declares the coordinate; (3) `domain-engineer` implements `ConfigDocumentParser` (the seam in `config/ConfigLoader.scala`) and swaps it for `ConfigDocumentParser.Unavailable` at the call site.
- Seam as shipped: `ConfigDocumentParser.parse(documentName, text): Either[Vector[Violation], ujson.Value]`, a pure trait with no I/O. `ConfigLoader.load(documents, parser, env)`; callers read the file text and pass `sys.env`. `ConfigDocumentParser.Unavailable` reports one CONFIG_PARSER_UNAVAILABLE violation naming the approval requirement.
- Tests for the seam (ConfigLoaderSpec, 8): Unavailable reports once; documents plus parser plus precedence work end to end through a test-only JSON parser; the env overlay applies on top of loaded documents; parse failures name the document and stop before resolving; all parse failures are reported; schema violations are reported by the resolver; empty input is every required field missing; a lambda parser works.
- A future HOCON or YAML parser still needs its own fixture test that parses a file equal to `ConfigFixtures.sampleJson`.
- No hand-written HOCON or YAML parser was added, and no dependency was added.

## NEXT GATE

`code-reviewer` verdict on `modules/core`, against the gate: every record has provenance; wire-format contract tests pass; pair ordering and time-window tests pass. Then the orchestrator and the human pass the gate. The consuming modules listed under RISKS must acknowledge the contract before building on it. The reviewer should also compare SourceType ids to the dataset-engineer manifest.

## Orchestrator verification notes (not part of the agent's report)

- Checked after the report arrived: `git status --short` shows new untracked files only under `modules/core/src/main/scala/org/` and `modules/core/src/test/scala/org/` (21 main and 12 test `.scala` files, 6642 lines in total), and `git diff --name-only -- build.sbt project .scalafmt.conf` is empty. This matches FILES CREATED and FILES MODIFIED: none.
- Not yet independently verified by the orchestrator: the `sbt check` result and the test counts above. The orchestrator reruns `sbt check` after the dataset-engineer part finishes, and pastes that output into `verification.md`.
- Not yet verified: the mutation-check results and the red-before-green runs. They are the agent's account. The `code-reviewer` is asked to review the tests for adequacy.
