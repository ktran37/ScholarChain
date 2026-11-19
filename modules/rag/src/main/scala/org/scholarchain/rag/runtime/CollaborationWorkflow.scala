package org.scholarchain.rag.runtime

import java.time.Instant

import scala.collection.mutable
import scala.util.control.NonFatal

import org.scholarchain.core.*
import org.scholarchain.rag.context.{SemanticContext, SemanticDocuments, SemanticFailure}
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.safety.{PortFaults, SafeText, UntrustedText}
import org.scholarchain.storage.api.*

/** The storageApi ports and the language model the workflow runs on. Tests and local runs pass
  * in-memory fakes and `LocalLanguageModel`; no adapter is built here.
  */
final case class RagPorts(
    graph: GraphQuery,
    store: KeyValueStore,
    model: LanguageModel,
    semantic: Option[SemanticPorts] = None
)

/** Deterministic graph retrieval, reported apart from semantic retrieval (gate: "evaluated
  * separately").
  */
final case class GraphRetrievalReport(
    calls: Vector[GraphCallRecord],
    factsByKind: Map[String, Long],
    evidenceIds: Vector[String],
    storeFaults: Vector[String]
)

/** Semantic retrieval, reported apart from graph retrieval.
  *
  * @param failure
  *   the fixed text of `failureKind` (never a port error's text, Phase 11 repair 16)
  * @param failureKind
  *   why there is no semantic context, as a typed code (`rag-port-failure/1`)
  */
final case class SemanticRetrievalReport(
    indexes: Vector[String],
    hits: Int,
    omittedHits: Int,
    rejected: Vector[String],
    evidenceIds: Vector[String],
    failure: Option[String],
    failureKind: Option[SemanticFailure] = None
)

/** Everything one question produced. `response` always passes `Contracts.write`; an abstention is a
  * response whose summary starts with `ABSTAINED:` and whose claims state only what is verified
  * (for example the candidates of an ambiguous name).
  *
  * @param modelFailure
  *   the typed signal that the question abstained because a language model call failed (Phase 11
  *   repair 01, P11-R1-01): `Some(code)` exactly when the planner or the synthesis call ended
  *   without usable output, `None` for every other outcome (an answer, and every evidence,
  *   identity, coverage, budget or verification abstention). The abstention reason is then
  *   `planner: model failure <CODE>: <fixed text>` or `synthesis: model failure <CODE>: <fixed
  *   text>` (`ModelFailure.reason`); the code is also the failing attempt's only `violations` entry
  *   in the audit. `code.retryable` is true for `MODEL_TRANSIENT` only. No provider text is in any
  *   of them.
  */
final case class RagOutcome(
    queryId: String,
    response: AnswerResponse,
    abstained: Boolean,
    abstentionReason: Option[String],
    plan: Option[QueryPlan],
    resolutions: Vector[NameResolution],
    bundle: Option[EvidenceBundle],
    semanticContext: Option[SemanticContext],
    claims: Vector[VerifiedClaim],
    gaps: Vector[String],
    audit: QueryAudit,
    auditStored: Either[String, Unit],
    graphRetrieval: GraphRetrievalReport,
    semanticRetrieval: SemanticRetrievalReport,
    modelFailure: Option[ModelFailure] = None
)

