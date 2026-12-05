package rego4k.impure.numbers

import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.calls.CallFilter
import rego4k.builtins.int
import rego4k.builtins.str
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Num

/**
 * `rand.intn`. It is impure, because it gives a random number. One query gives the same number for the same arguments. A
 * record of a call holds `n` and the number, but not `str`, because a policy can put any text in it.
 */
object Numbers {
    val all = listOf(
        Builtin.Impure("rand.intn", Type.function("str" to ScalarType.STRING, "n" to ScalarType.NUMBER, result = "y" to ScalarType.NUMBER), record = CallFilter.keepArgs(1), description = "Returns a random integer between `0` and `n` (`n` exclusive). If `n` is `0`, then `y` is always `0`. For any given argument pair (`str`, `n`), the output will be consistent throughout a query evaluation.") { args ->
            val key = args.str(0)
            val n = Math.abs(args.int(1))
            // The absolute value of the smallest int64 is negative. Go's `rand.Intn` panics for it.
            if (n < 0) throw BuiltinException("invalid argument to Intn")
            memo.getOrPut(Triple("rand.intn", key, n)) {
                Num(if (n == 0L) 0 else java.util.concurrent.ThreadLocalRandom.current().nextLong(n))
            }
        },
    )
}
