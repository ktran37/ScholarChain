package org.scholarchain.core

/** A graph node. `nodeId` is the entity's own stable ID and must match the ID format of `nodeType`
  * (see `IdFormat.isNodeId`).
  */
final case class GraphNode(
    nodeId: String,
    nodeType: GraphNodeType,
    label: Option[String] = None,
    properties: Map[String, String] = Map.empty,
    provenance: Provenance
)

object GraphNode {
  given rw: ScholarPickler.ReadWriter[GraphNode] = ScholarPickler.macroRW
}

/** A graph edge (README "GraphEdge"). `edgeId` must equal `StableIds.graphEdgeId(edgeType, fromId,
  * toId, policyVersion, sourceEvidence)`.
  *
  * `COAUTHORED_WITH` is undirected: `fromId` and `toId` are researcher IDs in canonical pair order,
  * and `properties` must carry `jointPublicationCount`, `firstCollaborationYear`,
  * `lastCollaborationYear`, and either `representativeWorkIds` (comma-separated work IDs) or
  * `representativeWorkIdsRef` (a stable pointer to them; for a coauthor edge
  * `EdgeSupportRecord.pointer(edgeId)`, the value of the Neptune CSV column of the same name in
  * `NeptuneCsv.CoauthoredWithEdges`).
  *
  * @param sourceEvidence
  *   keys of the evidence the edge derives from (work IDs, evidence IDs, or pointers); at least one
  */
final case class GraphEdge(
    edgeId: String,
    fromId: String,
    edgeType: GraphEdgeType,
    toId: String,
    policyVersion: String,
    sourceEvidence: Vector[String],
    properties: Map[String, String] = Map.empty,
    provenance: Provenance
)

object GraphEdge {
  given rw: ScholarPickler.ReadWriter[GraphEdge] = ScholarPickler.macroRW

  /** Property names every `COAUTHORED_WITH` edge must carry. */
  val CoauthoredRequiredProperties: Vector[String] =
    Vector("jointPublicationCount", "firstCollaborationYear", "lastCollaborationYear")
}
