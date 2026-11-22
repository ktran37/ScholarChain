package org.scholarchain.storage.api

/** A value passed to or returned from an openCypher query. */
enum GraphValue {
  case GString(value: String)
  case GLong(value: Long)
  case GDouble(value: Double)
  case GBool(value: Boolean)
  case GList(values: Vector[GraphValue])
  case GNull
}

/** A read-only, parameterized openCypher query. Build it with `ParameterizedQuery.of`, which
  * refuses:
  *   - any write or procedure clause (`CREATE`, `MERGE`, `DELETE`, `DETACH`, `SET`, `REMOVE`,
  *     `DROP`, `LOAD`, `CALL`, `FOREACH`; whole words, any case);
  *   - any string literal (`'` or `"` anywhere in the text), so every value reaches the query as a
  *     parameter and never by string concatenation;
  *   - a parameter referenced as `$name` but not supplied, or supplied but not referenced;
  *   - `maxRows` outside 1 to `MaxRows`, and a text longer than `MaxTextLength`.
  *
  * The runtime adapter also connects with read-only graph credentials; this check is the first
  * fence, not the only one.
  */
final case class ParameterizedQuery private (
    text: String,
    parameters: Map[String, GraphValue],
    maxRows: Int
)

object ParameterizedQuery {

  val MaxRows: Int = 10000
  val MaxTextLength: Int = 16 * 1024

  private val WriteClause =
    "(?i)\\b(CREATE|MERGE|DELETE|DETACH|SET|REMOVE|DROP|LOAD|CALL|FOREACH)\\b".r
  private val Parameter = "\\$([A-Za-z_][A-Za-z0-9_]*)".r
  private val ParameterName = "^[A-Za-z_][A-Za-z0-9_]*$".r

  def of(
      text: String,
      parameters: Map[String, GraphValue],
      maxRows: Int
  ): Either[StorageError, ParameterizedQuery] = {
    def bad(s: String) = Left(StorageError.Invalid(s))
    if (text == null || text.trim.isEmpty) bad("query text must not be blank")
    else if (text.length > MaxTextLength) bad(s"query text is longer than $MaxTextLength")
    else if (parameters == null) bad("parameters are required")
    else if (maxRows < 1 || maxRows > MaxRows) bad(s"maxRows must be within 1..$MaxRows")
    else
      WriteClause.findFirstIn(text) match {
        case Some(w) => bad(s"read-only queries only; found the clause '$w'")
        case None    =>
          if (text.exists(c => c == '\'' || c == '"'))
            bad("string literals are not allowed; pass every value as a parameter")
          else {
            val referenced = Parameter.findAllMatchIn(text).map(_.group(1)).toSet
            val supplied = parameters.keySet
            val badNames = supplied.filterNot(n => n != null && ParameterName.matches(n))
            if (badNames.nonEmpty) bad(s"invalid parameter names: ${badNames.mkString(", ")}")
            else if (parameters.values.exists(_ == null)) bad("parameter values must not be null")
            else if ((referenced -- supplied).nonEmpty)
              bad(
                s"parameters not supplied: ${(referenced -- supplied).toVector.sorted.mkString(", ")}"
              )
            else if ((supplied -- referenced).nonEmpty)
              bad(
                s"parameters not referenced: ${(supplied -- referenced).toVector.sorted.mkString(", ")}"
              )
            else Right(new ParameterizedQuery(text, parameters, maxRows))
          }
      }
  }
}

/** Runtime graph access: read-only, parameterized openCypher only. No load, write or admin call. */
trait GraphQuery {

  /** At most `query.maxRows` rows, each column name to value. */
  def run(query: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]]
}

/** Neptune bulk-load `mode`: `NEW` (load every file of the source), `RESUME` (resume a previous
  * load from the same source: "it only tries to process failed files"; stops when none exists) or
  * `AUTO` (resume when one exists, otherwise new). A resume never re-processes a file an earlier
  * load already loaded, and a file added to the folder afterwards is not guaranteed to be picked
  * up, so the storage loader uses NEW for a new staging folder and RESUME only to retry a failed
  * load of the same folder (load-api-reference-load.html).
  */
enum LoadMode {
  case NEW, RESUME, AUTO
}

/** Neptune bulk-load `parallelism`. openCypher loads can fail with `LOAD_DATA_DEADLOCK` at high
  * parallelism; the documented fix is a lower value.
  */
enum LoadParallelism {
  case LOW, MEDIUM, HIGH, OVERSUBSCRIBE
}

