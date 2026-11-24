package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import scala.collection.mutable

/** Stratified split `entity-work-grouped-split/7` (P13B-A1, Phase 13b decision 3), seed
  * `scholarchain-er-split-seed/v2`. The design summary is in the [[SplitDesign]] scaladoc ("Version
  * 7") and in the module README ("Split /7"); this object is the implementation.
  *
  * Strata: task x label x source. The source of a label is `rule-2` when its pairId is in the
  * rule-2 label file (`rule2-labels-approved.csv`, recorded by sha256), otherwise `200-batch`. A
  * MATCH label of either source joins the MATCH stratum of its task (source `all-sources`; decision
  * 3: the single rule-2 WORK_RESOLUTION MATCH joins the work MATCH stratum). NON_MATCH and UNSURE
  * strata keep the source apart (`rule-2` NON_MATCH pairs are the hard negatives).
  *
  * Target per stratum: `round-half-up(n x 40 / 100)`, computed in integers as `(80n + 100) / 200`
  * (integer division). With 40 % no exact tie can occur (40n/100 has fractional part 0, .2, .4, .6
  * or .8).
  *
  * Components are the whole-queue components of [[Components.of]] (as in /5 and /6). The DIVIDED
  * component is the component with the most labelled pairs (ties: the smallest component key). All
  * other components stay whole. Units: each whole component is one unit; each labelled pair of the
  * divided component is its own unit.
  *
  * Search ("minimising"): a stated HEURISTIC, not an exact optimum. Cost, compared
  * lexicographically: (1) the per-stratum deviation `sum |achieved - target|`, (2) the number of
  * group keys carried by at least one CALIBRATION and at least one HELD_OUT labelled pair (shared
  * keys, both entity and work keys), (3) the number of HELD_OUT pairs that carry a shared key (so
  * that the leak-free subset is as large as possible). For each restart `r` in `0 until Restarts`:
  *   1. Greedy start: units in the order of `hex(SHA-256(seed NUL "order" NUL r NUL unitId))`
  *      (ties: unitId); a unit goes HELD_OUT when, for every stratum it holds, the HELD_OUT count
  *      plus its pairs stays at or below the target; otherwise CALIBRATION.
  *   2. Simulated annealing for `StepsPerRestart` steps with `java.util.Random` seeded by the first
  *      8 bytes of `SHA-256(seed NUL "anneal" NUL r)`. Every move keeps every per-stratum HELD_OUT
  *      count unchanged: (a) swap a CALIBRATION and a HELD_OUT pair of the same stratum inside the
  *      divided component (stratum drawn with weight |CAL| x |HELD_OUT|); (b) with probability
  *      `WholeUnitMoveProbability`, flip one whole component and flip, per stratum it holds, as
  *      many randomly drawn divided-component pairs of that stratum the other way. Scalar cost `S x
  *      W + L` with `W = labelled pairs + 1` (so S dominates); a move is accepted when it does not
  *      increase the cost, or with probability `exp(-delta / T)`, `T` falling geometrically from `2
  *      W` to `0.05 W` (`StrictMath`). The best state of the restart is kept.
  *   3. The restart with the lowest (deviation, S, L) wins; ties: the lowest restart number.
  *
  * The same inputs and seed give byte-identical output (no clock, no unseeded randomness; ordered
  * collections only). The manifest records every parameter.
  */
object StratifiedSplit {
  val Version: String = SplitDesign.Version7
  val Seed: String = SplitDesign.Seed7
  val SchemaVersion = "split-manifest-v2"
  val Algorithm = "stratified-divided-component-anneal/1"
  val HeldOutPercent = 40
  val Restarts = 8
  val StepsPerRestart = 200000
  val WholeUnitMoveProbability = 0.1
  val StatusDryRun = "DRY_RUN"
  val StatusFrozen = "FROZEN"
  val ApprovalRecordName = "human-gate-er-split-v7.md"
  val ApprovalRecordPath = "docs/agent-runs/phase-13b/" + ApprovalRecordName

  /** The fixed approval line (P13B-A3a, review round 2 finding 3): the record approves a dry run
    * only through a line that is exactly `APPROVED dry-run manifestSha256: <64 lower-case hex>`
    * (trailing whitespace allowed). The hash elsewhere in the text (prose, a quotation, a
    * rejection) is not an approval. Defined before [[FreezeRule]], which quotes it.
    */
  val ApprovalLinePrefix = "APPROVED dry-run manifestSha256:"
  val Source200 = "200-batch"
  val SourceRule2 = "rule-2"
  val SourceAll = "all-sources"

  val RoundingRule: String =
    "HELD_OUT target = round-half-up(n x 40 / 100), computed in integers as (80n + 100) / 200 with integer division; with 40 % no exact tie can occur"

  val StrataDefinition: String =
    "stratum = task | label | source. source = rule-2 when the pairId is in the rule-2 label file, else 200-batch. A MATCH label of either source joins the MATCH stratum of its task (source all-sources). NON_MATCH and UNSURE keep the source apart (rule-2 NON_MATCH = hard negative)."

  val DryRunRefusal: String =
    s"split manifest status is $StatusDryRun: no held-out metric is computed from a dry-run split. The human approval record $ApprovalRecordPath is missing from this manifest; the split must first be approved by the human in that record and frozen with freeze-split-v7."

  val DryRunNote: String =
    s"DRY_RUN: not frozen. No held-out metric may be computed from this manifest; evaluate, candidate-recall and evaluate-held-out refuse it. It is frozen only by freeze-split-v7 with the human approval record $ApprovalRecordPath."

  val FrozenNote: String =
    "FROZEN: approved by the human approval record named in `freeze`. The assignments are keyed by pairId and never change; a label correction never moves a pair between splits."

  val AlgorithmDescription: String =
    "Whole-queue components; the component with the most labelled pairs (ties: smallest key) is divided, every other component is one indivisible unit, every labelled pair of the divided component is its own unit. Per restart r: greedy start in SHA-256(seed NUL order NUL r NUL unitId) order (a unit goes HELD_OUT while every stratum it holds stays at or below its target), then simulated annealing with count-preserving moves (same-stratum swaps inside the divided component; whole-component flips compensated by divided-component pairs of the same strata). Cost (lexicographic): per-stratum deviation, then shared group keys, then HELD_OUT pairs carrying a shared key. Best restart: lowest cost, then lowest r. Heuristic: no optimality claim."

  val TradeOff: String =
    "The giant component had to be divided: it holds most of the labelled pairs and every identity hard negative, so no split that keeps whole components together can give a stratified 40 % HELD_OUT set. Dividing it lets some entities and works (the shared group keys listed here) appear on both sides. The search minimises their number, but it cannot remove them. Held-out metrics will therefore be reported twice: on all HELD_OUT pairs, and on the leak-free subset (HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair)."

  /** One labelled pair with its stratum and grouping. */
  final case class Labelled(
      pairId: String,
      task: Task,
      label: LabelValue,
      source: String,
      stratum: String,
      groupKeys: Vector[String],
      componentKey: String
  )

  final case class InputFile(path: String, sha256: String)
  final case class InputFiles(queue: InputFile, labels: InputFile, rule2Labels: InputFile)

  final case class RestartResult(restart: Int, deviation: Int, sharedKeys: Int, touching: Int)

  final case class Plan(
      pairs: Vector[Labelled],
      split: Map[String, Split],
      dividedComponent: Option[String],
      restarts: Vector[RestartResult],
      bestRestart: Int
  ) {
    def assignments: Vector[Assignment] =
      pairs.map(p =>
        Assignment(p.pairId, p.task, split(p.pairId), p.componentKey, p.groupKeys, p.label)
      )
  }

  def stratumOf(task: Task, label: LabelValue, source: String): String =
    if (label == LabelValue.MATCH) s"$task|MATCH|$SourceAll" else s"$task|$label|$source"

  def target(n: Int): Int = (2 * HeldOutPercent * n + 100) / 200

  def keyKind(k: String): String = k.takeWhile(_ != ':') match {
    case "work"                        => "work"
    case "orcid" | "oaauthor" | "name" => "entity"
    case other                         => other
  }

