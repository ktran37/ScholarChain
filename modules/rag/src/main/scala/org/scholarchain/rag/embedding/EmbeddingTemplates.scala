package org.scholarchain.rag.embedding

import scala.util.control.NonFatal

import org.scholarchain.core.*
import org.scholarchain.storage.api.{DocumentRenderer, EmbeddingDocument, RenderError}

/** One embedding template as recorded in `EmbeddingDocument.templateId` and `templateVersion`. */
final case class TemplateRef(id: String, version: Int) {
  def label: String = s"$id/$version"
}

/** One summary rendered by an embedding template.
  *
  * @param statedFacts
  *   keys of the facts whose values the text states, in the order the text states them
  * @param withheldFacts
  *   keys of the non-`IDENTIFIER` facts the text does not state (collaboration metrics, structural
  *   results, and descriptors past the per-family cap), in fact order; a reader fetches them from
  *   the graph or metric store, never from the text
  */
final case class Rendering(
    document: EmbeddingDocument,
    template: TemplateRef,
    statedFacts: Vector[String],
    withheldFacts: Vector[String]
)

/** The five deterministic, versioned embedding-document templates (Phase 8, P8-WO-02).
  *
  * Each template is a pure function of one core `SemanticSummary`: it reads only the summary's
  * `facts`, `kind`, `subjectIds` and `window`, calls no model, reads no clock and does no I/O. Any
  * wording change is a new template version (the golden tests in `EmbeddingTemplatesSpec` fail on
  * any change, and the template ID and version are recorded in every `EmbeddingDocument`, so the
  * vector metadata `templateId`/`templateVersion` names them).
  *
  * Number policy (the semantic layer is never the authority for a collaboration metric):
  *   - the text states only who, what and when: TEXT facts that name a researcher, community
  *     member, paper title, venue, topic or institution, and YEAR or WINDOW facts (the time scope);
  *   - it states no INTEGER or DECIMAL fact: publication, coauthor and edge counts, weighted
  *     degree, averages, component size, coreness, path distance, depth bound, hop counts and joint
  *     publications are withheld (`Rendering.withheldFacts`);
  *   - it states no structural result as text either: no path status, no hop sequence, no community
  *     algorithm or convergence, no resolution status; those are fetched by ID;
  *   - a digit can still appear inside a stated TEXT value (for example a title "3D printing");
  *     such digits are part of a name, never a metric.
  *
  * Descriptor facts (optional, rendered when present): TEXT facts keyed `topicName`, `venueName`,
  * `institutionName` or `memberName`, each optionally suffixed `.1` to `.99` (for example
  * `topicName.2`). They are rendered in suffix order (no suffix first), duplicate values once, at
  * most `MaxDescriptorsPerKind` values per family; the rest are withheld. Spark job 10
  * (`paper-or-topic/1`) already emits `venueName`; the other families are the documented contract
  * for later Spark template versions.
  *
  * Fact values are copied verbatim except that bidi formatting controls are removed and every run
  * of whitespace, control characters (C0, DEL and C1, including U+0085 NEL) and line or paragraph
  * separators (U+2028, U+2029) becomes one space, and the ends are trimmed (`clean`), so a value
  * can never inject line structure or reorder the displayed text. Other characters, including other
  * Unicode spaces such as U+00A0 and format characters such as U+200D, are kept.
  *
  * Template version decision (P8-REPAIR-02): the C1, separator and bidi rule widened `clean` with
  * the template versions kept at 1 and the rule version kept at `rag-embedding-templates/1`. It
  * changes the text only of values that hold such characters; the fixed evaluation set (the
  * vendored Phase 7 sample, 368 summaries) holds none, and its pinned text-hash digest in
  * `EmbeddingTemplatesSpec` is unchanged. A stored document rendered by the earlier rule from such
  * a value is not re-rendered by this one, so admission rejects it as `TEMPLATE_MISMATCH`, and the
  * loader refuses other text under the same vector key; no key silently refers to other text.
  *
  * Source templates: each of the four templates over a Spark job 10 kind accepts only the Spark
  * template whose facts it was written against (`researcher-profile/1`, `community/1`,
  * `collaboration-path/1`, `paper-or-topic/1`), so a new Spark template version is refused as input
  * (`RenderError.InvalidInput`) until a new embedding template version reads it.
  * `embed-topic-institution/1` has no Spark producer yet (Spark's `paper-or-topic/1` summarizes
  * works only); it reads facts by key and accepts any source template.
  */
object EmbeddingTemplates {

  /** The rule version of this template set (recorded in reports and provenance). */
  val RuleVersion: String = "rag-embedding-templates/1"

