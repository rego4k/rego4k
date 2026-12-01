package rego4k.benchmark

import kotlin.math.exp
import kotlin.math.ln

/** The geometric mean. The benchmark uses it for ratios, because a ratio of 2 and a ratio of 1/2 must cancel out. */
fun geomean(xs: DoubleArray) = exp(xs.sumOf { ln(it) } / xs.size)

fun median(xs: DoubleArray) = xs.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
