package rego4k.fuzz.engines

import rego4k.fuzz.comparison.residualRows
import rego4k.values.Value
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome
import rego4k.values.Obj
import rego4k.values.Str
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import rego4k.re2.Re2Engine
import rego4k.full.stdlib

/**
 * Evaluates a case in rego4k, with the full OPA library. The regex builtins use RE2 (`Re2Engine`), as OPA does,
 * because `java.util.regex` differs from RE2 in known ways. The engine reads the input and the data with `JsonReader`,
 * and writes each solution with `JsonWriter`, as an application does. Thus the comparison also examines the JSON code
 * of rego4k. As the engines of OPA, the engine does not change the query (see [OpaServer]).
 * A case with unknowns runs with `Rego.Policy.partial`. Its outcome holds the residual queries and the support modules
 * (see [residualRows]). If the case is strict, a builtin error stops the query.
 *
 * The evaluator does not stop when the thread is interrupted. Thus, if an evaluation takes more than
 * [TIMEOUT_SECONDS], the engine leaves the thread and continues on a new thread. The outcome is `rego4k_timeout`.
 */
class Rego4kEngine : Engine {
    private val rego = Rego(Builtins.stdlib(Re2Engine))
    private var executor = executor()

    private fun executor(): ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(null, r, "rego4k", 512L * 1024 * 1024).apply { isDaemon = true } }

    override fun eval(case: FuzzCase): Outcome {
        val future = executor.submit<Outcome> { outcome(rego, case) }
        return try {
            future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            executor.shutdownNow()
            executor = executor()
            Outcome.Failure("rego4k_timeout", "no result after $TIMEOUT_SECONDS s")
        }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 5L
    }
}

/**
 * Evaluates the [case] with [rego], on this thread. An exception that is not a [RegoException] is a fault of rego4k. Its
 * outcome is a [Outcome.Failure] with the code `rego4k_crash`.
 */
fun outcome(rego: Rego, case: FuzzCase): Outcome = try {
    val policy = rego.compile(case.modules.withIndex().associate { (i, m) -> RegoFileName("m$i.rego") to RegoFile(m) })
    if (case.unknowns != null) {
        val result = policy.partial(case.query, case.input?.let(JsonReader::parse), JsonReader.parse(case.data), case.unknowns, case.options)
        fun json(values: List<Value>) = values.map { Json.parse(JsonWriter.write(it).toString()) }
        return Outcome.Solutions(residualRows(case.query, json(result.queriesJson()), json(result.supportJson())))
    }
    Outcome.Solutions(bindingRows(policy.query(case.query, case.input?.let(JsonReader::parse), JsonReader.parse(case.data), case.strict)))
} catch (e: Throwable) {
    failure(e)
}

/**
 * The outcome of the [prepared] query with the [input], [data] and [strict] flag, as [outcome] gives it for a fresh
 * compile. It catches an exception, so many threads can share one [prepared] query and compare their outcomes.
 */
fun outcome(prepared: Rego.Policy.Prepared, input: Value?, data: Value, strict: Boolean): Outcome = try {
    Outcome.Solutions(bindingRows(prepared.eval(input, data, strict)))
} catch (e: Throwable) {
    failure(e)
}

/** Each solution as the canonical JSON of its bindings, without the vars that the compiler makes (`$...` and `__localq...`). */
private fun bindingRows(solutions: List<Map<String, Value>>): List<String> = solutions.map { row ->
    val bindings = Obj(row.filterKeys { !it.startsWith("$") && !it.startsWith("__localq") }.map { (k, v) -> Str(k) to v })
    Json.parse(JsonWriter.write(bindings).toString()).text()
}

/** The outcome of an exception: a [RegoException] keeps its code, and any other exception is a `rego4k_crash`. */
private fun failure(e: Throwable): Outcome = when (e) {
    is RegoException -> Outcome.Failure(e.code, e.message)
    is Exception, is StackOverflowError, is OutOfMemoryError -> Outcome.Failure("rego4k_crash", e.toString())
    else -> throw e
}