  val ResearcherProfile: TemplateRef = TemplateRef("embed-researcher-profile", 1)
  val CollaborationCommunity: TemplateRef = TemplateRef("embed-collaboration-community", 1)
  val CollaborationPath: TemplateRef = TemplateRef("embed-collaboration-path", 1)
  val RepresentativePaper: TemplateRef = TemplateRef("embed-representative-paper", 1)
  val TopicInstitution: TemplateRef = TemplateRef("embed-topic-institution", 1)

  val all: Vector[TemplateRef] = Vector(
    ResearcherProfile,
    CollaborationCommunity,
    CollaborationPath,
    RepresentativePaper,
    TopicInstitution
  )

  /** The Spark job 10 template each embedding template reads; `None` accepts any. */
  val SourceTemplate: Map[TemplateRef, Option[(String, Int)]] = Map(
    ResearcherProfile -> Some(("researcher-profile", 1)),
    CollaborationCommunity -> Some(("community", 1)),
    CollaborationPath -> Some(("collaboration-path", 1)),
    RepresentativePaper -> Some(("paper-or-topic", 1)),
    TopicInstitution -> None
  )

  /** Most descriptor values rendered per family (`topicName`, `venueName`, ...). */
  val MaxDescriptorsPerKind: Int = 16

  private val DescriptorRe =
    "^(topicName|venueName|institutionName|memberName)(?:\\.([1-9][0-9]?))?$".r

  /** Line structure and controls: ASCII whitespace, every Unicode control character (`Cc`: C0
    * U+0000-U+001F, DEL U+007F and C1 U+0080-U+009F, so U+0085 NEL too), U+2028 LINE SEPARATOR
    * (`Zl`) and U+2029 PARAGRAPH SEPARATOR (`Zp`). `\p{Cntrl}` alone is ASCII only in
    * java.util.regex (P8-REPAIR-02, P8-WO-03 finding 2).
    */
  private val Space = "[\\s\\p{Cc}\\p{Zl}\\p{Zp}]+".r

  /** Bidirectional formatting controls: U+061C ALM, U+200E LRM, U+200F RLM, the embeddings and
    * overrides U+202A-U+202E and the isolates U+2066-U+2069. They are invisible and only reorder
    * how text is displayed, so a value could make an excerpt read differently from its stored
    * characters; they are removed (not replaced by a space).
    */
  private val BidiControl = "[\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]".r

  /** A fact value as the text states it: bidi controls removed, then every run of whitespace,
    * control characters and line or paragraph separators becomes one space, trimmed.
    */
  def clean(value: String): String =
    Space.replaceAllIn(BidiControl.replaceAllIn(value, ""), " ").trim

  /** The template for a summary of this kind and subject type, or why there is none. */
  def templateFor(s: SemanticSummary): Either[String, TemplateRef] =
    s.kind match {
      case SummaryKind.RESEARCHER_PROFILE => Right(ResearcherProfile)
      case SummaryKind.COMMUNITY          => Right(CollaborationCommunity)
      case SummaryKind.COLLABORATION_PATH => Right(CollaborationPath)
      case SummaryKind.PAPER_OR_TOPIC     =>
        if (s.subjectIds.nonEmpty && s.subjectIds.forall(IdFormat.isWorkId))
          Right(RepresentativePaper)
        else if (s.subjectIds.nonEmpty && s.subjectIds.forall(IdFormat.isTopicId))
          Right(TopicInstitution)
        else Left("PAPER_OR_TOPIC subjects must be all works or all topics")
    }

  /** Renders one summary, with the stated and withheld fact keys. Never throws. */
  def render(s: SemanticSummary): Either[RenderError, Rendering] =
    try renderChecked(s)
    catch {
      case NonFatal(e) => Left(RenderError.Failed(s"renderer fault: ${e.getClass.getName}"))
    }

  private def invalid(detail: String): Either[RenderError, Nothing] =
    Left(RenderError.InvalidInput(detail))

  private def renderChecked(s: SemanticSummary): Either[RenderError, Rendering] =
    if (s == null) invalid("no summary")
    else
      summon[Validator[SemanticSummary]].validate(s) match {
        case vs if vs.nonEmpty =>
          invalid(
            "summary is not a valid semantic-summary-v1 record: " +
              vs.take(3).map(v => s"${v.path} ${v.code}").mkString(", ")
          )
        case _ =>
          for {
            t <- templateFor(s).left.map(RenderError.InvalidInput(_))
            _ <- sourceAccepted(t, s)
            body <- t match {
              case ResearcherProfile      => researcher(Facts(s))
              case CollaborationCommunity => community(Facts(s))
              case CollaborationPath      => path(Facts(s))
              case RepresentativePaper    => paper(Facts(s))
              case _                      => topic(Facts(s))
            }
            rendering <- finish(s, t, body)
          } yield rendering
      }

