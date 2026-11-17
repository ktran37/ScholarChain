package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets

import org.scholarchain.core.*
import org.scholarchain.rag.context.*
import org.scholarchain.rag.embedding.EmbeddingModelSpec
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.VectorIndexes

/** The ports of semantic retrieval (optional: without them the answer states that no semantic
  * context was retrieved).
  */
final case class SemanticPorts(
    index: VectorIndex,
    objects: ObjectStore,
    embedder: Embedder,
    spec: EmbeddingModelSpec
)

/** Stage 6, SemanticContextAgent: the indexes the plan needs, each with its filter, always limited
  * to the embedding model and the ACTIVE run (`SemanticRetriever`). The result is descriptive
  * context only (`SEMANTIC_ONLY`); it never becomes a graph fact.
  *
  * Index choice: researcher profiles always (filtered to the resolved researchers when there are
  * any, and to the window start); community summaries for COMMUNITY_COMPARISON and BRIDGE_RANKING;
  * path summaries for SHORTEST_PATH (filtered to the resolved researchers); paper and topic
  * summaries for TOPIC_FILTER, INSTITUTION_FILTER and SEMANTIC_EXPLANATION.
  */
object SemanticStage {

  def requests(
      plan: QueryPlan,
      resolved: Vector[String],
      window: Option[TimeWindow]
  ): Vector[IndexRequest] = {
    import QueryOperation.*
    val ops = plan.operations.toSet
    val who =
      Option.when(resolved.nonEmpty)(
        MetadataFilter.In("researcherId", resolved.map(MetadataValue.Str(_)))
      )
    val when =
      window.map(w => MetadataFilter.Eq("windowStart", MetadataValue.Num(w.startYear.toDouble)))
    def and(fs: Option[MetadataFilter]*): Option[MetadataFilter] =
      fs.flatten.toVector match {
        case Vector()  => None
        case Vector(f) => Some(f)
        case many      => Some(MetadataFilter.And(many))
      }
    Vector(IndexRequest(VectorIndexes.ResearcherProfile, and(who, when))) ++
      Option.when(ops(COMMUNITY_COMPARISON) || ops(BRIDGE_RANKING))(
        IndexRequest(VectorIndexes.CollaborationCommunity, and(when))
      ) ++
      Option.when(ops(SHORTEST_PATH))(
        IndexRequest(
          VectorIndexes.CollaborationPath,
          and(
            Option.when(resolved.nonEmpty)(
              MetadataFilter.In("researcherIds", resolved.map(MetadataValue.Str(_)))
            ),
            when
          )
        )
      ) ++
      Option
        .when(ops(TOPIC_FILTER) || ops(INSTITUTION_FILTER) || ops(SEMANTIC_EXPLANATION))(
          Vector(
            IndexRequest(VectorIndexes.PaperAbstract),
            IndexRequest(VectorIndexes.TopicInstitutionSummary)
          )
        )
        .toVector
        .flatten
  }

  /** The bounded semantic context of the plan, or why there is none as a fixed code and text
    * (`SemanticFailure`, `rag-port-failure/1`; Phase 11 repair 16: never a port error's text).
    */
  def run(
      ports: Option[SemanticPorts],
      plan: QueryPlan,
      resolved: Vector[String],
      window: Option[TimeWindow],
      active: ActiveRun,
      settings: RagSettings
  ): Either[SemanticFailure, SemanticContext] =
    ports match {
      case None    => Left(SemanticFailure.NOT_CONFIGURED)
      case Some(p) =>
        // the lookup's own text is never kept: any failure is INDEX_NAME_INVALID (repair 16)
        val retriever = new SemanticRetriever(
          p.index,
          p.objects,
          p.embedder,
          p.spec,
          id =>
            VectorIndexes
              .physicalName(id, settings.vectorIndexes)
              .left
              .map(_ => SemanticFailure.INDEX_NAME_INVALID.text)
        )
        val topK = math.max(1, math.min(plan.retrieval.vectorLimit, SemanticContext.HardMaxHits))
        retriever.retrieveEachTyped(
          plan.question,
          active.runId,
          requests(plan, resolved, window),
          topK
        )
    }
}

/** Stage 7, EvidenceBuilderAgent (`rag-evidence-builder/1`): one bounded `EvidenceBundle` with the
  * deterministic graph facts in `graphEvidence` and the descriptive semantic hits in
  * `semanticContext` (core enforces the split by evidence type).
  *
  * Graph facts are ordered by importance (identity, rankings, metrics, paths, coauthor edges,
  * components, communities, bridges, coreness, neighbouring communities, publications), repeated
  * facts kept once, at most `maxEvidenceItems`. A semantic hit becomes a `PROFILE_SUMMARY` item
  * whose ID is recomputed from the summary ID, the active snapshot and the text hash (it must equal
  * the hit's `evidenceId`, or the hit is left out), with `textS3Uri` the document pointer and score
  * `clamp(1 - distance / 2, 0, 1)` (`fusion-v1`). The bundle JSON is at most `maxBundleBytes`:
  * semantic items, then graph items from the end, are dropped until it fits. Dropped items are
  * counted in `provenance.counters` and stated as gaps.
  */
object EvidenceBuilder {

  /** The bundle and its gap notes; each note's number cites the bundle counter it states
    * (`rag-evidence-builder/2`, Phase 9 repair 07: notes with sources, P9-F10; the counter
    * `semanticHitsNotActiveSnapshot` added).
    */
  final case class Built(bundle: EvidenceBundle, gaps: Vector[GapNote])