/** The end-to-end entry point of the Phase 9 runtime (`rag-workflow/11`): question to
  * `AnswerResponse` plus audit record, through the ten stages:
  *
  * {{{
  *  1 QueryPlanner          question -> QueryPlan (model, rag-plan-output-v1, allowlisted operations)
  *  2 ResearcherResolver    names -> canonical IDs or abstention with candidates
  *  3 metrics               researcher-metrics, component, community, bridges, coreness (active run)
  *  4 paths                 stored path evidence or bounded template search; direct coauthors
  *  5 communities           community, bridge measures, neighbouring communities
  *  6 SemanticStage         S3 Vectors context, active run and model only, SEMANTIC_ONLY
  *  7 EvidenceBuilder       bounded EvidenceBundle, graph facts apart from semantic context
  *  8 AnswerSynthesis       claims with evidence IDs and assertions (model, rag-synthesis-output-v1)
  *  9 ClaimVerifier         every assertion and number checked against the bundle
  * 10 audit                 bundle and audit record through KeyValueStore
  * }}}
  *
  * Changes from `/1` (Phase 9 repair 01): the question-coverage check after planning
  * (`QuestionCoverage`: a name the planner did not read abstains with its candidates; unread words
  * in a global ranking are stated as not applied); no synthesis call when no evidence item fits the
  * context budget; a tie note in rankings; the bundle write is attempted first and its failure is
  * recorded in the audit, which is always attempted (O4); the audit's `graphElementRunIds` holds
  * every run the graph templates returned (D1).
  *
  * Changes from `/3` (Phase 9 repair 07): gap notes are `GapNote`s rendered after the bundle is
  * built, each note that states a number citing its evidence IDs, plan or configuration items
  * (`rag-gap-notes/1`, human decision 2026-11-15, P9-F10); every stored or user string of the
  * answer and the audit reasons goes through the safe-text rule (`rag-safe-text/1`: gap notes,
  * `ResearcherAnswer.displayName`, candidate lines' institutions, query names in abstention
  * reasons; review round 1 finding 4, P9-F28); question coverage `/3` (every probe resolved,
  * alternatives that match no researcher abstain, place phrases that are researcher names are not
  * places; finding 2, P9-F30); the audit's `ruleVersions` names the local model's planner and
  * synthesis rules when the local model answered (finding 7) and the safe-text and gap-note rules;
  * the removed-claims count lists the claim IDs.
  *
  * Changes from `/4` (Phase 9 repair 09): question coverage `/4` (P9-F32): every unread run is
  * checked against the graph as a name and word by word, within `QuestionCoverage.MaxLookups`
  * lookups; a run not checked within the bound makes the question abstain
  * (`QuestionCoverage.UncheckedReason`), so `UnreadNote` is stated only for checked words; the
  * safe-text rule is `rag-safe-text/2` (P9-F31).
  *
  * Changes from `/5` (Phase 9 repair 11, code review round 2): question coverage `/5` (N1: the
  * vocabulary words next to an unread run are looked up alone and with the run, and capitalised
  * vocabulary words that do not start a sentence are looked up; N2: outside a global who/which
  * question, an unread run that matches no researcher makes the question abstain); the summary
  * states the coverage and window notes first and the per-word notes (common words, places) last,
  * and says how many notes it does not show (N3, `AnswerAssembler.MaxSummaryGaps`); the
  * unread-words note is stated whatever the request's constraints (N4).
  *
  * Changes from `/6` (Phase 9 repair 13, code review round 3): question coverage `/6` (R3-1, human
  * decision 2026-11-15 "Narrowed fix": outside a global who/which question, a ranking plan that
  * resolved no researcher abstains when the question refers to one particular person, a pronoun
  * with no antecedent or a person slot such as "X's coauthors", "coauthors of X", "worked with X",
  * "does X have" whose filler the plan did not resolve, `QuestionCoverage.personReason`; a
  * lower-case `family, given` is checked as a unit); "1 more note is not shown." in the singular
  * (R3-5).
  *
  * Changes from `/7` (Phase 9 repair 15, test-engineer repair 14 R14-4, human decision 2026-11-15
  * "Extend the rule"): question coverage `/7`: the person-reference abstention applies to every
  * ranking that resolved no researcher, also inside a global who/which question ("Which of her
  * coauthors ...", "Who are her coauthors ...", "Which coauthors of May ..." when May resolves to
  * nobody); the interrogative "who" is an antecedent of a later "they"/"their" outside its own
  * phrase, so "Who has the most coauthors and what are their topics?" is answered; inside a
  * who/which question the reason does not say it is not one.
  *
  * Changes from `/8` (Phase 9 repair 17, code review round 4, human decision 2026-11-15 "Fix R4-1
  * and R4-2"): question coverage `/8`: an object pronoun after a co-participant preposition ("with
  * her", "with them") or after the "of" of a relation noun takes no antecedent from its own clause,
  * so "Which researcher has the most joint publications with her ..." abstains (R4-1); the
  * interrogative's own phrase is only a pronoun directly after the copula or partitive, so "Who are
  * the top 10 by their publication count ..." is answered as the ranking (R4-2); the person reason
  * takes its who/which wording from whether the question asks "who", "whom" or "which"
  * (`QuestionCoverage.asksForResearchers`), not from `Probing.global`, so a "Who is ..." ranking
  * whose plan has a semantic step no longer says it is not a who/which question (R4-4); the wording
  * of every other question is unchanged.
  *
  * Changes from `/9` (Phase 9 repair 19, code review round 5, human decision 2026-11-15 "Fix
  * R5-1"): question coverage `/9`, with no change to this file's code: a pronoun in a partitive
  * "who among"/"who of" phrase before its next verb, or directly after an "of" in a copular "who
  * are"/"who is" phrase, is in the interrogative's own phrase, so "Who are the most prolific of
  * their coauthors ..." and "Who among the coauthors of their group has the most papers ..."
  * abstain with the person reason (R5-1; it only adds abstentions compared with coverage `/8`);
  * "write", "wrote" and "written" are question vocabulary, so "List the authors that wrote the most
  * papers ..." is no longer refused by N2 and "Who wrote ..." states no unread-words note for
  * "wrote" (INFO R5-3). The N2 reason and every abstention reason text are unchanged, byte for
  * byte.
  *
  * The workflow abstains (and still audits) when: the request is invalid; there is no active run;
  * the planner fails or no allowlisted operation fits; a name is not RESOLVED, or the question
  * holds a name the planner did not read that matches a researcher, or words the planner did not
  * read that the coverage check could not all resolve within its bound, or (outside a global
  * who/which question) an unread word that matches no researcher; an operation lacks the
  * researchers it needs; a ranking that resolved no researcher would answer a question that refers
  * to one particular person (since `/8` also inside a global who/which question); the years are
  * outside every configured window; no graph evidence was found for a graph question; no evidence
  * item fits the context budget; synthesis fails after its bounded attempts; or no claim survives
  * verification.
  *
  * @param clock
  *   wall clock of the query ID, `createdAt` and the audit TTL
  * @param nanoTime
  *   monotonic clock of the latencies
  */
