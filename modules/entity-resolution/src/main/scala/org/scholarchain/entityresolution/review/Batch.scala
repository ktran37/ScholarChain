package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import scala.collection.mutable

import org.scholarchain.core.Hashing

/** Stratified labeling batch `labeling-batch/1` (P5 review round 1, F6).
  *
  * The batch is a pure function of the QUEUE (pair IDs, tasks, categories, group keys), the seed
  * and the size. It takes no label file and no resolver output, so it cannot depend on a label or
  * on a model decision, and it is frozen before any label exists by construction. Nothing is
  * random: every ordering is by SHA-256 of the seed and an ID.
  *
  * Strata (priority order, first match wins) over non-trivial pairs: `CONFLICTING_IDS`, `CJK`,
  * `HARD_NEGATIVE`, `COMMON_NAME`, `AMBIGUITY`, `OTHER_NON_TRIVIAL` (any other informational
  * category). A pair whose categories are all in `Trivial` is `TRIVIAL` (same work, same position,
  * nothing notable): only a small documented control sample of TRIVIAL pairs is drawn.
  *
  * Selection: (A) up to `MinPerStratum` pairs from every non-empty task/stratum, preferring
  * components not yet covered; (B) round-robin over independent components (components ordered by
  * hash, within a component the rarest stratum first) until `size - controls` non-trivial pairs;
  * (C) up to `ControlPerTask` TRIVIAL control pairs per task from uncovered components first; (D)
  * if the non-trivial pool is too small, more TRIVIAL pairs fill up to `size` (reported as a
  * shortfall). If the queue holds fewer than `size` eligible pairs, all are taken and the shortfall
  * is reported.
  */
object BatchDesign {
  val Version = "labeling-batch/1"
  val Seed = "scholarchain-er-batch-seed/v1"
  val DefaultSize = 200
  val ControlPerTask = 10
  val MinPerStratum = 5
  val Trivial: Set[String] =
    Set("CROSS_SOURCE_DUPLICATE", "POSITIVE_CANDIDATE", "EXACT_ID_AGREEMENT")
  val Strata: Vector[String] =
    Vector(
      "CONFLICTING_IDS",
      "CJK",
      "HARD_NEGATIVE",
      "COMMON_NAME",
      "AMBIGUITY",
      "OTHER_NON_TRIVIAL"
    )
  val TrivialStratum = "TRIVIAL_CONTROL"

  def stratumOf(e: QueueEntry): String = {
    val c = e.categories.toSet
    Strata
      .find {
        case "OTHER_NON_TRIVIAL" => c.exists(x => !Trivial.contains(x))
        case s                   => c.contains(s)
      }
      .getOrElse(TrivialStratum)
  }

  final case class Pick(entry: QueueEntry, stratum: String, control: Boolean, component: String)

  final case class Selection(
      picks: Vector[Pick],
      population: Map[(Task, String), Int],
      eligible: Int,
      componentsInQueue: Int,
      shortfalls: Vector[String]
  )

  private def h(parts: String*): String =
    Hashing.hex(
      MessageDigest
        .getInstance("SHA-256")
        .digest(parts.mkString("\u0000").getBytes(StandardCharsets.UTF_8))
    )

