package rego4k.parser.grammar

import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.sources.Location

/** `# METADATA` comment blocks. Each block holds YAML annotations for the package or rule that follows the block. */
internal object Annotations {
    /**
     * Maps the line of the statement after each block to the parsed YAML of the block. Line numbers start at 1.
     * The `yaml.unmarshal` builtin of [builtins] reads the YAML. If there is no such builtin, a block is a parse error.
     */
    fun scan(src: String, file: String, builtins: Builtins): Map<Int, Value> {
        val lines = src.lines()
        val out = HashMap<Int, Value>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].trim() == "# METADATA") {
                val start = i
                val yaml = StringBuilder()
                i++
                while (i < lines.size && lines[i].trimStart().startsWith("#")) {
                    val l = lines[i].trimStart().removePrefix("#")
                    yaml.append(if (l.startsWith(" ")) l.substring(1) else l).append('\n')
                    i++
                }
                while (i < lines.size && lines[i].isBlank()) i++
                if ("yaml.unmarshal" !in builtins)
                    throw RegoException.parse(Location(file, start + 1, 1), "METADATA needs the yaml.unmarshal builtin (rego4k-builtins-yaml)")
                val parsed = try {
                    BuiltinContext(builtins).call("yaml.unmarshal", Str(yaml.toString()))
                } catch (e: BuiltinException) {
                    throw RegoException.parse(Location(file, start + 1, 1), e.message ?: "yaml: invalid")
                }
                out[i + 1] = parsed as? Obj ?: Obj.EMPTY
                continue
            }
            i++
        }
        return out
    }

    private val authorRe = Regex("^(.*?)\\s*<([^>]*)>\\s*$")

    /** Normalises annotations to the form that OPA reports. Each author is an object, and a scope is always present. */
    fun normalize(a: Value, defaultScope: String): Value {
        val o = a as? Obj ?: return a
        var out = o
        if (o["scope"] == null) out = out.with(Str("scope"), Str(defaultScope))
        (o["authors"] as? Arr)?.let { authors ->
            out = out.with(Str("authors"), Arr(authors.items.map { au ->
                when (au) {
                    is Str -> authorRe.find(au.value)?.let { m ->
                        val name = m.groupValues[1].trim()
                        Obj(listOfNotNull(name.takeIf { it.isNotEmpty() }?.let { Str("name") to Str(it) }, Str("email") to Str(m.groupValues[2])))
                    } ?: Obj.of("name" to Str(au.value.trim()))
                    else -> au
                }
            }))
        }
        (o["related_resources"] as? Arr)?.let { rr ->
            out = out.with(Str("related_resources"), Arr(rr.items.map { if (it is Str) Obj.of("ref" to it) else it }))
        }
        return out
    }
}