  /** Joins labels, queue and the rule-2 source file. Refuses (Left) when a rule-2 pairId is not a
    * label, carries a different label value, or there is no decisive label.
    */
  def labelled(
      labels: Vector[Label],
      queue: Vector[QueueEntry],
      rule2: Vector[Label]
  ): Either[String, Vector[Labelled]] = {
    val byLabel = labels.map(l => l.pairId -> l).toMap
    val missing = rule2.filterNot(r => byLabel.contains(r.pairId)).map(_.pairId).sorted
    val differ =
      rule2.filter(r => byLabel.get(r.pairId).exists(_.value != r.value)).map(_.pairId).sorted
    val byQueue = queue.map(e => e.pairId -> e).toMap
    if (missing.nonEmpty)
      Left(
        s"${missing.size} rule-2 pairId(s) are not in the label file (first: ${missing.take(5).mkString(", ")}); the source of a label must come from a recorded file"
      )
    else if (differ.nonEmpty)
      Left(
        s"${differ.size} rule-2 pairId(s) carry a different label in the label file (first: ${differ.take(5).mkString(", ")})"
      )
    else if (!labels.exists(_.value != LabelValue.UNSURE))
      Left("the label file has no decisive (MATCH / NON_MATCH) label; refusing to split")
    else {
      val r2 = rule2.map(_.pairId).toSet
      val comp = Components.of(queue.map(e => e.pairId -> e.groupKeys))
      Right(
        labels
          .filter(l => byQueue.contains(l.pairId))
          .sortBy(_.pairId)
          .map { l =>
            val src = if (r2.contains(l.pairId)) SourceRule2 else Source200
            Labelled(
              l.pairId,
              l.task,
              l.value,
              src,
              stratumOf(l.task, l.value, src),
              byQueue(l.pairId).groupKeys,
              comp(l.pairId)
            )
          }
      )
    }
  }

  private def sha256Bytes(parts: String*): Array[Byte] =
    MessageDigest
      .getInstance("SHA-256")
      .digest(parts.mkString("\u0000").getBytes(StandardCharsets.UTF_8))

  private def hex(b: Array[Byte]): String = org.scholarchain.core.Hashing.hex(b)

  private def seedLong(parts: String*): Long = {
    val d = sha256Bytes(parts*)
    var n = 0L
    var i = 0
    while (i < 8) { n = (n << 8) | (d(i) & 0xffL); i += 1 }
    n
  }

  /** The divided component: most labelled pairs, ties broken by the smallest component key. */
  def dividedComponentOf(pairs: Vector[Labelled]): Option[String] =
    pairs
      .groupBy(_.componentKey)
      .toVector
      .map((k, v) => (k, v.size))
      .sortBy((k, n) => (-n, k))
      .headOption
      .map(_._1)

  /** Runs the search. `restarts` and `steps` default to the design values (tests may pass smaller
    * ones; a manifest always records, and `verify` always requires, the design values).
    */
  def assign(
      pairs: Vector[Labelled],
      seed: String = Seed,
      restarts: Int = Restarts,
      steps: Int = StepsPerRestart
  ): Plan = {
    val ps = pairs.sortBy(_.pairId)
    val n = ps.size
    val strata = ps.map(_.stratum).distinct.sorted
    val sIdx = strata.zipWithIndex.toMap
    val stratumOfPair = ps.map(p => sIdx(p.stratum)).toArray
    val tgt = strata.map(s => target(ps.count(_.stratum == s))).toArray
    val keys = ps.flatMap(_.groupKeys).distinct.sorted
    val kIdx = keys.zipWithIndex.toMap
    val pairKeys: Array[Array[Int]] = ps.map(_.groupKeys.distinct.map(kIdx).toArray).toArray
    val keyPairsB = Array.fill(keys.size)(mutable.ArrayBuffer.empty[Int])
    pairKeys.zipWithIndex.foreach((ks, p) => ks.foreach(k => keyPairsB(k) += p))
    val keyPairs = keyPairsB.map(_.toArray)
    val divided = dividedComponentOf(ps)
    val isDivided = ps.map(p => divided.contains(p.componentKey)).toArray
    // units sorted by id: whole components by component key, divided pairs by pair id
    val units: Vector[(String, Array[Int])] =
      (ps.indices
        .filterNot(isDivided)
        .groupBy(i => ps(i).componentKey)
        .toVector
        .map((k, is) => ("component:" + k, is.toArray.sorted)) ++
        ps.indices.filter(isDivided).map(i => ("pair:" + ps(i).pairId, Array(i)))).sortBy(_._1)
    val wholeUnits = units.filter(_._1.startsWith("component:")).map(_._2).toArray
    val unitNeed: Array[Array[(Int, Int)]] = wholeUnits.map(u =>
      u.groupBy(stratumOfPair(_)).toVector.map((s, xs) => (s, xs.length)).sortBy(_._1).toArray
    )
    val w: Long = n.toLong + 1

    def one(r: Int): (Array[Int], RestartResult) = {
      val side = new Array[Int](n)
      val ho = new Array[Int](strata.size)
      val order = units.sortBy(u => (hex(sha256Bytes(seed, "order", r.toString, u._1)), u._1))
      order.foreach { (_, members) =>
        val need = members.groupBy(stratumOfPair(_)).map((s, xs) => s -> xs.length)
        if (need.forall((s, c) => ho(s) + c <= tgt(s))) {
          members.foreach(side(_) = 1)
          need.foreach((s, c) => ho(s) += c)
        }
      }
      val deviation = strata.indices.map(s => math.abs(ho(s) - tgt(s))).sum
      val kc0 = new Array[Int](keys.size)
      val kc1 = new Array[Int](keys.size)
      for (p <- 0 until n; k <- pairKeys(p)) if (side(p) == 0) kc0(k) += 1 else kc1(k) += 1
      def shared(k: Int) = kc0(k) > 0 && kc1(k) > 0
      def touching(p: Int) = side(p) == 1 && pairKeys(p).exists(shared)
      def fullCost: Long =
        keys.indices.count(shared).toLong * w + (0 until n).count(touching).toLong
      val keyMark = new Array[Int](keys.size)
      val pairMark = new Array[Int](n)
      var gen = 0
      def local(mv: Array[Int]): Long = {
        gen += 1
        var s = 0L
        var l = 0L
        mv.foreach { p =>
          pairKeys(p).foreach { k =>
            if (keyMark(k) != gen) {
              keyMark(k) = gen
              if (shared(k)) s += 1
              keyPairs(k).foreach { q =>
                if (pairMark(q) != gen) {
                  pairMark(q) = gen
                  if (touching(q)) l += 1
                }
              }
            }
          }
        }
        s * w + l
      }
      def flip(mv: Array[Int]): Unit = mv.foreach { p =>
        val o = side(p)
        side(p) = 1 - o
        pairKeys(p).foreach { k =>
          if (o == 0) { kc0(k) -= 1; kc1(k) += 1 }
          else { kc1(k) -= 1; kc0(k) += 1 }
        }
      }
      // pools of divided-component pairs per stratum and side, in pair order
      val pools = Array.fill(strata.size, 2)(mutable.ArrayBuffer.empty[Int])
      (0 until n).filter(isDivided).foreach(p => pools(stratumOfPair(p))(side(p)) += p)
      val rng = new java.util.Random(seedLong(seed, "anneal", r.toString))
      val t0 = 2.0 * w
      val t1 = 0.05 * w
      var cur = fullCost
      var best = cur
      var bestSide = side.clone()
      def accept(d: Long, t: Double): Boolean =
        d <= 0 || rng.nextDouble() < StrictMath.exp(-d.toDouble / t)
      var i = 0
      while (i < steps) {
        val t = t0 * StrictMath.pow(t1 / t0, i.toDouble / steps)
        if (wholeUnits.nonEmpty && rng.nextDouble() < WholeUnitMoveProbability) {
          val u = rng.nextInt(wholeUnits.length)
          val members = wholeUnits(u)
          val o = side(members.head)
          val picked = mutable.ArrayBuffer.empty[(Int, Int)] // (stratum, pair)
          var ok = true
          unitNeed(u).foreach { (s, c) =>
            if (ok) {
              val pool = pools(s)(1 - o)
              if (pool.size < c) ok = false
              else {
                val chosen = mutable.LinkedHashSet.empty[Int]
                while (chosen.size < c) chosen += rng.nextInt(pool.size)
                chosen.foreach(j => picked += ((s, pool(j))))
              }
            }
          }
          if (ok) {
            val mv = members ++ picked.map(_._2)
            val before = local(mv)
            flip(mv)
            val d = local(mv) - before
            if (accept(d, t)) {
              picked.foreach { (s, p) =>
                pools(s)(1 - o) -= p
                pools(s)(o) += p
              }
              cur += d
              if (cur < best) { best = cur; bestSide = side.clone() }
            } else flip(mv)
          }
        } else {
          val weights = strata.indices.map(s => pools(s)(0).size.toLong * pools(s)(1).size)
          val total = weights.sum
          if (total > 0) {
            var x = Math.floorMod(rng.nextLong(), total)
            var s = 0
            while (x >= weights(s)) { x -= weights(s); s += 1 }
            val a = rng.nextInt(pools(s)(0).size)
            val b = rng.nextInt(pools(s)(1).size)
            val pa = pools(s)(0)(a)
            val pb = pools(s)(1)(b)
            val mv = Array(pa, pb)
            val before = local(mv)
            flip(mv)
            val d = local(mv) - before
            if (accept(d, t)) {
              pools(s)(0)(a) = pb
              pools(s)(1)(b) = pa
              cur += d
              if (cur < best) { best = cur; bestSide = side.clone() }
            } else flip(mv)
          }
        }
        i += 1
      }
      (bestSide, RestartResult(r, deviation, (best / w).toInt, (best % w).toInt))
    }

    val results = (0 until math.max(1, restarts)).map(one).toVector
    val (bestSide, bestRes) =
      results.minBy((_, rr) => (rr.deviation, rr.sharedKeys, rr.touching, rr.restart))
    Plan(
      ps,
      ps.indices
        .map(i => ps(i).pairId -> (if (bestSide(i) == 1) Split.HELD_OUT else Split.CALIBRATION))
        .toMap,
      divided,
      results.map(_._2),
      bestRes.restart
    )
  }

