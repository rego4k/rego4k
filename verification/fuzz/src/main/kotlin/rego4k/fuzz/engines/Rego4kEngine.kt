package rego4k.fuzz.engines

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
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.re2.re2
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.yaml.yaml
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Evaluates a case in rego4k, with the full OPA library. The regex builtins use RE2 (`Builtins.re2`), as OPA does,
 * because `java.util.regex` differs from RE2 in known ways. The engine reads the input and the data with `JsonReader`,
 * and writes each solution with `JsonWriter`, as an application does. Thus the comparison also examines the JSON code
 * of rego4k. As the engines of OPA, the engine does not change the query (see [OpaServer]).
 * If the case is strict, a builtin error stops the query. An exception that is not a [RegoException] is a bug
 * in rego4k. Its outcome is a [Outcome.Failure] with the code `rego4k_crash`.
 *
 * The evaluator does not stop when the thread is interrupted. Thus, if an evaluation takes more than
 * [TIMEOUT_SECONDS], the engine leaves the thread and continues on a new thread. The outcome is `rego4k_timeout`.
 */
class Rego4kEngine : Engine {
    private val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml + Builtins.re2)
    private var executor = executor()

    private fun executor(): ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(null, r, "rego4k", 512L * 1024 * 1024).apply { isDaemon = true } }

    override fun eval(case: FuzzCase): Outcome {
        val future = executor.submit<Outcome> { evalNow(case) }
        return try {
            future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            executor.shutdownNow()
            executor = executor()
            Outcome.Failure("rego4k_timeout", "no result after $TIMEOUT_SECONDS s")
        }
    }

    private fun evalNow(case: FuzzCase): Outcome = try {
        val policy = rego.compile(case.modules.withIndex().associate { (i, m) -> RegoFileName("m$i.rego") to RegoFile(m) })
        val rows = policy.query(case.query, case.input?.let(JsonReader::parse), JsonReader.parse(case.data), case.strict).map { row ->
            val bindings = Obj(row.filterKeys { !it.startsWith("$") && !it.startsWith("__localq") }.map { (k, v) -> Str(k) to v })
            Json.parse(JsonWriter.write(bindings).toString()).text()
        }
        Outcome.Solutions(rows)
    } catch (e: RegoException) {
        Outcome.Failure(e.code, e.message)
    } catch (e: Exception) {
        Outcome.Failure("rego4k_crash", e.toString())
    } catch (e: StackOverflowError) {
        Outcome.Failure("rego4k_crash", e.toString())
    } catch (e: OutOfMemoryError) {
        Outcome.Failure("rego4k_crash", e.toString())
    }

    private companion object {
        const val TIMEOUT_SECONDS = 5L
    }
}
