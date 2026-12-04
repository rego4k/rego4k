package rego4k.stdlib.go

import rego4k.values.*
import rego4k.stdlib.codepoints.textRange
import rego4k.optins.Rego4kVolatile

/**
 * A subset of Go's `text/template`. It is sufficient for `strings.render_template`. As in Go, the text between the
 * actions keeps its bytes, and an action reads the text of the template.
 */
@Rego4kVolatile object GoTemplate {
    private sealed interface Node
    private data class Text(val s: Str) : Node
    private data class Action(val pipe: String) : Node
    /** A `range` action. [at] is the position of its [pipe] in the template, for an error. */
    private data class Range(val vars: List<String>, val pipe: String, val at: String, val body: List<Node>, val elseBody: List<Node>) : Node
    private data class If(val pipe: String, val body: List<Node>, val elseBody: List<Node>, val with: Boolean) : Node

    class TemplateError(msg: String) : Exception(msg)

    /** A part of a template: an action, or a text with its bytes. [offset] is the index of the [text] in the template. */
    private class Token(val isAction: Boolean, val text: Str, val offset: Int)

    private fun tokenize(template: Str): List<Token> {
        val t = template.value
        val out = ArrayList<Token>()
        var i = 0
        while (i < t.length) {
            val open = t.indexOf("{{", i)
            if (open < 0) { out += Token(false, template.textRange(i, t.length), i); break }
            var text = t.substring(i, open)
            val close = t.indexOf("}}", open)
            if (close < 0) throw TemplateError("unclosed action")
            var inner = t.substring(open + 2, close)
            if (inner.startsWith("-")) { text = text.trimEnd(); inner = inner.substring(1) }
            var after = close + 2
            if (inner.endsWith("-")) { inner = inner.dropLast(1); while (after < t.length && t[after].isWhitespace()) after++ }
            if (text.isNotEmpty()) out += Token(false, template.textRange(i, i + text.length), i)
            val unmarked = t.substring(open + 2, close).removePrefix("-")
            val start = close - unmarked.length + (unmarked.length - unmarked.trimStart().length)
            if (!inner.trim().startsWith("/*")) out += Token(true, Str(inner.trim()), start)
            i = after
        }
        return out
    }

    private fun parseNodes(template: String, toks: List<Token>, pos: IntArray, stop: Set<String>): Pair<List<Node>, String?> {
        val out = ArrayList<Node>()
        while (pos[0] < toks.size) {
            val token = toks[pos[0]++]
            if (!token.isAction) { out += Text(token.text); continue }
            val s = token.text.value
            val word = s.substringBefore(' ')
            when {
                word in stop -> return out to s
                word == "range" -> {
                    var rest = s.removePrefix("range").trim()
                    var vars = emptyList<String>()
                    if (rest.contains(":=")) { vars = rest.substringBefore(":=").split(',').map { it.trim() }; rest = rest.substringAfter(":=").trim() }
                    val at = position(template, token.offset + s.lastIndexOf(rest))
                    val (body, end) = parseNodes(template, toks, pos, setOf("end", "else"))
                    val elseBody = if (end == "else") parseNodes(template, toks, pos, setOf("end")).first else emptyList()
                    out += Range(vars, rest, at, body, elseBody)
                }
                word == "if" || word == "with" -> {
                    val (body, end) = parseNodes(template, toks, pos, setOf("end", "else"))
                    val elseBody = if (end == "else") parseNodes(template, toks, pos, setOf("end")).first else emptyList()
                    out += If(s.removePrefix(word).trim(), body, elseBody, word == "with")
                }
                else -> out += Action(s)
            }
        }
        return out to null
    }

    /** The position of the index [offset] in [template] as Go's errors give it: the line, and the bytes before it in its line. */
    private fun position(template: String, offset: Int): String {
        val lineStart = template.lastIndexOf('\n', offset - 1) + 1
        val line = 1 + template.substring(0, offset).count { it == '\n' }
        return "$line:${template.substring(lineStart, offset).toByteArray(Charsets.UTF_8).size}"
    }

    private object Missing

    private fun truthy(v: Any?): Boolean = when (v) {
        null, Missing, Null, Bool.FALSE -> false
        is Num -> v.value.signum() != 0
        is Str -> v.value.isNotEmpty()
        is Arr -> v.size > 0
        is Obj -> v.size > 0
        is SetV -> v.size > 0
        else -> true
    }