  // ---- derived views ---------------------------------------------------------------------------

  final case class SharedKey(key: String, kind: String, calibrationPairs: Int, heldOutPairs: Int)

  /** Group keys carried by at least one CALIBRATION and one HELD_OUT labelled pair, sorted. */
  def sharedKeys(assignments: Seq[Assignment]): Vector[SharedKey] = {
    val c = mutable.Map.empty[String, Array[Int]]
    assignments.foreach { a =>
      a.groupKeys.distinct.foreach { k =>
        val x = c.getOrElseUpdate(k, Array(0, 0))
        if (a.split == Split.CALIBRATION) x(0) += 1 else x(1) += 1
      }
    }
    c.toVector.sortBy(_._1).collect {
      case (k, x) if x(0) > 0 && x(1) > 0 => SharedKey(k, keyKind(k), x(0), x(1))
    }
  }

  /** HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair. */
  def leakFree(assignments: Seq[Assignment]): Set[String] = {
    val calKeys = assignments.filter(_.split == Split.CALIBRATION).flatMap(_.groupKeys).toSet
    assignments
      .filter(a => a.split == Split.HELD_OUT && !a.groupKeys.exists(calKeys.contains))
      .map(_.pairId)
      .toSet
  }

  /** The /7 leakage check over finished assignments. Empty means no refused leak. The divided
    * component may share keys between the splits (they are listed in the manifest); everything else
    * is refused as in /5-/6: a pair assigned twice, a component key that is not the queue's, a
    * whole component in both splits, a key shared outside the divided component, and a duplicate or
    * swapped-orientation pair in both splits (also inside the divided component).
    */
  def leakage(
      assignments: Seq[Assignment],
      queue: Seq[QueueEntry],
      dividedComponent: Option[String]
  ): Vector[String] = {
    val problems = Vector.newBuilder[String]
    assignments.groupBy(_.pairId).toVector.sortBy(_._1).foreach { (id, as) =>
      if (as.size > 1) problems += s"pair $id assigned more than once"
    }
    val queueComp = Components.of(queue.map(e => e.pairId -> e.groupKeys))
    val compSplits = mutable.Map.empty[String, mutable.Set[Split]]
    assignments.foreach { a =>
      queueComp.get(a.pairId) match {
        case None    => problems += s"pair ${a.pairId} is not in the queue"
        case Some(k) =>
          if (a.componentKey != k)
            problems += s"pair ${a.pairId} carries component key '${a.componentKey}' but the queue gives '$k'"
          compSplits.getOrElseUpdate(k, mutable.Set.empty) += a.split
      }
    }
    compSplits.toVector.sortBy(_._1).foreach { (k, ss) =>
      if (ss.size > 1 && !dividedComponent.contains(k))
        problems += s"leak: queue component '$k' (not the divided component) has pairs in both CALIBRATION and HELD_OUT"
    }
    val keyComp: Map[String, String] =
      queue.flatMap(e => e.groupKeys.map(_ -> queueComp(e.pairId))).toMap
    sharedKeys(assignments).foreach { s =>
      if (!keyComp.get(s.key).exists(dividedComponent.contains))
        problems += s"leak: ${s.kind} key '${s.key}' appears in both CALIBRATION and HELD_OUT outside the divided component"
    }
    val byId = queue.map(e => e.pairId -> e).toMap
    val sideKey = mutable.Map.empty[(Task, String, String), mutable.Set[Split]]
    assignments.foreach { a =>
      byId.get(a.pairId).foreach { e =>
        val k = (
          e.task,
          if (e.refA <= e.refB) e.refA else e.refB,
          if (e.refA <= e.refB) e.refB else e.refA
        )
        sideKey.getOrElseUpdate(k, mutable.Set.empty) += a.split
      }
    }
    sideKey.toVector.sortBy(x => (x._1._1.toString, x._1._2, x._1._3)).foreach { (k, ss) =>
      if (ss.size > 1) problems += s"leak: duplicate pair ${k._2} / ${k._3} in both splits"
    }
    problems.result()
  }

  // ---- manifest --------------------------------------------------------------------------------

  private def sha256Text(text: String): String = hex(sha256Bytes(text))
  private def num(n: Int): ujson.Value = ujson.Num(n.toDouble)

  private def fileJson(f: InputFile): ujson.Obj =
    ujson.Obj("path" -> f.path, "sha256" -> f.sha256)

