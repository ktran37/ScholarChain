package org.scholarchain.core

import java.util.Locale

import munit.FunSuite
import org.scholarchain.core.config.ConfigSchema

/** ID and validation code must not depend on the default locale. Under a Turkish default locale,
  * `"I".toLowerCase` is the dotless `"ı"`, which broke slugs, namespaces, and DOI normalization
  * before `Locale.ROOT` was used everywhere.
  *
  * The default locale is process-wide, so the switch runs under one lock and is restored in a
  * `finally`. The build forks the test JVM and does not set `testForkedParallel`, so suites run one
  * after another inside it.
  */
class LocaleSpec extends FunSuite with TestSupport {

  private def underTurkish[A](body: => A): A = LocaleSpec.Lock.synchronized {
    val saved = Locale.getDefault
    val savedDisplay = Locale.getDefault(Locale.Category.DISPLAY)
    val savedFormat = Locale.getDefault(Locale.Category.FORMAT)
    try {
      val turkish = Locale.forLanguageTag("tr-TR")
      Locale.setDefault(turkish)
      // Guard against a vacuous test: the JVM must really map I to a dotless i here.
      assertEquals("I".toLowerCase, "ı", "the Turkish locale is not in effect")
      body
    } finally {
      Locale.setDefault(Locale.Category.DISPLAY, savedDisplay)
      Locale.setDefault(Locale.Category.FORMAT, savedFormat)
      Locale.setDefault(saved)
    }
  }

  private val Hash = Hashing.textHash("a text")

  test("evidence type slugs and evidence IDs are unchanged under a Turkish default locale") {
    val expected =
      EvidenceType.values.map(t => t -> t.toString.toLowerCase(Locale.ROOT).replace('_', '-'))
    underTurkish {
      expected.foreach { (t, slug) =>
        assertEquals(t.slug, slug)
        assert(t.slug.matches("[a-z]+(-[a-z]+)*"), t.slug)
        val id = ok(StableIds.evidenceId(t, SourceType.DERIVED, "record", "2026-08-01", Hash))
        assert(IdFormat.isEvidenceId(id), id)
        assert(id.startsWith(s"ev-$slug-"), id)
      }
      assertEquals(EvidenceType.PUBLICATION.slug, "publication")
      assertEquals(EvidenceType.METRIC_RECORD.slug, "metric-record")
    }
  }

  test("synthetic entity IDs keep an ASCII namespace under a Turkish default locale") {
    val rootInstitution = ok(StableIds.syntheticEntityId(GraphNodeType.Institution, "example"))
    underTurkish {
      val id = ok(StableIds.syntheticEntityId(GraphNodeType.Institution, "example"))
      assertEquals(id, rootInstitution)
      assert(id.startsWith("institution-v1:"), id)
      assert(IdFormat.isInstitutionId(id), id)
      assert(IdFormat.isVenueId(ok(StableIds.syntheticEntityId(GraphNodeType.Venue, "example"))))
      assert(IdFormat.isTopicId(ok(StableIds.syntheticEntityId(GraphNodeType.Topic, "example"))))
    }
  }

  test("DOI canonicalization and DOI work IDs do not depend on the default locale") {
    val rootDoi = ok(Doi.canonical("10.1234/TITLE-I"))
    val rootWork = ok(StableIds.workId("doi", "10.1234/TITLE-I"))
    underTurkish {
      assertEquals(ok(Doi.canonical("10.1234/TITLE-I")), "10.1234/title-i")
      assertEquals(ok(Doi.canonical("10.1234/TITLE-I")), rootDoi)
      assertEquals(ok(StableIds.workId("doi", "10.1234/TITLE-I")), "doi:10.1234/title-i")
      assertEquals(ok(StableIds.workId("doi", "10.1234/TITLE-I")), rootWork)
      assert(Doi.isCanonical("10.1234/title-i"))
      assert(!Doi.isCanonical("10.1234/TITLE-I"))
    }
  }

  test("ORCID normalization and environment names do not depend on the default locale") {
    underTurkish {
      assertEquals(ok(StableIds.orcidId("0000-0000-0000-001x")), "orcid:0000-0000-0000-001X")
      assertEquals(
        ConfigSchema.envName(Vector("operations", "maxWorkflowRetries")),
        "SCHOLARCHAIN_OPERATIONS_MAX_WORKFLOW_RETRIES"
      )
    }
  }

  test(
    "a record that uses an I-containing evidence type validates under a Turkish default locale"
  ) {
    underTurkish {
      val text = "Publication evidence."
      val hash = Hashing.textHash(text)
      val id = ok(
        StableIds.evidenceId(
          EvidenceType.PUBLICATION,
          SourceType.DERIVED,
          "pubs/1",
          "2026-08-01",
          hash
        )
      )
      val item = Fixtures.metricEvidence.copy(
        evidenceId = id,
        evidenceType = EvidenceType.PUBLICATION,
        sourceRecordId = "pubs/1",
        text = Some(text),
        provenance =
          Fixtures.metricEvidence.provenance.copy(sourceRecordId = "pubs/1", textHash = Some(hash))
      )
      assertEquals(summon[Validator[EvidenceItem]].validate(item), Vector.empty[Violation])
    }
  }
}

object LocaleSpec {

  /** Serializes the tests that change the process-wide default locale. */
  val Lock = new Object
}
