package org.scholarchain.spark

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.collection.mutable

import org.scholarchain.core.*

/** A hand-checkable input fixture: works with readable author lists, written as a Hadoop run
  * directory (JSON-lines part files) and an entity-resolution run directory, exactly in the layouts
  * Spark reads. Every record is written with `Contracts.write`, so a fixture is valid by
  * construction unless a test injects a defect on purpose.
  *
  * Author labels:
  *   - `A`, `B`, ... (no colon): a person. Every position with that label gets a `LINKED` identity
  *     link to the person's canonical ID, backed by an ACCEPTED decision;
  *   - `u:X`: an `UNRESOLVED` link (decided UNRESOLVED; its external `canonicalId` must not be
  *     used);
  *   - `c:X`: a `CONFLICTED` link (decided CONFLICT);
  *   - `s:X`: a `SINGLETON` link (decided REJECTED);
  *   - `n:X`: no link at all;
  *   - `r:X`: a `LINKED` link whose only decision is REJECTED (no ACCEPTED decision).
  *
  * Works are Crossref records with DOI `10.5555/fixture.<name>`, so the Phase 4 work ID (`doi:...`)
  * differs from the resolver's member key (`crossref:...`), as on the real inputs.
  */
final class InputFixture {
  import InputFixture.*

  private final case class W(
      name: String,
      source: SourceType,
      sourceRecordId: String,
      workId: String,
      doi: Option[String],
      year: Option[Int],
      authors: Vector[String],
      selected: Boolean,
      venueId: Option[String]
  )

  private val works = mutable.ArrayBuffer.empty[W]
  private val workLinkGroups = mutable.ArrayBuffer.empty[(String, Vector[String])]
  private val workConflicts = mutable.ArrayBuffer.empty[(String, String)]
  private val extraAuthorPapers = mutable.ArrayBuffer.empty[AuthorshipRecord]
  private val extraIdentityLinks = mutable.ArrayBuffer.empty[(String, Int, String)]
  private val venues = mutable.ArrayBuffer.empty[Venue]
  // P7-WO-02 (job 12 inputs); all empty unless a test adds them
  private val topics = mutable.ArrayBuffer.empty[Topic]
  private val institutions = mutable.ArrayBuffer.empty[Institution]
  private val topicLinkLines = mutable.ArrayBuffer.empty[String]
  private val enrichmentLines = mutable.ArrayBuffer.empty[String]
  private val mentionIds = mutable.LinkedHashMap.empty[(String, Int), Map[String, String]]
  private val linkedCopies = mutable.LinkedHashSet.empty[String]

  /** An exported topic (Hadoop `topics` stream). */
  def topic(id: String, label: String): InputFixture = {
    topics += Topic(
      id,
      label,
      label.toLowerCase,
      None,
      Map.empty,
      prov(SchemaVersions.Topic, SourceType.OPENALEX, id)
    )
    this
  }

  /** An exported institution (Hadoop `institutions` stream) with its external IDs. */
  def institution(id: String, name: String, externalIds: (String, String)*): InputFixture = {
    institutions += Institution(
      id,
      name,
      name.toLowerCase,
      None,
      externalIds.toMap,
      prov(SchemaVersions.Institution, SourceType.OPENALEX, id)
    )
    this
  }

  /** A `work-topic-links` record on the work ID `workId` (any ID, exported or not). */
  def topicLink(
      workId: String,
      topicId: String,
      score: Option[Double],
      rank: Option[Int],
      source: SourceType = SourceType.OPENALEX
  ): InputFixture = {
    topicLinkLines += json(
      WorkTopicLink(
        workId,
        topicId,
        score,
        rank,
        prov(SchemaVersions.WorkTopicLink, source, workId)
      )
    )
    this
  }

  /** A raw `work-topic-links` line, written as given (for a record `Contracts.write` might refuse,
    * such as a link with source `derived`).
    */
  def rawTopicLink(line: String): InputFixture = {
    topicLinkLines += line
    this
  }