final class CollaborationWorkflow(
    ports: RagPorts,
    settings: RagSettings,
    clock: () => Instant = () => Instant.now(),
    nanoTime: () => Long = () => System.nanoTime()
) {

  private val SessionRe = "^[A-Za-z0-9._:-]{1,128}$".r

  def answer(req: RagRequest): RagOutcome = new Run(req).go()

  private final class Run(req: RagRequest) {

    private val t0 = nanoTime()
    private val now = clock()
    private val sessionId = Option(req)
      .map(_.sessionId)
      .filter(s => s != null && SessionRe.matches(s))
      .getOrElse("invalid-session")
    private val question = Option(req).flatMap(r => Option(r.question)).getOrElse("")
    private val queryId = CollaborationWorkflow.queryId(sessionId, question, now)
    private val graph = new BoundedGraph(ports.graph, settings.queryTimeoutMs, nanoTime)
    private val store = new RunScopedStore(ports.store, settings.tables)
    private val latency = mutable.LinkedHashMap.empty[String, Long]
    private val calls = Vector.newBuilder[ModelCallRecord]
    private val gaps = Vector.newBuilder[GapNote]
    // the summary states these notes first (coverage of the whole answer: unread words, windows)
    // and these last (one note per word: common words, places), N3
    private val leadGaps = mutable.LinkedHashSet.empty[GapNote]
    private val wordGaps = mutable.LinkedHashSet.empty[GapNote]
    private def wordGap(n: GapNote): Unit = { gaps += n; wordGaps += n }
    private def leadGap(n: GapNote): Unit = { gaps += n; leadGaps += n }

    private var active: Option[ActiveRun] = None
    private var plan: Option[QueryPlan] = None
    private var plannerFailure: Option[String] = None
    private var modelFailure: Option[ModelFailure] = None
    private var resolutions = Vector.empty[NameResolution]
    private var semantic: Option[SemanticContext] = None
    private var semanticFailure: Option[SemanticFailure] = None
    private var semanticIndexes = Vector.empty[String]

    private def stage[A](name: String)(body: => A): A = {
      val s = nanoTime()
      try body
      finally latency(name) = latency.getOrElse(name, 0L) + (nanoTime() - s) / 1000000L
    }

    // the live client's choices outside the configuration (review P13B-R5-03); None for the local
    // model, so a local query's audit and run ID are unchanged. A descriptor that is not valid, or
    // a client that throws, is recorded as the fixed `ClientDescriptor.Invalid`. A model whose ID
    // is not `LocalLanguageModel.ModelId` (null, or an ID that throws, included) and that reports
    // no descriptor, for example a wrapper that does not forward it, is also recorded as
    // `ClientDescriptor.Invalid` (review P13B-R6-03): never a silent v1 audit with a local-style
    // run ID.
    private val client: Option[ClientDescriptor] =
      Option(ports.model).flatMap { m =>
        val reported =
          (try Option(m.clientDescriptor).flatten
          catch { case NonFatal(_) => Some(ClientDescriptor.Invalid) })
            .map(d => if (ClientDescriptor.valid(d)) d else ClientDescriptor.Invalid)
        def local: Boolean =
          try m.modelId == LocalLanguageModel.ModelId
          catch { case NonFatal(_) => false }
        reported.orElse(Option.when(!local)(ClientDescriptor.Invalid))
      }

    // with a live client the descriptor enters the run ID: two answers made with other client
    // choices (effort, structured outputs, API version, turn or hint rules) get other run IDs
    private val runDigest: String = client.fold(settings.configDigest)(d =>
      Hashing.textHash(s"${settings.configDigest}\n${ClientDescriptor.canonical(d)}")
    )

    private val queryRunId: String = StableIds
      .runId(
        "rag-query",
        RagVersions.Workflow,
        Hashing.textHash(s"$sessionId\n$queryId\n$question"),
        runDigest,
        1
      )
      .getOrElse("run-" + Hashing.hash32("rag-query-fallback/v1", queryId))

    private def provenance: Provenance = Provenance(
      SchemaVersions.AnswerResponse.current,
      SourceType.DERIVED,
      active.map(_.sourceVersion).getOrElse("no-active-run"),
      queryId,
      s"query:$queryId",
      RagVersions.Workflow,
      queryRunId
    )

    def go(): RagOutcome =
      try steps()
      catch {
        case NonFatal(e) =>
          finish(abstain(s"internal fault: ${e.getClass.getSimpleName}"), None, Vector.empty)
      }

    // ---- the stages -----------------------------------------------------------------------------

    private def steps(): RagOutcome = {
      val requestProblem = stage("request") {
        if (req == null) Some("no request")
        else if (!SessionRe.matches(Option(req.sessionId).getOrElse("")))
          Some("the session ID must be 1 to 128 of [A-Za-z0-9._:-]")
        else if (question.trim.isEmpty) Some("the question is blank")
        else if (question.length > settings.limits.maxQuestionChars)
          Some(s"the question is longer than ${settings.limits.maxQuestionChars} characters")
        else None
      }
      requestProblem match {
        case Some(p) => return finish(abstain(p), None, Vector.empty)
        case None    => ()
      }
      stage("activeRun")(store.activeRun()) match {
        case Left(why) => return finish(abstain(s"no active run: $why"), None, Vector.empty)
        case Right(a)  => active = Some(a)
      }
      val run = active.get
      val planned = stage("planner") {
        val r = QueryPlanner.run(queryId, req, ports.model, settings, provenance)
        r.record.foreach(calls += _)
        modelFailure = r.modelFailure
        r.plan
      }
      val pq = planned match {
        case Left(why) =>
          plannerFailure = Some(why); return finish(abstain(why), None, Vector.empty)
        case Right(p) => p
      }
      val resolver = new ResearcherResolver(graph, store, settings.limits)
      // a place phrase that is a researcher name of the graph is not a place (coverage /3); the
      // lookup is the parameterized researchers-by-name template, never query text
      val knownNames: Set[String] = stage("coverage") {
        val ps = CoverageLists.places(question)
        if (ps.isEmpty) Right(Vector.empty)
        else resolver.resolve(ps.map(QuestionCoverage.bare), run).map(ps.zip(_))
      } match {
        case Left(why) =>
          return finish(abstain(s"identity resolution failed: $why"), None, Vector.empty)
        case Right(rs) =>
          rs.collect { case (pl, r) if r.decision != NameDecision.NOT_FOUND => pl }.toSet
      }
      // a place is never a topic filter (rag-question-coverage/2, P9-F21)
      val (p, placeTopicNotes) = QuestionCoverage.withoutPlaceTopics(question, pq.plan, knownNames)
      plan = Some(p)
      placeTopicNotes.foreach(n => wordGap(GapNote(n)))
      val ops = p.operations.toSet
      import QueryOperation.*

      resolutions = stage("resolver")(resolver.resolve(p.researcherNames, run)) match {
        case Left(why) =>
          return finish(abstain(s"identity resolution failed: $why"), None, Vector.empty)
        case Right(rs) => rs
      }
      // words of the question that no part of the plan reads (QuestionCoverage): a run that
      // matches a researcher makes the question abstain with its candidates (P9-F02)
      val unreadRuns = QuestionCoverage.unread(question, p)
      // places are not probed as names (the answer notes them); every other unread run is a probe
      // (rag-question-coverage/4); the probing also says whether the question is a global
      // who/which question (/5)
      val probing = QuestionCoverage.probing(question, p, unreadRuns, knownNames)
      probing.notes.foreach(n => wordGap(GapNote(n)))
      def planName(x: String) =
        p.researcherNames.exists(n => NameFold.normalizeName(n) == NameFold.normalizeName(x))
      val probes = probing.probes.filterNot(planName)
      // capitalised vocabulary words that do not start a sentence may be surnames (/5, N1)
      val vocabulary = QuestionCoverage.vocabulary(question, p, knownNames).filterNot(planName)
      // every unread run is checked as a name, word by word, and with the vocabulary words next to
      // it, within a bound of lookups (rag-question-coverage/4 and /5, P9-F32, N1)
      val checked = stage("coverage") {
        QuestionCoverage.check(
          probes,
          names => resolver.resolve(names, run),
          vocabulary,
          QuestionCoverage.around(question, p)
        )
      } match {
        case Left(why) =>
          return finish(abstain(s"identity resolution failed: $why"), None, Vector.empty)
        case Right(c) => c
      }
      val probedAll = checked.lookups
      // a lookup that matches a researcher is a name; an unread run that matches none is an
      // ordinary word in a global who/which question (noted when it is a listed common word),
      // except an alternative the question asks about (rag-question-coverage/3, human decision
      // 2026-11-15); outside a global who/which question it makes the question abstain
      // (rag-question-coverage/5, N2, human decision 2026-11-15 "Abstain when not a who/which")
      val notFound = probedAll.filter(_._2.decision == NameDecision.NOT_FOUND)
      notFound
        .filter((x, _) => probing.ordinaryIfNotFound.contains(x))
        .foreach((x, _) => wordGap(GapNote(QuestionCoverage.commonWordNote(x))))
      val notFoundRuns = notFound.filter((x, _) => probes.contains(x))
      val missingAlternatives =
        notFoundRuns.filter((x, _) => probing.alternatives.contains(x)).map(_._2)
      val missingWords =
        if (probing.global) Vector.empty
        else notFoundRuns.filterNot((x, _) => probing.alternatives.contains(x)).map(_._2)
      val probed = probedAll.map(_._2).filter(_.decision != NameDecision.NOT_FOUND)
      resolutions = resolutions ++ probed ++ missingAlternatives ++ missingWords
      val unresolved = resolutions.filter(_.decision != NameDecision.RESOLVED) ++
        probed.filter(_.decision == NameDecision.RESOLVED)
      if (unresolved.nonEmpty)
        return identityAbstention(
          unresolved,
          probed ++ missingAlternatives ++ missingWords,
          run,
          missingAlternatives.toSet
        )
      // an unread run not checked within the bound is never read as naming no researcher
      if (checked.unchecked.nonEmpty)
        return finish(abstain(QuestionCoverage.UncheckedReason), None, Vector.empty)
      val resolved = resolutions.flatMap(_.resolved).distinctBy(_.researcherId)
      // stated whatever the request's constraints: they never filter by the unread words (N4)
      val unreadNote = unreadRuns.nonEmpty
      val needsOne =
        Vector(DIRECT_COAUTHORS, COMPONENT_LOOKUP, COMMUNITY_COMPARISON, TEMPORAL_COMPARISON)
          .filter(ops)
      // A ranking over every researcher of the window only when no researcher is named; with named
      // researchers the stored values of those researchers answer (a comparison among them).
      val ranking = resolved.isEmpty && (ops(RESEARCHER_RANKING) || ops(MAXIMUM_TEAM_SIZE) || ops(
        BRIDGE_RANKING
      ))
      if (ops(SHORTEST_PATH) && resolved.size != 2)
        return finish(
          abstain(
            s"a shortest path needs exactly two resolved researchers; the question names ${resolved.size}"
          ),
          None,
          Vector.empty
        )
      if (needsOne.nonEmpty && resolved.isEmpty)
        return finish(
          abstain(s"${needsOne.mkString(", ")} needs at least one named researcher"),
          None,
          Vector.empty
        )
      // a ranking that resolved no researcher does not answer a question that refers to one
      // particular person (rag-question-coverage/6, review round 3 R3-1, human decision 2026-11-15
      // "Narrowed fix"), also inside a global who/which question (rag-question-coverage/7, R14-4,
      // human decision 2026-11-15 "Extend the rule"; the interrogative is an antecedent of a later
      // "they"/"their"); a ranking that points at nobody ("List the top 10 researchers by ...",
      // "Who has the most coauthors and what are their topics?") is still answered
      // (rag-question-coverage/8, R4-1 and R4-2: clause locality of an object pronoun, the own
      // phrase directly after the copula; R4-4: the who/which wording follows the question, not
      // `probing.global`, which is false when the plan has a semantic step; rag-question-coverage/9,
      // R5-1: the partitive own phrase up to the next verb, a copular "of" before the pronoun)
      if (ranking) {
        val refs = QuestionCoverage.personReferences(question, p)
        if (refs.nonEmpty)
          return finish(
            abstain(
              QuestionCoverage.personReason(refs, QuestionCoverage.asksForResearchers(question))
            ),
            None,
            Vector.empty
          )
      }

      val (windows, notes) =
        Windows.choose(p.constraints, settings.windows, ops(TEMPORAL_COMPARISON)) match {
          case Left(why) => return finish(abstain(why), None, Vector.empty)
          case Right(x)  => x
        }
      notes.foreach(leadGap)
      val primary = windows.last
      val stages = new GraphStages(graph, store, settings, run)
      def collect(name: String)(body: => Either[String, StageOutput]): Vector[EvidenceFact] =
        stage(name)(body) match {
          case Left(why) =>
            gaps += GapNote(s"$name: $why", Vector(GapSource.Stage(name))); Vector.empty
          case Right(o) => o.gaps.foreach(gaps += _); o.facts
        }
      def each(name: String)(
          f: (IdentityFact, TimeWindow) => Either[String, StageOutput],
          ws: Vector[TimeWindow] = Vector(primary)
      ) =
        collect(name)(resolved.foldLeft[Either[String, StageOutput]](Right(StageOutput.empty)) {
          (acc, r) =>
            ws.foldLeft(acc)((a, w) => a.flatMap(o => f(r, w).map(o ++ _)))
        })

      val identityFacts: Vector[EvidenceFact] = resolved
      val metricFacts =
        if (resolved.nonEmpty)
          each("metrics")(
            stages.metrics,
            if (ops(TEMPORAL_COMPARISON)) windows else Vector(primary)
          )
        else Vector.empty
      val teamWorks =
        if (ops(MAXIMUM_TEAM_SIZE) && resolved.nonEmpty)
          collect("publications")(stages.publications(metricFacts.collect { case m: MetricFact =>
            m
          }))
        else Vector.empty
      val componentFacts =
        if (ops(COMPONENT_LOOKUP)) each("components")(stages.component) else Vector.empty
      val communityFacts =
        if (ops(COMMUNITY_COMPARISON) || p.analysis.includeCommunities)
          each("communities")(stages.community) ++ each("neighbourCommunities")(
            stages.neighborCommunities
          )
        else Vector.empty
      val bridgeFacts =
        if (
          (ops(BRIDGE_RANKING) || ops(
            COMMUNITY_COMPARISON
          ) || p.analysis.includeBridgeMetrics) && resolved.nonEmpty
        )
          each("bridges")(stages.bridge) ++ each("coreness")(stages.coreness)
        else Vector.empty
      val coauthorFacts =
        if (ops(DIRECT_COAUTHORS)) each("coauthors")(stages.coauthors) else Vector.empty
      val pathFacts =
        if (ops(SHORTEST_PATH))
          collect("paths")(
            stages.path(
              resolved(0),
              resolved(1),
              primary,
              math.min(p.retrieval.maxPathDepth, settings.limits.maxPathDepth)
            )
          )
        else Vector.empty
      val rankingFacts =
        if (ranking) {
          val metric = p.analysis.rankingMetric.getOrElse(
            if (ops(MAXIMUM_TEAM_SIZE)) CollaborationMetric.MAXIMUM_COAUTHORS_ON_ONE_PAPER
            else if (ops(BRIDGE_RANKING)) CollaborationMetric.BRIDGE_SCORE
            else CollaborationMetric.DISTINCT_COAUTHOR_COUNT
          )
          if (unreadNote) leadGap(GapNote(QuestionCoverage.UnreadNote))
          collect("ranking")(stages.ranking(metric, primary, p.constraints, pq.limit))
        } else Vector.empty
      val graphFacts =
        metricFacts ++ teamWorks ++ componentFacts ++ communityFacts ++ bridgeFacts ++ coauthorFacts ++ pathFacts ++ rankingFacts

      val rankedIds = rankingFacts.collect { case r: RankingFact =>
        r.entries.map(_.researcherId)
      }.flatten
      stage("semantic") {
        semanticIndexes =
          SemanticStage.requests(p, resolved.map(_.researcherId), Some(primary)).map(_.indexId)
        SemanticStage.run(
          ports.semantic,
          p,
          resolved.map(_.researcherId),
          Some(primary),
          run,
          settings
        ) match {
          // a fixed code and text only, never a port error's text (rag-port-failure/1, repair 16)
          case Left(f) =>
            semanticFailure = Some(f);
            gaps += GapNote(s"No semantic context: ${f.text}.", Vector(GapSource.Stage("semantic")))
          case Right(c) => semantic = Some(c)
        }
      }

      val allFacts = identityFacts ++ graphFacts
      val built = stage("evidence") {
        EvidenceBuilder.build(
          queryId,
          allFacts,
          semantic,
          resolved.map(r => r.researcherId -> ResearcherResolver.confidence(r)).toMap,
          resolved.map(_.researcherId) ++ rankedIds,
          Some(primary),
          run,
          provenance,
          settings.limits
        )
      } match {
        case Left(why) => return finish(abstain(why), None, Vector.empty)
        case Right(b)  => b
      }
      built.gaps.foreach(gaps += _)
      val bundle = built.bundle
      val semanticOnly =
        ops.subsetOf(Set(SEMANTIC_EXPLANATION, TOPIC_FILTER, INSTITUTION_FILTER)) && !ranking
      if (graphFacts.isEmpty && !semanticOnly)
        return finish(
          abstain("insufficient evidence: no stored graph fact answers the question"),
          Some(bundle),
          Vector.empty
        )
      if (semanticOnly && bundle.semanticContext.isEmpty && graphFacts.isEmpty && resolved.isEmpty)
        return finish(
          abstain("insufficient evidence: no semantic context matches the question"),
          Some(bundle),
          Vector.empty
        )

      val input =
        AnswerSynthesis.input(p, windows, bundle, semantic, renderedGaps(Some(bundle)), settings)
      // P9-F15: a context budget too small for any evidence item is not a model call
      if (
        input.graphEvidence.isEmpty && input.semanticContext.forall(_.hits.isEmpty) &&
        (bundle.graphEvidence.nonEmpty || bundle.semanticContext.nonEmpty)
      )
        return finish(
          abstain(
            "insufficient context budget: no evidence item fits retrieval.contextTokenBudget, so the model is not called"
          ),
          Some(bundle),
          Vector.empty
        )
      val drafts = stage("synthesis")(AnswerSynthesis.run(input, ports.model, settings)) match {
        case Left(f) =>
          calls += f.record
          modelFailure = Some(f.code)
          return finish(abstain(s"synthesis: ${f.reason}"), Some(bundle), Vector.empty)
        case Right((out, rec)) => calls += rec; out.claims
      }
      val verified = stage("verification")(ClaimVerifier.verify(bundle, drafts))
      if (!verified.exists(_.kept))
        return finish(
          abstain("no claim of the answer is supported by the evidence bundle"),
          Some(bundle),
          verified
        )
      finish(answerOf(verified, bundle, run, resolved), Some(bundle), verified)
    }

    /** The gap notes as stated, citing the evidence IDs of `bundle` (P9-F10), in the order found.
      */
    private def renderedGaps(bundle: Option[EvidenceBundle]): Vector[String] =
      render(gaps.result(), bundle)

    /** The gap notes in the summary's order (N3): the notes on the whole answer's coverage (unread
      * words, windows) first, the one-per-word notes (common words, places) last, every other note
      * between them in the order found.
      */
    private def summaryGaps(bundle: Option[EvidenceBundle]): Vector[String] = {
      val all = gaps.result()
      val lead = all.filter(leadGaps)
      val word = all.filter(n => wordGaps(n) && !leadGaps(n))
      render(lead ++ all.filterNot(n => leadGaps(n) || wordGaps(n)) ++ word, bundle)
    }

    private def render(ns: Vector[GapNote], bundle: Option[EvidenceBundle]): Vector[String] = {
      val ids: Map[EvidenceFact, String] = bundle.toVector
        .flatMap(_.graphEvidence)
        .flatMap(i => EvidenceFact.decode(i).map(_ -> i.evidenceId))
        .toMap
      ns.map(GapNote.render(_, ids.get, bundle.map(_.bundleId))).distinct
    }

    // ---- abstention -----------------------------------------------------------------------------

    private def abstain(reason: String): (AnswerResponse, Option[String]) =
      (
        AnswerAssembler.abstention(queryId, reason, Vector.empty, Vector.empty, provenance),
        Some(reason)
      )

    /** Abstains for names that did not resolve (and names the planner did not read, `unread`; of
      * them, `alternatives` are NOT_FOUND alternatives the question asks about, and every other
      * NOT_FOUND one is an unread word outside a global who/which question), listing the candidates
      * as verified claims.
      */
    private def identityAbstention(
        unresolved: Vector[NameResolution],
        unread: Vector[NameResolution],
        run: ActiveRun,
        alternatives: Set[NameResolution]
    ): RagOutcome = {
      val candidates =
        unresolved.flatMap(_.candidates).distinctBy(c => (c.queryName, c.researcherId))
      val built = EvidenceBuilder.build(
        queryId,
        candidates,
        None,
        candidates.map(c => c.researcherId -> ResearcherResolver.confidence(c)).toMap,
        candidates.map(_.researcherId),
        None,
        run,
        provenance,
        settings.limits
      )
      built match {
        case Left(why) => finish(abstain(why), None, Vector.empty)
        case Right(b)  =>
          val ids = b.bundle.graphEvidence.flatMap(i =>
            EvidenceFact.decode(i).collect { case f: IdentityFact => (f, i.evidenceId) }
          )
          // the candidate line is the canonical rendering of its identity (rag-claim-render/2)
          val drafts = ids.flatMap { (f, id) =>
            val as = Vector(
              ClaimAssertion(
                AssertionKind.IDENTITY,
                researcherId = Some(f.researcherId),
                value = Some(f.displayName)
              )
            )
            ClaimRender.canonical(as, Vector(f)).toOption.map(ClaimDraft(_, Vector(id), as))
          }
          val verified = ClaimVerifier.verify(b.bundle, drafts)
          // the user's name only when safe text (the safe-text rule, review round 1 finding 5)
          def q(u: NameResolution) =
            SafeText.queryName(u.queryName).fold(ClaimRender.QueryUnsafe.toLowerCase)(x => s"'$x'")
          val reason = unresolved
            .map(u =>
              if (alternatives.contains(u))
                s"the question names ${q(u)} as an alternative it asks about, and no researcher in the graph matches it (${u.reason})"
              else if (unread.contains(u) && u.decision == NameDecision.NOT_FOUND)
                s"the planner did not read ${q(u)}, and no researcher in the graph matches it; the question is not a who/which question over all researchers, so it is not answered as if the word named nobody (${u.reason})"
              else if (unread.contains(u))
                s"the planner did not read ${q(u)}, which matches a researcher name (${u.decision}: ${u.reason})"
              else s"${q(u)} is ${u.decision} (${u.reason})"
            )
            .mkString("; ")
          val context = ids.map((f, _) => AnswerAssembler.candidateLine(f))
          val response = AnswerAssembler.abstention(
            queryId,
            s"the researcher identity is not certain: $reason. Name the researcher by ID or add details to choose one.",
            context,
            verified.map(v => AnswerAssembler.claim(v, run, provenance)),
            provenance
          )
          finish((response, Some(s"identity: $reason")), Some(b.bundle), verified)
      }
    }

    // ---- answer ---------------------------------------------------------------------------------

    private def answerOf(
        verified: Vector[VerifiedClaim],
        bundle: EvidenceBundle,
        run: ActiveRun,
        resolved: Vector[IdentityFact]
    ): (AnswerResponse, Option[String]) =
      (
        AnswerAssembler
          .answer(queryId, verified, bundle, run, plan.get, summaryGaps(Some(bundle)), provenance),
        None
      )

    // ---- audit ----------------------------------------------------------------------------------

    private def finish(
        result: (AnswerResponse, Option[String]),
        bundle: Option[EvidenceBundle],
        verified: Vector[VerifiedClaim]
    ): RagOutcome = {
      val (draftResponse, abstention) = result
      val response = Contracts.write(draftResponse) match {
        case Right(_) => draftResponse
        case Left(vs) =>
          AnswerAssembler.abstention(
            queryId,
            s"the answer did not pass the answer contract (${vs.take(2).map(_.code).mkString(", ")})",
            Vector.empty,
            Vector.empty,
            provenance
          )
      }
      val responseJson = Contracts.write(response).getOrElse("")
      // the bundle is written first; a failed bundle write is recorded in the audit, which is
      // still written (O4)
      val bundleWrite = stage("audit") {
        bundle.fold[Either[String, ItemPutOutcome]](Right(ItemPutOutcome.Unchanged))(b =>
          new AuditWriter(ports.store, settings.tables).writeBundle(b, active.map(_.runId))
        )
      }
      val bundleFault = bundleWrite.left.toOption.map(why =>
        UntrustedText.clean(s"evidence bundle write failed: $why", 300)
      )
      val facts = bundle.toVector.flatMap(_.graphEvidence).flatMap(EvidenceFact.decode)
      val callsV = calls.result()
      val graphCalls = graph.records
      val auditSchema =
        if (client.isDefined) RagVersions.QueryAuditSchemaV2 else RagVersions.QueryAuditSchema
      val audit = QueryAudit(
        auditSchema,
        queryId,
        sessionId,
        queryRunId,
        Hashing.textHash(question),
        now.toString,
        RagVersions.Workflow,
        plan,
        plannerFailure,
        resolutions.map(r =>
          IdentityAudit(
            Hashing.textHash(r.queryName),
            r.decision,
            r.resolved.map(_.researcherId),
            r.candidates.map(_.researcherId)
          )
        ),
        resolutions.flatMap(_.resolved.map(_.researcherId)),
        bundle.map(_.bundleId),
        bundle.toVector.flatMap(_.graphEvidence.map(_.evidenceId)),
        bundle.toVector.flatMap(_.semanticContext.map(_.evidenceId)),
        facts
          .collect {
            case m: MetricFact    => m.metricVersion
            case b: BridgeFact    => b.measureVersion
            case c: CorenessFact  => c.algorithm
            case i: IdentityFact  => i.resolutionPolicyVersion
            case c: CommunityFact => c.policyVersion
            case c: ComponentFact => c.policyVersion
          }
          .filter(_.nonEmpty)
          .distinct
          .sorted,
        active.map(_.runId),
        active.map(_.sourceVersion),
        (facts
          .collect {
            case i: IdentityFact     => i.graphRunId
            case c: CoauthorEdgeFact => c.graphRunId
            case p: PublicationFact  => p.graphRunId
          } ++ graph.elementRunIds)
          .filter(_.nonEmpty)
          .distinct
          .sorted,
        callsV.map(c => PromptUse(c.promptId, c.promptSha256)).distinct,
        (RagVersions.schemas.map(s =>
          if (s == RagVersions.QueryAuditSchema) auditSchema else s
        ) ++ Vector(
          SchemaVersions.QueryPlan.current,
          SchemaVersions.EvidenceItem.current,
          SchemaVersions.EvidenceBundle.current,
          SchemaVersions.AnswerClaim.current,
          SchemaVersions.AnswerResponse.current,
          SemanticContext.SchemaVersion
        )).distinct,
        Vector(
          RagVersions.Workflow,
          RagVersions.Coverage,
          RagVersions.CoverageData(0),
          RagVersions.CoverageData(1),
          RagVersions.ClaimText,
          RagVersions.ClaimRender,
          RagVersions.Ranking,
          RagVersions.IdentityPolicy,
          RagVersions.NameFold,
          RagVersions.EvidenceRule,
          RagVersions.Verifier,
          RagVersions.GraphTemplateSet,
          RagVersions.FusionPolicy,
          RagVersions.TokenEstimate,
          UntrustedText.RuleVersion,
          RagVersions.SafeText,
          RagVersions.GapNotes
        ) ++ (
          // the local model's rules, when it answered (review round 1 finding 7)
          if (callsV.exists(_.modelId == LocalLanguageModel.ModelId))
            Vector(RagVersions.LocalPlannerRules, RagVersions.LocalSynthesisRules)
          else Vector.empty
        ) ++ (
          // the fixed failure codes and texts, whenever a model call had an attempt that was not
          // VALID or failed before any attempt (Phase 11 repair 01, P11-R1-01 and -02)
          if (callsV.exists(c => !c.succeeded || c.attempts.exists(_.outcome != "VALID")))
            Vector(ModelFailure.RuleVersion)
          else Vector.empty
        ) ++ (
          // the fixed port-failure texts, whenever a port call failed and one was stated (Phase 11
          // repair 16): a semantic failure other than "not configured", a refused or failed graph
          // call, a failed key-value read, or a failed evidence-bundle write; since repair 18
          // (P11-R2-03) also a bounded graph call that timed out, was refused as saturated, threw
          // or was interrupted (`<template>: <GraphCallFailure>: <detail>`), and a semantic hit
          // rejected with a fixed object-store text (`SemanticDocuments.StorageFaultTexts`)
          if (
            semanticFailure.exists(_ != SemanticFailure.NOT_CONFIGURED) ||
            graphCalls.exists(c =>
              c.outcome == "STORE_ERROR" || c.outcome == "QUERY_REFUSED" ||
                c.outcome == "TIMEOUT_OR_FAILURE"
            ) ||
            semantic.exists(
              _.rejected.exists(r =>
                r.reason == "DOCUMENT_UNAVAILABLE" &&
                  SemanticDocuments.StorageFaultTexts.contains(r.detail)
              )
            ) ||
            store.portFailures > 0 || bundleWrite.isLeft
          ) Vector(PortFaults.RuleVersion)
          else Vector.empty
        ),
        callsV,
        callsV.map(_.inputTokens).sum,
        callsV.map(_.outputTokens).sum,
        graphCalls,
        store.faults.take(50).map(UntrustedText.clean(_, 300)) ++ bundleFault.toVector,
        latency.toMap,
        (nanoTime() - t0) / 1000000L,
        verified.map(v =>
          ClaimAudit(
            v.claimId,
            v.status,
            Hashing.textHash(Option(v.draft.text).getOrElse("")),
            v.existingEvidenceIds,
            v.reasons.take(5).map(UntrustedText.clean(_, 300))
          )
        ),
        verified.groupBy(_.status.toString).map((k, v) => k -> v.size.toLong),
        abstention.isDefined,
        abstention.map(UntrustedText.clean(_, 1000)),
        Hashing.textHash(responseJson),
        client
      )
      val auditWrite = stage("audit") {
        new AuditWriter(ports.store, settings.tables)
          .writeAudit(audit, now, settings.limits.auditTtlSeconds)
      }
      val stored: Either[String, Unit] = (bundleWrite, auditWrite) match {
        case (Right(_), Right(_)) => Right(())
        case (Left(b), Right(_))  => Left(s"evidence bundle not stored (audit stored): $b")
        case (Right(_), Left(a))  => Left(a)
        case (Left(b), Left(a))   => Left(s"evidence bundle not stored: $b; audit not stored: $a")
      }
      val hits = semantic.toVector.flatMap(_.hits)
      RagOutcome(
        queryId,
        response,
        abstention.isDefined,
        abstention,
        plan,
        resolutions,
        bundle,
        semantic,
        verified,
        renderedGaps(bundle),
        audit.copy(stageLatencyMs = latency.toMap, totalLatencyMs = (nanoTime() - t0) / 1000000L),
        stored,
        GraphRetrievalReport(
          graphCalls,
          facts.groupBy(_.getClass.getSimpleName).map((k, v) => k -> v.size.toLong),
          bundle.toVector.flatMap(_.graphEvidence.map(_.evidenceId)),
          store.faults
        ),
        SemanticRetrievalReport(
          semanticIndexes,
          hits.size,
          semantic.map(_.omittedHits).getOrElse(0),
          semantic.toVector.flatMap(_.rejected.map(_.reason)),
          bundle.toVector.flatMap(_.semanticContext.map(_.evidenceId)),
          semanticFailure.map(_.text),
          semanticFailure
        ),
        modelFailure.filter(_ => abstention.isDefined)
      )
    }
  }
}

