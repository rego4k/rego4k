package rego4k.stdlib.go

import java.math.BigInteger
import java.util.Arrays
import rego4k.budgets.BudgetMeter
import rego4k.encodings.JsonWriter
import rego4k.values.*
import rego4k.stdlib.codepoints.textRange
import rego4k.optins.Rego4kVolatile

/**
 * A port of Go's `fmt.Sprintf` (`print.go` and `format.go`) for the argument types of the OPA `sprintf` builtin:
 * `int64`, `*big.Int`, `float64` and `string`.
 *
 * For `%p` and `%w` of a `*big.Int`, Go writes the address or the fields of the struct. This port writes a bad verb,
 * for example `%!p(*big.Int=99999999999999999999)`. The address changes on each run, and the fields are internal to Go.
 */
@Rego4kVolatile object GoFmt {
    /** An argument of `sprintf`, with the Go type that OPA gives it. */
    sealed class Arg(val goType: String)
    class Int64(val v: Long) : Arg("int64")
    class BigInt(val v: BigInteger) : Arg("*big.Int")
    class Float64(val v: Double) : Arg("float64")
    class GoStr(val v: Str) : Arg("string")

    /**
     * Converts an argument as OPA does, from the text of a number. A text with `.`, `e` or `E` is a float64. Another
     * text is an int64 or, if it is too big, a `*big.Int`. If Go cannot read the text as that type, the argument is
     * the text, for example `1e400` or `0x1p-2` (from `to_number`).
     * A composite is its Rego text.
     */
    fun arg(v: Value): Arg = when (v) {
        is Num -> numberArg(v.text)
        is Str -> GoStr(v)
        else -> GoStr(Str(RegoText.format(v)))
    }

    private fun numberArg(text: String): Arg =
        if (text.any { it == '.' || it == 'e' || it == 'E' }) {
            try { Float64(GoStrconv.parseFloat(text)) } catch (e: GoStrconv.NumError) { GoStr(Str(text)) }
        } else text.removePrefix("+").toBigIntegerOrNull()?.let(::integerArg) ?: GoStr(Str(text))

    private fun integerArg(i: BigInteger): Arg = if (i.bitLength() < 64) Int64(i.toLong()) else BigInt(i)

    /**
     * The result can hold bytes that are not UTF-8, because `%s` and `%v` write the bytes of a string argument, and
     * the text of [format] keeps its bytes. After each verb, the [meter] spends a step for each character that the
     * verb wrote. Go limits a width and a precision to 1e6, but a format can have many verbs.
     */
    fun sprintf(format: Str, args: List<Arg>, meter: BudgetMeter): Str = Printer(args, meter).apply { printf(format) }.result()

    /** Go's `strconv.Quote`. */
    fun goQuote(s: String): String = GoStrconv.quote(s)

    /**
     * The text of `fmt.Sprintf("%q", x)`, where `x` is the Go value of [v] that OPA's `ast.JSON` gives: a string for a
     * string, a `json.Number` for a number, a slice for an array or a set, and a map for an object. For example `"1"`
     * for the number 1, `%!q(bool=true)` for `true`, `%!q(<nil>)` for null, and `[<nil>]` for `[null]`. Go writes the
     * keys of a map in the order of their bytes, for example `map["B":"3" "[1]":"2" "a":"1"]`.
     */
    fun quoteValue(v: Value): String = quoteValue(v, nested = false)

    private fun quoteValue(v: Value, nested: Boolean): String = when (v) {
        is Str -> GoStrconv.quote(v.value)
        is Num -> GoStrconv.quote(v.text)
        is Bool -> "%!q(bool=${v.value})"
        is Null -> if (nested) "<nil>" else "%!q(<nil>)"
        is Arr -> v.items.joinToString(" ", "[", "]") { quoteValue(it, nested = true) }
        is SetV -> v.joinToString(" ", "[", "]") { quoteValue(it, nested = true) }
        is Obj -> v.entries.map { (k, x) -> mapKey(k) to x }.sortedWith { a, b -> Arrays.compareUnsigned(a.first, b.first) }
            .joinToString(" ", "map[", "]") { (k, x) -> "${GoStrconv.quote(k)}:${quoteValue(x, nested = true)}" }
    }

    /** The UTF-8 bytes of the key of a Go map for the object key [k]: the string, or the JSON text of a key that is not a string. */
    private fun mapKey(k: Value): ByteArray = (k as? Str)?.bytes() ?: JsonWriter.write(k).toString().toByteArray()

