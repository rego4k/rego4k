package rego4k.stdlib.net

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.net.ipString
import rego4k.stdlib.go.net.parseAddrWithoutZone
import rego4k.stdlib.go.net.parseIp
import rego4k.stdlib.go.net.to4
import rego4k.stdlib.go.net.v4InV6Prefix
import rego4k.optins.Rego4kVolatile

/**
 * IP address and CIDR builtins, ports of `cidr.go` in OPA with the semantics of Go's `net` package. As in Go, an IP
 * address has 4 or 16 bytes, and an IPv4-mapped IPv6 address (`::ffff:10.0.0.1`) is the same as its IPv4 address.
 * Literals do not cause DNS lookups.
 */
object Net {

    /** Go's `net.IPNet`: an IP address and a mask. Their lengths can differ, as in the networks of `net.cidr_merge`. */
    @Rego4kVolatile class IpNet(val ip: ByteArray, val mask: ByteArray)

    /** The mask of [bytes] bytes whose first [ones] bits are 1, as Go's `net.CIDRMask` makes it. */
    @Rego4kVolatile fun prefixMask(ones: Int, bytes: Int) = ByteArray(bytes) { i -> (0xff00 shr minOf(8, maxOf(0, ones - 8 * i))).toByte() }

    private fun onesOf(mask: ByteArray): Int = mask.sumOf { Integer.bitCount(it.toInt() and 0xff) }

