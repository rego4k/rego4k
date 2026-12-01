package rego4k.stdlib.net

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*

/**
 * IP address and CIDR builtins, ports of `cidr.go` in OPA with the semantics of Go's `net` package. As in Go, an IP
 * address has 4 or 16 bytes, and an IPv4-mapped IPv6 address (`::ffff:10.0.0.1`) is the same as its IPv4 address.
 * Literals do not cause DNS lookups.
 */
internal object Net {
    private val v4InV6Prefix = ByteArray(12) { if (it >= 10) 0xff.toByte() else 0 }

    /** Go's `net.IPNet`: an IP address and a mask. Their lengths can differ, as in the networks of `net.cidr_merge`. */
    class IpNet(val ip: ByteArray, val mask: ByteArray)

    /** Go's `IP.To4`: the 4 bytes of an IPv4 address, also of an IPv4-mapped IPv6 address, or null. */
    private fun to4(ip: ByteArray): ByteArray? = when {
        ip.size == 4 -> ip
        ip.size == 16 && ip.copyOfRange(0, 12).contentEquals(v4InV6Prefix) -> ip.copyOfRange(12, 16)
        else -> null
    }

    private fun prefixMask(ones: Int, bytes: Int) = ByteArray(bytes) { i -> (0xff00 shr minOf(8, maxOf(0, ones - 8 * i))).toByte() }

    private fun onesOf(mask: ByteArray): Int = mask.sumOf { Integer.bitCount(it.toInt() and 0xff) }

    /** Go's `IP.Mask`. Returns null if the lengths of the address and the mask do not fit. */
    private fun maskIp(ip0: ByteArray, mask0: ByteArray): ByteArray? {
        var ip = ip0
        var mask = mask0
        if (mask.size == 16 && ip.size == 4 && mask.copyOfRange(0, 12).all { it == 0xff.toByte() }) mask = mask.copyOfRange(12, 16)
        if (mask.size == 4 && ip.size == 16 && ip.copyOfRange(0, 12).contentEquals(v4InV6Prefix)) ip = ip.copyOfRange(12, 16)
        if (ip.size != mask.size) return null
        return ByteArray(ip.size) { (ip[it].toInt() and mask[it].toInt()).toByte() }
    }

    /** Go's `networkNumberAndMask`: the address and the mask of [n] with the same length, or null. */
    private fun networkNumberAndMask(n: IpNet): Pair<ByteArray, ByteArray>? {
        val ip = to4(n.ip) ?: n.ip.takeIf { it.size == 16 } ?: return null
        val mask = when (n.mask.size) {
            4 -> if (ip.size != 4) return null else n.mask
            16 -> if (ip.size == 4) n.mask.copyOfRange(12, 16) else n.mask
            else -> return null
        }
        return ip to mask
    }

    /** Go's `IPNet.Contains`. */
    private fun contains(n: IpNet, ip0: ByteArray): Boolean {
        val (nn, m) = networkNumberAndMask(n) ?: return false
        val ip = to4(ip0) ?: ip0
        if (ip.size != nn.size) return false
        return nn.indices.all { (nn[it].toInt() and m[it].toInt()) == (ip[it].toInt() and m[it].toInt()) }
    }

