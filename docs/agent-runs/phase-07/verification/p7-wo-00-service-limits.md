# Phase 7 service limits captured from current AWS documentation

Captured by the orchestrator on 2026-11-12 (UTC) through the `aws-docs` MCP server (`awslabs.aws-documentation-mcp-server@1.2.4`, public docs only). Values are quoted or closely paraphrased from the pages named; storage-engineer must re-check any value it relies on and cite the URL.

## Amazon S3 Vectors

Source: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-limitations.html

| Limit | Value |
|---|---|
| Vector buckets per Region per account | 10,000 |
| Vector indexes per vector bucket | 10,000 |
| Vectors per index | up to 2 billion |
| Dimension | 1 to 4,096 |
| Total metadata per vector (filterable + non-filterable) | up to 40 KB |
| Metadata keys per vector | up to 50 |
| Filterable metadata per vector | up to 2 KB |
| Non-filterable metadata keys per index | up to 10 |
| PutVectors + DeleteVectors requests per second per index | up to 1,000 |
| Vectors inserted + deleted per second per index | up to 2,500 |
| Request payload | up to 20 MiB |
| Vectors per PutVectors / DeleteVectors call | up to 500 |
| Vectors per GetVectors call | up to 100 |
| Top-K per QueryVectors | up to 10,000 |
| Filter constraints per QueryVectors on an ENHANCED index | up to 100 |
| Results per QueryVectors page | up to 100 |
| ListVectors page | up to 1,000; parallel segments up to 16 |

Source: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-metadata-filtering.html

- Every metadata key is filterable unless declared non-filterable at index creation; that choice cannot be changed later. Non-filterable key names are at most 63 characters.
- Filterable types: string, number, boolean, list. Operators: `$eq`, `$ne`, `$gt`, `$gte`, `$lt`, `$lte`, `$startsWith` (ENHANCED only), `$in`, `$nin`, `$exists`, `$and`, `$or`.
- Metadata above the limit makes PutVectors return `400 Bad Request`.

## Amazon Neptune bulk loader (openCypher)

Source: https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html

- Format `opencypher`: RFC 4180 CSV, UTF-8, nodes and relationships in separate files under one S3 prefix.
- Node files: `:ID` required (optional ID space), `:LABEL` (multiple labels separated by `;`). Relationship files: `:ID` (required when `userProvidedEdgeIds` is true, the default), `:START_ID`, `:END_ID`, `:TYPE` (single type).
- Property header `name:Type`; types Bool, Byte, Short, Int, Long, Float, Double, String, DateTime (ISO-8601), plus auto-cast string types. Header names may not contain space, comma, CR, or LF.
- Node IDs should be unique across all node files in current and previous loads.

Source: https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-load.html

- `mode`: RESUME, NEW, AUTO (default AUTO). `failOnError` default TRUE. `parallelism` LOW/MEDIUM/HIGH/OVERSUBSCRIBE (default HIGH); openCypher loads can hit `LOAD_DATA_DEADLOCK`, fixed by lowering parallelism.
- Up to 64 queued load jobs with `queueRequest` TRUE; `dependencies` chains jobs.
- Duplicates in openCypher data: rows with the same node ID are merged (labels added; one property value chosen non-deterministically); rows with the same relationship ID load only one, chosen non-deterministically. By default existing property values are not updated on reload; `updateSingleCardinalityProperties` TRUE replaces them.
- Explicit relationship IDs are recommended: they let a failed load resume and let the loader detect duplicate relationships.
- `iamRoleArn` is the recommended credential; `accessKey` and `secretKey` are deprecated.

## Amazon DynamoDB

Source: https://docs.aws.amazon.com/amazondynamodb/latest/APIReference/API_BatchWriteItem.html

- BatchWriteItem: 1 to 25 write requests per call; table name 1 to 1024 characters; attribute values must not be null and string or binary values must be non-empty (otherwise `ValidationException`). BatchWriteItem has no condition expression, so conditional idempotent writes need PutItem or TransactWriteItems.

Source: https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ServiceQuotas.html

