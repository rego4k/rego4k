package rego4k.stdlib.net

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigInteger

/** The tests of the CIDR functions of [Net], with the semantics of Go's `net` package. */
class NetTest {
    private fun bytes(vararg b: Int) = b.map { it.toByte() }

    private fun cidr(s: String) = Net.parseCidr(s)!!

    @Test
    fun `parseCidr masks the address, and format writes the network`() {
        assertEquals("10.0.0.0/24", Net.format(cidr("10.0.0.5/24")))
        assertEquals("2001:db8::/32", Net.format(cidr("2001:db8::1/32")))
        assertNull(Net.parseCidr("10.0.0.0/33"))
        assertNull(Net.parseCidr("10.0.0.0"))
    }

    @Test
    fun `prefixMask and maskIp are Go's CIDRMask and IP Mask`() {
        assertEquals(bytes(255, 240, 0, 0), Net.prefixMask(12, 4).toList())
        assertEquals(bytes(10, 1, 0, 0), Net.maskIp(byteArrayOf(10, 1, 2, 3), Net.prefixMask(16, 4))!!.toList())
        assertNull(Net.maskIp(byteArrayOf(10, 1, 2, 3), Net.prefixMask(16, 8)))
    }

    @Test
    fun `contains and lastIp`() {
        val network = cidr("10.0.0.0/24")
        assertEquals(true, Net.contains(network, byteArrayOf(10, 0, 0, 9)))
        assertEquals(false, Net.contains(network, byteArrayOf(10, 0, 1, 9)))
        assertEquals(bytes(10, 0, 0, 255), Net.lastIp(network).toList())
    }

    @Test
    fun `addressRange and rangeToCidrs give the network again`() {
        val (first, last) = Net.addressRange(cidr("10.0.0.0/24"))
        assertEquals(BigInteger.valueOf(255), last - first)
        assertEquals(listOf("10.0.0.0/24"), Net.rangeToCidrs(first, last))
    }

    @Test
    fun `merge joins the networks that touch`() {
        assertEquals(listOf("10.0.0.0/24"), Net.merge(listOf(cidr("10.0.0.0/25"), cidr("10.0.0.128/25"))))
        assertEquals(listOf("10.0.0.0/25", "10.0.2.0/25"), Net.merge(listOf(cidr("10.0.2.0/25"), cidr("10.0.0.0/25"))))
    }
}
