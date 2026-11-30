package rego4k.stdlib

import rego4k.builtins.*
import rego4k.values.RegoText
import java.math.BigDecimal
import java.math.BigInteger
import rego4k.values.*

internal fun String.cps(): IntArray = codePoints().toArray()
internal fun IntArray.str(from: Int = 0, to: Int = size) = String(this, from, to - from)

internal object Strings {
    private fun strColl(args: List<Value>, i: Int): List<String> {
        val items: Iterable<Value> = when (val c = args[i]) {
            is Arr -> c.items
            is SetV -> c
            else -> throw typeError(i + 1, c, "set", "array")
        }
        return items.map { (it as? Str)?.value ?: throw OperandTypeException("operand ${i + 1} must be one of {set, array} containing strings but got ${args[i].typeName} containing ${it.typeName}") }
    }

    private fun strOrColl(args: List<Value>, i: Int): List<String> = when (val v = args[i]) {
        is Str -> listOf(v.value)
        is Arr, is SetV -> (if (v is Arr) v.items else (v as SetV).toList()).map {
            (it as? Str)?.value ?: throw OperandTypeException("operand ${i + 1} must be ${v.typeName} of strings but got ${v.typeName} containing ${it.typeName}")
        }
        else -> throw typeError(i + 1, v, "string", "set", "array")
    }

    private fun indexOfCp(s: String, sub: String, fromCp: Int = 0): Int {
        val sc = s.cps()
        val tc = sub.cps()
        outer@ for (i in fromCp..sc.size - tc.size) {
            for (j in tc.indices) if (sc[i + j] != tc[j]) continue@outer
            return i
        }
        return -1
    }

    private fun trimLeftCut(s: String, cut: String): String {
        val set = cut.cps().toSet()
        val c = s.cps()
        var i = 0
        while (i < c.size && c[i] in set) i++
        return c.str(i)
    }

    private fun trimRightCut(s: String, cut: String): String {
        val set = cut.cps().toSet()
        val c = s.cps()
        var j = c.size
        while (j > 0 && c[j - 1] in set) j--
        return c.str(0, j)
    }

    private fun isGoSpace(c: Int) = c == ' '.code || c in 0x09..0x0d || c == 0x85 || c == 0xA0 || Character.isSpaceChar(c)

    fun formatInt(n: Num, base: Int): String {
        val i = n.value.setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
        return i.toString(base)
    }

