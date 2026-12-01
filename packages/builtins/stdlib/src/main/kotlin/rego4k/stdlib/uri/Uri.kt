package rego4k.stdlib.uri

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoUrl

/** The URI builtins: `uri.parse` and `uri.is_valid`. They parse a URI as Go's `net/url` does. */
internal object Uri {
    val all = listOf(
        Builtin.Pure("uri.parse", Type.function("uri" to ScalarType.STRING, result = "output" to Type.objectOf(ScalarType.STRING, ScalarType.STRING))) { args ->
            val url = try { GoUrl.parse(args.strValue(0)) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message ?: "invalid URL") }
            val out = ArrayList<Pair<Value, Value>>()
            fun put(k: String, v: Str) { if (v.value.isNotEmpty()) out += Str(k) to v }
            put("scheme", url.scheme)
            put("hostname", url.hostname)
            put("port", url.port)
            put("path", url.path)
            put("raw_path", if (url.rawPath.value.isEmpty()) url.path else url.rawPath)
            put("raw_query", url.rawQuery)
            put("fragment", url.fragment)
            Obj(out)
        },
        Builtin.Pure("uri.is_valid", Type.function("uri" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args ->
            val s = args[0] as? Str ?: return@Pure Bool.FALSE
            Bool(s.value.isNotEmpty() && try { GoUrl.parse(s); true } catch (e: GoUrl.UrlError) { false })
        },
    )
}