  /** An `enrichment` record: an author of `source` with an affiliation history `(institution,
    * years)` and last known institutions.
    */
  def enrichment(
      sourceAuthorId: String,
      displayName: String,
      affiliations: Vector[(String, Vector[Int])],
      lastKnown: Vector[String],
      source: SourceType = SourceType.OPENALEX
  ): InputFixture = {
    enrichmentLines += json(
      AuthorEnrichment(
        source,
        sourceAuthorId,
        displayName,
        Vector.empty,
        None,
        lastKnown,
        Vector.empty,
        affiliations.map((i, ys) => AuthorAffiliation(i, ys)),
        None,
        None,
        prov(SchemaVersions.AuthorEnrichment, source, sourceAuthorId)
      )
    )
    this
  }

  /** Puts `namespace -> value` into `externalIds` of the mention at `ordinal` of the record named
    * `workName` (a selected work, or a copy `<name>@dblp`).
    */
  def mentionExternalId(
      workName: String,
      ordinal: Int,
      namespace: String,
      value: String
  ): InputFixture = {
    mentionIds((workName, ordinal)) =
      mentionIds.getOrElse((workName, ordinal), Map.empty) + (namespace -> value)
    this
  }

  /** The resolver also links the positions of the NOT selected copy `<name>@dblp` (as it links
    * every source record): its person labels get LINKED links like selected positions.
    */
  def linkOtherCopy(name: String): InputFixture = {
    require(works.exists(_.name == s"$name@dblp"), s"no copy $name@dblp")
    linkedCopies += s"$name@dblp"
    this
  }

  /** A selected Crossref work. */
  def work(name: String, year: Option[Int], authors: String*): InputFixture = {
    val doi = s"10.5555/fixture.$name"
    works += W(
      name,
      SourceType.CROSSREF,
      doi,
      workIdOf(doi),
      Some(doi),
      year,
      authors.toVector,
      true,
      None
    )
    this
  }

  def work(name: String, year: Int, authors: String*): InputFixture =
    work(name, Some(year), authors*)

  /** A selected work with a venue reference. */
  def workWithVenue(name: String, year: Int, venueId: String, authors: String*): InputFixture = {
    work(name, Some(year), authors*)
    val w = works.last
    works(works.size - 1) = w.copy(venueId = Some(venueId))
    this
  }

  /** A second, NOT selected, all-source record of the same work ID from DBLP (as the Hadoop `works`
    * stream carries it). It never reaches selected-works, author-papers or pair-candidates.
    */
  def otherSourceCopy(name: String, authors: String*): InputFixture = {
    val base = works.find(_.name == name).get
    works += base.copy(
      name = s"$name@dblp",
      source = SourceType.DBLP,
      sourceRecordId = s"conf/fixture/$name",
      authors = authors.toVector,
      selected = false
    )
    this
  }

  /** A selected OpenAlex record whose RAW record ID is `recordId` (for example with an
    * `https://openalex.org/` prefix or surrounding whitespace): its work ID is the normalized
    * `StableIds.workId("openalex", recordId)`, as Hadoop and the resolver compute it.
    */
  def openalexWork(name: String, year: Int, recordId: String, authors: String*): InputFixture = {
    works += W(
      name,
      SourceType.OPENALEX,
      recordId,
      StableIds.workId("openalex", recordId).toOption.get,
      None,
      Some(year),
      authors.toVector,
      true,
      None
    )
    this
  }

  /** A selected DBLP record without a DOI (work ID `dblp:conf/fixture/<name>`). */
  def dblpWork(name: String, year: Int, authors: String*): InputFixture =
    dblpRecord(name, s"conf/fixture/$name", year, authors*)

  /** A selected DBLP record without a DOI under the given DBLP `key` (work ID `dblp:<key>`), for
    * fixtures that must reproduce the node IDs of real DBLP records (P15-WO-17).
    */
  def dblpRecord(name: String, key: String, year: Int, authors: String*): InputFixture = {
    works += W(
      name,
      SourceType.DBLP,
      key,
      StableIds.workId("dblp", key).toOption.get,
      None,
      Some(year),
      authors.toVector,
      true,
      None
    )
    this
  }

