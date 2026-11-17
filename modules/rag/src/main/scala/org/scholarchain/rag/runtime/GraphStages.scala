package org.scholarchain.rag.runtime

import org.scholarchain.core.*
import org.scholarchain.rag.safety.{SafeText, UntrustedText}
import org.scholarchain.storage.api.GraphValue

/** Facts of one stage and the gaps it found (missing or withheld evidence, stated in the answer
  * with the sources of their numbers, `GapNote`).
  */
final case class StageOutput(facts: Vector[EvidenceFact], gaps: Vector[GapNote]) {
  def ++(o: StageOutput): StageOutput = StageOutput(facts ++ o.facts, gaps ++ o.gaps)
}

object StageOutput {
  val empty: StageOutput = StageOutput(Vector.empty, Vector.empty)
  def gap(g: String, sources: GapSource*): StageOutput =
    StageOutput(Vector.empty, Vector(GapNote(g, sources.toVector)))
}

/** How a gap note names a researcher: `NAME (ID)` when the stored name is safe by the safe-text
  * rule (`SafeText.name`, `RagVersions.SafeText`), else the ID (P9-F28).
  */
object GapNames {
  def of(name: String, id: String): String = SafeText.name(name).fold(id)(n => s"$n ($id)")
  def of(r: IdentityFact): String = of(r.displayName, r.researcherId)

  /** The plan and configuration items a window comes from. */
  val Window: Vector[GapSource] =
    Vector(GapSource.Plan("constraints.yearFrom/yearTo"), GapSource.Config("graph.windows"))
}

/** Which configured windows answer a question. Stored metrics exist only per configured window.
  *   - no years: the latest window (a note says so);
  *   - a range equal to a window: that window;
  *   - otherwise the smallest window containing the range (a note says it covers more years);
  *   - for TEMPORAL_COMPARISON: every window overlapping the range (all windows without years);
  *   - a range no window contains (and no temporal comparison): refused, the workflow abstains.
  */
object Windows {

  def choose(
      c: QueryConstraints,
      windows: Vector[TimeWindow],
      temporal: Boolean
  ): Either[String, (Vector[TimeWindow], Vector[GapNote])] =
    if (windows.isEmpty) Left("no graph window is configured")
    else {
      val lo = c.yearFrom.getOrElse(windows.map(_.startYear).min)
      val hi = c.yearTo.getOrElse(windows.map(_.endYear).max)
      val labels = windows.map(_.label).mkString(", ")
      if (temporal) {
        val overlapping = windows.filter(w => w.endYear >= lo && w.startYear <= hi)
        if (overlapping.size >= 1) Right((overlapping, Vector.empty))
        else Left(s"no configured window ($labels) overlaps $lo-$hi")
      } else if (c.yearFrom.isEmpty && c.yearTo.isEmpty) {
        val latest = windows.maxBy(w => (w.endYear, w.startYear))
        Right(
          (
            Vector(latest),
            Vector(
              GapNote(
                s"No years were given; the latest configured window ${latest.label} is used.",
                GapNames.Window
              )
            )
          )
        )
      } else
        windows.find(w => w.startYear == lo && w.endYear == hi) match {
          case Some(w) => Right((Vector(w), Vector.empty))
          case None    =>
            windows
              .filter(w => w.startYear <= lo && w.endYear >= hi)
              .sortBy(w => w.endYear - w.startYear)
              .headOption match {
              case Some(w) =>
                Right(
                  (
                    Vector(w),
                    Vector(
                      GapNote(
                        s"Metrics are stored per window: ${w.label} covers more years than the requested $lo-$hi.",
                        GapNames.Window
                      )
                    )
                  )
                )
              case None =>
                Left(
                  s"the requested years $lo-$hi are not inside one configured window ($labels); stored metrics exist only per window"
                )
            }
        }
    }
}

/** Stages 3 to 5 over the storageApi ports: CollaborationMetricsAgent, PathFinderAgent and
  * CommunityAnalystAgent, plus the ranking used by RESEARCHER_RANKING, MAXIMUM_TEAM_SIZE and
  * BRIDGE_RANKING. Every value is an exact stored value (DynamoDB loader tables under the active
  * run) or a graph element with run-scoped support; nothing is computed except the order of a
  * ranking and the hop sequence of a bounded breadth-first search.
  */
