package org.scholarchain.storage.api

/** The documented AWS service limits the ports, fakes and loaders respect. Each value names its
  * source. Values were captured in Phase 7 (`docs/agent-runs/phase-07/verification/
  * p7-wo-00-service-limits.md`) through the aws-docs MCP server on 2026-11-12. The DynamoDB item,
  * key, batch-size and TTL values come from the DynamoDB "Constraints" and "TTL" pages, confirmed
  * by the orchestrator in addendum 3 of that file.
  *
  * Sources:
  *   - S3 Vectors limits:
  *     https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-limitations.html
  *   - S3 Vectors metadata filtering:
  *     https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-metadata-filtering.html
  *   - DynamoDB BatchWriteItem:
  *     https://docs.aws.amazon.com/amazondynamodb/latest/APIReference/API_BatchWriteItem.html
  *   - DynamoDB constraints (item size, key lengths, TTL):
  *     https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html
  *   - DynamoDB service quotas:
  *     https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ServiceQuotas.html
  *   - Neptune load API:
  *     https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-load.html
  *   - Neptune openCypher format:
  *     https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html
  */
object ServiceLimits {

  // ---- S3 Vectors (s3-vectors-limitations.html, s3-vectors-metadata-filtering.html) ----------

  /** Dimension of a vector index: 1 to 4,096. */
  val VectorMinDimension: Int = 1
  val VectorMaxDimension: Int = 4096

  /** Vectors per PutVectors (and DeleteVectors) call. */
  val VectorsPerPut: Int = 500

  /** Vectors per GetVectors call. */
  val VectorsPerGet: Int = 100

  /** Top-K per QueryVectors call. */
  val VectorQueryMaxTopK: Int = 10000

  /** PutVectors request payload: 20 MiB. */
  val VectorPutPayloadBytes: Long = 20L * 1024 * 1024

  /** Filterable metadata per vector: 2 KB. */
  val FilterableMetadataBytes: Int = 2 * 1024

  /** Total metadata per vector (filterable and non-filterable): 40 KB. */
  val TotalMetadataBytes: Int = 40 * 1024

  /** Metadata keys per vector. */
  val MetadataKeysPerVector: Int = 50

  /** Non-filterable metadata keys per index (declared at index creation; cannot change later). */
  val NonFilterableKeysPerIndex: Int = 10

  /** Longest non-filterable metadata key name. */
  val NonFilterableKeyNameLength: Int = 63

  // ---- DynamoDB (API_BatchWriteItem.html; Constraints.html, addendum 3) ------------------------

  /** Write requests per BatchWriteItem call: 1 to 25. BatchWriteItem has no condition expression.
    */
  val DynamoBatchWriteItems: Int = 25

  /** Keys per BatchGetItem call (Constraints.html). */
  val DynamoBatchGetKeys: Int = 100

  /** Largest BatchGetItem response: 16 MB. Above it the service returns the rest as
    * `UnprocessedKeys` (Constraints.html).
    */
  val DynamoBatchGetBytes: Long = 16L * 1024 * 1024

  /** Largest BatchWriteItem request: 16 MB in total (Constraints.html). */
  val DynamoBatchWriteBytes: Long = 16L * 1024 * 1024

  /** Largest item: 400 KB, attribute names and values together (Constraints.html). */
  val DynamoItemBytes: Int = 400 * 1024

  /** Longest partition key value: 2,048 bytes (Constraints.html). */
  val DynamoPartitionKeyBytes: Int = 2048

  /** Longest sort key value: 1,024 bytes (Constraints.html). */
  val DynamoSortKeyBytes: Int = 1024

  /** Table name length 1 to 1,024 characters for BatchWriteItem (3 to 255 for CreateTable). */
  val DynamoTableNameMax: Int = 1024

  // ---- Neptune bulk loader (load-api-reference-load.html) -------------------------------------

  /** Load jobs that may wait in the queue with `queueRequest` TRUE. */
  val NeptuneQueuedLoads: Int = 64

  /** Largest `limit` of one `GET /loader` load-ID listing: 1 to 100, default 100 (Neptune loader
    * Get-Status API, load-api-reference-status-requests.html). P11-REPAIR-06: NOT captured through
    * the aws-docs MCP server like the values above (the storage agent has no MCP grant); verify it
    * before the live adapter is written.
    */
  val NeptuneLoadListMax: Int = 100

  // ---- S3 ---------------------------------------------------------------------------------------

  /** Longest S3 object key in UTF-8 bytes (S3 object key naming guidelines). */
  val S3KeyBytes: Int = 1024
}