  /** The resolver merged these selected works into one canonical work (canonical ID = the first
    * work's ID), with an ACCEPTED WORK decision.
    */
  /** The resolver raised a WORK CONFLICT decision between these two selected records (for example
    * an ACM and an IEEE DOI of one paper); they stay two works.
    */
  def conflictWorks(a: String, b: String): InputFixture = {
    workConflicts += ((a, b))
    this
  }

  def sameWork(names: String*): InputFixture = {
    workLinkGroups += ((names.head, names.toVector))
    this
  }

  def venue(id: String, name: String): InputFixture = {
    venues += Venue(
      id,
      name,
      name.toLowerCase,
      Map.empty,
      prov(SchemaVersions.Venue, SourceType.DBLP, id)
    )
    this
  }

  /** An author-papers row with no position on any selected work (a dangling reference). */
  def danglingAuthorPaper(): InputFixture = {
    val workId = workIdOf("10.5555/fixture.missing")
    val m = StableIds.mentionId(workId, 0).toOption.get
    extraAuthorPapers += AuthorshipRecord(
      m,
      workId,
      StableIds.identityId(m).toOption.get,
      0,
      1,
      Some(2001),
      0.0,
      derived(SchemaVersions.AuthorshipRecord, m)
    )
    this
  }

  /** A second identity link (to `canonicalLabel`) for one position. */
  def duplicateIdentityLink(
      workName: String,
      ordinal: Int,
      canonicalLabel: String
  ): InputFixture = {
    extraIdentityLinks += ((workName, ordinal, canonicalLabel))
    this
  }

  // ---- views for the tests ----------------------------------------------------------------

  def workId(name: String): String = works.find(_.name == name).get.workId
  def workNameOf(id: String): String =
    works.find(w => w.workId == id && w.selected).map(_.name).getOrElse(id)

  private def position(w: W, ordinal: Int): String =
    StableIds.mentionId(w.workId, ordinal).toOption.get
  private def provisional(w: W, ordinal: Int): String =
    StableIds.identityId(position(w, ordinal)).toOption.get

  /** The node ID of a person label, or of the singleton of `(work, ordinal)` for any other label.
    */
  def node(label: String): String = personId(label)
  def singleton(workName: String, ordinal: Int): String =
    provisional(works.find(w => w.name == workName && w.selected).get, ordinal)

  /** Researcher ID -> readable label (person label, or `label@work` for singletons). */
  def labelsByNode: Map[String, String] =
    works
      .filter(_.selected)
      .flatMap { w =>
        w.authors.zipWithIndex.map { (label, i) =>
          if (isPerson(label) || label.startsWith("r:")) personId(label) -> label
          else provisional(w, i) -> s"$label@${w.name}"
        }
      }
      .toMap

  // ---- writing ----------------------------------------------------------------------------

