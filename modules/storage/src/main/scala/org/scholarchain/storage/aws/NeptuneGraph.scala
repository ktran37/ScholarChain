package org.scholarchain.storage.aws

import scala.jdk.CollectionConverters.*

import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  ExecuteOpenCypherQueryRequest,
  GetLoaderJobStatusRequest,
  ListLoaderJobsRequest,
  StartLoaderJobRequest
}

import org.scholarchain.storage.api.*

/** `GraphQuery` over the Neptune data API (`software.amazon.awssdk:neptunedata`, synchronous
  * client, IAM SigV4 signed by the SDK with the `neptune-db` signing name), P13B-B4.
  *
  * SDK operation: `ExecuteOpenCypherQuery` (`POST /opencypher`) with the query text and its
  * parameters as one JSON object. The text is a `ParameterizedQuery`, already checked to be
  * read-only and literal-free; the runtime task role holds only `neptune-db:ReadDataViaQuery`
  * (Phase 12 decision 18), the second fence. Results are the `results` rows; each value maps to a
  * `GraphValue` (string, integer, floating point, boolean, list, null). A node, relationship or map
  * value is `Invalid` (templates return scalar properties), so nothing is silently flattened. At
  * most `query.maxRows` rows are returned.
  */
final class NeptuneGraphQuery(client: NeptunedataClient) extends GraphQuery {

  def run(query: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] =
    NeptuneGraph.paramsJson(query.parameters).flatMap { params =>
      AwsErrors.plain("neptunedata.ExecuteOpenCypherQuery", "openCypher query") {
        val r = client.executeOpenCypherQuery(
          ExecuteOpenCypherQueryRequest
            .builder()
            .openCypherQuery(query.text)
            .parameters(params)
            .build()
        )
        val rows = Option(r.results())
          .filter(_.isList)
          .map(_.asList().asScala.toVector)
          .getOrElse(Vector.empty)
        rows
          .take(query.maxRows)
          .foldLeft[Either[StorageError, Vector[Map[String, GraphValue]]]](Right(Vector.empty)) {
            (acc, row) =>
              acc.flatMap { out =>
                if (!row.isMap)
                  Left(StorageError.Invalid("an openCypher result row is not an object"))
                else
                  row
                    .asMap()
                    .asScala
                    .toVector
                    .sortBy(_._1)
                    .foldLeft[Either[StorageError, Map[String, GraphValue]]](
                      Right(Map.empty)
                    ) { case (m, (col, v)) =>
                      m.flatMap(mm => NeptuneGraph.value(col, v).map(gv => mm.updated(col, gv)))
                    }
                    .map(out :+ _)
              }
          }
      }
    }
}

/** `GraphBulkLoader` over the Neptune data API bulk loader, P13B-B4.
  *
  * SDK operations: `StartLoaderJob` (`POST /loader`), `GetLoaderJobStatus` (`GET /loader/<id>`) and
  * `ListLoaderJobs` (`GET /loader?limit=<n>&includeQueuedLoads=true`). Every field of the
  * `GraphLoadRequest` is sent as the API names it; `region` is the S3 bucket region.
  *
  * The SDK's own retries are off for every client built by `LiveClients` (the loader API takes no
  * client token, so a retried `StartLoaderJob` could start a second load). A transient failure of
  * `submit` therefore leaves the outcome unknown, exactly as the port documents, and the storage
  * loader reconciles it through `listLoads` and `status`. A 200 answer without a load ID is also
  * `Transient` (unknown outcome).
  *
  * Status mapping (port contract): `LOAD_NOT_STARTED` and `LOAD_IN_QUEUE` are QUEUED,
  * `LOAD_IN_PROGRESS` IN_PROGRESS, `LOAD_COMPLETED` COMPLETED, every other status FAILED (so an
  * unknown status is never success). `recordsLoaded` is `overallStatus.totalRecords`, `source` is
  * `overallStatus.fullUri`, `errors` are the status and each failed feed's status for a FAILED
  * load. From P15-WO-48 the status call asks for `details=true&errors=true&page=1&errorsPerPage=10`
  * (load-api-reference-status-requests.html), and a FAILED load also carries `failure`, the bounded
  * `GraphLoadErrorDetail` (counters, failed feeds, error logs); every other state carries `None`,
  * so a COMPLETED status reads exactly as before. `listLoads` keeps the order Neptune returns
  * (documented as most recent first; see `ServiceLimits` and the Phase 12 carry-over for the live
  * check).
  */
final class NeptuneBulkLoader(client: NeptunedataClient) extends GraphBulkLoader {