object CollaborationWorkflow {

  /** A time-sortable query ID: `qry-` + 13-digit epoch milliseconds + 16 hex of the session,
    * question and time (QuerySession orders the queries of a session by `queryId`).
    */
  def queryId(sessionId: String, question: String, at: Instant): String = {
    val ms = math.max(0L, at.toEpochMilli)
    "qry-" + "%013d".formatLocal(java.util.Locale.ROOT, ms) +
      Hashing.hash32("rag-query-id/v1", sessionId, question, ms.toString).take(16)
  }
}

/** Builds the response from verified claims (stated) and removed claims (labelled, text withheld).
  */
object AnswerAssembler {

  val Removed: String = "Removed: this claim is not supported by the evidence bundle."

  val Glossary: String =
    "Collaboration breadth is the number of distinct coauthors; collaboration intensity is the " +
      "weighted degree (joint publications summed over coauthors); team size is the largest number " +
      "of coauthors on one paper; connectivity is component membership and coauthorship paths; " +
      "bridge importance is the participation coefficient or sampled betweenness, which is not the " +
      "same as a high direct degree."

  /** Most gap notes the summary states; the number of the others is stated (N3). */
  val MaxSummaryGaps: Int = 8

  /** The sentence that states how many gap notes the summary does not show (N3; singular for one
    * note, review round 3 R3-5, `rag-workflow/7`).
    */
  def omittedGapsNote(n: Int): String =
    if (n == 1) "1 more note is not shown." else s"$n more notes are not shown."

