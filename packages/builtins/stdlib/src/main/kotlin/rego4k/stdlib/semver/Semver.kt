package rego4k.stdlib.semver

import rego4k.types.Type
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*
import rego4k.values.RegoText

/** The semantic version builtins: `semver.is_valid` and `semver.compare`. */
internal object Semver {
    private val semverRe = Regex(
        "^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-((?:0|[1-9]\\d*|\\d*[a-zA-Z-][0-9a-zA-Z-]*)(?:\\.(?:0|[1-9]\\d*|\\d*[a-zA-Z-][0-9a-zA-Z-]*))*))?(?:\\+([0-9a-zA-Z-]+(?:\\.[0-9a-zA-Z-]+)*))?$"
    )

    private fun semverCompare(a: String, b: String): Int {
        val ma = semverRe.find(a)!!.groupValues
        val mb = semverRe.find(b)!!.groupValues
        for (i in 1..3) {
            val c = BigInteger(ma[i]).compareTo(BigInteger(mb[i]))
            if (c != 0) return c.coerceIn(-1, 1)
        }
        val pa = ma[4]; val pb = mb[4]
        if (pa.isEmpty() && pb.isEmpty()) return 0
        if (pa.isEmpty()) return 1
        if (pb.isEmpty()) return -1
        val xa = pa.split('.'); val xb = pb.split('.')
        for (i in 0 until minOf(xa.size, xb.size)) {
            val na = xa[i].toBigIntegerOrNull(); val nb = xb[i].toBigIntegerOrNull()
            val c = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> xa[i].compareTo(xb[i])
            }
            if (c != 0) return c.coerceIn(-1, 1)
        }
        return xa.size.compareTo(xb.size).coerceIn(-1, 1)
    }

    val all = listOf(
        Builtin("semver.is_valid", Type.function(Type.ANY, result = Type.BOOLEAN)) { args -> Bool((args[0] as? Str)?.value?.let { semverRe.matches(it) } ?: false) },
        Builtin("semver.compare", Type.function(Type.STRING, Type.STRING, result = Type.NUMBER)) { args ->
            val a = args.str(0); val c = args.str(1)
            if (!semverRe.matches(a)) throw BuiltinException("operand 1: string ${RegoText.quote(a)} is not a valid SemVer")
            if (!semverRe.matches(c)) throw BuiltinException("operand 2: string ${RegoText.quote(c)} is not a valid SemVer")
            Num(semverCompare(a, c))
        },
    )
}