  /** Writes the two run directories under `root`; returns their inputs. */
  def write(root: Path): (HadoopRunInput, ResolutionRunInput) = {
    val hadoopRun = "run-" + Hashing.hash32("fixture-hadoop", root.toString)
    val erRun = "run-" + Hashing.hash32("fixture-er", root.toString)
    val hDir = root.resolve("hadoop").resolve(Snapshot).resolve(hadoopRun)
    val eDir = root.resolve("resolve").resolve(erRun)

    val selected = works.filter(_.selected).toVector
    val records = works.toVector.map(toRecord(_, hadoopRun))
    val selectedRecords =
      records.filter(r => selected.exists(s => s.workId == r.workId && s.source == r.source))
    val authorPapers = selected.flatMap { w =>
      w.authors.indices.map { i =>
        val m = position(w, i)
        AuthorshipRecord(
          m,
          w.workId,
          provisional(w, i),
          i,
          w.authors.size,
          w.year,
          0.0,
          derived(SchemaVersions.AuthorshipRecord, m, hadoopRun)
        )
      }
    } ++ extraAuthorPapers.map(a => a.copy(provenance = a.provenance.copy(runId = hadoopRun)))
    val pairs = selected.flatMap { w =>
      for {
        i <- w.authors.indices
        j <- w.authors.indices if i < j
      } yield CoauthorPairCandidate
        .canonical(
          provisional(w, i),
          provisional(w, j),
          w.workId,
          w.year,
          w.authors.size,
          i + 1,
          j + 1,
          derived(SchemaVersions.CoauthorPairCandidate, w.workId, hadoopRun)
        )
        .toOption
        .get
    }
    writeLines(hDir.resolve("selected-works"), selectedRecords.map(json(_)))
    writeLines(hDir.resolve("works"), records.map(json(_)))
    writeLines(hDir.resolve("author-papers"), authorPapers.map(json(_)))
    writeLines(hDir.resolve("pair-candidates"), pairs.map(json(_)))
    writeLines(
      hDir.resolve("venues"),
      venues.toVector.map(v => json(v.copy(provenance = v.provenance.copy(runId = hadoopRun))))
    )
    writeLines(
      hDir.resolve("topics"),
      topics.toVector.map(t => json(t.copy(provenance = t.provenance.copy(runId = hadoopRun))))
    )
    writeLines(
      hDir.resolve("institutions"),
      institutions.toVector.map(i =>
        json(i.copy(provenance = i.provenance.copy(runId = hadoopRun)))
      )
    )
    writeLines(hDir.resolve("work-topic-links"), topicLinkLines.toVector)
    writeLines(hDir.resolve("enrichment"), enrichmentLines.toVector)
    Files.writeString(
      hDir.resolve("_run-manifest.json"),
      s"""{"runId":"$hadoopRun","datasetSnapshot":"$Snapshot"}"""
    )
    Files.writeString(hDir.resolve("_SUCCESS"), "")

    // ---- resolution run ----
    val (identityLinks, identityDecisions) =
      identity(selected ++ works.filter(w => linkedCopies(w.name)).toVector, erRun)
    val (workLinks, workDecisions) = workIdentity(selected, erRun)
    val decisions = identityDecisions ++ workDecisions
    Files.createDirectories(eDir)
    Files.writeString(eDir.resolve("manifest.json"), s"""{"runId":"$erRun"}""")
    for (task <- ResolutionTask.values) {
      val links = if (task == ResolutionTask.RESEARCHER_IDENTITY) identityLinks else workLinks
      writeFile(eDir.resolve(s"links/task=$task/canonical-links.jsonl"), links.map(json(_)))
      for (o <- MatchOutcome.values)
        writeFile(
          eDir.resolve(s"decisions/task=$task/outcome=$o/decisions.jsonl"),
          decisions.filter(d => d.task == task && d.outcome == o).sortBy(_.decisionId).map(json(_))
        )
    }
    (HadoopRunInput(hDir.toString, PartFormat.JsonLines), ResolutionRunInput(eDir.toString))
  }

  private def toRecord(w: W, run: String): WorkRecord = {
    val authors = w.authors.zipWithIndex.map { (label, i) =>
      val name = s"Person ${label.replace(":", " ")}"
      AuthorMention(
        position(w, i),
        w.workId,
        i,
        name,
        name.toLowerCase,
        None,
        mentionIds.getOrElse((w.name, i), Map.empty),
        None,
        prov(SchemaVersions.AuthorMention, w.source, w.sourceRecordId, run)
      )
    }
    WorkRecord(
      w.workId,
      w.source,
      w.sourceRecordId,
      s"Fixture work ${w.name}",
      s"fixture work ${w.name}",
      w.year,
      w.venueId,
      w.doi,
      None,
      authors,
      None,
      prov(SchemaVersions.Work, w.source, w.sourceRecordId, run)
    )
  }

  // The resolver's member IDs (entity-resolution MentionIds): the record ID is normalized by
  // StableIds.workId; sourceQualifiedIds keep the raw record ID.
  private def resolverKey(w: W, ordinal: Int): String =
    StableIds.resolverMemberMentionId(w.source, w.sourceRecordId, ordinal + 1).toOption.get
  private def workMemberKey(w: W): String =
    StableIds.workId(w.source.id, w.sourceRecordId).toOption.get
  private def ref(w: W, ordinal: Int): String = s"${w.source.id}:${w.sourceRecordId}#${ordinal + 1}"

