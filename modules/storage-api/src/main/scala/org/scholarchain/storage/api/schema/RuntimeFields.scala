package org.scholarchain.storage.api.schema

import java.time.Instant
import java.util.regex.Pattern

import scala.util.Try

import org.scholarchain.storage.api.{AttributeValue, Item, StorageError}

/** Field shapes and bounds shared by the query runtime tables (`Tables.QueryJob`,
  * `Tables.IdempotencyKey`; P10-WO-02). Every bound keeps a key value far below
  * `ServiceLimits.DynamoPartitionKeyBytes` and an item below `ServiceLimits.DynamoItemBytes`; the
  * contract tests check both.
  */
object RuntimeFields {

  /** A job ID: `job-` and 8 to 64 of `[0-9A-Za-z]` (the README example `job-01J...`), at most 68
    * bytes.
    */
  val JobIdMaxBytes: Int = 68

  /** A session ID, as the rag workflow accepts it: 1 to 128 of `[A-Za-z0-9._:-]`. */
  val SessionIdMaxBytes: Int = 128

  /** The authenticated caller's stable, non-secret name: 1 to 128 of `[A-Za-z0-9._:@-]`. Never the
    * bearer token and never a value derived from it.
    */
  val PrincipalMaxBytes: Int = 128

  /** A route ID (the logical operation, for example `query.v1`): 1 to 64 of `[a-z0-9.-]`, starting
    * with a letter.
    */
  val RouteIdMaxBytes: Int = 64

  /** A stage or error code token: 1 to 64 of `[A-Z0-9_]`, starting with a letter. */
  val TokenMaxBytes: Int = 64

  private val JobIdRe = Pattern.compile("^job-[0-9A-Za-z]{8,64}$")
  private val SessionRe = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$")
  private val PrincipalRe = Pattern.compile("^[A-Za-z0-9._:@-]{1,128}$")
  private val RouteRe = Pattern.compile("^[a-z][a-z0-9.-]{0,63}$")
  private val TokenRe = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$")

  private def m(p: Pattern, s: String): Boolean = s != null && p.matcher(s).matches()

  def isJobId(s: String): Boolean = m(JobIdRe, s)
  def isSessionId(s: String): Boolean = m(SessionRe, s)
  def isPrincipal(s: String): Boolean = m(PrincipalRe, s)
  def isRouteId(s: String): Boolean = m(RouteRe, s)
  def isToken(s: String): Boolean = m(TokenRe, s)

  /** Text that must never be stored in a job or idempotency item: a bearer credential, a
    * `name=value` or `name: value` secret pair, a PEM block header, an AWS access key ID, or a
    * Secrets Manager ARN (an ARN names the account). A guard against obvious leaks, not a proof
    * that a text holds no secret: writers store a typed code and a short fixed message, never a
    * caught exception's text.
    */
  private val SecretLike: Vector[Pattern] = Vector(
    Pattern.compile("(?i)\\bbearer\\s+\\S"),
    Pattern.compile("(?i)\\bauthorization\\s*[:=]"),
    Pattern.compile(
      "(?i)\\b(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|credentials?)\\s*[:=]"
    ),
    Pattern.compile("-----BEGIN"),
    Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b"),
    Pattern.compile("(?i)arn:aws[a-z-]*:secretsmanager:")
  )

  /** Text that looks like a stack trace or an exception dump: a line break or tab, a JVM stack
    * frame (`at a.b.C.m(File.scala:1)`), or a fully qualified exception class name.
    */
  private val TraceLike: Vector[Pattern] = Vector(
    Pattern.compile("[\\r\\n\\t]"),
    Pattern.compile("\\bat\\s+[A-Za-z_$][\\w$]*(?:\\.[\\w$<>]+)+\\("),
    Pattern.compile("\\b(?:[a-z_$][\\w$]*\\.)+[A-Z][\\w$]*(?:Exception|Error|Throwable)\\b")
  )

  def secretLike(s: String): Boolean = s != null && SecretLike.exists(_.matcher(s).find())
  def traceLike(s: String): Boolean = s != null && TraceLike.exists(_.matcher(s).find())

  /** Attribute names that must never appear in a runtime table definition. */
  private val SecretNameRe =
    Pattern.compile("(?i)token|secret|password|passwd|credential|api[_-]?key|authorization|bearer")

  def secretLikeName(name: String): Boolean = name != null && SecretNameRe.matcher(name).find()

  // ---- item helpers -----------------------------------------------------------------------------

  private[schema] def str(s: String): AttributeValue = AttributeValue.S(s)
  private[schema] def num(n: Long): AttributeValue = AttributeValue.num(n)
  private[schema] def instant(i: Instant): AttributeValue = AttributeValue.S(i.toString)

  private[schema] def need[A](table: String, name: String, a: Option[A]): Either[StorageError, A] =
    a.toRight(StorageError.Invalid(s"$table item lacks $name or has the wrong type"))

  private[schema] def instantAt(
      table: String,
      item: Item,
      name: String
  ): Either[StorageError, Option[Instant]] =
    item.attributes.get(name) match {
      case None                      => Right(None)
      case Some(AttributeValue.S(s)) =>
        Try(Instant.parse(s)).toOption
          .map(Some(_))
          .toRight(StorageError.Invalid(s"$table item: $name is not an ISO-8601 instant"))
      case Some(_) => Left(StorageError.Invalid(s"$table item: $name is not a string"))
    }

  private[schema] def stringAt(
      table: String,
      item: Item,
      name: String
  ): Either[StorageError, Option[String]] =
    item.attributes.get(name) match {
      case None                      => Right(None)
      case Some(AttributeValue.S(s)) => Right(Some(s))
      case Some(_) => Left(StorageError.Invalid(s"$table item: $name is not a string"))
    }

  /** Refuses an item with an attribute the table does not declare. */
  private[schema] def onlyDeclared(
      table: String,
      item: Item,
      declared: Vector[String]
  ): Either[StorageError, Unit] = {
    val extra = item.attributes.keySet.diff(declared.toSet).toVector.sorted
    if (extra.isEmpty) Right(())
    else
      Left(StorageError.Invalid(s"$table item has undeclared attributes: ${extra.mkString(", ")}"))
  }

  private[schema] def firstViolation(
      table: String,
      vs: Vector[String]
  ): Either[StorageError, Unit] =
    if (vs.isEmpty) Right(()) else Left(StorageError.Invalid(s"$table: ${vs.mkString("; ")}"))
}
