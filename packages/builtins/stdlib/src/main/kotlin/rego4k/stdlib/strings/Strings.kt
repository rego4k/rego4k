package rego4k.stdlib.strings

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.codepoints.cps
import rego4k.stdlib.codepoints.mapCodePoints
import rego4k.stdlib.codepoints.str
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoTemplate
import rego4k.stdlib.go.goString

/** The string builtins, for example `concat`, `split`, `sprintf` and `strings.*`. */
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
     * As in Go, the algorithm works on the UTF-8 bytes. Thus an empty pattern inserts its replacement before each
     * byte, and a character of more than one byte becomes one U+FFFD for each byte.
     */
    private fun goReplace(s: String, pairs: List<Pair<String, String>>): String {
        val src = s.toByteArray()
        val patterns = pairs.map { (old, new) -> old.toByteArray() to new.toByteArray() }
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        var prevMatchEmpty = false
        while (i <= src.size) {
            val match = patterns.firstOrNull { (old, _) -> !(old.isEmpty() && prevMatchEmpty) && src.startsWith(old, i) }
            prevMatchEmpty = match != null && match.first.isEmpty()
            if (match != null) {
                out.write(match.second)
                i += match.first.size
            } else {
                if (i == src.size) break
                out.write(src[i].toInt())
                i++
            }
        }
        return goString(out.toByteArray())
    }

    private fun ByteArray.startsWith(prefix: ByteArray, at: Int) =
        at + prefix.size <= size && prefix.indices.all { this[at + it] == prefix[it] }

    val all = listOf(
        Builtin("concat", Type.function(ScalarType.STRING, Type.anyOf(Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), result = ScalarType.STRING)) { args -> Str(strColl(args, 1).joinToString(args.str(0))) },
        Builtin("contains", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args -> Bool(args.str(0).contains(args.str(1))) },
        Builtin("startswith", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args -> Bool(args.str(0).startsWith(args.str(1))) },
        Builtin("endswith", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args -> Bool(args.str(0).endsWith(args.str(1))) },
        Builtin("lower", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0).mapCodePoints(Character::toLowerCase)) },
        Builtin("upper", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0).mapCodePoints(Character::toUpperCase)) },
        Builtin("indexof", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.NUMBER)) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            Num(indexOfCp(s, sub))
        },
        Builtin("indexof_n", Type.function(ScalarType.STRING, ScalarType.STRING, result = Type.arrayOf(ScalarType.NUMBER))) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            val out = ArrayList<Value>()
            var i = indexOfCp(s, sub)
            while (i >= 0) { out += Num(i); i = indexOfCp(s, sub, i + 1) }
            Arr(out)
        },
        Builtin("replace", Type.function(ScalarType.STRING, ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args ->
            val old = args.str(1)
            Str(if (old.isEmpty()) goReplace(args.str(0), listOf(old to args.str(2))) else args.str(0).replace(old, args.str(2)))
        },
        Builtin("strings.replace_n", Type.function(Type.objectOf(ScalarType.STRING, ScalarType.STRING), ScalarType.STRING, result = ScalarType.STRING)) { args ->
            val patterns = args.obj(0)
            val s = args.str(1)
            val pairs = patterns.entries.map { (k, v) ->
                ((k as? Str)?.value ?: throw OperandTypeException("operand 1 non-string key found in pattern object")) to
                    ((v as? Str)?.value ?: throw OperandTypeException("operand 1 non-string value found in pattern object"))
            }
            Str(goReplace(s, pairs))
        },
        Builtin("split", Type.function(ScalarType.STRING, ScalarType.STRING, result = Type.arrayOf(ScalarType.STRING))) { args ->
            val s = args.str(0); val d = args.str(1)
            if (d.isEmpty()) Arr(s.cps().map { Str(String(Character.toChars(it))) })
            else Arr(s.split(d).map { Str(it) })
        },
        Builtin("substring", Type.function(ScalarType.STRING, ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.STRING)) { args ->
            val s = args.str(0).cps()
            val start = args.int(1)
            val len = args.int(2)
            if (start < 0) throw BuiltinException("negative offset")
            if (start >= s.size) Str("")
            else if (len < 0) Str(s.str(start.toInt()))
            else Str(s.str(start.toInt(), (start + minOf(len, s.size - start)).toInt()))
        },
        Builtin("trim", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(trimRightCut(trimLeftCut(args.str(0), args.str(1)), args.str(1))) },
        Builtin("trim_left", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(trimLeftCut(args.str(0), args.str(1))) },
        Builtin("trim_right", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(trimRightCut(args.str(0), args.str(1))) },
        Builtin("trim_prefix", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0).removePrefix(args.str(1))) },
        Builtin("trim_suffix", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0).removeSuffix(args.str(1))) },
        Builtin("trim_space", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args ->
            val c = args.str(0).cps()
            var i = 0; var j = c.size
            while (i < j && isGoSpace(c[i])) i++
            while (j > i && isGoSpace(c[j - 1])) j--
            Str(c.str(i, j))
        },
        Builtin("strings.reverse", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0).cps().reversedArray().str()) },
        Builtin("strings.count", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.NUMBER)) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) Num(s.codePointCount(0, s.length) + 1)
            else { var n = 0; var i = s.indexOf(sub); while (i >= 0) { n++; i = s.indexOf(sub, i + sub.length) }; Num(n) }
        },
        Builtin("strings.any_prefix_match", Type.function(Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), result = ScalarType.BOOLEAN)) { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            Bool(ss.any { s -> ps.any { s.startsWith(it) } })
        },
        Builtin("strings.any_suffix_match", Type.function(Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING)), result = ScalarType.BOOLEAN)) { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            Bool(ss.any { s -> ps.any { s.endsWith(it) } })
        },
        Builtin("format_int", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.STRING)) { args ->
            val n = args.num(0)
            // OPA compares the text of the base, so `2.0` is not a base.
            val base = when (args.num(1).text) { "2" -> 2; "8" -> 8; "10" -> 10; "16" -> 16
                else -> throw OperandTypeException("operand 2 must be one of {2, 8, 10, 16}") }
            Str(formatInt(n, base))
        },
        Builtin("sprintf", Type.function(ScalarType.STRING, Type.arrayOf(Type.ANY), result = ScalarType.STRING)) { args ->
            val fmt = args.str(0)
            val list = args.arr(1).items
            Str(GoFmt.sprintf(fmt, list.map { GoFmt.arg(it) }))
        },
        Builtin("strings.split_n", Type.function(ScalarType.STRING, ScalarType.STRING, ScalarType.NUMBER, result = Type.arrayOf(ScalarType.STRING))) { args ->
            val s = args.str(0)
            val d = args.str(1)
            val n = args.int(2)
            val parts = if (d.isEmpty()) s.cps().map { String(Character.toChars(it)) } else s.split(d)
            val sel = when {
                n == 0L -> emptyList()
                n > 0 -> parts.take(minOf(n, parts.size.toLong()).toInt())
                else -> parts.drop(maxOf(parts.size + n, 0L).toInt())
            }
            Arr(sel.map { Str(it) })
        },
        Builtin("strings.render_template", Type.function(ScalarType.STRING, Type.objectOf(ScalarType.STRING, Type.ANY), result = ScalarType.STRING)) { args ->
            try { Str(GoTemplate.render(args.str(0), args.obj(1))) } catch (e: GoTemplate.TemplateError) { throw BuiltinException(e.message ?: "template error") }
        },
    )
}
