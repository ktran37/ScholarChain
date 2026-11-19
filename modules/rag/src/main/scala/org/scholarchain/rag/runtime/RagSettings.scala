package org.scholarchain.rag.runtime

import org.scholarchain.core.*
import org.scholarchain.core.config.{S3VectorsIndexes, ScholarChainConfig}
import org.scholarchain.storage.api.schema.TableNames

/** Every rule, policy, prompt-independent format and template-set version of the Phase 9 runtime. A
  * change in behaviour of the component a version names is a new version.
  */
object RagVersions {

  /** The safe-text rule of every stored or user string written into an answer (`SafeText`). */
  val SafeText: String = org.scholarchain.rag.safety.SafeText.RuleVersion

  /** The gap-note rule: notes that state a number cite their sources (`GapNote`). */
  val GapNotes: String = GapNote.RuleVersion

  /** The ten-stage workflow (`CollaborationWorkflow`). `/3` (Phase 9 repair 05): question coverage
    * `/2` (common words and places are not probed as names, and a place is never a topic filter),
    * identity-abstention candidate lines rendered by `ClaimRender`. `/4` (repair 07): gap notes
    * cite their sources (`GapNotes`), every stored or user string goes through `SafeText`, coverage
    * `/3`, the local model's rules in the audit. `/5` (repair 09): coverage `/4` (every unread run
    * checked within a lookup bound, else abstain; P9-F32), `rag-safe-text/2` (P9-F31, names and
    * stored titles), the incomplete-neighbours gap note cites its actual causes (R08-8). `/6`
    * (repair 11, code review round 2): coverage `/5` (vocabulary-word surnames next to unread words
    * and capitalised vocabulary words are looked up, N1; outside a global who/which question an
    * unread word that matches no researcher abstains, N2), the summary orders its gap notes and
    * counts the ones it does not show (N3), the unread-words note whatever the request's
    * constraints (N4). `/7` (repair 13, code review round 3): coverage `/6` (outside a global
    * who/which question, a ranking that resolved no researcher abstains when the question refers to
    * one particular person, R3-1 narrowed; a lower-case `family, given` is checked as a unit), the
    * omitted-notes sentence in the singular for one note (R3-5). `/8` (repair 15, R14-4, human
    * decision "Extend the rule"): coverage `/7` (the person-reference abstention also inside a
    * global who/which question; the interrogative "who" is an antecedent of a later "they"/"their"
    * outside its own phrase), with a who/which wording of its reason. `/9` (repair 17, code review
    * round 4, human decision "Fix R4-1 and R4-2"): coverage `/8` (an object pronoun after "with"
    * and the other co-participant prepositions takes no antecedent from its own clause, R4-1; the
    * interrogative's own phrase only directly after the copula or partitive, R4-2), the who/which
    * wording of the person reason from the question, not from `Probing.global` (R4-4). `/10`
    * (repair 19, code review round 5, human decision "Fix R5-1"): coverage `/9` (a pronoun in a
    * partitive "who among" phrase before its next verb, or directly after an "of" in a copular "who
    * are" phrase, is the interrogative's own phrase, R5-1; "write", "wrote", "written" are question
    * vocabulary, R5-3). Phase 11 repair 01 (P11-R1-01, -02) did not change the stages, the answers
    * or any non-model abstention, so the workflow stays `/10`; the reason and attempt-record text
    * of a failed or retried model call is versioned by `ModelFailure.RuleVersion`
    * (`rag-model-failure/1`), which the audit names whenever an attempt was not VALID. `/11` (Phase
    * 11 repair 13, human decision "Flag it" on P11-R1-12, then "Carry it through"): a flagged merge
    * (`researcher-resolution-v2`, `ResearcherResolution.isFlaggedMerge`) is an uncertain identity
    * everywhere: a name that matches one abstains (`rag-identity-resolution/3`), its candidate line
    * and reason state the flag and the rejected decision IDs, every fact carries its merge
    * uncertainty (`rag-evidence-fact-v4`, `rag-ranking/3`), the rendering marks it
    * (`rag-claim-render/4`, `rag-claim-verifier/6`, prompt v7) and the unresolved-identity note
    * names it. With no flagged merge (every v1 record, every assessed and unflagged v2 record) the
    * decisions, confidences, claims and answer text equal `/10`'s; the fact texts, and so the
    * evidence IDs, differ by the new merge-uncertainty field. Phase 11 repair 16 did not change the
    * stages, the decisions, the claims or any answer of a run whose ports answer, so the workflow
    * stays `/11`; the text that a failed port call (graph, key-value, vector index, embedder,
    * physical index name) gives in an abstention reason, a gap note, a store fault or `auditStored`
    * is a fixed text of `PortFaults` or `SemanticFailure`, versioned by `PortFailure`
    * (`rag-port-failure/1`), which the audit names whenever such a call failed. Phase 11 repair 18
    * (P11-R2-03) changed only which runs the audit names `rag-port-failure/1` on (also a failed
    * bounded graph call and a semantic hit rejected with a fixed object-store text); stages,
    * decisions, claims and answers are unchanged, so the workflow stays `/11`.
    */
  val Workflow: String = "rag-workflow/11"

