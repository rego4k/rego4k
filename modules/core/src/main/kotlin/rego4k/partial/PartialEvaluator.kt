package rego4k.partial

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.compiler.Compiler
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.partial.bindings.Bindings
import rego4k.partial.copypropagation.CopyPropagator
import rego4k.partial.evaluation.Eval
import rego4k.partial.evaluation.TEMPLATE_STRING_NAME
import rego4k.partial.evaluation.Shared
import rego4k.partial.evaluation.eq
import rego4k.partial.forms.OpaForm
import rego4k.partial.forms.OpaNames
import rego4k.partial.forms.OpaNode
import rego4k.partial.saves.InliningControl
import rego4k.partial.saves.SaveSet
import rego4k.partial.terms.exprVars
import rego4k.partial.terms.terms
import rego4k.evaluator.rules.indexes.OpaRewrites
import rego4k.values.Value
import java.util.concurrent.atomic.AtomicReference

/**
 * The partial evaluation of a [query] against a [policy], as OPA's `PartialRun` does it (see "Partial evaluation
 * (design)" in `HANDOFF.md`). [unknowns] are the refs of the unknown documents, for example `input.document`. The
 * builtins get the [builtinContext]. If [strict] is true, an error of a builtin stops the evaluation. The [compiler]
 * examines the types of each residual query and of each body of a support rule, as OPA does. The evaluator drops a body
 * with a type error, because it is never true.
 *
 * The evaluator does not inline the rules at the refs of [disableInlining]. [shallowInlining] and
 * [nondeterministicBuiltins] are the options of [PartialOptions].
 */
class PartialEvaluator(
    private val policy: CompiledPolicy,
    private val builtins: Builtins,
    private val builtinContext: BuiltinContext,
    private val strict: Boolean,
    private val compiler: Compiler,
) {
    fun partial(
        query: CompiledQuery,
        input: Value?,
        data: Value,
        unknowns: List<Ref>,
        disableInlining: List<Ref>,
        shallowInlining: Boolean,
        nondeterministicBuiltins: Boolean,
    ): PartialResult {
        val inlining = InliningControl(shallowInlining, nondeterministicBuiltins)
        if (disableInlining.isNotEmpty()) inlining.push(disableInlining.map { it.terms() }, internal = false)
        val result = AtomicReference<Result<PartialResult>>()
        val thread = Thread(null, { result.set(runCatching { run(query, input, data, unknowns, inlining) }) }, "partial-evaluation", STACK_SIZE)
        thread.start()
        thread.join()
        return result.get().getOrThrow()
    }

    private fun run(query: CompiledQuery, input: Value?, data: Value, unknowns: List<Ref>, inlining: InliningControl): PartialResult {
        val names = OpaNames("__localq", query.body.flatMapTo(HashSet()) { e -> exprVars(e).map { it.name } })
        val arity = { name: String -> policy.functionArity(name) ?: builtins[name]?.arity ?: (if (name == TEMPLATE_STRING_NAME) 1 else null) }
        val body = OpaForm(OpaRewrites(module = true, nested = true), names.renames(listOf(query.body), emptyList()), arity).query(query.body)
        val bindings = Bindings(0)
        val shared = Shared(OpaNode.of(policy, arity), data, builtins, arity, builtinContext, strict, SaveSet(unknowns, bindings), inlining) { compiler.passesTypeCheck(it, policy) }
        val root = Eval(shared, body, shared.queryId(), bindings, input?.let(::Scalar), null, null)
        val livevars = LinkedHashSet<Var>()
        unknowns.forEach { (it.head as? Var)?.let(livevars::add) }
        body.forEach { e -> exprVars(e).filterTo(livevars) { !it.name.startsWith("__local") } }
        val propagator = CopyPropagator(livevars, shared.arity)
        val queries = ArrayList<Body>()
        root.run { e ->
            val saved = shared.saveStack.peek().map { it.plug(e.bindings) }
            val bound = ArrayList<Expr>()
            e.bindings.forEach(e.bindings) { v, t -> bound += Expr(TermExpr(eq(v, t))) }
            val residual = saved + bound.sortedWith(::compareExprs)
            if (shared.passesTypeCheck(residual)) queries += if (inlining.shallow) residual else propagator.apply(residual)
        }
        val support = shared.support.list.onEach { module -> module.rules.sortWith(::compareRules) }
        return PartialResult(queries, support)
    }

    private companion object {
        /** The size of the stack of the thread of a partial evaluation. The evaluator uses the stack of the JVM. */
        const val STACK_SIZE = 1L shl 30
    }
}
