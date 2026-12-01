package rego4k.stdlib.go

import rego4k.values.Str

/**
 * A port of Go's `net/url.Parse`, for `uri.parse`, `providers.aws.sign_req` and the URIs of a certificate request.
 * It does not check the IP address in the brackets of a host, as Go's `netip.ParseAddr` does.
 */
internal object GoUrl {
    class UrlError(msg: String) : Exception(msg)

    class Url {
        var scheme = ""; var opaque = ""; var host = ""; var path = ""; var rawPath = ""
        var rawQuery = ""; var fragment = ""; var rawFragment = ""

        /** Go's `User != nil`: the authority has a userinfo before an `@`. */
        var hasUser = false

        /** The user name of the userinfo, and its password or null if the userinfo has no `:`. */
        var username = ""
        var password: String? = null

        /** Go's `ForceQuery`: the URL ends with one `?`. */
        var forceQuery = false

        /** Go's `OmitHost`: the URL has a scheme and a path that starts with `/`, but no authority. */
        var omitHost = false

        val hostname: String get() {
            val (h, _) = splitHostPort(host)
            return h
        }
        val port: String get() = splitHostPort(host).second

        /** Go's `URL.String`: the URL again as text, with the escapes of Go. */
        fun string(): String {
            val sb = StringBuilder()
            if (scheme.isNotEmpty()) sb.append(scheme).append(':')
            if (opaque.isNotEmpty()) {
                sb.append(opaque)
            } else {
                if ((scheme.isNotEmpty() || host.isNotEmpty() || hasUser) && !(omitHost && host.isEmpty() && !hasUser)) {
                    if (host.isNotEmpty() || path.isNotEmpty() || hasUser) sb.append("//")
                    if (hasUser) {
                        sb.append(escape(Str(username), USER))
                        password?.let { sb.append(':').append(escape(Str(it), USER)) }
                        sb.append('@')
                    }
                    if (host.isNotEmpty()) sb.append(escape(Str(host), HOST))
                }
                var escapedPath = escapedPath()
                if (omitHost && host.isEmpty() && !hasUser && escapedPath.startsWith("//")) {
                    // A path that starts with "//" would become an authority.
                    sb.append("%2F")
                    escapedPath = escapedPath.substring(1)
                }
                if (escapedPath.isNotEmpty() && escapedPath[0] != '/' && host.isNotEmpty()) sb.append('/')
                // A first segment with a colon would become a scheme.
                if (sb.isEmpty() && escapedPath.substringBefore('/').contains(':')) sb.append("./")
                sb.append(escapedPath)
            }
            if (forceQuery || rawQuery.isNotEmpty()) sb.append('?').append(rawQuery)
            if (fragment.isNotEmpty()) sb.append('#').append(escapedFragment())
            return sb.toString()
        }

        /** Go's `EscapedPath`: the raw path if it is a valid escape of the path. */
        private fun escapedPath(): String = when {
            rawPath.isNotEmpty() && validEncoded(rawPath, PATH) && runCatching { unescape(rawPath, PATH).value }.getOrNull() == path -> rawPath
            path == "*" -> "*"
            else -> escape(Str(path), PATH)
        }

        /** Go's `EscapedFragment`: the raw fragment if it is a valid escape of the fragment. */
        private fun escapedFragment(): String =
            if (rawFragment.isNotEmpty() && validEncoded(rawFragment, FRAGMENT) && runCatching { unescape(rawFragment, FRAGMENT).value }.getOrNull() == fragment) rawFragment
            else escape(Str(fragment), FRAGMENT)
    }

    /** Go's `validEncoded`: [s] has no byte that Go escapes in the [mode], except the sub-delimiters, `[`, `]` and `%`. */
    private fun validEncoded(s: String, mode: Int): Boolean =
        s.toByteArray(Charsets.UTF_8).all { b -> b.toInt().toChar() in "!$&'()*+,;=:@[]%" || b >= 0 && !shouldEscape(b.toInt().toChar(), mode) }

