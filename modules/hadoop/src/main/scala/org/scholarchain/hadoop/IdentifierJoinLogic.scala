package org.scholarchain.hadoop

import scala.collection.immutable.{TreeMap, TreeSet}

import org.scholarchain.core.*

/** Job 3, `IdentifierJoinJob`: exact-identifier links, no fuzzy matching and no identity decision.
  *
  * Map side: every work, mention, institution and author-enrichment record emits one row per exact
  * identifier key `scheme:value` (`doi`, `arxiv`, `orcid`, `openalex`, `s2`, `ror`) under the
  * shuffle key `id\u0001<key>`, and one bookkeeping row per entity (`work\u0001<workId>` and
  * `mention\u0001<mentionId>`) listing all keys the entity carries.
  *
  * Reduce side, three group kinds:
  *   - `id` groups: all entities that carry one identifier key. If at least two distinct members
  *     (`type`, `id`, `source`) share the key, one `identifier-links` row is written (key =
  *     identifier key); a key with one member is counted `IDENTIFIER_KEYS_SINGLETON` and not
  *     written. Identical repeated rows are `DUPLICATE`. A key shared by two different entities of
  *     the SAME non-mention type (two works, two institutions, two enrichment records) is a
  *     CONFLICT of kind `SAME_KEY_DIFFERENT_ENTITIES` (written to `conflicts`); many mentions on
  *     one key (one ORCID on many papers) is the expected case, not a conflict. At most
  *     `maxLinkMembers` (smallest) distinct members are listed (memory bound); the link says
  *     `truncated` and how many rows were seen. The tracked set is always the smallest members (a
  *     larger one is refused or evicted), so members, their counts, `DUPLICATE`, `truncated` and
  *     `valuesSeen` are identical for every arrival order, also above `maxLinkMembers` (tested).
  *     Rows of members that are not in the final set are counted only in `valuesSeen`.
  *   - `work` groups: all rows for one work ID. A scheme (`doi`, `arxiv`, `openalex`, `s2`) with
  *     more than one distinct value across the rows is a CONFLICT of kind
  *     `SAME_WORK_DIFFERENT_IDS`.
  *   - `mention` groups: same check for one mention ID (the same work ID and ordinal read from two
  *     sources with different ORCIDs): CONFLICT kind `SAME_MENTION_DIFFERENT_IDS`.
  *   - `srckey` groups: all works of one SOURCE record key (`<source>:<sourceRecordId>`, for
  *     example `dblp:journals/x/Y20`). A work ID derives from the DOI, so a source key that is
  *     repeated with different DOIs gives two work IDs for one source record. More than one
  *     distinct work ID in a group is a CONFLICT of kind `SAME_SOURCE_KEY_DIFFERENT_IDS` (stream
  *     `works`, `id` = the source key, `workIds[]`). It is evidence only: no work ID is changed or
  *     dropped.
  *
  * Link row (`identifier-link-v1`): `{linkSchemaVersion, key, scheme, members:[{type,id,source,
  * count}], memberCount, valuesSeen, truncated, conflict, ruleVersion, runId}` in that field order.
  */
object IdentifierJoinLogic {
  val RuleVersion = "hadoop-identifier-join/1"
  val LinkSchema = "identifier-link-v1"
  val Stage = "identifier-join"
  val IdStream = "id"
  val WorkStream = "work"
  val MentionStream = "mention"
  val SourceKeyStream = "srckey"
  val Shuffled: Set[String] = Set(IdStream, WorkStream, MentionStream, SourceKeyStream)
  val MaxTrackedRows = 64

  private def row(t: String, id: String, src: String, extra: (String, ujson.Value)*): String =
    ujson.write(
      ujson.Obj.from(Seq[(String, ujson.Value)]("t" -> t, "id" -> id, "src" -> src) ++ extra)
    )

  private def keysArr(ks: Seq[String]): ujson.Value = ujson.Arr.from(ks.map(ujson.Str(_)))

  // ---- map side ---------------------------------------------------------------------------------