  /** The fixed texts of failed port calls (`PortFaults`, `SemanticFailure`; Phase 11 repair 16;
    * also `GraphCallFailure` and `SemanticDocuments.StorageFaultTexts` since repair 18, P11-R2-03).
    */
  val PortFailure: String = org.scholarchain.rag.safety.PortFaults.RuleVersion

  /** The deterministic keyword rules of `LocalLanguageModel` (planner side). */
  val LocalPlannerRules: String = "local-planner-rules/3"

  /** The deterministic claim builder of `LocalLanguageModel` (synthesis side). */
  val LocalSynthesisRules: String = "local-synthesis-rules/4"

  /** `ResearcherResolver` decision policy (`/2`, Phase 9 repair 07: `NameFold.compatible` bounds
    * the query's extra given-name tokens, review round 1 finding 5; `/3`, Phase 11 repair 13: a
    * flagged merge is not usable, IDENTITY_UNCERTAIN, status factor 0.5).
    */
  val IdentityPolicy: String = "rag-identity-resolution/3"

  /** `NameFold`, a mirror of hadoop `TextNorm.normalizeName` (the stored `normalizedName`). */
  val NameFold: String = "rag-name-fold/1"

  /** `EvidenceBuilder` (bundle bounds, item construction, fact text format; `/2`, Phase 9 repair
    * 07: gap notes with sources and the `semanticHitsNotActiveSnapshot` counter).
    */
  val EvidenceRule: String = "rag-evidence-builder/2"

  /** `ClaimVerifier` rules (`/3`, Phase 9 repair 03: claim text bound by `ClaimRender`; `/4`,
    * repair 05: an UNVERIFIED assertion removes its claim, numbers in canonical form, descriptive
    * claims are the context label; `/5`, repair 07: `rag-claim-render/3`, a claim naming a
    * researcher whose identity the bundle states as unresolved cites a fact that states it, and a
    * model-written value is quoted in a reason only when it is number-like; `/6`, Phase 11 repair
    * 13: `rag-claim-render/4`, a flagged merge is an unresolved identity, and a claim that writes a
    * researcher the bundle states as unresolved cites a fact that states it as unresolved, not only
    * one that states some status).
    */
  val Verifier: String = "rag-claim-verifier/6"

  /** The number masking and descriptive-claim rule of the verifier (`ClaimText`). */
  val ClaimText: String = org.scholarchain.rag.runtime.ClaimText.RuleVersion

  /** The canonical rendering a graph claim's text must equal (`ClaimRender`). */
  val ClaimRender: String = org.scholarchain.rag.runtime.ClaimRender.RuleVersion

  /** The question-coverage check of the workflow (`QuestionCoverage`). */
  val Coverage: String = QuestionCoverage.RuleVersion

  /** The versioned word lists `QuestionCoverage` reads (resources, sha256 pinned by a test). */
  val CoverageData: Vector[String] =
    Vector(CoverageLists.CommonWordsVersion, CoverageLists.PlacesVersion)

