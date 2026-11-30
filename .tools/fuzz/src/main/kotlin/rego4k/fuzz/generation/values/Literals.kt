package rego4k.fuzz.generation.values

import rego4k.types.ScalarType
import rego4k.types.Type
import kotlin.random.Random

/**
 * Makes the scalar values of a program: numbers, strings, booleans and null. Most values are simple, so that refs and
 * comparisons often succeed. With the probability [ADVERSARIAL], a value comes from a pool of values that engines often
 * get wrong, for example the number `1.0`, the string `"ß"` or the key `"a.b"`.
 */
class Literals(private val random: Random) {
    fun number(): Literal = Literal.Number(if (adversarial()) NUMBERS.random(random) else random.nextInt(0, 4).toString())

    fun string(): Literal.Text = text(if (adversarial()) STRINGS.random(random) else SIMPLE.random(random))

    /** A key of an object in a document. */
    fun key(): String = if (adversarial()) STRINGS.random(random) else KEYS.random(random)

    /** A scalar of [type]: [ScalarType.NUMBER], [ScalarType.STRING], [ScalarType.BOOLEAN] or [ScalarType.NULL]. */
    fun of(type: Type): Literal = when (type) {
        ScalarType.NUMBER -> number()
        ScalarType.STRING -> string()
        ScalarType.BOOLEAN -> Literal.Keyword(random.nextBoolean().toString())
        else -> Literal.Keyword("null")
    }

    /** The string [value] in a random form. A raw string cannot hold a backquote. */
    private fun text(value: String): Literal.Text {
        val forms = Literal.Form.entries.filter { it != Literal.Form.RAW || '`' !in value }
        return Literal.Text(value, if (adversarial()) forms.random(random) else Literal.Form.QUOTED)
    }

    private fun adversarial() = random.nextDouble() < ADVERSARIAL

    private companion object {
        const val ADVERSARIAL = 0.3

        val SIMPLE = listOf("a", "b", "p", "q")
        val KEYS = listOf("a", "b", "c", "xs")

        /** Numbers whose text or value engines often get wrong. */
        val NUMBERS = listOf(
            "-1", "0.5", "1.0", "1e2", "1E2", "-0", "-0.0", "0.1", "2.5", "-2.5", "1e400", "-1e400", "1e-400",
            "12345678901234567890123", "9007199254740993", "1.7976931348623157e308", "5e-324", "1e-7", "100", "1.50",
        )

        /** Strings that engines often get wrong: Unicode, case mapping, escapes, control characters and separators. */
        val STRINGS = listOf(
            "", "é", "e\u0301", "😀", "ß", "straße", "Σ", "ΣΑΣ", "İ", "ı", "ǅ", "ﬀ", "\u212a", "\u00a0", "a\nb", "a\r\nb",
            "\u0000", "\u0001", "\u001f", "\u007f", "\b", "\u000c", "\t", "<>&", "\u2028", "\u2029", "\ufffd",
            " a ", "a.b", "a/b", "~1", "%41", "1", "1.0", "true", "null", "\"", "\\", "`", "{", "}", "\${x}", "in", "if",
            "日本", "١٢", "Ⅻ",
        )
    }
}
