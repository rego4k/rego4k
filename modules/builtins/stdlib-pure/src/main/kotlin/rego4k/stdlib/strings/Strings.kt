package rego4k.stdlib.strings

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.budgets.BudgetMeter
import rego4k.encodings.JsonReader
import rego4k.values.*
import rego4k.stdlib.codepoints.cps
import rego4k.stdlib.codepoints.mapCodePoints
import rego4k.stdlib.codepoints.runeRange
import rego4k.stdlib.codepoints.runes
import rego4k.stdlib.codepoints.str
import rego4k.stdlib.go.GoFloat
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoTemplate
import rego4k.optins.Rego4kVolatile

/**
 * The string builtins, for example `concat`, `split`, `sprintf` and `strings.*`.
 * As in OPA, a builtin that Go implements with a function of `strings` works on the bytes of its strings, for example
 * `concat`, `split` and `startswith`. A builtin that reads runes, for example `indexof` and `upper`, reads the text.
 */
object Strings {
    private fun strColl(args: List<Value>, i: Int): List<Str> {
        val items: Iterable<Value> = when (val c = args[i]) {
            is Arr -> c.items
            is SetV -> c
            else -> throw typeError(i + 1, c, "set", "array")
        }
        return items.map { it as? Str ?: throw elementError(i + 1, args[i], it, "string") }
    }

    private fun strOrColl(args: List<Value>, i: Int): List<Str> = when (val v = args[i]) {
        is Str -> listOf(v)
        is Arr, is SetV -> (if (v is Arr) v.items else (v as SetV).toList()).map {
            it as? Str ?: throw elementError(i + 1, v, it, "string")
        }
        else -> throw typeError(i + 1, v, "string", "set", "array")
    }

    /** The index in code points of the first [sub] in [s] at or after the code point [fromCp], or -1. It is the result of `indexof`. */
    @Rego4kVolatile fun codePointIndexOf(s: String, sub: String, fromCp: Int = 0): Int {
        val sc = s.cps()
        val tc = sub.cps()
        outer@ for (i in fromCp..sc.size - tc.size) {
            for (j in tc.indices) if (sc[i + j] != tc[j]) continue@outer
            return i
        }
        return -1
    }

    /**
     * Go's `strings.Trim`, `strings.TrimLeft` and `strings.TrimRight`: [s] without the runes of [cut] at the [left]
     * and at the [right]. A byte that is not UTF-8 is the rune U+FFFD. The result keeps the bytes of [s].
     */
    @Rego4kVolatile fun trim(s: Str, cut: Str, left: Boolean, right: Boolean): Str {
        val set = cut.value.cps().toSet()
        val c = s.value.cps()
        var i = 0
        var j = c.size
        if (left) while (i < j && c[i] in set) i++
        if (right) while (j > i && c[j - 1] in set) j--
        return s.runeRange(i, j)
    }

    /** Go's `strings.Split`. An empty separator gives each rune, and keeps each byte that is not UTF-8. */
    @Rego4kVolatile fun split(s: Str, separator: Str): List<Str> =
        if (separator.value.isEmpty()) s.runes() else withBytes(listOf(s, separator)) { text(s).split(text(separator)).map { str(it) } }

    /** Go's `unicode.IsSpace`: tells if the code point [c] is white space. */
    @Rego4kVolatile fun isGoSpace(c: Int) = c == ' '.code || c in 0x09..0x0d || c == 0x85 || c == 0xA0 || Character.isSpaceChar(c)

    /**
     * The result of `format_int`: [n] in [base], rounded toward zero. If the text of [n] is an integer, the result is
     * exact. If not, OPA reads [n] as a `big.Float` with a 64-bit mantissa, so it rounds a large number.
     *
     * ```rego
     * format_int(12345678901234567890123, 10)     # "12345678901234567890123"
     * format_int(12345678901234567890123.9, 10)   # "12345678901234567889920"
     * ```
     */
    @Rego4kVolatile fun formatInt(n: Num, base: Int): String {
        val exact = if (n.text.matches(INTEGER_TEXT)) n.value else GoFloat.toDecimalExact(GoFloat.of(n.value))
        return exact.setScale(0, java.math.RoundingMode.DOWN).toBigInteger().toString(base)
    }

