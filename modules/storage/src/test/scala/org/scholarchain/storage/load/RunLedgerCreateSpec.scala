package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.fake.InMemoryKeyValueStore

import TestKit.*

/** P15-WO-54 (review P15-WO-48 finding 1): direct tests of `RunLedger.create`, the only writer of
  * the create-only `neptune-failure#<kind>#<loadId>` steps (`storage-loader/13`). A step that is
  * stored already is never written again, whatever it holds; a lost creation race is a refusal, not
  * an error; this caller's own retried write, applied but not acknowledged, counts as created.
  * These tests pin existing behaviour (no behaviour change): they pass before and after P15-WO-54.
  *
  * Fakes only (the in-memory key-value store); no AWS call.
  */
class RunLedgerCreateSpec extends FunSuite {

  private val table = physical(Tables.RunLedger)
  private val step = RunLedger.neptuneFailureStep("nodes", "load-0001")

  private def ledgerOver(store: KeyValueStore, retry: RetryPolicy = RetryPolicy.Default) =
    new RunLedger(store, table, () => Now, retry, new RecordingSleeper)

  private def stored(t: InMemoryKeyValueStore): Vector[Item] =
    t.items(table).filter(_.string("step").contains(step))

  private def create(l: RunLedger, detail: String, hash: String = "sha256:set-1") =
    l.create(RunId, step, RunLedger.Failed, hash, detail, Some("load-0001"))

  private def provenance(test: String, t: InMemoryKeyValueStore): Unit =
    println(
      s"P15-WO-54 PROVENANCE test=$test source=synthetic RunLedger items (run $RunId) " +
        s"rule=$LoaderRuleVersion output=in-memory key-value store only counters=" +
        s"items=${stored(t).size} version=${stored(t).flatMap(_.long(Tables.Version)).mkString} " +
        s"mutations=${t.mutations} puts=${t.calls.getOrElse("put", 0)}"
    )

  test("create: the first call writes version 1 and returns it") {
    val t = fakes().tables
    val l = ledgerOver(t)
    val r = create(l, "first")
    val e = r.toOption.flatten.getOrElse(fail(r.toString))
    assertEquals((e.step, e.status, e.version, e.detail), (step, "FAILED", 1L, "first"))
    assertEquals(e.loadId, Some("load-0001"))
    assertEquals(l.get(RunId, step), Right(Some(e)))
    assertEquals(stored(t).flatMap(_.long(Tables.Version)), Vector(1L))
  }

  test(
    "create: a second call with different content returns None, writes nothing and leaves " +
      "version 1 as the first call wrote it"
  ) {
    val t = fakes().tables
    val l = ledgerOver(t)
    val first = create(l, "first").toOption.flatten.get
    val before = stored(t)
    val mutations = t.mutations
    val puts = t.calls.getOrElse("put", 0)
    // Other detail, other hash and another status: still not written.
    assertEquals(create(l, "second, different", "sha256:set-2"), Right(None))
    assertEquals(
      l.create(RunId, step, RunLedger.Loaded, "sha256:set-3", "third", Some("load-9")),
      Right(None)
    )
    provenance("create-second-different", t)
    assertEquals(stored(t), before)
    assertEquals(t.mutations, mutations)
    assertEquals(t.calls.getOrElse("put", 0), puts, "no put is even attempted")
    assertEquals(l.get(RunId, step), Right(Some(first)))
    assertEquals(stored(t).flatMap(_.long(Tables.Version)), Vector(1L))
    assertEquals(stored(t).flatMap(_.string("detail")), Vector("first"))
    // `record`, by contrast, would move the step to version 2 (why `create` is the writer).
    assertEquals(
      l.record(RunId, step, RunLedger.Failed, "sha256:set-1", "second", Some("load-0001"))
        .map(_._1.version),
      Right(2L)
    )
  }

