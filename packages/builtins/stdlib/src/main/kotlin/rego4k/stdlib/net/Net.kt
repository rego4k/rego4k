package rego4k.stdlib.net

import rego4k.types.Type
import rego4k.types.ArrayType
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*

/** IP address and CIDR functions with the semantics of Go's `net` package. Literals do not cause DNS lookups. */
internal object Net {
    class Ip(val bytes: ByteArray) {
        val isV4: Boolean get() = bytes.size == 4
        val bits: Int get() = bytes.size * 8
        fun toBig() = BigInteger(1, bytes)
        override fun toString(): String = format(bytes)
    }

    class Cidr(val ip: Ip, val prefix: Int) {
        val network: BigInteger get() = ip.toBig().and(mask())
        val last: BigInteger get() = network.or(mask().not().and(all()))
        private fun all() = BigInteger.ONE.shiftLeft(ip.bits).subtract(BigInteger.ONE)
        fun mask(): BigInteger = all().xor(BigInteger.ONE.shiftLeft(ip.bits - prefix).subtract(BigInteger.ONE))
        fun contains(x: BigInteger) = x >= network && x <= last
        override fun toString() = format(toBytes(network, ip.bytes.size)) + "/" + prefix
    }

    fun toBytes(v: BigInteger, size: Int): ByteArray {
        val raw = v.toByteArray()
        val out = ByteArray(size)
        val n = minOf(raw.size, size)
        System.arraycopy(raw, raw.size - n, out, size - n, n)
        return out
    }

    /** Like Go's `IP.String()`. */
    fun format(b: ByteArray): String {
        if (b.size == 4) return b.joinToString(".") { (it.toInt() and 0xff).toString() }
        val groups = IntArray(8) { ((b[2 * it].toInt() and 0xff) shl 8) or (b[2 * it + 1].toInt() and 0xff) }
        // Find the longest run of zero groups, with a length of 2 or more.
        var bestStart = -1; var bestLen = 0
        var i = 0
        while (i < 8) {
            if (groups[i] == 0) {
                var j = i
                while (j < 8 && groups[j] == 0) j++
                if (j - i > bestLen && j - i >= 2) { bestStart = i; bestLen = j - i }
                i = j
            } else i++
        }
        val sb = StringBuilder()
        i = 0
        while (i < 8) {
            if (i == bestStart) { sb.append("::"); i += bestLen; continue }
            if (sb.isNotEmpty() && !sb.endsWith(":")) sb.append(':')
            sb.append(Integer.toHexString(groups[i]))
            i++
        }
        return sb.toString()
    }

