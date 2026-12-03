package rego4k.stdlib.codepoints

import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** The Unicode code points of the string. A builtin counts and indexes a string by code points, as OPA does. */
@Rego4kVolatile fun String.cps(): IntArray = codePoints().toArray()

/** The string of the code points from [from] to [to]. */
@Rego4kVolatile fun IntArray.str(from: Int = 0, to: Int = size) = String(this, from, to - from)

/**
 * The string with [transform] applied to each code point. Go's `strings.ToUpper` and `strings.ToLower` work in this way:
 * each code point maps to one code point, so `upper("ß")` is `"ß"`, and a final sigma is not special.
 */
@Rego4kVolatile fun String.mapCodePoints(transform: (Int) -> Int): String = cps().map(transform).toIntArray().str()

/**
 * The runes of [this], as a Go `range` loop reads a string: each valid UTF-8 sequence, and each other byte alone.
 * Each rune keeps its bytes. The text of [this] has one code point for each rune, so the code points and the runes
 * have the same indexes.
 */
@Rego4kVolatile fun Str.runes(): List<Str> {
    val runes = ArrayList<Str>()
    forEachRune(onRune = { runes += Str(String(Character.toChars(it))) }, onInvalidByte = { runes += Str(byteArrayOf(it.toByte())) })
    return runes
}

/**
 * The runes from [from] to [to] of [this], with their bytes, as Go slices a string at the start of a rune.
 * If [this] is valid UTF-8, its runes are the code points of its text, so the function cuts the text.
 */
@Rego4kVolatile fun Str.runeRange(from: Int, to: Int): Str =
    if (isValidUtf8) Str(value.substring(value.offsetByCodePoints(0, from), value.offsetByCodePoints(0, to)))
    else Str.join(runes().subList(from, to))

/**
 * The part of [this] from the UTF-16 index [from] to [to] of its text, with its bytes. The text has one code point for
 * each rune, so the part has the runes of these code points.
 */
@Rego4kVolatile fun Str.textRange(from: Int, to: Int): Str =
    if (isValidUtf8) Str(value.substring(from, to)) else runeRange(value.codePointCount(0, from), value.codePointCount(0, to))
