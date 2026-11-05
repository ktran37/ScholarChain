import sbt.*

/** Library coordinates declared outside build.sbt (owner: build-engineer).
  *
  * Library coordinates only, no plugin coordinates. Every version is a `Versions.*` reference and
  * never a quoted literal; `project/src/test/scala/VersionLedgerSpec.scala` enforces both. A new
  * entry needs a human-written approval record (docs/agent-runs/<phase>/human-gate-library-*.md).
  */
object Dependencies {

  /** HOCON parser. Approval: docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md. Scope:
    * modules/core, Compile.
    */
  val typesafeConfig = "com.typesafe" % "config" % Versions.typesafeConfig
}