    /** The state of one call: Go's `pp` and its `fmt`. */
    private class Printer(private val args: List<Arg>, private val meter: BudgetMeter) {
        private val buf = StringBuilder()

        /** The output before [buf]. It is not empty only after a string argument whose bytes are not UTF-8. */
        private val bytes = java.io.ByteArrayOutputStream()
        private var widPresent = false
        private var precPresent = false
        private var minus = false
        private var plus = false
        private var sharp = false
        private var space = false
        private var zero = false
        private var plusV = false
        private var sharpV = false
        private var wid = 0
        private var prec = 0
        private var reordered = false
        private var goodArgNum = true

        fun result(): Str = if (bytes.size() == 0) Str(buf.toString()) else Str(bytes.toByteArray() + buf.toString().toByteArray())

        /** Appends the bytes of [s]. If they are not UTF-8, [buf] moves to [bytes] first. */
        private fun append(s: Str) {
            if (s.isValidUtf8) {
                buf.append(s.value)
                return
            }
            bytes.writeBytes(buf.toString().toByteArray())
            buf.setLength(0)
            bytes.writeBytes(s.bytes())
        }

        private fun clearFlags() {
            widPresent = false; precPresent = false; minus = false; plus = false; sharp = false
            space = false; zero = false; plusV = false; sharpV = false; wid = 0; prec = 0
        }

        /**
         * Go's `doPrintf`. It reads the text of [formatStr]: a byte that is not UTF-8 is U+FFFD there, as Go reads a
         * verb. The text between the verbs keeps its bytes.
         */
        fun printf(formatStr: Str) {
            val format = formatStr.value
            val end = format.length
            var argNum = 0
            var afterIndex: Boolean
            var i = 0
            while (i < end) {
                goodArgNum = true
                val lasti = i
                while (i < end && format[i] != '%') i++
                if (i > lasti) if (formatStr.isValidUtf8) buf.append(format, lasti, i) else append(formatStr.textRange(lasti, i))
                if (i >= end) break
                i++
                clearFlags()
                flags@ while (i < end) {
                    when (format[i]) {
                        '#' -> sharp = true
                        '0' -> zero = true
                        '+' -> plus = true
                        '-' -> minus = true
                        ' ' -> space = true
                        else -> break@flags
                    }
                    i++
                }
                argNumber(argNum, format, i).let { (n, ni, found) -> argNum = n; i = ni; afterIndex = found }
                if (i < end && format[i] == '*') {
                    i++
                    intFromArg(argNum).let { (num, isInt, n) -> wid = num; widPresent = isInt; argNum = n }
                    if (!widPresent) buf.append("%!(BADWIDTH)")
                    if (wid < 0) {
                        wid = -wid
                        minus = true
                        zero = false
                    }
                    afterIndex = false
                } else {
                    parseNum(format, i, end).let { (num, isNum, ni) -> wid = num; widPresent = isNum; i = ni }
                    if (afterIndex && widPresent) goodArgNum = false
                }
                if (i + 1 < end && format[i] == '.') {
                    i++
                    if (afterIndex) goodArgNum = false
                    argNumber(argNum, format, i).let { (n, ni, found) -> argNum = n; i = ni; afterIndex = found }
                    if (i < end && format[i] == '*') {
                        i++
                        intFromArg(argNum).let { (num, isInt, n) -> prec = num; precPresent = isInt; argNum = n }
                        if (prec < 0) {
                            prec = 0
                            precPresent = false
                        }
                        if (!precPresent) buf.append("%!(BADPREC)")
                        afterIndex = false
                    } else {
                        parseNum(format, i, end).let { (num, isNum, ni) -> prec = num; precPresent = isNum; i = ni }
                        if (!precPresent) {
                            prec = 0
                            precPresent = true
                        }
                    }
                }
                if (!afterIndex) argNumber(argNum, format, i).let { (n, ni, _) -> argNum = n; i = ni }
                if (i >= end) {
                    buf.append("%!(NOVERB)")
                    break
                }
                val verb = format.codePointAt(i)
                i += Character.charCount(verb)
                when {
                    verb == '%'.code -> buf.append('%')
                    !goodArgNum -> buf.append("%!").appendCodePoint(verb).append("(BADINDEX)")
                    argNum >= args.size -> buf.append("%!").appendCodePoint(verb).append("(MISSING)")
                    else -> {
                        if (verb == 'v'.code || verb == 'w'.code) {
                            sharpV = sharp
                            sharp = false
                            plusV = plus
                            plus = false
                        }
                        val before = buf.length + bytes.size()
                        printArg(args[argNum], verb)
                        meter.spend((buf.length + bytes.size() - before).toLong())
                        argNum++
                    }
                }
            }
            if (!reordered && argNum < args.size) {
                clearFlags()
                buf.append("%!(EXTRA ")
                args.drop(argNum).forEachIndexed { k, arg ->
                    if (k > 0) buf.append(", ")
                    buf.append(arg.goType).append('=')
                    printArg(arg, 'v'.code)
                }
                buf.append(')')
            }
        }

