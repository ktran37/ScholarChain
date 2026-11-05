package org.scholarchain.core

/** Where a record came from and which run produced it. Every top-level record carries one, and a
  * record without a valid one is rejected (`MISSING_PROVENANCE`).
  *
  * @param schemaVersion
  *   schema version of the record this provenance is attached to (for example `work-v1`); see
  *   `SchemaVersions`. README wire example: `"schemaVersion": "evidence-v1"`.
  * @param sourceDataset
  *   dataset of origin, or `DERIVED` for pipeline-computed values
  * @param sourceVersion
  *   snapshot or version of the dataset (for example `2026-08-01`)
  * @param sourceRecordId
  *   ID of the source record, or of the input table partition for derived values
  * @param inputPath
  *   path or URI of the input the record was read or derived from
  * @param ruleVersion
  *   code, rule, or policy version that produced the record (for example `er-v1`)
  * @param runId
  *   run that produced the record; see `StableIds.runId`
  * @param outputPath
  *   path or URI the record was written to, when known at write time
  * @param counters
  *   counters of the producing step that apply to this record (for example rows in, rows out)
  * @param textHash
  *   `sha256:` hash of the text the record carries, when it carries text
  */
final case class Provenance(
    schemaVersion: String,
    sourceDataset: SourceType,
    sourceVersion: String,
    sourceRecordId: String,
    inputPath: String,
    ruleVersion: String,
    runId: String,
    outputPath: Option[String] = None,
    counters: Map[String, Long] = Map.empty,
    textHash: Option[String] = None
)

object Provenance {
  given rw: ScholarPickler.ReadWriter[Provenance] = ScholarPickler.macroRW
}