  val TieNote: String =
    "Ties: researchers with equal stored values are listed in researcher ID order; that order is not a ranking among them."

  /** Stated when a kept ranking claim lists a researcher whose identity is not resolved (P9-F17);
    * from `rag-workflow/11` (Phase 11 repair 13) it also names a flagged merge, which is marked the
    * same way.
    */
  val UnresolvedNote: String =
    "Researchers marked (identity unresolved) have no resolved canonical identity under the active run, or one that is a flagged merge (records merged across a pair the entity resolver rejected; the cited evidence lists the rejected decisions); their stored values may belong to a record that is split from, or merged with, another person's."

  def claim(v: VerifiedClaim, run: ActiveRun, prov: Provenance): AnswerClaim = {
    val uncertainty = v.status match {
      case VerificationStatus.VERIFIED =>
        s"Stored values of Spark run ${run.runId} (snapshot ${run.sourceVersion}); they depend on the researcher-identity resolution policy and the dataset snapshot."
      case _ => UntrustedText.clean(s"${v.status}: ${v.reasons.mkString("; ")}", 600)
    }
    AnswerClaim(
      v.claimId,
      if (v.kept) UntrustedText.clean(v.draft.text, SynthesisOutput.MaxTextChars) else Removed,
      v.existingEvidenceIds,
      v.status,
      Some(uncertainty),
      prov.copy(schemaVersion = SchemaVersions.AnswerClaim.current)
    )
  }