    /** Go's `IP.Mask`. Returns null if the lengths of the address and the mask do not fit. */
    @Rego4kVolatile fun maskIp(ip0: ByteArray, mask0: ByteArray): ByteArray? {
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
    @Rego4kVolatile fun contains(n: IpNet, ip0: ByteArray): Boolean {
        val (nn, m) = networkNumberAndMask(n) ?: return false
        val ip = to4(ip0) ?: ip0
        if (ip.size != nn.size) return false
        return nn.indices.all { (nn[it].toInt() and m[it].toInt()) == (ip[it].toInt() and m[it].toInt()) }
    }

    /** Go's `IPNet.String`. */
    @Rego4kVolatile fun format(n: IpNet): String {
        val (nn, m) = networkNumberAndMask(n) ?: return "<nil>"
        return ipString(nn) + "/" + onesOf(m)
    }

    /** Go's `net.ParseCIDR`: the network, with its address masked. The prefix length has decimal digits. */
    @Rego4kVolatile fun parseCidr(s: String): IpNet? {
        val slash = s.indexOf('/')
        if (slash < 0) return null
        val ip = parseAddrWithoutZone(s.substring(0, slash)) ?: return null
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
    @Rego4kVolatile fun lastIp(n: IpNet): ByteArray =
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
    @Rego4kVolatile fun addressRange(n: IpNet): Pair<BigInteger, BigInteger> {
        val (nn, m) = networkNumberAndMask(n)!!
        val first = maskIp(nn, m)!!.let { if (it.size == 4) v4InV6Prefix + it else it }
        val last = ByteArray(16) { i -> (first[i].toInt() or (m.getOrNull(i - (16 - m.size))?.toInt()?.inv() ?: 0)).toByte() }
        return BigInteger(1, first) to BigInteger(1, last)
    }

    /**
     * OPA's `evalNetCIDRMerge`: the ranges of the networks that touch or overlap become one range. A range of one
     * network keeps that network. Another range becomes the fewest CIDR blocks that cover it.
     */
    @Rego4kVolatile fun merge(networks: List<IpNet>): List<String> {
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
    @Rego4kVolatile fun rangeToCidrs(first: BigInteger, last: BigInteger): List<String> {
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
        Builtin.Pure("net.cidr_contains", Type.function("cidr" to ScalarType.STRING, "cidr_or_ip" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Checks if a CIDR or IP is contained within another CIDR. `output` is `true` if `cidr_or_ip` (e.g. `127.0.0.64/26` or `127.0.0.1`) is contained within `cidr` (e.g. `127.0.0.1/24`) and `false` otherwise. Supports both IPv4 and IPv6 notations.") { args -> Bool(cidrContains(args[0], args[1])) },
        Builtin.Pure("net.cidr_intersects", Type.function("cidr1" to ScalarType.STRING, "cidr2" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Checks if a CIDR intersects with another CIDR (e.g. `192.168.0.0/16` overlaps with `192.168.1.0/24`). Supports both IPv4 and IPv6 notations.") { args ->
            val a = netOperand(args[0])
            val b = netOperand(args[1])
            Bool(contains(a, b.ip) || contains(b, a.ip))
        },
        Builtin.Pure("net.cidr_is_valid", Type.function("cidr" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Parses an IPv4/IPv6 CIDR and returns a boolean indicating if the provided CIDR is valid.") { args ->
            val s = (args[0] as? Str)?.value ?: return@Pure Bool.FALSE
            Bool(parseCidr(s) != null)
        },
        Builtin.Pure("net.cidr_expand", Type.function("cidr" to ScalarType.STRING, result = "hosts" to Type.setOf(ScalarType.STRING)), description = "Expands CIDR to set of hosts  (e.g., `net.cidr_expand(\"192.168.0.0/30\")` generates 4 hosts: `{\"192.168.0.0\", \"192.168.0.1\", \"192.168.0.2\", \"192.168.0.3\"}`).") { args ->
            val n = cidrOrFail(args.str(0))
            val out = ArrayList<Value>()
            var x = BigInteger(1, n.ip)
            val last = BigInteger(1, lastIp(n))
            meter.spend((last - x + BigInteger.ONE).min(BigInteger.valueOf(Int.MAX_VALUE.toLong())).toLong())
            while (x <= last) {
                out += Str(ipString(toBytes(x, n.ip.size)))
                x = x.add(BigInteger.ONE)
            }
            SetV(out)
        },
        Builtin.Pure("net.cidr_contains_matches", Type.function("cidrs" to Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.objectOf(ScalarType.STRING, Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY)))), "cidrs_or_ips" to Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.objectOf(ScalarType.STRING, Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY)))), result = "output" to Type.setOf(ArrayType(listOf(Type.ANY, Type.ANY), null))), description = "Checks if collections of cidrs or ips are contained within another collection of cidrs and returns matches. This function is similar to `net.cidr_contains` except it allows callers to pass collections of CIDRs or IPs as arguments and returns the matches (as opposed to a boolean result indicating a match between two CIDRs/IPs).") { args ->
            val out = ArrayList<Value>()
            for ((cidr1, key1) in cidrMatchTerms(args[0], 1)) for ((cidr2, key2) in cidrMatchTerms(args[1], 2)) {
                meter.spend()
                if (cidrContains(cidr1, cidr2)) out.add(Arr(listOf(key1, key2)))
            }
            SetV(out)
        },
        Builtin.Pure("net.cidr_merge", Type.function("addrs" to Type.anyOf(Type.arrayOf(Type.anyOf(ScalarType.STRING)), Type.setOf(ScalarType.STRING)), result = "output" to Type.setOf(ScalarType.STRING)),
            description = "Merges IP addresses and subnets into the smallest possible list of CIDRs (e.g., `net.cidr_merge([\"192.0.128.0/24\", \"192.0.129.0/24\"])` generates `{\"192.0.128.0/23\"}`.This function merges adjacent subnets where possible, those contained within others and also removes any duplicates.\n" +
                "Supports both IPv4 and IPv6 notations. IPv6 inputs need a prefix length (e.g. \"/128\").",
        ) { args ->
            val items: List<Value> = when (val v = args[0]) {
                is Arr -> v.items
                is SetV -> v.toList()
                else -> throw BuiltinException("operand must be an array")
            }
            SetV(merge(items.map(::mergeNetwork)).map(::Str))
        },
    )
}
