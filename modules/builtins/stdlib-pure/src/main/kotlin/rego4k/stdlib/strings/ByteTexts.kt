package rego4k.stdlib.strings

import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The strings of one call of a builtin, as Kotlin texts that keep their bytes. Go's `strings` functions, for example
 * `strings.Split` and `strings.HasPrefix`, work on bytes.
 * - If all strings are valid UTF-8, [text] gives the text of a string. A function on the texts then gives the same
 *   result as Go's function on the bytes.
 * - Else [text] gives a text with one char for each byte (ISO-8859-1). Then a function on the texts works on the bytes.
 *
 * [str] makes a string from a text of [text]. Use these texts only with functions that compare and copy chars,
 * for example `split`, `replace` and `startsWith`, not with a function that reads code points.
 */
@Rego4kVolatile class ByteTexts(private val utf8: Boolean) {
    fun text(s: Str): String = if (utf8) s.value else String(s.bytes(), Charsets.ISO_8859_1)

    fun str(text: String): Str = if (utf8) Str(text) else Str(text.toByteArray(Charsets.ISO_8859_1))
}

/** Calls [op] with the [ByteTexts] of [strings]. */
@Rego4kVolatile inline fun <R> withBytes(strings: List<Str>, op: ByteTexts.() -> R): R = ByteTexts(strings.all { it.isValidUtf8 }).op()
