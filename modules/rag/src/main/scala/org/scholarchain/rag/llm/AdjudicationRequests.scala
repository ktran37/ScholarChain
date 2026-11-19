package org.scholarchain.rag.llm

import scala.util.Try

import org.scholarchain.rag.runtime.Prompts

/** Builds the `ModelRequest` of one entity-resolution adjudication (P13B-B5 item 7; the `services`
  * adapter of the entity-resolution `Adjudicator` port calls it in P13B-B6, because rag does not
  * depend on `entity-resolution`).
  *
  * The entity-resolution module renders its candidate as a prompt whose data block is delimited by
  * `<untrusted_candidate_data>` lines (`PromptV1.render`). This object takes that rendered text,
  * extracts the block, checks it is one JSON object of the format `er-adjudication-input-v1`
  * (exactly the keys of `InputKeys`), and sends it as the user turn under the versioned system
  * prompt `rag-er-adjudication-prompt-v1` (`Prompts.Adjudication`). The model's answer text is the
  * `adjudication-response/1` JSON, to be checked by the entity-resolution `ResponseCheck` (never
  * executed).
  *
  * Firewall (condition 3): this code and its tests use synthetic candidates only; the held-out
  * refusal stays in the entity-resolution firewall, which the adapter applies before calling.
  */
object AdjudicationRequests {

  val InputSchema: String = "er-adjudication-input-v1"
  val OutputSchema: String = "er-adjudication-response-v1"

  /** The wire format the entity-resolution module checks (`PromptV1.ResponseSchema`). */
  val ResponseWireFormat: String = "adjudication-response/1"

  /** The delimiter of the entity-resolution prompt's data block (`PromptV1.Delimiter`). */
  val Delimiter: String = "untrusted_candidate_data"

  /** The keys of the candidate JSON (`PromptV1.canonicalInput`). */
  val InputKeys: Set[String] =
    Set("task", "leftId", "rightId", "idVerdict", "baseScore", "allowedEvidence", "left", "right")

  /** Output budget of one adjudication: the response is at most 4,096 characters
    * (`PromptV1.MaxResponseChars`), and adaptive thinking also counts against the budget.
    */
  val DefaultMaxOutputTokens: Int = 2048

  /** The candidate JSON inside the rendered prompt, or a fixed reason. */
  def candidateJson(renderedPrompt: String): Either[String, String] = {
    val open = s"<$Delimiter>\n"
    val close = s"\n</$Delimiter>"
    val text = Option(renderedPrompt).getOrElse("")
    val i = text.indexOf(open)
    val j = text.lastIndexOf(close)
    if (i < 0 || j <= i) Left("no candidate data block")
    else {
      val json = text.substring(i + open.length, j)
      Try(ujson.read(json)).toOption match {
        case Some(o: ujson.Obj) if o.value.keySet.toSet == InputKeys => Right(json)
        case Some(_: ujson.Obj) => Left(s"the candidate keys are not those of $InputSchema")
        case _                  => Left("the candidate data block is not one JSON object")
      }
    }
  }

  /** The adjudication request of a rendered entity-resolution prompt. */
  def request(
      renderedPrompt: String,
      maxOutputTokens: Int = DefaultMaxOutputTokens,
      attempt: Int = 1
  ): Either[String, ModelRequest] =
    candidateJson(renderedPrompt).map(json =>
      ModelRequest(
        ModelTask.ADJUDICATE_MATCH,
        Prompts.Adjudication.id,
        Prompts.Adjudication.sha256,
        Prompts.Adjudication.text,
        InputSchema,
        OutputSchema,
        json,
        maxOutputTokens,
        attempt,
        None
      )
    )
}
