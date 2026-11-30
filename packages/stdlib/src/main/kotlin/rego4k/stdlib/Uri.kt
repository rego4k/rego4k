package rego4k.stdlib

import rego4k.builtins.*
import rego4k.values.*

/** A port of the parts of Go's `net/url.Parse` that `uri.parse` returns. */
internal object GoUrl {
    class UrlError(msg: String) : Exception(msg)

    class Url {
        var scheme = ""; var opaque = ""; var host = ""; var path = ""; var rawPath = ""
        var rawQuery = ""; var fragment = ""
        val hostname: String get() {
            val (h, _) = splitHostPort(host)
            return h
        }
        val port: String get() = splitHostPort(host).second
    }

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

    private fun unescape(s: String, mode: Int): String {
        val bytes = s.toByteArray(Charsets.UTF_8)
        var i = 0
        while (i < bytes.size) {
            val c = bytes[i].toInt().toChar()
            if (c == '%') {
                if (i + 2 >= bytes.size || !isHex(bytes[i + 1].toInt().toChar()) || !isHex(bytes[i + 2].toInt().toChar())) {
                    val rest = String(bytes, i, minOf(3, bytes.size - i), Charsets.UTF_8)
                    throw UrlError("invalid URL escape ${GoFmt.goQuote(rest)}")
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
            } else { out.write(bytes[i].toInt()); i++ }
        }
        return out.toString(Charsets.UTF_8)
    }

    private fun escape(s: String, mode: Int): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xff)
            if (c < 0x80 && !shouldEscape(c.toChar(), mode)) sb.append(c.toChar())
            else sb.append('%').append("%02X".format(c))
        }
        return sb.toString()
    }

    private fun validUserinfo(s: String): Boolean = s.all { r ->
        r in 'a'..'z' || r in 'A'..'Z' || r in '0'..'9' || r in "-._:~!$&'()*+,;=%@" || r.code >= 0x80
    }

    private fun parseHost(host: String): String {
        if (host.startsWith("[")) {
            val i = host.lastIndexOf(']')
            if (i < 0) throw UrlError("missing ']' in host")
            val colonPort = host.substring(i + 1)
            if (!validOptionalPort(colonPort)) throw UrlError("invalid port ${GoFmt.goQuote(colonPort)} after host")
            val zone = host.substring(0, i).indexOf("%25")
            if (zone >= 0) {
                val h1 = unescape(host.substring(0, zone), HOST)
                val h2 = unescape(host.substring(zone, i), ZONE)
                val h3 = unescape(host.substring(i), HOST)
                return h1 + h2 + h3
            }
        } else {
            val i = host.lastIndexOf(':')
            if (i != -1) {
                val colonPort = host.substring(i)
                if (!validOptionalPort(colonPort)) throw UrlError("invalid port ${GoFmt.goQuote(colonPort)} after host")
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

    fun parse(raw: String): Url {
        val hash = raw.indexOf('#')
        val u = if (hash >= 0) raw.substring(0, hash) else raw
        val frag = if (hash >= 0) raw.substring(hash + 1) else ""
        val url = try { parseNoFrag(u) } catch (e: UrlError) { throw UrlError("parse ${GoFmt.goQuote(u)}: ${e.message}") }
        if (frag.isNotEmpty()) {
            try { url.fragment = unescape(frag, FRAGMENT) } catch (e: UrlError) { throw UrlError("parse ${GoFmt.goQuote(raw)}: ${e.message}") }
        }
        return url
    }

    private fun parseNoFrag(raw: String): Url {
        if (raw.any { it.code < 0x20 || it.code == 0x7f }) throw UrlError("net/url: invalid control character in URL")
        val url = Url()
        if (raw == "*") { url.path = "*"; return url }
        var (scheme, rest) = getScheme(raw)
        url.scheme = scheme.lowercase()
        if (rest.endsWith("?") && rest.count { it == '?' } == 1) rest = rest.dropLast(1)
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
            url.host = if (at < 0) parseHost(authority) else parseHost(authority.substring(at + 1))
            if (at >= 0) {
                val userinfo = authority.substring(0, at)
                if (!validUserinfo(userinfo)) throw UrlError("net/url: invalid userinfo")
                unescape(userinfo, USER)
            }
        }
        url.path = unescape(rest, PATH)
        url.rawPath = if (escape(url.path, PATH) == rest) "" else rest
        return url
    }
}

internal object UriBuiltins {
    private fun hexVal(c: Char) = Character.digit(c, 16)

    /** Like `Parse` in google/uuid. */
    private fun parseUuid(s0: String): ByteArray? {
        var s = s0
        when (s.length) {
            36 -> {}
            36 + 9 -> { if (!s.substring(0, 9).equals("urn:uuid:", ignoreCase = true)) return null; s = s.substring(9) }
            36 + 2 -> s = s.substring(1, 37)
            32 -> {
                if (!s.all { hexVal(it) >= 0 }) return null
                return ByteArray(16) { ((hexVal(s[2 * it]) shl 4) or hexVal(s[2 * it + 1])).toByte() }
            }
            else -> return null
        }
        if (s[8] != '-' || s[13] != '-' || s[18] != '-' || s[23] != '-') return null
        val positions = intArrayOf(0, 2, 4, 6, 9, 11, 14, 16, 19, 21, 24, 26, 28, 30, 32, 34)
        val out = ByteArray(16)
        for ((i, p) in positions.withIndex()) {
            val h = hexVal(s[p]); val l = hexVal(s[p + 1])
            if (h < 0 || l < 0) return null
            out[i] = ((h shl 4) or l).toByte()
        }
        return out
    }

    private fun u(b: Byte) = b.toInt() and 0xff

    private fun uuidProperties(id: ByteArray): Obj {
        val props = ArrayList<Pair<Value, Value>>()
        val version = u(id[6]) shr 4
        val v8 = u(id[8])
        val variant = when {
            (v8 and 0xc0) == 0x80 -> "RFC4122"
            (v8 and 0xe0) == 0xc0 -> "Microsoft"
            (v8 and 0xe0) == 0xe0 -> "Future"
            else -> "Reserved"
        }
        props += Str("version") to Num(version)
        props += Str("variant") to Str(variant)
        if (version == 1 || version == 2) {
            var t = (u(id[0]).toLong() shl 24) or (u(id[1]).toLong() shl 16) or (u(id[2]).toLong() shl 8) or u(id[3]).toLong()
            t = t or ((((u(id[4]) shl 8) or u(id[5])).toLong()) shl 32)
            t = t or (((((u(id[6]) shl 8) or u(id[7])) and 0xfff).toLong()) shl 48)
            val unixNanos = java.math.BigInteger.valueOf(t - 122192928000000000L).multiply(java.math.BigInteger.valueOf(100))
            props += Str("time") to Num(unixNanos)
            props += Str("clocksequence") to Num(((u(id[8]) shl 8) or u(id[9])) and 0x3fff)
            val node = id.copyOfRange(10, 16)
            props += Str("nodeid") to Str(node.joinToString("-") { "%02x".format(it) })
            val first = u(node[0])
            props += Str("macvariables") to Str((if (first and 0x02 != 0) "local" else "global") + ":" + (if (first and 0x01 != 0) "multicast" else "unicast"))
            if (version == 2) {
                props += Str("domain") to Str(when (u(id[9])) { 0 -> "Person"; 1 -> "Group"; 2 -> "Org"; else -> "Domain${u(id[9])}" })
                props += Str("id") to Num((u(id[0]).toLong() shl 24) or (u(id[1]).toLong() shl 16) or (u(id[2]).toLong() shl 8) or u(id[3]).toLong())
            }
        }
        return Obj(props)
    }

    val all = listOf(
        Builtin("uri.parse", 1) { args ->
            val url = try { GoUrl.parse(args.str(0)) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message ?: "invalid URL") }
            val out = ArrayList<Pair<Value, Value>>()
            fun put(k: String, v: String) { if (v.isNotEmpty()) out += Str(k) to Str(v) }
            put("scheme", url.scheme)
            put("hostname", url.hostname)
            put("port", url.port)
            put("path", url.path)
            put("raw_path", url.rawPath.ifEmpty { url.path })
            put("raw_query", url.rawQuery)
            put("fragment", url.fragment)
            Obj(out)
        },
        Builtin("uri.is_valid", 1) { args ->
            val s = args.str(0)
            Bool(s.isNotEmpty() && try { GoUrl.parse(s); true } catch (e: GoUrl.UrlError) { false })
        },
        Builtin("uuid.parse", 1) { args ->
            val s = args[0] as? Str ?: throw typeError(1, args[0], "string")
            parseUuid(s.value)?.let { uuidProperties(it) } ?: throw BuiltinException("invalid UUID")
        },
        Builtin("uuid.rfc4122", 1) { args ->
            val key = args.str(0)
            memo.getOrPut("uuid.rfc4122" to key) { Str(java.util.UUID.randomUUID().toString()) }
        },
    )
}