/** One Neptune bulk-load request (`POST /loader`; https://docs.aws.amazon.com/neptune/latest/
  * userguide/load-api-reference-load.html). Field names follow the API; `format` is always
  * `opencypher` for ScholarChain. `source` is an S3 folder URI holding only data files.
  *
  * @param iamRoleArn
  *   the loader role ARN from configuration (never an access key)
  * @param dependencies
  *   load IDs that must finish first (queued with `queueRequest`)
  */
final case class GraphLoadRequest(
    source: String,
    format: String,
    iamRoleArn: String,
    region: String,
    mode: LoadMode,
    failOnError: Boolean,
    parallelism: LoadParallelism,
    updateSingleCardinalityProperties: Boolean,
    userProvidedEdgeIds: Boolean,
    queueRequest: Boolean,
    dependencies: Vector[String]
)

/** State of one bulk-load job, from `GET /loader/<loadId>` `overallStatus.status`. An adapter maps
  * `LOAD_NOT_STARTED` and `LOAD_IN_QUEUE` to QUEUED, `LOAD_IN_PROGRESS` to IN_PROGRESS,
  * `LOAD_COMPLETED` to COMPLETED, and every other status (every `LOAD_FAILED*`, `LOAD_CANCELLED*`,
  * `LOAD_DATA_DEADLOCK`, `LOAD_UNEXPECTED_ERROR`, ...) to FAILED, so an unknown status is never
  * taken as success. Only COMPLETED means the data is in the graph.
  */
enum GraphLoadState {
  case QUEUED, IN_PROGRESS, COMPLETED, FAILED
}

/** @param source
  *   the job's S3 source folder (`overallStatus.fullUri`), when the adapter reports it; `None` from
  *   an adapter that does not (the default, so existing callers compile unchanged). The storage
  *   loader needs it to attribute a load found by `GraphBulkLoader.listLoads` to a staged folder.
  * @param failure
  *   (P15-WO-48) Neptune's own error detail of a FAILED load, bounded (`GraphLoadErrorDetail`);
  *   `None` for every other state and from an adapter that does not report it (the default, so
  *   existing callers compile unchanged). `errors` stays the short status list.
  */
final case class GraphLoadStatus(
    loadId: String,
    state: GraphLoadState,
    recordsLoaded: Long,
    errors: Vector[String],
    source: Option[String] = None,
    failure: Option[GraphLoadErrorDetail] = None
)

/** One entry of `payload.errors.errorLogs` of a Neptune loader Get-Status response
  * (load-api-reference-status-response.html, "errorLogs response object": `errorCode`,
  * `errorMessage`, `fileName`, `recordNum`; `recordNum` is 0 when not applicable or not known).
  */
final case class GraphLoadErrorLog(
    errorCode: String,
    errorMessage: String,
    fileName: String,
    recordNum: Long
)

/** One entry of `payload.failedFeeds` (returned with `details=true`; same fields as
  * `overallStatus`, load-api-reference-status-response.html): the feed's `fullUri`, `status`,
  * `totalRecords`, `parsingErrors`, `datatypeMismatchErrors` and `insertErrors`.
  */
final case class GraphLoadFeed(
    fullUri: String,
    status: String,
    totalRecords: Long,
    parsingErrors: Long,
    datatypeMismatchErrors: Long,
    insertErrors: Long
)

/** The error detail of a FAILED bulk load, as `GET /loader/{loadId}?details=true&errors=true`
  * returns it (load-api-reference-status-requests.html: `details`, `errors`, `page`,
  * `errorsPerPage`; load-api-reference-status-response.html and
  * load-api-reference-error-logs-examples.html for the fields), always BOUNDED
  * (`GraphLoadErrorDetail.bounded`): at most `MaxFailedFeeds` feeds, `MaxErrorLogs` error logs and
  * `MaxTextChars` characters per text field.
  *
  * @param status
  *   `overallStatus.status` (for example `LOAD_FAILED`, `LOAD_DATA_DEADLOCK`)
  * @param totalRecords
  *   `overallStatus.totalRecords`; `parsingErrors`, `datatypeMismatchErrors` and `insertErrors`
  *   likewise (0 when absent)
  * @param failedFeeds
  *   the first failed feeds, in Neptune's order
  * @param failedFeedsTotal
  *   how many failed feeds Neptune listed, before the bound
  * @param errorLogs
  *   the first error logs of the first error page (`errors.errorLogs`)
  * @param errorStartIndex
  *   `errors.startIndex`, when the errors object was returned; `errorEndIndex` likewise
  * @param truncated
  *   true when a list or a text was cut by the bound
  */
