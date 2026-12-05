package rego4k.impure.net

import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.calls.CallFilter
import rego4k.builtins.str
import rego4k.stdlib.go.net.ipString
import rego4k.stdlib.go.net.parseIp
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.SetV
import rego4k.values.Str

/**
 * `net.lookup_ip_addr`. It is impure, because it calls the DNS of the host. As in OPA, an IP address needs no lookup. A
 * record of a call holds the name and the addresses.
 */
object Net {
    val all = listOf(
        Builtin.Impure("net.lookup_ip_addr", Type.function("name" to ScalarType.STRING, result = "addrs" to Type.setOf(ScalarType.STRING)), record = CallFilter.keepArgs(0), description = "Returns the set of IP addresses (both v4 and v6) that the passed-in `name` resolves to using the standard name resolution mechanisms available.") { args ->
            val s = args.str(0)
            parseIp(s)?.let { return@Impure SetV.of(Str(ipString(it))) }
            val addrs = try { java.net.InetAddress.getAllByName(s) } catch (e: Exception) { throw BuiltinException("lookup $s: no such host") }
            SetV(addrs.map { Str(ipString(it.address)) })
        },
    )
}