  /** Ranking rules (`GraphStages.ranking`): candidate pool by window, topic and institution (an
    * affiliation counts only when its years overlap the window; one without years is excluded and
    * reported), stored values only, order by value then researcher ID, positions 1..n, ties stated.
    * Before `/1` these rules were part of `rag-workflow/1`. `/2` (Phase 9 repair 05, P9-F17): each
    * entry carries its stored identity resolution status. `/3` (Phase 11 repair 13): each entry
    * also carries the merge uncertainty of that record; the pool, values and order are unchanged.
    */
  val Ranking: String = "rag-ranking/3"

  /** The fixed graph query template set (`GraphTemplates`). */
  val GraphTemplateSet: String = "rag-graph-templates/2"

  /** Score mapping of evidence items (`EvidenceItem.score`). Must equal the configured
    * `retrieval.fusionPolicyVersion`: graph facts score 1.0; a semantic hit at cosine distance `d`
    * scores `clamp(1 - d / 2, 0, 1)`.
    */
  val FusionPolicy: String = "fusion-v1"

  /** Token estimate where a model reports none: `ceil(utf8 bytes / 4)`. */
  val TokenEstimate: String = "rag-token-estimate/1"

  /** The JSON formats rag defines (each a `prompts/schemas/<id>.schema.json` file). */
  val PlannerInputSchema: String = "rag-planner-input-v1"
  val PlanOutputSchema: String = "rag-plan-output-v1"
  val SynthesisInputSchema: String = "rag-synthesis-input-v4"
  val SynthesisOutputSchema: String = "rag-synthesis-output-v1"
  val EvidenceFactSchema: String = "rag-evidence-fact-v4"
  val QueryAuditSchema: String = "rag-query-audit-v1"

  val schemas: Vector[String] = Vector(
    PlannerInputSchema,
    PlanOutputSchema,
    SynthesisInputSchema,
    SynthesisOutputSchema,
    EvidenceFactSchema,
    QueryAuditSchema
  )

  /** The audit format of a query answered by a live client (review P13B-R5-03):
    * `rag-query-audit-v1` plus the required `client` (`ClientDescriptor`). A local-model query is
    * still audited as `QueryAuditSchema`, byte for byte as before; a live one lists this ID in its
    * `schemaVersions` instead of `QueryAuditSchema`.
    */
  val QueryAuditSchemaV2: String = "rag-query-audit-v2"

  /** The descriptor rule of `QueryAuditSchemaV2` (`ClientDescriptor.Version`). */
  val ClientDescriptorRule: String = org.scholarchain.rag.llm.ClientDescriptor.Version

  /** The JSON formats of the live clients and the embedding worker (P13B-B5). They are not formats
    * of a local-model query, so they are kept out of `schemas` (which every query audit lists):
    * `embedding-job-v1` (the embedding queue message), `model-call-log-v2` (one log record per
    * provider request; `/1` priced with `model-price-table/1`, never emitted outside tests, is
    * frozen), `er-adjudication-input-v1` and `er-adjudication-response-v1` (the adjudication call),
    * and `rag-query-audit-v2` (the audit of a live-client query).
    */
  val EmbeddingJobSchema: String = "embedding-job-v1"
  val ModelCallLogSchema: String = "model-call-log-v2"
  val AdjudicationInputSchema: String = "er-adjudication-input-v1"
  val AdjudicationOutputSchema: String = "er-adjudication-response-v1"

  /** The service-log record of a query whose model call failed (`ModelFailureLog`, P14-WO-02): not
    * a format of the query itself, so it is kept out of `schemas` like the client formats.
    */
  val ModelFailureLogSchema: String = ModelFailureLog.SchemaVersion

  val clientSchemas: Vector[String] = Vector(
    EmbeddingJobSchema,
    ModelCallLogSchema,
    AdjudicationInputSchema,
    AdjudicationOutputSchema,
    QueryAuditSchemaV2,
    ModelFailureLogSchema
  )