  def submit(request: GraphLoadRequest): Either[StorageError, String] =
    if (request.format != "opencypher") Left(StorageError.Invalid("format must be opencypher"))
    else
      AwsErrors.plain("neptunedata.StartLoaderJob", request.source) {
        val b = StartLoaderJobRequest
          .builder()
          .source(request.source)
          .format(request.format)
          .iamRoleArn(request.iamRoleArn)
          .s3BucketRegion(request.region)
          .mode(request.mode.toString)
          .failOnError(request.failOnError)
          .parallelism(request.parallelism.toString)
          .updateSingleCardinalityProperties(request.updateSingleCardinalityProperties)
          .userProvidedEdgeIds(request.userProvidedEdgeIds)
          .queueRequest(request.queueRequest)
        if (request.dependencies.nonEmpty) b.dependencies(request.dependencies.asJava)
        val r = client.startLoaderJob(b.build())
        Option(r.payload()).flatMap(p => Option(p.get("loadId"))).filter(_.nonEmpty) match {
          case Some(id) => Right(id)
          case None     =>
            Left(StorageError.Transient("neptunedata.StartLoaderJob", "answer without a load ID"))
        }
      }

  def status(loadId: String): Either[StorageError, GraphLoadStatus] =
    if (loadId == null || loadId.isEmpty) Left(StorageError.Invalid("a load ID is required"))
    else
      AwsErrors.plain("neptunedata.GetLoaderJobStatus", s"load $loadId") {
        // P15-WO-48: `details=true` adds `failedFeeds`, `errors=true` the first error page
        // (`page` 1, `errorsPerPage` = the bound), load-api-reference-status-requests.html.
        val r =
          client.getLoaderJobStatus(
            GetLoaderJobStatusRequest
              .builder()
              .loadId(loadId)
              .details(true)
              .errors(true)
              .page(1)
              .errorsPerPage(GraphLoadErrorDetail.MaxErrorLogs)
              .build()
          )
        val payload =
          Option(r.payload()).filter(_.isMap).map(_.asMap().asScala.toMap).getOrElse(Map.empty)
        val overall = NeptuneGraph.obj(payload, "overallStatus")
        NeptuneGraph.text(overall, "status") match {
          case None =>
            Left(
              StorageError.Transient("neptunedata.GetLoaderJobStatus", "answer without a status")
            )
          case Some(st) =>
            val state = NeptuneGraph.state(st)
            val feedDocs = NeptuneGraph.list(payload, "failedFeeds").filter(_.isMap)
            val feeds =
              feedDocs.flatMap(f => NeptuneGraph.text(f.asMap().asScala.toMap, "status").toVector)
            val records = NeptuneGraph.number(overall, "totalRecords")
            val failed = state == GraphLoadState.FAILED
            Right(
              GraphLoadStatus(
                loadId,
                state,
                records,
                if (failed) (st +: feeds).distinct else Vector.empty,
                NeptuneGraph.text(overall, "fullUri"),
                Option.when(failed)(NeptuneGraph.failure(st, overall, feedDocs, payload))
              )
            )
        }
      }

  override def listLoads(limit: Int): Either[StorageError, Vector[String]] =
    if (limit < 1 || limit > ServiceLimits.NeptuneLoadListMax)
      Left(StorageError.Invalid(s"limit must be within 1..${ServiceLimits.NeptuneLoadListMax}"))
    else
      AwsErrors.plain("neptunedata.ListLoaderJobs", "load jobs") {
        val r = client.listLoaderJobs(
          ListLoaderJobsRequest.builder().limit(limit).includeQueuedLoads(true).build()
        )
        Right(
          Option(r.payload())
            .filter(_.hasLoadIds)
            .map(_.loadIds().asScala.toVector)
            .getOrElse(Vector.empty)
            .take(limit)
        )
      }
}

object NeptuneGraph {

  /** The loader status text to the port state (see `NeptuneBulkLoader`). */
  def state(status: String): GraphLoadState = status match {
    case "LOAD_NOT_STARTED" | "LOAD_IN_QUEUE" => GraphLoadState.QUEUED
    case "LOAD_IN_PROGRESS"                   => GraphLoadState.IN_PROGRESS
    case "LOAD_COMPLETED"                     => GraphLoadState.COMPLETED
    case _                                    => GraphLoadState.FAILED
  }

  private[aws] def obj(m: Map[String, Document], k: String): Map[String, Document] =
    m.get(k).filter(d => d != null && d.isMap).map(_.asMap().asScala.toMap).getOrElse(Map.empty)

  private[aws] def list(m: Map[String, Document], k: String): Vector[Document] =
    m.get(k)
      .filter(d => d != null && d.isList)
      .map(_.asList().asScala.toVector)
      .getOrElse(Vector.empty)
      .filter(_ != null)

  private[aws] def text(m: Map[String, Document], k: String): Option[String] =
    m.get(k).filter(d => d != null && d.isString).map(_.asString())

  /** A number field as a whole number (a fractional one is truncated); 0 when absent. */
  private[aws] def number(m: Map[String, Document], k: String): Long =
    m.get(k).filter(d => d != null && d.isNumber).map(_.asNumber().longValue()).getOrElse(0L)

