package rego4k.stdlib.tracing

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The builtin `trace`. It accepts a string and has no effect, because rego4k does not record a trace. */
internal object Tracing {
    val all = listOf(
        Builtin.Pure("trace", Type.function("note" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args -> args.str(0); Bool.TRUE },
    )
}