  /** Schema files kept unchanged as history and no longer produced (pinned by `PromptFilesSpec`):
    * `rag-evidence-fact-v1` and `rag-synthesis-input-v1` (replaced in Phase 9 repair 05),
    * `rag-evidence-fact-v2` and `rag-synthesis-input-v2` (replaced in repair 07),
    * `rag-evidence-fact-v3` and `rag-synthesis-input-v3` (replaced in Phase 11 repair 13),
    * `model-call-log-v1` (replaced by `model-call-log-v2` with `model-price-table/2`, P13B-B5
    * repair 01).
    */
  val frozenSchemas: Vector[String] = Vector(
    "rag-evidence-fact-v1",
    "rag-synthesis-input-v1",
    "rag-evidence-fact-v2",
    "rag-synthesis-input-v2",
    "rag-evidence-fact-v3",
    "rag-synthesis-input-v3",
    "model-call-log-v1"
  )
}

/** Runtime bounds. Every bound has a hard cap (`RagLimits.problems`); the defaults are the values
  * the module tests use.
  *
  * @param maxQuestionChars
  *   longest question accepted (a longer one is refused before any model call)
  * @param maxResearcherNames
  *   most names or IDs one plan may ask to resolve
  * @param maxCandidatesPerName
  *   most candidates the resolver returns for one name
  * @param maxCoauthors
  *   most direct coauthors listed for one researcher and window
  * @param maxPathDepth
  *   largest depth bound of a path search (also bounded by the plan's `maxPathDepth`)
  * @param maxFrontierRows
  *   largest row count of one path-search expansion query; more is `BEYOND_SEARCH_BOUND`
  * @param maxRankingCandidates
  *   most researchers a ranking enumerates; more makes the ranking incomplete (abstain)
  * @param maxRankingResults
  *   most ranked researchers reported
  * @param maxEdgeSupport
  *   most supporting works read for one coauthor edge
  * @param maxEvidenceItems
  *   most graph evidence items in one bundle
  * @param maxBundleBytes
  *   largest bundle JSON (under the 400 KB DynamoDB item limit)
  * @param maxModelAttempts
  *   attempts per structured model call (1 plus bounded retries for malformed output)
  * @param plannerOutputTokens
  *   output token budget of the planner call
  * @param synthesisOutputTokens
  *   output token budget of the synthesis call; the default 16000 (Phase 9 repair 01, was 6000)
  *   holds the largest local-rules output at `maxRankingResults` 20 (a 20-entry bridge ranking with
  *   its metric and bridge claims, 50554 bytes, about 12639 estimated tokens), so a ranking within
  *   the configured bound never fails as OUTPUT_TOO_LARGE (P9-F12)
  * @param maxClaims
  *   most claims accepted from synthesis
  * @param auditTtlSeconds
  *   `expiresAt` of the QuerySession audit item, seconds after the query (the table is disposable)
  */
final case class RagLimits(
    maxQuestionChars: Int = 2000,
    maxResearcherNames: Int = 4,
    maxCandidatesPerName: Int = 10,
    maxCoauthors: Int = 25,
    maxPathDepth: Int = 6,
    maxFrontierRows: Int = 2000,
    maxRankingCandidates: Int = 500,
    maxRankingResults: Int = 20,
    maxEdgeSupport: Int = 50,
    maxEvidenceItems: Int = 200,
    maxBundleBytes: Int = 300 * 1024,
    maxModelAttempts: Int = 3,
    plannerOutputTokens: Int = 1000,
    synthesisOutputTokens: Int = 16000,
    maxClaims: Int = 60,
    auditTtlSeconds: Long = 30L * 24 * 3600
)

object RagLimits {

  val HardMaxPathDepth: Int = 6
  val HardMaxModelAttempts: Int = 3

  /** The largest `maxRankingResults`, and the largest plan `limit` the planner accepts (the
    * `maximum` of `limit` in `rag-plan-output-v1`; P14-WO-02). A plan's limit above the configured
    * `maxRankingResults` is lowered to it by `QueryPlanner.build`.
    */
  val HardMaxRankingResults: Int = 100

