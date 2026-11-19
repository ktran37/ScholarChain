package org.scholarchain.rag.clients

import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Duration

import scala.util.Try

import org.scholarchain.rag.embedding.BatchEmbedder
import org.scholarchain.storage.api.{EmbedError, Embedder, EmbeddingDocument, Redacted}

/** Voyage `input_type`: `document` for indexing (the loader and the embedding worker), `query` for
  * retrieval (the query embedder of the semantic retriever).
  */
enum VoyageInputType(val wire: String, val task: String) {
  case DOCUMENT extends VoyageInputType("document", "EMBED_DOCUMENT")
  case QUERY extends VoyageInputType("query", "EMBED_QUERY")
}

/** Settings of the Voyage embeddings client.
  *
  * @param modelId
  *   `models.voyage.modelId` (default `voyage-4-lite`; equal to `models.embeddingModel`)
  * @param baseUrl
  *   `models.voyage.baseUrl`, joined with `/v1/embeddings` by `BaseUrls.join`
  * @param dimension
  *   `models.effectiveEmbeddingDimension`: `output_dimension`, one of
  *   `VoyageEmbedder.SupportedDimensions` (review P13B-R2-07)
  */
final case class VoyageSettings(
    modelId: String,
    baseUrl: String,
    dimension: Int,
    inputType: VoyageInputType,
    requestTimeoutMs: Int,
    retry: RetryPolicy
)

/** The `Embedder` (and `BatchEmbedder`) port over the Voyage embeddings API on the JDK HTTP client
  * (P13B-B5). API facts from https://docs.voyageai.com/reference/embeddings-api, read by the
  * orchestrator on 2026-11-17 and quoted in work order P13B-B5; not fetched here and not verified
  * against the live API in this build:
  *
  *   - `POST {baseUrl}/v1/embeddings`, header `Authorization: Bearer <key>`, body `{"input": [...],
  *     "model": "voyage-4-lite", "input_type": "document" | "query", "output_dimension": 256,
  *     "truncation": false}` (`output_dtype` left at its default `float`);
  *   - `voyage-4-lite` gives `output_dimension` 2048, 1024 (default), 512 or 256; at most 1,000
  *     inputs and 1M tokens per request. A batch is split at `MaxInputsPerRequest` inputs and at
  *     `MaxBytesPerRequest` UTF-8 bytes of input text (a conservative stand-in for the token limit:
  *     no tokenizer is available here, and a token covers at least one byte);
  *   - the response `data[].embedding` is ordered by `data[].index`; every index 0..n-1 must appear
  *     once and every vector must have `dimension` finite values, not all zero, else the response
  *     is refused (`EmbedError.Unavailable`); each vector is scaled to unit L2 length (cosine
  *     distance does not change);
  *   - 429 and 5xx (and connection failures) are retried within `retry`, then `Transient`; 400 is
  *     `InvalidInput`; 401, 403, 404 and every other status are `Unavailable`. Error details are
  *     fixed texts with the status code: the response `detail` is never copied (it can echo input
  *     text).
  *
  * The API key is given once (read by `ModelClients` through `SecretReader` from
  * `secrets.voyageApiKeySecretId` only) and revealed only into the `Authorization` header.
  */