        /** Go's `parsenum`. A number of more than 1e6 is not a number, and it ends the format. */
        private fun parseNum(s: String, start: Int, end: Int): Triple<Int, Boolean, Int> {
            if (start >= end) return Triple(0, false, end)
            var num = 0
            var isNum = false
            var i = start
            while (i < end && s[i] in '0'..'9') {
                if (num > 1_000_000) return Triple(0, false, end)
                num = num * 10 + (s[i] - '0')
                isNum = true
                i++
            }
            return Triple(num, isNum, i)
        }

        /** Go's `argNumber`: an explicit argument index `[n]`. */
        private fun argNumber(argNum: Int, format: String, i: Int): Triple<Int, Int, Boolean> {
            if (format.length <= i || format[i] != '[') return Triple(argNum, i, false)
            reordered = true
            val (index, width, ok) = parseArgNumber(format.substring(i))
            if (ok && index in args.indices) return Triple(index, i + width, true)
            goodArgNum = false
            return Triple(argNum, i + width, ok)
        }

        private fun parseArgNumber(format: String): Triple<Int, Int, Boolean> {
            if (format.length < 3) return Triple(0, 1, false)
            for (i in 1 until format.length) if (format[i] == ']') {
                val (width, ok, newi) = parseNum(format, 1, i)
                if (!ok || newi != i) return Triple(0, i + 1, false)
                return Triple(width - 1, i + 1, true)
            }
            return Triple(0, 1, false)
        }

        /** Go's `intFromArg`: the width or the precision from an argument, for `*`. */
        private fun intFromArg(argNum: Int): Triple<Int, Boolean, Int> {
            if (argNum >= args.size) return Triple(0, false, argNum)
            val arg = args[argNum]
            if (arg !is Int64 || arg.v > 1_000_000 || arg.v < -1_000_000) return Triple(0, false, argNum + 1)
            return Triple(arg.v.toInt(), true, argNum + 1)
        }

        /** Go's `printArg`. */
        private fun printArg(arg: Arg, verb: Int) {
            if (verb == 'T'.code) return fmtS(Str(arg.goType))
            if (verb == 'p'.code || (verb == 'w'.code && arg is BigInt)) return badVerb(arg, verb)
            when (arg) {
                is Int64 -> printInteger(arg, verb)
                is BigInt -> printBigInt(arg.v, verb)
                is Float64 -> printFloat(arg, verb)
                is GoStr -> printString(arg, verb)
            }
        }

        private fun badVerb(arg: Arg, verb: Int) {
            buf.append("%!").appendCodePoint(verb).append('(').append(arg.goType).append('=')
            printArg(arg, 'v'.code)
            buf.append(')')
        }

        private fun printInteger(arg: Int64, verb: Int) {
            val v = arg.v
            when (verb.toChar()) {
                'v', 'd' -> fmtInteger(v, 10, verb)
                'b' -> fmtInteger(v, 2, verb)
                'o', 'O' -> fmtInteger(v, 8, verb)
                'x', 'X' -> fmtInteger(v, 16, verb)
                'c' -> pad(String(Character.toChars(rune(v))))
                'q' -> pad(GoStrconv.quoteRune(rune(v), asciiOnly = plus))
                'U' -> fmtUnicode(v)
                else -> badVerb(arg, verb)
            }
        }

        /** The rune of an int64 for `%c` and `%q`. As in Go, a value that is not a valid rune gives U+FFFD. */
        private fun rune(v: Long): Int = if (v in 0..0x10FFFF && GoStrconv.isValidRune(v.toInt())) v.toInt() else 0xFFFD

        private fun printFloat(arg: Float64, verb: Int) {
            when (verb.toChar()) {
                'v' -> fmtFloat(arg.v, 'g', -1)
                'b', 'g', 'G', 'x', 'X' -> fmtFloat(arg.v, verb.toChar(), -1)
                'f', 'e', 'E' -> fmtFloat(arg.v, verb.toChar(), 6)
                'F' -> fmtFloat(arg.v, 'f', 6)
                else -> badVerb(arg, verb)
            }
        }