    /**
     * Like Go's `strings.NewReplacer` with the generic algorithm. At each position, the matching pattern with
     * the highest priority wins. The earliest pattern has the highest priority.
     * An empty pattern inserts its replacement at every position.
     */
    fun goReplace(s: String, pairs: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        var i = 0
        var prevMatchEmpty = false
        while (i <= s.length) {
            var match: Pair<String, String>? = null
            for (p in pairs) {
                if (p.first.isEmpty() && prevMatchEmpty) continue
                if (s.startsWith(p.first, i)) { match = p; break }
            }
            prevMatchEmpty = match != null && match.first.isEmpty()
            if (match != null) {
                sb.append(match.second)
                i += match.first.length
                continue
            }
            if (i == s.length) break
            val cp = s.codePointAt(i)
            sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    val all = listOf(
        Builtin("concat", 2) { args -> Str(strColl(args, 1).joinToString(args.str(0))) },
        Builtin("contains", 2) { args -> Bool(args.str(0).contains(args.str(1))) },
        Builtin("startswith", 2) { args -> Bool(args.str(0).startsWith(args.str(1))) },
        Builtin("endswith", 2) { args -> Bool(args.str(0).endsWith(args.str(1))) },
        Builtin("lower", 1) { args -> Str(args.str(0).lowercase()) },
        Builtin("upper", 1) { args -> Str(args.str(0).uppercase()) },
        Builtin("indexof", 2) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            Num(indexOfCp(s, sub))
        },
        Builtin("indexof_n", 2) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            val out = ArrayList<Value>()
            var i = indexOfCp(s, sub)
            while (i >= 0) { out += Num(i); i = indexOfCp(s, sub, i + 1) }
            Arr(out)
        },
        Builtin("replace", 3) { args -> Str(args.str(0).replace(args.str(1), args.str(2))) },
        Builtin("strings.replace_n", 2) { args ->
            val patterns = args.obj(0)
            val s = args.str(1)
            val pairs = patterns.entries.map { (k, v) ->
                ((k as? Str)?.value ?: throw OperandTypeException("operand 1 non-string key found in pattern object")) to
                    ((v as? Str)?.value ?: throw OperandTypeException("operand 1 non-string value found in pattern object"))
            }
            Str(goReplace(s, pairs))
        },
        Builtin("split", 2) { args ->
            val s = args.str(0); val d = args.str(1)
            if (d.isEmpty()) Arr(s.cps().map { Str(String(Character.toChars(it))) })
            else Arr(s.split(d).map { Str(it) })
        },
        Builtin("substring", 3) { args ->
            val s = args.str(0).cps()
            val start = args.int(1)
            val len = args.int(2)
            if (start < 0) throw BuiltinException("negative offset")
            if (start >= s.size) Str("")
            else if (len < 0) Str(s.str(start))
            else Str(s.str(start, minOf(s.size, start + len)))
        },
        Builtin("trim", 2) { args -> Str(trimRightCut(trimLeftCut(args.str(0), args.str(1)), args.str(1))) },
        Builtin("trim_left", 2) { args -> Str(trimLeftCut(args.str(0), args.str(1))) },
        Builtin("trim_right", 2) { args -> Str(trimRightCut(args.str(0), args.str(1))) },
        Builtin("trim_prefix", 2) { args -> Str(args.str(0).removePrefix(args.str(1))) },
        Builtin("trim_suffix", 2) { args -> Str(args.str(0).removeSuffix(args.str(1))) },
        Builtin("trim_space", 1) { args ->
            val c = args.str(0).cps()
            var i = 0; var j = c.size
            while (i < j && isGoSpace(c[i])) i++
            while (j > i && isGoSpace(c[j - 1])) j--
            Str(c.str(i, j))
        },
        Builtin("strings.reverse", 1) { args -> Str(args.str(0).cps().reversedArray().str()) },
        Builtin("strings.count", 2) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) Num(s.codePointCount(0, s.length) + 1)
            else { var n = 0; var i = s.indexOf(sub); while (i >= 0) { n++; i = s.indexOf(sub, i + sub.length) }; Num(n) }
        },
        Builtin("strings.any_prefix_match", 2) { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            Bool(ss.any { s -> ps.any { s.startsWith(it) } })
        },
        Builtin("strings.any_suffix_match", 2) { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            Bool(ss.any { s -> ps.any { s.endsWith(it) } })
        },
        Builtin("format_int", 2) { args ->
            val n = args.num(0)
            val base = args.num(1).toIntOrNull()
            if (base !in setOf(2, 8, 10, 16)) throw OperandTypeException("operand 2 must be one of {2, 8, 10, 16}")
            Str(formatInt(n, base!!))
        },
        Builtin("sprintf", 2) { args ->
            val fmt = args.str(0)
            val list = args.arr(1).items
            Str(GoFmt.sprintf(fmt, list.map { GoFmt.arg(it) }))
        },
    )
}

/** A subset of Go's `fmt.Sprintf`. It uses arguments that it converts in the same way as the OPA `sprintf` builtin. */
internal object GoFmt {
    sealed interface Arg
    data class IntArg(val v: BigInteger) : Arg
    data class FloatArg(val v: Double) : Arg
    data class StrArg(val v: String) : Arg

    /** Converts an argument as OPA does. First it tries an integer from the literal text, then a float. If a number is too big for a float64, it passes the number as text. */
    fun arg(v: Value): Arg = when (v) {
        is Num -> {
            val text = v.text
            if (text != null && text.none { it == '.' || it == 'e' || it == 'E' }) IntArg(java.math.BigInteger(text))
            else if (text == null && v.isInteger) IntArg(v.value.toBigIntegerExact())
            else {
                val d = v.value.toDouble()
                if (d.isInfinite()) StrArg(text ?: v.toString()) else FloatArg(d)
            }
        }
        is Str -> StrArg(v.value)
        else -> StrArg(RegoText.format(v))
    }

    private fun typeName(a: Arg) = when (a) {
        is IntArg -> if (a.v.bitLength() < 64) "int" else "*big.Int"
        is FloatArg -> "float64"
        is StrArg -> "string"
    }

