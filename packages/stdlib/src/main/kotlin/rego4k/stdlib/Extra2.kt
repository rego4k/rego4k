package rego4k.stdlib

import rego4k.builtins.*
import rego4k.encodings.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import rego4k.values.*

/** `http.send`, with `java.net.http`. It supports the common request options. It accepts the caching options but ignores them. */
internal object HttpSend {
    private val allowed = setOf(
        "method", "url", "body", "raw_body", "headers", "enable_redirect", "force_json_decode", "force_yaml_decode",
        "tls_use_system_certs", "tls_ca_cert", "tls_ca_cert_file", "tls_ca_cert_env_variable", "tls_client_cert",
        "tls_client_cert_file", "tls_client_cert_env_variable", "tls_client_key", "tls_client_key_file",
        "tls_client_key_env_variable", "tls_insecure_skip_verify", "tls_server_name", "timeout", "cache", "force_cache",
        "force_cache_duration_seconds", "raise_error", "caching_mode", "max_retry_attempts", "cache_ignored_headers",
    )

    private fun quoted(names: Collection<String>) = names.sorted().joinToString(", ", "{", "}") { "\"$it\"" }

    val all = listOf(
        Builtin("http.send", 1) { args ->
            val req = args.obj(0)
            val keys = req.keys.map { (it as? Str)?.value ?: it.toString() }
            val invalid = keys.filter { it !in allowed }
            if (invalid.isNotEmpty()) throw OperandTypeException("invalid request parameters(s): ${quoted(invalid)}")
            val missing = listOf("method", "url").filter { it !in keys }
            if (missing.isNotEmpty()) throw OperandTypeException("missing required request parameters(s): ${quoted(missing)}")
            val raiseError = (req["raise_error"] as? Bool)?.value ?: true
            try {
                val method = ((req["method"] as? Str)?.value ?: throw OperandTypeException("method must be a string")).uppercase()
                val url = (req["url"] as? Str)?.value ?: throw OperandTypeException("url must be a string")
                val body: String? = (req["raw_body"] as? Str)?.value ?: req["body"]?.let { JsonWriter.write(it).toString() }
                val timeout = (req["timeout"] as? Str)?.value?.let { Duration.ofNanos(GoTime.parseDuration(it).toLong()) }
                    ?: (req["timeout"] as? Num)?.let { Duration.ofNanos(it.value.toLong()) } ?: Duration.ofSeconds(5)
                val client = HttpClient.newBuilder()
                    .followRedirects(if ((req["enable_redirect"] as? Bool)?.value == true) HttpClient.Redirect.NORMAL else HttpClient.Redirect.NEVER)
                    .connectTimeout(timeout).build()
                val rb = HttpRequest.newBuilder(URI(url)).timeout(timeout)
                    .method(method, if (body != null) HttpRequest.BodyPublishers.ofString(body) else HttpRequest.BodyPublishers.noBody())
                (req["headers"] as? Obj)?.entries?.forEach { (k, v) -> rb.header((k as Str).value, (v as? Str)?.value ?: v.toString()) }
                val resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString())
                val raw = resp.body()
                val ctype = resp.headers().firstValue("content-type").orElse("")
                val parsed: Value? = when {
                    ctype.contains("json") || (req["force_json_decode"] as? Bool)?.value == true -> try { JsonReader.parse(raw) } catch (e: Exception) { null }
                    // YAML needs the yaml.unmarshal builtin (rego4k-yaml). Without it, the body is not decoded.
                    (ctype.contains("yaml") || (req["force_yaml_decode"] as? Bool)?.value == true) && "yaml.unmarshal" in builtins ->
                        try { call("yaml.unmarshal", Str(raw)) } catch (e: BuiltinException) { null }
                    else -> null
                }
                Obj(listOf(
                    Str("status") to Str("${resp.statusCode()}"),
                    Str("status_code") to Num(resp.statusCode()),
                    Str("body") to (parsed ?: Null),
                    Str("raw_body") to Str(raw),
                    Str("headers") to Obj(resp.headers().map().map { (k, v) -> Str(k.lowercase()) to Arr(v.map { Str(it) }) }),
                ))
            } catch (e: BuiltinException) {
                throw e
            } catch (e: Exception) {
                if (raiseError) throw BuiltinException(e.message ?: e.javaClass.simpleName)
                Obj(listOf(Str("status_code") to Num(0), Str("error") to Obj.of("code" to Str("eval_http_send_network_error"), "message" to Str(e.message ?: e.javaClass.simpleName))))
            }
        },
    )
}