  private def numberOpt(m: Map[String, Document], k: String): Option[Long] =
    m.get(k).filter(d => d != null && d.isNumber).map(_.asNumber().longValue())

  /** The bounded error detail of a FAILED load (P15-WO-48) from a `details=true&errors=true` status
    * payload (load-api-reference-status-response.html): `overallStatus` counters, the `failedFeeds`
    * and `errors.errorLogs` (`errorCode`, `errorMessage`, `fileName`, `recordNum`) with
    * `errors.startIndex` and `errors.endIndex`. Absent fields read as empty or 0; nothing beyond
    * the bound of `GraphLoadErrorDetail` is kept.
    */
  def failure(
      status: String,
      overall: Map[String, Document],
      feedDocs: Vector[Document],
      payload: Map[String, Document]
  ): GraphLoadErrorDetail = {
    val feeds = feedDocs.map { d =>
      val f = d.asMap().asScala.toMap
      GraphLoadFeed(
        text(f, "fullUri").getOrElse(""),
        text(f, "status").getOrElse(""),
        number(f, "totalRecords"),
        number(f, "parsingErrors"),
        number(f, "datatypeMismatchErrors"),
        number(f, "insertErrors")
      )
    }
    val errors = obj(payload, "errors")
    val logs = list(errors, "errorLogs").filter(_.isMap).map { d =>
      val l = d.asMap().asScala.toMap
      GraphLoadErrorLog(
        text(l, "errorCode").getOrElse(""),
        text(l, "errorMessage").getOrElse(""),
        text(l, "fileName").getOrElse(""),
        number(l, "recordNum")
      )
    }
    GraphLoadErrorDetail.bounded(
      GraphLoadErrorDetail(
        status,
        number(overall, "totalRecords"),
        number(overall, "parsingErrors"),
        number(overall, "datatypeMismatchErrors"),
        number(overall, "insertErrors"),
        feeds,
        feeds.size,
        logs,
        numberOpt(errors, "startIndex"),
        numberOpt(errors, "endIndex"),
        truncated = false
      )
    )
  }

  private val IntegerText = "^-?[0-9]+$".r

  /** One result value to a `GraphValue`; a map (node, relationship, map) is `Invalid`. */
  def value(column: String, d: Document): Either[StorageError, GraphValue] =
    if (d == null || d.isNull) Right(GraphValue.GNull)
    else if (d.isString) Right(GraphValue.GString(d.asString()))
    else if (d.isBoolean) Right(GraphValue.GBool(d.asBoolean()))
    else if (d.isNumber) {
      val n = d.asNumber()
      val t = n.stringValue()
      if (IntegerText.matches(t) && t.length <= 18) Right(GraphValue.GLong(n.longValue()))
      else Right(GraphValue.GDouble(n.doubleValue()))
    } else if (d.isList)
      d.asList()
        .asScala
        .toVector
        .foldLeft[Either[StorageError, Vector[GraphValue]]](Right(Vector.empty)) { (acc, x) =>
          acc.flatMap(xs => value(column, x).map(xs :+ _))
        }
        .map(GraphValue.GList(_))
    else
      Left(
        StorageError.Invalid(s"column $column holds a map, node or relationship; return scalars")
      )

  private def json(v: GraphValue): Either[StorageError, ujson.Value] = v match {
    case GraphValue.GString(s) => Right(ujson.Str(s))
    case GraphValue.GLong(l)   =>
      Right(ujson.Num(l.toDouble)).filterOrElse(
        _ => math.abs(l) <= (1L << 53),
        StorageError.Invalid("an integer parameter beyond +/- 2^53")
      )
    case GraphValue.GDouble(d) if d.isNaN || d.isInfinite =>
      Left(StorageError.Invalid("a parameter is not finite"))
    case GraphValue.GDouble(d) => Right(ujson.Num(d))
    case GraphValue.GBool(b)   => Right(ujson.Bool(b))
    case GraphValue.GNull      => Right(ujson.Null)
    case GraphValue.GList(vs)  =>
      vs.foldLeft[Either[StorageError, Vector[ujson.Value]]](Right(Vector.empty))((acc, x) =>
        acc.flatMap(xs => json(x).map(xs :+ _))
      ).map(xs => ujson.Arr.from(xs))
  }

  /** The parameters as one JSON object (the `parameters` field of the openCypher request). */
  def paramsJson(parameters: Map[String, GraphValue]): Either[StorageError, String] =
    parameters.toVector
      .sortBy(_._1)
      .foldLeft[Either[StorageError, Vector[(String, ujson.Value)]]](Right(Vector.empty)) {
        case (acc, (k, v)) => acc.flatMap(xs => json(v).map(j => xs :+ (k -> j)))
      }
      .map(kvs => ujson.write(ujson.Obj.from(kvs)))
}