  test(
    "create: a ConditionFailed race on the first attempt returns None, keeps the other " +
      "writer's step and is not re-read"
  ) {
    val t = fakes().tables
    val l = ledgerOver(t)
    val theirs = Item(
      Map(
        "runId" -> AttributeValue.S(RunId),
        "step" -> AttributeValue.S(step),
        Tables.Status -> AttributeValue.S("FAILED"),
        Tables.Version -> AttributeValue.num(1L),
        Tables.ContentHash -> AttributeValue.S("sha256:theirs"),
        "detail" -> AttributeValue.S("written by the other writer"),
        "loadId" -> AttributeValue.S("load-0001"),
        "updatedAt" -> AttributeValue.S(Now.toString),
        "ruleVersion" -> AttributeValue.S(LoaderRuleVersion)
      )
    )
    // Another writer creates the step between this call's read and its put.
    var raced = false
    t.beforePut = (tab, _) => if (!raced && tab == table) { raced = true; t.seed(table, theirs) }
    val gets = t.calls.getOrElse("get", 0)
    assertEquals(create(l, "mine"), Right(None))
    provenance("create-race", t)
    assert(raced)
    assertEquals(t.calls.getOrElse("put", 0), 1, "one put, refused on its first attempt")
    assertEquals(t.calls.getOrElse("get", 0) - gets, 1, "the refusal is not re-read")
    assertEquals(stored(t), Vector(theirs.canonical))
    assertEquals(
      l.get(RunId, step).map(_.map(_.detail)),
      Right(Some("written by the other writer"))
    )
  }

  test("create: its own retried write, applied but not acknowledged, is recognised as created") {
    val t = fakes().tables
    var lose = 1
    // The first put is applied, but its response is lost (a transient error); the retry is then
    // refused by its own IfAbsent condition and the stored item is read back.
    val lossy = new KeyValueStore {
      def put(table: String, item: Item, condition: PutCondition) = {
        val r = t.put(table, item, condition)
        if (lose > 0 && r.isRight) {
          lose -= 1
          Left(StorageError.Transient("put", "RequestTimeout after the write was applied"))
        } else r
      }
      def get(table: String, key: ItemKey) = t.get(table, key)
      def batchGet(table: String, keys: Vector[ItemKey]) = t.batchGet(table, keys)
      def batchPut(table: String, items: Vector[Item]) = t.batchPut(table, items)
      def query(
          table: String,
          partition: (String, AttributeValue),
          sortPrefix: Option[String],
          limit: Int,
          startAfter: Option[ItemKey]
      ) = t.query(table, partition, sortPrefix, limit, startAfter)
    }
    val l = ledgerOver(lossy)
    val r = create(l, "mine")
    provenance("create-own-retry", t)
    val e = r.toOption.flatten.getOrElse(fail(s"own retried write not recognised: $r"))
    assertEquals((e.version, e.detail), (1L, "mine"))
    assertEquals(lose, 0)
    assertEquals(t.calls.getOrElse("put", 0), 2, "the first put and its refused retry")
    assertEquals(stored(t).flatMap(_.long(Tables.Version)), Vector(1L))
    assertEquals(t.mutations, 1)
    // A retried write refused because ANOTHER item is stored is a refusal: None, not an error.
    val u = fakes().tables
    var once = true
    val other = new KeyValueStore {
      def put(table: String, item: Item, condition: PutCondition) =
        if (once) {
          once = false
          u.seed(
            table,
            item.copy(attributes = item.attributes.updated("detail", AttributeValue.S("x")))
          )
          Left(StorageError.Transient("put", "RequestTimeout"))
        } else u.put(table, item, condition)
      def get(table: String, key: ItemKey) = u.get(table, key)
      def batchGet(table: String, keys: Vector[ItemKey]) = u.batchGet(table, keys)
      def batchPut(table: String, items: Vector[Item]) = u.batchPut(table, items)
      def query(
          table: String,
          partition: (String, AttributeValue),
          sortPrefix: Option[String],
          limit: Int,
          startAfter: Option[ItemKey]
      ) = u.query(table, partition, sortPrefix, limit, startAfter)
    }
    assertEquals(create(ledgerOver(other), "mine"), Right(None))
    assertEquals(stored(u).flatMap(_.string("detail")), Vector("x"))
  }

  test("create: a ledger error that is not a refusal is returned as Left and writes nothing") {
    val t = fakes().tables
    t.permanentNext("put", 1)
    val r = create(ledgerOver(t), "mine")
    assert(r.left.exists(_.message.contains("AccessDeniedException")), r.toString)
    assertEquals(stored(t), Vector.empty)
  }
}