final class VoyageEmbedder private (
    settings: VoyageSettings,
    val endpoint: URI,
    key: Redacted,
    transport: HttpTransport,
    sink: ModelCallSink,
    prices: Vector[ModelPrice],
    sleep: Long => Unit
) extends Embedder
    with BatchEmbedder {

  val modelId: String = settings.modelId
  val dimension: Int = settings.dimension
  def inputType: VoyageInputType = settings.inputType

  def embed(text: String): Either[EmbedError, Vector[Float]] =
    embedBatch(Vector(text)).flatMap(
      _.headOption.toRight(EmbedError.Unavailable("voyage: no vector returned"))
    )

  def embedBatch(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]] =
    if (texts == null) Left(EmbedError.InvalidInput("no texts"))
    else
      texts.zipWithIndex.collectFirst {
        case (t, i) if t == null || t.trim.isEmpty =>
          EmbedError.InvalidInput(s"text $i is blank")
        case (t, i) if t.length > EmbeddingDocument.MaxTextLength =>
          EmbedError.InvalidInput(
            s"text $i is longer than ${EmbeddingDocument.MaxTextLength} characters"
          )
      } match {
        case Some(e) => Left(e)
        case None    =>
          VoyageEmbedder
            .requests(texts)
            .foldLeft[Either[EmbedError, Vector[Vector[Float]]]](Right(Vector.empty)) {
              (acc, chunk) => acc.flatMap(done => request(chunk).map(done ++ _))
            }
      }

  /** The request body of one chunk (no secret in it). */
  def body(texts: Vector[String]): ujson.Obj = ujson.Obj(
    "input" -> ujson.Arr.from(texts.map(ujson.Str(_))),
    "model" -> ujson.Str(settings.modelId),
    "input_type" -> ujson.Str(settings.inputType.wire),
    "output_dimension" -> ujson.Num(settings.dimension),
    "truncation" -> ujson.False
  )

  private def request(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]] = {
    val payload = ujson.write(body(texts))
    val headers = Vector(
      "Authorization" -> s"Bearer ${key.reveal}",
      "content-type" -> "application/json"
    )
    val timeout = Duration.ofMillis(settings.requestTimeoutMs.toLong)
    def log(
        n: Int,
        started: Long,
        outcome: CallOutcome,
        status: Option[Int],
        rid: Option[String],
        tokens: Option[Int]
    ): Unit =
      ModelCallSink.safely(
        sink,
        ModelCallLog(
          ModelCallLog.SchemaVersion,
          ModelCallLog.Event,
          VoyageEmbedder.Provider,
          settings.modelId,
          settings.inputType.task,
          None,
          rid,
          1,
          n,
          texts.size,
          tokens.getOrElse(0),
          0,
          0,
          0,
          tokens.map(_ => org.scholarchain.rag.llm.TokenCountSource.MODEL),
          (System.nanoTime() - started) / 1000000L,
          outcome,
          status,
          None,
          tokens.flatMap(t =>
            PriceTable.estimateUsd(prices, VoyageEmbedder.Provider, settings.modelId, t, 0, 0, 0)
          ),
          PriceTable.Version
        )
      )
    def attempt(n: Int): Either[EmbedError, Vector[Vector[Float]]] = {
      val started = System.nanoTime()
      transport.post(endpoint, headers, payload, timeout) match {
        case Left(failure) =>
          log(n, started, CallOutcome.CONNECTION_ERROR, None, None, None)
          settings.retry.delayBefore(n, None) match {
            case Some(ms) => sleep(ms); attempt(n + 1)
            case None     => Left(EmbedError.Transient(s"voyage: no response ($failure)"))
          }
        case Right(reply) =>
          val rid = ClientText.requestId(
            reply.header("request-id").orElse(reply.header("x-request-id")),
            Some(key.reveal)
          )
          if (reply.status == 200)
            VoyageEmbedder.parse(reply.body, texts.size, settings.dimension) match {
              case Left(why) =>
                log(n, started, CallOutcome.INVALID_RESPONSE, Some(200), rid, None)
                Left(EmbedError.Unavailable(s"voyage: response refused ($why)"))
              case Right((vectors, tokens)) =>
                log(n, started, CallOutcome.OK, Some(200), rid, tokens)
                Right(vectors)
            }
          else if (reply.status == 429 || (reply.status >= 500 && reply.status <= 599)) {
            log(n, started, CallOutcome.HTTP_RETRYABLE, Some(reply.status), rid, None)
            settings.retry.delayBefore(n, reply.header("retry-after")) match {
              case Some(ms) => sleep(ms); attempt(n + 1)
              case None     => Left(EmbedError.Transient(s"voyage: HTTP ${reply.status}"))
            }
          } else {
            log(n, started, CallOutcome.HTTP_ERROR, Some(reply.status), rid, None)
            if (reply.status == 400)
              Left(EmbedError.InvalidInput("voyage: HTTP 400 (the input was refused)"))
            else Left(EmbedError.Unavailable(s"voyage: HTTP ${reply.status}"))
          }
      }
    }
    attempt(1)
  }

  override def toString: String =
    s"VoyageEmbedder($modelId, $dimension, ${settings.inputType.wire}, $endpoint, key hidden)"
}

object VoyageEmbedder {

  val Provider: String = "voyage"

  /** The model this build registers (`EmbeddingModels.VoyageLite`). */
  val Voyage4LiteId: String = "voyage-4-lite"

  /** `output_dimension` values Voyage documents for `voyage-4-lite` (2026-11-17). */
  val SupportedDimensions: Vector[Int] = Vector(256, 512, 1024, 2048)

  /** Inputs per request (Voyage limit for `voyage-4-lite`). */
  val MaxInputsPerRequest: Int = 1000

  /** Input text bytes per request: the stand-in for the 1M-token request limit. */
  val MaxBytesPerRequest: Long = 1000000L

