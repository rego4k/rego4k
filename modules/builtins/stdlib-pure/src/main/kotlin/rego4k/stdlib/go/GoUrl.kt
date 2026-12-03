package rego4k.stdlib.go

import rego4k.stdlib.go.net.ParseAddrError
import rego4k.stdlib.go.net.parseAddr
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * A port of Go's `net/url.Parse`, for `uri.parse`, `providers.aws.sign_req`, the URIs of a certificate request and
 * the URL of `http.send`.
 *
 * As in Go, the parser reads bytes, and the parts of a URL can hold bytes that are not UTF-8, for example the path of
 * `/%ff`. In this file, each `String` is a byte text: it has one char for each byte (ISO-8859-1). The functions of the
 * API take and give a [Str].
 */
@Rego4kVolatile object GoUrl {
    class UrlError(msg: String) : Exception(msg)

    class Url {
        var scheme = EMPTY; var opaque = EMPTY; var host = EMPTY; var path = EMPTY; var rawPath = EMPTY
        var rawQuery = EMPTY; var fragment = EMPTY; var rawFragment = EMPTY

        /** Go's `User != nil`: the authority has a userinfo before an `@`. */
        var hasUser = false

        /** The user name of the userinfo, and its password or null if the userinfo has no `:`. */
        var username = EMPTY
        var password: Str? = null

        /** Go's `ForceQuery`: the URL ends with one `?`. */
        var forceQuery = false

        /** Go's `OmitHost`: the URL has a scheme and a path that starts with `/`, but no authority. */
        var omitHost = false

        val hostname: Str get() = splitHostPort(host.byteText()).first.str()
        val port: Str get() = splitHostPort(host.byteText()).second.str()

