package org.scholarchain.storage.load

import java.time.Instant

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables

/** The run a pointer write is for. */
final case class ActivationTarget(
    runId: String,
    sourceVersion: String,
    loadSha256: String,
    reportRef: Option[String]
)

/** Writes the ArtifactRegistry active-run pointer (`Tables.ActiveType`, `Tables.ActiveSparkRun`)
  * when a run has reached COMPLETED. Phase 7 human decision "Loader on completion (Recommended)":
  * the loader writes the pointer, IfAbsent the first time and IfVersion after; a lost race re-reads
  * the pointer and checks the order again before retrying; the pointer never moves to an older run.
  *
  * The caller activates only a run whose report and `spark-run-load` record are stored and whose
  * run step is COMPLETED (review round 8 finding 7), and never a run whose registration check
  * failed (`RunStatus.UNREGISTERED`, review round 11 N6).
  *
  * Order: the pointer moves to the run only when it names no run, or a run whose snapshot is
  * strictly earlier (`RunOrder.mayLoad`, which also accepts the run itself). A pointer naming a
  * newer run, a run of the same snapshot, or one without `runId`, `sourceVersion` or `version` is
  * left as it is (fail closed). After `ActiveRun.Rounds` lost races the result is NOT_ACTIVATED;
  * the next load of the run tries again (it returns ALREADY_LOADED and activates).
  */
final class ActiveRun(
    store: KeyValueStore,
    registry: String,
    clock: () => Instant,
    retry: RetryPolicy,
    sleeper: Sleeper
) {

  private val key = ItemKey(
    "artifactType" -> AttributeValue.S(Tables.ActiveType),
    Some("artifactId" -> AttributeValue.S(Tables.ActiveSparkRun))
  )

  private def pointer(version: Long, t: ActivationTarget): Item =
    Item(
      Map(
        "artifactType" -> AttributeValue.S(Tables.ActiveType),
        "artifactId" -> AttributeValue.S(Tables.ActiveSparkRun),
        Tables.Version -> AttributeValue.num(version),
        Tables.RunIdAttr -> AttributeValue.S(t.runId),
        Tables.SourceVersionAttr -> AttributeValue.S(t.sourceVersion),
        Tables.ContentHash -> AttributeValue.S(t.loadSha256),
        "activatedAt" -> AttributeValue.S(clock().toString),
        "ruleVersion" -> AttributeValue.S(LoaderRuleVersion)
      ) ++ t.reportRef.map(r => "reportRef" -> AttributeValue.S(r))
    )

  private def notActivated(active: Option[String], d: String) =
    ActivationReport(ActivationStatus.NOT_ACTIVATED, active, d)

  /** Moves the pointer to the target run when the order allows it (see the class comment). */
  def activate(t: ActivationTarget): ActivationReport = round(t, 1)

  private def round(t: ActivationTarget, n: Int): ActivationReport =
    if (n > ActiveRun.Rounds)
      notActivated(None, s"lost the race for the active pointer ${ActiveRun.Rounds} times")
    else
      ConditionalPut.get(store, registry, key, retry, sleeper) match {
        case Left(e)     => notActivated(None, s"pointer read failed: ${e.message}")
        case Right(None) => write(t, n, None, pointer(1L, t), PutCondition.IfAbsent)
        case Right(Some(p)) if p.string(Tables.RunIdAttr).contains(t.runId) =>
          ActivationReport(
            ActivationStatus.ALREADY_ACTIVE,
            Some(t.runId),
            "the pointer names this run"
          )
        case Right(Some(p)) =>
          (
            p.string(Tables.RunIdAttr),
            p.string(Tables.SourceVersionAttr),
            p.long(Tables.Version)
          ) match {
            case (Some(active), Some(activeVersion), Some(v)) =>
              RunOrder.mayLoad(t.runId, t.sourceVersion, active, activeVersion) match {
                case Left(d)  => notActivated(Some(active), d)
                case Right(_) =>
                  write(
                    t,
                    n,
                    Some(active),
                    pointer(v + 1, t),
                    PutCondition.IfVersion(Tables.Version, v)
                  )
              }
            case (active, _, _) =>
              notActivated(
                active,
                "the active pointer lacks runId, sourceVersion or version, so no run can be " +
                  "ordered against it"
              )
          }
      }

  /** One conditional pointer write; a lost race goes back to `round` (re-read, re-check). */
  private def write(
      t: ActivationTarget,
      n: Int,
      was: Option[String],
      item: Item,
      condition: PutCondition
  ): ActivationReport =
    ConditionalPut.put(store, registry, key, item, condition, retry, sleeper) match {
      case Right(_) =>
        ActivationReport(
          ActivationStatus.ACTIVATED,
          Some(t.runId),
          s"the pointer moved to ${t.runId} from ${was.getOrElse("no run")}"
        )
      case Left(StorageError.ConditionFailed(_, _)) => round(t, n + 1)
      case Left(e) => notActivated(was, s"pointer write failed: ${e.message}")
    }
}

object ActiveRun {

  /** Lost races tolerated in one activation before giving up for this load. */
  val Rounds: Int = 5
}
