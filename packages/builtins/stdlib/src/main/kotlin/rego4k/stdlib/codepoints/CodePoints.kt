package rego4k.stdlib.codepoints

/** The Unicode code points of the string. A builtin counts and indexes a string by code points, as OPA does. */
internal fun String.cps(): IntArray = codePoints().toArray()

/** The string of the code points from [from] to [to]. */
internal fun IntArray.str(from: Int = 0, to: Int = size) = String(this, from, to - from)

/**
 * The string with [transform] applied to each code point. Go's `strings.ToUpper` and `strings.ToLower` work in this way:
 * each code point maps to one code point, so `upper("ß")` is `"ß"`, and a final sigma is not special.
 */
internal fun String.mapCodePoints(transform: (Int) -> Int): String = cps().map(transform).toIntArray().str()