    /** The text of an integer that Go's `big.Int.SetString` reads in base 10. */
    private val INTEGER_TEXT = Regex("[+-]?[0-9]+")

    /**
     * Like Go's `strings.NewReplacer` with the generic algorithm. At each position, the matching pattern with
     * the highest priority wins. The earliest pattern has the highest priority.
     * As in Go, the algorithm works on the bytes. Thus an empty pattern inserts its replacement before each byte,
     * also inside a character of more than one byte.
     */
    @Rego4kVolatile fun goReplace(s: Str, pairs: List<Pair<Str, Str>>, meter: BudgetMeter): Str {
        val src = s.bytes()
        val patterns = pairs.map { (old, new) -> old.bytes() to new.bytes() }
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        var prevMatchEmpty = false
        while (i <= src.size) {
            val match = patterns.firstOrNull { (old, _) -> !(old.isEmpty() && prevMatchEmpty) && src.startsWith(old, i) }
            prevMatchEmpty = match != null && match.first.isEmpty()
            if (match != null) {
                meter.spend(match.second.size.toLong())
                out.write(match.second)
                i += match.first.size
            } else {
                if (i == src.size) break
                out.write(src[i].toInt())
                i++
            }
        }
        return Str(out.toByteArray())
    }

    /** The number of the occurrences of [sub] in [text] that do not overlap. [sub] is not empty. */
    private fun occurrences(text: String, sub: String): Long {
        var n = 0L
        var i = text.indexOf(sub)
        while (i >= 0) {
            n++
            i = text.indexOf(sub, i + sub.length)
        }
        return n
    }

    private fun ByteArray.startsWith(prefix: ByteArray, at: Int) =
        at + prefix.size <= size && prefix.indices.all { this[at + it] == prefix[it] }

