package rego4k.httpsend.go

import rego4k.optins.Rego4kVolatile

/** Go's `mime.ParseMediaType`, for the decision of `http.send` to decode a body as JSON. */
@Rego4kVolatile object GoMime {
    /**
     * The media type of the `Content-Type` value [v] in lower case, for example `application/json` for
     * `Application/JSON; charset=utf-8`. Null if Go's `mime.ParseMediaType` gives an error for [v], for example for
     * a parameter without a value or for two parameters with the same name and different values.
     */
    fun mediaType(v: String): String? {
        val base = v.substringBefore(';')
        val mediaType = base.lowercase().trim(::isSpace)
        if (!isMediaType(mediaType)) return null
        val params = HashMap<String, String>()
        var rest = v.substring(base.length)
        while (true) {
            rest = rest.trimStart(::isSpace)
            if (rest.isEmpty()) return mediaType
            val param = mediaParam(rest)
            if (param == null) return if (rest.trim(::isSpace) == ";") mediaType else null // Go ignores a ";" at the end
            val (key, value, after) = param
            if (params.put(key, value).let { it != null && it != value }) return null
            rest = after
        }
    }

    /** Go's `checkMediaTypeDisposition`: a token, or a token, a slash and a token. */
    private fun isMediaType(s: String): Boolean {
        val type = token(s)
        if (type.isEmpty()) return false
        val rest = s.substring(type.length)
        if (rest.isEmpty()) return true
        if (!rest.startsWith('/')) return false
        val subtype = token(rest.substring(1))
        return subtype.isNotEmpty() && subtype.length == rest.length - 1
    }

    /** Go's `consumeMediaParam`: the lower case name, the value and the rest of `; name=value rest`, or null. */
    private fun mediaParam(v: String): Triple<String, String, String>? {
        var rest = v.trimStart(::isSpace)
        if (!rest.startsWith(';')) return null
        rest = rest.substring(1).trimStart(::isSpace)
        val name = token(rest)
        if (name.isEmpty()) return null
        rest = rest.substring(name.length).trimStart(::isSpace)
        if (!rest.startsWith('=')) return null
        rest = rest.substring(1).trimStart(::isSpace)
        val (value, after) = value(rest) ?: return null
        return Triple(name.lowercase(), value, after)
    }

    /** Go's `consumeValue`: a token or a quoted string, and the rest. Null if there is no value. */
    private fun value(v: String): Pair<String, String>? {
        if (!v.startsWith('"')) return token(v).takeIf { it.isNotEmpty() }?.let { it to v.substring(it.length) }
        val sb = StringBuilder()
        var i = 1
        while (i < v.length) {
            val c = v[i]
            when {
                c == '"' -> return sb.toString() to v.substring(i + 1)
                c == '\\' && i + 1 < v.length && v[i + 1] in TSPECIALS -> { sb.append(v[i + 1]); i++ }
                c == '\r' || c == '\n' -> return null
                else -> sb.append(c)
            }
            i++
        }
        return null
    }

    /** The token at the start of [v]: the characters before the first one that is not a token character. */
    private fun token(v: String): String = v.takeWhile { it > ' ' && it < '\u007F' && it !in TSPECIALS }

    private const val TSPECIALS = "()<>@,;:\\\"/[]?="

    /** Go's `unicode.IsSpace`. */
    private fun isSpace(c: Char): Boolean = if (c <= 'ÿ') c in " \t\n\u000B\u000C\r\u0085 " else Character.isSpaceChar(c)
}
