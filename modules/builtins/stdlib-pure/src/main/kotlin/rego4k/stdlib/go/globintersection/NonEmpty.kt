package rego4k.stdlib.go.globintersection

import rego4k.stdlib.codepoints.cps
import rego4k.optins.Rego4kVolatile

/** A glob: its simplified tokens (`NewGlob`). */
private typealias Glob = List<Token>

private fun glob(input: String): Glob = simplify(Tokenizer(input.cps()).tokens())

/**
 * `NonEmpty` of glob-intersection v0.2.0 (`non_empty.go`): true if the intersection of the globs [lhs] and [rhs] matches a
 * non-empty set of non-empty strings. It throws a [GlobError] for a glob that is not valid.
 *
 * This is a port of the algorithm, not a correct intersection of the two languages. For example, `a.*` and `a` do not
 * intersect, because a flagged token at the end must match at least one token of the other glob.
 */
@Rego4kVolatile fun nonEmpty(lhs: String, rhs: String): Boolean {
    val g1 = glob(lhs)
    val g2 = glob(rhs)
    val (t1, t2) = trimGlobs(g1, g2) ?: return false
    return intersectNormal(t1, t2)
}

/**
 * `trimGlobs`: removes the prefix and the suffix of tokens without flags that match, but keeps one token of each, because
 * an empty glob breaks the algorithm. It gives null if a token of the prefix or the suffix does not match.
 */
private fun trimGlobs(g1: Glob, g2: Glob): Pair<Glob, Glob>? {
    var l = 0
    while (l < g1.size && l < g2.size && g1[l].flag == Flag.NONE && g2[l].flag == Flag.NONE) {
        if (!g1[l].matches(g2[l])) return null
        l++
    }
    if (l > 0) l--
    var r1 = g1.size - 1
    var r2 = g2.size - 1
    while (r1 >= 0 && r1 >= l && r2 >= 0 && r2 >= l && g1[r1].flag == Flag.NONE && g2[r2].flag == Flag.NONE) {
        if (!g1[r1].matches(g2[r2])) return null
        r1--
        r2--
    }
    if (r1 < g1.size - 1) {
        r1++
        r2++
    }
    return g1.subList(l, r1 + 1) to g2.subList(l, r2 + 1)
}

/** `intersectNormal`: matches the tokens of [g1] and [g2] in pairs, until a token has a flag. */
private fun intersectNormal(g1: Glob, g2: Glob): Boolean {
    var i = 0
    while (i < g1.size && i < g2.size) {
        if (g1[i].flag != Flag.NONE || g2[i].flag != Flag.NONE) return intersectSpecial(g1.subList(i, g1.size), g2.subList(i, g2.size))
        if (!g1[i].matches(g2[i])) return false
        i++
    }
    return i == g1.size && i == g2.size
}

/** `intersectSpecial`: [g1] or [g2] starts with a token with a flag. */
private fun intersectSpecial(g1: Glob, g2: Glob): Boolean = when {
    g1[0].flag == Flag.PLUS -> intersectPlus(g1, g2)
    g1[0].flag == Flag.STAR -> intersectStar(g1, g2)
    g2[0].flag == Flag.PLUS -> intersectPlus(g2, g1)
    else -> intersectStar(g2, g1)
}

/** `intersectPlus`: a token of [other] must match the first token of [plussed], which has the flag `+`. */
private fun intersectPlus(plussed: Glob, other: Glob): Boolean {
    if (!plussed[0].matches(other[0])) return false
    if (intersectStar(plussed, other.subList(1, other.size))) return true
    return other[0].flag != Flag.NONE && intersectNormal(plussed.subList(1, plussed.size), other)
}

/**
 * `intersectStar`: the first token of [starred] has the flag `*`. It takes the tokens of [other] while they match this
 * token, until the remaining tokens of [other] intersect with the remaining tokens of [starred].
 */
private fun intersectStar(starred: Glob, other: Glob): Boolean {
    val starToken = starred[0]
    val nextToken = starred.getOrNull(1)
    for ((i, t) in other.withIndex()) {
        if (nextToken != null && t.matches(nextToken)) {
            if (intersectNormal(starred.subList(1, starred.size), other.subList(i, other.size))) return true
        }
        if (!t.matches(starToken)) return false
    }
    return nextToken == null
}