    val all = listOf(
        Builtin.Pure("concat", Type.function("delimiter" to ScalarType.STRING, "collection" to Type.anyOf(Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), result = "output" to ScalarType.STRING), description = "Joins a set or array of strings with a delimiter.") { args ->
            val separator = args.strValue(0)
            Str.join(strColl(args, 1), separator)
        },
        Builtin.Pure("contains", Type.function("haystack" to ScalarType.STRING, "needle" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Returns `true` if the search string is included in the base string") { args ->
            val s = args.strValue(0); val sub = args.strValue(1)
            withBytes(listOf(s, sub)) { Bool(text(s).contains(text(sub))) }
        },
        Builtin.Pure("startswith", Type.function("search" to ScalarType.STRING, "base" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Returns true if the search string begins with the base string.") { args ->
            val s = args.strValue(0); val prefix = args.strValue(1)
            withBytes(listOf(s, prefix)) { Bool(text(s).startsWith(text(prefix))) }
        },
        Builtin.Pure("endswith", Type.function("search" to ScalarType.STRING, "base" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Returns true if the search string ends with the base string.") { args ->
            val s = args.strValue(0); val suffix = args.strValue(1)
            withBytes(listOf(s, suffix)) { Bool(text(s).endsWith(text(suffix))) }
        },
        Builtin.Pure("lower", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns the input string but with all characters in lower-case.") { args -> Str(args.str(0).mapCodePoints(Character::toLowerCase)) },
        Builtin.Pure("upper", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns the input string but with all characters in upper-case.") { args -> Str(args.str(0).mapCodePoints(Character::toUpperCase)) },
        Builtin.Pure("indexof", Type.function("haystack" to ScalarType.STRING, "needle" to ScalarType.STRING, result = "output" to ScalarType.NUMBER), description = "Returns the index of a substring contained inside a string.") { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            Num(codePointIndexOf(s, sub))
        },
        Builtin.Pure("indexof_n", Type.function("haystack" to ScalarType.STRING, "needle" to ScalarType.STRING, result = "output" to Type.arrayOf(ScalarType.NUMBER)), description = "Returns a list of all the indexes of a substring contained inside a string.") { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            val out = ArrayList<Value>()
            var i = codePointIndexOf(s, sub)
            while (i >= 0) { out += Num(i); i = codePointIndexOf(s, sub, i + 1) }
            Arr(out)
        },
        Builtin.Pure("replace", Type.function("x" to ScalarType.STRING, "old" to ScalarType.STRING, "new" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Replace replaces all instances of a sub-string.") { args ->
            val s = args.strValue(0); val old = args.strValue(1); val new = args.strValue(2)
            if (old.value.isEmpty()) goReplace(s, listOf(old to new), meter)
            else withBytes(listOf(s, old, new)) {
                meter.spend(occurrences(text(s), text(old)) * new.value.length.toLong())
                str(text(s).replace(text(old), text(new)))
            }
        },
        Builtin.Pure("strings.replace_n", Type.function("patterns" to Type.objectOf(ScalarType.STRING, ScalarType.STRING), "value" to ScalarType.STRING, result = "output" to ScalarType.STRING),
            description = "Replaces a string from a list of old, new string pairs.\n" +
                "Replacements are performed in the order they appear in the target string, without overlapping matches.\n" +
                "The old string comparisons are done in argument order.",
        ) { args ->
            val patterns = args.obj(0)
            val s = args.strValue(1)
            val pairs = patterns.entries.map { (k, v) ->
                (k as? Str ?: throw OperandTypeException("operand 1 non-string key found in pattern object")) to
                    (v as? Str ?: throw OperandTypeException("operand 1 non-string value found in pattern object"))
            }
            goReplace(s, pairs, meter)
        },
        Builtin.Pure("split", Type.function("x" to ScalarType.STRING, "delimiter" to ScalarType.STRING, result = "ys" to Type.arrayOf(ScalarType.STRING)), description = "Split returns an array containing elements of the input string split on a delimiter.") { args ->
            Arr(split(args.strValue(0), args.strValue(1)))
        },
        Builtin.Pure("substring", Type.function("value" to ScalarType.STRING, "offset" to ScalarType.NUMBER, "length" to ScalarType.NUMBER, result = "output" to ScalarType.STRING), description = "Returns the  portion of a string for a given `offset` and a `length`.  If `length < 0`, `output` is the remainder of the string.") { args ->
            val str = args.strValue(0)
            val s = str.value.cps()
            val start = args.int(1)
            val len = args.int(2)
            if (start < 0) throw BuiltinException("negative offset")
            // OPA gives the operand itself, with its bytes. Else it gives the text of the runes.
            if (start == 0L && len >= s.size) str
            else if (start >= s.size) Str("")
            else if (len < 0) Str(s.str(start.toInt()))
            else Str(s.str(start.toInt(), (start + minOf(len, s.size - start)).toInt()))
        },
        Builtin.Pure("trim", Type.function("value" to ScalarType.STRING, "cutset" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Returns `value` with all leading or trailing instances of the `cutset` characters removed.") { args -> trim(args.strValue(0), args.strValue(1), left = true, right = true) },
        Builtin.Pure("trim_left", Type.function("value" to ScalarType.STRING, "cutset" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Returns `value` with all leading instances of the `cutset` characters removed.") { args -> trim(args.strValue(0), args.strValue(1), left = true, right = false) },
        Builtin.Pure("trim_right", Type.function("value" to ScalarType.STRING, "cutset" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Returns `value` with all trailing instances of the `cutset` characters removed.") { args -> trim(args.strValue(0), args.strValue(1), left = false, right = true) },
        Builtin.Pure("trim_prefix", Type.function("value" to ScalarType.STRING, "prefix" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Returns `value` without the prefix. If `value` doesn't start with `prefix`, it is returned unchanged.") { args ->
            val s = args.strValue(0); val prefix = args.strValue(1)
            withBytes(listOf(s, prefix)) { str(text(s).removePrefix(text(prefix))) }
        },
        Builtin.Pure("trim_suffix", Type.function("value" to ScalarType.STRING, "suffix" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Returns `value` without the suffix. If `value` doesn't end with `suffix`, it is returned unchanged.") { args ->
            val s = args.strValue(0); val suffix = args.strValue(1)
            withBytes(listOf(s, suffix)) { str(text(s).removeSuffix(text(suffix))) }
        },
        Builtin.Pure("trim_space", Type.function("value" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Return the given string with all leading and trailing white space removed.") { args ->
            val s = args.strValue(0)
            val c = s.value.cps()
            var i = 0; var j = c.size
            while (i < j && isGoSpace(c[i])) i++
            while (j > i && isGoSpace(c[j - 1])) j--
            s.runeRange(i, j)
        },
        Builtin.Pure("strings.reverse", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Reverses a given string.") { args -> Str.join(args.strValue(0).runes().reversed()) },
        Builtin.Pure("strings.count", Type.function("search" to ScalarType.STRING, "substring" to ScalarType.STRING, result = "output" to ScalarType.NUMBER), description = "Returns the number of non-overlapping instances of a substring in a string.") { args ->
            val s = args.strValue(0); val sub = args.strValue(1)
            if (sub.value.isEmpty()) Num(s.value.codePointCount(0, s.value.length) + 1)
            else withBytes(listOf(s, sub)) { Num(occurrences(text(s), text(sub))) }
        },
        Builtin.Pure("strings.any_prefix_match", Type.function("search" to Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), "base" to Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), result = "result" to ScalarType.BOOLEAN), description = "Returns true if any of the search strings begins with any of the base strings.") { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            withBytes(ss + ps) { Bool(ss.any { s -> ps.any { text(s).startsWith(text(it)) } }) }
        },
        Builtin.Pure("strings.any_suffix_match", Type.function("search" to Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), "base" to Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), result = "result" to ScalarType.BOOLEAN), description = "Returns true if any of the search strings ends with any of the base strings.") { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            withBytes(ss + ps) { Bool(ss.any { s -> ps.any { text(s).endsWith(text(it)) } }) }
        },
        Builtin.Pure("format_int", Type.function("number" to ScalarType.NUMBER, "base" to ScalarType.NUMBER, result = "output" to ScalarType.STRING), description = "Returns the string representation of the number in the given base after rounding it down to an integer value.") { args ->
            val n = args.num(0)
            // OPA compares the text of the base, so `2.0` is not a base.
            val base = when (args.num(1).text) { "2" -> 2; "8" -> 8; "10" -> 10; "16" -> 16
                else -> throw OperandTypeException("operand 2 must be one of {2, 8, 10, 16}") }
            Str(formatInt(n, base))
        },
        Builtin.Pure("sprintf", Type.function("format" to ScalarType.STRING, "values" to Type.arrayOf(Type.ANY), result = "output" to ScalarType.STRING), description = "Returns the given string, formatted.") { args ->
            val fmt = args.strValue(0)
            val list = args.arr(1).items
            GoFmt.sprintf(fmt, list.map { GoFmt.arg(it) }, meter)
        },
        Builtin.Pure("strings.split_n", Type.function("x" to ScalarType.STRING, "delimiter" to ScalarType.STRING, "n" to ScalarType.NUMBER, result = "ys" to Type.arrayOf(ScalarType.STRING)), description = "Returns an array of at most `n` parts of `x` split on `delimiter`. If `n` is positive, returns the first `n` parts. If `n` is negative, returns the last `abs(n)` parts. If `n` is zero, returns an empty array. If `abs(n)` exceeds the number of parts, all parts are returned.") { args ->
            val parts = split(args.strValue(0), args.strValue(1))
            val n = args.int(2)
            val sel = when {
                n == 0L -> emptyList()
                n > 0 -> parts.take(minOf(n, parts.size.toLong()).toInt())
                else -> parts.drop(maxOf(parts.size + n, 0L).toInt())
            }
            Arr(sel)
        },
        Builtin.Pure("strings.render_template", Type.function("value" to ScalarType.STRING, "vars" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "result" to ScalarType.STRING),
            description = "Renders a templated string with given template variables injected. For a given templated string and key/value mapping, values will be injected into the template where they are referenced by key.\n" +
                "\tFor examples of templating syntax, see https://pkg.go.dev/text/template",
        ) { args ->
            val template = args.strValue(0)
            // OPA's `ast.As` writes the Rego text of the variables and reads the text as JSON. Thus a set, a key that is
            // not a string, and a string that Rego text writes with `\x`, for example "\u0001", give a JSON error.
            val variables = try { JsonReader.parseFirst(RegoText.format(args.obj(1))) as Obj } catch (e: JsonReader.JsonError) { throw BuiltinException(e.message!!) }
            try { GoTemplate.render(template, variables) } catch (e: GoTemplate.TemplateError) { throw BuiltinException(e.message ?: "template error") }
        },
    )
}