  def candidateLine(f: IdentityFact): String = {
    // institution names only when safe text, else the institution ID (the safe-text rule, finding 4)
    def inst(a: AffiliationRef) = {
      val id = if (IdFormat.isInstitutionId(a.institutionId)) a.institutionId else "an institution"
      SafeText.label(a.name).fold(id)(n => s"$n ($id)")
    }
    val aff =
      if (f.affiliations.isEmpty) "no affiliation on record"
      else "affiliations " + f.affiliations.map(inst).mkString("; ")
    // names are written only when safe, else as the researcher ID (ClaimRender.written, P9-F09)
    val co =
      if (f.topCoauthors.isEmpty) "no coauthor on record"
      else
        "frequent coauthors " + f.topCoauthors
          .map(c =>
            s"${ClaimRender.written(Some(c.displayName), c.researcherId)} (${c.researcherId})"
          )
          .mkString(", ")
    // a flagged merge states its reason and rejected decisions after its status (rag-workflow/11)
    val merge =
      if (f.mergeUncertainty != null && f.mergeUncertainty.flagged)
        s", flagged merge ${MergeUncertainty.describe(f.mergeUncertainty)}"
      else ""
    UntrustedText.clean(
      s"${ClaimRender.written(Some(f.displayName), f.researcherId)} (${f.researcherId}; match ${f.matchKind}; resolution ${f.resolutionStatus}$merge; $aff; $co)",
      600
    )
  }

