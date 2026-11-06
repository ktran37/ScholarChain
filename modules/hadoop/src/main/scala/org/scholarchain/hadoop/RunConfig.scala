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
  * @param reducers
  *   explicit reducer count per job name; a job not listed uses `defaultReducers`
  * @param maxTeamSize
  *   largest team that is expanded to coauthor pairs. DEFAULT 100 (4,950 pairs): DBLP computer
  *   science records rarely exceed it, while a team of 1,000 would emit 499,500 pairs for one work.
  *   A larger team is NOT silently dropped (see `PairExpansion`). At most `MaxTeamSizeCeiling`.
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
    maxLinkMembers: Int = RunConfig.DefaultMaxLinkMembers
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
      Option.when(defaultReducers < 1 || reducers.values.exists(_ < 1))(
        "reducer counts must be at least 1"
      ),
      Option.when(maxTeamSize < 2)("maxTeamSize must be at least 2"),
      Option.when(maxTeamSize > RunConfig.MaxTeamSizeCeiling)(
        s"maxTeamSize $maxTeamSize is above the hard ceiling ${RunConfig.MaxTeamSizeCeiling} (memory bound)"
      ),
      Option.when(maxBlockSize < 2)("maxBlockSize must be at least 2"),
      Option.when(maxBlockSize > RunConfig.MaxBlockSizeCeiling)(
        s"maxBlockSize $maxBlockSize is above the hard ceiling ${RunConfig.MaxBlockSizeCeiling} (memory bound)"
      ),
      Option.when(maxRecordBytes < 1024)("maxRecordBytes must be at least 1024"),
      Option.when(maxLinkMembers < 2)("maxLinkMembers must be at least 2")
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
    base ++ sourceVersions.map((k, v) => s"sourceVersion.$k" -> v) ++
      inputPaths.map((k, v) => s"input.$k" -> v) ++
      reducers.map((k, v) => s"reducers.$k" -> v.toString)
  }
}

object RunConfig {
  val DefaultMaxTeamSize = 100
  val DefaultMaxBlockSize = 500
  val DefaultMaxRecordBytes = 1 << 20

  /** Hard ceiling of `maxTeamSize`: the reducer builds all `n*(n-1)/2` pair rows of one work in
    * memory (the task output of one key), 1,000 authors = 499,500 rows (roughly 0.3 to 0.5 GB of
    * JSON before object overhead). A run configured above it is refused by `problems`.
    */
  val MaxTeamSizeCeiling = 1000

  /** Hard ceiling of `maxBlockSize`: the blocking reducer holds up to this many members at once
    * (streamed pair output, so only the member buffer counts); 20,000 members of about 0.5 KB are
    * roughly 10 MB.
    */
  val MaxBlockSizeCeiling = 20000
  val DefaultMaxLinkMembers = 1000
  val PropertyPrefix = "scholarchain.run."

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
          v.toIntOption.toRight(s"run property '$k' is not an integer: '$v'")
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
      reducerMap = sub("reducers.").flatMap((k, v) => v.toIntOption.map(k -> _))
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
        ml
      )
      ok <- if (cfg.problems.isEmpty) Right(cfg) else Left(cfg.problems.mkString("; "))
    } yield ok
  }
}