        private fun printString(arg: GoStr, verb: Int) {
            when (verb.toChar()) {
                'v' -> if (sharpV) fmtQ(arg.v) else fmtS(arg.v)
                's' -> fmtS(arg.v)
                'x', 'X' -> fmtSx(arg.v, upper = verb == 'X'.code)
                'q' -> fmtQ(arg.v)
                else -> badVerb(arg, verb)
            }
        }

        /** Go's `big.Int.Format`. It writes each verb, also a verb that it does not know. */
        private fun printBigInt(x: BigInteger, verb: Int) {
            val base = when (verb.toChar()) {
                'b' -> 2
                'o', 'O' -> 8
                'd', 's', 'v' -> 10
                'x', 'X' -> 16
                else -> {
                    buf.append("%!").appendCodePoint(verb).append("(big.Int=").append(x).append(')')
                    return
                }
            }
            val sign = when {
                x.signum() < 0 -> "-"
                plus || plusV -> "+"
                space -> " "
                else -> ""
            }
            var prefix = if (sharp || sharpV) when (verb.toChar()) {
                'b' -> "0b"
                'o' -> "0"
                'x' -> "0x"
                'X' -> "0X"
                else -> ""
            } else ""
            if (verb == 'O'.code) prefix = "0o"
            val digits = x.abs().toString(base).let { if (verb == 'X'.code) it.uppercase() else it }
            var left = 0
            var zeros = 0
            var right = 0
            if (precPresent) {
                if (digits.length < prec) zeros = prec - digits.length
                else if (digits == "0" && prec == 0) return
            }
            val length = sign.length + prefix.length + zeros + digits.length
            if (widPresent && length < wid) {
                val d = wid - length
                when {
                    minus -> right = d
                    zero && !precPresent -> zeros = d
                    else -> left = d
                }
            }
            buf.append(" ".repeat(left)).append(sign).append(prefix).append("0".repeat(zeros)).append(digits).append(" ".repeat(right))
        }

        /** Go's `fmt.writePadding`. */
        private fun writePadding(n: Int) {
            if (n > 0) buf.append((if (zero && !minus) "0" else " ").repeat(n))
        }

        /** Go's `fmt.pad`. The width counts runes. */
        private fun pad(s: String) = pad(Str(s))

        /** Go's `fmt.pad` of the bytes of [s]. The width counts runes, and each byte that is not UTF-8 is one rune. */
        private fun pad(s: Str) {
            val width = if (widPresent) wid - s.value.codePointCount(0, s.value.length) else 0
            if (!minus) writePadding(width)
            append(s)
            if (minus) writePadding(width)
        }

        private inline fun withoutZero(block: () -> Unit) {
            val oldZero = zero
            zero = false
            block()
            zero = oldZero
        }

        /** Go's `fmt.fmtUnicode`: `U+0041`, and with `#` also the rune: `U+0041 'A'`. */
        private fun fmtUnicode(v: Long) {
            val u = v.toULong()
            val sb = StringBuilder("U+").append(u.toString(16).uppercase().padStart(if (precPresent && prec > 4) prec else 4, '0'))
            if (sharp && u <= 0x10FFFFUL && GoStrconv.isPrint(u.toInt())) sb.append(" '").appendCodePoint(u.toInt()).append('\'')
            withoutZero { pad(sb.toString()) }
        }

        /** Go's `fmt.fmtInteger`. The verb `X` gives upper case digits. */
        private fun fmtInteger(v: Long, base: Int, verb: Int) {
            val upper = verb == 'X'.code
            val negative = v < 0
            val u = if (negative) v.toULong().let { 0UL - it } else v.toULong()
            var precision = 0
            if (precPresent) {
                precision = prec
                if (precision == 0 && u == 0UL) {
                    withoutZero { writePadding(wid) }
                    return
                }
            } else if (zero && !minus && widPresent) {
                precision = wid
                if (negative || plus || space) precision--
            }
            val body = StringBuilder(u.toString(base).let { if (upper) it.uppercase() else it })
            while (body.length < precision) body.insert(0, '0')
            if (sharp) when (base) {
                2 -> body.insert(0, "0b")
                8 -> if (body[0] != '0') body.insert(0, '0')
                16 -> body.insert(0, if (upper) "0X" else "0x")
            }
            if (verb == 'O'.code) body.insert(0, "0o")
            when {
                negative -> body.insert(0, '-')
                plus -> body.insert(0, '+')
                space -> body.insert(0, ' ')
            }
            withoutZero { pad(body.toString()) }
        }