  def select(queue: Vector[QueueEntry], size: Int = DefaultSize, seed: String = Seed): Selection = {
    val eligible = queue.filter(e => !e.synthetic && e.countsTowardTarget)
    val comp = Components.of(eligible.map(e => e.pairId -> e.groupKeys))
    val strat = eligible.map(e => e.pairId -> stratumOf(e)).toMap
    val population = eligible
      .groupBy(e => (e.task, strat(e.pairId)))
      .map((k, v) => k -> v.size)
    def key(e: QueueEntry) = h(seed, "pair", e.pairId)
    val nonTrivial = eligible.filter(e => strat(e.pairId) != TrivialStratum)
    val trivial = eligible.filter(e => strat(e.pairId) == TrivialStratum)
    val controlTarget =
      Task.values.toVector.map(t => math.min(ControlPerTask, trivial.count(_.task == t))).sum
    val quota = math.max(0, math.min(nonTrivial.size, size - controlTarget))

    val picked = mutable.LinkedHashMap.empty[String, Pick]
    val covered = mutable.Set.empty[String]
    def take(e: QueueEntry, control: Boolean): Unit =
      if (!picked.contains(e.pairId)) {
        picked(e.pairId) = Pick(e, strat(e.pairId), control, comp(e.pairId))
        covered += comp(e.pairId)
      }

    // (A) stratum minimums
    for (
      t <- Task.values.toVector; s <- Strata
      if picked.size < quota
    ) {
      var n = 0
      val pool = nonTrivial.filter(e => e.task == t && strat(e.pairId) == s)
      while (
        n < MinPerStratum && picked.size < quota && pool.exists(e => !picked.contains(e.pairId))
      ) {
        val rest = pool.filterNot(e => picked.contains(e.pairId))
        val fresh = rest.filterNot(e => covered(comp(e.pairId)))
        take((if (fresh.nonEmpty) fresh else rest).minBy(key), control = false)
        n += 1
      }
    }
    // (B) round-robin over components, rarest stratum first inside a component
    val byComp = nonTrivial
      .filterNot(e => picked.contains(e.pairId))
      .groupBy(e => comp(e.pairId))
    val order = byComp.keys.toVector.sortBy(k => h(seed, "component", k))
    val remaining = mutable.HashMap.from(
      byComp.map((k, v) => k -> v.sortBy(e => (population((e.task, strat(e.pairId))), key(e))))
    )
    var progressed = true
    while (picked.size < quota && progressed) {
      progressed = false
      order.foreach { c =>
        val rest = remaining.getOrElse(c, Vector.empty)
        if (picked.size < quota && rest.nonEmpty) {
          take(rest.head, control = false)
          remaining(c) = rest.tail
          progressed = true
        }
      }
    }
    // (C) control sample of trivial pairs
    for (t <- Task.values.toVector) {
      val pool = trivial.filter(_.task == t)
      var n = 0
      while (n < ControlPerTask && pool.exists(e => !picked.contains(e.pairId))) {
        val rest = pool.filterNot(e => picked.contains(e.pairId))
        val fresh = rest.filterNot(e => covered(comp(e.pairId)))
        take((if (fresh.nonEmpty) fresh else rest).minBy(key), control = true)
        n += 1
      }
    }
    // (D) fill up with trivial pairs when the non-trivial pool is too small
    while (picked.size < size && trivial.exists(e => !picked.contains(e.pairId))) {
      val rest = trivial.filterNot(e => picked.contains(e.pairId))
      val fresh = rest.filterNot(e => covered(comp(e.pairId)))
      take((if (fresh.nonEmpty) fresh else rest).minBy(key), control = true)
    }

    val picks = picked.values.toVector.sortBy(p => h(seed, "order", p.entry.pairId))
    val shortfalls = Vector.newBuilder[String]
    if (picks.size < size)
      shortfalls += s"only ${picks.size} eligible pairs exist; target was $size"
    val trivialFill = picks.count(p => p.control) - controlTarget
    if (trivialFill > 0)
      shortfalls += s"the non-trivial pool ($quota of ${nonTrivial.size} used) was too small: $trivialFill extra TRIVIAL pairs fill the batch"
    for (t <- Task.values.toVector; s <- Strata)
      if (!population.contains((t, s))) shortfalls += s"stratum $t/$s has no pair in the queue"
    Selection(picks, population, eligible.size, comp.values.toSet.size, shortfalls.result())
  }

  private def sha256(text: String): String = Hashing.textHash(text)

