package org.scholarchain.storage.fake

import scala.collection.mutable

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{VectorIndexSpec, VectorIndexes}

/** In-memory `VectorIndex` holding the indexes Terraform would create (`indexes`: physical name to
  * definition). Enforces the S3 Vectors rules the port relies on: at most 500 vectors per put and
  * 100 keys per get, distinct keys per call, the index dimension, the metadata limits of the
  * definition (a put with oversized or undeclared metadata fails, as the service answers 400), a
  * filter only on filterable keys, top-K within 1..10,000. A put on an existing key replaces it, as
  * the service does; `mutations` counts vectors written.
  */
final class InMemoryVectorIndex(indexes: Map[String, VectorIndexSpec]) extends VectorIndex {

  private val data = mutable.HashMap.empty[String, mutable.TreeMap[String, VectorRecord]]
  private val transient = mutable.HashMap.empty[String, Int]
  var mutations: Int = 0
  var putSizes: Vector[Int] = Vector.empty
  var getSizes: Vector[Int] = Vector.empty
  var describeOverride: Map[String, Option[VectorIndexDescription]] = Map.empty

  private val permanent = mutable.HashMap.empty[String, Int]

  def transientNext(op: String, n: Int): Unit = transient.update(op, n)
  def permanentNext(op: String, n: Int): Unit = permanent.update(op, n)
  def vectors(index: String): Vector[VectorRecord] =
    data.get(index).map(_.values.toVector).getOrElse(Vector.empty)

  /** Puts a vector directly (fixtures), bypassing the port and the counter. */
  def seed(index: String, v: VectorRecord): Unit =
    data.getOrElseUpdate(index, mutable.TreeMap.empty).update(v.key, v)

  private def call(op: String): Option[StorageError] =
    (transient.get(op), permanent.get(op)) match {
      case (Some(n), _) if n > 0 =>
        transient.update(op, n - 1); Some(StorageError.Transient(op, "ThrottlingException"))
      case (_, Some(n)) if n > 0 =>
        permanent.update(op, n - 1); Some(StorageError.Invalid(s"$op: AccessDeniedException"))
      case _ => None
    }

