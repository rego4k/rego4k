package rego4k.examples.docs.queries

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.compile
import rego4k.engines.standard
import rego4k.errors.RegoException
import rego4k.builtins.contexts.ProvidedValues
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.examples.policies
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Value
import java.time.Instant
import rego4k.re2.Re2Engine

/** The input of a viewer who reads, as the guides use it. */
val viewerReads: Value = Value.of(mapOf("method" to "GET", "user" to mapOf("roles" to listOf("viewer"))))

/** The results of the forms of a query, for a viewer who reads. */
fun forms(): List<Any?> {
    val policy = Rego.standard(Re2Engine).compile(policies)
    val input = viewerReads
    // example docs-queries-forms
    val allowed = policy.allowed("data.authz.allow", input)                  // true
    val reasons = policy.eval("data.authz.reasons", input)                   // {"the user is not an admin"}
    val solutions = policy.query("some reason in data.authz.reasons", input) // [{reason="the user is not an admin"}]
    val allow = policy.prepare("data.authz.allow")                           // parse and compile one time ...
    val again = allow.allowed(input)                                         // ... and evaluate for each request
    // example end
    return listOf(allowed, reasons, solutions, again)
}

/** The parts of the result of a query that reads the time, at a time that the caller gives. */
fun resultAt(time: Instant): Triple<List<List<Value>>, ProvidedValues, Boolean> {
    val source = "package hours\n\nhour := time.clock([time.now_ns(), \"UTC\"])[0]\n"
    // example docs-queries-result
    val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided)
    val hour = rego.compile(RegoFileName("hours.rego") to RegoFile(source)).prepare("data.hours.hour")
    val result = hour.result(timestamp = time)
    val values = result.expressions                 // [[9]]: the value of each expression, for each solution
    val provided = result.provided                  // ProvidedValues(time=2026-01-15T09:30:00Z): what the query read
    val reproducible = !result.calledImpureBuiltin  // true: the same time gives the same result
    // example end
    return Triple(values, provided, reproducible)
}

/** The error of a builtin, first as an undefined value, then as a [RegoException]. */
fun builtinError(): Pair<Value?, RegoException> {
    val policy = Rego.standard(Re2Engine).compile(RegoFileName("numbers.rego") to RegoFile("package numbers\n\nn := to_number(input.text)\n"))
    val input = Value.of(mapOf("text" to "twelve"))
    // example docs-queries-errors
    val undefined = policy.eval("data.numbers.n", input)                     // null: the builtin error makes n undefined
    val error = try {
        policy.prepare("data.numbers.n").result(input, strictBuiltinErrors = true)
        throw IllegalStateException("the query must fail")
    } catch (e: RegoException) {
        e                                                                    // eval_builtin_error: to_number: ...
    }
    // example end
    return undefined to error
}

/** The lines of `opa eval --explain full` for a viewer who deletes. */
fun explanation(): List<String> {
    val policy = Rego.standard(Re2Engine).compile(policies)
    val input = Value.of(mapOf("method" to "DELETE", "user" to mapOf("roles" to listOf("viewer"))))
    // example docs-queries-trace
    val events = ArrayList<TraceEvent>()
    policy.query("data.authz.allow", input, tracer = events::add)
    val lines = Explanation.FULL.lines(events)         // the lines of `opa eval --explain full --format pretty`
    // example end
    return lines
}
