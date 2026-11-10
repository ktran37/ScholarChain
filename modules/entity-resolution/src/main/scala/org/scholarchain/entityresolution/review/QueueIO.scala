package org.scholarchain.entityresolution.review

import org.scholarchain.entityresolution.model.SafeJson
import scala.collection.mutable
import scala.util.Try

/** What the labels loader and the splitter need to know about a queue entry. */
final case class QueueEntry(
    pairId: String,
    task: Task,
    refA: String,
    refB: String,
    synthetic: Boolean,
    countsTowardTarget: Boolean,
    categories: Vector[String],
    groupKeys: Vector[String]
)

object QueueIO {
  val SchemaVersion = "review-queue-v1"
  val CategoriesStatus =
    "tool-generated, unreviewed, not a label; machine queue only, never shown in human sheets"
  val SuggestionSource = "entity-resolution-review-tool"

  private def s(x: String): ujson.Value = ujson.Str(x)
  private def arrS(xs: Iterable[String]): ujson.Value =
    ujson.Arr(xs.toSeq.map(x => ujson.Str(x): ujson.Value)*)

  private def sideJson(side: Side): ujson.Value = {
    val o = ujson.Obj("ref" -> s(side.ref))
    side.json.value.foreach { case (k, v) => o.value.update(k, v) }
    o
  }

  /** One queue line. The label, reviewer, reviewedAt and adjudicationStatus fields are always the
    * empty string here: the queue is never a label carrier. An agent suggestion lives only in
    * `agentSuggestionUnreviewed`.
    */
  def toJson(p: ReviewPair): ujson.Obj =
    ujson.Obj.from(
      Seq[(String, ujson.Value)](
        "schemaVersion" -> s(SchemaVersion),
        "pairId" -> s(p.pairId),
        "task" -> s(p.task.toString),
        "state" -> s("UNREVIEWED"),
        "synthetic" -> ujson.Bool(p.synthetic),
        "countsTowardTarget" -> ujson.Bool(!p.synthetic),
        "categories" -> arrS(p.categories),
        "categoriesStatus" -> s(CategoriesStatus),
        "generationRules" -> arrS(p.rules),
        "ruleVersion" -> s(PairBuilder.RuleVersion),
        "sideA" -> sideJson(p.a),
        "sideB" -> sideJson(p.b),
        "features" -> p.features,
        "evidence" -> arrS(p.evidence),
        "groupKeys" -> arrS(p.groupKeys),
        "agentSuggestionUnreviewed" -> p.suggestion.fold[ujson.Value](ujson.Null) { g =>
          ujson.Obj(
            "status" -> s("UNREVIEWED_AGENT_SUGGESTION"),
            "source" -> s(SuggestionSource),
            "value" -> s(g.value),
            "basis" -> s(g.basis)
          )
        },
        "label" -> s(""),
        "reviewer" -> s(""),
        "reviewedAt" -> s(""),
        "adjudicationStatus" -> s("")
      )
    )

  def render(pairs: Seq[ReviewPair]): String =
    pairs.map(p => ujson.write(toJson(p))).mkString("", "\n", if (pairs.isEmpty) "" else "\n")

  private def strField(o: ujson.Value, k: String): Option[String] =
    Try(o(k)).toOption.collect { case ujson.Str(v) => v }

