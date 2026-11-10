package org.scholarchain.hadoop

import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}
import java.security.MessageDigest
import javax.xml.XMLConstants
import javax.xml.stream.{XMLInputFactory, XMLResolver, XMLStreamConstants, XMLStreamException}

import org.scholarchain.core.Hashing

/** The pinned DBLP DTD, used only as the source of the named-entity table.
  *
  * The DTD file is read from a LOCAL path (a classpath copy would need a copy of the dataset file;
  * jobs ship it with the distributed cache and pass the local path in `RunConfig.dtdPath`). Its
  * SHA-256 must equal `PinnedSha256`, the digest recorded in `datasets/dataset-manifest.yaml`
  * (`schemas/dblp/dblp-2023-06-28.dtd`), otherwise loading fails. The parser never gives the DTD to
  * the XML parser: it extracts the simple declarations `<!ENTITY name "&#N;">` (character
  * references only, so no entity can expand to more than one character: there is nothing to bomb)
  * and substitutes them in a record before parsing.
  */
object DblpEntityTable {

  /** sha256 of datasets/schemas/dblp/dblp-2023-06-28.dtd (manifest pin). */
  val PinnedSha256 = "03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d"

  private val Decl = "<!ENTITY\\s+([A-Za-z][A-Za-z0-9._-]*)\\s+\"&#(x?[0-9A-Fa-f]+);\"\\s*>".r

  def sha256Hex(bytes: Array[Byte]): String =
    Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  /** name -> numeric character reference text (`&#252;`). */
  def fromBytes(dtd: Array[Byte]): Either[String, Map[String, String]] = {
    val actual = sha256Hex(dtd)
    if (actual != PinnedSha256)
      Left(s"DTD sha256 $actual does not equal the pin $PinnedSha256")
    else {
      val text = new String(dtd, StandardCharsets.ISO_8859_1)
      val table = Decl.findAllMatchIn(text).map(m => m.group(1) -> s"&#${m.group(2)};").toMap
      if (table.isEmpty) Left("no entity declarations found in the DTD") else Right(table)
    }
  }

  /** Loads the table from a local file path. Refuses anything that is not a readable local file. */
  def load(path: String): Either[String, Map[String, String]] =
    try {
      val p = Paths.get(path)
      if (!Files.isRegularFile(p)) Left(s"DTD path is not a regular local file: $path")
      else fromBytes(Files.readAllBytes(p))
    } catch {
      case e: Exception => Left(s"cannot read DTD $path: ${e.getClass.getSimpleName}")
    }
}

/** A parsed element. `text` is all descendant character data in document order (mixed content such
  * as `<i>`, `<sub>`, `<sup>`, `<tt>` is flattened with no characters added).
  */
final case class XNode(
    name: String,
    attrs: Map[String, String],
    children: Vector[XNode],
    text: String
) {
  def child(n: String): Option[XNode] = children.find(_.name == n)
  def childrenNamed(n: String): Vector[XNode] = children.filter(_.name == n)
  def attr(n: String): Option[String] = attrs.get(n)
  def textTrimmed: String = text.trim

  /** All descendants named `n`, in document order. */
  def descendants(n: String): Vector[XNode] =
    children.flatMap(c => (if (c.name == n) Vector(c) else Vector.empty) ++ c.descendants(n))

  /** Text of the first child named `n`, trimmed and non-empty. */
  def childText(n: String): Option[String] = child(n).map(_.textTrimmed).filter(_.nonEmpty)
}

/** Why a document or fragment was not parsed. */
final case class XmlFailure(reasonCode: String, detail: String)

/** Secure, bounded XML parsing with the JDK StAX parser (no extra library).
  *
  * Hardening, all set explicitly: DTD support off (`SUPPORT_DTD=false`), external entities off
  * (`IS_SUPPORTING_EXTERNAL_ENTITIES=false`), `accessExternalDTD`/`accessExternalSchema` empty, an
  * `XMLResolver` that refuses every system or public id (so no file or network access is possible
  * even if a parser ignored the flags), and a pre-check that refuses any `<!DOCTYPE` or `<!ENTITY`
  * in the input. The only entities are the five predefined ones, numeric character references, and
  * (for DBLP) the table from `DblpEntityTable`, which are substituted as numeric references before
  * parsing. Node count and depth are bounded.
  *
  * Failure types (P5-WO-24 L2): only `XMLStreamException` is converted to a reject. The 53-case
  * hostile battery in `SecureXmlHostileSpec` (character references out of range or overflowing,
  * NUL, surrogates and noncharacters, huge attribute values, names and text, tens of thousands of
  * attributes and namespace declarations, 100000-deep nesting, 400000 elements, unterminated
  * constructs, bad XML declarations, undeclared and reserved prefixes) made the JDK 17 parser (44
  * of the 53 inputs fail in it) throw nothing but `XMLStreamException` (the test asserts this);
  * depth and node count are checked here as events arrive, so a deep or huge document is cut off
  * with a reject. No wider catch is added: a different exception would indicate a bug or a JDK
  * change, and that test fails loudly instead of the record being silently rejected.
  *
  * Instances hold an `XMLInputFactory` and are not shared between threads.
  */