  /** Rows for one work and its mentions. */
  def fromWork(w: WorkRecord): Outcome = {
    var out = Outcome.empty
    val src = w.source.id
    val keys = IdentifierKeys.forWork(w)
    keys.foreach { k =>
      out = out.emit(IdStream, k, row("work", w.workId, src, "rid" -> w.sourceRecordId))
    }
    out = out.emit(
      WorkStream,
      w.workId,
      row("work", w.workId, src, "keys" -> keysArr(keys))
    )
    out = out.emit(SourceKeyStream, sourceKeyOf(w), row("work", w.workId, src))
    w.authors.foreach { m =>
      val mk = IdentifierKeys.forMention(m)
      mk.foreach { k =>
        out = out.emit(IdStream, k, row("mention", m.mentionId, src, "wid" -> w.workId))
      }
      if (mk.nonEmpty)
        out = out.emit(
          MentionStream,
          m.mentionId,
          row("mention", m.mentionId, src, "keys" -> keysArr(mk))
        )
    }
    out.count(ScholarChainCounters.IDENTIFIER_KEYS_SEEN, keys.size.toLong)
  }

  /** `<source>:<sourceRecordId>`: the identity of the source record a work came from. */
  def sourceKeyOf(w: WorkRecord): String = s"${w.source.id}:${w.sourceRecordId}"

  /** `ror:` and `openalex:` keys of an institution (its own ID and its external IDs). */
  def institutionKeys(i: Institution): Vector[String] =
    (i.institutionId +: (i.externalIds.get("ror").map("ror:" + _.stripPrefix("ror:")).toVector ++
      i.externalIds.get("openalex").map("openalex:" + _).toVector)).distinct.sorted
      .filter(k => k.startsWith("ror:") || k.startsWith("openalex:"))

  def fromInstitution(i: Institution): Outcome =
    institutionKeys(i).foldLeft(Outcome.empty) { (o, k) =>
      o.emit(IdStream, k, row("institution", i.institutionId, i.provenance.sourceDataset.id))
        .count(ScholarChainCounters.IDENTIFIER_KEYS_SEEN)
    }

  /** `openalex:A...` and `orcid:` keys of an author-enrichment record. */
  def enrichmentKeys(e: AuthorEnrichment): Vector[String] =
    ((if (e.source == SourceType.OPENALEX) Vector("openalex:" + e.sourceAuthorId)
      else Vector.empty) ++
      e.orcid.map("orcid:" + _).toVector).distinct.sorted

  def fromEnrichment(e: AuthorEnrichment): Outcome = {
    val id = s"${e.source.id}:${e.sourceAuthorId}"
    enrichmentKeys(e).foldLeft(Outcome.empty) { (o, k) =>
      o.emit(IdStream, k, row("author-enrichment", id, e.source.id))
        .count(ScholarChainCounters.IDENTIFIER_KEYS_SEEN)
    }
  }

  // ---- reduce side ------------------------------------------------------------------------------

  private final case class Mem(t: String, id: String, src: String)
  private given Ordering[Mem] = Ordering.by(m => (m.t, m.id, m.src))

  private def scheme(key: String): String = key.takeWhile(_ != ':')

  private def conflictLine(
      kind: String,
      stream: String,
      id: String,
      detail: ujson.Obj,
      runId: String
  ): String = {
    val o = ujson.Obj(
      "conflictSchemaVersion" -> "conflict-v1",
      "stream" -> stream,
      "kind" -> kind,
      "id" -> id
    )
    detail.value.foreach((k, v) => o(k) = v)
    o("runId") = runId
    ujson.write(o)
  }

  /** @param shuffleKey
    *   `id\u0001<key>`, `work\u0001<workId>` or `mention\u0001<mentionId>`
    */
  def reduce(
      shuffleKey: String,
      values: Iterator[String],
      runId: String,
      maxLinkMembers: Int
  ): Outcome = {
    val (kind, key) = Streams.splitShuffleKey(shuffleKey)
    kind match {
      case IdStream        => reduceId(key, values, runId, maxLinkMembers)
      case SourceKeyStream => reduceSourceKey(key, values, runId)
      case _               => reduceEntity(kind, key, values, runId)
    }
  }

  /** Distinct work IDs of one source key; the smallest `MaxTrackedRows` are listed (arrival-order
    * independent), `rowsSeen` counts every row.
    */
  private def reduceSourceKey(key: String, values: Iterator[String], runId: String): Outcome = {
    var ids = TreeSet.empty[String]
    var rows = 0L
    while (values.hasNext) {
      val raw = values.next()
      rows += 1
      J.parsed(raw).toOption.flatMap(J.str(_, "id")).foreach { id =>
        ids = ids + id
        if (ids.size > MaxTrackedRows) ids = ids - ids.last
      }
    }
    if (ids.size < 2) Outcome.empty
    else
      Outcome.empty
        .count(ScholarChainCounters.CONFLICT)
        .emit(
          Streams.Conflicts,
          key,
          conflictLine(
            "SAME_SOURCE_KEY_DIFFERENT_IDS",
            "works",
            key,
            ujson.Obj(
              "workIds" -> keysArr(ids.toVector),
              "rowsSeen" -> ujson.Num(rows.toDouble)
            ),
            runId
          )
        )
  }