  private def spec(index: String) =
    indexes.get(index).toRight(StorageError.NotFound(s"index $index"))

  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
    describeOverride.get(index) match {
      case Some(d) => Right(d)
      case None    =>
        Right(
          indexes
            .get(index)
            .map(s =>
              VectorIndexDescription(
                index,
                s.dimension,
                s.metric,
                s.nonFilterableKeys.map(_.name).toSet
              )
            )
        )
    }

  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] =
    call("put").toLeft(()).flatMap(_ => spec(index)).flatMap { s =>
      putSizes :+= vectors.size
      if (vectors.isEmpty || vectors.size > ServiceLimits.VectorsPerPut)
        Left(StorageError.LimitExceeded("VectorsPerPut", s"${vectors.size} vectors"))
      else if (vectors.map(_.key).distinct.size != vectors.size)
        Left(StorageError.Invalid("duplicate keys in one PutVectors call"))
      else
        vectors.collectFirst {
          case v if v.key == null || v.key.isEmpty || v.key.length > 1024 =>
            StorageError.Invalid("bad key")
          case v if v.data.size != s.dimension =>
            StorageError.Invalid(s"${v.key}: dimension ${v.data.size}")
          case v if VectorIndexes.checkMetadata(s, v.metadata).isLeft =>
            VectorIndexes.checkMetadata(s, v.metadata).swap.toOption.get
        } match {
          case Some(e) => Left(e)
          case None    =>
            val t = data.getOrElseUpdate(index, mutable.TreeMap.empty)
            vectors.foreach { v =>
              t.update(v.key, v); mutations += 1
            }
            Right(())
        }
    }

  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
    call("get").toLeft(()).flatMap(_ => spec(index)).flatMap { _ =>
      getSizes :+= keys.size
      if (keys.isEmpty || keys.size > ServiceLimits.VectorsPerGet)
        Left(StorageError.LimitExceeded("VectorsPerGet", s"${keys.size} keys"))
      else Right(keys.flatMap(k => data.get(index).flatMap(_.get(k))))
    }

  private def matches(f: MetadataFilter, m: Map[String, MetadataValue]): Boolean = {
    import MetadataFilter.*
    def num(k: String) = m.get(k).collect { case MetadataValue.Num(d) => d }
    def eq(k: String, v: MetadataValue) = (m.get(k), v) match {
      case (Some(MetadataValue.StrList(vs)), MetadataValue.Str(s)) => vs.contains(s)
      case (Some(x), y)                                            => x == y
      case _                                                       => false
    }
    f match {
      case Eq(k, v)  => eq(k, v)
      case In(k, vs) => vs.exists(eq(k, _))
      case Gte(k, d) => num(k).exists(_ >= d)
      case Lte(k, d) => num(k).exists(_ <= d)
      case Exists(k) => m.contains(k)
      case And(fs)   => fs.forall(matches(_, m))
      case Or(fs)    => fs.exists(matches(_, m))
    }
  }

  def query(
      index: String,
      embedding: Vector[Float],
      topK: Int,
      filter: Option[MetadataFilter]
  ): Either[StorageError, Vector[VectorMatch]] =
    call("query").toLeft(()).flatMap(_ => spec(index)).flatMap { s =>
      val bad = filter.toVector
        .flatMap(MetadataFilter.keys)
        .filterNot(k => s.filterableKeys.exists(_.name == k))
      if (topK < 1 || topK > ServiceLimits.VectorQueryMaxTopK)
        Left(StorageError.Invalid("topK out of range"))
      else if (embedding.size != s.dimension) Left(StorageError.Invalid("query dimension"))
      else if (bad.nonEmpty) Left(StorageError.Invalid(s"not filterable: ${bad.mkString(", ")}"))
      else {
        def dist(v: Vector[Float]): Double = s.metric match {
          case DistanceMetric.COSINE =>
            val dot = v.zip(embedding).map((a, b) => a.toDouble * b).sum
            val n = math.sqrt(v.map(x => x.toDouble * x).sum) * math.sqrt(
              embedding.map(x => x.toDouble * x).sum
            )
            1.0 - dot / n
          case DistanceMetric.EUCLIDEAN =>
            math.sqrt(v.zip(embedding).map((a, b) => math.pow(a.toDouble - b, 2)).sum)
        }
        Right(
          vectors(index)
            .filter(v => filter.forall(matches(_, v.metadata)))
            .map(v => VectorMatch(v.key, dist(v.data), v.metadata))
            .sortBy(m => (m.distance, m.key))
            .take(topK)
        )
      }
    }
}

/** A Neptune bulk loader over the in-memory object store. It checks what the loader would refuse (a
  * non-openCypher format, a non-S3 source, a missing role ARN, an unknown dependency, more than 64
  * queued or running loads) and models the job life cycle and the `mode` source semantics the
  * storage loader relies on (load-api-reference-load.html):
  *
  *   - NEW processes every file under the source folder at submit time;
  *   - RESUME needs an earlier job from the same source (otherwise it is refused) and processes
  *     only the files earlier jobs from that source did not load ("it only tries to process failed
  *     files"); a file added to the folder afterwards is NOT picked up (the conservative reading);
  *   - AUTO is NEW when no earlier job used the source, else RESUME;
  *   - a job starts in `initialState` (COMPLETED by default; IN_PROGRESS or QUEUED for a pending
  *     load), or FAILED when `failNextLoads` is set; a job with a pending dependency is QUEUED and
  *     follows its dependency at the next `status` call; a dependency that FAILED fails the job.
  *
  * `loaded` holds the URIs of the files whose job COMPLETED: the content of the graph. Tests move a
  * pending job with `complete(id)` or `fail(id)`.
  */
final class RecordingGraphBulkLoader(objects: InMemoryObjectStore) extends GraphBulkLoader {

  private final case class Job(
      id: String,
      request: GraphLoadRequest,
      files: Set[String],
      var state: GraphLoadState,
      var errors: Vector[String],
      var failure: Option[GraphLoadErrorDetail] = None
  )

  var requests: Vector[GraphLoadRequest] = Vector.empty
  var statusCalls: Int = 0
  var initialState: GraphLoadState = GraphLoadState.COMPLETED
  var loaded: Set[String] = Set.empty
  private var jobs = Vector.empty[Job]
  private var failNextSubmits = 0
  private var failNextLoadCount = 0

  def transientNext(n: Int): Unit = failNextSubmits = n
  def failNextLoads(n: Int): Unit = failNextLoadCount = n