    private fun splitHostPort(host: String): Pair<String, String> {
        var h = host
        var port = ""
        val colon = h.lastIndexOf(':')
        if (colon != -1 && validOptionalPort(h.substring(colon))) { port = h.substring(colon + 1); h = h.substring(0, colon) }
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length - 1)
        return h to port
    }

    private fun validOptionalPort(port: String): Boolean {
        if (port.isEmpty()) return true
        if (port[0] != ':') return false
        return port.substring(1).all { it in '0'..'9' }
    }

    private const val PATH = 1; private const val HOST = 2; private const val ZONE = 3; private const val FRAGMENT = 4; private const val USER = 5
    private const val QUERY_COMPONENT = 6

    private fun shouldEscape(c: Char, mode: Int): Boolean {
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') return false
        if (mode == HOST || mode == ZONE) {
            when (c) { '!', '$', '&', '\'', '(', ')', '*', '+', ',', ';', '=', ':', '[', ']', '<', '>', '"' -> return false }
        }
        when (c) {
            '-', '_', '.', '~' -> return false
            '$', '&', '+', ',', '/', ':', ';', '=', '?', '@' -> return when (mode) {
                PATH -> c == '?'
                USER -> c == '@' || c == '/' || c == '?' || c == ':'
                FRAGMENT -> false
                else -> true
            }
        }
        if (mode == FRAGMENT) when (c) { '!', '(', ')', '*' -> return false }
        return true
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    /** Go's `url.QueryUnescape`: each `%XX` becomes its byte and each `+` becomes a space. */
    fun queryUnescape(s: String): Str = unescape(s, QUERY_COMPONENT)

    /**
     * Go's `url.ParseQuery`: the values of each key, in the order of the query. A key with `;` is an error, but the
     * other keys are still read. An error in a later key does not replace the first error of an escape.
     */
    fun parseQuery(query: String): Map<Str, List<Str>> {
        val values = LinkedHashMap<Str, MutableList<Str>>()
        var error: UrlError? = null
        for (part in if (query.isEmpty()) emptyList() else query.split('&')) {
            if (part.contains(';')) {
                error = UrlError("invalid semicolon separator in query")
                continue
            }
            if (part.isEmpty()) continue
            try {
                val key = queryUnescape(part.substringBefore('='))
                values.getOrPut(key) { ArrayList() } += queryUnescape(part.substringAfter('=', ""))
            } catch (e: UrlError) {
                if (error == null) error = e
            }
        }
        if (error != null) throw error
        return values
    }

    /** Go's `unescape`. Its result can hold bytes that are not UTF-8, for example `%FF`. */
    private fun unescape(s: String, mode: Int): Str {
        val bytes = s.toByteArray(Charsets.UTF_8)
        var i = 0
        while (i < bytes.size) {
            val c = bytes[i].toInt().toChar()
            if (c == '%') {
                if (i + 2 >= bytes.size || !isHex(bytes[i + 1].toInt().toChar()) || !isHex(bytes[i + 2].toInt().toChar())) {
                    throw UrlError("invalid URL escape ${GoStrconv.quote(bytes.copyOfRange(i, minOf(i + 3, bytes.size)))}")
                }
                val esc = String(bytes, i, 3, Charsets.UTF_8)
                if (mode == HOST && Character.digit(bytes[i + 1].toInt().toChar(), 16) < 8 && esc != "%25")
                    throw UrlError("invalid URL escape ${GoFmt.goQuote(esc)}")
                i += 3
            } else {
                val b = bytes[i].toInt() and 0xff
                if ((mode == HOST || mode == ZONE) && b < 0x80 && shouldEscape(b.toChar(), mode))
                    throw UrlError("invalid character ${GoFmt.goQuote(b.toChar().toString())} in host name")
                i++
            }
        }
        val out = java.io.ByteArrayOutputStream()
        i = 0
        while (i < bytes.size) {
            if (bytes[i] == '%'.code.toByte()) {
                out.write(Integer.parseInt(String(bytes, i + 1, 2, Charsets.US_ASCII), 16)); i += 3
            } else {
                out.write(if (mode == QUERY_COMPONENT && bytes[i] == '+'.code.toByte()) ' '.code else bytes[i].toInt())
                i++
            }
        }
        return Str(out.toByteArray())
    }

    private fun escape(s: Str, mode: Int): String {
        val sb = StringBuilder()
        for (b in s.bytes()) {
            val c = (b.toInt() and 0xff)
            if (c < 0x80 && !shouldEscape(c.toChar(), mode)) sb.append(c.toChar())
            else sb.append('%').append("%02X".format(c))
        }
        return sb.toString()
    }

    private fun validUserinfo(s: String): Boolean = s.all { r ->
        r in 'a'..'z' || r in 'A'..'Z' || r in '0'..'9' || r in "-._:~!$&'()*+,;=%@" || r.code >= 0x80
    }

    private fun parseHost(scheme: String, host: String): String {
        val openBracket = host.lastIndexOf('[')
        if (openBracket > 0) throw UrlError("invalid IP-literal")
        if (openBracket == 0) {
            val i = host.lastIndexOf(']')
            if (i < 0) throw UrlError("missing ']' in host")
            val colonPort = host.substring(i + 1)
            if (!validOptionalPort(colonPort)) throw UrlError("invalid port ${GoFmt.goQuote(colonPort)} after host")
            val zone = host.substring(0, i).indexOf("%25")
            if (zone >= 0) {
                val h1 = unescape(host.substring(0, zone), HOST)
                val h2 = unescape(host.substring(zone, i), ZONE)
                val h3 = unescape(host.substring(i), HOST)
                return h1.value + h2.value + h3.value
            }
        } else {
            // A host of an http or https URL can have only one colon. Other hosts can be lists, for example of databases.
            val i = if (scheme == "http" || scheme == "https") host.indexOf(':') else host.lastIndexOf(':')
            if (i != -1) {
                val colonPort = host.substring(i)
                if (!validOptionalPort(colonPort)) throw UrlError("invalid port ${GoFmt.goQuote(colonPort)} after host")
            }
        }
        return unescape(host, HOST).value
    }

    private fun getScheme(raw: String): Pair<String, String> {
        for (i in raw.indices) {
            val c = raw[i]
            when {
                c in 'a'..'z' || c in 'A'..'Z' -> {}
                c in '0'..'9' || c == '+' || c == '-' || c == '.' -> if (i == 0) return "" to raw
                c == ':' -> { if (i == 0) throw UrlError("missing protocol scheme"); return raw.substring(0, i) to raw.substring(i + 1) }
                else -> return "" to raw
            }
        }
        return "" to raw
    }

    fun parse(raw: String): Url {
        val hash = raw.indexOf('#')
        val u = if (hash >= 0) raw.substring(0, hash) else raw
        val frag = if (hash >= 0) raw.substring(hash + 1) else ""
        val url = try { parseNoFrag(u) } catch (e: UrlError) { throw UrlError("parse ${GoFmt.goQuote(u)}: ${e.message}") }
        if (frag.isNotEmpty()) {
            val fragment = try { unescape(frag, FRAGMENT) } catch (e: UrlError) { throw UrlError("parse ${GoFmt.goQuote(raw)}: ${e.message}") }
            url.fragment = fragment.value
            url.rawFragment = if (escape(fragment, FRAGMENT) == frag) "" else frag
        }
        return url
    }

    private fun parseNoFrag(raw: String): Url {
        if (raw.any { it.code < 0x20 || it.code == 0x7f }) throw UrlError("net/url: invalid control character in URL")
        val url = Url()
        if (raw == "*") { url.path = "*"; return url }
        var (scheme, rest) = getScheme(raw)
        url.scheme = scheme.lowercase()
        if (rest.endsWith("?") && rest.count { it == '?' } == 1) { url.forceQuery = true; rest = rest.dropLast(1) }
        else {
            val q = rest.indexOf('?')
            if (q >= 0) { url.rawQuery = rest.substring(q + 1); rest = rest.substring(0, q) }
        }
        if (!rest.startsWith("/")) {
            if (url.scheme.isNotEmpty()) { url.opaque = rest; return url }
            val seg = rest.substringBefore('/')
            if (seg.contains(':')) throw UrlError("first path segment in URL cannot contain colon")
        }
        if ((url.scheme.isNotEmpty() || !rest.startsWith("///")) && rest.startsWith("//")) {
            var authority = rest.substring(2)
            rest = ""
            val slash = authority.indexOf('/')
            if (slash >= 0) { rest = authority.substring(slash); authority = authority.substring(0, slash) }
            val at = authority.lastIndexOf('@')
            url.host = parseHost(url.scheme, authority.substring(at + 1))
            if (at >= 0) {
                val userinfo = authority.substring(0, at)
                if (!validUserinfo(userinfo)) throw UrlError("net/url: invalid userinfo")
                // The user name and the password are unescaped separately.
                val parts = userinfo.split(":", limit = 2).map { unescape(it, USER).value }
                url.username = parts[0]
                url.password = parts.getOrNull(1)
                url.hasUser = true
            }
        } else if (url.scheme.isNotEmpty() && rest.startsWith("/")) {
            url.omitHost = true
        }
        val path = unescape(rest, PATH)
        url.path = path.value
        url.rawPath = if (escape(path, PATH) == rest) "" else rest
        return url
    }
}
