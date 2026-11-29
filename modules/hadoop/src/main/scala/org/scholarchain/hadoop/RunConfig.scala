package org.scholarchain.hadoop

import org.scholarchain.core.{IdFormat, StableIds}

/** Run-level configuration shared by every job of a pipeline run. Pure; jobs copy it into the
  * Hadoop `Configuration` with `toProperties` and read it back with `fromProperties`.
  *
  * Output layout (one directory per job and stream, `part-*` files inside):
  * {{{
  * <outputRoot>/<datasetSnapshot>/<runId>/<job>/<stream>/part-*
  * }}}
  *
  * Idempotency policy: `runId` is `StableIds.runId(job, codeVersion, inputDigest, configDigest,
  * attempt)`, so the same inputs, configuration and code give the same run ID. A job REFUSES to
  * write into an output directory that already exists (Hadoop's `FileOutputFormat` check, plus
  * `JobSupport.requireFresh`, which names the directory). Nothing is overwritten or deleted by the
  * code. To run again, pick a new `attempt` (a new run ID) or a new output root; the logical
  * outputs of two runs over the same inputs are equal (compared in the determinism test with run
  * metadata excluded). There is no shared mutable state: all state is in the Configuration.
  *
  * @param sourceVersions
  *   dataset id -> source version recorded in provenance (for example `dblp` -> `2026-11-01`)
  * @param inputPaths
  *   logical input name -> path (local or `s3://`/`hdfs://` URI); read by the job that names it
  * @param defaultReducers
  *   reducer count of a job not listed in `reducers`; from 1 to `MaxReducers`
  * @param reducers
  *   explicit reducer count per job name; a job not listed uses `defaultReducers`. Every key must
  *   be one of `JobNames` (an unknown name, such as a misspelt job, is REFUSED rather than ignored)
  *   and every count must be from 1 to `MaxReducers`. In properties (`reducers.<job>`) a value that
  *   is not an integer is refused too; refusals name the key and the allowed range, never the
  *   value.
  * @param maxTeamSize
  *   largest team that is expanded to coauthor pairs. DEFAULT 100 (4,950 pairs): DBLP computer
  *   science records rarely exceed it, while a team of 1,000 would emit 499,500 pairs for one work.
  *   A larger team is NOT silently dropped and NOT written to `pair-candidates`: it is counted
  *   `OVERSIZED_TEAM`, gets a `team-overflow` record, and its full pair set is streamed to the
  *   `large-team-pairs` stream (see `PairExpansion`, `TeamLogic`). At most `MaxTeamSizeCeiling`.
  * @param maxBlockSize
  *   largest blocking group that is expanded to candidate pairs (used by the blocking job). At most
  *   `MaxBlockSizeCeiling`.
  * @param maxRecordBytes
  *   largest XML record the reader will buffer (default 1 MiB); a larger record is rejected
  * @param dtdPath
  *   local path of the pinned DBLP DTD (sha256 verified before use)
  * @param maxLinkMembers
  *   most members an identifier-link record lists (the identifier-join reducer keeps only the
  *   smallest `maxLinkMembers` distinct members per key, so its memory is bounded; the link says
  *   `truncated` and how many values were seen)
  * @param maxCandidatesPerMember
  *   per-block candidate cap `K` of the blocking job (P15-WO-38; rule
  *   `BlockingLogic.CandidateCapVersion`): 0 (the default) is off; `K > 0` keeps, in every block of
  *   more than `2K + 1` members, only the pairs at most `K` hash-ring steps apart. From 0 to
  *   `BlockingLogic.MaxCandidatesPerMemberCeiling`. The property `maxCandidatesPerMember` is
  *   written only when `K > 0`, so a run with the cap off has the same properties, configuration
  *   digest and run ID as before the cap existed.
  */
