package rego4k.stdlib.tracing

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/**
 * The builtins of the trace: `trace` and `internal.test_case`. Each gives `true`. With a tracer, the evaluator gives an
 * event for each call: a `Note` for `trace`, and a `TestCase` for `internal.test_case`. A test runner injects calls of
 * `internal.test_case` into the test rules with a ref head, to know the test cases that the rule reaches, as `opa test` does.
 */
object Tracing {
    val all = listOf(
        Builtin.Pure("trace", Type.function("note" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Emits `note` as a `Note` event in the query explanation. Query explanations show the exact expressions evaluated by OPA during policy execution. For example, `trace(\"Hello There!\")` includes `Note \"Hello There!\"` in the query explanation. To include variables in the message, use `sprintf`. For example, `person := \"Bob\"; trace(sprintf(\"Hello There! %v\", [person]))` will emit `Note \"Hello There! Bob\"` inside of the explanation.") { args -> args.str(0); Bool.TRUE },
        Builtin.Pure("internal.test_case", Type.function(Type.arrayOf(Type.ANY), result = ScalarType.BOOLEAN)) { Bool.TRUE },
    )
}