  private def identity(
      selected: Vector[W],
      run: String
  ): (Vector[CanonicalLink], Vector[ResolutionDecision]) = {
    val task = ResolutionTask.RESEARCHER_IDENTITY
    // (label, member key, ref) for every linked position, in work order
    val positions = selected.flatMap(w =>
      w.authors.zipWithIndex.collect {
        case (l, i) if !l.startsWith("n:") => (l, resolverKey(w, i), ref(w, i), w, i)
      }
    )
    val links = Vector.newBuilder[CanonicalLink]
    val decisions = Vector.newBuilder[ResolutionDecision]
    positions.groupBy(_._1).toVector.sortBy(_._1).foreach { (label, ps) =>
      val members = ps.sortBy(_._2)
      if (isPerson(label) || label.startsWith("r:")) {
        val outcome = if (isPerson(label)) MatchOutcome.ACCEPTED else MatchOutcome.REJECTED
        val first = members.head._2
        val others = if (members.size > 1) members.tail.map(_._2) else Vector(phantom(label))
        val ds = others.map(o => decision(task, first, o, outcome, run))
        decisions ++= ds
        members.foreach { (_, key, r, _, _) =>
          val mine = ds.filter(d => d.leftId == key || d.rightId == key).map(_.decisionId).sorted
          links += link(task, personId(label), key, Vector(r), mine, LinkStatus.LINKED, run)
        }
      } else
        members.foreach { (_, key, r, w, i) =>
          val (status, outcome, canonical) = label.take(2) match {
            case "u:" =>
              (
                LinkStatus.UNRESOLVED,
                MatchOutcome.UNRESOLVED,
                "s2author:" + (900000 + math.abs(key.hashCode % 99999))
              )
            case "c:" =>
              (
                LinkStatus.CONFLICTED,
                MatchOutcome.CONFLICT,
                StableIds.identityId("fixture-conflict/" + key).toOption.get
              )
            case _ =>
              (LinkStatus.SINGLETON, MatchOutcome.REJECTED, StableIds.identityId(key).toOption.get)
          }
          val d = decision(task, key, phantom(s"$label@${w.name}#$i"), outcome, run)
          decisions += d
          links += link(task, canonical, key, Vector(r), Vector(d.decisionId), status, run)
        }
    }
    extraIdentityLinks.foreach { (workName, ordinal, label) =>
      val w = selected.find(_.name == workName).get
      val d =
        decision(task, resolverKey(w, ordinal), phantom(s"dup-$label"), MatchOutcome.ACCEPTED, run)
      decisions += d
      links += link(
        task,
        personId(label),
        resolverKey(w, ordinal),
        Vector(ref(w, ordinal)),
        Vector(d.decisionId),
        LinkStatus.LINKED,
        run
      )
    }
    (links.result(), decisions.result())
  }

  private def workIdentity(
      selected: Vector[W],
      run: String
  ): (Vector[CanonicalLink], Vector[ResolutionDecision]) = {
    val task = ResolutionTask.WORK
    val links = Vector.newBuilder[CanonicalLink]
    val decisions = Vector.newBuilder[ResolutionDecision]
    workLinkGroups.foreach { (canonicalName, names) =>
      val ws = names.map(n => selected.find(_.name == n).get)
      val canonical = ws.find(_.name == canonicalName).get.workId
      val keys = ws.map(workMemberKey).sorted
      val ds = keys.tail.map(k => decision(task, keys.head, k, MatchOutcome.ACCEPTED, run))
      decisions ++= ds
      ws.foreach { w =>
        val key = workMemberKey(w)
        val mine = ds.filter(d => d.leftId == key || d.rightId == key).map(_.decisionId).sorted
        links += link(
          task,
          canonical,
          key,
          Vector(s"${w.source.id}:${w.sourceRecordId}"),
          mine,
          LinkStatus.LINKED,
          run
        )
      }
    }
    workConflicts.foreach { (a, b) =>
      // either side may be a non-selected copy (otherSourceCopy), as on real data
      val wa = works.find(_.name == a).get
      val wb = works.find(_.name == b).get
      decisions += decision(task, workMemberKey(wa), workMemberKey(wb), MatchOutcome.CONFLICT, run)
    }
    (links.result(), decisions.result())
  }

