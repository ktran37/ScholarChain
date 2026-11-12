package org.scholarchain.core.config

import org.scholarchain.core.{SchemaVersions, Violation, ViolationCode}

/** The text of one configuration document and its name (for example the file name). The caller
  * reads the file; core does no I/O.
  */
final case class ConfigDocument(name: String, text: String)

/** SEAM: turns the text of one configuration document into a JSON tree.
  *
  * `HoconDocumentParser` is the HOCON implementation (library approved in
  * `docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md`). No YAML parser is approved.
  * Implementations must be pure (text in, tree out) and must report errors as violations whose path
  * is the document name.
  */
trait ConfigDocumentParser {
  def parse(documentName: String, text: String): Either[Vector[Violation], ujson.Value]
}

object ConfigDocumentParser {

  /** Reports that no parser is installed; kept for callers that run without a document parser. */
  object Unavailable extends ConfigDocumentParser {
    def parse(documentName: String, text: String): Either[Vector[Violation], ujson.Value] =
      Left(
        Vector(
          Violation(
            ViolationCode.CONFIG_PARSER_UNAVAILABLE,
            "configParser",
            "No HOCON or YAML parser is installed. Adding one needs a human-written library approval record (docs/agents.md, amendment A)."
          )
        )
      )
  }
}

/** Configuration entry points. Both are pure: `env` is the process environment (`sys.env`), passed
  * in, and no file is read.
  *
  *   - `fromEnvironment(env)`: builds the configuration from environment variables alone, with no
  *     document and no parser. Every required field must be supplied as `SCHOLARCHAIN_<FIELD_PATH>`
  *     (`ConfigSchema.fields` lists the names; the secret references and the storage-load values
  *     are optional, and the `dynamoDb` names are all required once any of them is set); the schema
  *     version is `config-v1` and is not read from the environment. Use it in services, jobs and
  *     tests or whenever the whole configuration is injected through the environment.
  *   - `load(documents, parser, env)`: parses documents with the supplied parser, then resolves
  *     them with the environment overlay. Precedence among documents is the order of `documents`,
  *     lowest first: pass the base `application` document, then `application-<environment>` if
  *     there is one. With no document, every required field (including `schemaVersion`) is reported
  *     missing; use `fromEnvironment` instead.
  *
  * HOCON `${X}` substitution is never applied by the library: `HoconDocumentParser` does not
  * resolve, so a quoted `"${X}"` reaches `ConfigResolver`, which reads only `SCHOLARCHAIN_*`
  * variables and `ConfigSchema.placeholderAllowlist`; an unquoted HOCON substitution is rejected.
  */
object ConfigLoader {

  /** Name used for the in-code document that carries the schema version. */
  private val EnvironmentLayerName = "environment"

  def fromEnvironment(env: Map[String, String]): Either[Vector[Violation], ScholarChainConfig] =
    ConfigResolver.resolve(
      Vector(
        ConfigLayer(
          EnvironmentLayerName,
          ujson.Obj("schemaVersion" -> ujson.Str(SchemaVersions.Config.current))
        )
      ),
      env
    )

  def load(
      documents: Vector[ConfigDocument],
      parser: ConfigDocumentParser,
      env: Map[String, String]
  ): Either[Vector[Violation], ScholarChainConfig] =
    parseAll(documents, parser).flatMap(ConfigResolver.resolve(_, env))

  /** `fromEnvironment` for the Spark analytics document (`spark-analytics-config-v1`): every field
    * from `SCHOLARCHAIN_SPARK_ANALYTICS_<PATH>` (`SparkAnalyticsConfigSchema.fields`).
    */
  def sparkAnalyticsFromEnvironment(
      env: Map[String, String]
  ): Either[Vector[Violation], SparkAnalyticsConfig] =
    ConfigResolver.resolveSparkAnalytics(
      Vector(
        ConfigLayer(
          EnvironmentLayerName,
          ujson.Obj("schemaVersion" -> ujson.Str(SchemaVersions.SparkAnalyticsConfig.current))
        )
      ),
      env
    )

  /** `load` for the Spark analytics document (`spark-analytics-config-v1`), with the same parser
    * seam, document precedence, and environment overlay.
    */
  def loadSparkAnalytics(
      documents: Vector[ConfigDocument],
      parser: ConfigDocumentParser,
      env: Map[String, String]
  ): Either[Vector[Violation], SparkAnalyticsConfig] =
    parseAll(documents, parser).flatMap(ConfigResolver.resolveSparkAnalytics(_, env))

  private def parseAll(
      documents: Vector[ConfigDocument],
      parser: ConfigDocumentParser
  ): Either[Vector[Violation], Vector[ConfigLayer]] = {
    val parsed = documents.map(d => d -> parser.parse(d.name, d.text))
    val failures = parsed.collect { case (_, Left(vs)) => vs }.flatten.distinct
    if (failures.nonEmpty) Left(failures)
    else Right(parsed.collect { case (d, Right(tree)) => ConfigLayer(d.name, tree) })
  }
}
