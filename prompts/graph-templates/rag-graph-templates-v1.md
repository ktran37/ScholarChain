# rag-graph-templates-v1 (frozen record, retired templates)

Owner: rag-engineer. Record of the four templates of the frozen set `rag-graph-templates/1` whose text changed in Phase 9 repair 01 (set `rag-graph-templates/2`, `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala`). None of these texts is served: `BoundedGraph` runs only `GraphTemplates.all`, and `Repair05Spec` (D7) checks that no served template has one of these names or texts. The other five templates of set `/1` (`researcher-by-id/1`, `researchers-by-name/1`, `researcher-affiliations/1`, `coauthor-edges/1`, `works-by-ids/1`) kept their text and name and are still served. This file is pinned by sha256 in `Repair05Spec`; it is never edited (a correction is a new file).

Written in Phase 9 repair 05 (2026-11-14) for the documentation pass's finding D7.

## Provenance and status: RECONSTRUCTED, not verbatim

The verbatim `/1` bytes are not recoverable from the tree: Phase 9 is uncommitted (HEAD `fd8271c`; `modules/rag/src/main/scala/org/scholarchain/rag/runtime/` is untracked and `git log --all` holds no version of `GraphTemplates.scala`); the build output under `modules/rag/target/` was rebuilt after repair 01; and no report or log quotes the full texts. The earlier `GraphTemplates` comment ("its texts are in the Phase 9 history at the commit before repair 01") was wrong, and is corrected in repair 05.

Each text below is derived from the served `/2` text by removing exactly the additions repair 01 documented (`docs/agent-runs/phase-09/agent-reports/p9-repair-01-rag-engineer-report.md`, findings D1 and P9-F05):

- D1: the `/2` texts added the run of the element that admits each row (`runId`, `topicRunId`, or `runIds` for an aggregate);
- P9-F05: `institution-researchers/2` added the affiliation years (`firstYear`, `lastYear`), the relationship variable `a` they are read from, and `firstYear` in the order.

Cross-check: the template table of the P9-WO-01 report (`docs/agent-runs/phase-09/agent-reports/p9-wo-01-rag-engineer-report.md`, rows `coauthor-context/1`, `window-researchers/1`, `topic-researchers/1`, `institution-researchers/1`) quotes the match patterns, the `sum(e.jointPublicationCount)` aggregate, `RETURN DISTINCT id(r)`, the `h:HAS_TOPIC` variable of the topic template and the unnamed `[:AFFILIATED_WITH]` relationship of the institution template, and the row bounds (501, 5001, 5001, 5001); the texts below agree with every quoted fragment. Uncertain (not quoted anywhere): the exact `RETURN` columns other than the IDs, the `ORDER BY` lists and the purpose strings, which are taken from `/2` minus the documented additions. `Repair05Spec` checks that each `/2` text is this text plus the documented additions, so the record and the served set cannot drift apart.

## coauthor-context/1

Parameters `researcherIds`, `limit`; row bound 501; list bound 100. Replaced by `coauthor-context/2` (adds `collect(DISTINCT e.runId) AS runIds`).

```cypher
MATCH (a:Researcher)-[e:COAUTHORED_WITH]-(b:Researcher) WHERE id(a) IN $researcherIds RETURN id(a) AS fromId, id(b) AS toId, b.displayName AS toName, sum(e.jointPublicationCount) AS jointPublicationCount ORDER BY fromId, jointPublicationCount DESC, toId LIMIT $limit
```

## window-researchers/1

Parameters `startYear`, `endYear`, `limit`; row bound 5001; list bound 0. Replaced by `window-researchers/2` (adds `a.runId AS runId`).

```cypher
MATCH (r:Researcher)-[a:AUTHORED]->(w:Work) WHERE a.year >= $startYear AND a.year <= $endYear RETURN DISTINCT id(r) AS researcherId ORDER BY researcherId LIMIT $limit
```

## topic-researchers/1

Parameters `topic`, `startYear`, `endYear`, `limit`; row bound 5001; list bound 0. Replaced by `topic-researchers/2` (adds `a.runId AS runId, h.runId AS topicRunId`).

```cypher
MATCH (r:Researcher)-[a:AUTHORED]->(w:Work)-[h:HAS_TOPIC]->(t:Topic) WHERE t.normalizedLabel CONTAINS $topic AND a.year >= $startYear AND a.year <= $endYear RETURN DISTINCT id(r) AS researcherId, id(t) AS topicId, t.label AS topicLabel ORDER BY researcherId, topicId LIMIT $limit
```

## institution-researchers/1

Parameters `institution`, `limit`; row bound 5001; list bound 0. Replaced by `institution-researchers/2` (adds the relationship variable `a`, `a.firstYear AS firstYear, a.lastYear AS lastYear, a.runId AS runId`, and `firstYear` in the order).

```cypher
MATCH (r:Researcher)-[:AFFILIATED_WITH]->(i:Institution) WHERE i.normalizedName CONTAINS $institution RETURN DISTINCT id(r) AS researcherId, id(i) AS institutionId, i.name AS institutionName ORDER BY researcherId, institutionId LIMIT $limit
```
