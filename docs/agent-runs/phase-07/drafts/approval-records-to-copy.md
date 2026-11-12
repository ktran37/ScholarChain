# Draft text for the four AWS SDK approval records (NOT a record)

This file is an orchestrator draft. It is not an approval record and no agent will treat it as one. A record counts only when the human writes it at the exact path below (the guard blocks agent writes to `human-gate*.md`). Format follows `docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md`.

## docs/agent-runs/phase-07/human-gate-library-awsSdk-s3.md

```markdown
# Library approval: awsSdk (s3)

Approved by: <your name>, <date>

- Library: software.amazon.awssdk:s3:2.57.4
- Version constant: Versions.awsSdk
- Scope: modules/storage, Compile
- Purpose: read and write ordinary S3 objects (raw, curated, graph, semantic-context, reports, logs prefixes) for the storage adapters.
```

## docs/agent-runs/phase-07/human-gate-library-awsSdk-dynamodb.md

```markdown
# Library approval: awsSdk (dynamodb)

Approved by: <your name>, <date>

- Library: software.amazon.awssdk:dynamodb:2.57.4
- Version constant: Versions.awsSdk
- Scope: modules/storage, Compile
- Purpose: conditional and batch writes and key reads for the DynamoDB tables (RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry).
```

## docs/agent-runs/phase-07/human-gate-library-awsSdk-s3vectors.md

```markdown
# Library approval: awsSdk (s3vectors)

Approved by: <your name>, <date>

- Library: software.amazon.awssdk:s3vectors:2.57.4
- Version constant: Versions.awsSdk
- Scope: modules/storage, Compile
- Purpose: put, get, and query vectors with metadata filters in the S3 Vectors indexes.
```

## docs/agent-runs/phase-07/human-gate-library-awsSdk-neptunedata.md

```markdown
# Library approval: awsSdk (neptunedata)

Approved by: <your name>, <date>

- Library: software.amazon.awssdk:neptunedata:2.57.4
- Version constant: Versions.awsSdk
- Scope: modules/storage, Compile
- Purpose: start and poll Neptune bulk loader jobs and run parameterized read-only openCypher queries.
```

Note: these artifacts pull AWS SDK transitive jars (for example the default Apache and Netty HTTP clients). Those come in through the four approved artifacts; no other coordinate is declared.