        /** Go's `URL.String`: the URL again as text, with the escapes of Go. */
        fun string(): Str {
            val sb = StringBuilder()
            val host = host.byteText()
            if (scheme.isNotEmpty()) sb.append(scheme.byteText()).append(':')
            if (opaque.isNotEmpty()) {
                sb.append(opaque.byteText())
            } else {
                if ((scheme.isNotEmpty() || host.isNotEmpty() || hasUser) && !(omitHost && host.isEmpty() && !hasUser)) {
                    if (host.isNotEmpty() || path.isNotEmpty() || hasUser) sb.append("//")
                    if (hasUser) sb.append(userinfo()).append('@')
                    if (host.isNotEmpty()) sb.append(escapedHost())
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
            if (forceQuery || rawQuery.isNotEmpty()) sb.append('?').append(rawQuery.byteText())
            if (fragment.isNotEmpty()) sb.append('#').append(escapedFragment())
            return sb.toString().str()
        }

        /** The host with Go's escapes, as [string] writes it. */
        fun escapedHost(): String = escape(host, HOST)

        /** Go's `URL.RequestURI`: the escaped path, or the opaque part, and the query. A request line has it. */
        fun requestUri(): Str {
            var result = opaque.byteText()
            if (result.isEmpty()) result = escapedPath().ifEmpty { "/" }
            else if (result.startsWith("//")) result = "${scheme.byteText()}:$result"
            if (forceQuery || rawQuery.isNotEmpty()) result += "?${rawQuery.byteText()}"
            return result.str()
        }

        /** Go's `stripPassword` of `net/http`: the [string] of the URL, with `***` in place of the password. */
        fun redacted(): Str = if (password == null) string() else replaceUser("${username.byteText()}:***@")

        /** The [string] of the URL without the user and its `@`, as Go's `net/http` writes the `Referer` of a redirect. */
        fun withoutUser(): Str = if (!hasUser) string() else replaceUser("")

        /** The [string] of the URL, with [replacement] in place of the first text of the user and its `@`. */
        private fun replaceUser(replacement: String): Str =
            string().byteText().replaceFirst("${userinfo()}@", replacement).str()

        /** Go's `Userinfo.String`: the escaped user name, and the escaped password after a `:`. */
        private fun userinfo(): String = escape(username, USER) + (password?.let { ":${escape(it, USER)}" } ?: "")

        /** Go's `EscapedPath`: the raw path if it is a valid escape of the path. */
        private fun escapedPath(): String {
            val raw = rawPath.byteText()
            return when {
                raw.isNotEmpty() && validEncoded(raw, PATH) && runCatching { unescape(raw, PATH) }.getOrNull() == path -> raw
                path.byteText() == "*" -> "*"
                else -> escape(path, PATH)
            }
        }

        /** Go's `EscapedFragment`: the raw fragment if it is a valid escape of the fragment. */
        private fun escapedFragment(): String {
            val raw = rawFragment.byteText()
            return if (raw.isNotEmpty() && validEncoded(raw, FRAGMENT) && runCatching { unescape(raw, FRAGMENT) }.getOrNull() == fragment) raw
            else escape(fragment, FRAGMENT)
        }
    }

    private val EMPTY = Str("")

    /** The byte text of the string: one char for each byte. */
    private fun Str.byteText(): String = String(bytes(), Charsets.ISO_8859_1)

    /** The string of the bytes of a byte text. */
    private fun String.str(): Str = Str(toByteArray(Charsets.ISO_8859_1))

    private fun Str.isNotEmpty() = value.isNotEmpty()

    /** Go's `strconv.Quote` of the bytes of a byte text, for a message. */
    private fun quote(s: String): String = GoStrconv.quote(s.toByteArray(Charsets.ISO_8859_1))

    /** Go's `validEncoded`: [s] has no byte that Go escapes in the [mode], except the sub-delimiters, `[`, `]` and `%`. */
    private fun validEncoded(s: String, mode: Int): Boolean =
        s.all { c -> c in "!$&'()*+,;=:@[]%" || c.code < 0x80 && !shouldEscape(c, mode) }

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
    fun queryUnescape(s: Str): Str = unescape(s.byteText(), QUERY_COMPONENT)

    /**
     * Go's `url.ParseQuery`: the values of each key, in the order of the query. A key with `;` is an error, but the
     * other keys are still read. An error in a later key does not replace the first error of an escape.
     */
    fun parseQuery(query: Str): Map<Str, List<Str>> {
        val values = LinkedHashMap<Str, MutableList<Str>>()
        var error: UrlError? = null
        val text = query.byteText()
        for (part in if (text.isEmpty()) emptyList() else text.split('&')) {
            if (part.contains(';')) {
                error = UrlError("invalid semicolon separator in query")
                continue
            }
            if (part.isEmpty()) continue
            try {
                val key = unescape(part.substringBefore('='), QUERY_COMPONENT)
                values.getOrPut(key) { ArrayList() } += unescape(part.substringAfter('=', ""), QUERY_COMPONENT)
            } catch (e: UrlError) {
                if (error == null) error = e
            }
        }
        if (error != null) throw error
        return values
    }

    /** Go's `unescape` of the byte text [s]. */
    private fun unescape(s: String, mode: Int): Str {
        var i = 0
        while (i < s.length) {
            if (s[i] == '%') {
                if (i + 2 >= s.length || !isHex(s[i + 1]) || !isHex(s[i + 2])) {
                    throw UrlError("invalid URL escape ${quote(s.substring(i, minOf(i + 3, s.length)))}")
                }
                val esc = s.substring(i, i + 3)
                if (mode == HOST && Character.digit(s[i + 1], 16) < 8 && esc != "%25")
                    throw UrlError("invalid URL escape ${quote(esc)}")
                i += 3
            } else {
                if ((mode == HOST || mode == ZONE) && s[i].code < 0x80 && shouldEscape(s[i], mode))
                    throw UrlError("invalid character ${quote(s[i].toString())} in host name")
                i++
            }
        }
        val out = StringBuilder()
        i = 0
        while (i < s.length) {
            if (s[i] == '%') {
                out.append(s.substring(i + 1, i + 3).toInt(16).toChar()); i += 3
            } else {
                out.append(if (mode == QUERY_COMPONENT && s[i] == '+') ' ' else s[i])
                i++
            }
        }
        return out.toString().str()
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

    private fun parseHost(scheme: String, host: String): Str {
        val openBracket = host.lastIndexOf('[')
        if (openBracket > 0) throw UrlError("invalid IP-literal")
        if (openBracket == 0) {
            val i = host.lastIndexOf(']')
            if (i < 0) throw UrlError("missing ']' in host")
            val colonPort = host.substring(i + 1)
            if (!validOptionalPort(colonPort)) throw UrlError("invalid port ${quote(colonPort)} after host")
            // A zone starts with "%25". It can escape each byte, but the address can escape only the bytes that are not ASCII.
            val hostname = host.substring(1, i)
            val zone = hostname.indexOf("%25")
            val address = if (zone < 0) unescape(hostname, HOST).byteText()
            else unescape(hostname.substring(0, zone), HOST).byteText() + unescape(hostname.substring(zone), ZONE).byteText()
            // Only an IPv6 address can be in brackets. An IPv4-mapped IPv6 address is valid.
            val bytes = try { parseAddr(address) } catch (e: ParseAddrError) { throw UrlError("invalid host: ${e.message}") }
            if (bytes.size == 4) throw UrlError("invalid IP-literal")
            return "[$address]$colonPort".str()
        } else {
            // A host of an http or https URL can have only one colon. Other hosts can be lists, for example of databases.
            val i = if (scheme == "http" || scheme == "https") host.indexOf(':') else host.lastIndexOf(':')
            if (i != -1) {
                val colonPort = host.substring(i)
                if (!validOptionalPort(colonPort)) throw UrlError("invalid port ${quote(colonPort)} after host")
            }
        }
        return unescape(host, HOST)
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

    fun parse(url: Str): Url {
        val raw = url.byteText()
        val hash = raw.indexOf('#')
        val u = if (hash >= 0) raw.substring(0, hash) else raw
        val frag = if (hash >= 0) raw.substring(hash + 1) else ""
        val parsed = try { parseNoFrag(u) } catch (e: UrlError) { throw UrlError("parse ${quote(u)}: ${e.message}") }
        if (frag.isNotEmpty()) {
            val fragment = try { unescape(frag, FRAGMENT) } catch (e: UrlError) { throw UrlError("parse ${quote(raw)}: ${e.message}") }
            parsed.fragment = fragment
            parsed.rawFragment = if (escape(fragment, FRAGMENT) == frag) EMPTY else frag.str()
        }
        return parsed
    }

    private fun parseNoFrag(raw: String): Url {
        if (raw.any { it.code < 0x20 || it.code == 0x7f }) throw UrlError("net/url: invalid control character in URL")
        val url = Url()
        if (raw == "*") { url.path = Str("*"); return url }
        var (scheme, rest) = getScheme(raw)
        val lowerScheme = scheme.lowercase()
        url.scheme = lowerScheme.str()
        if (rest.endsWith("?") && rest.count { it == '?' } == 1) { url.forceQuery = true; rest = rest.dropLast(1) }
        else {
            val q = rest.indexOf('?')
            if (q >= 0) { url.rawQuery = rest.substring(q + 1).str(); rest = rest.substring(0, q) }
        }
        if (!rest.startsWith("/")) {
            if (lowerScheme.isNotEmpty()) { url.opaque = rest.str(); return url }
            val seg = rest.substringBefore('/')
            if (seg.contains(':')) throw UrlError("first path segment in URL cannot contain colon")
        }
        if ((lowerScheme.isNotEmpty() || !rest.startsWith("///")) && rest.startsWith("//")) {
            var authority = rest.substring(2)
            rest = ""
            val slash = authority.indexOf('/')
            if (slash >= 0) { rest = authority.substring(slash); authority = authority.substring(0, slash) }
            val at = authority.lastIndexOf('@')
            url.host = parseHost(lowerScheme, authority.substring(at + 1))
            if (at >= 0) {
                val userinfo = authority.substring(0, at)
                if (!validUserinfo(userinfo)) throw UrlError("net/url: invalid userinfo")
                // The user name and the password are unescaped separately.
                val parts = userinfo.split(":", limit = 2).map { unescape(it, USER) }
                url.username = parts[0]
                url.password = parts.getOrNull(1)
                url.hasUser = true
            }
        } else if (lowerScheme.isNotEmpty() && rest.startsWith("/")) {
            url.omitHost = true
        }
        val path = unescape(rest, PATH)
        url.path = path
        url.rawPath = if (escape(path, PATH) == rest) EMPTY else rest.str()
        return url
    }
}