  /** The DRY_RUN manifest body (without `manifestSha256`). A pure function of the plan, the
    * recorded input files and the rule-2 pair count.
    */
  def dryRunBody(plan: Plan, inputs: InputFiles, rule2Pairs: Int): ujson.Obj = {
    val as = plan.assignments
    val shared = sharedKeys(as)
    val free = leakFree(as)
    val byStratum = plan.pairs.groupBy(_.stratum).toVector.sortBy(_._1)
    val strataRows = byStratum.map { (s, ps) =>
      val achieved = ps.count(p => plan.split(p.pairId) == Split.HELD_OUT)
      val t = target(ps.size)
      ujson.Obj(
        "stratum" -> s,
        "task" -> ps.head.task.toString,
        "label" -> ps.head.label.toString,
        "source" -> s.split('|')(2),
        "sourceBreakdown" -> ujson.Obj(
          Source200 -> num(ps.count(_.source == Source200)),
          SourceRule2 -> num(ps.count(_.source == SourceRule2))
        ),
        "total" -> num(ps.size),
        "inDividedComponent" -> num(ps.count(p => plan.dividedComponent.contains(p.componentKey))),
        "target" -> num(t),
        "achieved" -> num(achieved),
        "calibration" -> num(ps.size - achieved),
        "difference" -> num(achieved - t),
        "withinTolerance" -> ujson.Bool(math.abs(achieved - t) <= 1),
        "leakFreeHeldOut" -> num(ps.count(p => free.contains(p.pairId)))
      ): ujson.Value
    }
    val counts = for {
      t <- Task.values.toVector
      sp <- Split.values.toVector
    } yield {
      val in = as.filter(a => a.task == t && a.split == sp)
      ujson.Obj(
        "task" -> t.toString,
        "split" -> sp.toString,
        "pairs" -> num(in.size),
        "MATCH" -> num(in.count(_.label == LabelValue.MATCH)),
        "NON_MATCH" -> num(in.count(_.label == LabelValue.NON_MATCH)),
        "UNSURE" -> num(in.count(_.label == LabelValue.UNSURE)),
        "leakFree" -> num(in.count(a => free.contains(a.pairId)))
      ): ujson.Value
    }
    val dividedPairs = as.filter(a => plan.dividedComponent.contains(a.componentKey))
    val whole = as.filterNot(a => plan.dividedComponent.contains(a.componentKey))
    val wholeComps = whole.groupBy(_.componentKey)
    val heldOut = as.filter(_.split == Split.HELD_OUT)
    val leakFreeByTask = Task.values.toVector.map { t =>
      ujson.Obj(
        "task" -> t.toString,
        "heldOut" -> num(heldOut.count(_.task == t)),
        "leakFree" -> num(heldOut.count(a => a.task == t && free.contains(a.pairId)))
      ): ujson.Value
    }
    val leakFreeByStratum = byStratum.map { (s, ps) =>
      ujson.Obj(
        "stratum" -> s,
        "heldOut" -> num(ps.count(p => plan.split(p.pairId) == Split.HELD_OUT)),
        "leakFree" -> num(ps.count(p => free.contains(p.pairId)))
      ): ujson.Value
    }
    val rows = plan.pairs.map { p =>
      ujson.Obj(
        "pairId" -> p.pairId,
        "task" -> p.task.toString,
        "split" -> plan.split(p.pairId).toString,
        "label" -> p.label.toString,
        "source" -> p.source,
        "stratum" -> p.stratum,
        "componentKey" -> p.componentKey,
        "leakFree" -> ujson.Bool(free.contains(p.pairId))
      ): ujson.Value
    }
    ujson.Obj(
      "splitSchemaVersion" -> SchemaVersion,
      "splitVersion" -> Version,
      "status" -> StatusDryRun,
      "statusNote" -> DryRunNote,
      "seed" -> Seed,
      "heldOutPercent" -> num(HeldOutPercent),
      "calibrationPercent" -> num(100 - HeldOutPercent),
      "roundingRule" -> RoundingRule,
      "acceptanceTolerance" -> "each stratum's HELD_OUT count equals its target or differs by at most 1",
      "algorithm" -> Algorithm,
      "algorithmDescription" -> AlgorithmDescription,
      "searchParameters" -> ujson.Obj(
        "restarts" -> num(Restarts),
        "stepsPerRestart" -> num(StepsPerRestart),
        "wholeUnitMoveProbability" -> ujson.Num(WholeUnitMoveProbability),
        "temperature" -> "T falls geometrically from 2.0 x W to 0.05 x W over the steps (StrictMath.pow); W = labelled pairs + 1",
        "cost" -> "lexicographic (per-stratum deviation, shared group keys, HELD_OUT pairs carrying a shared key); annealing scalar = sharedKeys x W + heldOutPairsCarryingASharedKey",
        "random" -> "java.util.Random seeded by the first 8 bytes of SHA-256(seed NUL anneal NUL r); unit order by SHA-256(seed NUL order NUL r NUL unitId)"
      ),
      "inputs" -> ujson.Obj(
        "queue" -> fileJson(inputs.queue),
        "labels" -> fileJson(inputs.labels),
        "rule2Labels" -> fileJson(inputs.rule2Labels)
          .tap(_.value.update("pairs", num(rule2Pairs)))
          .tap(
            _.value.update(
              "use",
              "source of the rule-2 strata (its pairIds); its labels must equal the label file's"
            )
          )
      ),
      "queueSha256" -> inputs.queue.sha256,
      "labelsSha256" -> inputs.labels.sha256,
      "rule2LabelsSha256" -> inputs.rule2Labels.sha256,
      "labelValidatorVersion" -> LabelFile.ValidatorVersion,
      "strataDefinition" -> StrataDefinition,
      "labelledPairs" -> num(as.size),
      "heldOutPairs" -> num(heldOut.size),
      "calibrationPairs" -> num(as.size - heldOut.size),
      "countsByTaskAndSplit" -> ujson.Arr(counts*),
      "strata" -> ujson.Arr(strataRows*),
      "dividedComponent" -> ujson.Obj(
        "rule" -> "the whole-queue component with the most labelled pairs; ties: the smallest component key",
        "componentKey" -> plan.dividedComponent.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "labelledPairs" -> num(dividedPairs.size),
        "heldOut" -> num(dividedPairs.count(_.split == Split.HELD_OUT)),
        "calibration" -> num(dividedPairs.count(_.split == Split.CALIBRATION))
      ),
      "wholeComponents" -> ujson.Obj(
        "components" -> num(wholeComps.size),
        "labelledPairs" -> num(whole.size),
        "heldOutComponents" -> num(wholeComps.count(_._2.head.split == Split.HELD_OUT)),
        "heldOutPairs" -> num(whole.count(_.split == Split.HELD_OUT))
      ),
      "sharedGroupKeyCount" -> num(shared.size),
      "sharedEntityKeyCount" -> num(shared.count(_.kind == "entity")),
      "sharedWorkKeyCount" -> num(shared.count(_.kind == "work")),
      "sharedGroupKeys" -> ujson.Arr(shared.map { s =>
        ujson.Obj(
          "key" -> s.key,
          "kind" -> s.kind,
          "calibrationPairs" -> num(s.calibrationPairs),
          "heldOutPairs" -> num(s.heldOutPairs)
        ): ujson.Value
      }*),
      "leakFree" -> ujson.Obj(
        "definition" -> "HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair",
        "heldOutPairs" -> num(heldOut.size),
        "leakFreePairs" -> num(free.size),
        "byTask" -> ujson.Arr(leakFreeByTask*),
        "byStratum" -> ujson.Arr(leakFreeByStratum*),
        "pairIds" -> ujson.Arr(free.toVector.sorted.map(x => ujson.Str(x): ujson.Value)*)
      ),
      "tradeOff" -> TradeOff,
      "search" -> ujson.Obj(
        "bestRestart" -> num(plan.bestRestart),
        "perRestart" -> ujson.Arr(plan.restarts.map { r =>
          ujson.Obj(
            "restart" -> num(r.restart),
            "deviation" -> num(r.deviation),
            "sharedKeys" -> num(r.sharedKeys),
            "heldOutPairsCarryingSharedKey" -> num(r.touching)
          ): ujson.Value
        }*)
      ),
      "assignments" -> ujson.Arr(rows*)
    )
  }

  extension [A](a: A) private def tap(f: A => Unit): A = { f(a); a }

  /** Adds `manifestSha256` (SHA-256 of the compact body without that field) at the end. */
  def withHash(body: ujson.Obj): ujson.Obj = {
    val clean = ujson.Obj.from(body.value.toSeq.filterNot(_._1 == "manifestSha256"))
    ujson.Obj.from(
      clean.value.toSeq :+ ("manifestSha256" -> ujson.Str(sha256Text(ujson.write(clean))))
    )
  }

  def render(manifest: ujson.Obj): String = ujson.write(manifest, indent = 2) + "\n"

  val FreezeRule: String =
    s"frozen only by freeze-split-v7 from a verified DRY_RUN manifest whose file bytes are the regenerated dry run, and the canonical human approval record $ApprovalRecordPath (repository-relative, a regular file, no symbolic link below the repository root) that holds the line '$ApprovalLinePrefix <the approved dry-run manifestSha256>'; the repository root is anchored (production: derived from the code location, holding .git, CLAUDE.md and docs/agents.md, with the code location relative to it under ${ApprovalRoot.ProductionCodePrefix}) and recorded by its anchor kind and that relative code location, never by an absolute path; verification re-checks the record's path, its sha256, that line and the anchor kind"

  /** The frozen manifest text: the dry-run body with status FROZEN and a `freeze` record that binds
    * the approval record (path and sha256), the dry-run manifest file (sha256), the dry-run
    * `manifestSha256` the record approves (`approvedManifestSha256`), the anchor kind of the root
    * the record was loaded from (`repositoryRootAnchor`; P13B-A3a, review round 2 finding 2) and
    * the module's code location relative to that root (`codeLocationRelativeToRoot`; P13B-A3c,
    * human decision H2: no absolute path is recorded). `dryRun` carries its `manifestSha256`.
    */
  def frozenFromDryRun(
      dryRun: ujson.Obj,
      dryRunFileSha256: String,
      approvalRecordPath: String,
      approvalRecordSha256: String,
      codeLocationRelativeToRoot: String,
      repositoryRootAnchor: String
  ): ujson.Obj = {
    val approved = dryRun.value.get("manifestSha256").flatMap(_.strOpt).getOrElse("")
    val fields = dryRun.value.toSeq.filterNot(_._1 == "manifestSha256").flatMap {
      case ("status", _)     => Seq("status" -> (ujson.Str(StatusFrozen): ujson.Value))
      case ("statusNote", _) =>
        Seq(
          "statusNote" -> (ujson.Str(FrozenNote): ujson.Value),
          "freeze" -> (ujson.Obj(
            "approvalRecordPath" -> approvalRecordPath,
            "approvalRecordSha256" -> approvalRecordSha256,
            "dryRunManifestSha256" -> dryRunFileSha256,
            "approvedManifestSha256" -> approved,
            "repositoryRootAnchor" -> repositoryRootAnchor,
            "codeLocationRelativeToRoot" -> codeLocationRelativeToRoot,
            "rule" -> FreezeRule
          ): ujson.Value)
        )
      case other => Seq(other)
    }
    withHash(ujson.Obj.from(fields))
  }

