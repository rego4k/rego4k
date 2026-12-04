package rego4k.examples.divergences

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.compile
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Value
import rego4k.re2.Re2Engine

/**
 * The fragments of Rego of the page "Divergences from OPA" (`site/content/pages/divergences.md`). The tests of this
 * package evaluate each fragment with rego4k, and check the result of rego4k that the page states. The tests of
 * `rego4k-builtins-stdlib-impure` (`cases/`) check the results of OPA.
 */
object Fragments {
    /** The engine of the fragments: the pure and the provided builtins of OPA's library. */
    val rego: Rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided)

    /** The [module], compiled alone as `fragment.rego`. */
    fun policy(module: String): Rego.Policy = rego.compile(RegoFileName("fragment.rego") to RegoFile(module))

    /** The solutions of the [query], with no modules. */
    fun solutions(query: String, input: Value? = null, data: Value = Obj.EMPTY): List<Map<String, Value>> =
        rego.compile(emptyMap()).query(query, input, data)

    /**
     * The events of the trace of the [query] on the [module]. If the evaluation stops with an error, the events end at
     * the error.
     */
    fun trace(module: String, query: String, input: Value? = null, strictBuiltinErrors: Boolean = false): List<TraceEvent> {
        val events = ArrayList<TraceEvent>()
        try {
            policy(module).query(query, input, strictBuiltinErrors = strictBuiltinErrors, tracer = events::add)
        } catch (_: RegoException) {
            // The trace ends at the error.
        }
        return events
    }

    /** The lines of the [fragment] without the lines that hold only a comment, each without its comment. */
    fun code(fragment: String): List<String> =
        fragment.lines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
}