  /** P15-WO-48: the error detail a FAILED job reports in `status` (`failure`), as the Neptune
    * adapter reads it from `details=true&errors=true`; a function of the job's load ID. `None` (the
    * default) reports none, as before.
    */
  var failureDetail: String => Option[GraphLoadErrorDetail] = _ => None

  /** P11-REPAIR-06: the next `n` submits matching `when` are ACCEPTED (the job exists and runs) but
    * their response is lost: the caller gets `Transient`, as on a timeout after Neptune took the
    * request. Every accepted job ID is in `acceptedIds`, lost or not.
    */
  def loseNextResponses(n: Int, when: GraphLoadRequest => Boolean = _ => true): Unit = {
    loseResponses = n; loseWhen = when
  }
  private var loseResponses = 0
  private var loseWhen: GraphLoadRequest => Boolean = _ => true
  var acceptedIds: Vector[String] = Vector.empty

  /** P11-REPAIR-17 (review finding P11-R2-01): late acceptance. The next `n` submits matching
    * `when` (after any `transientNext` refusals) answer `Transient` at once, as on a client timeout
    * while the request is still in flight, and Neptune registers the job only later: it is
    * invisible to the next `afterListings` calls of `listLoads` and is registered by the one after
    * them (or by `registerLateNow()`), at which point it joins `requests`, `acceptedIds` and the
    * listing and starts like any accepted job. A job that would be refused at registration time is
    * dropped (never accepted).
    */
  def acceptLate(
      n: Int,
      afterListings: Int,
      when: GraphLoadRequest => Boolean = _ => true
  ): Unit = {
    lateSubmits = n; lateAfter = afterListings; lateWhen = when
  }

  /** Registers every late job still in flight now (P11-REPAIR-17). */
  def registerLateNow(): Unit = {
    val due = inFlight
    inFlight = Vector.empty
    due.foreach((r, _) => if (refusal(r).isEmpty) register(r))
  }

  /** How many late jobs are still in flight (not yet registered). */
  def lateInFlight: Int = inFlight.size

  private var lateSubmits = 0
  private var lateAfter = 0
  private var lateWhen: GraphLoadRequest => Boolean = _ => true
  private var inFlight = Vector.empty[(GraphLoadRequest, Int)]

  /** Every load ID passed to `status`, in call order (P11-REPAIR-17: shows a load was polled). */
  var statusIds: Vector[String] = Vector.empty

  /** The files a job was asked to process. */
  def filesOf(loadId: String): Set[String] =
    jobs.find(_.id == loadId).map(_.files).getOrElse(Set.empty)

  def complete(loadId: String): Unit = jobs.find(_.id == loadId).foreach { j =>
    j.state = GraphLoadState.COMPLETED; loaded ++= j.files
  }

  def fail(loadId: String): Unit = jobs.find(_.id == loadId).foreach { j =>
    j.state = GraphLoadState.FAILED; j.errors = Vector("LOAD_FAILED");
    j.failure = failureDetail(j.id)
  }

  private def filesUnder(source: String): Set[String] = {
    val rest = source.stripPrefix("s3://")
    val slash = rest.indexOf('/')
    val (bucket, prefix) = (rest.substring(0, slash), rest.substring(slash + 1))
    objects.keys(bucket, prefix).map(k => s"s3://$bucket/$k").toSet
  }

  private def start(j: Job): Unit =
    if (failNextLoadCount > 0) {
      failNextLoadCount -= 1; j.state = GraphLoadState.FAILED; j.errors = Vector("LOAD_FAILED")
      j.failure = failureDetail(j.id)
    } else {
      j.state = initialState
      if (initialState == GraphLoadState.COMPLETED) loaded ++= j.files
    }

  /** Moves queued jobs whose dependencies finished. */
  private def advance(): Unit = jobs.filter(_.state == GraphLoadState.QUEUED).foreach { j =>
    val deps = jobs.filter(d => j.request.dependencies.contains(d.id))
    if (deps.exists(_.state == GraphLoadState.FAILED)) {
      j.state = GraphLoadState.FAILED
      j.errors = Vector("LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED")
    } else if (deps.forall(_.state == GraphLoadState.COMPLETED)) start(j)
  }

