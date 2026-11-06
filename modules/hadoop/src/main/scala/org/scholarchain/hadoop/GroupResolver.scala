package org.scholarchain.hadoop

import scala.collection.immutable.TreeMap

import org.scholarchain.core.*

/** The pure reduce-side logic shared by the extract and normalise jobs: all values for one
  * `<stream>\u0001<id>` key.
  *
  * Duplicate and conflict rules (deterministic, independent of value order):
  *   - the CONTENT of a value is its JSON with every `provenance` object removed; its `contentHash`
  *     is the SHA-256 of that text. Two values with equal content are IDENTICAL: all but one count
  *     as `DUPLICATE` (the kept representative is the smallest raw JSON string).
  *   - values with different content for the same id are a CONFLICT (`CONFLICT` counted once for
  *     the id). The winner is the content with the smallest (`sourceRecordId`, `contentHash`)
  *     (`sourceRecordId` is empty for records that have none); every loser is listed, with its
  *     hash, `sourceRecordId` and count, in one `conflicts` line. Nothing is dropped silently.
  *   - at most `MaxDistinct` distinct contents per id are tracked (memory bound). The tracked set
  *     is the `MaxDistinct` SMALLEST (`sourceRecordId`, `contentHash`) keys, so with any number of
  *     distinct contents the winner (the global minimum), the listed losers, `DUPLICATE` and
  *     `untrackedContents` (values not in the tracked set, counted in the conflict line) are
  *     identical for every arrival order.
  *
  * The winner is re-read through `Contracts.read` (a `Left` is a `SCHEMA_FAILURE` reject). A work
  * also emits its mentions (`Contracts.write` each), one `mentions` line per author.
  */
final class GroupResolver(runId: String, stage: String, source: String) {
  import GroupResolver.*

  def resolve(shuffleKey: String, values: Iterator[String]): Outcome = {
    val (stream, rawId) = Streams.splitShuffleKey(shuffleKey)
    // Jobs with several sources prefix the id with `<source>\u0002`: grouping is per (source, id).
    val (src, id) = rawId.indexOf('\u0002') match {
      case -1 => (source, rawId)
      case i  => (rawId.substring(0, i), rawId.substring(i + 1))
    }
    // Keyed and ordered by (sourceRecordId, contentHash): the rank of the winner rule. The tracked
    // set is the MaxDistinct SMALLEST keys seen so far (a larger key is refused or evicted), so the
    // final set, its counts, the winner and `untracked` do not depend on arrival order.
    var byKey = TreeMap.empty[(String, String), Entry]
    var total = 0L
    while (values.hasNext) {
      val raw = values.next()
      total += 1
      contentOf(raw) match {
        case None              => () // unparseable: cannot happen for our own writers
        case Some((hash, rid)) =>
          val key = (rid, hash)
          byKey.get(key) match {
            case Some(e) =>
              byKey = byKey.updated(
                key,
                e.copy(count = e.count + 1, json = if (raw < e.json) raw else e.json)
              )
            case None =>
              if (byKey.size < MaxDistinct) byKey = byKey.updated(key, Entry(raw, rid, 1L))
              else if (Ordering[(String, String)].lt(key, byKey.lastKey))
                byKey = byKey.removed(byKey.lastKey).updated(key, Entry(raw, rid, 1L))
          }
      }
    }
    // values not represented in the final tracked set (unparseable, refused or evicted contents)
    val untracked = total - byKey.values.map(_.count).sum
    if (byKey.isEmpty)
      Outcome.empty.reject(
        RejectRecord(stage, src, id, "", -1L, ReasonCode.JsonMalformed, "no parseable value", runId)
      )
    else {
      val duplicates = byKey.values.map(_.count - 1).sum
      val ranked = byKey.toVector.map((k, e) => (k._2, e)) // already in rank order
      val (winnerHash, winner) = ranked.head
      var out = Outcome.empty.count(ScholarChainCounters.DUPLICATE, duplicates)
      if (byKey.size > 1 || untracked > 0) {
        out = out.count(ScholarChainCounters.CONFLICT)
        val losers = ujson.Arr.from(ranked.tail.map { (h, e) =>
          ujson.Obj(
            "contentHash" -> h,
            "sourceRecordId" -> e.sourceRecordId,
            "count" -> ujson.Num(e.count.toDouble)
          )
        })
        out = out.emit(
          Streams.Conflicts,
          id,
          ujson.write(
            ujson.Obj(
              "conflictSchemaVersion" -> "conflict-v1",
              "stream" -> stream,
              "source" -> src,
              "id" -> id,
              "rule" -> "min(sourceRecordId, contentHash)",
              "winnerContentHash" -> winnerHash,
              "winnerSourceRecordId" -> winner.sourceRecordId,
              "losers" -> losers,
              "untrackedContents" -> ujson.Num(untracked.toDouble),
              "valuesSeen" -> ujson.Num(total.toDouble),
              "runId" -> runId
            )
          )
        )
      }
      out ++ emitWinner(stream, src, id, winner.json)
    }
  }