  def problems(l: RagLimits): Vector[String] = {
    def within(name: String, v: Long, lo: Long, hi: Long) =
      Option.when(v < lo || v > hi)(s"$name must be within $lo..$hi")
    Vector(
      within("maxQuestionChars", l.maxQuestionChars, 16, 8000),
      within("maxResearcherNames", l.maxResearcherNames, 1, 8),
      within("maxCandidatesPerName", l.maxCandidatesPerName, 2, 50),
      within("maxCoauthors", l.maxCoauthors, 1, 200),
      within("maxPathDepth", l.maxPathDepth, 1, HardMaxPathDepth),
      within("maxFrontierRows", l.maxFrontierRows, 10, 9999),
      within("maxRankingCandidates", l.maxRankingCandidates, 1, 5000),
      within("maxRankingResults", l.maxRankingResults, 1, HardMaxRankingResults),
      within("maxEdgeSupport", l.maxEdgeSupport, 1, 1000),
      within("maxEvidenceItems", l.maxEvidenceItems, 8, 1000),
      within("maxBundleBytes", l.maxBundleBytes, 16 * 1024, 350 * 1024),
      within("maxModelAttempts", l.maxModelAttempts, 1, HardMaxModelAttempts),
      within("plannerOutputTokens", l.plannerOutputTokens, 100, 8000),
      within("synthesisOutputTokens", l.synthesisOutputTokens, 200, 32000),
      within("maxClaims", l.maxClaims, 1, 200),
      within("auditTtlSeconds", l.auditTtlSeconds, 3600L, 400L * 24 * 3600)
    ).flatten
  }
}

/** What the runtime takes from `config-v1`, checked once.
  *
  * @param tables
  *   physical DynamoDB names (`dynamoDb` section, required here)
  * @param windows
  *   the configured graph windows; stored metrics exist only for these
  * @param contextTokenBudget
  *   `retrieval.contextTokenBudget`: the largest synthesis input, in estimated tokens
  * @param synthesisModel
  *   `models.synthesisModel`; the language model port must report this model ID
  * @param queryTimeoutMs
  *   `neptune.queryTimeoutMs`: the timeout of every graph template call
  * @param configDigest
  *   `sha256:` of the configuration JSON, recorded in the query run ID
  */
final case class RagSettings(
    tables: TableNames,
    vectorIndexes: S3VectorsIndexes,
    windows: Vector[TimeWindow],
    graphPolicyVersion: String,
    graphLimit: Int,
    vectorLimit: Int,
    contextTokenBudget: Int,
    synthesisModel: String,
    embeddingModel: String,
    queryTimeoutMs: Int,
    limits: RagLimits,
    configDigest: String
)

object RagSettings {

  /** The settings of a configuration, or every reason it cannot drive the runtime. */
  def from(
      config: ScholarChainConfig,
      limits: RagLimits = RagLimits()
  ): Either[String, RagSettings] =
    if (config == null) Left("no configuration")
    else {
      val problems = RagLimits.problems(limits) ++
        Option.when(config.dynamoDb.isEmpty)("config dynamoDb section is required").toVector ++
        Option
          .when(config.retrieval.fusionPolicyVersion != RagVersions.FusionPolicy)(
            // the key and the expected value only: the rejected value is never echoed (a value put
            // in the wrong field could be a secret; core ConfigValidator's rule, P11-R1-03)
            s"retrieval.fusionPolicyVersion must be the implemented ${RagVersions.FusionPolicy}"
          )
          .toVector ++
        Option.when(config.graph.windows.isEmpty)("graph.windows must list a window").toVector ++
        Option
          .when(config.retrieval.contextTokenBudget < 1000)(
            "retrieval.contextTokenBudget must be at least 1000"
          )
          .toVector ++
        Option
          .when(config.neptune.queryTimeoutMs < 1)("neptune.queryTimeoutMs must be positive")
          .toVector
      if (problems.nonEmpty) Left(problems.mkString("; "))
      else
        TableNames
          .of(config.dynamoDb.get.physicalByLogicalId)
          .left
          .map(_.message)
          .map(t =>
            RagSettings(
              t,
              config.s3Vectors.indexes,
              config.graph.windows.sortBy(w => (w.startYear, w.endYear)),
              config.graph.policyVersion,
              config.retrieval.graphLimit,
              config.retrieval.vectorLimit,
              config.retrieval.contextTokenBudget,
              config.models.synthesisModel,
              config.models.embeddingModel,
              config.neptune.queryTimeoutMs,
              limits,
              Hashing.textHash(ScholarPickler.write(config))
            )
          )
    }
}