        /** Go's `fmt.truncateString`: at most [prec] runes. Each byte that is not UTF-8 is one rune. */
        private fun truncate(s: Str): Str {
            if (!precPresent) return s
            var runes = 0
            var size = 0 // the number of bytes of the first [prec] runes
            s.forEachRune(
                onRune = { if (runes++ < prec) size += String(Character.toChars(it)).toByteArray().size },
                onInvalidByte = { if (runes++ < prec) size++ },
            )
            return if (runes > prec) Str(s.bytes().copyOf(size)) else s
        }

        private fun fmtS(s: Str) = pad(truncate(s))

        /** Go's `fmt.fmtSbx`: the hex of the bytes. */
        private fun fmtSx(s: Str, upper: Boolean) {
            val digits = if (upper) "0123456789ABCDEF" else "0123456789abcdef"
            val bytes = s.bytes()
            val length = if (precPresent && prec < bytes.size) prec else bytes.size
            var width = 2 * length
            if (width > 0) {
                if (space) {
                    if (sharp) width *= 2
                    width += length - 1
                } else if (sharp) width += 2
            } else {
                if (widPresent) writePadding(wid)
                return
            }
            if (widPresent && wid > width && !minus) writePadding(wid - width)
            val x = if (upper) 'X' else 'x'
            if (sharp) buf.append('0').append(x)
            for (k in 0 until length) {
                if (space && k > 0) {
                    buf.append(' ')
                    if (sharp) buf.append('0').append(x)
                }
                val c = bytes[k].toInt() and 0xFF
                buf.append(digits[c shr 4]).append(digits[c and 0xF])
            }
            if (widPresent && wid > width && minus) writePadding(wid - width)
        }

        /** Go's `fmt.fmtQ`. Go cannot backquote a string whose bytes are not UTF-8. */
        private fun fmtQ(str: Str) {
            val s = truncate(str)
            if (sharp && s.isValidUtf8 && GoStrconv.canBackquote(s.value)) return pad("`${s.value}`")
            pad(if (plus) GoStrconv.quoteToAscii(s.bytes()) else GoStrconv.quote(s.bytes()))
        }

        /** Go's `fmt.fmtFloat`. */
        private fun fmtFloat(v: Double, verb: Char, defaultPrec: Int) {
            val precision = if (precPresent) prec else defaultPrec
            val text = GoStrconv.formatFloat(v, verb, precision)
            var num = StringBuilder(if (text[0] == '-' || text[0] == '+') text else "+$text")
            if (space && num[0] == '+' && !plus) num[0] = ' '
            if (num[1] == 'I' || num[1] == 'N') {
                withoutZero { pad(if (num[1] == 'N' && !space && !plus) num.substring(1) else num.toString()) }
                return
            }
            if (sharp && verb != 'b') num = alternateForm(num, verb, precision)
            if (plus || num[0] != '+') {
                if (zero && !minus && widPresent && wid > num.length) {
                    buf.append(num[0])
                    writePadding(wid - num.length)
                    buf.append(num, 1, num.length)
                    return
                }
                pad(num.toString())
                return
            }
            pad(num.substring(1))
        }

        /** The `#` flag of Go's `fmt.fmtFloat`: always a decimal point, and for `%g` the trailing zeros. */
        private fun alternateForm(num: StringBuilder, verb: Char, precision: Int): StringBuilder {
            var digits = when (verb) {
                'v', 'g', 'G', 'x' -> if (precision == -1) 6 else precision
                else -> 0
            }
            var tail = ""
            var body = num
            var hasDecimalPoint = false
            var sawNonzeroDigit = false
            var k = 1
            while (k < body.length) {
                val c = body[k]
                when {
                    c == '.' -> hasDecimalPoint = true
                    c == 'p' || c == 'P' || ((c == 'e' || c == 'E') && verb != 'x' && verb != 'X') -> {
                        tail = body.substring(k)
                        body = StringBuilder(body.substring(0, k))
                    }
                    else -> {
                        if (c != '0') sawNonzeroDigit = true
                        if (sawNonzeroDigit) digits--
                    }
                }
                k++
            }
            if (!hasDecimalPoint) {
                if (body.length == 2 && body[1] == '0') digits--
                body.append('.')
            }
            while (digits > 0) {
                body.append('0')
                digits--
            }
            return body.append(tail)
        }
    }
}