final class GraphStages(
    graph: BoundedGraph,
    store: RunScopedStore,
    settings: RagSettings,
    run: ActiveRun
) {

  private val limits = settings.limits

  private def windowKey(w: TimeWindow): String = w.label

  // ---- stage 3: CollaborationMetricsAgent -------------------------------------------------------

  def metrics(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    store
      .get[ResearcherMetrics]("researcher-metrics", r.researcherId, Some(windowKey(w)), run)
      .map {
        case None =>
          StageOutput.gap(
            s"No stored collaboration metrics for ${GapNames.of(r)} in ${w.label} under the active run.",
            (GapSource.Fact(r) +: GapSource.Store("researcher-metrics") +: GapNames.Window)*
          )
        case Some(s) => StageOutput(Vector(metricFact(s)), Vector.empty)
      }

  private def metricFact(s: StoredRecord[ResearcherMetrics]): MetricFact = {
    val m = s.record
    MetricFact(
      m.researcherId,
      s"${m.windowStartYear}-${m.windowEndYear}",
      m.publicationCount,
      m.distinctCoauthorCount,
      m.totalCoauthorOccurrences,
      m.averageCoauthorsPerPaper,
      m.maximumCoauthorsOnOnePaper,
      m.maximumTeamWorkIds.take(10),
      m.weightedDegree,
      m.componentId,
      m.componentSize,
      m.communityId,
      m.bridgeScore,
      m.bridgeAlgorithm,
      m.coreness,
      m.metricVersion,
      s.table,
      s.runKey,
      s.contentHash,
      m.provenance.runId
    )
  }

  def component(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    store
      .get[ComponentMembership]("component-membership", r.researcherId, Some(windowKey(w)), run)
      .map {
        case None =>
          StageOutput.gap(
            s"No stored component for ${GapNames.of(r)} in ${w.label}.",
            (GapSource.Fact(r) +: GapSource.Store("component-membership") +: GapNames.Window)*
          )
        case Some(s) =>
          val c = s.record
          StageOutput(
            Vector(
              ComponentFact(
                c.researcherId,
                c.window.label,
                c.componentId,
                c.componentSize,
                c.policyVersion,
                s.table,
                s.runKey,
                s.contentHash,
                c.provenance.runId
              )
            ),
            Vector.empty
          )
      }

  def community(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    store
      .get[CommunityMembership]("community-membership", r.researcherId, Some(windowKey(w)), run)
      .map {
        case None =>
          StageOutput.gap(
            s"No stored community for ${GapNames.of(r)} in ${w.label}.",
            (GapSource.Fact(r) +: GapSource.Store("community-membership") +: GapNames.Window)*
          )
        case Some(s) =>
          val c = s.record
          StageOutput(
            Vector(
              CommunityFact(
                c.researcherId,
                c.window.label,
                c.communityId,
                c.communitySize,
                c.policyVersion,
                s.table,
                s.runKey,
                s.contentHash,
                c.provenance.runId
              )
            ),
            Vector.empty
          )
      }

  def bridge(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    bridgeOf(r.researcherId, r.displayName, w, r)

  private def bridgeOf(
      id: String,
      name: String,
      w: TimeWindow,
      source: EvidenceFact
  ): Either[String, StageOutput] =
    store.get[BridgeRecord]("bridges", id, Some(windowKey(w)), run).map {
      case None =>
        StageOutput.gap(
          s"No stored bridge measures for ${GapNames.of(name, id)} in ${w.label}.",
          (GapSource.Fact(source) +: GapSource.Store("bridges") +: GapNames.Window)*
        )
      case Some(s) =>
        val b = s.record
        StageOutput(
          Vector(
            BridgeFact(
              b.researcherId,
              b.window.label,
              b.communityId,
              b.communityAlgorithm.name,
              b.degree,
              b.crossCommunityDegree,
              b.otherCommunitiesTouched,
              b.participationCoefficient,
              b.sampledBetweenness,
              b.betweennessAlgorithm.map(_.name),
              b.measureVersion,
              s.table,
              s.runKey,
              s.contentHash,
              b.provenance.runId
            )
          ),
          Vector.empty
        )
    }

  def coreness(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    store.get[CorenessRecord]("coreness", r.researcherId, Some(windowKey(w)), run).map {
      case None =>
        StageOutput.gap(
          s"No stored coreness for ${GapNames.of(r)} in ${w.label}.",
          (GapSource.Fact(r) +: GapSource.Store("coreness") +: GapNames.Window)*
        )
      case Some(s) =>
        val c = s.record
        StageOutput(
          Vector(
            CorenessFact(
              c.researcherId,
              c.window.label,
              c.coreness,
              c.degree,
              c.algorithm.name,
              s.table,
              s.runKey,
              s.contentHash,
              c.provenance.runId
            )
          ),
          Vector.empty
        )
    }

  /** Publication facts of the works of the researchers' largest teams (`maximumTeamWorkIds`). */
  def publications(metrics: Vector[MetricFact]): Either[String, StageOutput] = {
    val workIds = metrics.flatMap(_.maximumTeamWorkIds)
    if (workIds.isEmpty) Right(StageOutput.empty)
    else
      graph
        .run(
          GraphTemplates.WorksByIds,
          Map("workIds" -> BoundedGraph.strings(workIds.distinct.take(100))),
          100
        )
        .map { g =>
          val facts = g.rows.flatMap { r =>
            BoundedGraph.str(r, "workId").filter(IdFormat.isWorkId).map { id =>
              PublicationFact(
                id,
                UntrustedText.clean(BoundedGraph.str(r, "title").getOrElse(""), 300),
                BoundedGraph.long(r, "year"),
                BoundedGraph.long(r, "authorCount"),
                BoundedGraph.str(r, "runId").filter(IdFormat.isRunId).getOrElse("")
              )
            }
          }
          val missing = workIds.distinct.filterNot(id => facts.exists(_.workId == id))
          StageOutput(
            facts,
            if (missing.isEmpty) Vector.empty
            else
              Vector(
                GapNote(
                  s"${missing.size} publication(s) named by the stored metrics are not in the graph.",
                  metrics
                    .filter(_.maximumTeamWorkIds.exists(missing.contains))
                    .map(GapSource.Fact(_)) :+ GapSource.Graph(GraphTemplates.WorksByIds.name)
                )
              )
          )
        }
  }

  // ---- identity status (P9-F17 on every claim, repair 07) ---------------------------------------

  /** The stored `researcher-resolution` status of each researcher under the active run
    * (`NO_RUN_SCOPED_RECORD` when there is none) and the merge uncertainty of that record (Phase 11
    * repair 13: a flagged merge keeps the status `LINKED`, so the status alone would present it as
    * certain).
    */
  private def identities(ids: Vector[String]): Either[String, Map[String, Identity]] =
    if (ids.isEmpty) Right(Map.empty)
    else
      store
        .batchGet[ResearcherResolution]("researcher-resolution", ids.distinct, None, run)
        .map(got => ids.distinct.map(id => id -> Identity.of(got.get(id).map(_.record))).toMap)

  /** The identity state of one researcher as the facts carry it. */
  private final case class Identity(status: String, merge: MergeUncertainty)

  private object Identity {
    val Missing: Identity = Identity(NoRecord, MergeUncertainty.NotAssessed)
    def of(r: Option[ResearcherResolution]): Identity =
      r.fold(Missing)(x => Identity(x.status.toString, MergeUncertainty.of(x)))
  }

  private val NoRecord = "NO_RUN_SCOPED_RECORD"

  private def withIdentity(h: HopRef, i: Identity): HopRef =
    h.copy(toIdentityStatus = i.status, toMergeUncertainty = i.merge)

  // ---- edge support (run-scoped evidence of a graph edge) --------------------------------------

  private final case class Edge(
      edgeId: String,
      from: String,
      to: String,
      toName: String,
      weight: Long,
      firstYear: Long,
      lastYear: Long,
      runId: String
  )

  private def edges(rows: Vector[Map[String, GraphValue]]): Vector[Edge] =
    rows
      .flatMap { r =>
        for {
          e <- BoundedGraph.str(r, "edgeId").filter(IdFormat.isCoauthorEdgeId)
          a <- BoundedGraph.str(r, "fromId").filter(IdFormat.isResearcherId)
          b <- BoundedGraph.str(r, "toId").filter(IdFormat.isResearcherId)
          n <- BoundedGraph.long(r, "jointPublicationCount")
        } yield Edge(
          e,
          a,
          b,
          UntrustedText.clean(BoundedGraph.str(r, "toName").getOrElse(b), 200),
          n,
          BoundedGraph.long(r, "firstYear").getOrElse(0L),
          BoundedGraph.long(r, "lastYear").getOrElse(0L),
          BoundedGraph.str(r, "runId").filter(IdFormat.isRunId).getOrElse("")
        )
      }
      .sortBy(e => (e.from, -e.weight, e.to))

  /** The supporting works of an edge under the active run, or why the edge is withheld (no
    * run-scoped support, or support that disagrees with the graph's weight: fail closed, Phase 7
    * review round 12 finding 6).
    */
  private def support(e: Edge): Either[String, Either[String, (Vector[String], Boolean)]] =
    store.query[EdgeSupportRecord]("edge-support", e.edgeId, run, limits.maxEdgeSupport).map {
      (rs, more) =>
        val works = rs.map(_.record.workId).distinct.sorted
        if (works.isEmpty) Left(s"edge ${e.edgeId} has no edge-support record under the active run")
        else if (!more && works.size.toLong != e.weight)
          Left(
            s"edge ${e.edgeId}: the graph weight ${e.weight} differs from the ${works.size} supporting works of the active run (a load may be in progress)"
          )
        else Right((works, !more))
    }

  // ---- stage 4: PathFinderAgent -----------------------------------------------------------------

  /** Direct coauthors of one researcher in one window, strongest first, each with run-scoped
    * support.
    */
  def coauthors(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    graph
      .run(
        GraphTemplates.CoauthorEdges,
        Map(
          "researcherIds" -> BoundedGraph.strings(Vector(r.researcherId)),
          "windowLabel" -> GraphValue.GString(w.label)
        ),
        limits.maxCoauthors
      )
      .flatMap(g => identities(edges(g.rows).map(_.to)).map(st => (g, st)))
      .flatMap { (g, st) =>
        val sources = GapSource.Fact(r) +: GapSource.Graph(GraphTemplates.CoauthorEdges.name) +:
          GapNames.Window
        edges(g.rows)
          .foldLeft[Either[String, StageOutput]](Right(StageOutput.empty)) { (acc, e) =>
            acc.flatMap { out =>
              support(e).map {
                case Left(why) =>
                  out ++ StageOutput.gap(
                    s"A coauthor edge of ${GapNames.of(r)} is withheld: $why.",
                    GapSource.Fact(r),
                    GapSource.Store("edge-support"),
                    GapSource.Graph(GraphTemplates.CoauthorEdges.name)
                  )
                case Right((works, complete)) =>
                  out ++ StageOutput(
                    Vector(
                      CoauthorEdgeFact(
                        e.edgeId,
                        e.from,
                        e.to,
                        e.toName,
                        w.label,
                        e.weight,
                        e.firstYear,
                        e.lastYear,
                        works.take(10),
                        complete && works.size <= 10,
                        st.getOrElse(e.to, Identity.Missing).status,
                        e.runId,
                        st.getOrElse(e.to, Identity.Missing).merge
                      )
                    ),
                    Vector.empty
                  )
              }
            }
          }
          .map { out =>
            val more =
              if (g.truncated)
                Vector(
                  GapNote(
                    s"${GapNames.of(r)} has more coauthors in ${w.label} than the ${limits.maxCoauthors} listed (strongest first).",
                    sources :+ GapSource.Config("limits.maxCoauthors")
                  )
                )
              else Vector.empty
            val none =
              if (g.rows.isEmpty)
                Vector(
                  GapNote(
                    s"${GapNames.of(r)} has no coauthor edge in ${w.label} in the graph.",
                    sources
                  )
                )
              else Vector.empty
            out ++ StageOutput(Vector.empty, more ++ none)
          }
      }

  /** A shortest coauthorship path between two researchers in one window: the stored Spark path
    * evidence when the active run has it, else a bounded breadth-first search over
    * `coauthor-edges/1` (at most `depth` levels, each one query of at most `maxFrontierRows` rows;
    * a truncated level is BEYOND_SEARCH_BOUND, never NO_PATH). Every hop of a found path needs
    * run-scoped edge support, or the path is withheld.
    */
  def path(
      a: IdentityFact,
      b: IdentityFact,
      w: TimeWindow,
      depth: Int
  ): Either[String, StageOutput] =
    stored(a.researcherId, b.researcherId, w, depth)
      .flatMap(p => if (p.isDefined) Right(p) else stored(b.researcherId, a.researcherId, w, depth))
      .flatMap {
        case Some(p) =>
          identities(p.hops.map(_.toId)).map(st =>
            StageOutput(
              Vector(p.copy(hops = p.hops.map(h => withIdentity(h, st(h.toId))))),
              Vector.empty
            )
          )
        case None => search(a, b, w, depth)
      }

  private def stored(
      a: String,
      b: String,
      w: TimeWindow,
      depth: Int
  ): Either[String, Option[PathFact]] =
    StableIds.pathEvidenceId(a, b, w, settings.graphPolicyVersion, depth) match {
      case Left(_)    => Right(None)
      case Right(pid) =>
        store
          .get[PathEvidence]("path-evidence", pid, None, run)
          .map(_.map { s =>
            val p = s.record
            PathFact(
              p.sourceResearcherId,
              p.targetResearcherId,
              p.window.label,
              p.depthBound,
              p.status.toString,
              p.distance,
              p.hops.map(h =>
                HopRef(
                  h.edgeId,
                  h.fromResearcherId,
                  h.toResearcherId,
                  h.toResearcherId,
                  h.jointPublicationCount,
                  h.firstCollaborationYear,
                  h.lastCollaborationYear,
                  h.supportingWorkIds.take(10),
                  NoRecord
                )
              ),
              "path-evidence",
              Some(s.contentHash),
              p.provenance.runId
            )
          })
    }

  private def search(
      a: IdentityFact,
      b: IdentityFact,
      w: TimeWindow,
      depth: Int
  ): Either[String, StageOutput] = {
    val maxList = GraphTemplates.CoauthorEdges.maxListSize
    def beyond(why: String) = {
      val f = PathFact(
        a.researcherId,
        b.researcherId,
        w.label,
        depth,
        "BEYOND_SEARCH_BOUND",
        None,
        Vector.empty,
        "graph-search",
        None,
        run.runId
      )
      StageOutput(
        Vector(f),
        Vector(
          GapNote(
            s"The path search between ${GapNames.of(a)} and ${GapNames.of(b)} in ${w.label} stopped at its bound ($why); no conclusion about a path is drawn.",
            Vector(
              GapSource.Fact(f),
              GapSource.Config("limits.maxFrontierRows"),
              GapSource.Graph(GraphTemplates.CoauthorEdges.name)
            )
          )
        )
      )
    }
    def level(
        frontier: Vector[String],
        parent: Map[String, Edge],
        seen: Set[String],
        d: Int
    ): Either[String, Either[StageOutput, Option[Map[String, Edge]]]] =
      if (frontier.isEmpty || d > depth) Right(Right(None))
      else if (frontier.size > maxList)
        Right(Left(beyond(s"more than $maxList researchers at depth ${d - 1}")))
      else
        graph
          .run(
            GraphTemplates.CoauthorEdges,
            Map(
              "researcherIds" -> BoundedGraph.strings(frontier),
              "windowLabel" -> GraphValue.GString(w.label)
            ),
            limits.maxFrontierRows
          )
          .flatMap { g =>
            if (g.truncated)
              Right(Left(beyond(s"more than ${limits.maxFrontierRows} edges at depth $d")))
            else {
              val fresh = edges(g.rows).filterNot(e => seen.contains(e.to)).distinctBy(_.to)
              val next = parent ++ fresh.map(e => e.to -> e)
              if (next.contains(b.researcherId)) Right(Right(Some(next)))
              else level(fresh.map(_.to).sorted, next, seen ++ fresh.map(_.to), d + 1)
            }
          }
    level(Vector(a.researcherId), Map.empty, Set(a.researcherId), 1).flatMap {
      case Left(out)   => Right(out)
      case Right(None) =>
        Right(
          StageOutput(
            Vector(
              PathFact(
                a.researcherId,
                b.researcherId,
                w.label,
                depth,
                "NO_PATH",
                None,
                Vector.empty,
                "graph-search",
                None,
                run.runId
              )
            ),
            Vector.empty
          )
        )
      case Right(Some(parent)) =>
        val chain = rebuild(a.researcherId, b.researcherId, parent)
        chain
          .foldLeft[Either[String, Either[String, Vector[HopRef]]]](Right(Right(Vector.empty))) {
            (acc, e) =>
              acc.flatMap {
                case Left(why)   => Right(Left(why))
                case Right(done) =>
                  support(e).map {
                    case Left(why)         => Left(why)
                    case Right((works, _)) =>
                      Right(
                        done :+ HopRef(
                          e.edgeId,
                          e.from,
                          e.to,
                          e.toName,
                          e.weight,
                          e.firstYear,
                          e.lastYear,
                          works.take(10),
                          NoRecord
                        )
                      )
                  }
              }
          }
          .flatMap {
            case Left(why) =>
              Right(
                StageOutput.gap(
                  s"A path between ${GapNames.of(a)} and ${GapNames.of(b)} in ${w.label} is withheld: $why.",
                  (Vector(
                    GapSource.Fact(a),
                    GapSource.Fact(b),
                    GapSource.Graph(GraphTemplates.CoauthorEdges.name),
                    GapSource.Store("edge-support")
                  ) ++ GapNames.Window)*
                )
              )
            case Right(hs0) =>
              identities(hs0.map(_.toId)).map { st =>
                val hs = hs0.map(h => withIdentity(h, st(h.toId)))
                StageOutput(
                  Vector(
                    PathFact(
                      a.researcherId,
                      b.researcherId,
                      w.label,
                      depth,
                      "FOUND",
                      Some(hs.size),
                      hs,
                      "graph-search",
                      None,
                      run.runId
                    )
                  ),
                  Vector.empty
                )
              }
          }
    }
  }

  /** The edges from `a` to `b` through the parent map, in path order. */
  private def rebuild(a: String, b: String, parent: Map[String, Edge]): Vector[Edge] =
    Iterator
      .iterate((b, Vector.empty[Edge])) { (node, acc) =>
        val e = parent(node)
        (e.from, e +: acc)
      }
      .dropWhile(_._1 != a)
      .next()
      ._2

  // ---- stage 5: CommunityAnalystAgent -----------------------------------------------------------

  /** The communities of a researcher's direct coauthors in one window. */
  def neighborCommunities(r: IdentityFact, w: TimeWindow): Either[String, StageOutput] =
    for {
      own <- store
        .get[CommunityMembership]("community-membership", r.researcherId, Some(windowKey(w)), run)
      g <- graph.run(
        GraphTemplates.CoauthorEdges,
        Map(
          "researcherIds" -> BoundedGraph.strings(Vector(r.researcherId)),
          "windowLabel" -> GraphValue.GString(w.label)
        ),
        limits.maxCoauthors
      )
      coauthors = edges(g.rows).map(_.to).distinct
      memberships <- store
        .batchGet[CommunityMembership]("community-membership", coauthors, Some(windowKey(w)), run)
    } yield {
      val counts = coauthors
        .flatMap(c => memberships.get(c).map(_.record.communityId))
        .groupBy(identity)
        .map((k, v) => NeighborCommunity(k, v.size.toLong))
        .toVector
        .sortBy(n => (-n.coauthorCount, n.communityId))
      if (coauthors.isEmpty)
        StageOutput.gap(
          s"${GapNames.of(r)} has no coauthor in ${w.label}, so no neighbouring community.",
          (GapSource.Fact(r) +: GapSource.Graph(GraphTemplates.CoauthorEdges.name) +:
            GapNames.Window)*
        )
      else {
        val f = NeighborCommunitiesFact(
          r.researcherId,
          w.label,
          own.map(_.record.communityId),
          counts.take(MaxNeighbourCommunities),
          coauthors.size,
          coauthors.count(c => !memberships.contains(c)),
          counts.size <= MaxNeighbourCommunities,
          !g.truncated,
          run.runId
        )
        // an incomplete list is stated so, from the fact, and noted (review round 1 finding 6)
        StageOutput(
          Vector(f),
          if (ClaimRender.neighboursComplete(f)) Vector.empty
          else
            Vector(
              GapNote(
                s"The list of neighbouring communities of ${GapNames.of(r)} in ${w.label} is incomplete${ClaimRender.neighbourScope(f).stripPrefix(" (incomplete").stripSuffix(")")}.",
                GapSource.Fact(f) +: neighbourCauses(f)
              )
            )
        )
      }
    }

  /** Most neighbouring communities one fact lists. */
  val MaxNeighbourCommunities: Int = 10

  /** The sources of each reason a neighbouring-communities list is incomplete (Phase 9 repair 09,
    * test-engineer repair 08 R08-8), after the fact's evidence ID: the community bound
    * (`GraphStages.MaxNeighbourCommunities`) when more communities exist than listed; the coauthor
    * bound (`limits.maxCoauthors`) and the template that applied it when the coauthor list was cut;
    * the `community-membership` table when coauthors have no stored community (the count is the
    * fact's `coauthorsWithoutCommunity`, stated in the note).
    */
  def neighbourCauses(f: NeighborCommunitiesFact): Vector[GapSource] =
    Vector(
      Option.when(!f.neighborsComplete)(
        Vector(GapSource.Config("GraphStages.MaxNeighbourCommunities"))
      ),
      Option.when(!f.coauthorsComplete)(
        Vector(
          GapSource.Config("limits.maxCoauthors"),
          GapSource.Graph(GraphTemplates.CoauthorEdges.name)
        )
      ),
      Option.when(f.coauthorsWithoutCommunity > 0)(Vector(GapSource.Store("community-membership")))
    ).flatten.flatten

  // ---- rankings ---------------------------------------------------------------------------------

  private def metricValue(m: ResearcherMetrics, metric: CollaborationMetric): Option[Double] =
    metric match {
      case CollaborationMetric.PUBLICATION_COUNT          => Some(m.publicationCount.toDouble)
      case CollaborationMetric.DISTINCT_COAUTHOR_COUNT    => Some(m.distinctCoauthorCount.toDouble)
      case CollaborationMetric.TOTAL_COAUTHOR_OCCURRENCES =>
        Some(m.totalCoauthorOccurrences.toDouble)
      case CollaborationMetric.AVERAGE_COAUTHORS_PER_PAPER    => Some(m.averageCoauthorsPerPaper)
      case CollaborationMetric.MAXIMUM_COAUTHORS_ON_ONE_PAPER =>
        Some(m.maximumCoauthorsOnOnePaper.toDouble)
      case CollaborationMetric.WEIGHTED_DEGREE => Some(m.weightedDegree)
      case CollaborationMetric.BRIDGE_SCORE    => m.bridgeScore
      case CollaborationMetric.CORENESS        => m.coreness.map(_.toDouble)
    }

  private def ids(rows: Vector[Map[String, GraphValue]]): Vector[String] =
    rows.flatMap(BoundedGraph.str(_, "researcherId")).filter(IdFormat.isResearcherId).distinct

  /** A ranking of every researcher the filters admit in one window, by one stored metric (no
    * composite score). The candidate pool is enumerated from the graph (`window-researchers/2`,
    * `topic-researchers/2`, `institution-researchers/2`); a pool larger than `maxRankingCandidates`
    * is refused (no ranking index exists in the storage contract, so a partial pool would not be a
    * ranking). An institution filter (`institution-researchers/2`) admits a researcher only when an
    * affiliation's `firstYear..lastYear` overlaps the window (human label rule, 2026-11-14); an
    * affiliation without both years is not counted and a gap note says how many were excluded.
    * Values are the stored `researcher-metrics` records of the active run; equal values are listed
    * in researcher ID order and stated as ties (the claim text, the answer's tie note, and a gap
    * note when the cut at `top` splits a tie). `RankEntry.rank` is the position 1..n. Each listed
    * entry carries its stored `researcher-resolution` status under the active run
    * (`RankEntry.identityStatus`; `NO_RUN_SCOPED_RECORD` when there is none): an UNRESOLVED
    * researcher stays in the ranking and is marked "(identity unresolved)" by the rendering (human
    * decision 2026-11-14, P9-F17). Each entry also carries the merge uncertainty of that record
    * (`RankEntry.identityMergeUncertainty`): a flagged merge stays in the ranking and is marked the
    * same way (Phase 11 repair 13). Rules `rag-ranking/3` (`/2` had no merge uncertainty, `/1` no
    * identity status).
    */
  def ranking(
      metric: CollaborationMetric,
      w: TimeWindow,
      c: QueryConstraints,
      top: Int
  ): Either[String, StageOutput] = {
    val bound = limits.maxRankingCandidates
    val window = Map(
      "startYear" -> GraphValue.GLong(w.startYear.toLong),
      "endYear" -> GraphValue.GLong(w.endYear.toLong)
    )
    val pool: Either[String, Either[String, (Vector[String], Vector[String], Vector[GapNote])]] =
      if (c.venues.nonEmpty) Right(Left("a venue filter is not supported by the ranking templates"))
      else {
        val base =
          if (c.topics.isEmpty)
            graph
              .run(GraphTemplates.WindowResearchers, window, bound)
              .map(g => (ids(g.rows), g.truncated, Vector.empty[String]))
          else
            c.topics.foldLeft[Either[String, (Vector[String], Boolean, Vector[String])]](
              Right((Vector.empty, false, Vector.empty))
            ) { (acc, t) =>
              acc.flatMap { (got, cut, fs) =>
                val term = NameFold.fold(t)
                graph
                  .run(
                    GraphTemplates.TopicResearchers,
                    window + ("topic" -> GraphValue.GString(term)),
                    bound
                  )
                  .map(g =>
                    (
                      (got ++ ids(g.rows)).distinct,
                      cut || g.truncated,
                      fs :+ s"topic contains '$term'"
                    )
                  )
              }
            }
        base.flatMap { (pool0, cut0, filters0) =>
          c.institutions
            .foldLeft[Either[String, (Vector[String], Boolean, Vector[String], Vector[GapNote])]](
              Right((pool0, cut0, filters0, Vector.empty))
            ) { (acc, inst) =>
              acc.flatMap { (got, cut, fs, notes) =>
                val term = NameFold.fold(inst)
                graph
                  .run(
                    GraphTemplates.InstitutionResearchers,
                    Map("institution" -> GraphValue.GString(term)),
                    bound
                  )
                  .map { g =>
                    // an affiliation counts for the window only when its years overlap it
                    // (human label rule, 2026-11-14); one without both years is not counted
                    val rows = g.rows.flatMap(r =>
                      BoundedGraph
                        .str(r, "researcherId")
                        .filter(IdFormat.isResearcherId)
                        .map(id =>
                          (id, BoundedGraph.long(r, "firstYear"), BoundedGraph.long(r, "lastYear"))
                        )
                    )
                    val admitted = rows.collect {
                      case (id, Some(a), Some(b)) if a <= w.endYear && b >= w.startYear => id
                    }.toSet
                    val noYears = rows
                      .collect { case (id, a, b) if a.isEmpty || b.isEmpty => id }
                      .distinct
                      .filterNot(admitted)
                      .count(got.contains)
                    (
                      got.filter(admitted.contains),
                      cut || g.truncated,
                      fs :+ s"institution contains '$term'",
                      notes ++ Option
                        .when(noYears > 0)(
                          GapNote(
                            s"$noYears researcher(s) affiliated with an institution matching ${SafeText.label(term).fold("a term of the question")(t => s"'$t'")} have no affiliation years on record and are not counted for ${w.label}.",
                            GapSource.Graph(GraphTemplates.InstitutionResearchers.name) +:
                              GapNames.Window
                          )
                        )
                        .toVector
                    )
                  }
              }
            }
            .map { (p, cut, fs, notes) =>
              if (cut)
                Left(
                  s"more than $bound researchers match in ${w.label}; a complete ranking needs a ranking index that the storage contract does not provide"
                )
              else Right((p.sorted, fs, notes))
            }
        }
      }
    val poolSources = GapNames.Window ++ Vector(
      GapSource.Config("limits.maxRankingCandidates"),
      GapSource.Graph(
        if (c.institutions.nonEmpty) GraphTemplates.InstitutionResearchers.name
        else if (c.topics.nonEmpty) GraphTemplates.TopicResearchers.name
        else GraphTemplates.WindowResearchers.name
      )
    )
    pool.flatMap {
      case Left(why) =>
        Right(StageOutput.gap(s"No ranking by $metric: $why.", poolSources*))
      case Right((candidates, filters, notes)) if candidates.isEmpty =>
        Right(
          StageOutput(
            Vector.empty,
            notes :+ GapNote(
              s"No researcher matches the filters in ${w.label}${
                  if (filters.isEmpty) ""
                  else " (" + filters.map(SafeText.filter).mkString(", ") + ")"
                }.",
              GapSource.Plan("constraints.topics/institutions") +: poolSources
            )
          )
        )
      case Right((candidates, filters, notes)) =>
        store
          .batchGet[ResearcherMetrics]("researcher-metrics", candidates, Some(windowKey(w)), run)
          .flatMap { got =>
            val valued = candidates.flatMap(id =>
              got.get(id).flatMap(s => metricValue(s.record, metric).map(v => (id, v, s)))
            )
            val missingRecords = candidates.count(id => !got.contains(id))
            val missingValues = candidates.count(id => got.contains(id)) - valued.size
            val ordered = valued.sortBy((id, v, _) => (-v, id)).take(top)
            graph
              .run(
                GraphTemplates.ResearcherById,
                Map("researcherIds" -> BoundedGraph.strings(ordered.map(_._1))),
                math.max(1, ordered.size)
              )
              .flatMap(names =>
                store
                  .batchGet[ResearcherResolution](
                    "researcher-resolution",
                    ordered.map(_._1),
                    None,
                    run
                  )
                  .map(res => (names, res))
              )
              .flatMap { (names, resolution) =>
                val display = names.rows.flatMap { r =>
                  BoundedGraph
                    .str(r, "researcherId")
                    .map(
                      _ -> UntrustedText
                        .clean(BoundedGraph.str(r, "displayName").getOrElse(""), 200)
                    )
                }.toMap
                val entries = ordered.zipWithIndex.map { case ((id, v, _), i) =>
                  RankEntry(
                    i + 1,
                    id,
                    display.get(id).filter(_.nonEmpty).getOrElse(id),
                    v,
                    resolution
                      .get(id)
                      .map(_.record.status.toString)
                      .getOrElse("NO_RUN_SCOPED_RECORD"),
                    MergeUncertainty.of(resolution.get(id).map(_.record))
                  )
                }
                val complete = missingRecords == 0 && missingValues == 0
                val rankFact = RankingFact(
                  metric.toString,
                  w.label,
                  filters,
                  candidates.size,
                  complete,
                  entries,
                  run.runId
                )
                val metricFacts = ordered.map((_, _, s) => metricFact(s))
                val bridges =
                  if (metric == CollaborationMetric.BRIDGE_SCORE)
                    ordered.foldLeft[Either[String, StageOutput]](Right(StageOutput.empty)) {
                      (acc, x) =>
                        acc.flatMap(o =>
                          bridgeOf(x._1, display.getOrElse(x._1, x._1), w, rankFact).map(o ++ _)
                        )
                    }
                  else Right(StageOutput.empty)
                val ranked = GapSource.Fact(rankFact)
                // equal values beyond the cut: the listed order among them is by researcher ID
                val cutTies = ordered.lastOption.exists { (_, last, _) =>
                  valued.count(_._2 == last) > ordered.count(_._2 == last)
                }
                bridges.map { b =>
                  StageOutput(
                    rankFact +: metricFacts,
                    notes.map(
                      _.withSource(ranked)
                    ) ++ (if (cutTies)
                            Vector(
                              GapNote(
                                "More candidates than listed share the value of the last listed researcher (a tie); among equal values the list is in researcher ID order, which is not a ranking.",
                                Vector(ranked)
                              )
                            )
                          else
                            Vector.empty) ++
                      (if (missingRecords > 0)
                         Vector(
                           GapNote(
                             s"$missingRecords candidate(s) have no stored metrics in ${w.label} under the active run; the ranking is incomplete.",
                             Vector(ranked, GapSource.Store("researcher-metrics"))
                           )
                         )
                       else Vector.empty) ++
                      (if (missingValues > 0)
                         Vector(
                           GapNote(
                             s"$missingValues candidate(s) have no stored $metric value; they are not ranked.",
                             Vector(ranked, GapSource.Store("researcher-metrics"))
                           )
                         )
                       else Vector.empty)
                  ) ++ b
                }
              }
          }
    }
  }
}
