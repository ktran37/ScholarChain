package org.scholarchain.storage.load

import org.scholarchain.storage.api.*

/** Retried reads and conditional puts of single state-machine items (RunLedger steps, the
  * graph-writer item, the active-run pointer), review round 11 N5.
  *
  * A conditional put is retried on transient errors with the load's retry policy. A transient error
  * can hide a put that the service applied (the response was lost): the retry is then refused by
  * its own condition. So when a RETRIED attempt is refused, the stored item is read back; if it is
  * exactly the item this call wrote, the put counts as done. A refusal on the first attempt is
  * never re-read: it is a real conflict.
  *
  * "Exactly the item" is compared in stored form (`Item.canonical`, P13B-R4-06): DynamoDB returns
  * numbers normalised (`"1.50"` comes back as `"1.5"`), so an item written with a non-canonical
  * number is still recognised as this call's own write.
  */
object ConditionalPut {

  def get(
      store: KeyValueStore,
      table: String,
      key: ItemKey,
      retry: RetryPolicy,
      sleeper: Sleeper
  ): Either[StorageError, Option[Item]] =
    Retry.run(retry, sleeper)(store.get(table, key)).result

  def put(
      store: KeyValueStore,
      table: String,
      key: ItemKey,
      item: Item,
      condition: PutCondition,
      retry: RetryPolicy,
      sleeper: Sleeper
  ): Either[StorageError, Unit] = {
    val a = Retry.run(retry, sleeper)(store.put(table, item, condition))
    a.result match {
      case Right(_)                                                => Right(())
      case Left(e: StorageError.ConditionFailed) if a.attempts > 1 =>
        get(store, table, key, retry, sleeper) match {
          case Right(Some(stored)) if stored.canonical == item.canonical => Right(())
          case _                                                         => Left(e)
        }
      case Left(e) => Left(e)
    }
  }
}
