package org.scholarchain.rag.runtime

import org.scholarchain.core.*
import org.scholarchain.rag.safety.PortFaults
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema, Tables}

/** The active Spark run (ArtifactRegistry `active` / `spark-run`): the run every DynamoDB and
  * vector read is filtered by, and its dataset snapshot.
  */
final case class ActiveRun(runId: String, sourceVersion: String)

/** One record read from a Spark loader table under the active run.
  *
  * @param line
  *   the exact stored JSON line (`record`)
  * @param contentHash
  *   the stored `contentHash`, equal to `Hashing.textHash(line)`
  */
final case class StoredRecord[T](
    record: T,
    line: String,
    table: String,
    partition: String,
    runKey: String,
    contentHash: String
)

/** Reads of the storageApi `KeyValueStore` under the Phase 7 read contract (condition 3): DynamoDB
  * loader tables are read under the ACTIVE run only (`runKey` = `<run>` or `<run>#<window>`,
  * `begins_with <run>#` for queries), and every read fails closed:
  *   - no active pointer, or a pointer without a valid `runId` or a `sourceVersion`, is an error;
  *   - an item whose `runId` attribute is not the active run, whose `contentHash` is not the sha256
  *     of its `record`, whose record does not pass `Contracts.read`, or whose record names another
  *     run (`provenance.runId`) or another key, is NOT used: it is reported as an integrity fault
  *     (`faults`) and treated as absent;
  *   - transient store errors are retried at most `Attempts` times, then reported.
  *
  * A store error is reported by its kind only, as a fixed text of `PortFaults`
  * (`rag-port-failure/1`, Phase 11 repair 16): the store's own message (with a live adapter the
  * provider's error, which can name the account or a role ARN) never leaves this class, because the
  * error becomes an abstention reason, a gap note and part of the synthesis input.
  */
final class RunScopedStore(store: KeyValueStore, tables: TableNames) {

  val Attempts: Int = 3

  private val faultLog = Vector.newBuilder[String]
  private var failedCalls = 0

  /** Port calls that failed (after their retries) and were reported with a fixed text. */
  def portFailures: Int = failedCalls

  /** The fixed text of a failed store call; the call is counted. */
  private def failed(e: StorageError): String = {
    failedCalls += 1
    PortFaults.text(PortFaults.Port.KEY_VALUE, e)
  }

  /** Items that were read but not used, with the reason (for the audit). */
  def faults: Vector[String] = faultLog.result()

  private def retried[A](call: => Either[StorageError, A]): Either[StorageError, A] =
    Iterator
      .continually(call)
      .zipWithIndex
      .find((r, i) => !r.left.exists(_.retryable) || i + 1 >= Attempts)
      .map(_._1)
      .get

  private def tableName(t: TableSchema): Either[String, String] =
    tables.of(t).left.map(_ => s"no table name is configured for ${t.id}")

  def activeRun(): Either[String, ActiveRun] =
    for {
      name <- tableName(Tables.ArtifactRegistry)
      key = ItemKey(
        "artifactType" -> AttributeValue.S(Tables.ActiveType),
        Some("artifactId" -> AttributeValue.S(Tables.ActiveSparkRun))
      )
      item <- retried(store.get(name, key)).left.map(e => s"active run pointer: ${failed(e)}")
      found <- item.toRight("no active run pointer: no run has completed loading")
      runId <- found
        .string(Tables.RunIdAttr)
        .filter(IdFormat.isRunId)
        .toRight("the active run pointer has no valid runId")
      version <- found
        .string(Tables.SourceVersionAttr)
        .filter(_.trim.nonEmpty)
        .toRight("the active run pointer has no sourceVersion")
    } yield ActiveRun(runId, version)

  private def loader(entry: String): Either[String, TableSchema] =
    Tables.loaderTable(entry).toRight(s"no loader table $entry")

  /** Checks one stored item and decodes its record; `None` (with a fault) when it fails. */
  private def checked[T](
      entry: String,
      item: Item,
      run: ActiveRun,
      partitionName: String
  )(using ScholarPickler.ReadWriter[T], Validator[T]): Option[StoredRecord[T]] = {
    val partition = item.string(partitionName).getOrElse("")
    val runKey = item.string(Tables.RunKey).getOrElse("")
    def fault(why: String): Option[StoredRecord[T]] = {
      faultLog += s"$entry $partition $runKey: $why"
      None
    }
    (item.string(Tables.Record), item.string(Tables.ContentHash)) match {
      case (Some(line), Some(hash)) =>
        if (!item.string(Tables.RunIdAttr).contains(run.runId))
          fault("item runId is not the active run")
        else if (hash != Hashing.textHash(line)) fault("contentHash is not the sha256 of record")
        else if (!(runKey == run.runId || runKey.startsWith(run.runId + "#")))
          fault("runKey is not under the active run")
        else
          Contracts.read[T](line) match {
            case Left(vs) => fault(s"record invalid: ${vs.take(2).map(_.code).mkString(",")}")
            case Right(r) =>
              val recordRun = r match {
                case p: Product =>
                  p.productIterator.collectFirst { case pr: Provenance => pr.runId }
                case _ => None
              }
              if (!recordRun.contains(run.runId)) fault("record provenance names another run")
              else Some(StoredRecord(r, line, entry, partition, runKey, hash))
          }
      case _ => fault("item has no record or contentHash")
    }
  }