  /** Reads and verifies a queue: schema version, UNREVIEWED state, empty label fields, pair ID
    * recomputed from task and side references, no duplicate pair ID, no duplicate side pair. The
    * fields `synthetic`, `countsTowardTarget` (booleans), `categories` and `groupKeys` (arrays of
    * strings) are required: a missing or mistyped one is a problem, not a default.
    */
  def read(text: String): Either[Vector[String], Vector[QueueEntry]] = {
    val problems = Vector.newBuilder[String]
    val entries = Vector.newBuilder[QueueEntry]
    val seenIds = mutable.Set.empty[String]
    val seenSides = mutable.Set.empty[(Task, String, String)]
    text.linesIterator.zipWithIndex.filter(_._1.trim.nonEmpty).foreach { case (line, idx) =>
      val at = s"queue line ${idx + 1}"
      Try(SafeJson.parse(line)).toOption match {
        case None    => problems += s"$at: not JSON"
        case Some(o) =>
          val task = strField(o, "task").flatMap(t => Try(Task.valueOf(t)).toOption)
          val refA = Try(o("sideA")("ref").str).toOption
          val refB = Try(o("sideB")("ref").str).toOption
          val id = strField(o, "pairId")
          if (strField(o, "schemaVersion") != Some(SchemaVersion))
            problems += s"$at: schemaVersion is not $SchemaVersion"
          if (strField(o, "state") != Some("UNREVIEWED"))
            problems += s"$at: state is not UNREVIEWED"
          for (f <- Seq("label", "reviewer", "reviewedAt", "adjudicationStatus"))
            if (strField(o, f).exists(_.nonEmpty))
              problems += s"$at: queue field '$f' must be empty (labels belong to the label file)"
          (task, refA, refB, id) match {
            case (Some(t), Some(a), Some(b), Some(pid)) =>
              if (pid != ReviewPair.idOf(t, a, b))
                problems += s"$at: pairId does not match its task and side references"
              if (!seenIds.add(pid)) problems += s"$at: duplicate pairId $pid"
              if (a >= b) problems += s"$at: sides are not in canonical order"
              if (!seenSides.add((t, a, b))) problems += s"$at: duplicate side pair"
              // strict: a missing or mistyped field fails the read; it is never defaulted (a
              // missing groupKeys would make the pair its own split component)
              def boolField(k: String): Option[Boolean] =
                Try(o(k)).toOption.collect { case ujson.Bool(v) => v }.orElse {
                  problems += s"$at: key '$k' must be a boolean"
                  None
                }
              def strArray(k: String): Option[Vector[String]] =
                Try(o(k)).toOption
                  .collect {
                    case ujson.Arr(xs) if xs.forall(_.strOpt.isDefined) => xs.map(_.str).toVector
                  }
                  .orElse {
                    problems += s"$at: key '$k' must be an array of strings"
                    None
                  }
              val synthetic = boolField("synthetic")
              val counts = boolField("countsTowardTarget")
              // round 13 F3: a blank element (empty or whitespace only) is refused in both arrays
              def noBlank(k: String, xs: Vector[String]): Option[Vector[String]] =
                if (xs.exists(_.trim.isEmpty)) {
                  problems += s"$at: key '$k' has a blank element"
                  None
                } else Some(xs)
              val cats = strArray("categories").flatMap(noBlank("categories", _))
              // P5-WO-29 review round 12 F4: an empty key list would become an `item:<pairId>`
              // component, which is not a group key, so it is refused
              val keys = strArray("groupKeys").flatMap { ks =>
                if (ks.isEmpty) {
                  problems += s"$at: key 'groupKeys' must not be empty (a pair needs at least one group key)"
                  None
                } else noBlank("groupKeys", ks)
              }
              for (sy <- synthetic; c <- counts; ca <- cats; k <- keys)
                entries += QueueEntry(pid, t, a, b, sy, c, ca, k)
            case _ => problems += s"$at: missing task, pairId or side reference"
          }
      }
    }
    val ps = problems.result()
    if (ps.nonEmpty) Left(ps) else Right(entries.result())
  }
}

/** Connected components of items that share a grouping key. Used by the split design and by the
  * independence report. An item with no key is its own component.
  */
object Components {

  /** itemId -> component key (the smallest group key in the component, or the item id). */
  def of(items: Seq[(String, Seq[String])]): Map[String, String] = {
    val parent = mutable.HashMap.empty[String, String]
    def find(x: String): String = {
      parent.getOrElseUpdate(x, x)
      var r = x
      while (parent(r) != r) r = parent(r)
      var c = x
      while (parent(c) != r) { val n = parent(c); parent(c) = r; c = n }
      r
    }
    def union(a: String, b: String): Unit = {
      val ra = find(a)
      val rb = find(b)
      if (ra != rb) { if (ra < rb) parent(rb) = ra else parent(ra) = rb }
    }
    items.foreach { case (id, keys) =>
      val nodes = if (keys.isEmpty) Seq("item:" + id) else keys
      nodes.foreach(find)
      nodes.sliding(2).foreach { w => if (w.size == 2) union(w.head, w(1)) }
    }
    items.map { case (id, keys) =>
      val node = if (keys.isEmpty) "item:" + id else keys.head
      id -> find(node)
    }.toMap
  }
}
