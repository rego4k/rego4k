package rego4k.examples.docs.queries

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.budgets.Budget
import rego4k.builtins.Builtins
import rego4k.compile
import rego4k.engines.standard
import rego4k.errors.RegoException
import rego4k.builtins.contexts.ProvidedValues
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.examples.policies
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import rego4k.values.Value
import java.time.Instant
import rego4k.re2.Re2Engine
import kotlin.time.Duration.Companion.seconds

/** The input of a viewer who reads, as the guides use it. */
val viewerReads: Value = Value.of("method" to "GET", "user" to Value.of("roles" to listOf("viewer")))

/** The results of the forms of a query, for a viewer who reads. */
fun forms(): List<Any?> {
    val policy = Rego.standard(Re2Engine).compile(policies)
    val input = viewerReads
    // example docs-queries-forms
    // true
    val allowed = policy.allowed("data.authz.allow", input)
    // {"the user is not an admin"}
    val reasons = policy.eval("data.authz.reasons", input)
    // [{reason="the user is not an admin"}]
    val solutions = policy.query("some reason in data.authz.reasons", input)
    // parse and compile one time ...
    val allow = policy.prepare("data.authz.allow")
    // ... and evaluate for each request
    val again = allow.allowed(input)
    // example end
    return listOf(allowed, reasons, solutions, again)
}

/** The parts of the result of a query that reads the time, at a time that the caller gives. */
fun resultAt(time: Instant): Triple<List<List<Value>>, ProvidedValues, Boolean> {
    val source = "package hours\n\nhour := time.clock([time.now_ns(), \"UTC\"])[0]\n"
    // example docs-queries-result
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib)
    val hour = rego.compile(RegoFileName("hours.rego") to RegoFile(source))
        .prepare("data.hours.hour")
    val result = hour.result(timestamp = time)
    // [[9]]: the value of each expression, for each solution
    val values = result.expressions
    // ProvidedValues(time=2026-01-15T09:30:00Z): what the query read
    val provided = result.provided
    // true: the same time gives the same result
    val reproducible = !result.calledImpureBuiltin
    // example end
    return Triple(values, provided, reproducible)
}

/** The error of a builtin, first as an undefined value, then as a [RegoException]. */
fun builtinError(): Pair<Value?, RegoException> {
    val policy = Rego.standard(Re2Engine).compile(RegoFileName("numbers.rego") to RegoFile("package numbers\n\nn := to_number(input.text)\n"))
    val input = Value.of("text" to "twelve")
    // example docs-queries-errors
    // null: the builtin error makes n undefined
    val undefined = policy.eval("data.numbers.n", input)
    val error = try {
        policy.prepare("data.numbers.n").result(input, strictBuiltinErrors = true)
        throw IllegalStateException("the query must fail")
    } catch (e: RegoException) {
        // eval_builtin_error: to_number: ...
        e
    }
    // example end
    return undefined to error
}

/** The error of a query that uses more than its budget, and the value of the same query with a larger budget. */
fun budgetExceeded(): Pair<RegoException, Value?> {
    val source = "package loops\n\nn := count(numbers.range(1, input.size))\n"
    val input = Value.of(mapOf("size" to 1_000_000_000))
    // example docs-queries-budget
    val rego = Rego(
        Builtins.Pure.stdlib(Re2Engine),
        budget = Budget(time = 2.seconds, steps = 1_000_000),
    )
    val n = rego.compile(RegoFileName("loops.rego") to RegoFile(source))
        .prepare("data.loops.n")
    val error = try {
        n.result(input)
        throw IllegalStateException("the query must fail")
    } catch (e: RegoException) {
        // eval_cancel_error: caller cancelled query execution: the evaluation
        // used more than 1000000 steps
        e
    }
    // a budget for one query replaces the budget of the Rego
    val small = Value.of(mapOf("size" to 3))
    val three = n.result(small, budget = Budget(steps = 100)).expressions
    // example end
    return error to three.single().single()
}

/** The lines of `opa eval --explain full` for a viewer who deletes. */
fun explanation(): List<String> {
    val policy = Rego.standard(Re2Engine).compile(policies)
    val input = Value.of("method" to "DELETE", "user" to Value.of("roles" to listOf("viewer")))
    // example docs-queries-trace
    val events = ArrayList<TraceEvent>()
    policy.query("data.authz.allow", input, tracer = events::add)
    // the lines of `opa eval --explain full --format pretty`
    val lines = Explanation.FULL.lines(events)
    // example end
    return lines
}