  private def link(
      task: ResolutionTask,
      canonical: String,
      member: String,
      refs: Vector[String],
      decisionIds: Vector[String],
      status: LinkStatus,
      run: String
  ): CanonicalLink =
    CanonicalLink(
      StableIds.canonicalLinkId(task, canonical, member, policyOf(task)).toOption.get,
      task,
      canonical,
      member,
      refs.sorted,
      Vector.empty,
      decisionIds.distinct.sorted,
      status,
      policyOf(task),
      derived(SchemaVersions.CanonicalLink, member, run)
    )

  private def decision(
      task: ResolutionTask,
      x: String,
      y: String,
      outcome: MatchOutcome,
      run: String
  ): ResolutionDecision = {
    val (a, b) = PairOrder.canonical(x, y).toOption.get
    ResolutionDecision(
      StableIds.resolutionDecisionId(task, a, b, policyOf(task)).toOption.get,
      task,
      None,
      a,
      b,
      ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC,
      outcome,
      None,
      None,
      Vector(DecisionEvidence.present("nameExact", 1.0)),
      Vector("FIXTURE"),
      Vector("FIXTURE"),
      policyOf(task),
      "features/1",
      None,
      None,
      "2026-11-10T00:00:00Z",
      run,
      derived(SchemaVersions.ResolutionDecision, s"$a|$b", run)
    )
  }

  private def phantom(label: String): String =
    StableIds
      .mentionId(
        s"crossref:10.5555/fixture.phantom-${label.replace(":", "-").replace("@", "-").replace("#", "-")}",
        0
      )
      .toOption
      .get
}

object InputFixture {
  val Snapshot = "snapshot-fixture"
  val IdentityPolicy = "researcher-identity-policy/2"
  val WorkPolicy = "work-policy/2"

  def apply(): InputFixture = new InputFixture

  def isPerson(label: String): Boolean = !label.contains(":")

  /** The canonical ID of a person label: `openalex:A` followed by three digits per character (the
    * character code), padded to four characters with `000`. String order of the IDs therefore
    * equals the order of the labels (`A < B < ... < X`), which keeps every tie-break
    * hand-checkable.
    */
  def personId(label: String): String = {
    require(label.length <= 5, s"person label '$label' longer than 5 characters")
    "openalex:A" + label.padTo(4, '\u0000').map(c => f"${c.toInt}%03d").mkString
  }

  def workIdOf(doi: String): String = StableIds.workId("doi", doi).toOption.get

  def policyOf(task: ResolutionTask): String =
    if (task == ResolutionTask.RESEARCHER_IDENTITY) IdentityPolicy else WorkPolicy

  private val PlaceholderRun = "run-" + Hashing.hash32("fixture", "placeholder")

  def prov(
      schema: SchemaVersion,
      source: SourceType,
      recordId: String,
      run: String = PlaceholderRun
  ): Provenance =
    Provenance(schema.current, source, "fixture", recordId, "fixture-input", "fixture/1", run)

  def derived(schema: SchemaVersion, recordId: String, run: String = PlaceholderRun): Provenance =
    prov(schema, SourceType.DERIVED, recordId, run)

  def json[T](t: T)(using rw: ScholarPickler.ReadWriter[T], v: Validator[T]): String =
    Contracts
      .write(t)
      .fold(vs => throw new IllegalArgumentException(s"invalid fixture record $t: $vs"), identity)

  def writeLines(dir: Path, lines: Vector[String]): Unit = {
    Files.createDirectories(dir)
    Files.writeString(
      dir.resolve("part-00000"),
      lines.map(_ + "\n").mkString,
      StandardCharsets.UTF_8
    )
    // Names starting with '_' or '.' are not data and must be ignored by the reader.
    Files.writeString(dir.resolve("_SUCCESS"), "")
    Files.writeString(dir.resolve(".part-00000.crc"), "not data")
  }

  def writeFile(file: Path, lines: Vector[String]): Unit = {
    Files.createDirectories(file.getParent)
    Files.writeString(file, lines.map(_ + "\n").mkString, StandardCharsets.UTF_8)
  }
}
