package org.scholarchain.entityresolution.review

/** Strict option parser shared by the review-package command lines (P5-WO-09 round 15, item 4).
  *
  * A value flag that has no value (it is the last argument, or the next argument is another `--`
  * flag), an unknown `--` flag and a stray positional argument are errors: none is silently
  * ignored, so a mistyped command can never run with a default in place of the missing value. A
  * boolean flag takes no value. A later occurrence of a flag replaces an earlier one.
  */
object CliArgs {

  def parse(
      args: Seq[String],
      valueFlags: Set[String],
      boolFlags: Set[String] = Set.empty
  ): Either[String, Map[String, String]] = {
    @scala.annotation.tailrec
    def go(i: Int, acc: Map[String, String]): Either[String, Map[String, String]] =
      if (i >= args.length) Right(acc)
      else {
        val a = args(i)
        if (boolFlags.contains(a)) go(i + 1, acc.updated(a, "true"))
        else if (valueFlags.contains(a)) {
          if (i + 1 >= args.length || args(i + 1).startsWith("--")) Left(s"$a needs a value")
          else go(i + 2, acc.updated(a, args(i + 1)))
        } else if (a.startsWith("--")) Left(s"unknown argument '$a'")
        else Left(s"unexpected argument '$a'")
      }
    go(0, Map.empty)
  }
}