  private def sourceAccepted(t: TemplateRef, s: SemanticSummary): Either[RenderError, Unit] =
    SourceTemplate(t) match {
      case Some((id, v)) if s.templateId != id || s.templateVersion != v =>
        invalid(s"${t.label} reads Spark template $id/$v, not ${s.templateId}/${s.templateVersion}")
      case _ => Right(())
    }

  /** The text and the stated keys of one template body. */
  private final case class Body(text: String, stated: Vector[String])

  /** One rendered descriptor value and the fact keys that carry it. */
  private final case class Descriptor(value: String, keys: Vector[String])

  /** Read access to a summary's facts by key, with the type checks templates need. */
  private final class Facts(val s: SemanticSummary) {
    private val byKey: Map[String, SummaryFact] = s.facts.map(x => x.key -> x).toMap

    def opt(key: String, t: FactValueType): Either[RenderError, Option[String]] =
      byKey.get(key) match {
        case None                        => Right(None)
        case Some(x) if x.valueType != t => invalid(s"fact $key must be $t, not ${x.valueType}")
        case Some(x)                     =>
          val v = clean(x.value)
          if (v.isEmpty) invalid(s"fact $key is blank") else Right(Some(v))
      }

    def text(key: String): Either[RenderError, String] =
      opt(key, FactValueType.TEXT).flatMap {
        case Some(v) => Right(v)
        case None    => invalid(s"fact $key is required")
      }

    /** The WINDOW fact, which must equal the summary's own window. */
    def window: Either[RenderError, String] =
      opt("window", FactValueType.WINDOW).flatMap {
        case None                                          => invalid("fact window is required")
        case Some(w) if !s.window.map(_.label).contains(w) =>
          invalid("fact window differs from the summary window")
        case Some(w) => Right(w)
      }

    /** Descriptor values of one family in suffix order, distinct, at most `MaxDescriptorsPerKind`:
      * each value with the keys that carry it.
      */
    def descriptors(family: String): Either[RenderError, Vector[Descriptor]] = {
      val found = s.facts.flatMap { x =>
        x.key match {
          case DescriptorRe(base, n) if base == family =>
            Vector((Option(n).map(_.toInt).getOrElse(0), x))
          case _ => Vector.empty
        }
      }
      found.find(_._2.valueType != FactValueType.TEXT) match {
        case Some((_, x)) => invalid(s"fact ${x.key} must be TEXT")
        case None         =>
          val ordered =
            found.sortBy(_._1).map((_, x) => (x.key, clean(x.value))).filter(_._2.nonEmpty)
          val values = ordered.map(_._2).distinct.take(MaxDescriptorsPerKind)
          Right(values.map(v => Descriptor(v, ordered.filter(_._2 == v).map(_._1))))
      }
    }
  }

  private def end(s: String): String = if (s.endsWith(".")) s else s + "."

  /** " Label: a; b." for a non-empty list, else "". */
  private def list(label: String, ds: Vector[Descriptor]): String =
    if (ds.isEmpty) "" else s" $label: ${end(ds.map(_.value).mkString("; "))}"

  /** The descriptor sentences of `families` in order, with the keys they state. */
  private def described(f: Facts, families: Vector[(String, String)]): Either[RenderError, Body] =
    families.foldLeft[Either[RenderError, Body]](Right(Body("", Vector.empty))) {
      case (acc, (family, label)) =>
        for {
          b <- acc
          ds <- f.descriptors(family)
        } yield Body(b.text + list(label, ds), b.stated ++ ds.flatMap(_.keys))
    }

  private val TopicsVenuesInstitutions =
    Vector("topicName" -> "Topics", "venueName" -> "Venues", "institutionName" -> "Institutions")

  /** `embed-researcher-profile/1`: "Researcher profile: {displayName}. Coauthorship window
    * {window}.[ Topics: {t; ...}.][ Venues: {v; ...}.][ Institutions: {i; ...}.]"
    */
  private def researcher(f: Facts): Either[RenderError, Body] =
    for {
      name <- f.text("displayName")
      w <- f.window
      more <- described(f, TopicsVenuesInstitutions)
    } yield Body(
      s"Researcher profile: ${end(name)} Coauthorship window $w." + more.text,
      Vector("displayName", "window") ++ more.stated
    )

