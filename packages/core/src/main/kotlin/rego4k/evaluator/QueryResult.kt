package rego4k.evaluator

import rego4k.builtins.contexts.ProvidedValues
import rego4k.values.Value

/**
 * The result of one query: one map of bindings for each of the [solutions], the [provided] values that the query read,
 * and whether the query [calledImpureBuiltin].
 *
 * If [calledImpureBuiltin] is false, the same policy, input, data and [provided] values give the same solutions. If it
 * is true, the solutions can also depend on randomness or the network (see `Builtin.Impure`). A call counts if the
 * evaluator called the impure builtin, also if the call gave an error or no value. A call that a `with` replaces does
 * not count, because the evaluator does not call the builtin. In the same way, a provided value counts only if a
 * builtin read it.
 */
class QueryResult(val solutions: List<Map<String, Value>>, val provided: ProvidedValues, val calledImpureBuiltin: Boolean)