  /** Manifest body with `manifestSha256` appended (hash of the compact body without that field). */
  def manifest(
      sel: Selection,
      queueSha256: String,
      size: Int = DefaultSize,
      seed: String = Seed
  ): ujson.Obj = {
    def s(x: String): ujson.Value = ujson.Str(x)
    def n(x: Int): ujson.Value = ujson.Num(x.toDouble)
    val tasks = Task.values.toVector
    val allStrata = Strata :+ TrivialStratum
    val perStratum = for (t <- tasks; st <- allStrata) yield {
      val ps = sel.picks.filter(p => p.entry.task == t && p.stratum == st)
      ujson.Obj(
        "task" -> s(t.toString),
        "stratum" -> s(st),
        "populationInQueue" -> n(sel.population.getOrElse((t, st), 0)),
        "selected" -> n(ps.size),
        "componentsCovered" -> n(ps.map(_.component).distinct.size)
      )
    }
    val perTask = for (t <- tasks) yield {
      val ps = sel.picks.filter(_.entry.task == t)
      ujson.Obj(
        "task" -> s(t.toString),
        "selected" -> n(ps.size),
        "control" -> n(ps.count(_.control)),
        "distinctComponents" -> n(ps.map(_.component).distinct.size)
      )
    }
    val comps = sel.picks.groupBy(_.component).view.mapValues(_.size).toMap
    val body = ujson.Obj(
      "batchSchemaVersion" -> s("labeling-batch-manifest-v1"),
      "batchVersion" -> s(Version),
      "seed" -> s(seed),
      "targetSize" -> n(size),
      "queueSha256" -> s(queueSha256),
      "inputs" -> s("queue only: no label file and no resolver output is read"),
      "strataPriority" -> ujson.Arr(allStrata.map(x => s(x))*),
      "trivialCategories" -> ujson.Arr(Trivial.toVector.sorted.map(x => s(x))*),
      "controlPerTask" -> n(ControlPerTask),
      "minPerStratum" -> n(MinPerStratum),
      "eligiblePairs" -> n(sel.eligible),
      "selectedPairs" -> n(sel.picks.size),
      "distinctPairs" -> n(sel.picks.map(_.entry.pairId).distinct.size),
      "componentsInQueue" -> n(sel.componentsInQueue),
      "componentsCovered" -> n(comps.size),
      "effectiveIndependentSampleSize" -> ujson.Obj(
        "value" -> n(comps.size),
        "meaning" -> s(
          "number of independent components (shared work, ORCID, author id or name) among the selected pairs; pairs of one component are not independent evidence"
        ),
        "largestComponentShareOfBatch" -> ujson.Num(
          if (sel.picks.isEmpty) 0.0
          else math.round(comps.values.max.toDouble / sel.picks.size * 1e6) / 1e6
        ),
        "versusTarget" -> s(s"${comps.size} independent components for ${sel.picks.size} pairs")
      ),
      "perTask" -> ujson.Arr(perTask*),
      "perStratum" -> ujson.Arr(perStratum*),
      "shortfalls" -> ujson.Arr(sel.shortfalls.map(x => s(x))*),
      "pairs" -> ujson.Arr(sel.picks.zipWithIndex.map { (p, i) =>
        ujson.Obj(
          "order" -> n(i + 1),
          "pairId" -> s(p.entry.pairId),
          "task" -> s(p.entry.task.toString),
          "stratum" -> s(p.stratum),
          "role" -> s(if (p.control) "CONTROL" else "NON_TRIVIAL"),
          "componentKey" -> s(p.component)
        ): ujson.Value
      }*)
    )
    ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> s(sha256(ujson.write(body)))))
  }

  /** The labeling sheet (only the batch, in batch order) and the empty label template for it. */
  def sheets(
      sel: Selection,
      rawLines: Map[String, ujson.Value]
  ): (String, String) = {
    def desc(side: ujson.Value): String =
      side.obj.get("ref").map(_.str).getOrElse("") + " | " +
        side.obj.get("rawName").orElse(side.obj.get("title")).map(_.str).getOrElse("")
    val sheet = Csv.render(
      Vector("pairId", "task", "sideA", "sideB", "evidence") +: sel.picks.map { p =>
        val j = rawLines(p.entry.pairId)
        Vector(
          p.entry.pairId,
          p.entry.task.toString,
          desc(j("sideA")),
          desc(j("sideB")),
          j("evidence").arr.map(_.str).mkString(" || ")
        )
      }
    )
    val template = Csv.render(
      LabelFile.Header +: sel.picks.map(p => Vector(p.entry.pairId, "", "", "", "", ""))
    )
    (sheet, template)
  }
}
