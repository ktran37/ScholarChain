package org.scholarchain.storage.load

import org.scholarchain.storage.api.{
  BatchGetResult,
  BatchPutResult,
  Item,
  ItemKey,
  KeyValueStore,
  ServiceLimits,
  StorageError
}
import org.scholarchain.storage.api.schema.{TableSchema, Tables}

/** Result of writing the items of one entry. */
final case class TableWriteResult(
    written: Long,
    unchanged: Long,
    rejected: Vector[(LoaderItem, RejectReason, String)],
    batches: Int,
    retries: Int
)

/** Writes loader items without ever overwriting: BatchGetItem (at most 100 keys) finds what exists;
  * an existing item with the same `contentHash` is `unchanged`, one with another hash is rejected
  * (`EXISTING_ITEM_CONFLICT`); only absent items go to BatchWriteItem (at most 25 per call).
  * Transient errors and unprocessed keys or items are retried with the bounded backoff of
  * `RetryPolicy`; what is still unprocessed after the last attempt is rejected
  * (`UNPROCESSED_AFTER_RETRIES`), never silently dropped; a permanent BatchGetItem error rejects
  * its keys as `READ_FAILED` with the error's message, and a permanent BatchWriteItem error its
  * items as `WRITE_FAILED`. BatchGetItem answers partially (`UnprocessedKeys`) when a response
  * would exceed 16 MB; those keys are retried like throttled ones. None of these rejections is
  * invalid input, so each keeps its entry FAILED. A second load of the same run issues reads only.
  */
object TableWriter {

  def write(
      store: KeyValueStore,
      physical: String,
      table: TableSchema,
      items: Vector[LoaderItem],
      policy: RetryPolicy,
      sleeper: Sleeper
  ): TableWriteResult = {
    var batches = 0
    var retries = 0
    var written = 0L
    var unchanged = 0L
    val rejected = Vector.newBuilder[(LoaderItem, RejectReason, String)]
    val byKey = items.map(i => keyOf(table, i) -> i).toMap

    def withUnprocessed[K, R](
        initial: Vector[K],
        call: Vector[K] => Either[StorageError, R],
        left: R => Vector[K]
    ): (Vector[R], Vector[K], Option[StorageError]) = {
      var pending = initial
      var results = Vector.empty[R]
      var attempt = 1
      var error: Option[StorageError] = None
      while (pending.nonEmpty && error.isEmpty && attempt <= policy.maxAttempts) {
        if (attempt > 1) { retries += 1; sleeper.sleep(policy.delayBefore(attempt)) }
        batches += 1
        call(pending) match {
          case Right(r)               => results :+= r; pending = left(r)
          case Left(e) if e.retryable => ()
          case Left(e)                => error = Some(e)
        }
        attempt += 1
      }
      (results, pending, error)
    }

    // 1. Which keys exist already.
    val existing = scala.collection.mutable.HashMap.empty[ItemKey, Item]
    val unknown = scala.collection.mutable.LinkedHashMap.empty[ItemKey, (RejectReason, String)]
    byKey.keys.toVector.sortBy(_.toString).grouped(ServiceLimits.DynamoBatchGetKeys).foreach {
      chunk =>
        val (results, pending, error) =
          withUnprocessed[ItemKey, BatchGetResult](
            chunk,
            ks => store.batchGet(physical, ks),
            _.unprocessed
          )
        results.flatMap(_.items).foreach(it => existing.update(keyOf(table, it), it))
        // Keys never answered are unknown and not written: a permanent read error is READ_FAILED
        // with its message; keys still unprocessed (or transiently failing) after the last attempt
        // are UNPROCESSED_AFTER_RETRIES.
        val why = error match {
          case Some(e) => (RejectReason.READ_FAILED, s"BatchGetItem failed: ${e.message}")
          case None    =>
            (RejectReason.UNPROCESSED_AFTER_RETRIES, "existence still unread after retries")
        }
        pending.foreach(k => unknown.update(k, why))
    }
    val unknownKeys = unknown.keySet.toSet
    unknown.toVector.sortBy(_._1.toString).foreach { case (k, (reason, detail)) =>
      rejected += ((byKey(k), reason, detail))
    }

    // 2. Classify.
    val absent = Vector.newBuilder[LoaderItem]
    items.foreach { li =>
      val k = keyOf(table, li)
      if (!unknownKeys.contains(k))
        existing.get(k) match {
          case Some(old) if old.string(Tables.ContentHash).contains(li.contentHash) =>
            unchanged += 1
          case Some(old) =>
            rejected += (
              (
                li,
                RejectReason.EXISTING_ITEM_CONFLICT,
                s"stored item has contentHash ${old.string(Tables.ContentHash).getOrElse("<none>")}"
              )
            )
          case None => absent += li
        }
    }

    // 3. Write the absent ones.
    absent.result().grouped(ServiceLimits.DynamoBatchWriteItems).foreach { chunk =>
      val (_, pending, error) =
        withUnprocessed[Item, BatchPutResult](
          chunk.map(_.item),
          xs => store.batchPut(physical, xs),
          _.unprocessed
        )
      val failed = pending.toSet
      chunk.foreach { li =>
        if (!failed.contains(li.item)) written += 1
        else
          error match {
            case Some(e) => rejected += ((li, RejectReason.WRITE_FAILED, e.message))
            case None    =>
              rejected += ((
                li,
                RejectReason.UNPROCESSED_AFTER_RETRIES,
                "unprocessed after retries"
              ))
          }
      }
    }
    TableWriteResult(written, unchanged, rejected.result(), batches, retries)
  }

  private def keyOf(table: TableSchema, li: LoaderItem): ItemKey = keyOf(table, li.item)

  private def keyOf(table: TableSchema, item: Item): ItemKey =
    ItemKey.of(table, item).fold(e => throw new IllegalStateException(e.message), identity)
}