  /** `embed-collaboration-community/1`: "Collaboration community including {anchorName}[, {member},
    * ...]. Coauthorship window {window}.[ Topics: ...][ Venues: ...][ Institutions: ...]"
    */
  private def community(f: Facts): Either[RenderError, Body] =
    for {
      anchor <- f.text("anchorName")
      members <- f.descriptors("memberName")
      w <- f.window
      more <- described(f, TopicsVenuesInstitutions)
    } yield {
      val others = members.filterNot(_.value == anchor)
      val sameAsAnchor = members.filter(_.value == anchor).flatMap(_.keys)
      val names = (anchor +: others.map(_.value)).mkString(", ")
      Body(
        s"Collaboration community including ${end(names)} Coauthorship window $w." + more.text,
        Vector("anchorName") ++ sameAsAnchor ++ others.flatMap(_.keys) ++ Vector("window") ++
          more.stated
      )
    }

  /** `embed-collaboration-path/1`: "Collaboration path evidence between {sourceName} and
    * {targetName}. Coauthorship window {window}." A researcher without a name fact is named by its
    * researcher ID. The hops, the status, the distance and the bound are never stated.
    */
  private def path(f: Facts): Either[RenderError, Body] = {
    def endpoint(nameKey: String, idKey: String): Either[RenderError, Body] =
      f.opt(nameKey, FactValueType.TEXT).flatMap {
        case Some(n) => Right(Body(n, Vector(nameKey)))
        case None    =>
          f.opt(idKey, FactValueType.IDENTIFIER).flatMap {
            case Some(id) => Right(Body(s"researcher $id", Vector(idKey)))
            case None     => invalid(s"fact $nameKey or $idKey is required")
          }
      }
    for {
      src <- endpoint("sourceName", "sourceResearcherId")
      tgt <- endpoint("targetName", "targetResearcherId")
      w <- f.window
    } yield Body(
      s"Collaboration path evidence between ${src.text} and ${end(tgt.text)} " +
        s"Coauthorship window $w.",
      src.stated ++ tgt.stated ++ Vector("window")
    )
  }

  /** `embed-representative-paper/1`: "Representative paper: \"{title}\".[ Published {year}.][
    * Venues: {venueName}.][ Topics: ...][ Institutions: ...]"
    */
  private def paper(f: Facts): Either[RenderError, Body] =
    for {
      title <- f.text("title")
      year <- f.opt("year", FactValueType.YEAR)
      more <- described(
        f,
        Vector(
          "venueName" -> "Venues",
          "topicName" -> "Topics",
          "institutionName" -> "Institutions"
        )
      )
    } yield Body(
      s"Representative paper: \"$title\"." + year.map(y => s" Published $y.").getOrElse("") +
        more.text,
      Vector("title") ++ year.map(_ => "year").toVector ++ more.stated
    )

  /** `embed-topic-institution/1`: "Topic summary: {topicName}.[ Related topics: ...][ Institutions:
    * ...][ Venues: ...][ Coauthorship window {window}.]" (the first topic value heads the text).
    */
  private def topic(f: Facts): Either[RenderError, Body] =
    for {
      topics <- f.descriptors("topicName")
      _ <- Either.cond(topics.nonEmpty, (), RenderError.InvalidInput("fact topicName is required"))
      more <- described(f, Vector("institutionName" -> "Institutions", "venueName" -> "Venues"))
      w <- f.opt("window", FactValueType.WINDOW)
      _ <- Either.cond(
        w.forall(x => f.s.window.map(_.label).contains(x)),
        (),
        RenderError.InvalidInput("fact window differs from the summary window")
      )
    } yield Body(
      s"Topic summary: ${end(topics.head.value)}" + list("Related topics", topics.tail) +
        more.text + w.map(x => s" Coauthorship window $x.").getOrElse(""),
      topics.flatMap(_.keys) ++ more.stated ++ w.map(_ => "window").toVector
    )

  private def finish(s: SemanticSummary, t: TemplateRef, b: Body): Either[RenderError, Rendering] =
    if (b.text.length > EmbeddingDocument.MaxTextLength)
      invalid(s"rendered text is longer than ${EmbeddingDocument.MaxTextLength} characters")
    else {
      val doc = EmbeddingDocument.of(s.summaryId, t.id, t.version, b.text)
      EmbeddingDocument.problems(doc, s) match {
        case ps if ps.nonEmpty => Left(RenderError.Failed(ps.mkString("; ")))
        case _                 =>
          val stated = b.stated.toSet
          val withheld = s.facts
            .filter(x => x.valueType != FactValueType.IDENTIFIER && !stated.contains(x.key))
            .map(_.key)
          Right(Rendering(doc, t, b.stated, withheld))
      }
    }
}

/** The `DocumentRenderer` port (storageApi) backed by `EmbeddingTemplates`. */
object TemplateRenderer extends DocumentRenderer {
  def render(summary: SemanticSummary): Either[RenderError, EmbeddingDocument] =
    EmbeddingTemplates.render(summary).map(_.document)
}