final case class RunConfig(
    runId: String,
    datasetSnapshot: String,
    codeVersion: String,
    sourceVersions: Map[String, String],
    inputPaths: Map[String, String],
    outputRoot: String,
    defaultReducers: Int = 2,
    reducers: Map[String, Int] = Map.empty,
    maxTeamSize: Int = RunConfig.DefaultMaxTeamSize,
    maxBlockSize: Int = RunConfig.DefaultMaxBlockSize,
    maxRecordBytes: Int = RunConfig.DefaultMaxRecordBytes,
    dtdPath: String = "",
    maxLinkMembers: Int = RunConfig.DefaultMaxLinkMembers,
    maxCandidatesPerMember: Int = 0
) {

  def reducersFor(job: String): Int = reducers.getOrElse(job, defaultReducers)

  def sourceVersion(source: String): String = sourceVersions.getOrElse(source, datasetSnapshot)

  def jobDir(job: String): String = s"$outputRoot/$datasetSnapshot/$runId/$job"

  def streamDir(job: String, stream: String): String = s"${jobDir(job)}/$stream"

  /** Violations of the configuration, empty when usable. */
  def problems: Vector[String] =
    Vector(
      Option.when(!IdFormat.isRunId(runId))(s"runId '$runId' is not a valid run ID"),
      Option.when(datasetSnapshot.trim.isEmpty || datasetSnapshot.contains("/"))(
        "datasetSnapshot must be non-blank and contain no '/'"
      ),
      Option.when(codeVersion.trim.isEmpty)("codeVersion must not be blank"),
      Option.when(outputRoot.trim.isEmpty)("outputRoot must not be blank"),
      Option.when(!RunConfig.reducerCountOk(defaultReducers))(
        s"run property 'defaultReducers' ${RunConfig.ReducerRange}"
      )
    ).flatten ++ RunConfig.reducerProblems(reducers) ++ Vector(
      Option.when(maxTeamSize < 2)("maxTeamSize must be at least 2"),
      Option.when(maxTeamSize > RunConfig.MaxTeamSizeCeiling)(
        s"maxTeamSize $maxTeamSize is above the hard ceiling ${RunConfig.MaxTeamSizeCeiling} (memory bound)"
      ),
      Option.when(maxBlockSize < 2)("maxBlockSize must be at least 2"),
      Option.when(maxBlockSize > RunConfig.MaxBlockSizeCeiling)(
        s"maxBlockSize $maxBlockSize is above the hard ceiling ${RunConfig.MaxBlockSizeCeiling} (memory bound)"
      ),
      Option.when(maxRecordBytes < 1024)("maxRecordBytes must be at least 1024"),
      Option.when(maxLinkMembers < 2)("maxLinkMembers must be at least 2"),
      Option.when(maxCandidatesPerMember < 0)(
        "maxCandidatesPerMember must be at least 0 (0 = cap off)"
      ),
      Option.when(maxCandidatesPerMember > BlockingLogic.MaxCandidatesPerMemberCeiling)(
        s"maxCandidatesPerMember $maxCandidatesPerMember is above the ceiling ${BlockingLogic.MaxCandidatesPerMemberCeiling}"
      )
    ).flatten

  /** Flat string properties (sorted keys on rendering); inverse of `fromProperties`. */
  def toProperties: Map[String, String] = {
    val base = Map(
      "runId" -> runId,
      "datasetSnapshot" -> datasetSnapshot,
      "codeVersion" -> codeVersion,
      "outputRoot" -> outputRoot,
      "defaultReducers" -> defaultReducers.toString,
      "maxTeamSize" -> maxTeamSize.toString,
      "maxBlockSize" -> maxBlockSize.toString,
      "maxRecordBytes" -> maxRecordBytes.toString,
      "dtdPath" -> dtdPath,
      "maxLinkMembers" -> maxLinkMembers.toString
    )
    // written only when the cap is on: the cap-off properties (and run ID) are those of before
    val cap =
      if (maxCandidatesPerMember != 0)
        Map("maxCandidatesPerMember" -> maxCandidatesPerMember.toString)
      else Map.empty[String, String]
    base ++ cap ++ sourceVersions.map((k, v) => s"sourceVersion.$k" -> v) ++
      inputPaths.map((k, v) => s"input.$k" -> v) ++
      reducers.map((k, v) => s"reducers.$k" -> v.toString)
  }
}

object RunConfig {
  val DefaultMaxTeamSize = 100
  val DefaultMaxBlockSize = 500
  val DefaultMaxRecordBytes = 1 << 20

  /** Hard ceiling of `maxTeamSize`: the reducer builds all `n*(n-1)/2` `pair-candidates` rows of
    * one work in memory (the task output of one key), 1,000 authors = 499,500 rows (roughly 0.3 to
    * 0.5 GB of JSON before object overhead). A run configured above it is refused by `problems`.
    * Teams above `maxTeamSize` are not held in memory: their pairs are streamed to
    * `large-team-pairs` (bounded by `TeamLogic.LargeTeamMemberCeiling`, an output bound).
    */
  val MaxTeamSizeCeiling = 1000

