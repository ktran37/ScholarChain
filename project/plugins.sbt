// Build plugins. Versions come from project/Versions.scala (single ledger).
addSbtPlugin("com.eed3si9n" % "sbt-assembly" % "2.5.0")
addSbtPlugin("org.scalameta" % "sbt-scalafmt" % "2.6.2")

// Test library for the build's own contract tests (project/src/test/scala). Scala 2.12 meta-build.
libraryDependencies += "org.scalameta" %% "munit" % "1.3.6" % Test

// The meta-build tests run in a forked JVM and receive the repository root from the build base,
// not from the working directory.
Test / fork := true
Test / javaOptions += "-Dscholarchain.root=" + baseDirectory.value.getParentFile.getCanonicalPath