  /** `texts` split into requests of at most `MaxInputsPerRequest` inputs and `MaxBytesPerRequest`
    * bytes (a single text is never split; one text is at most 8,192 characters).
    */
  def requests(texts: Vector[String]): Vector[Vector[String]] = {
    val out = Vector.newBuilder[Vector[String]]
    var cur = Vector.newBuilder[String]
    var count = 0
    var bytes = 0L
    texts.foreach { t =>
      val b = t.getBytes(StandardCharsets.UTF_8).length.toLong
      if (count > 0 && (count + 1 > MaxInputsPerRequest || bytes + b > MaxBytesPerRequest)) {
        out += cur.result(); cur = Vector.newBuilder[String]; count = 0; bytes = 0L
      }
      cur += t; count += 1; bytes += b
    }
    if (count > 0) out += cur.result()
    out.result()
  }

  /** The client, or why the settings are refused. A dimension outside `SupportedDimensions` is
    * refused here, at start (review P13B-R2-07). Package private (review P13B-R5-11): only
    * `ModelClients`, which applies the `ClientAccess` rule, and the client tests build one.
    */
  private[clients] def create(
      settings: VoyageSettings,
      key: Redacted,
      transport: HttpTransport,
      sink: ModelCallSink,
      prices: Vector[ModelPrice] = PriceTable.entries,
      sleep: Long => Unit = (ms: Long) => Thread.sleep(ms)
  ): Either[String, VoyageEmbedder] =
    if (settings == null) Left("no Voyage settings")
    else if (key == null) Left("no Voyage API key")
    else if (transport == null) Left("no HTTP transport")
    else if (settings.modelId == null || !settings.modelId.matches("^[A-Za-z0-9._:-]{1,256}$"))
      Left("models.voyage.modelId must be a model ID without white space")
    else if (!SupportedDimensions.contains(settings.dimension))
      Left(
        s"models.embeddingDimension must be one of ${SupportedDimensions.mkString(", ")} for " +
          s"Voyage $Voyage4LiteId"
      )
    else if (settings.inputType == null) Left("no Voyage input type")
    else if (settings.requestTimeoutMs < 1) Left("models.requestTimeoutMs must be positive")
    else if (settings.retry == null || settings.retry.maxRetries < 0)
      Left("models.maxRetries must not be negative")
    else
      BaseUrls
        .join(settings.baseUrl, "embeddings")
        .left
        .map(e => s"models.voyage.baseUrl: $e")
        .map(uri => new VoyageEmbedder(settings, uri, key, transport, sink, prices, sleep))

  /** The vectors of a 200 body, by `index`, each checked and unit-normalized, and the reported
    * `usage.total_tokens`. `Left` with a fixed reason when any check fails.
    */
  def parse(
      body: String,
      expected: Int,
      dimension: Int
  ): Either[String, (Vector[Vector[Float]], Option[Int])] =
    Try(ujson.read(body)).toOption match {
      case Some(o: ujson.Obj) =>
        o.value.get("data") match {
          case Some(ujson.Arr(items)) =>
            val parsed = items.toVector.map {
              case e: ujson.Obj =>
                (e.value.get("index"), e.value.get("embedding")) match {
                  case (Some(ujson.Num(i)), Some(ujson.Arr(xs)))
                      if i == math.rint(i) && xs.forall(_.isInstanceOf[ujson.Num]) =>
                    Some(i.toInt -> xs.toVector.map(_.num))
                  case _ => None
                }
              case _ => None
            }
            if (parsed.exists(_.isEmpty)) Left("an item is not an embedding with an index")
            else {
              val byIndex = parsed.flatten
              val indices = byIndex.map(_._1)
              if (byIndex.size != expected || indices.sorted != (0 until expected).toVector)
                Left("the indices are not exactly 0..n-1")
              else
                byIndex.sortBy(_._1).map(_._2) match {
                  case vs if vs.exists(_.size != dimension) =>
                    Left("a vector has another dimension")
                  case vs if vs.exists(_.exists(d => d.isNaN || d.isInfinite)) =>
                    Left("a vector has a value that is not finite")
                  case vs if vs.exists(_.forall(_ == 0.0)) => Left("a vector is all zero")
                  case vs                                  =>
                    val tokens = o.value
                      .get("usage")
                      .collect { case u: ujson.Obj =>
                        u.value.get("total_tokens").collect {
                          case ujson.Num(n) if n >= 0 && n <= Int.MaxValue => n.toInt
                        }
                      }
                      .flatten
                    Right(
                      (
                        vs.map { v =>
                          val norm = math.sqrt(v.map(x => x * x).sum)
                          v.map(x => (x / norm).toFloat)
                        },
                        tokens
                      )
                    )
                }
            }
          case _ => Left("no data list")
        }
      case _ => Left("not a JSON object")
    }
}
