package rego4k.evaluator

import rego4k.values.Value
import java.time.Instant

/**
 * The result of one query: one map of bindings for each of the [solutions], the [timestamp] that the builtins got, and
 * whether the query [calledImpureBuiltin].
 *
 * If [calledImpureBuiltin] is false, the same policy, input, data and timestamp give the same solutions. If it is true,
 * the solutions can also depend on randomness, the network, the host or the time zone data (see `Builtin.Impure`).
 * A call counts if the evaluator called the impure builtin, also if the call gave an error or no value. A call that a
 * `with` replaces does not count, because the evaluator does not call the builtin.
 */
class QueryResult(val solutions: List<Map<String, Value>>, val timestamp: Instant, val calledImpureBuiltin: Boolean)