  private def reduceId(
      key: String,
      values: Iterator[String],
      runId: String,
      cap: Int
  ): Outcome = {
    var counts = TreeMap.empty[Mem, Long] // smallest `cap` distinct members
    var seen = 0L
    var dropped = 0L
    while (values.hasNext) {
      val raw = values.next()
      seen += 1
      J.parsed(raw).toOption.foreach { v =>
        (J.str(v, "t"), J.str(v, "id"), J.str(v, "src")) match {
          case (Some(t), Some(id), Some(s)) =>
            val m = Mem(t, id, s)
            counts.get(m) match {
              case Some(c)                   => counts = counts.updated(m, c + 1)
              case None if counts.size < cap => counts = counts.updated(m, 1L)
              case None                      =>
                val worst = counts.lastKey
                if (Ordering[Mem].lt(m, worst)) {
                  counts = counts.removed(worst).updated(m, 1L)
                }
                dropped += 1
            }
          case _ => ()
        }
      }
    }
    val truncated = dropped > 0
    val duplicates = counts.values.map(_ - 1).sum
    var out = Outcome.empty.count(ScholarChainCounters.DUPLICATE, duplicates)
    if (counts.size < 2) out.count(ScholarChainCounters.IDENTIFIER_KEYS_SINGLETON)
    else {
      val byType = counts.keys.groupBy(_.t)
      val clashing = byType
        .collect {
          case (t, ms) if t != "mention" && ms.map(_.id).toSet.size > 1 => t
        }
        .toVector
        .sorted
      if (clashing.nonEmpty) {
        out = out.count(ScholarChainCounters.CONFLICT)
        clashing.foreach { t =>
          out = out.emit(
            Streams.Conflicts,
            key,
            conflictLine(
              "SAME_KEY_DIFFERENT_ENTITIES",
              Streams.IdentifierLinks,
              key,
              ujson.Obj(
                "entityType" -> t,
                "entityIds" -> keysArr(byType(t).map(_.id).toVector.distinct.sorted.take(cap))
              ),
              runId
            )
          )
        }
      }
      val link = ujson.Obj(
        "linkSchemaVersion" -> LinkSchema,
        "key" -> key,
        "scheme" -> scheme(key),
        "members" -> ujson.Arr.from(counts.toVector.map { (m, c) =>
          ujson
            .Obj("type" -> m.t, "id" -> m.id, "source" -> m.src, "count" -> ujson.Num(c.toDouble))
        }),
        "memberCount" -> counts.size,
        "valuesSeen" -> ujson.Num(seen.toDouble),
        "truncated" -> truncated,
        "conflict" -> clashing.nonEmpty,
        "ruleVersion" -> RuleVersion,
        "runId" -> runId
      )
      out
        .emit(Streams.IdentifierLinks, key, ujson.write(link))
        .count(ScholarChainCounters.IDENTIFIER_LINKS_EMITTED)
    }
  }

  private def reduceEntity(
      kind: String,
      id: String,
      values: Iterator[String],
      runId: String
  ): Outcome = {
    var perScheme = TreeMap.empty[String, TreeSet[String]]
    var rows = 0
    while (values.hasNext) {
      val raw = values.next()
      rows += 1
      if (rows <= MaxTrackedRows)
        J.parsed(raw).toOption.foreach { v =>
          J.arr(v, "keys").collect { case ujson.Str(k) => k }.foreach { k =>
            val s = scheme(k)
            perScheme = perScheme.updated(s, perScheme.getOrElse(s, TreeSet.empty[String]) + k)
          }
        }
    }
    val clashing = perScheme.filter((_, ks) => ks.size > 1)
    if (clashing.isEmpty) Outcome.empty
    else {
      val (conflictKind, stream) =
        if (kind == WorkStream) ("SAME_WORK_DIFFERENT_IDS", "works")
        else ("SAME_MENTION_DIFFERENT_IDS", "mentions")
      Outcome.empty
        .count(ScholarChainCounters.CONFLICT)
        .emit(
          Streams.Conflicts,
          id,
          conflictLine(
            conflictKind,
            stream,
            id,
            ujson.Obj(
              "schemes" -> ujson.Obj.from(
                clashing.toVector.map((s, ks) => s -> keysArr(ks.toVector.take(MaxTrackedRows)))
              ),
              "rowsSeen" -> rows
            ),
            runId
          )
        )
    }
  }
}
