package org.scholarchain.entityresolution.review

import java.nio.file.{Files, Path}

// Round 22 F-2 and round 23 finding 1 and LOW 2: the step budget of the kernel-order path resolution, and
// the recorded output directory of the expansion block. Each class is separate so that the mutation check
// (remove the budget test in EvaluateCli.kernelResolveWith) runs only the fast class.

class KernelBudgetSmallSpec extends munit.FunSuite {
  test(
    "round 23 F-2: the step budget is enforced: a path needing more steps than the budget is refused"
  ) {
    val base = Files.createTempDirectory("er-kbudget-small")
    val d =
      Files.createDirectories(base.resolve("a").resolve("b").resolve("c").resolve("d").resolve("e"))
    // the absolute path has more than 5 components, so a budget of 5 must refuse it
    assertEquals(EvaluateCli.kernelResolve(d, budget = 5L), None)
    // positive control: the same path resolves with the production budget
    assert(EvaluateCli.kernelResolve(d).isDefined)
  }
}

class KernelBudgetFanOutSpec extends munit.FunSuite {
  // s_n is a link back to the directory d; every s_i (i < n) is the relative link `s_{i+1}/s_{i+1}`
  // (fan-out) or `s_{i+1}` (linear). Every branch succeeds, so the work of an unbounded resolution of s_0
  // is 2^n component resolutions (fan-out) while the depth stays at n (below the depth limit of 40)
  private def chain(n: Int, fanOut: Boolean): Path = {
    val d = Files.createDirectories(Files.createTempDirectory("er-kbudget-chain").resolve("chain"))
    Files.createSymbolicLink(d.resolve(s"s$n"), d)
    for (i <- (n - 1) to 0 by -1) {
      val next = s"s${i + 1}"
      val target = if (fanOut) s"$next/$next" else next
      Files.createSymbolicLink(d.resolve(s"s$i"), java.nio.file.Paths.get(target))
    }
    d.resolve("s0")
  }

  test("round 23 F-2: a linear chain of depth 25 resolves (the depth limit is not reached)") {
    assert(EvaluateCli.kernelResolve(chain(25, fanOut = false)).isDefined)
  }

  test("round 23 F-2: a fan-out chain of depth 25 is refused by the step budget in bounded time") {
    // every level resolves the next twice, so the work without a budget is about 2^25 resolutions; the
    // depth limit (40) is not reached, so only the budget can stop it
    val start = System.nanoTime()
    assertEquals(EvaluateCli.kernelResolve(chain(25, fanOut = true)), None)
    val elapsedMs = (System.nanoTime() - start) / 1000000L
    assert(elapsedMs < 60000L, s"resolution took $elapsedMs ms")
  }
}

class RecordedOutputDirSpec extends munit.FunSuite {
  test("round 23 LOW 2: the output directory equal to the repository root is recorded as '.'") {
    val base = Files.createTempDirectory("er-recorded")
    val root = Files.createDirectories(base.resolve("repo"))
    assertEquals(ReviewCli.recordedOutputDir(root, root), ".")
    assertEquals(ReviewCli.recordedOutputDir(root.resolve("sub"), root), "sub")
    val outside = Files.createDirectories(base.resolve("outside"))
    assertEquals(ReviewCli.recordedOutputDir(outside, root), outside.toRealPath().toString)
  }
}