  def abstention(
      queryId: String,
      reason: String,
      context: Vector[String],
      claims: Vector[AnswerClaim],
      prov: Provenance
  ): AnswerResponse =
    AnswerResponse(
      queryId,
      AnswerResponse.SynchronousMode,
      AnswerBody(
        UntrustedText.clean(
          s"ABSTAINED: ${reason.stripSuffix(".")}." +
            (if (context.isEmpty) "" else " Candidates: " + context.mkString(" | ") + "."),
          8000
        ),
        Vector.empty
      ),
      claims,
      AnswerLinks(s"/v1/queries/$queryId/evidence", s"/v1/explain/$queryId"),
      None,
      prov
    )

  def answer(
      queryId: String,
      verified: Vector[VerifiedClaim],
      bundle: EvidenceBundle,
      run: ActiveRun,
      plan: QueryPlan,
      gaps: Vector[String],
      prov: Provenance
  ): AnswerResponse = {
    val claims = verified.map(claim(_, run, prov))
    val kept = verified.filter(_.kept)
    val facts = bundle.graphEvidence.flatMap(EvidenceFact.decode)
    val window = bundle.window.map(_.label)
    val metrics = facts
      .collect { case m: MetricFact if window.contains(m.window) => m }
      .distinctBy(_.researcherId)
    val names = facts.flatMap {
      case i: IdentityFact => Vector(i.researcherId -> i.displayName)
      case r: RankingFact  => r.entries.map(e => e.researcherId -> e.displayName)
      case _               => Vector.empty
    }.toMap
    val order = bundle.researcherIds
    // a claim is linked to a researcher only by its VERIFIED assertions (P9-F27, O8)
    def verifiedAssertions(v: VerifiedClaim): Vector[ClaimAssertion] =
      v.checks.filter(_.outcome == "VERIFIED").map(c => v.draft.assertions(c.index))
    val researchers = order.flatMap(id => metrics.find(_.researcherId == id)).map { m =>
      val ids = kept
        .filter(v =>
          verifiedAssertions(v).exists(a =>
            a.researcherId.contains(m.researcherId) || a.otherResearcherId.contains(m.researcherId)
          )
        )
        .map(_.claimId)
      ResearcherAnswer(
        m.researcherId,
        // the stored name only when safe, else the researcher ID (the safe-text rule, P9-F28)
        names.get(m.researcherId).flatMap(SafeText.name).getOrElse(m.researcherId),
        m.publicationCount,
        m.distinctCoauthorCount,
        m.weightedDegree,
        m.averageCoauthorsPerPaper,
        m.maximumCoauthorsOnOnePaper,
        m.maximumTeamWorkIds.filter(IdFormat.isWorkId),
        m.componentId,
        m.communityId,
        for { s <- m.bridgeScore; a <- m.bridgeAlgorithm } yield BridgeMetric(a, s),
        ids
      )
    }
    val partial = kept.exists(_.status == VerificationStatus.PARTIALLY_SUPPORTED)
    // a tie among the listed entries of a ranking is stated whatever the model wrote (P9-F14)
    val tied = facts.exists {
      case r: RankingFact =>
        r.entries.map(_.value).sliding(2).exists(p => p.size == 2 && p(0) == p(1))
      case _ => false
    }
    // a kept ranking claim lists a researcher whose stored identity is not resolved (P9-F17)
    val unresolvedIds = facts
      .collect { case r: RankingFact =>
        r.entries.filterNot(_.identityResolved).map(_.researcherId)
      }
      .flatten
      .toSet
    val unresolvedListed = kept.exists(v =>
      verifiedAssertions(v).exists(a =>
        a.kind == AssertionKind.RANK && a.researcherId.exists(unresolvedIds)
      )
    )
    val removedIds = verified.filterNot(_.kept).map(_.claimId)
    val removed = removedIds.size
    val glossary = Set(
      QueryOperation.RESEARCHER_RANKING,
      QueryOperation.MAXIMUM_TEAM_SIZE,
      QueryOperation.BRIDGE_RANKING,
      QueryOperation.COMMUNITY_COMPARISON,
      QueryOperation.TEMPORAL_COMPARISON
    ).exists(plan.operations.contains) || metrics.nonEmpty
    val summary =
      kept
        .map(v =>
          UntrustedText.clean(
            v.draft.text,
            SynthesisOutput.MaxTextChars
          ) + (if (v.status == VerificationStatus.PARTIALLY_SUPPORTED) " [partially supported]"
               else "")
        )
        .mkString(" ") +
        (if (glossary) " Note: " + Glossary else "") +
        (if (tied) " " + TieNote else "") +
        (if (unresolvedListed) " " + UnresolvedNote else "") +
        (if (gaps.isEmpty) ""
         else {
           // the caller orders the notes (coverage and window notes first, per-word notes last);
           // the notes not shown are counted, never dropped silently (N3)
           val all = gaps.distinct
           val omitted = all.size - MaxSummaryGaps
           " Missing or limited evidence: " + all
             .take(MaxSummaryGaps)
             .map(UntrustedText.clean(_, 300))
             .mkString(" ") + (if (omitted > 0) " " + omittedGapsNote(omitted) else "")
         }) +
        (if (removed > 0)
           s" Removed claims: $removed (${removedIds.take(10).mkString(", ")}${
               if (removed > 10) ", ..." else ""
             }; not supported by the evidence bundle)."
         else "") +
        (if (partial) " Claims marked partially supported are descriptive or only partly checked."
         else "")
    AnswerResponse(
      queryId,
      AnswerResponse.SynchronousMode,
      AnswerBody(UntrustedText.clean(summary, 12000), researchers),
      claims,
      AnswerLinks(s"/v1/queries/$queryId/evidence", s"/v1/explain/$queryId"),
      bundle.window,
      prov
    )
  }
}