  /** Hard ceiling of `maxBlockSize`: the blocking reducer holds up to this many members at once
    * (streamed pair output, so only the member buffer counts); 20,000 members of about 0.5 KB are
    * roughly 10 MB.
    */
  val MaxBlockSizeCeiling = 20000
  val DefaultMaxLinkMembers = 1000
  val PropertyPrefix = "scholarchain.run."

  /** Largest reducer count of one job (default or per job). A guard against a mistyped count (for
    * example an extra digit) launching an unbounded number of reduce tasks and output parts.
    */
  val MaxReducers = 10000

  /** Job names a `reducers.<job>` key may name. Literal here (no object initialisation coupling);
    * `RunConfigSpec` checks it equals the jobs of `PipelineDriver.RuleVersions`.
    */
  val JobNames: Vector[String] =
    Vector("blocking", "dblp-extract", "identifier-join", "source-normalize", "team-pair")

  private val ReducersPrefix = "reducers."
  private[hadoop] val ReducerRange = s"must be an integer from 1 to $MaxReducers"

  private[hadoop] def reducerCountOk(n: Int): Boolean = n >= 1 && n <= MaxReducers

  /** One message per bad per-job entry (unknown job or count out of range), sorted by key. The
    * value is never part of the message.
    */
  private[hadoop] def reducerProblems(reducers: Map[String, Int]): Vector[String] =
    reducers.toVector.sortBy(_._1).flatMap((job, n) => reducerEntryProblem(job, Some(n)))

  private def reducerEntryProblem(job: String, count: Option[Int]): Option[String] = {
    val key = s"'$ReducersPrefix$job'"
    if (!JobNames.contains(job))
      Some(s"run property $key names no known job (known: ${JobNames.mkString(", ")})")
    else if (!count.exists(reducerCountOk)) Some(s"run property $key $ReducerRange")
    else None
  }

  /** Parses every `reducers.<job>` property; all bad entries are reported, sorted by key. */
  private def parseReducers(raw: Map[String, String]): Either[String, Map[String, Int]] = {
    val entries = raw.toVector.sortBy(_._1).map((job, v) => (job, v.toIntOption))
    val bad = entries.flatMap((job, n) => reducerEntryProblem(job, n))
    if (bad.isEmpty) Right(entries.collect { case (job, Some(n)) => job -> n }.toMap)
    else Left(bad.mkString("; "))
  }

  /** A run ID for a job from its digests, using the one core formula. */
  def makeRunId(
      job: String,
      codeVersion: String,
      inputDigest: String,
      configDigest: String,
      attempt: Int
  ): Either[String, String] =
    StableIds.runId(job, codeVersion, inputDigest, configDigest, attempt).left.map(_.toString)

  def fromProperties(props: Map[String, String]): Either[String, RunConfig] = {
    def need(k: String): Either[String, String] =
      props.get(k).toRight(s"missing run property '$k'")
    def int(k: String, default: Int): Either[String, Int] =
      props
        .get(k)
        .fold[Either[String, Int]](Right(default))(v =>
          // the value is not echoed: a misplaced property could carry anything
          v.toIntOption.toRight(s"run property '$k' is not an integer")
        )
    def sub(prefix: String): Map[String, String] =
      props.collect { case (k, v) if k.startsWith(prefix) => k.stripPrefix(prefix) -> v }
    for {
      run <- need("runId")
      snap <- need("datasetSnapshot")
      code <- need("codeVersion")
      out <- need("outputRoot")
      dr <- int("defaultReducers", 2)
      mt <- int("maxTeamSize", DefaultMaxTeamSize)
      mb <- int("maxBlockSize", DefaultMaxBlockSize)
      mr <- int("maxRecordBytes", DefaultMaxRecordBytes)
      ml <- int("maxLinkMembers", DefaultMaxLinkMembers)
      mc <- int("maxCandidatesPerMember", 0)
      reducerMap <- parseReducers(sub(ReducersPrefix))
      cfg = RunConfig(
        run,
        snap,
        code,
        sub("sourceVersion."),
        sub("input."),
        out,
        dr,
        reducerMap,
        mt,
        mb,
        mr,
        props.getOrElse("dtdPath", ""),
        ml,
        mc
      )
      ok <- if (cfg.problems.isEmpty) Right(cfg) else Left(cfg.problems.mkString("; "))
    } yield ok
  }
}