- Default throughput: 40,000 read and 40,000 write request units per on-demand table (adjustable).

Not captured here (storage-engineer to cite from https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html): the 400 KB item size limit, key length limits, and TTL behavior.

## Addendum, 2026-11-12: four CSV format facts (code-review P7-WO-01 finding 2)

Captured by the orchestrator through the `aws-docs` MCP server.

| Fact | Evidence | Source |
|---|---|---|
| Empty field for Int and Double means no value | "The column with `age:Int` as a column header would then have to contain either an integer or an empty value in every row." The node example `v1,"marko",29,,person` leaves `lang` empty | openCypher format page, "Property column headers" and "Example" |
| CR or LF inside a quoted value | String type: "Comma, newline, and carriage return characters are automatically escaped if they are included in a string that is surrounded by double quotation marks" | openCypher format page, "Data types" |
| Double exponent form (`1.0E-4`) | Float and Double: "Decimal notation and scientific notation are both supported. `Infinity`, `-Infinity`, and `NaN` are all recognized, but `INF` is not." | openCypher format page, "Data types" |
| LF record terminators | "Both Unix and Windows style line endings are supported (\n or \r\n)." Stated on the Neptune CSV format specification (Gremlin page); the openCypher page says only that it conforms to RFC 4180. Same bulk loader; **partly evidenced for openCypher** | https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-gremlin.html, "CSV Format Specification" |
| Extra, same section: surrounding spaces | "Surrounding spaces between delimiters are ignored. If a row is present as `value1, value2`, they are stored as `"value1"` and `"value2"`." Fields must be quoted when they contain a line break, quote, or comma, "If they are not, load aborts immediately." Implication: a value with leading or trailing spaces may be trimmed unless quoted | Gremlin page, "CSV Format Specification" |

Openly stated sources: https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html and the Gremlin page above.

## Addendum 2, 2026-11-12: Bool values and comma-joined strings (code-review P7-WO-01b NIT 7)

From https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html, "Data types" (read by the orchestrator through the aws-docs MCP server earlier in this phase):

- `Bool` or `Boolean`: "Allowed values are `true` and `false`. Any value other than `true` is treated as `false`." So a misspelled or empty Bool silently loads as false; the core file check must accept only `true`, `false`, or empty.
- `String`: "Comma, newline, and carriage return characters are automatically escaped if they are included in a string that is surrounded by double quotation marks". A comma-joined list such as the AFFILIATED_WITH `years` column is one String value only when quoted; core quotes any field containing a comma. Neptune does not parse it as a list, so queries must split it themselves.

## Addendum 3, 2026-11-12: DynamoDB constraints and TTL (for P7-WO-05 Part A, which could not fetch them)

Read by the orchestrator through the aws-docs MCP server. These confirm every value storage-engineer marked UNVERIFIED-HERE.

Source: https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html
- Item size: maximum 400 KB, counting attribute name UTF-8 length plus value lengths.
- Partition key value: 1 to 2048 bytes. Sort key value: 1 to 1024 bytes.
- BatchGetItem: at most 100 items, total at most 16 MB. BatchWriteItem: at most 25 PutItem or DeleteItem requests, total at most 16 MB.
- Query and Scan: at most 1 MB per call; continue with LastEvaluatedKey.
- UpdateTableTimeToLive: one enable or disable per table per hour; can take up to one hour.

Source: https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/TTL.html
- The TTL attribute must be a Number in Unix epoch seconds; a non-Number TTL attribute is ignored.
- Expired items are deleted automatically "typically within a few days after their expiration", without consuming write throughput, so reads must filter expired items (filter expressions on Scan and Query). An expired item can still be updated before deletion; use a condition expression when doing so.

## Addendum 4, 2026-11-12: S3 Vectors distance metric (for P7-WO-01e assumption 1)

Source: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-create-index.html (search summary via the aws-docs MCP server): the distance metric of a vector index is "either cosine or euclidean, set at creation and immutable". Core config-v1 accepts `cosine` only, which is stricter than the service; `euclidean` can be added later as an additive change.
