package rego4k.stdlib.tracing

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The builtin `trace`. It accepts a string and has no effect, because rego4k does not record a trace. */
internal object Tracing {
    val all = listOf(
        Builtin.Pure("trace", Type.function("note" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Emits `note` as a `Note` event in the query explanation. Query explanations show the exact expressions evaluated by OPA during policy execution. For example, `trace(\"Hello There!\")` includes `Note \"Hello There!\"` in the query explanation. To include variables in the message, use `sprintf`. For example, `person := \"Bob\"; trace(sprintf(\"Hello There! %v\", [person]))` will emit `Note \"Hello There! Bob\"` inside of the explanation.") { args -> args.str(0); Bool.TRUE },
    )
}
