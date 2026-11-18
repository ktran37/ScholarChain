package org.scholarchain.entityresolution.review

import java.nio.file.Path

object TestSupport {

  /** Test-only reviewer check: accepts the TEST-ONLY fixture reviewer, otherwise production. */
  val AllowTestOnly: String => Option[String] =
    r => if (r == TestOnlySyntheticLabels.Reviewer) None else LabelFile.reviewerProblem(r)

  /** Library-level CLI variants for tests only (the production CLIs reject the fixture reviewer).
    */
  def cli(args: Vector[String]): Int = ReviewCli.execWith(args, AllowTestOnly)

  /** The retired `evaluate` command (P13B-A3a): it refuses every call with exit 1. */
  def evalCli(args: Vector[String]): Int = EvaluateCli.run(args, AllowTestOnly)

  /** Repository root, found from the working directory (sbt forks tests in the module directory).
    */
  lazy val root: Path =
    ReviewCli.findRepoRoot(java.nio.file.Paths.get(".")).getOrElse(sys.error("build.sbt not found"))

  def author(
      pos: Int,
      name: String,
      orcid: Option[String] = None,
      dblp: Boolean = false
  ): AuthorEntry =
    AuthorEntry(pos, name, NameKey.parse(name, dblp), orcid, orcid, None, Vector.empty)

  /** Test FIXTURE (not queue data). */
  def work(
      source: SourceKind,
      id: String,
      doi: Option[String],
      title: String,
      year: Option[Int],
      authors: Vector[AuthorEntry]
  ): SourceWork =
    SourceWork(
      source,
      "fixture/" + source,
      id,
      1,
      doi,
      doi,
      title,
      year,
      None,
      authors,
      synthetic = false
    )

  lazy val samples: QueueBuilder.Output =
    QueueBuilder.run(root, withSuggestions = false).fold(e => sys.error(e), identity)
}