  // ---- the human approval record ---------------------------------------------------------------

  private val ApprovalLine = """APPROVED dry-run manifestSha256: ([0-9a-f]{64})\s*""".r

  /** The approval lines of a record's text: every line that starts with [[ApprovalLinePrefix]]
    * (lines split on LF; a trailing CR is trailing whitespace). Right(hash) for a line in the exact
    * form, Left(line) for any other line that starts with the prefix.
    */
  def approvalLines(text: String): Vector[Either[String, String]] =
    text
      .split("\n", -1)
      .toVector
      .filter(_.startsWith(ApprovalLinePrefix))
      .map {
        case ApprovalLine(h) => Right(h)
        case other           => Left(other)
      }

  /** Why `text` does not approve `manifestSha256` (None when it does): it must hold at least one
    * approval line in the exact form naming that hash, and no approval line that is malformed or
    * names another hash.
    */
  def approvalProblem(text: String, manifestSha256: String): Option[String] = {
    val ls = approvalLines(text)
    val line = s"'$ApprovalLinePrefix $manifestSha256'"
    if (!manifestSha256.matches("[0-9a-f]{64}"))
      Some(s"the approved dry-run manifestSha256 '$manifestSha256' is not 64 lower-case hex digits")
    else if (ls.isEmpty)
      Some(
        s"the approval record has no line $line (the hash elsewhere in the text is not an approval)"
      )
    else if (ls.exists(_.isLeft))
      Some(
        s"the approval record has an approval line that is not exactly '$ApprovalLinePrefix <64 lower-case hex>': ${ls.collect { case Left(l) => l.take(120) }.mkString(" | ")}"
      )
    else if (ls.exists(_ != Right(manifestSha256)))
      Some(
        s"the approval record has an approval line for another dry run (${ls
            .collect { case Right(h) if h != manifestSha256 => h }
            .distinct
            .mkString(", ")}); it must approve only $manifestSha256 with the line $line"
      )
    else None
  }

  /** The directory an approval record is resolved against (P13B-A3a, review round 2 finding 2).
    * Built only by [[ApprovalRoot.production]] (the anchored real repository root) or by
    * [[ApprovalRoot.forTests]] (a TEST-ONLY temporary directory). `path` is the absolute,
    * normalized path the record path, the recorded input and output paths and the provenance chain
    * are resolved against (P13B-A3c, review round 4 finding 3); `real` is its resolved real path,
    * used only in memory (never recorded or printed: human decision H2); `anchor` is
    * [[ApprovalRoot.ProductionAnchor]] or [[ApprovalRoot.TestAnchor]]; `codeLocation` is the
    * module's compiled-code location relative to the root, `/`-separated (production: under
    * [[ApprovalRoot.ProductionCodePrefix]]; TEST-ONLY: [[ApprovalRoot.TestCodeLocation]]), the
    * value recorded in `freeze.codeLocationRelativeToRoot` and in the held-out report.
    */
  final class ApprovalRoot private[StratifiedSplit] (
      val path: java.nio.file.Path,
      val real: String,
      val anchor: String,
      val codeLocation: String
  )

  object ApprovalRoot {
    val ProductionAnchor = "production"
    val TestAnchor = "TEST-ONLY temporary root"

    /** Files that mark the real repository root, beside `build.sbt`. */
    val Markers: Vector[String] = Vector(".git", "CLAUDE.md", "docs/agents.md")

    /** P13B-A3c (human decision H2, review round 4 findings 2 and 6): the production root is
      * accepted only when the module's code location, relative to it, lies under this prefix.
      * Measured on 2026-11-17 (P13B-A3e, review round 5b finding 1) with `check-split-v7` of the
      * dry run of record and `--approval-record`, launched as `sbt -batch "<BgCopyOff>"
      * "entityResolution/runMain ..."`: the module jar
      * `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar`
      * (the name follows the Scala and project versions). The forked test classpath uses the
      * classes directory `modules/entity-resolution/target/scala-3.3.9/classes` instead. A simple
      * shadow root made of marker files inside the module (for example under
      * `modules/entity-resolution/target/`) gives a relative location without this prefix (such as
      * `scala-3.3.9/<jar>` or `scala-3.3.9/classes`) and is refused. The prefix rule does NOT close
      * a constructed shadow root with a relocated target (review round 5b finding 2): marker files
      * and a fake record under a directory D, and the module code placed at
      * `D/modules/entity-resolution/...` with the JVM started inside D, give the same relative
      * location as the real root. That residual rests on `freeze.approvalRecordSha256` (a fake
      * record has another sha256 unless it is byte-identical to the human's) and on
      * `check-split-v7 --approval-record` run from the real root, which refuses such a manifest.
      */
    val ProductionCodePrefix = "modules/entity-resolution/"

    /** The recorded code location of a TEST-ONLY root: the code never lies under a temporary
      * directory, and no absolute path is recorded.
      */
    val TestCodeLocation = "none (TEST-ONLY temporary root: the code does not lie under it)"

    private def realOf(p: java.nio.file.Path): String =
      scala.util.Try(p.toRealPath().toString).getOrElse(p.toAbsolutePath.normalize.toString)

    /** `p` relative to `root`, `/`-separated (`p` must lie under `root`). */
    private def relText(root: java.nio.file.Path, p: java.nio.file.Path): String = {
      val rel = root.relativize(p)
      (0 until rel.getNameCount).map(rel.getName(_).toString).filter(_.nonEmpty).mkString("/")
    }

    /** The sbt option that keeps `run` / `runMain` on the module's own jar under
      * `modules/entity-resolution/target/` (measured, P13B-A3e: not the classes directory). By
      * default sbt copies the classpath of a background job to `target/bg-jobs/...` at the build
      * root, so the code location relative to the root is not under [[ProductionCodePrefix]] and
      * the root is refused; the command line `sbt -batch "<BgCopyOff>" "entityResolution/runMain
      * ..."` avoids the copy (P13B-A3c).
      */
    val BgCopyOff = "set ThisBuild / bgCopyClasspath := false"

    /** The production anchoring of a code location `loc` (P13B-A3c, human decision H2 and review
      * round 4 finding 2; option "refuse", not "outermost marked ancestor"): the root found by
      * [[anchor]] (the FIRST ancestor holding `build.sbt`, which must hold the markers) and the
      * code location relative to it, which must lie under [[ProductionCodePrefix]]; otherwise
      * refused. Returns the root and the relative location only (it builds no [[ApprovalRoot]]).
      * Never throws.
      */
    private[review] def productionAnchorOf(
        loc: java.nio.file.Path
    ): Either[String, (java.nio.file.Path, String)] =
      scala.util
        .Try(loc.toAbsolutePath.normalize)
        .toOption
        .toRight("the code source location of the split tool is not a valid path")
        .flatMap(l =>
          anchor(l).flatMap { r =>
            val rel = relText(r, l)
            val hint =
              if (rel.startsWith("target/bg-jobs/"))
                s"; this is sbt's background-job copy of the classpath: run the command as sbt -batch \"$BgCopyOff\" \"entityResolution/runMain ...\""
              else
                " (a shadow root inside the module is refused)"
            Either.cond(
              rel.startsWith(ProductionCodePrefix) && rel.length > ProductionCodePrefix.length,
              (r, rel),
              s"the module's code location relative to the anchored repository root is '$rel', not under $ProductionCodePrefix, so no approval record is resolved against that root$hint"
            )
          }
        )

    /** The repository root at or above `start`: the first ancestor directory that holds a
      * `build.sbt` file must also hold `.git` (a directory, or a file in a worktree) and the
      * regular files `CLAUDE.md` and `docs/agents.md`; otherwise it is refused (a directory that
      * holds only `build.sbt` and a record is not the repository). Links are not followed for the
      * markers. Never throws.
      */
    def anchor(start: java.nio.file.Path): Either[String, java.nio.file.Path] =
      scala.util
        .Try {
          import java.nio.file.{Files, LinkOption}
          val nf = LinkOption.NOFOLLOW_LINKS
          val s = start.toAbsolutePath.normalize
          Iterator
            .iterate(Option(s))(_.flatMap(p => Option(p.getParent)))
            .takeWhile(_.isDefined)
            .flatten
            .find(p => Files.isRegularFile(p.resolve("build.sbt"), nf)) match {
            case None =>
              Left(s"no directory at or above $s holds build.sbt: the repository root is unknown")
            case Some(r) =>
              val missing = Markers.filterNot { m =>
                if (m == ".git") Files.exists(r.resolve(m), nf)
                else Files.isRegularFile(r.resolve(m), nf)
              }
              if (missing.nonEmpty)
                Left(
                  s"$r holds build.sbt but not ${missing.mkString(", ")}: it is not the repository root, so no approval record is resolved against it"
                )
              else Right(r)
          }
        }
        .fold(
          e => Left(s"cannot anchor the repository root: ${e.getClass.getSimpleName}"),
          identity
        )

    /** The production root: anchored from the code source location of this module (the compiled
      * classes or jar of entity-resolution live inside the repository), never from the working
      * directory and never from a flag; the code location relative to it must lie under
      * [[ProductionCodePrefix]] ([[productionAnchorOf]], P13B-A3c).
      */
    lazy val production: Either[String, ApprovalRoot] =
      scala.util
        .Try(
          Option(classOf[ApprovalRoot].getProtectionDomain.getCodeSource)
            .flatMap(cs => Option(cs.getLocation))
            .map(u => java.nio.file.Paths.get(u.toURI))
        )
        .toOption
        .flatten
        .toRight(
          "the code source location of the split tool is unknown: the repository root cannot be anchored"
        )
        .flatMap(productionAnchorOf)
        .map((r, rel) => new ApprovalRoot(r, realOf(r), ProductionAnchor, rel))

    /** A TEST-ONLY root (tests only): an existing directory whose real path lies under the real
      * path of `java.io.tmpdir` and that is not the production root. A root inside the repository
      * (for example under `target/`) is refused, and a manifest frozen against a TEST-ONLY root
      * records that anchor, so it never verifies against the production root.
      */
    private[review] def forTests(dir: java.nio.file.Path): Either[String, ApprovalRoot] =
      scala.util
        .Try {
          val tmp = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir")).toRealPath()
          val real = dir.toRealPath()
          val prod = production.toOption.map(r => java.nio.file.Paths.get(r.real))
          if (!real.startsWith(tmp) || real == tmp)
            Left(
              s"a TEST-ONLY approval root must be a directory under java.io.tmpdir ($tmp); $real is not"
            )
          else if (prod.exists(p => real.startsWith(p) || p.startsWith(real)))
            Left(s"a TEST-ONLY approval root may not hold or lie inside the repository ($real)")
          else
            Right(
              new ApprovalRoot(
                dir.toAbsolutePath.normalize,
                real.toString,
                TestAnchor,
                TestCodeLocation
              )
            )
        }
        .fold(
          e => Left(s"invalid TEST-ONLY approval root $dir: ${e.getClass.getSimpleName}"),
          identity
        )
  }

  /** A loaded human approval record. Built only by [[ApprovalRecord.load]], which accepts the
    * canonical repository path only; `path` is therefore always [[ApprovalRecordPath]] (or, for a
    * record loaded by `ApprovalRecord.loadAt` (P16-WO-01b), the canonical path it was given; the
    * split verification refuses any `path` other than [[ApprovalRecordPath]]). `codeLocation` and
    * `rootAnchor` are the relative code location and the anchor kind of the [[ApprovalRoot]] it was
    * loaded from (P13B-A3c, human decision H2: no absolute root path is carried).
    */
  final class ApprovalRecord private[StratifiedSplit] (
      val path: String,
      val sha256: String,
      val text: String,
      val codeLocation: String,
      val rootAnchor: String
  ) {

    /** True when the record holds the fixed approval line for `manifestSha256` and no other
      * approval line ([[approvalProblem]]).
      */
    def approves(manifestSha256: String): Boolean = approvalProblem(text, manifestSha256).isEmpty
  }

  object ApprovalRecord {

    /** Loads the approval record named by `requested` (an absolute path, or a path relative to the
      * root) from an anchored [[ApprovalRoot]]. Refused (Left) unless the normalized path, relative
      * to the root, is exactly [[ApprovalRecordPath]]; no component below the root is a symbolic
      * link; the file is a regular file (links not followed); and it has one hard link. Never
      * throws.
      */
    def load(approvalRoot: ApprovalRoot, requested: String): Either[String, ApprovalRecord] =
      loadAt(
        approvalRoot,
        requested,
        ApprovalRecordPath,
        s"the human approval record $ApprovalRecordPath does not exist; the split cannot be frozen or evaluated without it"
      )

    /** [[load]] for another canonical record path `canonicalPath` (P16-WO-01b: the evaluation
      * approval record of `HeldOutLlmEvaluation`), with the same rules; `missing` is the text of a
      * record that does not exist. The loaded record's `path` is `canonicalPath`.
      */
    private[review] def loadAt(
        approvalRoot: ApprovalRoot,
        requested: String,
        canonicalPath: String,
        missing: String
    ): Either[String, ApprovalRecord] =
      scala.util
        .Try {
          import java.nio.file.{Files, LinkOption, Paths}
          val rootN = approvalRoot.path
          val g = Paths.get(requested)
          val p = (if (g.isAbsolute) g else rootN.resolve(g)).normalize
          val canonical =
            s"only the canonical record $canonicalPath (relative to the anchored repository root) is accepted"
          if (!p.startsWith(rootN))
            Left(s"the approval record $requested is outside the repository root; $canonical")
          else {
            val rel = rootN.relativize(p)
            val relText = (0 until rel.getNameCount).map(rel.getName(_).toString).mkString("/")
            if (relText != canonicalPath)
              Left(
                s"the approval record $requested is not at the canonical path ($relText); $canonical"
              )
            else {
              val link = (1 to rel.getNameCount)
                .map(n => rootN.resolve(rel.subpath(0, n)))
                .find(Files.isSymbolicLink(_))
              if (link.nonEmpty)
                Left(
                  s"the approval record path holds a symbolic link (${link.get}); a symbolic link anywhere below the repository root is refused"
                )
              else if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS))
                Left(missing)
              else if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                Left(s"the approval record $canonicalPath is not a regular file")
              else if (
                scala.util
                  .Try(
                    Files.getAttribute(p, "unix:nlink", LinkOption.NOFOLLOW_LINKS).toString.toInt
                  )
                  .toOption
                  .exists(_ > 1)
              )
                Left(
                  s"the approval record $canonicalPath has more than one hard link; refused"
                )
              else {
                val bytes = Files.readAllBytes(p)
                Right(
                  new ApprovalRecord(
                    canonicalPath,
                    hex(MessageDigest.getInstance("SHA-256").digest(bytes)),
                    new String(bytes, StandardCharsets.UTF_8),
                    approvalRoot.codeLocation,
                    approvalRoot.anchor
                  )
                )
              }
            }
          }
        }
        .fold(
          e => Left(s"cannot read the approval record $requested: ${e.getClass.getSimpleName}"),
          identity
        )
  }

  /** A FROZEN /7 manifest that passed the FULL [[verify]] (regeneration from the queue, the label
    * file and the rule-2 label file, and the approval record checks). Built only by
    * [[verifiedFrozen]]: a calibration, correction or held-out evaluation path that takes this type
    * cannot be given a manifest that merely hashes to itself.
    */
  final class VerifiedSplit private[StratifiedSplit] (
      val manifest: ujson.Value,
      val split: Map[String, Split],
      val manifestSha256: String,
      val approvalRecordSha256: String
  )

  /** Full verification of a FROZEN manifest; a DRY_RUN, any other status or any verification
    * problem is refused (Left, the problems).
    */
  def verifiedFrozen(
      manifest: ujson.Value,
      labels: Vector[Label],
      queue: Vector[QueueEntry],
      rule2: Vector[Label],
      labelsSha256: String,
      queueSha256: String,
      rule2Sha256: String,
      approval: Option[ApprovalRecord]
  ): Either[Vector[String], VerifiedSplit] =
    strOf(manifest, "status") match {
      case Some(StatusDryRun) => Left(Vector(DryRunRefusal))
      case Some(StatusFrozen) =>
        val problems =
          verify(manifest, labels, queue, rule2, labelsSha256, queueSha256, rule2Sha256, approval)
        if (problems.nonEmpty) Left(problems)
        else
          Right(
            new VerifiedSplit(
              manifest,
              splitOf(manifest),
              manifest("manifestSha256").str,
              manifest("freeze")("approvalRecordSha256").str
            )
          )
      case other =>
        Left(
          Vector(
            s"split manifest status ${other.getOrElse("(missing)")} is not $StatusFrozen; only a FROZEN $Version manifest is accepted"
          )
        )
    }

  // ---- reading and verification ----------------------------------------------------------------

  private def strOf(v: ujson.Value, k: String): Option[String] =
    v.objOpt.flatMap(_.get(k)).flatMap(_.strOpt)

  /** Shape checks; never throws. */
  def structureProblems(m: ujson.Value): Vector[String] =
    scala.util
      .Try {
        val o = m.obj
        val out = Vector.newBuilder[String]
        if (!strOf(m, "splitVersion").contains(Version))
          out += s"split manifest splitVersion is not $Version"
        strOf(m, "status") match {
          case Some(StatusDryRun) | Some(StatusFrozen) => ()
          case other                                   =>
            out += s"split manifest status ${other.getOrElse("(missing)")} is not $StatusDryRun or $StatusFrozen"
        }
        if (strOf(m, "manifestSha256").isEmpty)
          out += "split manifest field 'manifestSha256' must be a string"
        o.get("assignments").flatMap(_.arrOpt) match {
          case None       => out += "split manifest field 'assignments' must be an array"
          case Some(rows) =>
            rows.zipWithIndex.foreach { (r, i) =>
              val bad =
                Vector("pairId", "task", "split", "label", "componentKey", "source", "stratum")
                  .filter(k => strOf(r, k).isEmpty)
              if (bad.nonEmpty)
                out += s"split manifest unreadable: assignments[$i]: ${bad.mkString(", ")} must be strings"
              else {
                if (scala.util.Try(Task.valueOf(strOf(r, "task").get)).isFailure)
                  out += s"split manifest unreadable: assignments[$i]: unknown task"
                if (scala.util.Try(Split.valueOf(strOf(r, "split").get)).isFailure)
                  out += s"split manifest unreadable: assignments[$i]: unknown split"
                if (scala.util.Try(LabelValue.valueOf(strOf(r, "label").get)).isFailure)
                  out += s"split manifest unreadable: assignments[$i]: unknown label"
              }
            }
            val dups = rows.flatMap(r => strOf(r, "pairId")).groupBy(identity).collect {
              case (k, v) if v.size > 1 => k
            }
            if (dups.nonEmpty)
              out += "split manifest has duplicated assignments for pairId(s): " + dups.toVector.sorted
                .take(5)
                .mkString(", ")
        }
        if (strOf(m, "status").contains(StatusFrozen)) {
          val f = o.get("freeze")
          for (
            k <- Vector(
              "approvalRecordPath",
              "approvalRecordSha256",
              "dryRunManifestSha256",
              "approvedManifestSha256",
              "repositoryRootAnchor",
              "codeLocationRelativeToRoot"
            )
          )
            if (f.flatMap(x => strOf(x, k)).isEmpty)
              out += s"frozen split manifest field 'freeze.$k' must be a string"
        }
        out.result()
      }
      .getOrElse(Vector("split manifest is not a JSON object"))

  /** True when `manifestSha256` matches the body. */
  def hashIntact(m: ujson.Value): Boolean =
    scala.util
      .Try {
        val body = ujson.Obj.from(m.obj.toSeq.filterNot(_._1 == "manifestSha256"))
        sha256Text(ujson.write(body)) == m("manifestSha256").str
      }
      .getOrElse(false)

  /** The recorded assignments, with group keys from the queue. Call after [[structureProblems]]. */
  def assignmentsOf(m: ujson.Value, queue: Seq[QueueEntry]): Vector[Assignment] = {
    val keys = queue.map(e => e.pairId -> e.groupKeys).toMap
    m("assignments").arr.toVector.map { r =>
      val id = r("pairId").str
      Assignment(
        id,
        Task.valueOf(r("task").str),
        Split.valueOf(r("split").str),
        r("componentKey").str,
        keys.getOrElse(id, Vector.empty),
        LabelValue.valueOf(r("label").str)
      )
    }
  }

  /** pairId -> recorded split. Call after [[structureProblems]]. */
  def splitOf(m: ujson.Value): Map[String, Split] =
    m("assignments").arr.toVector.map(r => r("pairId").str -> Split.valueOf(r("split").str)).toMap

  /** The dry-run manifest regenerated from the inputs, with the input paths recorded in `manifest`
    * (the hashes are the supplied ones). Left when the inputs cannot be split or `manifest` has no
    * readable `inputs`. Never throws.
    */
  def regenerate(
      manifest: ujson.Value,
      labels: Vector[Label],
      queue: Vector[QueueEntry],
      rule2: Vector[Label],
      labelsSha256: String,
      queueSha256: String,
      rule2Sha256: String
  ): Either[String, ujson.Obj] =
    labelled(labels, queue, rule2).left
      .map(e => s"cannot regenerate the split: $e")
      .flatMap { ps =>
        scala.util
          .Try {
            def path(k: String) = manifest("inputs")(k)("path").str
            InputFiles(
              InputFile(path("queue"), queueSha256),
              InputFile(path("labels"), labelsSha256),
              InputFile(path("rule2Labels"), rule2Sha256)
            )
          }
          .toEither
          .left
          .map(_ => "split manifest field 'inputs' is unreadable")
          .map(inputs => withHash(dryRunBody(assign(ps), inputs, rule2.size)))
      }

  /** Full verification of a /7 manifest (DRY_RUN or FROZEN) against its inputs. Regenerates the
    * dry-run body from the inputs and the recorded paths and compares every field; checks the
    * listed shared keys against the keys recomputed from the RECORDED assignments (they must be
    * equal exactly); runs [[leakage]] on the recorded assignments. For FROZEN (P13B-A1 repair,
    * review finding 1): `freeze.approvalRecordPath` must be [[ApprovalRecordPath]]; the approval
    * record (loaded by [[ApprovalRecord.load]], so canonical, regular and not linked) is REQUIRED,
    * its current sha256 must equal `freeze.approvalRecordSha256` and it must hold the fixed
    * approval line for the regenerated dry-run `manifestSha256` ([[approvalProblem]], P13B-A3a);
    * `freeze.dryRunManifestSha256` must be the sha256 of the regenerated dry-run file and
    * `freeze.approvedManifestSha256` the regenerated dry-run `manifestSha256`;
    * `freeze.repositoryRootAnchor` must be the anchor kind of the root the record was loaded from;
    * `freeze.codeLocationRelativeToRoot` must be relative and, for a production freeze, under
    * [[ApprovalRoot.ProductionCodePrefix]] (P13B-A3c; it is recorded for audit and not compared,
    * and no absolute path is recorded, so a checkout at another path still verifies). Never throws.
    */
  def verify(
      manifest: ujson.Value,
      labels: Vector[Label],
      queue: Vector[QueueEntry],
      rule2: Vector[Label],
      labelsSha256: String,
      queueSha256: String,
      rule2Sha256: String,
      approval: Option[ApprovalRecord] = None
  ): Vector[String] = {
    val shape = structureProblems(manifest)
    if (shape.nonEmpty) return shape
    scala.util
      .Try {
        val problems = Vector.newBuilder[String]
        val rec = manifest.obj
        if (!hashIntact(manifest)) problems += "manifestSha256 does not match the manifest body"
        if (!strOf(manifest, "queueSha256").contains(queueSha256))
          problems += "queue changed since the split was made"
        if (!strOf(manifest, "labelsSha256").contains(labelsSha256))
          problems += "label file changed since the split was made"
        if (!strOf(manifest, "rule2LabelsSha256").contains(rule2Sha256))
          problems += "rule-2 label file changed since the split was made"
        if (!strOf(manifest, "seed").contains(Seed))
          problems += s"split manifest seed is not the design seed '$Seed'"
        if (!strOf(manifest, "algorithm").contains(Algorithm))
          problems += s"split manifest algorithm is not '$Algorithm'"
        val recorded = assignmentsOf(manifest, queue)
        // shared keys: the listed set must equal the set recomputed from the recorded assignments
        val listed = rec
          .get("sharedGroupKeys")
          .flatMap(_.arrOpt)
          .map(_.toVector.flatMap(x => strOf(x, "key")))
          .getOrElse(Vector.empty)
          .toSet
        val again = sharedKeys(recorded).map(_.key).toSet
        if (listed != again)
          problems += s"sharedGroupKeys differs from the keys the assignments share: not listed [${(again -- listed).toVector.sorted.take(5).mkString(", ")}], listed but not shared [${(listed -- again).toVector.sorted.take(5).mkString(", ")}]"
        val divided = rec.get("dividedComponent").flatMap(x => strOf(x, "componentKey"))
        problems ++= leakage(recorded, queue, divided)
        // regeneration
        regenerate(manifest, labels, queue, rule2, labelsSha256, queueSha256, rule2Sha256) match {
          case Left(e)    => problems += e
          case Right(dry) =>
            val expected = strOf(manifest, "status") match {
              case Some(StatusFrozen) =>
                val f = rec("freeze")
                val dryFileSha = sha256Text(render(dry))
                val approved = dry("manifestSha256").str
                if (f("dryRunManifestSha256").str != dryFileSha)
                  problems += s"freeze.dryRunManifestSha256 is not the sha256 of the regenerated dry-run manifest ($dryFileSha)"
                if (f("approvedManifestSha256").str != approved)
                  problems += s"freeze.approvedManifestSha256 is not the regenerated dry-run manifestSha256 ($approved)"
                if (f("approvalRecordPath").str != ApprovalRecordPath)
                  problems += s"freeze.approvalRecordPath is '${f("approvalRecordPath").str}', not the canonical $ApprovalRecordPath"
                approval match {
                  case None =>
                    problems += s"a FROZEN manifest is verified only with its human approval record: pass --approval-record $ApprovalRecordPath"
                  case Some(a) =>
                    if (a.path != ApprovalRecordPath)
                      problems += s"the approval record ${a.path} is not the canonical $ApprovalRecordPath"
                    if (f("approvalRecordSha256").str != a.sha256)
                      problems += s"the approval record (sha256 ${a.sha256}) is not the one the split was frozen with (sha256 ${f("approvalRecordSha256").str}): it was edited after the freeze, or it is another file"
                    approvalProblem(a.text, approved).foreach(p =>
                      problems += s"the approval record does not approve the dry-run manifestSha256 $approved: $p"
                    )
                    // P13B-A3a (review round 2 finding 2): a manifest frozen against a TEST-ONLY
                    // root never verifies against the production root, and the reverse
                    if (f("repositoryRootAnchor").str != a.rootAnchor)
                      problems += s"freeze.repositoryRootAnchor is '${f("repositoryRootAnchor").str}', but the approval record was loaded from a '${a.rootAnchor}' root (code location '${a.codeLocation}'): the split was frozen against another kind of root"
                }
                // P13B-A3c (human decision H2): the recorded code location is relative and, for a
                // production freeze, lies under the module; it is not compared with the verifying
                // checkout's (another build layout of the same commit still verifies)
                val loc = f("codeLocationRelativeToRoot").str
                if (
                  f("repositoryRootAnchor").str == ApprovalRoot.ProductionAnchor &&
                  !loc.startsWith(ApprovalRoot.ProductionCodePrefix)
                )
                  problems += s"freeze.codeLocationRelativeToRoot '$loc' is not under ${ApprovalRoot.ProductionCodePrefix}: a production freeze is made only from a root that holds the module"
                if (loc.startsWith("/") || loc.contains(":\\") || loc.split('/').contains(".."))
                  problems += "freeze.codeLocationRelativeToRoot must be a path relative to the repository root, not an absolute path"
                frozenFromDryRun(
                  dry,
                  f("dryRunManifestSha256").str,
                  f("approvalRecordPath").str,
                  f("approvalRecordSha256").str,
                  loc,
                  f("repositoryRootAnchor").str
                )
              case _ => dry
            }
            def w(o: collection.Map[String, ujson.Value], k: String) = o.get(k).map(ujson.write(_))
            val keys = (rec.keySet.toSet ++ expected.value.keySet.toSet) - "manifestSha256"
            val differing = keys.toVector.sorted.filter(k => w(rec, k) != w(expected.value, k))
            if (differing.nonEmpty)
              problems += "split manifest field(s) differ from the value regenerated from the inputs: " + differing
                .mkString(", ")
        }
        problems.result()
      }
      .fold(e => Vector(s"split manifest unreadable: ${e.getMessage}"), identity)
  }

  // ---- report ----------------------------------------------------------------------------------

  /** The short human-readable dry-run report, a pure function of the manifest. */
  def dryRunReport(m: ujson.Obj): String = {
    val sb = new StringBuilder
    def line(s: String = ""): Unit = sb.append(s).append('\n')
    def n(v: ujson.Value): String = v.num.toLong.toString
    // a table cell: stratum ids hold '|', which GitHub Markdown would read as a column break
    def cell(v: ujson.Value): String = v.str.replace("|", "\\|")
    line(s"# ER split ${m("splitVersion").str}: ${m("status").str} report")
    line()
    line(s"Status: **${m("status").str}**. ${m("statusNote").str}")
    line()
    line("No metric of any kind is in this report or in the manifest.")
    line()
    line(s"- Seed: `${m("seed").str}`; algorithm: `${m("algorithm").str}`")
    line(s"- Rounding rule: ${m("roundingRule").str}")
    line(s"- Acceptance: ${m("acceptanceTolerance").str}")
    line(s"- Manifest `manifestSha256`: `${m("manifestSha256").str}`")
    for (k <- Vector("queue", "labels", "rule2Labels")) {
      val f = m("inputs")(k)
      line(s"- Input $k: `${f("path").str}` sha256 `${f("sha256").str}`")
    }
    line()
    line("## Strata")
    line()
    line(
      "| Stratum | Total | In divided component | Target | Achieved | Difference | Within ±1 | Leak-free HELD_OUT |"
    )
    line("|---|---:|---:|---:|---:|---:|---|---:|")
    m("strata").arr.foreach { s =>
      line(
        s"| ${cell(s("stratum"))} | ${n(s("total"))} | ${n(s("inDividedComponent"))} | ${n(s("target"))} | ${n(
            s("achieved")
          )} | ${n(s("difference"))} | ${if (s("withinTolerance").bool) "yes" else "NO"} | ${n(s("leakFreeHeldOut"))} |"
      )
    }
    line()
    line("## Per task and partition")
    line()
    line("| Task | Partition | Pairs | MATCH | NON_MATCH | UNSURE | Leak-free |")
    line("|---|---|---:|---:|---:|---:|---:|")
    m("countsByTaskAndSplit").arr.foreach { c =>
      line(
        s"| ${c("task").str} | ${c("split").str} | ${n(c("pairs"))} | ${n(c("MATCH"))} | ${n(c("NON_MATCH"))} | ${n(c("UNSURE"))} | ${n(c("leakFree"))} |"
      )
    }
    line()
    line(
      s"Labelled pairs: ${n(m("labelledPairs"))}; CALIBRATION ${n(m("calibrationPairs"))}; HELD_OUT ${n(m("heldOutPairs"))}."
    )
    val d = m("dividedComponent")
    line()
    line(
      s"Divided component: `${d("componentKey").strOpt.getOrElse("none")}` with ${n(d("labelledPairs"))} labelled pairs (${n(d("heldOut"))} HELD_OUT, ${n(d("calibration"))} CALIBRATION). Whole components: ${n(m("wholeComponents")("components"))} (${n(m("wholeComponents")("heldOutComponents"))} HELD_OUT)."
    )
    line()
    line("## Shared entities and works")
    line()
    line(
      s"Shared group keys: ${n(m("sharedGroupKeyCount"))} (${n(m("sharedEntityKeyCount"))} entity, ${n(m("sharedWorkKeyCount"))} work)."
    )
    line()
    line("| Key | Kind | CALIBRATION pairs | HELD_OUT pairs |")
    line("|---|---|---:|---:|")
    m("sharedGroupKeys").arr.foreach { s =>
      line(
        s"| `${cell(s("key"))}` | ${s("kind").str} | ${n(s("calibrationPairs"))} | ${n(s("heldOutPairs"))} |"
      )
    }
    line()
    line("## Leak-free subset")
    line()
    val lf = m("leakFree")
    line(
      s"${lf("definition").str}: ${n(lf("leakFreePairs"))} of ${n(lf("heldOutPairs"))} HELD_OUT pairs."
    )
    line()
    line("| Task | HELD_OUT | Leak-free |")
    line("|---|---:|---:|")
    lf("byTask").arr.foreach(t =>
      line(s"| ${t("task").str} | ${n(t("heldOut"))} | ${n(t("leakFree"))} |")
    )
    line()
    line("| Stratum | HELD_OUT | Leak-free |")
    line("|---|---:|---:|")
    lf("byStratum").arr.foreach(t =>
      line(s"| ${cell(t("stratum"))} | ${n(t("heldOut"))} | ${n(t("leakFree"))} |")
    )
    line()
    line(
      "The leak-free pairIds are listed in the manifest (`leakFree.pairIds`, and `leakFree` per assignment)."
    )
    line()
    line("## Trade-off")
    line()
    line(m("tradeOff").str)
    sb.toString
  }
}