final case class GraphLoadErrorDetail(
    status: String,
    totalRecords: Long,
    parsingErrors: Long,
    datatypeMismatchErrors: Long,
    insertErrors: Long,
    failedFeeds: Vector[GraphLoadFeed],
    failedFeedsTotal: Int,
    errorLogs: Vector[GraphLoadErrorLog],
    errorStartIndex: Option[Long],
    errorEndIndex: Option[Long],
    truncated: Boolean
)

object GraphLoadErrorDetail {

  /** Error logs kept, and the `errorsPerPage` an adapter asks for (Neptune's default is 10). */
  val MaxErrorLogs: Int = 10

  /** Failed feeds kept. */
  val MaxFailedFeeds: Int = 10

  /** Characters kept per text field (a cut text ends with `...`). */
  val MaxTextChars: Int = 300

  /** Upper bound of all text a bounded detail holds: the status, two texts per feed and three per
    * error log, each at most `MaxTextChars` (15,300 characters with the values above).
    */
  val MaxDetailChars: Int = (1 + 2 * MaxFailedFeeds + 3 * MaxErrorLogs) * MaxTextChars

  private val Ellipsis = "..."

  /** `s` cut to `MaxTextChars` characters (`null` reads as empty); whether it was cut. */
  def clip(s: String): (String, Boolean) = {
    val t = Option(s).getOrElse("")
    if (t.length <= MaxTextChars) (t, false)
    else (t.take(MaxTextChars - Ellipsis.length) + Ellipsis, true)
  }

  /** `d` within the bounds; `truncated` is set when anything was cut. Idempotent. */
  def bounded(d: GraphLoadErrorDetail): GraphLoadErrorDetail = {
    var cut = d.truncated
    def c(s: String): String = { val (t, was) = clip(s); cut = cut || was; t }
    val feedsIn = Option(d.failedFeeds).getOrElse(Vector.empty).filter(_ != null)
    val logsIn = Option(d.errorLogs).getOrElse(Vector.empty).filter(_ != null)
    if (feedsIn.size > MaxFailedFeeds || logsIn.size > MaxErrorLogs) cut = true
    val feeds =
      feedsIn.take(MaxFailedFeeds).map(f => f.copy(fullUri = c(f.fullUri), status = c(f.status)))
    val logs = logsIn
      .take(MaxErrorLogs)
      .map(l =>
        l.copy(
          errorCode = c(l.errorCode),
          errorMessage = c(l.errorMessage),
          fileName = c(l.fileName)
        )
      )
    val status = c(d.status)
    d.copy(
      status = status,
      failedFeeds = feeds,
      failedFeedsTotal = math.max(d.failedFeedsTotal, feedsIn.size),
      errorLogs = logs,
      truncated = cut
    )
  }
}

/** The Neptune bulk loader. Loading needs the loader role, never the runtime query credentials.
  *
  * The loader API takes no client token, so a `submit` that fails with a transient error (a timeout
  * after the request was sent) has an UNKNOWN outcome: Neptune may have accepted the job. A caller
  * must not submit again blindly; it reconciles first with `listLoads` and `status` (P11-REPAIR-06,
  * review finding P11-R1-07).
  */
trait GraphBulkLoader {

  /** Submits one request and returns its load ID. A returned ID means only that the job was
    * accepted, never that it loaded anything. A permanent error means the job was not accepted; a
    * transient error leaves the outcome unknown (see the trait comment).
    */
  def submit(request: GraphLoadRequest): Either[StorageError, String]

  /** The current state of one job (`NotFound` for an unknown ID). For a FAILED job an adapter that
    * can read Neptune's error detail returns it bounded in `GraphLoadStatus.failure` (P15-WO-48).
    */
  def status(loadId: String): Either[StorageError, GraphLoadStatus]

  /** The IDs of the most recent load jobs, MOST RECENT FIRST, at most `limit` (1 to
    * `ServiceLimits.NeptuneLoadListMax`), queued jobs included (`GET /loader?limit=<limit>&
    * includeQueuedLoads=TRUE`). An adapter that cannot list returns a permanent error; the default
    * does, so implementations written before this method compile unchanged. Without a listing, a
    * submit with an unknown outcome cannot be reconciled and the storage loader does not resubmit
    * that folder.
    */
  def listLoads(limit: Int): Either[StorageError, Vector[String]] =
    Left(StorageError.Invalid("this GraphBulkLoader does not list load jobs"))
}
