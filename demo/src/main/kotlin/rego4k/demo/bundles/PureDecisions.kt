package rego4k.demo.bundles

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.caches.RegoCache
import rego4k.errors.RegoException
import rego4k.provided.stdlib
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Value
import rego4k.yaml.yaml

/**
 * Evaluates the decisions of the bundles with the [rego] of only the pure and the provided builtins
 * (`Rego(..., pure = true)`). Such an engine refuses each impure builtin, so it does not compile a policy that calls
 * one, for example `http.send` in the bundle `expenses`. The decision server of the demo has all the builtins.
 */
class PureDecisions(private val rego: Rego = PURE) {
    /**
     * The [query] of the [bundle] for the [input]: the value of the query as `{"result": ...}`, `{}` if it is undefined,
     * or the error of the engine.
     */
    fun of(bundle: Bundle, query: String, input: Value?): PureDecision = try {
        val output = bundle.compile(rego).prepare(query).result(input, bundle.data(rego)).expressions.singleOrNull()?.singleOrNull()
        PureDecision.Output(output?.let { Obj.of("result" to it) } ?: Obj.EMPTY)
    } catch (e: RegoException) {
        PureDecision.Refused(e.report)
    } catch (e: BundleException) {
        PureDecision.Refused(e.message ?: e.toString())
    }

    companion object {
        /** The engine with the pure and the provided builtins of OPA, with RE2 as the regex engine, and YAML for the `# METADATA` blocks. */
        val PURE = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.yaml, cache = RegoCache(), pure = true)
    }
}

/** The decision of a pure engine: its [Output], or the error that [Refused] it. */
sealed interface PureDecision {
    /** The [value] of the decision, as the Data API gives it: `{"result": ...}`, or `{}` if it is undefined. */
    class Output(val value: Value) : PureDecision

    /** The engine refused the policy or the query, with the [error] of the engine. */
    class Refused(val error: String) : PureDecision
}