    fun sprintf(fmt: String, args: List<Arg>): String {
        val sb = StringBuilder()
        var argi = 0
        var i = 0
        while (i < fmt.length) {
            val c = fmt[i]
            if (c != '%') { sb.append(c); i++; continue }
            i++
            if (i >= fmt.length) { sb.append("%!(NOVERB)"); break }
            var minus = false; var plus = false; var sharp = false; var zero = false; var space = false
            while (i < fmt.length) {
                when (fmt[i]) {
                    '-' -> minus = true; '+' -> plus = true; '#' -> sharp = true; '0' -> zero = true; ' ' -> space = true
                    else -> break
                }
                i++
            }
            var width = -1
            if (i < fmt.length && fmt[i] == '*') { width = (args.getOrNull(argi++) as? IntArg)?.v?.toInt() ?: 0; i++ }
            else { val s = i; while (i < fmt.length && fmt[i].isDigit()) i++; if (i > s) width = fmt.substring(s, i).toInt() }
            var prec = -1
            if (i < fmt.length && fmt[i] == '.') {
                i++
                if (i < fmt.length && fmt[i] == '*') { prec = (args.getOrNull(argi++) as? IntArg)?.v?.toInt() ?: 0; i++ }
                else { val s = i; while (i < fmt.length && fmt[i].isDigit()) i++; prec = if (i > s) fmt.substring(s, i).toInt() else 0 }
            }
            if (i >= fmt.length) { sb.append("%!(NOVERB)"); break }
            val verb = fmt[i++]
            if (verb == '%') { sb.append('%'); continue }
            if (argi >= args.size) { sb.append("%!").append(verb).append("(MISSING)"); continue }
            val a = args[argi++]
            val body: String = when (a) {
                is IntArg -> when (verb) {
                    'd', 'v' -> signed(a.v.toString(), a.v.signum() < 0, plus, space)
                    's' -> if (a.v.bitLength() >= 64) a.v.toString() else "%!s(int=${a.v})"
                    'b' -> signed(a.v.abs().toString(2), a.v.signum() < 0, plus, space)
                    'o' -> signed((if (sharp) "0" else "") + a.v.abs().toString(8), a.v.signum() < 0, plus, space)
                    'O' -> signed("0o" + a.v.abs().toString(8), a.v.signum() < 0, plus, space)
                    'x' -> signed((if (sharp) "0x" else "") + a.v.abs().toString(16), a.v.signum() < 0, plus, space)
                    'X' -> signed((if (sharp) "0X" else "") + a.v.abs().toString(16).uppercase(), a.v.signum() < 0, plus, space)
                    'c' -> String(Character.toChars(a.v.toInt()))
                    'q' -> "'" + String(Character.toChars(a.v.toInt())) + "'"
                    'e', 'E', 'f', 'F', 'g', 'G' -> formatFloat(a.v.toDouble(), verb, prec, plus, space, sharp)
                    else -> "%!$verb(${typeName(a)}=${a.v})"
                }
                is FloatArg -> when (verb) {
                    'v' -> formatFloat(a.v, 'g', prec, plus, space, sharp = false) // `%#v` is the Go-syntax format, not the `#` flag.
                    'e', 'E', 'f', 'F', 'g', 'G' -> formatFloat(a.v, verb, prec, plus, space, sharp)
                    else -> "%!$verb(float64=${formatFloat(a.v, 'g', -1, false, false, false)})"
                }
                is StrArg -> when (verb) {
                    's', 'v' -> if (prec >= 0) a.v.cps().let { it.str(0, minOf(prec, it.size)) } else a.v
                    'q' -> goQuote(a.v)
                    'x', 'X' -> a.v.toByteArray(Charsets.UTF_8).let { b -> if (prec >= 0 && prec < b.size) b.copyOf(prec) else b }
                        .joinToString("") { if (verb == 'x') "%02x".format(it) else "%02X".format(it) }
                    else -> "%!$verb(string=${a.v})"
                }
            }
            if (width > 0 && body.codePointCount(0, body.length) < width) {
                val pad = width - body.codePointCount(0, body.length)
                if (minus) sb.append(body).append(" ".repeat(pad))
                else if (zero && a !is StrArg && (body.firstOrNull()?.let { it == '-' || it == '+' } == true)) {
                    sb.append(body[0]).append("0".repeat(pad)).append(body.substring(1))
                } else if (zero) sb.append("0".repeat(pad)).append(body)
                else sb.append(" ".repeat(pad)).append(body)
            } else sb.append(body)
        }
        if (argi < args.size) {
            sb.append("%!(EXTRA ")
            sb.append(args.subList(argi, args.size).joinToString(", ") { a ->
                typeName(a) + "=" + when (a) { is IntArg -> a.v.toString(); is FloatArg -> formatFloat(a.v, 'g', -1, false, false, false); is StrArg -> a.v }
            })
            sb.append(")")
        }
        return sb.toString()
    }

    private fun signed(digits: String, neg: Boolean, plus: Boolean, space: Boolean): String {
        val d = digits.removePrefix("-")
        return when {
            neg -> "-$d"
            plus -> "+$d"
            space -> " $d"
            else -> d
        }
    }