  private def emitWinner(stream: String, source: String, id: String, json: String): Outcome = {
    def fail(vs: Vector[Violation]): Outcome =
      Outcome.empty
        .count(ScholarChainCounters.SCHEMA_FAILURE)
        .reject(
          RejectRecord(
            stage,
            source,
            id,
            "",
            -1L,
            ReasonCode.SchemaFailure,
            RejectRecord.detailOf(vs),
            runId
          )
        )
    stream match {
      case Streams.Works =>
        Contracts.read[WorkRecord](json) match {
          case Left(vs) => fail(vs)
          case Right(w) =>
            val base =
              Outcome.empty.emit(Streams.Works, id, json).count(ScholarChainCounters.WORKS_EMITTED)
            w.authors.foldLeft(base) { (acc, m) =>
              Contracts.write(m) match {
                case Right(mj) =>
                  acc
                    .emit(Streams.Mentions, m.mentionId, mj)
                    .count(ScholarChainCounters.MENTIONS_EMITTED)
                case Left(vs) => acc ++ fail(vs)
              }
            }
        }
      case Streams.Venues         => passThrough[Venue](stream, id, json, fail)
      case Streams.Topics         => passThrough[Topic](stream, id, json, fail)
      case Streams.Institutions   => passThrough[Institution](stream, id, json, fail)
      case Streams.Enrichment     => passThrough[AuthorEnrichment](stream, id, json, fail)
      case Streams.WorkTopicLinks => passThrough[WorkTopicLink](stream, id, json, fail)
      case other                  =>
        Outcome.empty.reject(
          RejectRecord(
            stage,
            source,
            id,
            "",
            -1L,
            ReasonCode.Other,
            s"unknown stream $other",
            runId
          )
        )
    }
  }

  private def passThrough[T](
      stream: String,
      id: String,
      json: String,
      fail: Vector[Violation] => Outcome
  )(using
      rw: ScholarPickler.ReadWriter[T],
      v: Validator[T]
  ): Outcome =
    Contracts.read[T](json) match {
      case Left(vs) => fail(vs)
      case Right(_) =>
        val counter = stream match {
          case Streams.Venues         => ScholarChainCounters.VENUES_EMITTED
          case Streams.Topics         => ScholarChainCounters.TOPICS_EMITTED
          case Streams.Enrichment     => ScholarChainCounters.AUTHOR_ENRICHMENT_EMITTED
          case Streams.WorkTopicLinks => ScholarChainCounters.WORK_TOPIC_LINKS_EMITTED
          case _                      => ScholarChainCounters.INSTITUTIONS_EMITTED
        }
        Outcome.empty.emit(stream, id, json).count(counter)
    }
}

object GroupResolver {
  val MaxDistinct = 64

  private final case class Entry(json: String, sourceRecordId: String, count: Long)

  /** (content hash, sourceRecordId or "") of a JSON value, or None if it is not a JSON object. */
  private def contentOf(raw: String): Option[(String, String)] =
    try
      ujson.read(raw) match {
        case o: ujson.Obj =>
          val rid = o.value.get("sourceRecordId").collect { case ujson.Str(s) => s }.getOrElse("")
          val text = ujson.write(strip(o))
          Some((Hashing.textHash(text).stripPrefix("sha256:"), rid))
        case _ => None
      }
    catch { case scala.util.control.NonFatal(_) => None } // uPickle wraps ParseException in a trace

  private def strip(v: ujson.Value): ujson.Value = v match {
    case o: ujson.Obj =>
      val n = ujson.Obj()
      o.value.foreach((k, x) => if (k != "provenance") n(k) = strip(x))
      n
    case a: ujson.Arr => ujson.Arr.from(a.value.map(strip))
    case other        => other
  }

  /** Content hash used by tests: the same function the reducer uses. */
  def contentHash(json: String): Option[String] = contentOf(json).map(_._1)
}