    /**
     * The text of [v]. Go reads a JSON null as a nil interface. An action that gives a nil interface has no valid
     * value, so Go writes "<no value>", and OPA writes "<undefined>" instead. A nil in a composite is "<nil>".
     */
    private fun show(v: Any?): String = when (v) {
        null, Missing -> "<undefined>"
        is Str -> v.value
        is Num -> v.toString()
        is Bool -> v.value.toString()
        is Null -> "<nil>"
        is Arr -> v.items.joinToString(" ", "[", "]") { show(it) }
        is SetV -> v.joinToString(" ", "[", "]") { show(it) }
        is Obj -> v.entries.joinToString(" ", "map[", "]") { show(it.key) + ":" + show(it.value) }
        else -> v.toString()
    }

    private class Scope(val dot: Any?, val vars: Map<String, Any?>)

    private fun evalPipe(p: String, sc: Scope): Any? {
        val parts = p.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return sc.dot
        if (parts.size > 1) {
            val args = parts.drop(1).map { evalOperand(it, sc) }
            return when (parts[0]) {
                "len" -> (args[0] as? Value)?.let { v -> when (v) { is Arr -> Num(v.size); is Obj -> Num(v.size); is Str -> Num(v.value.length); is SetV -> Num(v.size); else -> null } }
                "index" -> args.drop(1).fold(args[0]) { acc, k -> (acc as? Value)?.let { a -> (k as? Value)?.let { a.index(it) } } ?: Missing }
                "eq" -> Bool(args[0] == args[1]); "ne" -> Bool(args[0] != args[1])
                "not" -> Bool(!truthy(args[0]))
                "and" -> args.firstOrNull { !truthy(it) } ?: args.last()
                "or" -> args.firstOrNull { truthy(it) } ?: args.last()
                "print" -> Str(args.joinToString(" ") { show(it) })
                else -> throw TemplateError("function \"${parts[0]}\" not defined")
            }
        }
        return evalOperand(parts[0], sc)
    }

    private fun evalOperand(s: String, sc: Scope): Any? {
        if (s.startsWith("\"")) return Str(s.trim('"'))
        s.toBigDecimalOrNull()?.let { return Num(it) }
        if (s == "true") return Bool.TRUE
        if (s == "false") return Bool.FALSE
        var cur: Any?
        val fields: List<String>
        if (s.startsWith("$")) {
            val name = s.substringBefore('.')
            cur = if (name in sc.vars) sc.vars[name] else throw TemplateError("undefined variable \"$name\"")
            fields = s.substring(name.length).split('.').filter { it.isNotEmpty() }
        } else if (s.startsWith(".")) {
            cur = sc.dot
            fields = s.split('.').filter { it.isNotEmpty() }
        } else throw TemplateError("function \"$s\" not defined")
        for (f in fields) cur = (cur as? Obj)?.get(f) ?: Missing
        return cur
    }

    private fun exec(nodes: List<Node>, sc: Scope, sb: MutableList<Str>) {
        for (n in nodes) when (n) {
            is Text -> sb += n.s
            is Action -> {
                if (n.pipe.contains(":=")) continue
                sb += Str(evalPipe(n.pipe, sc).let { v -> if (v is Null) show(null) else show(v) })
            }
            is If -> {
                val v = evalPipe(n.pipe, sc)
                if (truthy(v)) exec(n.body, if (n.with) Scope(v, sc.vars) else sc, sb) else exec(n.elseBody, sc, sb)
            }
            is Range -> {
                val v = evalPipe(n.pipe, sc)
                val items: List<Pair<Value, Value>> = when (v) {
                    is Arr -> v.items.mapIndexed { i, x -> Num(i) as Value to x }
                    is SetV -> v.mapIndexed { i, x -> Num(i) as Value to x }
                    is Obj -> v.entries.map { it.key to it.value }
                    // As in Go, a missing value or null is a range over nothing, and a scalar is an error.
                    is Str, is Num, is Bool -> throw TemplateError("template: template:${n.at}: executing \"template\" at <${n.pipe}>: range can't iterate over ${show(v)}")
                    else -> emptyList()
                }
                if (items.isEmpty()) exec(n.elseBody, sc, sb)
                for ((k, x) in items) {
                    val vars = HashMap(sc.vars)
                    when (n.vars.size) {
                        1 -> vars[n.vars[0]] = x
                        2 -> { vars[n.vars[0]] = k; vars[n.vars[1]] = x }
                    }
                    exec(n.body, Scope(x, vars), sb)
                }
            }
        }
    }

    fun render(template: Str, data: Obj): Str {
        val toks = tokenize(template)
        val (nodes, _) = parseNodes(template.value, toks, intArrayOf(0), emptySet())
        val out = ArrayList<Str>()
        exec(nodes, Scope(data, mapOf("$" to data)), out)
        return Str.join(out)
    }

}
