package org.scholarchain.rag.context

import org.scholarchain.core.*

/** Where the exact values about a summary's subject live (P8-WO-02 item 2).
  *
  * The semantic layer never answers a count, a shortest path, a component, a community size or a
  * bridge measure. For each hit the context names the records that hold those values, keyed the way
  * the stores are keyed:
  *   - DynamoDB Spark loader tables (`storageApi` `Tables.loaderTables`): partition key
  *     `researcherId` or `pathId`, sort key `runKey` = `<runId>#<windowStart>-<windowEnd>` for
  *     windowed tables and `<runId>` otherwise;
  *   - Neptune: the node ID and, for window-scoped questions, the window label;
  *   - Spark run tables in S3 (`graph/spark/<snapshot>/<run>/<table>`): the record ID and the run.
  *
  * `answers` lists value names only. Every withheld fact of the summary is listed by the pointer
  * that holds it (the kind's first pointer when no other names it), so the validator can require
  * that each withheld value has a place to be fetched from.
  */
object MetricPointers {

  val DynamoDb: String = "dynamodb"
  val Neptune: String = "neptune"
  val GraphTables: String = "s3-graph-tables"

  private def fact(s: SemanticSummary, key: String): Option[String] =
    s.facts.find(_.key == key).map(_.value)

  /** The pointers for one summary, with `withheld` fact keys added to the pointer that holds them.
    */
  def forSummary(s: SemanticSummary, withheld: Vector[String]): Vector[MetricPointer] = {
    val run = s.provenance.runId
    val subject = s.subjectIds.head
    val window = s.window.map(_.label)
    val windowed = window.map(w => s"$run#$w").getOrElse(run)
    def p(store: String, table: String, keys: (String, String)*)(answers: String*) =
      MetricPointer(store, table, keys.toMap, answers.toVector)
    val base: Vector[MetricPointer] = s.kind match {
      case SummaryKind.RESEARCHER_PROFILE =>
        Vector(
          p(DynamoDb, "researcher-metrics", "researcherId" -> subject, "runKey" -> windowed)(
            "publicationCount",
            "distinctCoauthorCount",
            "totalCoauthorOccurrences",
            "weightedDegree",
            "averageCoauthorsPerPaper",
            "maximumCoauthorsOnOnePaper",
            "componentSize",
            "coreness",
            "bridgeScore"
          ),
          p(DynamoDb, "component-membership", "researcherId" -> subject, "runKey" -> windowed)(
            "componentId",
            "componentSize"
          ),
          p(DynamoDb, "bridges", "researcherId" -> subject, "runKey" -> windowed)(
            "participationCoefficient",
            "sampledBetweenness",
            "crossCommunityDegree",
            "otherCommunitiesTouched"
          ),
          p(DynamoDb, "researcher-resolution", "researcherId" -> subject, "runKey" -> run)(
            "resolutionStatus"
          ),
          p(Neptune, "Researcher", "researcherId" -> subject, "window" -> window.getOrElse("-"))(
            "coauthors",
            "shortestPath"
          )
        )
      case SummaryKind.COMMUNITY =>
        Vector(
          p(
            GraphTables,
            "communities",
            "communityId" -> subject,
            "runId" -> run,
            "window" -> window.getOrElse("-")
          )(
            "communitySize",
            "internalEdgeCount",
            "crossCommunityEdgeCount",
            "algorithm",
            "converged",
            "iterations"
          )
        ) ++ fact(s, "anchorResearcherId").toVector.map(a =>
          p(DynamoDb, "community-membership", "researcherId" -> a, "runKey" -> windowed)(
            "communityId",
            "communitySize"
          )
        )
      case SummaryKind.COLLABORATION_PATH =>
        Vector(
          p(DynamoDb, "path-evidence", "pathId" -> subject, "runKey" -> run)(
            "status",
            "depthBound",
            "distance",
            "hops"
          )
        ) ++ (for {
          a <- fact(s, "sourceResearcherId")
          b <- fact(s, "targetResearcherId")
        } yield p(
          Neptune,
          "COAUTHORED_WITH",
          "sourceResearcherId" -> a,
          "targetResearcherId" -> b,
          "window" -> window.getOrElse("-")
        )("shortestPath")).toVector
      case SummaryKind.PAPER_OR_TOPIC if IdFormat.isWorkId(subject) =>
        Vector(
          p(Neptune, "Work", "workId" -> subject, "runId" -> run)(
            "authorCount",
            "authors",
            "source",
            "venue",
            "topics"
          )
        )
      case SummaryKind.PAPER_OR_TOPIC =>
        Vector(p(Neptune, "Topic", "topicId" -> subject, "runId" -> run)("works", "institutions"))
    }
    val named = base.flatMap(_.answers).toSet
    val rest = withheld.filterNot(named.contains)
    if (rest.isEmpty) base
    else base.head.copy(answers = base.head.answers ++ rest) +: base.tail
  }
}