  private def rank(f: EvidenceFact): Int = f match {
    case _: IdentityFact            => 0
    case _: RankingFact             => 1
    case _: MetricFact              => 2
    case _: PathFact                => 3
    case _: CoauthorEdgeFact        => 4
    case _: ComponentFact           => 5
    case _: CommunityFact           => 6
    case _: BridgeFact              => 7
    case _: CorenessFact            => 8
    case _: NeighborCommunitiesFact => 9
    case _: PublicationFact         => 10
  }

  def semanticItem(h: SemanticHit, active: ActiveRun): Option[EvidenceItem] =
    StableIds
      .evidenceId(
        EvidenceType.PROFILE_SUMMARY,
        SourceType.DERIVED,
        h.summaryId,
        active.sourceVersion,
        h.textHash
      )
      .toOption
      .filter(_ == h.evidenceId)
      .map { id =>
        EvidenceItem(
          evidenceId = id,
          evidenceType = EvidenceType.PROFILE_SUMMARY,
          sourceDataset = SourceType.DERIVED,
          sourceRecordId = h.summaryId,
          snapshot = active.sourceVersion,
          sourceUri = Some(h.textRef),
          score = math.max(0.0, math.min(1.0, 1.0 - h.retrievalDistance / 2.0)),
          textS3Uri = Some(h.textRef),
          provenance = Provenance(
            SchemaVersions.EvidenceItem.current,
            SourceType.DERIVED,
            active.sourceVersion,
            h.summaryId,
            s"s3vectors:${h.indexId}",
            s"${RagVersions.EvidenceRule}+${SemanticContext.SchemaVersion}+${RagVersions.FusionPolicy}",
            active.runId,
            textHash = Some(h.textHash)
          )
        )
      }

  def build(
      queryId: String,
      facts: Vector[EvidenceFact],
      semantic: Option[SemanticContext],
      identity: Map[String, Double],
      researcherIds: Vector[String],
      window: Option[TimeWindow],
      active: ActiveRun,
      provenance: Provenance,
      limits: RagLimits
  ): Either[String, Built] = {
    val itemsOrErrors =
      facts.sortBy(rank).map(f => EvidenceFact.item(f, active.sourceVersion, active.runId))
    val bad = itemsOrErrors.collect { case Left(vs) => vs }
    val graphAll = itemsOrErrors.collect { case Right(i) => i }.distinctBy(_.evidenceId)
    val graph = graphAll.take(limits.maxEvidenceItems)
    val hits = semantic.toVector.flatMap(_.hits)
    val semanticAll = hits
      .flatMap(h => semanticItem(h, active))
      .distinctBy(_.evidenceId)
      .filterNot(s => graph.exists(_.evidenceId == s.evidenceId))
    val ids = researcherIds.filter(IdFormat.isResearcherId).distinct
    val notActive = (hits.size - hits.flatMap(h => semanticItem(h, active)).size).toLong
    def bundle(g: Vector[EvidenceItem], s: Vector[EvidenceItem]): Either[String, EvidenceBundle] =
      StableIds.bundleId(queryId, (g ++ s).map(_.evidenceId)).left.map(_.message).map { bid =>
        EvidenceBundle(
          bid,
          queryId,
          ids,
          window,
          g,
          s,
          identity.filter((k, _) => ids.contains(k)),
          provenance.copy(
            schemaVersion = SchemaVersions.EvidenceBundle.current,
            counters = Map(
              "graphItems" -> g.size.toLong,
              "semanticItems" -> s.size.toLong,
              "graphItemsDropped" -> (graphAll.size - g.size).toLong,
              "semanticItemsDropped" -> (semanticAll.size - s.size).toLong,
              "semanticHitsNotActiveSnapshot" -> notActive,
              "factsRefused" -> bad.size.toLong
            )
          )
        )
      }
    def bytes(b: EvidenceBundle) = ScholarPickler.write(b).getBytes(StandardCharsets.UTF_8).length
    def fit(g: Vector[EvidenceItem], s: Vector[EvidenceItem]): Either[String, EvidenceBundle] =
      bundle(g, s).flatMap { b =>
        if (bytes(b) <= limits.maxBundleBytes) Right(b)
        else if (s.nonEmpty) fit(g, s.dropRight(1))
        else if (g.nonEmpty) fit(g.dropRight(1), s)
        else Left("the evidence bundle cannot be bounded")
      }
    fit(graph, semanticAll).flatMap { b =>
      summon[Validator[EvidenceBundle]].validate(b) match {
        case vs if vs.nonEmpty =>
          Left(
            s"the evidence bundle is invalid: ${vs.take(3).map(v => s"${v.path} ${v.code}").mkString(", ")}"
          )
        case _ =>
          val droppedGraph = graphAll.size - b.graphEvidence.size
          val droppedSemantic = semanticAll.size - b.semanticContext.size
          val skippedHits = notActive
          def note(t: String, counter: String) = GapNote(t, Vector(GapSource.Bundle(counter)))
          Right(
            Built(
              b,
              (if (droppedGraph > 0)
                 Vector(
                   note(
                     s"$droppedGraph graph fact(s) did not fit the evidence bound and are not used.",
                     "graphItemsDropped"
                   )
                 )
               else Vector.empty) ++
                (if (droppedSemantic > 0)
                   Vector(
                     note(
                       s"$droppedSemantic semantic hit(s) did not fit the evidence bound.",
                       "semanticItemsDropped"
                     )
                   )
                 else Vector.empty) ++
                (if (skippedHits > 0)
                   Vector(
                     note(
                       s"$skippedHits semantic hit(s) are not from the active snapshot and are not used.",
                       "semanticHitsNotActiveSnapshot"
                     )
                   )
                 else Vector.empty) ++
                (if (bad.nonEmpty)
                   Vector(
                     note(
                       s"${bad.size} fact(s) could not be recorded as evidence and are not used.",
                       "factsRefused"
                     )
                   )
                 else Vector.empty)
            )
          )
      }
    }
  }
}
