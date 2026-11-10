package org.scholarchain.entityresolution.features

/** String and set similarity primitives. All results are in [0, 1] and deterministic. */
object Similarity {

  def jaccard[A](a: Set[A], b: Set[A]): Double =
    if (a.isEmpty && b.isEmpty) 0.0
    else a.intersect(b).size.toDouble / a.union(b).size.toDouble

  /** Jaro similarity on code points. */
  def jaro(s1: String, s2: String): Double = {
    val a = s1.codePoints().toArray
    val b = s2.codePoints().toArray
    if (a.isEmpty && b.isEmpty) 1.0
    else if (a.isEmpty || b.isEmpty) 0.0
    else {
      val window = math.max(0, math.max(a.length, b.length) / 2 - 1)
      val aMatched = new Array[Boolean](a.length)
      val bMatched = new Array[Boolean](b.length)
      var matches = 0
      var i = 0
      while (i < a.length) {
        val from = math.max(0, i - window)
        val to = math.min(b.length - 1, i + window)
        var j = from
        var found = false
        while (j <= to && !found) {
          if (!bMatched(j) && a(i) == b(j)) {
            aMatched(i) = true
            bMatched(j) = true
            matches += 1
            found = true
          }
          j += 1
        }
        i += 1
      }
      if (matches == 0) 0.0
      else {
        var transpositions = 0
        var k = 0
        i = 0
        while (i < a.length) {
          if (aMatched(i)) {
            while (!bMatched(k)) k += 1
            if (a(i) != b(k)) transpositions += 1
            k += 1
          }
          i += 1
        }
        val m = matches.toDouble
        (m / a.length + m / b.length + (m - transpositions / 2.0) / m) / 3.0
      }
    }
  }

  /** Jaro-Winkler with the usual prefix scale 0.1 over at most 4 code points. */
  def jaroWinkler(s1: String, s2: String): Double = {
    val j = jaro(s1, s2)
    val a = s1.codePoints().toArray
    val b = s2.codePoints().toArray
    var prefix = 0
    while (prefix < 4 && prefix < a.length && prefix < b.length && a(prefix) == b(prefix))
      prefix += 1
    math.min(1.0, j + prefix * 0.1 * (1.0 - j))
  }

  private def trigrams(s: String): Set[String] = {
    val cps = s.codePoints().toArray
    if (cps.isEmpty) Set.empty
    else if (cps.length < 3) Set(s)
    else (0 to cps.length - 3).map(i => new String(cps, i, 3)).toSet
  }

  /** Dice coefficient over character trigrams. */
  def trigramDice(a: String, b: String): Double = {
    val x = trigrams(a)
    val y = trigrams(b)
    if (x.isEmpty || y.isEmpty) 0.0 else 2.0 * x.intersect(y).size / (x.size + y.size)
  }

  /** Title similarity: mean of the token Jaccard and the trigram Dice of two title keys. */
  def titleSimilarity(keyA: String, keyB: String): Double = {
    val ta = keyA.split(' ').filter(_.nonEmpty).toSet
    val tb = keyB.split(' ').filter(_.nonEmpty).toSet
    (jaccard(ta, tb) + trigramDice(keyA, keyB)) / 2.0
  }

  /** Rounds to 6 decimals so that a threshold comparison never depends on floating-point noise. */
  def round6(x: Double): Double =
    if (x.isNaN || x.isInfinite) x // never throws; a non-finite value is the caller's to handle
    else BigDecimal(x).setScale(6, BigDecimal.RoundingMode.HALF_EVEN).toDouble
}