  def submit(request: GraphLoadRequest): Either[StorageError, String] =
    if (failNextSubmits > 0) {
      failNextSubmits -= 1; Left(StorageError.Transient("submit", "TooManyRequests"))
    } else if (lateSubmits > 0 && lateWhen(request) && refusal(request).isEmpty) {
      lateSubmits -= 1
      inFlight :+= (request -> lateAfter)
      Left(StorageError.Transient("neptune-loader", "timeout: request still in flight"))
    } else
      refusal(request) match {
        case Some(e) => Left(e)
        case None    =>
          val id = register(request)
          if (loseResponses > 0 && loseWhen(request)) {
            loseResponses -= 1
            Left(
              StorageError.Transient("neptune-loader", "timeout: response lost after acceptance")
            )
          } else Right(id)
      }

  /** What the loader would refuse `request` with now; `None` when it would accept it. */
  private def refusal(request: GraphLoadRequest): Option[StorageError] = {
    val prior = jobs.filter(_.request.source == request.source)
    if (request.format != "opencypher")
      Some(StorageError.Invalid("format must be opencypher"))
    else if (
      !request.source.startsWith("s3://") || !request.source.stripPrefix("s3://").contains('/')
    )
      Some(StorageError.Invalid("source must be an S3 URI"))
    else if (request.iamRoleArn == null || request.iamRoleArn.isEmpty)
      Some(StorageError.Invalid("iamRoleArn"))
    else if (!request.dependencies.forall(d => jobs.exists(_.id == d)))
      Some(StorageError.Invalid("unknown dependency"))
    else if (request.mode == LoadMode.RESUME && prior.isEmpty)
      Some(StorageError.Invalid("RESUME: no earlier load from this source"))
    else if (
      jobs.count(j =>
        j.state == GraphLoadState.QUEUED || j.state == GraphLoadState.IN_PROGRESS
      ) >= ServiceLimits.NeptuneQueuedLoads
    )
      Some(StorageError.LimitExceeded("NeptuneQueuedLoads", "queue full"))
    else None
  }

  /** Creates and starts the job of an accepted `request`; returns its load ID. */
  private def register(request: GraphLoadRequest): String = {
    val prior = jobs.filter(_.request.source == request.source)
    val resume =
      request.mode == LoadMode.RESUME || (request.mode == LoadMode.AUTO && prior.nonEmpty)
    val files =
      if (resume) prior.flatMap(_.files).toSet -- loaded else filesUnder(request.source)
    requests :+= request
    val j = Job(f"load-${requests.size}%04d", request, files, GraphLoadState.QUEUED, Vector.empty)
    jobs :+= j
    val deps = jobs.filter(d => request.dependencies.contains(d.id))
    if (deps.forall(_.state == GraphLoadState.COMPLETED)) start(j) else advance()
    acceptedIds :+= j.id
    j.id
  }

  def status(loadId: String): Either[StorageError, GraphLoadStatus] = {
    statusCalls += 1
    statusIds :+= loadId
    advance()
    jobs.find(_.id == loadId) match {
      case Some(j) =>
        Right(
          GraphLoadStatus(
            loadId,
            j.state,
            if (j.state == GraphLoadState.COMPLETED) j.files.size.toLong else 0L,
            j.errors,
            Some(j.request.source),
            if (j.state == GraphLoadState.FAILED) j.failure else None
          )
        )
      case None => Left(StorageError.NotFound(loadId))
    }
  }

  var listCalls: Int = 0

  /** Every accepted job, most recent first, at most `limit` (1 to `NeptuneLoadListMax`), queued
    * jobs included, as `GET /loader` lists them (P11-REPAIR-06).
    */
  override def listLoads(limit: Int): Either[StorageError, Vector[String]] = {
    listCalls += 1
    // P11-REPAIR-17: a late job missing no more listings is registered now; the others miss this one.
    val (due, waiting) = inFlight.partition(_._2 <= 0)
    inFlight = waiting.map((r, n) => r -> (n - 1))
    due.foreach((r, _) => if (refusal(r).isEmpty) register(r))
    if (limit < 1 || limit > ServiceLimits.NeptuneLoadListMax)
      Left(StorageError.Invalid(s"limit must be within 1..${ServiceLimits.NeptuneLoadListMax}"))
    else Right(jobs.reverse.take(limit).map(_.id))
  }
}

/** A read-only graph that answers from a fixed function and records every query. */
final class InMemoryGraphQuery(answer: ParameterizedQuery => Vector[Map[String, GraphValue]])
    extends GraphQuery {
  var queries: Vector[ParameterizedQuery] = Vector.empty
  def run(query: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] = {
    queries :+= query
    Right(answer(query).take(query.maxRows))
  }
}
