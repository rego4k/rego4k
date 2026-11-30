package rego4k.stdlib

import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoUrl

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
