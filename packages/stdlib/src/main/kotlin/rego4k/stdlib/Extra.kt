package rego4k.stdlib

import rego4k.builtins.*
import rego4k.encodings.*
import java.math.BigDecimal
import java.math.BigInteger
import rego4k.values.*
import rego4k.stdlib.go.GoTime
import rego4k.stdlib.codepoints.cps


internal object Extra {
    val all = listOf(
        Builtin("strings.split_n", 3) { args ->
            val s = args.str(0)
            val d = args.str(1)
            val n = args.int(2)
            val parts = if (d.isEmpty()) s.cps().map { String(Character.toChars(it)) } else s.split(d)
            val sel = when {
                n == 0 -> emptyList()
                n > 0 -> parts.take(n)
                else -> parts.takeLast(-n)
            }
            Arr(sel.map { Str(it) })
        },
        Builtin("test.sleep", 1) { args ->
            val ns = GoTime.parseDuration(args.str(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )

}
