package rego4k.evaluator.contexts

import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The replacement that a `with` gives for a function or a builtin. [Ctx.functionOverrides] holds it, by function name.
 *
 * ```rego
 * many if count(input.items) > 2 with count as 3
 * # count -> Constant(3). Each call of `count` gives 3. The evaluator evaluates the args, but does not use them.
 *
 * allow if data.example.check(input.user) with data.example.check as mock_check
 * # data.example.check -> Function("data.example.mock_check"). Each call goes to the replacement, with the same args.
 * ```
 */
@Rego4kVolatile sealed interface FunctionOverride {
    data class Constant(val value: Value) : FunctionOverride

    /** The [name] of the replacement: a builtin, for example `concat`, or a user function, for example `data.example.mock_check`. */
    data class Function(val name: String) : FunctionOverride
}