    fun goQuote(s: String): String {
        val sb = StringBuilder("\"")
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            when (cp) {
                '"'.code -> sb.append("\\\""); '\\'.code -> sb.append("\\\\")
                '\n'.code -> sb.append("\\n"); '\t'.code -> sb.append("\\t"); '\r'.code -> sb.append("\\r")
                7 -> sb.append("\\a"); 8 -> sb.append("\\b"); 12 -> sb.append("\\f"); 11 -> sb.append("\\v")
                else -> if (cp < 0x20 || cp == 0x7f) sb.append("\\x%02x".format(cp)) else sb.appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }
        return sb.append('"').toString()
    }

    /** Like Go's `strconv.FormatFloat` for a float64, with the given verb and precision. A precision of -1 gives the shortest form. */
    fun formatFloat(v: Double, verb: Char, prec: Int, plus: Boolean, space: Boolean, sharp: Boolean): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) (if (plus) "+Inf" else "Inf") else "-Inf"
        val neg = v < 0 || (v == 0.0 && 1.0 / v < 0)
        val abs = Math.abs(v)
        val bd: BigDecimal = if (prec < 0) BigDecimal(abs.toString()) else BigDecimal(abs)
        val body = when (verb) {
            'f', 'F' -> BigDecimal(abs).setScale(if (prec < 0) 6 else prec, java.math.RoundingMode.HALF_EVEN).toPlainString()
            'e', 'E' -> expForm(BigDecimal(abs), if (prec < 0) 6 else prec, verb == 'E')
            else -> { // g
                val shortest = prec < 0
                val digits: BigDecimal = if (shortest) bd.stripTrailingZerosSafe() else bd.round(java.math.MathContext(if (prec == 0) 1 else prec, java.math.RoundingMode.HALF_EVEN)).stripTrailingZerosSafe()
                val exp = if (digits.signum() == 0) 0 else digits.precision() - digits.scale() - 1
                val nd = if (digits.signum() == 0) 1 else digits.precision()
                var eprec = if (shortest) 6 else if (prec == 0) 1 else prec
                if (!shortest && eprec > nd && nd >= exp + 1) eprec = nd
                if (exp < -4 || exp >= eprec) expForm(digits, -1, verb == 'G') else digits.toPlainString()
            }
        }
        val shown = if (sharp) alternateForm(body, verb, prec) else body
        return when {
            neg -> "-$shown"
            plus -> "+$shown"
            space -> " $shown"
            else -> shown
        }
    }

    /**
     * Go's `#` flag for floats (`fmt.fmtFloat`). Always show a decimal point. For `%g` and `%G`,
     * pad with zeros to the precision and do not remove trailing zeros. If the precision is not set, it is 6.
     */
    private fun alternateForm(body: String, verb: Char, prec: Int): String {
        val e = body.indexOfFirst { it == 'e' || it == 'E' }
        val num = StringBuilder(if (e < 0) body else body.substring(0, e))
        val tail = if (e < 0) "" else body.substring(e)
        var digits = if (verb == 'g' || verb == 'G') (if (prec < 0) 6 else prec) else 0
        var sawNonzero = false
        for (c in num) if (c != '.') {
            if (c != '0') sawNonzero = true
            if (sawNonzero) digits--
        }
        if ('.' !in num) {
            if (num.toString() == "0") digits-- // A lone leading zero counts one time.
            num.append('.')
        }
        repeat(maxOf(digits, 0)) { num.append('0') }
        return num.append(tail).toString()
    }

    private fun BigDecimal.stripTrailingZerosSafe() = if (signum() == 0) BigDecimal.ZERO else stripTrailingZeros()

    private fun expForm(bd: BigDecimal, prec: Int, upper: Boolean): String {
        if (bd.signum() == 0) {
            val m = if (prec > 0) "0." + "0".repeat(prec) else "0"
            return m + (if (upper) "E+00" else "e+00")
        }
        val d = if (prec < 0) bd.stripTrailingZerosSafe() else bd.round(java.math.MathContext(prec + 1, java.math.RoundingMode.HALF_EVEN))
        val exp = d.precision() - d.scale() - 1
        val unscaled = d.unscaledValue().abs().toString()
        val digits = if (prec < 0) unscaled.trimEnd('0').ifEmpty { "0" } else unscaled.padEnd(prec + 1, '0').substring(0, prec + 1)
        val mant = if (digits.length > 1) digits[0] + "." + digits.substring(1) else digits
        val es = (if (exp < 0) "-" else "+") + Math.abs(exp).toString().padStart(2, '0')
        return mant + (if (upper) "E" else "e") + es
    }
}
