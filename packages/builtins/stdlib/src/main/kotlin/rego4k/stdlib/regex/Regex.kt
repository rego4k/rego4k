package rego4k.stdlib.regex

import rego4k.types.Type
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import rego4k.builtins.*
import rego4k.values.*

/** The `regex.*` builtins. They accept RE2 syntax, as OPA does. [GlobsMatch] has `regex.globs_match`. */
internal object Regex {
    private val cache = ConcurrentHashMap<String, Pattern>()

    /** Translates RE2 syntax to `java.util.regex` syntax where the two are different. */
    fun compile(re: String): Pattern = cache.getOrPut(re) {
        try {
            Pattern.compile(translate(re))
        } catch (e: PatternSyntaxException) {
            throw BuiltinException("error parsing regexp: ${e.description}: `$re`")
        }
    }

    private fun translate(re: String): String = re.replace("(?P<", "(?<")

    private fun findAll(p: Pattern, s: String, n: Int): List<java.util.regex.MatchResult> {
        val m = p.matcher(s)
        val out = ArrayList<java.util.regex.MatchResult>()
        while ((n < 0 || out.size < n) && m.find()) {
            out += m.toMatchResult()
            if (m.end() == m.start()) { if (m.end() >= s.length) break; m.region(m.end() + 1, s.length) }
        }
        return out
    }

    /** Converts a Go replacement template (`$1`, `${name}`) to the Java form. */
    private fun goReplacement(p: Pattern, repl: String, m: java.util.regex.MatchResult): String {
        val sb = StringBuilder()
        var i = 0
        while (i < repl.length) {
            val c = repl[i]
            if (c != '$') { sb.append(c); i++; continue }
            i++
            if (i < repl.length && repl[i] == '$') { sb.append('$'); i++; continue }
            val name: String
            if (i < repl.length && repl[i] == '{') {
                val end = repl.indexOf('}', i)
                if (end < 0) { sb.append('$'); continue }
                name = repl.substring(i + 1, end); i = end + 1
            } else {
                val s = i
                while (i < repl.length && (repl[i].isLetterOrDigit() || repl[i] == '_')) i++
                name = repl.substring(s, i)
                if (name.isEmpty()) { sb.append('$'); continue }
            }
            val g = name.toIntOrNull()
            val text = if (g != null) (if (g <= m.groupCount()) m.group(g) else null)
            else try { (m as java.util.regex.Matcher).group(name) } catch (e: Exception) { namedGroup(p, m, name) }
            sb.append(text ?: "")
        }
        return sb.toString()
    }

    private fun namedGroup(p: Pattern, m: java.util.regex.MatchResult, name: String): String? {
        val idx = p.namedGroups()[name] ?: return null
        return m.group(idx)
    }

    val all = listOf(
        Builtin("regex.match", Type.function(Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args -> Bool(compile(args.str(0)).matcher(args.str(1)).find()) },
        Builtin("regex.is_valid", Type.function(Type.STRING, result = Type.BOOLEAN)) { args ->
            val s = args[0] as? Str ?: return@Builtin Bool.FALSE
            Bool(try { compile(s.value); true } catch (e: BuiltinException) { false })
        },
        Builtin("regex.split", Type.function(Type.STRING, Type.STRING, result = Type.arrayOf(Type.STRING))) { args ->
            val p = compile(args.str(0))
            val s = args.str(1)
            Arr(p.split(s, -1).map { Str(it) })
        },
        Builtin("regex.find_n", Type.function(Type.STRING, Type.STRING, Type.NUMBER, result = Type.arrayOf(Type.STRING))) { args ->
            val p = compile(args.str(0))
            Arr(findAll(p, args.str(1), args.int(2)).map { Str(it.group()) })
        },
        Builtin("regex.find_all_string_submatch_n", Type.function(Type.STRING, Type.STRING, Type.NUMBER, result = Type.arrayOf(Type.arrayOf(Type.STRING)))) { args ->
            val p = compile(args.str(0))
            Arr(findAll(p, args.str(1), args.int(2)).map { m -> Arr((0..m.groupCount()).map { Str(m.group(it) ?: "") }) })
        },
        Builtin("regex.replace", Type.function(Type.STRING, Type.STRING, Type.STRING, result = Type.STRING)) { args ->
            val s = args.str(0)
            val p = compile(args.str(1))
            val repl = args.str(2)
            val m = p.matcher(s)
            val sb = StringBuilder()
            var last = 0
            while (m.find()) {
                sb.append(s, last, m.start())
                sb.append(goReplacement(p, repl, m))
                last = m.end()
                if (m.end() == m.start()) {
                    if (m.end() < s.length) sb.append(s[m.end()])
                    last = m.end() + 1
                    if (last > s.length) break
                    m.region(last, s.length)
                }
            }
            if (last <= s.length) sb.append(s, minOf(last, s.length), s.length)
            Str(sb.toString())
        },
        Builtin("regex.template_match", Type.function(Type.STRING, Type.STRING, Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args ->
            val template = args.str(0)
            val value = args.str(1)
            val open = args.str(2)
            val close = args.str(3)
            if (open.length != 1 || close.length != 1) throw BuiltinException("delimiters must be a single character")
            // Build a regex from the template. Quote the literal text, and use the delimited parts as regexes.
            val sb = StringBuilder("^")
            var i = 0
            while (i < template.length) {
                val s = template.indexOf(open, i)
                if (s < 0) { sb.append(Pattern.quote(template.substring(i))); break }
                sb.append(Pattern.quote(template.substring(i, s)))
                var depth = 0
                var j = s
                while (j < template.length) {
                    if (template[j] == open[0]) depth++
                    else if (template[j] == close[0]) { depth--; if (depth == 0) break }
                    j++
                }
                if (j >= template.length) throw BuiltinException("unbalanced braces in template")
                sb.append("(").append(translate(template.substring(s + 1, j))).append(")")
                i = j + 1
            }
            sb.append("$")
            Bool(Pattern.compile(sb.toString()).matcher(value).matches())
        },
    ) + GlobsMatch.all
}