/**
 * `regex.globs_match`. Returns true if two "glob regexes" can match a common string.
 * A glob regex contains literals, `.` and `[...]` classes. A `*` or a `+` can follow each of these.
 * This builtin follows github.com/yashtewari/glob-intersection.
 */
internal object GlobsMatch {
    private class CharSet(val ranges: List<IntRange>, val negated: Boolean, val any: Boolean = false) {
        fun contains(c: Int) = any || (ranges.any { c in it } != negated)
        fun intersects(o: CharSet): Boolean {
            if (any) return o.nonEmpty()
            if (o.any) return nonEmpty()
            // The candidate points are the range bounds of both sets, 0 and max.
            val points = (ranges + o.ranges).flatMap { listOf(it.first, it.last, it.first - 1, it.last + 1) } + listOf(0, 0x10FFFF)
            return points.filter { it in 0..0x10FFFF }.any { contains(it) && o.contains(it) }
        }
        fun nonEmpty() = any || !negated && ranges.isNotEmpty() || negated
    }

    private class Token(val set: CharSet, val star: Boolean)

    private fun invalid(input: String, pos: Int, msg: String): Nothing =
        throw BuiltinException("input:$input, pos:$pos, $msg: the input provided is invalid")

    private fun parse(p: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        val cps = p.cps()
        while (i < cps.size) {
            val c = cps[i]
            val set: CharSet = when (c) {
                '.'.code -> { i++; CharSet(emptyList(), false, any = true) }
                '['.code -> {
                    var j = i + 1
                    var neg = false
                    if (j < cps.size && cps[j] == '^'.code) { neg = true; j++ }
                    val ranges = ArrayList<IntRange>()
                    while (j < cps.size && cps[j] != ']'.code) {
                        var a = cps[j]
                        if (a == '\\'.code && j + 1 < cps.size) { j++; a = cps[j] }
                        if (j + 2 < cps.size && cps[j + 1] == '-'.code && cps[j + 2] != ']'.code) {
                            var bch = cps[j + 2]; var k = j + 2
                            if (bch == '\\'.code && k + 1 < cps.size) { k++; bch = cps[k] }
                            ranges += a..bch; j = k + 1
                        } else { ranges += a..a; j++ }
                    }
                    if (j >= cps.size) invalid(p, cps.size, "set-open '[' with no closing ']'")
                    i = j + 1
                    CharSet(ranges, neg)
                }
                ']'.code -> invalid(p, i + 1, "set-close ']' with no preceding '['")
                '*'.code, '+'.code -> invalid(p, i + 1, "flag '${c.toChar()}' with no preceding character")
                '\\'.code -> {
                    if (i + 1 >= cps.size) invalid(p, i + 1, "escape '\\' at end of input")
                    val ch = cps[i + 1]; i += 2; CharSet(listOf(ch..ch), false)
                }
                else -> { i++; CharSet(listOf(c..c), false) }
            }
            if (i < cps.size && cps[i] == '*'.code) { out += Token(set, true); i++ }
            else if (i < cps.size && cps[i] == '+'.code) { out += Token(set, false); out += Token(set, true); i++ }
            else out += Token(set, false)
        }
        return out
    }

    /** Reachability in the product automaton. The positions are (i, j), one in each token list. */
    private fun intersect(a: List<Token>, b: List<Token>): Boolean {
        val seen = HashSet<Pair<Int, Int>>()
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack += 0 to 0
        while (stack.isNotEmpty()) {
            val (i, j) = stack.removeLast()
            if (!seen.add(i to j)) continue
            if (i == a.size && j == b.size) return true
            // Epsilon step: skip a starred token.
            if (i < a.size && a[i].star) stack += (i + 1) to j
            if (j < b.size && b[j].star) stack += i to (j + 1)
            if (i < a.size && j < b.size && a[i].set.intersects(b[j].set)) {
                // Consume one char in both lists. A starred token can stay.
                val ni = listOf(i + 1) + if (a[i].star) listOf(i) else emptyList()
                val nj = listOf(j + 1) + if (b[j].star) listOf(j) else emptyList()
                for (x in ni) for (y in nj) stack += x to y
            }
        }
        return false
    }

