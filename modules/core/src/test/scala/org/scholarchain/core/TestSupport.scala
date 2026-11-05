package org.scholarchain.core

import munit.FunSuite

/** Shared helpers for core contract tests. */
trait TestSupport { self: FunSuite =>

  /** The value of a `Right`; fails the test with the violation otherwise. */
  def ok[A](result: Either[Violation, A]): A = result match {
    case Right(a) => a
    case Left(v)  => fail(s"unexpected violation: $v")
  }

  /** The violation code of a `Left`; fails the test when the result is a `Right`. */
  def codeOf[A](result: Either[Violation, A]): ViolationCode = result match {
    case Left(v)  => v.code
    case Right(a) => fail(s"expected a violation, got: $a")
  }

  /** The violation codes of a `Left` list; fails the test when the result is a `Right`. */
  def codesOf[A](result: Either[Vector[Violation], A]): Set[ViolationCode] = result match {
    case Left(vs) => vs.map(_.code).toSet
    case Right(a) => fail(s"expected violations, got: $a")
  }

  /** The value of a `Right` of a violation list; fails the test with all violations otherwise. */
  def okAll[A](result: Either[Vector[Violation], A]): A = result match {
    case Right(a) => a
    case Left(vs) => fail(s"unexpected violations: ${vs.mkString("; ")}")
  }
}
