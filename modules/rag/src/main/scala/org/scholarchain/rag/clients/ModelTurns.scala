package org.scholarchain.rag.clients

import java.nio.charset.StandardCharsets

import scala.util.Try

import org.scholarchain.rag.llm.ModelRequest

/** How a `ModelRequest` becomes the turns of a provider request (`model-turns/1`; documented in
  * `prompts/models/models-v1.md`):
  *
  *   - the system prompt is `ModelRequest.systemPrompt` (a versioned file under `prompts/`);
  *   - there is exactly one user turn and the conversation ends with it (an assistant prefill is
  *     refused by Haiku 5.5 on `2026-10-21`, and is never sent): its first text block is
  *     `ModelRequest.inputJson` verbatim (cleaned untrusted data, as the prompts say);
  *   - on a retry after malformed output, a second text block is `RepairHintTemplate` with the
  *     violation codes (never the previous output's text) and the output format ID filled in.
  */
object ModelTurns {

  val RuleVersion: String = "model-turns/1"

  /** The version of `RepairHintTemplate` (recorded in `ClientDescriptor.repairHintVersion`). */
  val RepairHintVersion: String = "repair-hint-v1"

  /** The fixed repair-hint text (`repair-hint-v1`); `@@CODES@@` and `@@FORMAT@@` are filled in. */
  val RepairHintTemplate: String =
    "The previous output was rejected with these violation codes: @@CODES@@. " +
      "Return one corrected JSON object of the format @@FORMAT@@ and nothing else."

  def repairHint(r: ModelRequest): Option[String] =
    r.repairHint
      .filter(_.nonEmpty)
      .map(codes =>
        RepairHintTemplate.replace("@@CODES@@", codes).replace("@@FORMAT@@", r.outputSchema)
      )

  /** The user turn's text blocks. */
  def userBlocks(r: ModelRequest): Vector[String] = Vector(r.inputJson) ++ repairHint(r)

  /** The answer text with surrounding white space removed and, when the whole text is one fenced
    * code block (```json ... ``` or ``` ... ```), the fence removed. Nothing else is changed: the
    * caller validates the result.
    */
  def answerJson(text: String): String = {
    val t = Option(text).getOrElse("").trim
    if (t.startsWith("```") && t.endsWith("```") && t.length >= 6) {
      val inner = t.stripPrefix("```").stripSuffix("```")
      val nl = inner.indexOf('\n')
      val firstLine = if (nl < 0) inner else inner.substring(0, nl)
      if (nl >= 0 && firstLine.trim.matches("^[A-Za-z]{0,10}$")) inner.substring(nl + 1).trim
      else t
    } else t
  }
}

/** The JSON schemas a structured-output request may send (`output_config.format`): copies of the
  * output schema files under `prompts/schemas/`, kept as classpath resources so a deployed jar has
  * them (`PromptFilesSpec` checks each copy is byte-equal to its file).
  */
object OutputSchemas {

  /** The output formats that have a resource copy. */
  val Ids: Vector[String] =
    Vector("rag-plan-output-v1", "rag-synthesis-output-v1", "er-adjudication-response-v1")

  def resourcePath(id: String): String = s"/org/scholarchain/rag/schemas/$id.schema.json"

  /** The raw resource text of `id`, if it is one of `Ids`. */
  def raw(id: String): Option[String] =
    if (!Ids.contains(id)) None
    else
      Option(getClass.getResourceAsStream(resourcePath(id))).flatMap { in =>
        try Try(new String(in.readAllBytes(), StandardCharsets.UTF_8)).toOption
        finally in.close()
      }

  /** The schema as sent: the file without `$schema`, `$id`, `title` and every `x-*` key (file
    * annotations, not constraints). Which JSON-schema keywords the live structured-output feature
    * accepts is not verified in this build; see `prompts/models/models-v1.md`.
    */
  def forRequest(id: String): Option[ujson.Value] =
    raw(id).flatMap(t => Try(ujson.read(t)).toOption).map(strip(_, top = true))

  private def strip(v: ujson.Value, top: Boolean): ujson.Value = v match {
    case o: ujson.Obj =>
      ujson.Obj.from(o.value.toVector.collect {
        case (k, x)
            if !k.startsWith("x-") && !(top && Set("$schema", "$id", "title").contains(k)) =>
          k -> strip(x, top = false)
      })
    case a: ujson.Arr => ujson.Arr.from(a.value.map(strip(_, top = false)))
    case other        => other
  }
}