    val all = listOf(
        Builtin("regex.globs_match", 2) { args -> Bool(intersect(parse(args.str(0)), parse(args.str(1)))) },
    )
}

/** A subset of Go's `text/template`. It is sufficient for `strings.render_template`. */
internal object GoTemplate {
    private sealed interface Node
    private data class Text(val s: String) : Node
    private data class Action(val pipe: String) : Node
    private data class Range(val vars: List<String>, val pipe: String, val body: List<Node>, val elseBody: List<Node>) : Node
    private data class If(val pipe: String, val body: List<Node>, val elseBody: List<Node>, val with: Boolean) : Node

    class TemplateError(msg: String) : Exception(msg)

    private fun tokenize(t: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var i = 0
        while (i < t.length) {
            val open = t.indexOf("{{", i)
            if (open < 0) { out += false to t.substring(i); break }
            var text = t.substring(i, open)
            val close = t.indexOf("}}", open)
            if (close < 0) throw TemplateError("unclosed action")
            var inner = t.substring(open + 2, close)
            if (inner.startsWith("-")) { text = text.trimEnd(); inner = inner.substring(1) }
            var after = close + 2
            if (inner.endsWith("-")) { inner = inner.dropLast(1); while (after < t.length && t[after].isWhitespace()) after++ }
            if (text.isNotEmpty()) out += false to text
            if (!inner.trim().startsWith("/*")) out += true to inner.trim()
            i = after
        }
        return out
    }

    private fun parseNodes(toks: List<Pair<Boolean, String>>, pos: IntArray, stop: Set<String>): Pair<List<Node>, String?> {
        val out = ArrayList<Node>()
        while (pos[0] < toks.size) {
            val (isAction, s) = toks[pos[0]++]
            if (!isAction) { out += Text(s); continue }
            val word = s.substringBefore(' ')
            when {
                word in stop -> return out to s
                word == "range" -> {
                    var rest = s.removePrefix("range").trim()
                    var vars = emptyList<String>()
                    if (rest.contains(":=")) { vars = rest.substringBefore(":=").split(',').map { it.trim() }; rest = rest.substringAfter(":=").trim() }
                    val (body, end) = parseNodes(toks, pos, setOf("end", "else"))
                    val elseBody = if (end == "else") parseNodes(toks, pos, setOf("end")).first else emptyList()
                    out += Range(vars, rest, body, elseBody)
                }
                word == "if" || word == "with" -> {
                    val (body, end) = parseNodes(toks, pos, setOf("end", "else"))
                    val elseBody = if (end == "else") parseNodes(toks, pos, setOf("end")).first else emptyList()
                    out += If(s.removePrefix(word).trim(), body, elseBody, word == "with")
                }
                else -> out += Action(s)
            }
        }
        return out to null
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

    private fun exec(nodes: List<Node>, sc: Scope, sb: StringBuilder) {
        for (n in nodes) when (n) {
            is Text -> sb.append(n.s)
            is Action -> {
                if (n.pipe.contains(":=")) continue
                sb.append(show(evalPipe(n.pipe, sc)))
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

    fun render(template: String, data: Obj): String {
        val toks = tokenize(template)
        val (nodes, _) = parseNodes(toks, intArrayOf(0), emptySet())
        val sb = StringBuilder()
        exec(nodes, Scope(data, mapOf("$" to data)), sb)
        return sb.toString()
    }

    val all = listOf(
        Builtin("strings.render_template", 2) { args ->
            try { Str(render(args.str(0), args.obj(1))) } catch (e: TemplateError) { throw BuiltinException(e.message ?: "template error") }
        },
    )
}
