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
        Builtin("test.sleep", 1) { args ->
            val ns = GoTime.parseDuration(args.str(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )

}
