package rego4k.stdlib.strings

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.codepoints.cps
import rego4k.stdlib.codepoints.str
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoTemplate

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
        Builtin("concat", Type.function(Type.STRING, Type.anyOf(Type.arrayOf(Type.STRING), Type.setOf(Type.STRING)), result = Type.STRING)) { args -> Str(strColl(args, 1).joinToString(args.str(0))) },
        Builtin("contains", Type.function(Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args -> Bool(args.str(0).contains(args.str(1))) },
        Builtin("startswith", Type.function(Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args -> Bool(args.str(0).startsWith(args.str(1))) },
        Builtin("endswith", Type.function(Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args -> Bool(args.str(0).endsWith(args.str(1))) },
        Builtin("lower", Type.function(Type.STRING, result = Type.STRING)) { args -> Str(args.str(0).lowercase()) },
        Builtin("upper", Type.function(Type.STRING, result = Type.STRING)) { args -> Str(args.str(0).uppercase()) },
        Builtin("indexof", Type.function(Type.STRING, Type.STRING, result = Type.NUMBER)) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            Num(indexOfCp(s, sub))
        },
        Builtin("indexof_n", Type.function(Type.STRING, Type.STRING, result = Type.arrayOf(Type.NUMBER))) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) throw BuiltinException("empty search character")
            val out = ArrayList<Value>()
            var i = indexOfCp(s, sub)
            while (i >= 0) { out += Num(i); i = indexOfCp(s, sub, i + 1) }
            Arr(out)
        },
        Builtin("replace", Type.function(Type.STRING, Type.STRING, Type.STRING, result = Type.STRING)) { args -> Str(args.str(0).replace(args.str(1), args.str(2))) },
        Builtin("strings.replace_n", Type.function(Type.objectOf(Type.STRING, Type.STRING), Type.STRING, result = Type.STRING)) { args ->
            val patterns = args.obj(0)
            val s = args.str(1)
            val pairs = patterns.entries.map { (k, v) ->
                ((k as? Str)?.value ?: throw OperandTypeException("operand 1 non-string key found in pattern object")) to
                    ((v as? Str)?.value ?: throw OperandTypeException("operand 1 non-string value found in pattern object"))
            }
            Str(goReplace(s, pairs))
        },
        Builtin("split", Type.function(Type.STRING, Type.STRING, result = Type.arrayOf(Type.STRING))) { args ->
            val s = args.str(0); val d = args.str(1)
            if (d.isEmpty()) Arr(s.cps().map { Str(String(Character.toChars(it))) })
            else Arr(s.split(d).map { Str(it) })
        },
        Builtin("substring", Type.function(Type.STRING, Type.NUMBER, Type.NUMBER, result = Type.STRING)) { args ->
            val s = args.str(0).cps()
            val start = args.int(1)
            val len = args.int(2)
            if (start < 0) throw BuiltinException("negative offset")
            if (start >= s.size) Str("")
            else if (len < 0) Str(s.str(start))
            else Str(s.str(start, minOf(s.size, start + len)))
        },
        Builtin("trim", Type.function(Type.STRING, Type.STRING, result = Type.STRING)) { args -> Str(trimRightCut(trimLeftCut(args.str(0), args.str(1)), args.str(1))) },
        Builtin("trim_left", Type.function(Type.STRING, Type.STRING, result = Type.STRING)) { args -> Str(trimLeftCut(args.str(0), args.str(1))) },
        Builtin("trim_right", Type.function(Type.STRING, Type.STRING, result = Type.STRING)) { args -> Str(trimRightCut(args.str(0), args.str(1))) },
        Builtin("trim_prefix", Type.function(Type.STRING, Type.STRING, result = Type.STRING)) { args -> Str(args.str(0).removePrefix(args.str(1))) },
        Builtin("trim_suffix", Type.function(Type.STRING, Type.STRING, result = Type.STRING)) { args -> Str(args.str(0).removeSuffix(args.str(1))) },
        Builtin("trim_space", Type.function(Type.STRING, result = Type.STRING)) { args ->
            val c = args.str(0).cps()
            var i = 0; var j = c.size
            while (i < j && isGoSpace(c[i])) i++
            while (j > i && isGoSpace(c[j - 1])) j--
            Str(c.str(i, j))
        },
        Builtin("strings.reverse", Type.function(Type.STRING, result = Type.STRING)) { args -> Str(args.str(0).cps().reversedArray().str()) },
        Builtin("strings.count", Type.function(Type.STRING, Type.STRING, result = Type.NUMBER)) { args ->
            val s = args.str(0); val sub = args.str(1)
            if (sub.isEmpty()) Num(s.codePointCount(0, s.length) + 1)
            else { var n = 0; var i = s.indexOf(sub); while (i >= 0) { n++; i = s.indexOf(sub, i + sub.length) }; Num(n) }
        },
        Builtin("strings.any_prefix_match", Type.function(Type.anyOf(Type.STRING, Type.arrayOf(Type.STRING), Type.setOf(Type.STRING)), Type.anyOf(Type.STRING, Type.arrayOf(Type.STRING), Type.setOf(Type.STRING)), result = Type.BOOLEAN)) { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            Bool(ss.any { s -> ps.any { s.startsWith(it) } })
        },
        Builtin("strings.any_suffix_match", Type.function(Type.anyOf(Type.STRING, Type.arrayOf(Type.STRING), Type.setOf(Type.STRING)), Type.anyOf(Type.STRING, Type.arrayOf(Type.STRING), Type.setOf(Type.STRING)), result = Type.BOOLEAN)) { args ->
            val ss = strOrColl(args, 0); val ps = strOrColl(args, 1)
            Bool(ss.any { s -> ps.any { s.endsWith(it) } })
        },
        Builtin("format_int", Type.function(Type.NUMBER, Type.NUMBER, result = Type.STRING)) { args ->
            val n = args.num(0)
            val base = args.num(1).toIntOrNull()
            if (base !in setOf(2, 8, 10, 16)) throw OperandTypeException("operand 2 must be one of {2, 8, 10, 16}")
            Str(formatInt(n, base!!))
        },
        Builtin("sprintf", Type.function(Type.STRING, Type.arrayOf(Type.ANY), result = Type.STRING)) { args ->
            val fmt = args.str(0)
            val list = args.arr(1).items
            Str(GoFmt.sprintf(fmt, list.map { GoFmt.arg(it) }))
        },
        Builtin("strings.split_n", Type.function(Type.STRING, Type.STRING, Type.NUMBER, result = Type.arrayOf(Type.STRING))) { args ->
            val s = args.str(0)
            val d = args.str(1)
            val n = args.int(2)
            val parts = if (d.isEmpty()) s.cps().map { String(Character.toChars(it)) } else s.split(d)
            val sel = when {
                n == 0 -> emptyList()
                n > 0 -> parts.take(n)
                else -> parts.takeLast(-n)
            }
            Arr(sel.map { Str(it) })
        },
        Builtin("strings.render_template", Type.function(Type.STRING, Type.objectOf(Type.STRING, Type.ANY), result = Type.STRING)) { args ->
            try { Str(GoTemplate.render(args.str(0), args.obj(1))) } catch (e: GoTemplate.TemplateError) { throw BuiltinException(e.message ?: "template error") }
        },
    )
}