  /** GetItem of one loader record under the active run (`suffix` `None` for `<run>`, or the window
    * label or work ID after `<run>#`).
    */
  def get[T](entry: String, partition: String, suffix: Option[String], run: ActiveRun)(using
      ScholarPickler.ReadWriter[T],
      Validator[T]
  ): Either[String, Option[StoredRecord[T]]] =
    for {
      t <- loader(entry)
      name <- tableName(t)
      runKey = suffix.fold(run.runId)(s => s"${run.runId}#$s")
      key = ItemKey(
        t.partitionKey.name -> AttributeValue.S(partition),
        Some(Tables.RunKey -> AttributeValue.S(runKey))
      )
      item <- retried(store.get(name, key)).left.map(e => s"$entry: ${failed(e)}")
    } yield item.flatMap(i => checked[T](entry, i, run, t.partitionKey.name)).filter { r =>
      val ok = r.partition == partition && r.runKey == runKey
      if (!ok) faultLog += s"$entry $partition $runKey: item key differs from the requested key"
      ok
    }

  /** Strongly consistent BatchGetItem of many partitions under one run key suffix (at most
    * `ServiceLimits.DynamoBatchGetKeys` per call; unprocessed keys are retried `Attempts` times,
    * then reported as an error so a ranking is never silently incomplete).
    */
  def batchGet[T](
      entry: String,
      partitions: Vector[String],
      suffix: Option[String],
      run: ActiveRun
  )(using
      ScholarPickler.ReadWriter[T],
      Validator[T]
  ): Either[String, Map[String, StoredRecord[T]]] =
    loader(entry).flatMap { t =>
      tableName(t).flatMap { name =>
        val runKey = suffix.fold(run.runId)(s => s"${run.runId}#$s")
        def key(p: String) =
          ItemKey(
            t.partitionKey.name -> AttributeValue.S(p),
            Some(Tables.RunKey -> AttributeValue.S(runKey))
          )
        partitions.distinct
          .grouped(ServiceLimits.DynamoBatchGetKeys)
          .foldLeft[Either[String, Vector[Item]]](
            Right(Vector.empty)
          ) { (acc, group) =>
            acc.flatMap { got =>
              def round(keys: Vector[ItemKey], n: Int, items: Vector[Item])
                  : Either[String, Vector[Item]] =
                if (keys.isEmpty) Right(items)
                else if (n > Attempts)
                  Left(s"$entry: ${keys.size} keys unprocessed after $Attempts attempts")
                else
                  retried(store.batchGet(name, keys)) match {
                    case Left(e)  => Left(s"$entry: ${failed(e)}")
                    case Right(r) => round(r.unprocessed, n + 1, items ++ r.items)
                  }
              round(group.map(key), 1, Vector.empty).map(got ++ _)
            }
          }
          .map { items =>
            items
              .flatMap(i => checked[T](entry, i, run, t.partitionKey.name))
              .filter(r => r.runKey == runKey)
              .map(r => r.partition -> r)
              .toMap
          }
      }
    }

  /** Query of one partition with `runKey` starting with `<run>#`, at most `limit` items. */
  def query[T](entry: String, partition: String, run: ActiveRun, limit: Int)(using
      ScholarPickler.ReadWriter[T],
      Validator[T]
  ): Either[String, (Vector[StoredRecord[T]], Boolean)] =
    for {
      t <- loader(entry)
      name <- tableName(t)
      page <- retried(
        store.query(
          name,
          t.partitionKey.name -> AttributeValue.S(partition),
          Some(run.runId + "#"),
          math.min(1000, limit + 1),
          None
        )
      ).left.map(e => s"$entry: ${failed(e)}")
    } yield {
      val rs = page.items
        .flatMap(i => checked[T](entry, i, run, t.partitionKey.name))
        .filter(_.partition == partition)
      (rs.take(limit), rs.size > limit || page.next.isDefined)
    }
}
