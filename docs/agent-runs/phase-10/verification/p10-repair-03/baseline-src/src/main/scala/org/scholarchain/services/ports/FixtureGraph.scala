package org.scholarchain.services.ports

import org.scholarchain.rag.runtime.{GraphTemplate, GraphTemplates}
import org.scholarchain.storage.api.*

/** One node of the in-memory property graph. */
final case class GraphNode(id: String, label: String, props: Map[String, GraphValue])

/** One relationship of the in-memory property graph (`from` and `to` as stored). */
final case class GraphRel(
    id: String,
    from: String,
    to: String,
    tpe: String,
    props: Map[String, GraphValue]
)

/** A main-scope, read-only, in-memory `GraphQuery` over a fixed node and relationship set (human
  * decision D4, P10-WO-03). It answers ONLY the texts of rag's fixed template set
  * (`GraphTemplates.all`, `rag-graph-templates/2`), matched by exact text, with the openCypher
  * semantics each template states (filters, `DISTINCT`, aggregation, `ORDER BY` with nulls last,
  * `LIMIT $limit`, then `ParameterizedQuery.maxRows`). Any other query text is refused with
  * `Invalid`, so no ad-hoc query can reach it. It is immutable after construction and therefore
  * safe for concurrent readers.
  */
final class FixtureGraph(nodeList: Vector[GraphNode], relList: Vector[GraphRel])
    extends GraphQuery {

  private val nodes: Map[String, GraphNode] = nodeList.map(n => n.id -> n).toMap
  private val rels: Vector[GraphRel] = relList

  def nodeCount: Int = nodes.size
  def relCount: Int = rels.size

  private val byType: Map[String, Vector[GraphRel]] = rels.groupBy(_.tpe)
  private def relsOf(t: String): Vector[GraphRel] = byType.getOrElse(t, Vector.empty)

  private def labelled(id: String, label: String): Option[GraphNode] =
    nodes.get(id).filter(_.label == label)

  private def s(v: String): GraphValue = GraphValue.GString(v)
  private def prop(p: Map[String, GraphValue], k: String): GraphValue =
    p.getOrElse(k, GraphValue.GNull)
  private def str(p: Map[String, GraphValue], k: String): Option[String] =
    p.get(k).collect { case GraphValue.GString(x) => x }
  private def lng(p: Map[String, GraphValue], k: String): Option[Long] =
    p.get(k).collect { case GraphValue.GLong(n) => n }
  private def strList(p: Map[String, GraphValue], k: String): Vector[String] =
    p.get(k) match {
      case Some(GraphValue.GList(vs)) => vs.collect { case GraphValue.GString(x) => x }
      case _                          => Vector.empty
    }

  /** Ascending order on graph values with nulls last (openCypher `ORDER BY`). */
  private def cmp(a: GraphValue, b: GraphValue): Int = (a, b) match {
    case (GraphValue.GNull, GraphValue.GNull)           => 0
    case (GraphValue.GNull, _)                          => 1
    case (_, GraphValue.GNull)                          => -1
    case (GraphValue.GString(x), GraphValue.GString(y)) => x.compareTo(y)
    case (GraphValue.GLong(x), GraphValue.GLong(y))     => java.lang.Long.compare(x, y)
    case (GraphValue.GDouble(x), GraphValue.GDouble(y)) => java.lang.Double.compare(x, y)
    case (GraphValue.GLong(x), GraphValue.GDouble(y))   => java.lang.Double.compare(x.toDouble, y)
    case (GraphValue.GDouble(x), GraphValue.GLong(y))   => java.lang.Double.compare(x, y.toDouble)
    case (GraphValue.GBool(x), GraphValue.GBool(y))     => java.lang.Boolean.compare(x, y)
    case _                                              => a.toString.compareTo(b.toString)
  }

  /** Sorts rows by `(column, descending)` keys. */
  private def ordered(
      rows: Vector[Map[String, GraphValue]],
      keys: (String, Boolean)*
  ): Vector[Map[String, GraphValue]] =
    rows.sortWith { (x, y) =>
      keys.iterator
        .map((k, desc) => {
          val c = cmp(prop(x, k), prop(y, k)); if (desc) -c else c
        })
        .find(_ != 0)
        .exists(_ < 0)
    }

  private def researcherRow(n: GraphNode): Map[String, GraphValue] =
    Map(
      "researcherId" -> s(n.id),
      "displayName" -> prop(n.props, "displayName"),
      "normalizedName" -> prop(n.props, "normalizedName"),
      "identityConfidence" -> prop(n.props, "identityConfidence"),
      "resolutionPolicyVersion" -> prop(n.props, "resolutionPolicyVersion"),
      "runId" -> prop(n.props, "runId")
    )

  private def researchers: Vector[GraphNode] = nodeList.filter(_.label == "Researcher")

  /** `(a)-[e:COAUTHORED_WITH]-(b)`: both orientations of every edge between researchers. */
  private def undirectedCoauthors: Vector[(String, String, GraphRel)] =
    relsOf("COAUTHORED_WITH")
      .filter(r =>
        labelled(r.from, "Researcher").isDefined && labelled(r.to, "Researcher").isDefined
      )
      .flatMap(r => Vector((r.from, r.to, r), (r.to, r.from, r)))

  private def name(id: String): GraphValue =
    nodes.get(id).map(n => prop(n.props, "displayName")).getOrElse(GraphValue.GNull)

  private def yearIn(r: GraphRel, lo: Long, hi: Long): Boolean =
    lng(r.props, "year").exists(y => y >= lo && y <= hi)

  private def eval(
      t: GraphTemplate,
      p: Map[String, GraphValue]
  ): Vector[Map[String, GraphValue]] = {
    import GraphTemplates.*
    t match {
      case ResearcherById =>
        val ids = strList(p, "researcherIds").toSet
        ordered(researchers.filter(n => ids(n.id)).map(researcherRow), "researcherId" -> false)
      case ResearchersByName =>
        val exact = str(p, "normalizedName").getOrElse("\u0000")
        val suffix = str(p, "surnameSuffix").getOrElse("\u0000")
        ordered(
          researchers
            .filter(n =>
              str(n.props, "normalizedName").exists(v => v == exact || v.endsWith(suffix))
            )
            .map(researcherRow),
          "researcherId" -> false
        )
      case ResearcherAffiliations =>
        val ids = strList(p, "researcherIds").toSet
        val rows = relsOf("AFFILIATED_WITH")
          .filter(r => ids(r.from) && labelled(r.from, "Researcher").isDefined)
          .flatMap(r =>
            labelled(r.to, "Institution").map(i =>
              Map(
                "researcherId" -> s(r.from),
                "institutionId" -> s(i.id),
                "institutionName" -> prop(i.props, "name"),
                "lastKnown" -> prop(r.props, "lastKnown"),
                "firstYear" -> prop(r.props, "firstYear"),
                "lastYear" -> prop(r.props, "lastYear"),
                "runId" -> prop(r.props, "runId")
              )
            )
          )
        ordered(rows, "researcherId" -> false, "institutionId" -> false)
      case CoauthorContext =>
        val ids = strList(p, "researcherIds").toSet
        val rows = undirectedCoauthors
          .filter((a, _, _) => ids(a))
          .groupBy((a, b, _) => (a, b))
          .toVector
          .map { case ((a, b), es) =>
            Map(
              "fromId" -> s(a),
              "toId" -> s(b),
              "toName" -> name(b),
              "jointPublicationCount" -> GraphValue.GLong(
                es.flatMap((_, _, r) => lng(r.props, "jointPublicationCount")).sum
              ),
              "runIds" -> GraphValue.GList(
                es.flatMap((_, _, r) => str(r.props, "runId")).distinct.map(s)
              )
            )
          }
        ordered(rows, "fromId" -> false, "jointPublicationCount" -> true, "toId" -> false)
      case CoauthorEdges =>
        val ids = strList(p, "researcherIds").toSet
        val w = str(p, "windowLabel")
        val rows = undirectedCoauthors
          .filter((a, _, r) => ids(a) && w.isDefined && str(r.props, "windowLabel") == w)
          .map((a, b, r) =>
            Map(
              "fromId" -> s(a),
              "toId" -> s(b),
              "toName" -> name(b),
              "edgeId" -> s(r.id),
              "jointPublicationCount" -> prop(r.props, "jointPublicationCount"),
              "firstYear" -> prop(r.props, "firstCollaborationYear"),
              "lastYear" -> prop(r.props, "lastCollaborationYear"),
              "runId" -> prop(r.props, "runId")
            )
          )
        ordered(rows, "fromId" -> false, "jointPublicationCount" -> true, "toId" -> false)
      case WorksByIds =>
        val ids = strList(p, "workIds").toSet
        val rows = nodeList
          .filter(n => n.label == "Work" && ids(n.id))
          .map(n =>
            Map(
              "workId" -> s(n.id),
              "title" -> prop(n.props, "title"),
              "year" -> prop(n.props, "year"),
              "authorCount" -> prop(n.props, "authorCount"),
              "runId" -> prop(n.props, "runId")
            )
          )
        ordered(rows, "workId" -> false)
      case WindowResearchers =>
        val lo = lng(p, "startYear").getOrElse(Long.MaxValue)
        val hi = lng(p, "endYear").getOrElse(Long.MinValue)
        val rows = relsOf("AUTHORED")
          .filter(r =>
            yearIn(r, lo, hi) && labelled(r.from, "Researcher").isDefined &&
              labelled(r.to, "Work").isDefined
          )
          .map(r => Map("researcherId" -> s(r.from), "runId" -> prop(r.props, "runId")))
          .distinct
        ordered(rows, "researcherId" -> false)
      case TopicResearchers =>
        val lo = lng(p, "startYear").getOrElse(Long.MaxValue)
        val hi = lng(p, "endYear").getOrElse(Long.MinValue)
        val term = str(p, "topic").getOrElse("\u0000")
        val hasTopic = relsOf("HAS_TOPIC").groupBy(_.from)
        val rows = relsOf("AUTHORED")
          .filter(r => yearIn(r, lo, hi) && labelled(r.from, "Researcher").isDefined)
          .flatMap(a =>
            hasTopic
              .getOrElse(a.to, Vector.empty)
              .flatMap(h =>
                labelled(h.to, "Topic")
                  .filter(t => str(t.props, "normalizedLabel").exists(_.contains(term)))
                  .map(t =>
                    Map(
                      "researcherId" -> s(a.from),
                      "topicId" -> s(t.id),
                      "topicLabel" -> prop(t.props, "label"),
                      "runId" -> prop(a.props, "runId"),
                      "topicRunId" -> prop(h.props, "runId")
                    )
                  )
              )
          )
          .distinct
        ordered(rows, "researcherId" -> false, "topicId" -> false)
      case InstitutionResearchers =>
        val term = str(p, "institution").getOrElse("\u0000")
        val rows = relsOf("AFFILIATED_WITH")
          .filter(r => labelled(r.from, "Researcher").isDefined)
          .flatMap(r =>
            labelled(r.to, "Institution")
              .filter(i => str(i.props, "normalizedName").exists(_.contains(term)))
              .map(i =>
                Map(
                  "researcherId" -> s(r.from),
                  "institutionId" -> s(i.id),
                  "institutionName" -> prop(i.props, "name"),
                  "firstYear" -> prop(r.props, "firstYear"),
                  "lastYear" -> prop(r.props, "lastYear"),
                  "runId" -> prop(r.props, "runId")
                )
              )
          )
          .distinct
        ordered(rows, "researcherId" -> false, "institutionId" -> false, "firstYear" -> false)
      case _ => Vector.empty
    }
  }

  def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] =
    GraphTemplates.byText(q.text) match {
      case None    => Left(StorageError.Invalid("the query is not a fixed rag graph template"))
      case Some(t) =>
        val limit = q.parameters
          .get("limit")
          .collect { case GraphValue.GLong(n) if n >= 0 => n }
          .getOrElse(Long.MaxValue)
        Right(
          eval(t, q.parameters).take(math.min(limit, Int.MaxValue.toLong).toInt).take(q.maxRows)
        )
    }
}
