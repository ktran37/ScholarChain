package org.scholarchain.entityresolution

import org.scholarchain.core.SourceType
import org.scholarchain.entityresolution.model.{MentionView, WorkView}
import org.scholarchain.entityresolution.run.RunContext

/** Test FIXTURES (synthetic values written by the test author; not review-queue data, not labels).
  */
object Fixtures {

  val ctx: RunContext = RunContext(
    runId = "run-" + "0" * 32,
    decidedAt = "2026-11-06T00:00:00Z",
    inputPath = "fixtures/in.jsonl",
    sourceVersion = "fixture-1"
  )

  def mention(
      source: SourceType = SourceType.DBLP,
      recordId: String = "journals/x/A1",
      position: Int = 1,
      name: String = "Alice Example",
      workKey: String = "doi:10.1000/x1",
      authorCount: Option[Int] = Some(3),
      orcid: Option[String] = None,
      authorId: Option[String] = None,
      affiliations: Vector[String] = Vector.empty,
      coauthors: Vector[String] = Vector.empty,
      doi: Option[String] = Some("10.1000/x1"),
      title: Option[String] = Some("A study of widgets"),
      year: Option[Int] = Some(2020),
      venue: Option[String] = Some("Journal of Widgets"),
      cited: Option[Vector[String]] = None
  ): MentionView =
    MentionView
      .build(
        source,
        recordId,
        position,
        name,
        workKey,
        authorCount,
        orcid,
        authorId,
        affiliations,
        coauthors,
        doi,
        title,
        year,
        venue,
        cited,
        "fixtures/" + source.id,
        "line 1"
      )
      .fold(v => sys.error(v.toString), identity)

  def work(
      source: SourceType = SourceType.DBLP,
      recordId: String = "journals/x/W1",
      doi: Option[String] = None,
      title: String = "A study of widgets",
      year: Option[Int] = Some(2020),
      venue: Option[String] = Some("Journal of Widgets"),
      authors: Vector[String] = Vector("Alice Example", "Bob Other"),
      arxiv: Option[String] = None,
      repo: Vector[String] = Vector.empty,
      cited: Option[Vector[String]] = None
  ): WorkView =
    WorkView
      .build(
        source,
        recordId,
        doi,
        title,
        year,
        venue,
        authors,
        arxiv,
        repo,
        cited,
        "fixtures/" + source.id,
        "line 1"
      )
      .fold(v => sys.error(v.toString), identity)
}
