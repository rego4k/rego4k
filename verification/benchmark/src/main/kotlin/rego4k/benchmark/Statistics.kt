package rego4k.benchmark

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** The geometric mean. The benchmark uses it for ratios, because a ratio of 2 and a ratio of 1/2 must cancel out. */
fun geomean(xs: DoubleArray) = exp(xs.sumOf { ln(it) } / xs.size)

fun median(xs: DoubleArray) = xs.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }

/** The 95% two-sided t-interval for the mean. */
fun tInterval(xs: DoubleArray): Pair<Double, Double> {
    val n = xs.size
    if (n < 2) return xs.firstOrNull().let { (it ?: Double.NaN) to (it ?: Double.NaN) }
    val mean = xs.average()
    val sd = sqrt(xs.sumOf { (it - mean).pow(2) } / (n - 1))
    val t = tCrit(n - 1)
    return (mean - t * sd / sqrt(n.toDouble())) to (mean + t * sd / sqrt(n.toDouble()))
}

private fun tCrit(df: Int): Double {
    val table = doubleArrayOf(12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228, 2.201, 2.179, 2.160, 2.145, 2.131,
        2.120, 2.110, 2.101, 2.093, 2.086, 2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.048, 2.045, 2.042)
    return if (df <= table.size) table[df - 1] else 1.96
}

/**
 * A two-sided Mann-Whitney U test at alpha 0.05 (normal approximation with tie correction and continuity correction).
 * If [a] is significantly smaller (faster), it returns -1. If [a] is significantly larger (slower), it returns 1.
 * Otherwise, it returns 0.
 */
fun mannWhitney(a: DoubleArray, b: DoubleArray): Int {
    val n1 = a.size; val n2 = b.size
    if (n1 < 3 || n2 < 3) return 0
    val all = (a.map { it to 0 } + b.map { it to 1 }).sortedBy { it.first }
    val ranks = DoubleArray(all.size)
    var i = 0; var tieTerm = 0.0
    while (i < all.size) {
        var j = i
        while (j + 1 < all.size && all[j + 1].first == all[i].first) j++
        val r = (i + j) / 2.0 + 1
        for (k in i..j) ranks[k] = r
        val t = (j - i + 1).toDouble(); tieTerm += t * t * t - t
        i = j + 1
    }
    val r1 = all.indices.filter { all[it].second == 0 }.sumOf { ranks[it] }
    val u1 = r1 - n1 * (n1 + 1) / 2.0
    val mu = n1 * n2 / 2.0
    val n = (n1 + n2).toDouble()
    val sigma = sqrt(n1 * n2 / 12.0 * ((n + 1) - tieTerm / (n * (n - 1))))
    if (sigma == 0.0) return 0
    val z = (abs(u1 - mu) - 0.5) / sigma
    return if (z < 1.96) 0 else if (u1 < mu) -1 else 1
}