    private fun parseV4(s: String): ByteArray? {
        val parts = s.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            if (p.length > 1 && p[0] == '0') return null
            val n = p.toInt()
            if (n > 255) return null
            out[i] = n.toByte()
        }
        return out
    }

    private fun parseV6(s: String): ByteArray? {
        if (s.isEmpty()) return null
        var str = s
        var tail: ByteArray? = null
        // An embedded IPv4 suffix
        val lastColon = str.lastIndexOf(':')
        if (lastColon >= 0 && str.substring(lastColon + 1).contains('.')) {
            tail = parseV4(str.substring(lastColon + 1)) ?: return null
            str = str.substring(0, lastColon + 1) + "0:0"
        }
        val dbl = str.indexOf("::")
        if (dbl >= 0 && str.indexOf("::", dbl + 1) >= 0) return null
        fun groups(p: String): List<Int>? {
            if (p.isEmpty()) return emptyList()
            return p.split(':').map { g ->
                if (g.isEmpty() || g.length > 4 || !g.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
                g.toInt(16)
            }
        }
        val all: List<Int> = if (dbl >= 0) {
            val head = groups(str.substring(0, dbl)) ?: return null
            val rest = groups(str.substring(dbl + 2)) ?: return null
            if (head.size + rest.size > 7) return null
            head + List(8 - head.size - rest.size) { 0 } + rest
        } else groups(str)?.takeIf { it.size == 8 } ?: return null
        val out = ByteArray(16)
        all.forEachIndexed { i, g -> out[2 * i] = (g shr 8).toByte(); out[2 * i + 1] = g.toByte() }
        if (tail != null) System.arraycopy(tail, 0, out, 12, 4)
        return out
    }

    fun parseIp(s: String): Ip? = if (s.contains(':')) parseV6(s.substringBefore('%'))?.let { Ip(it) } else parseV4(s)?.let { Ip(it) }

    private fun isV4Mapped(b: ByteArray): Boolean = b.size == 16 && (0 until 10).all { b[it].toInt() == 0 } && b[10] == 0xff.toByte() && b[11] == 0xff.toByte()

    fun parseCidr(s: String): Cidr? {
        val slash = s.indexOf('/')
        if (slash < 0) return null
        val ip = parseIp(s.substring(0, slash)) ?: return null
        val ps = s.substring(slash + 1)
        if (ps.isEmpty() || !ps.all { it in '0'..'9' } || ps.length > 3) return null
        val prefix = ps.toInt()
        if (prefix > ip.bits) return null
        return Cidr(ip, prefix)
    }

    /** Treats IPv4-mapped IPv6 networks as IPv4. OPA does the same when it merges networks. */
    private fun normalize(c: Cidr): Cidr =
        if (isV4Mapped(c.ip.bytes) && c.prefix >= 96) Cidr(Ip(c.ip.bytes.copyOfRange(12, 16)), c.prefix - 96) else c

    private fun cidrOrFail(s: String): Cidr = parseCidr(s) ?: throw BuiltinException("invalid CIDR address: $s")

    /** A CIDR, or a bare IP as a network with a single address. */
    private fun cidrOrIp(s: String): Cidr {
        parseIp(s)?.let { return Cidr(it, it.bits) }
        return cidrOrFail(s)
    }

    private fun containsNet(a: Cidr, b: Cidr): Boolean =
        a.ip.isV4 == b.ip.isV4 && a.prefix <= b.prefix && a.contains(b.network)

    private fun intersects(a: Cidr, b: Cidr): Boolean {
        if (a.ip.isV4 != b.ip.isV4) return false
        return if (a.prefix <= b.prefix) a.contains(b.network) else b.contains(a.network)
    }

    /** Like Go's `IP.DefaultMask`. Returns the classful prefix for a bare IPv4 address. */
    private fun defaultPrefix(ip: Ip): Int {
        val first = ip.bytes[0].toInt() and 0xff
        return when {
            first < 0x80 -> 8
            first < 0xC0 -> 16
            else -> 24
        }
    }

    private fun merge(cidrs: List<Cidr>): List<Cidr> {
        val out = ArrayList<Cidr>()
        for ((v4, group) in cidrs.groupBy { it.ip.isV4 }) {
            val bits = if (v4) 32 else 128
            val size = bits / 8
            val ranges = group.map { it.network to it.last }.sortedBy { it.first }
            val merged = ArrayList<Pair<BigInteger, BigInteger>>()
            for (r in ranges) {
                val last = merged.lastOrNull()
                if (last != null && r.first <= last.second.add(BigInteger.ONE)) {
                    if (r.second > last.second) merged[merged.size - 1] = last.first to r.second
                } else merged += r
            }
            for ((start0, end) in merged) {
                var start = start0
                while (start <= end) {
                    var prefix = bits
                    // Make the block larger while it stays aligned and in the range.
                    while (prefix > 0) {
                        val p = prefix - 1
                        val blockSize = BigInteger.ONE.shiftLeft(bits - p)
                        if (start.mod(blockSize).signum() != 0) break
                        if (start.add(blockSize).subtract(BigInteger.ONE) > end) break
                        prefix = p
                    }
                    out += Cidr(Ip(toBytes(start, size)), prefix)
                    start = start.add(BigInteger.ONE.shiftLeft(bits - prefix))
                }
            }
        }
        return out
    }

    private fun elements(v: Value, operand: Int): List<Pair<Value, String>> {
        fun addr(x: Value): String = when {
            x is Str -> x.value
            x is Arr && x.size > 0 && x[0] is Str -> (x[0] as Str).value
            else -> throw BuiltinException("operand $operand: element must be string or non-empty array")
        }
        return when (v) {
            is Str -> listOf(v to v.value)
            is Arr -> v.items.mapIndexed { i, x -> Num(i) as Value to addr(x) }
            is SetV -> v.map { x -> x to addr(x) }
            is Obj -> v.entries.map { (k, x) -> k to addr(x) }
            else -> throw typeError(operand, v, "string", "array", "set", "object")
        }
    }

    val all = listOf(
        Builtin("net.cidr_contains", Type.function(Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args ->
            val a = cidrOrFail(args.str(0))
            Bool(containsNet(a, cidrOrIp(args.str(1))))
        },
        Builtin("net.cidr_intersects", Type.function(Type.STRING, Type.STRING, result = Type.BOOLEAN)) { args ->
            Bool(intersects(cidrOrFail(args.str(0)), cidrOrFail(args.str(1))))
        },
        Builtin("net.cidr_is_valid", Type.function(Type.STRING, result = Type.BOOLEAN)) { args -> Bool(parseCidr(args.str(0)) != null) },
        Builtin("net.cidr_expand", Type.function(Type.STRING, result = Type.setOf(Type.STRING))) { args ->
            val s = args.str(0)
            val c = parseCidr(s) ?: throw BuiltinException("invalid CIDR address: $s")
            val size = c.ip.bytes.size
            val out = ArrayList<Value>()
            var x = c.network
            while (x <= c.last) { out += Str(format(toBytes(x, size))); x = x.add(BigInteger.ONE) }
            SetV(out)
        },
        Builtin("net.cidr_contains_matches", Type.function(Type.anyOf(Type.STRING, Type.arrayOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY))), Type.objectOf(Type.STRING, Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY)))), Type.anyOf(Type.STRING, Type.arrayOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY))), Type.objectOf(Type.STRING, Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY)))), result = Type.setOf(ArrayType(listOf(Type.ANY, Type.ANY), null)))) { args ->
            val a = elements(args[0], 1)
            val bs = elements(args[1], 2)
            val out = ArrayList<Value>()
            for ((ka, sa) in a) {
                val ca = cidrOrFail(sa)
                for ((kb, sb) in bs) if (containsNet(ca, cidrOrIp(sb))) out.add(Arr(listOf(ka, kb)))
            }
            SetV(out)
        },
        Builtin("net.cidr_merge", Type.function(Type.anyOf(Type.arrayOf(Type.anyOf(Type.STRING)), Type.setOf(Type.STRING)), result = Type.setOf(Type.STRING))) { args ->
            val items: List<Value> = when (val v = args[0]) {
                is Arr -> v.items
                is SetV -> v.toList()
                else -> throw typeError(1, v, "array", "set")
            }
            val cidrs: List<Cidr> = items.map { x: Value ->
                val s = (x as? Str)?.value ?: throw OperandTypeException("operand 1 must be array of strings but got array containing ${x.typeName}")
                if (s.contains('/')) normalize(parseCidr(s) ?: throw BuiltinException("invalid CIDR address: $s"))
                else {
                    val ip: Ip = parseIp(s) ?: throw BuiltinException("IPv4 invalid: $s")
                    if (!ip.isV4 && !isV4Mapped(ip.bytes)) throw BuiltinException("IPv6 invalid: needs prefix length")
                    val v4 = if (ip.isV4) ip else Ip(ip.bytes.copyOfRange(12, 16))
                    Cidr(v4, defaultPrefix(v4))
                }
            }
            SetV(merge(cidrs).map { Str(it.toString()) })
        },
        Builtin("net.lookup_ip_addr", Type.function(Type.STRING, result = Type.setOf(Type.STRING))) { args ->
            val s = args.str(0)
            parseIp(s)?.let { return@Builtin SetV.of(Str(it.toString())) }
            val addrs = try { java.net.InetAddress.getAllByName(s) } catch (e: Exception) { throw BuiltinException("lookup $s: no such host") }
            SetV(addrs.map { Str(format(it.address)) })
        },
    )
}
