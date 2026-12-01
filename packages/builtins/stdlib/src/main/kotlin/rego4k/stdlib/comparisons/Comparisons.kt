package rego4k.stdlib.comparisons

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The comparison builtins: `==`, `!=`, `<`, `<=`, `>` and `>=`. They use the order of Rego values. */
internal object Comparisons {
    private fun cmp(name: String, f: (Int) -> Boolean) = Builtin.Pure(name, Type.function("x" to Type.ANY, "y" to Type.ANY, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(f(args[0].compareTo(args[1]))) }

    val all = listOf(
        Builtin.Pure("equal", Type.function("x" to Type.ANY, "y" to Type.ANY, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(args[0] == args[1]) },
        Builtin.Pure("neq", Type.function("x" to Type.ANY, "y" to Type.ANY, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(args[0] != args[1]) },
        cmp("lt") { it < 0 },
        cmp("lte") { it <= 0 },
        cmp("gt") { it > 0 },
        cmp("gte") { it >= 0 },
    )
}