    /** Go's `IP.String`. */
    fun format(ip: ByteArray): String {
        to4(ip)?.let { b -> return b.joinToString(".") { (it.toInt() and 0xff).toString() } }
        val groups = IntArray(8) { ((ip[2 * it].toInt() and 0xff) shl 8) or (ip[2 * it + 1].toInt() and 0xff) }
        // The longest run of zero groups, with a length of 2 or more, becomes "::". The first run wins a tie.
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

    /** Go's `IPNet.String`. */
    private fun format(n: IpNet): String {
        val (nn, m) = networkNumberAndMask(n) ?: return "<nil>"
        return format(nn) + "/" + onesOf(m)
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

    /**
     * Go's `netip.ParseAddr` without a zone: 4 bytes for IPv4, 16 bytes for IPv6. `net.ParseIP` and `net.ParseCIDR`
     * reject an address with a zone such as `%eth0`.
     */
    private fun parseAddr(s: String): ByteArray? = when {
        s.contains('%') -> null
        s.contains(':') -> parseV6(s)
        else -> parseV4(s)
    }

    /** Go's `net.ParseIP`: the address with 16 bytes, or null. */
    fun parseIp(s: String): ByteArray? = parseAddr(s)?.let { if (it.size == 4) v4InV6Prefix + it else it }

    /** Go's `net.ParseCIDR`: the network, with its address masked. The prefix length has decimal digits. */
    private fun parseCidr(s: String): IpNet? {
        val slash = s.indexOf('/')
        if (slash < 0) return null
        val ip = parseAddr(s.substring(0, slash)) ?: return null
        val prefix = s.substring(slash + 1)
        if (prefix.isEmpty() || !prefix.all { it in '0'..'9' } || prefix.length > 8) return null
        val ones = prefix.toInt()
        if (ones > ip.size * 8) return null
        val mask = prefixMask(ones, ip.size)
        return IpNet(maskIp(ip, mask)!!, mask)
    }

    private fun cidrOrFail(s: String): IpNet = parseCidr(s) ?: throw BuiltinException("invalid CIDR address: $s")

    /** OPA's `getNetFromOperand`. As in OPA, the message of a wrong type names operand 1 also for operand 2. */
    private fun netOperand(v: Value): IpNet = cidrOrFail((v as? Str)?.value ?: throw typeError(1, v, "string"))

    /** OPA's `getLastIP`: the last address of the network. */
    private fun lastIp(n: IpNet): ByteArray =
        ByteArray(n.ip.size) { (n.ip[it].toInt() or n.mask[it].toInt().inv()).toByte() }

    private fun isPlainIpv6(n: IpNet) = n.ip.size == 16 && n.mask.size == 16 && to4(n.ip) == null

    /** OPA's `builtinNetCIDRContains`: [b] is an IP address or a network. */
    private fun cidrContains(aValue: Value, bValue: Value): Boolean {
        val a = netOperand(aValue)
        val b = (bValue as? Str)?.value ?: throw typeError(1, bValue, "string")
        parseIp(b)?.let { return contains(a, it) }
        val bNet = parseCidr(b) ?: throw BuiltinException("not a valid textual representation of an IP address or CIDR: $b")
        if (isPlainIpv6(a) && isPlainIpv6(bNet)) return onesOf(a.mask) <= onesOf(bNet.mask) && maskIp(bNet.ip, a.mask).contentEquals(a.ip)
        return contains(a, bNet.ip) && contains(a, lastIp(bNet))
    }

    /** OPA's `evalNetCIDRContainsMatchesOperand`: the CIDRs of an operand, each with its key. The elements are read lazily. */
    private fun cidrMatchTerms(v: Value, operand: Int): Sequence<Pair<Value, Value>> {
        fun cidr(x: Value): Value = when {
            x is Str -> x
            x is Arr && x.size > 0 -> x[0]
            else -> throw BuiltinException("operand $operand: element must be string or non-empty array")
        }
        return when (v) {
            is Str -> sequenceOf(v to v)
            is Arr -> v.items.asSequence().mapIndexed { i, x -> cidr(x) to Num(i) }
            is SetV -> v.asSequence().map { cidr(it) to it }
            is Obj -> v.entries.asSequence().map { (k, x) -> cidr(x) to k }
            else -> emptySequence()
        }
    }

    /** OPA's `generateIPNet`: a network, or an IPv4 address with its classful mask (Go's `IP.DefaultMask`). */
    private fun mergeNetwork(v: Value): IpNet {
        val s = (v as? Str)?.value ?: throw BuiltinException("element must be string")
        val ip = parseIp(s) ?: return cidrOrFail(s)
        val v4 = to4(ip) ?: throw BuiltinException("IPv6 invalid: needs prefix length")
        val first = v4[0].toInt() and 0xff
        return IpNet(ip, prefixMask(if (first < 0x80) 8 else if (first < 0xC0) 16 else 24, 4))
    }

    /** The first and the last address of [n] as 128-bit numbers, with IPv4 as IPv4-mapped IPv6 (OPA's `GetAddressRange`). */
    private fun addressRange(n: IpNet): Pair<BigInteger, BigInteger> {
        val (nn, m) = networkNumberAndMask(n)!!
        val first = maskIp(nn, m)!!.let { if (it.size == 4) v4InV6Prefix + it else it }
        val last = ByteArray(16) { i -> (first[i].toInt() or (m.getOrNull(i - (16 - m.size))?.toInt()?.inv() ?: 0)).toByte() }
        return BigInteger(1, first) to BigInteger(1, last)
    }

    /**
     * OPA's `evalNetCIDRMerge`: the ranges of the networks that touch or overlap become one range. A range of one
     * network keeps that network. Another range becomes the fewest CIDR blocks that cover it.
     */
    private fun merge(networks: List<IpNet>): List<String> {
        val merged = networks.map { addressRange(it).let { (first, last) -> Triple(first, last, it as IpNet?) } }
            .sortedWith(compareBy({ it.second }, { it.first })).toMutableList()
        // As OPA's `mergeCIDRs`: from the last range to the first, a range that starts at most 1 after the end of
        // the range before it joins that range.
        for (i in merged.size - 1 downTo 1) {
            val (first, last, _) = merged[i]
            val before = merged[i - 1]
            if (previousIp(first) <= before.second) {
                merged[i - 1] = Triple(minOf(before.first, first), last, null)
                merged.removeAt(i)
            }
        }
        return merged.flatMap { (first, last, network) -> if (network != null) listOf(format(network)) else rangeToCidrs(first, last) }
    }

    /** OPA's `GetPreviousIP`: the address before [ip], but the first IPv4 and the first IPv6 address stay the same. */
    private fun previousIp(ip: BigInteger): BigInteger =
        if (ip.signum() == 0 || ip == BigInteger(1, v4InV6Prefix + ByteArray(4))) ip else ip.subtract(BigInteger.ONE)

    /** The [size] bytes of the number [v], big-endian. */
    private fun toBytes(v: BigInteger, size: Int): ByteArray {
        val raw = v.toByteArray()
        val n = minOf(raw.size, size)
        return ByteArray(size).also { System.arraycopy(raw, raw.size - n, it, size - n, n) }
    }

    /** The fewest CIDR blocks that cover the range. A block of IPv4-mapped addresses is an IPv4 block. */
    private fun rangeToCidrs(first: BigInteger, last: BigInteger): List<String> {
        val out = ArrayList<String>()
        var start = first
        while (start <= last) {
            var prefix = 128
            while (prefix > 0) {
                val size = BigInteger.ONE.shiftLeft(128 - (prefix - 1))
                if (start.mod(size).signum() != 0 || start.add(size).subtract(BigInteger.ONE) > last) break
                prefix--
            }
            out += format(IpNet(toBytes(start, 16), prefixMask(prefix, 16)))
            start = start.add(BigInteger.ONE.shiftLeft(128 - prefix))
        }
        return out
    }

    val all = listOf(
        Builtin("net.cidr_contains", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args -> Bool(cidrContains(args[0], args[1])) },
        Builtin("net.cidr_intersects", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            val a = netOperand(args[0])
            val b = netOperand(args[1])
            Bool(contains(a, b.ip) || contains(b, a.ip))
        },
        Builtin("net.cidr_is_valid", Type.function(ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            val s = (args[0] as? Str)?.value ?: return@Builtin Bool.FALSE
            Bool(parseCidr(s) != null)
        },
        Builtin("net.cidr_expand", Type.function(ScalarType.STRING, result = Type.setOf(ScalarType.STRING))) { args ->
            val n = cidrOrFail(args.str(0))
            val out = ArrayList<Value>()
            var x = BigInteger(1, n.ip)
            val last = BigInteger(1, lastIp(n))
            while (x <= last) {
                out += Str(format(toBytes(x, n.ip.size)))
                x = x.add(BigInteger.ONE)
            }
            SetV(out)
        },
        Builtin("net.cidr_contains_matches", Type.function(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.objectOf(ScalarType.STRING, Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY)))), Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.objectOf(ScalarType.STRING, Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY)))), result = Type.setOf(ArrayType(listOf(Type.ANY, Type.ANY), null)))) { args ->
            val out = ArrayList<Value>()
            for ((cidr1, key1) in cidrMatchTerms(args[0], 1)) for ((cidr2, key2) in cidrMatchTerms(args[1], 2)) {
                if (cidrContains(cidr1, cidr2)) out.add(Arr(listOf(key1, key2)))
            }
            SetV(out)
        },
        Builtin("net.cidr_merge", Type.function(Type.anyOf(Type.arrayOf(Type.anyOf(ScalarType.STRING)), Type.setOf(ScalarType.STRING)), result = Type.setOf(ScalarType.STRING))) { args ->
            val items: List<Value> = when (val v = args[0]) {
                is Arr -> v.items
                is SetV -> v.toList()
                else -> throw BuiltinException("operand must be an array")
            }
            SetV(merge(items.map(::mergeNetwork)).map(::Str))
        },
        Builtin("net.lookup_ip_addr", Type.function(ScalarType.STRING, result = Type.setOf(ScalarType.STRING))) { args ->
            val s = args.str(0)
            parseIp(s)?.let { return@Builtin SetV.of(Str(format(it))) }
            val addrs = try { java.net.InetAddress.getAllByName(s) } catch (e: Exception) { throw BuiltinException("lookup $s: no such host") }
            SetV(addrs.map { Str(format(it.address)) })
        },
    )
}
