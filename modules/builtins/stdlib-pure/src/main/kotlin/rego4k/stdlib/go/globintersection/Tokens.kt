package rego4k.stdlib.go.globintersection

import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/** The flag of a [Token]: none, `+` or `*`. */
@Rego4kVolatile enum class Flag { NONE, PLUS, STAR }

/**
 * A token of a glob of glob-intersection v0.2.0 (`glob.go`): a character, a dot or a set, with a [flag].
 * The tokenizer and [simplify] set the flag.
 */
@Rego4kVolatile sealed class Token {
    var flag = Flag.NONE

    class Character(val rune: Int) : Token()
    class Dot : Token()
    class Set(val runes: BitSet) : Token()

    /** `Equal`: the same token, with no regard to the flags. */
    fun sameAs(other: Token): Boolean = when (this) {
        is Character -> other is Character && rune == other.rune
        is Dot -> other is Dot
        is Set -> other is Set && runes == other.runes
    }

    /** `Match`: true if the two tokens match a common rune, with no regard to the flags. */
    fun matches(other: Token): Boolean = when {
        this is Dot || other is Dot -> true
        this is Character && other is Character -> rune == other.rune
        this is Character && other is Set -> other.runes[rune]
        this is Set && other is Character -> runes[other.rune]
        else -> (this as Set).runes.intersects((other as Set).runes)
    }
}

/**
 * `Simplify`: as glob-intersection does, it joins two neighbour tokens with flags that are the same token.
 * `+` wins over `*`, because `t+t*` and `t*t+` are the same as `t+`.
 */
@Rego4kVolatile fun simplify(tokens: List<Token>): List<Token> {
    val simple = ArrayList<Token>()
    for (token in tokens) {
        val latest = simple.lastOrNull()
        if (latest != null && token.flag != Flag.NONE && latest.flag != Flag.NONE && token.sameAs(latest)) {
            if (token.flag == Flag.PLUS) latest.flag = Flag.PLUS
        } else {
            simple += token
        }
    }
    return simple
}
