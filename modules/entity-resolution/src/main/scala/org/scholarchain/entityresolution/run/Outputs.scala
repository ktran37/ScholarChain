package org.scholarchain.entityresolution.run

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardCopyOption}

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scholarchain.core.Hashing

enum WriteStatus { case CREATED, UNCHANGED }

final case class WriteResult(status: WriteStatus, runDir: Path, manifestSha256: String)

/** Writes a run into `<outDir>/<runId>/`. A run directory is immutable: the same run writes
  * byte-identical files (UNCHANGED); a directory that exists with any different, missing or extra
  * file is an error and nothing is overwritten.
  */
object Outputs {

  def write(out: ResolveOutput, dir: Path): Either[String, WriteResult] =
    Try {
      val runDir = dir.resolve(out.runId)
      val manifestSha = Hashing.textHash(out.manifestJson)
      if (Files.exists(runDir)) {
        val existing = Using.resource(Files.walk(runDir)) { st =>
          st.iterator()
            .asScala
            .filter(Files.isRegularFile(_))
            .map(p => runDir.relativize(p).toString)
            .toSet
        }
        val extra = existing.diff(out.files.keySet)
        val differing = out.files.collect {
          case (p, c)
              if !Files.isRegularFile(runDir.resolve(p)) || Files.readString(
                runDir.resolve(p),
                StandardCharsets.UTF_8
              ) != c =>
            p
        }
        if (extra.nonEmpty || differing.nonEmpty)
          Left(
            s"run directory $runDir exists with different content (differing: ${differing.toVector.sorted.take(3).mkString(",")}; extra: ${extra.toVector.sorted.take(3).mkString(",")}); not overwritten"
          )
        else Right(WriteResult(WriteStatus.UNCHANGED, runDir, manifestSha))
      } else {
        val tmp = Files.createTempDirectory(Files.createDirectories(dir), ".tmp-" + out.runId)
        try {
          out.files.foreach { (p, c) =>
            val target = tmp.resolve(p)
            Files.createDirectories(target.getParent)
            Files.write(target, LargeText.utf8Bytes(c)) // P15-WO-43: chunked, same bytes
          }
          Files.move(tmp, runDir, StandardCopyOption.ATOMIC_MOVE)
        } catch {
          // P5-WO-29 F7: a failed write leaves no `.tmp-<runId>` directory behind
          case e: Throwable =>
            deleteTree(tmp)
            throw e
        }
        Right(WriteResult(WriteStatus.CREATED, runDir, manifestSha))
      }
    }.toEither.left.map(e => s"cannot write outputs: ${e.getMessage}").flatten

  /** Best-effort recursive delete of a temporary directory; never masks the original failure. */
  private def deleteTree(dir: Path): Unit =
    Try {
      if (Files.exists(dir))
        Using.resource(Files.walk(dir)) { st =>
          st.iterator().asScala.toVector.sortBy(-_.getNameCount).foreach(Files.deleteIfExists)
        }
    }
}