final class SecureXml(
    entities: Map[String, String] = Map.empty,
    maxNodes: Int = 200000,
    maxDepth: Int = 128
) {

  private val factory: XMLInputFactory = {
    // The JDK built-in implementation, not whatever StAX provider is first on the classpath:
    // hadoop-common puts Woodstox there, and the parser must behave the same on every classpath.
    val f = XMLInputFactory.newDefaultFactory()
    f.setProperty(XMLInputFactory.SUPPORT_DTD, java.lang.Boolean.FALSE)
    f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, java.lang.Boolean.FALSE)
    f.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, java.lang.Boolean.TRUE)
    f.setProperty(XMLInputFactory.IS_COALESCING, java.lang.Boolean.TRUE)
    f.setXMLResolver(new XMLResolver {
      override def resolveEntity(
          publicId: String,
          systemId: String,
          baseUri: String,
          ns: String
      ): AnyRef =
        throw new XMLStreamException(s"external resource refused: $systemId")
    })
    // JAXP access properties; a parser that does not know them is already restricted above.
    List(XMLConstants.ACCESS_EXTERNAL_DTD, XMLConstants.ACCESS_EXTERNAL_SCHEMA).foreach { p =>
      try f.setProperty(p, "")
      catch { case _: IllegalArgumentException => () }
    }
    f
  }

  private val Named = "&([A-Za-z][A-Za-z0-9]*);".r
  private val Predefined = Set("amp", "lt", "gt", "quot", "apos")

  private def substitute(xml: String): String =
    if (entities.isEmpty || xml.indexOf('&') < 0) xml
    else
      Named.replaceAllIn(
        xml,
        m => {
          val name = m.group(1)
          if (Predefined.contains(name)) java.util.regex.Matcher.quoteReplacement(m.matched)
          else
            entities.get(name) match {
              case Some(ref) => java.util.regex.Matcher.quoteReplacement(ref)
              case None      => java.util.regex.Matcher.quoteReplacement(m.matched)
            }
        }
      )

  def parse(xml: String): Either[XmlFailure, XNode] = {
    val lower = xml.toLowerCase(java.util.Locale.ROOT)
    if (lower.contains("<!doctype") || lower.contains("<!entity"))
      Left(XmlFailure(ReasonCode.DtdNotAllowed, "a DOCTYPE or ENTITY declaration is not allowed"))
    else
      try build(substitute(xml))
      catch {
        case e: XMLStreamException =>
          val msg = Option(e.getMessage).getOrElse("").replace('\n', ' ')
          val code =
            if (msg.contains("entity") || msg.contains("Entity")) ReasonCode.UnknownEntity
            else ReasonCode.XmlMalformed
          Left(XmlFailure(code, RejectRecord.bound(msg)))
      }
  }

  private final class Builder(val name: String, val attrs: Map[String, String]) {
    val children = Vector.newBuilder[XNode]
    val text = new StringBuilder
  }

  private def build(xml: String): Either[XmlFailure, XNode] = {
    val reader = factory.createXMLStreamReader(new StringReader(xml))
    try {
      var stack = List.empty[Builder]
      var root: Option[XNode] = None
      var nodes = 0
      var failure: Option[XmlFailure] = None
      while (failure.isEmpty && reader.hasNext) {
        reader.next() match {
          case XMLStreamConstants.START_ELEMENT =>
            nodes += 1
            if (nodes > maxNodes)
              failure = Some(XmlFailure(ReasonCode.XmlMalformed, s"more than $maxNodes elements"))
            else if (stack.size >= maxDepth)
              failure = Some(XmlFailure(ReasonCode.XmlMalformed, s"deeper than $maxDepth"))
            else {
              val attrs = (0 until reader.getAttributeCount).map { i =>
                reader.getAttributeLocalName(i) -> reader.getAttributeValue(i)
              }.toMap
              stack = new Builder(reader.getLocalName, attrs) :: stack
            }
          case XMLStreamConstants.END_ELEMENT =>
            val b = stack.head
            stack = stack.tail
            val node = XNode(b.name, b.attrs, b.children.result(), b.text.toString)
            stack.headOption match {
              case Some(parent) =>
                parent.children += node
                parent.text.append(node.text)
              case None => root = Some(node)
            }
          case XMLStreamConstants.CHARACTERS | XMLStreamConstants.CDATA |
              XMLStreamConstants.SPACE =>
            stack.headOption.foreach(_.text.append(reader.getText))
          case XMLStreamConstants.ENTITY_REFERENCE =>
            failure = Some(XmlFailure(ReasonCode.UnknownEntity, s"entity ${reader.getLocalName}"))
          case _ => ()
        }
      }
      failure match {
        case Some(f) => Left(f)
        case None    =>
          root.toRight(XmlFailure(ReasonCode.XmlMalformed, "no root element"))
      }
    } finally reader.close()
  }
}
