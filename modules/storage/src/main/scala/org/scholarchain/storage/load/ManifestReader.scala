package org.scholarchain.storage.load

import org.scholarchain.core.{
  Contracts,
  LoadManifest,
  NeptuneCsv,
  ScholarPickler,
  SparkRunManifest,
  Validator
}
import org.scholarchain.storage.api.{ObjectKey, ObjectStore, StorageError}

/** The two manifests of a run, validated, with the sha256 of their bytes. */
final case class RunManifests(
    load: LoadManifest,
    run: SparkRunManifest,
    loadKey: ObjectKey,
    loadSha256: String,
    runSha256: String
)

/** Reads `_load-manifest.json` and the run manifest it names, through core `Contracts` only.
  *
  * Refusals, in order: the load manifest is absent (`MANIFEST_MISSING`); its bytes are not strict
  * UTF-8 or not the contract's JSON shape (`MANIFEST_MALFORMED`); it breaks a `load-manifest-v1`
  * rule (`MANIFEST_INVALID`); its run ID is not the run being loaded, or its
  * `provenance.sourceVersion` is not the run location's snapshot (`RUN_MISMATCH`); the same three
  * for the run manifest; the two disagree on run ID or graph policy (`RUN_MISMATCH`); the run
  * manifest lists any invariant failure (`RUN_HAS_INVARIANT_FAILURES`, review round 4 finding 4:
  * Spark records some loader-file checks only there and still writes `_SUCCESS`).
  */
object ManifestReader {

  val LoadManifestName: String = "_load-manifest.json"

  /** Both manifests; each read is retried on transient errors with `policy`. */
  def read(
      store: ObjectStore,
      location: RunLocation,
      policy: RetryPolicy,
      sleeper: Sleeper
  ): Either[LoadRefusal, RunManifests] = {
    def fetch(key: ObjectKey, missing: RefusalCode, at: String) =
      fetchRetried(store, key, missing, at, policy, sleeper)
    for {
      loadKey <- key(location.root, LoadManifestName, "loadManifest")
      loadBytes <- fetch(loadKey, RefusalCode.MANIFEST_MISSING, "loadManifest")
      load <- decode[LoadManifest](
        loadBytes,
        RefusalCode.MANIFEST_MALFORMED,
        RefusalCode.MANIFEST_INVALID,
        "loadManifest"
      )
      _ <- same(load.runId, location.runId, "loadManifest.runId")
      // The snapshot that orders runs (RunOrder) is the one the run folder is filed under.
      _ <- same(
        load.provenance.sourceVersion,
        location.snapshot,
        "loadManifest.provenance.sourceVersion"
      )
      runRel <- RunFiles.relativeToRun(
        load.sparkRunManifestPath,
        load.runId,
        "sparkRunManifestPath"
      )
      runKey <- key(location.root, runRel, "sparkRunManifestPath")
      runBytes <- fetch(runKey, RefusalCode.RUN_MANIFEST_MISSING, "runManifest")
      run <- decode[SparkRunManifest](
        runBytes,
        RefusalCode.RUN_MANIFEST_MALFORMED,
        RefusalCode.RUN_MANIFEST_INVALID,
        "runManifest"
      )
      _ <- same(run.runId, load.runId, "runManifest.runId")
      _ <- same(run.graphPolicyVersion, load.graphPolicyVersion, "runManifest.graphPolicyVersion")
      _ <-
        if (run.invariantFailures.isEmpty) Right(())
        else
          Left(
            LoadRefusal(
              RefusalCode.RUN_HAS_INVARIANT_FAILURES,
              "runManifest.invariantFailures",
              s"${run.invariantFailures.size} invariant failures, for example " +
                run.invariantFailures
                  .take(3)
                  .map(f => s"${f.job}/${f.invariant} (${f.count})")
                  .mkString(", ")
            )
          )
    } yield RunManifests(load, run, loadKey, RunFiles.sha256(loadBytes), RunFiles.sha256(runBytes))
  }

  private def key(root: ObjectKey, rel: String, at: String): Either[LoadRefusal, ObjectKey] =
    if (rel.isEmpty) Left(LoadRefusal(RefusalCode.PATH_OUTSIDE_RUN_ROOT, at, "names the run root"))
    else ObjectKey.of(root.bucket, root.key + rel).left.map(LoadRefusal.storage(at, _))

  private def fetchRetried(
      store: ObjectStore,
      key: ObjectKey,
      missing: RefusalCode,
      at: String,
      policy: RetryPolicy,
      sleeper: Sleeper
  ): Either[LoadRefusal, Array[Byte]] =
    Retry.run(policy, sleeper)(store.get(key)).result match {
      case Right(o)                       => Right(o.bytes)
      case Left(StorageError.NotFound(_)) => Left(LoadRefusal(missing, at, s"${key.uri} is absent"))
      case Left(e)                        => Left(LoadRefusal.storage(at, e))
    }

  private def decode[T](
      bytes: Array[Byte],
      malformed: RefusalCode,
      invalid: RefusalCode,
      at: String
  )(using
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  ): Either[LoadRefusal, T] =
    NeptuneCsv.decodeUtf8(bytes) match {
      case Left(v)     => Left(LoadRefusal(malformed, at, v.toString))
      case Right(text) =>
        Contracts.parse[T](text) match {
          case Left(vs) => Left(LoadRefusal(malformed, at, vs.take(5).mkString("; ")))
          case Right(_) =>
            Contracts
              .read[T](text)
              .left
              .map(vs => LoadRefusal(invalid, at, vs.take(5).mkString("; ")))
        }
    }

  private def same(found: String, expected: String, at: String): Either[LoadRefusal, Unit] =
    if (found == expected) Right(())
    else Left(LoadRefusal(RefusalCode.RUN_MISMATCH, at, s"is '$found', expected '$expected'"))
}
