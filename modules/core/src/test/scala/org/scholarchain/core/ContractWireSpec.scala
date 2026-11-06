package org.scholarchain.core

import munit.FunSuite

/** Frozen JSON wire examples, one per top-level contract. Each golden is the exact compact JSON a
  * writer emits (case-class field order, map keys ascending, `null` for `None`) and is read back to
  * the same record. Changing any of these strings is a contract change: bump the schema version and
  * list the consuming modules.
  *
  * The records are the synthetic ones in `Fixtures`. The evidence example mirrors the README
  * `GET /v1/evidence/{evidenceId}` example (s2orc text chunk of `doi:10.1234/example`), the answer
  * example mirrors the README `POST /v1/query` synchronous response, and the plan example mirrors
  * the README request.
  */
class ContractWireSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private val Run = "run-085ea38cc16fcc8aa08f3268dfdf6c92"

  private def provSrc(schema: String): String =
    s"""{"schemaVersion":"$schema","sourceDataset":"dblp","sourceVersion":"2026-08-01","sourceRecordId":"conf/example/Example2024","inputPath":"s3://example-raw/dblp/snapshot_date=2026-08-01/dblp.xml.gz","ruleVersion":"parse-v1","runId":"$Run","outputPath":"s3://example-curated/works/run_id=$Run/","counters":{"recordsIn":10,"recordsOut":9,"rejects":1},"textHash":null}"""

  private def provDer(schema: String, recordId: String): String =
    s"""{"schemaVersion":"$schema","sourceDataset":"derived","sourceVersion":"2026-08-01","sourceRecordId":"$recordId","inputPath":"s3://example-curated/inputs/snapshot_date=2026-08-01/","ruleVersion":"derive-v1","runId":"$Run","outputPath":"s3://example-graph/output/run_id=$Run/","counters":{"recordsIn":2,"recordsOut":1},"textHash":null}"""

  private val provMetric: String =
    s"""{"schemaVersion":"evidence-v1","sourceDataset":"derived","sourceVersion":"2026-08-01","sourceRecordId":"metrics/type=researcher/window=2015-2026/openalex:A123","inputPath":"s3://example-curated/inputs/snapshot_date=2026-08-01/","ruleVersion":"derive-v1","runId":"$Run","outputPath":"s3://example-graph/output/run_id=$Run/","counters":{"recordsIn":2,"recordsOut":1},"textHash":"sha256:43577ba88f507c8c198453c729a0b2f83d2ccf687d52c9a6bc7947f98c6cd903"}"""

  private val provText: String =
    s"""{"schemaVersion":"evidence-v1","sourceDataset":"s2orc","sourceVersion":"2026-08-01","sourceRecordId":"s2:abc","inputPath":"s3://example-raw/s2orc/snapshot_date=2026-08-01/","ruleVersion":"chunk-v1","runId":"$Run","outputPath":null,"counters":{},"textHash":"sha256:be9e9d9349cbdde2ed5202269f73a3505df06a75cc8d7a9f0def04f85e2686df"}"""

  private val provenanceJson: String =
    s"""${provSrc("work-v1")}"""
  private val mentionJson: String =
    s"""{"mentionId":"am-v1:e3907d1510507de34b4425081a97c17c","workId":"dblp:conf/example/Example2024","ordinal":0,"rawName":"Example Author One","normalizedName":"example author one","orcid":null,"externalIds":{},"affiliationRaw":"Example University","provenance":${provSrc(
        "author-mention-v1"
      )}}"""
  private val workJson: String =
    s"""{"workId":"dblp:conf/example/Example2024","source":"dblp","sourceRecordId":"conf/example/Example2024","title":"An Example Paper on Distributed Systems","normalizedTitle":"an example paper on distributed systems","year":2024,"venueId":"dblp-venue:conf/example","doi":"10.1234/example","arxivId":null,"authors":[{"mentionId":"am-v1:e3907d1510507de34b4425081a97c17c","workId":"dblp:conf/example/Example2024","ordinal":0,"rawName":"Example Author One","normalizedName":"example author one","orcid":null,"externalIds":{},"affiliationRaw":"Example University","provenance":${provSrc(
        "author-mention-v1"
      )}},{"mentionId":"am-v1:67b6447164b6248c71bda1c4fcbff566","workId":"dblp:conf/example/Example2024","ordinal":1,"rawName":"Example Author Two","normalizedName":"example author two","orcid":"0000-0002-1825-0097","externalIds":{},"affiliationRaw":null,"provenance":${provSrc(
        "author-mention-v1"
      )}}],"abstractTextRef":null,"provenance":${provSrc("work-v1")}}"""
  private val researcherJson: String =
    s"""{"researcherId":"openalex:A123","displayName":"Example Author One","normalizedName":"example author one","externalIds":{"openalex":"A123"},"nameVariants":["E. Author One"],"affiliationIds":["openalex:I456"],"mentionIds":["am-v1:e3907d1510507de34b4425081a97c17c"],"identityConfidence":0.97,"resolutionPolicyVersion":"er-v1","provenance":${provDer(
        "researcher-v1",
        "er/clusters/1"
      )}}"""
  private val authorshipJson: String =
    s"""{"mentionId":"am-v1:e3907d1510507de34b4425081a97c17c","workId":"dblp:conf/example/Example2024","researcherId":"openalex:A123","authorOrdinal":0,"teamSize":2,"year":2024,"resolutionConfidence":0.97,"provenance":${provDer(
        "authorship-v1",
        "er/authorship/1"
      )}}"""
  private val teamJson: String =
    s"""{"workId":"dblp:conf/example/Example2024","year":2024,"authorCount":2,"researcherIds":["openalex:A123","orcid:0000-0002-1825-0097"],"unresolvedMentionIds":[],"provenance":${provDer(
        "publication-team-v1",
        "teams/1"
      )}}"""
  private val pairJson: String =
    s"""{"researcherA":"openalex:A123","researcherB":"orcid:0000-0002-1825-0097","workId":"dblp:conf/example/Example2024","year":2024,"teamSize":2,"authorPositionA":1,"authorPositionB":2,"provenance":${provDer(
        "coauthor-pair-candidate-v2",
        "pairs/1"
      )}}"""
  private val coauthorEdgeJson: String =
    s"""{"edgeId":"coedge-v1:0f6040a2acf3a29174aa85c7479aca13","researcherA":"openalex:A123","researcherB":"orcid:0000-0002-1825-0097","window":{"startYear":2015,"endYear":2026},"policyVersion":"coauthor-v1","jointPublicationCount":1,"firstCollaborationYear":2024,"lastCollaborationYear":2024,"representativeWorkIds":["dblp:conf/example/Example2024"],"provenance":${provDer(
        "coauthor-edge-v1",
        "edges/1"
      )}}"""
  private val metricsJson: String =
    s"""{"researcherId":"openalex:A123","publicationCount":1,"distinctCoauthorCount":1,"totalCoauthorOccurrences":1,"averageCoauthorsPerPaper":1,"maximumCoauthorsOnOnePaper":1,"maximumTeamWorkIds":["dblp:conf/example/Example2024"],"weightedDegree":1,"componentId":"cc-1","componentSize":2,"communityId":"community-1","bridgeScore":0,"bridgeAlgorithm":"approxBetweenness","coreness":1,"windowStartYear":2015,"windowEndYear":2026,"metricVersion":"metrics-v1","provenance":${provDer(
        "researcher-metrics-v1",
        "metrics/1"
      )}}"""
  private val venueJson: String =
    s"""{"venueId":"dblp-venue:conf/example","name":"Example Conference","normalizedName":"example conference","externalIds":{},"provenance":${provSrc(
        "venue-v1"
      )}}"""
  private val institutionJson: String =
    s"""{"institutionId":"openalex:I456","name":"Example University","normalizedName":"example university","countryCode":"CH","externalIds":{},"provenance":${provDer(
        "institution-v1",
        "institutions/1"
      )}}"""
  private val topicJson: String =
    s"""{"topicId":"openalex:T789","label":"Distributed Systems","normalizedLabel":"distributed systems","parentTopicId":null,"externalIds":{},"provenance":${provDer(
        "topic-v1",
        "topics/1"
      )}}"""
  private val matchCandidateJson: String =
    s"""{"candidateId":"mc-v1:6915a6c333eaf1c8edb9a920dd4b9bcc","kind":"RESEARCHER_MENTION","leftId":"am-v1:67b6447164b6248c71bda1c4fcbff566","rightId":"am-v1:e3907d1510507de34b4425081a97c17c","blockKey":"e|author","blockType":"NAME_INITIALS","blockSize":2,"features":{"jaroWinkler":0.5,"sharedInitials":1},"featureVersion":"features-v1","provenance":${provDer(
        "match-candidate-v1",
        "blocking/1"
      )}}"""
  private def provOa(schema: String, recordId: String): String =
    s"""{"schemaVersion":"$schema","sourceDataset":"openalex","sourceVersion":"2026-08-01","sourceRecordId":"$recordId","inputPath":"s3://example-raw/openalex/snapshot_date=2026-08-01/","ruleVersion":"normalize-v1","runId":"$Run","outputPath":"s3://example-curated/openalex/run_id=$Run/","counters":{"recordsIn":10,"recordsOut":9},"textHash":null}"""
  private val workTopicLinkJson: String =
    s"""{"workId":"openalex:W123","topicId":"openalex:T789","score":0.9995,"rank":0,"provenance":${provOa(
        "work-topic-link-v1",
        "W123"
      )}}"""
  private val authorEnrichmentJson: String =
    s"""{"source":"openalex","sourceAuthorId":"A123","displayName":"Example Author One","nameAlternatives":["E. Author","Example A. One"],"orcid":"0000-0002-1825-0097","institutionIds":["ror:02mhbdp94"],"topicIds":["openalex:T789"],"affiliations":[{"institutionId":"openalex:I456","years":[2018,2019]}],"worksCount":33,"citedByCount":214,"provenance":${provOa(
        "author-enrichment-v1",
        "A123"
      )}}"""
  private val decisionJson: String =
    s"""{"sourceId":"am-v1:67b6447164b6248c71bda1c4fcbff566","targetId":"orcid:0000-0002-1825-0097","features":{"orcidExact":1},"rulesFired":["exact-orcid"],"decision":"ACCEPTED","confidence":0.99,"reasonCodes":["EXACT_ORCID_MATCH"],"policyVersion":"er-v1","modelVersion":null,"promptVersion":null,"decidedAt":"2026-08-02T00:00:00Z","runId":"run-085ea38cc16fcc8aa08f3268dfdf6c92","provenance":${provDer(
        "match-decision-v1",
        "er/decisions/1"
      )}}"""
  private val nodeJson: String =
    s"""{"nodeId":"openalex:A123","nodeType":"Researcher","label":"Example Author One","properties":{"normalizedName":"example author one"},"provenance":${provDer(
        "graph-node-v1",
        "nodes/1"
      )}}"""
  private val edgeJson: String =
    s"""{"edgeId":"ge-v1:7f3237ba28eaa563bfd2df6e977602b5","fromId":"openalex:A123","edgeType":"COAUTHORED_WITH","toId":"orcid:0000-0002-1825-0097","policyVersion":"graph-v1","sourceEvidence":["dblp:conf/example/Example2024"],"properties":{"firstCollaborationYear":"2024","jointPublicationCount":"1","lastCollaborationYear":"2024","representativeWorkIds":"dblp:conf/example/Example2024"},"provenance":${provDer(
        "graph-edge-v1",
        "graph/edges/1"
      )}}"""
  private val textEvidenceJson: String =
    s"""{"evidenceId":"ev-text-chunk-ba8e78a008453912df8bee3fd1f0acf6","evidenceType":"TEXT_CHUNK","workId":"doi:10.1234/example","sourceDataset":"s2orc","sourceRecordId":"s2:abc","snapshot":"2026-08-01","sourceUri":null,"chunkId":"chunk-v1:daca61cdb3bf45c34110da47929b85a7","graphPath":null,"score":0.842,"text":"A bounded supporting excerpt or generated path summary.","textS3Uri":"s3://example-rag/chunks/0","provenance":${provText}}"""
  private val metricEvidenceJson: String =
    s"""{"evidenceId":"ev-metric-record-57e8100d3b089436ad1ffa0fca04abbc","evidenceType":"METRIC_RECORD","workId":null,"sourceDataset":"derived","sourceRecordId":"metrics/type=researcher/window=2015-2026/openalex:A123","snapshot":"2026-08-01","sourceUri":null,"chunkId":null,"graphPath":null,"score":1,"text":"Researcher openalex:A123 has 1 distinct coauthor and 1 publication in 2015-2026.","textS3Uri":null,"provenance":${provMetric}}"""
  private val bundleJson: String =
    s"""{"bundleId":"eb-9387bac329fe407b6641acc64eb7ea83","queryId":"qry-0123456789ABCDEFGHJKMNPQRS","researcherIds":["openalex:A123"],"window":{"startYear":2015,"endYear":2026},"graphEvidence":[$metricEvidenceJson],"semanticContext":[$textEvidenceJson],"identityConfidence":{"openalex:A123":0.97},"provenance":${provDer(
        "evidence-bundle-v1",
        "bundles/1"
      )}}"""
  private val planJson: String =
    s"""{"queryId":"qry-0123456789ABCDEFGHJKMNPQRS","question":"Which researchers have the most distinct coauthors in distributed systems since 2015?","operations":["RESEARCHER_RANKING","MAXIMUM_TEAM_SIZE","BRIDGE_RANKING","TOPIC_FILTER"],"researcherNames":[],"constraints":{"yearFrom":2015,"yearTo":2026,"topics":["distributed systems"],"institutions":[],"venues":[]},"analysis":{"rankingMetric":"DISTINCT_COAUTHOR_COUNT","includeTeamSize":true,"includeBridgeMetrics":true,"includeCommunities":true,"includePaths":true},"retrieval":{"graphLimit":100,"vectorLimit":30,"maxPathDepth":6},"output":{"includeEvidence":true,"includeScores":true,"includeUncertainty":true},"promptVersion":"planner-prompt-v1","provenance":${provDer(
        "query-plan-v1",
        "qry-0123456789ABCDEFGHJKMNPQRS"
      )}}"""
  private val claimJson: String =
    s"""{"claimId":"claim-1","text":"The researcher has 1 distinct coauthor in the selected 2015 to 2026 window.","evidenceIds":["ev-metric-record-57e8100d3b089436ad1ffa0fca04abbc"],"verificationStatus":"VERIFIED","uncertainty":"The value depends on the identity-resolution policy and dataset snapshot.","provenance":${provDer(
        "answer-claim-v1",
        "qry-0123456789ABCDEFGHJKMNPQRS"
      )}}"""
  private val responseJson: String =
    s"""{"queryId":"qry-0123456789ABCDEFGHJKMNPQRS","mode":"synchronous","answer":{"summary":"Synthetic example summary.","researchers":[{"researcherId":"openalex:A123","displayName":"Example Author One","publicationCount":1,"distinctCoauthorCount":1,"weightedDegree":1,"averageCoauthorsPerPaper":1,"maximumCoauthorsOnOnePaper":1,"maximumTeamWorkIds":["dblp:conf/example/Example2024"],"componentId":"cc-1","communityId":"community-1","bridgeMetric":{"name":"approxBetweenness","value":0},"claimIds":["claim-1"]}]},"claims":[{"claimId":"claim-1","text":"The researcher has 1 distinct coauthor in the selected 2015 to 2026 window.","evidenceIds":["ev-metric-record-57e8100d3b089436ad1ffa0fca04abbc"],"verificationStatus":"VERIFIED","uncertainty":"The value depends on the identity-resolution policy and dataset snapshot.","provenance":${provDer(
        "answer-claim-v1",
        "qry-0123456789ABCDEFGHJKMNPQRS"
      )}}],"links":{"evidence":"/v1/queries/qry-0123456789ABCDEFGHJKMNPQRS/evidence","explain":"/v1/explain/qry-0123456789ABCDEFGHJKMNPQRS"},"window":{"startYear":2015,"endYear":2026},"provenance":${provDer(
        "answer-response-v1",
        "qry-0123456789ABCDEFGHJKMNPQRS"
      )}}"""

  /** Writes the record, compares with the frozen JSON byte for byte, then reads it back. */
  private def frozen[T](name: String, value: T, json: String)(using
      rw: ScholarPickler.ReadWriter[T],
      v: Validator[T]
  ): Unit =
    test(s"wire contract $name: writes the frozen JSON and reads it back to the same record") {
      assertEquals(Contracts.write(value), Right(json))
      assertEquals(Contracts.read[T](json), Right(value))
    }

  frozen("Provenance", Fixtures.sourceProv(SchemaVersions.Work), provenanceJson)
  frozen("AuthorMention (author-mention-v1)", mention0, mentionJson)
  frozen("WorkRecord (work-v1)", work, workJson)
  frozen("CanonicalResearcher (researcher-v1)", researcher, researcherJson)
  frozen("AuthorshipRecord (authorship-v1)", authorship, authorshipJson)
  frozen("PublicationTeam (publication-team-v1)", team, teamJson)
  frozen("CoauthorPairCandidate (coauthor-pair-candidate-v2)", pairCandidate, pairJson)
  frozen("CoauthorEdge (coauthor-edge-v1)", coauthorEdge, coauthorEdgeJson)
  frozen("ResearcherMetrics (researcher-metrics-v1)", metrics, metricsJson)
  frozen("Venue (venue-v1)", venue, venueJson)
  frozen("Institution (institution-v1)", institution, institutionJson)
  frozen("Topic (topic-v1)", topic, topicJson)
  frozen("MatchCandidate (match-candidate-v1)", matchCandidate, matchCandidateJson)
  frozen("WorkTopicLink (work-topic-link-v1)", workTopicLink, workTopicLinkJson)
  frozen("AuthorEnrichment (author-enrichment-v1)", authorEnrichment, authorEnrichmentJson)
  frozen("MatchDecision (match-decision-v1)", decision, decisionJson)
  frozen("GraphNode (graph-node-v1)", node, nodeJson)
  frozen("GraphEdge (graph-edge-v1)", edge, edgeJson)
  frozen("EvidenceItem (evidence-v1)", textEvidence, textEvidenceJson)
  frozen("EvidenceBundle (evidence-bundle-v1)", bundle, bundleJson)
  frozen("QueryPlan (query-plan-v1)", plan, planJson)
  frozen("AnswerClaim (answer-claim-v1)", claim, claimJson)
  frozen("AnswerResponse (answer-response-v1)", response, responseJson)
  frozen("EvidenceItem (evidence-v1, METRIC_RECORD)", metricEvidence, metricEvidenceJson)
}
