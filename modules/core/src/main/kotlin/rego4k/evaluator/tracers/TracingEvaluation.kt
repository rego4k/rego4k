package rego4k.evaluator.tracers

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.evaluator.Continuation
import rego4k.evaluator.Evaluation
import rego4k.evaluator.QueryResult
import rego4k.evaluator.ValueContinuation
import rego4k.evaluator.applyWiths
import rego4k.evaluator.constantValue
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.evalBody
import rego4k.evaluator.evalExprKind
import rego4k.evaluator.evalTerm
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.rules.indexes.Candidate
import rego4k.values.Str
import rego4k.values.Value
import java.util.Collections
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * An [Evaluation] that gives each step of the evaluation to a [tracer]. It overrides the steps that [Evaluation] opens
 * for the trace. `RegoEvaluator` makes it only for a query with a tracer. A traced step runs in a function of its own, so that
 * the functions of the evaluator keep their tail calls (see "Deep evaluations" in `HANDOFF.md`).
 */
@Rego4kVolatile class TracingEvaluation(
    policy: CompiledPolicy,
    builtins: Builtins,
    baseData: Value,
    ruleIndexes: RuleIndexes,
    tracer: Tracer,
) : Evaluation(policy, builtins, baseData, ruleIndexes) {
    private val tracing = Tracing(tracer)

    /** Evaluates [query], and gives the error that stops the evaluation as a [TraceEvent.Error]. */
    override fun query(query: CompiledQuery, input: Value?, context: BuiltinContext, strict: Boolean): QueryResult =
        try {
            super.query(query, input, context, strict)
        } catch (e: RegoException) {
            tracing.error(e)
            throw e
        }

    /**
     * The expression is a node of the trace, of the kind [NodeKind.NOT] for a `not` expression and [NodeKind.EXPR] for
     * other expressions. If it has `with` modifiers, the evaluation in the context of the modifiers is a
     * [NodeKind.WITH] node in it.
     */
    override suspend fun evalExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val location = traceLocation(e)
        return tracing.node(if (e.kind is Not) NodeKind.NOT else NodeKind.EXPR, location, env, k) { exit ->
            if (e.with.isEmpty()) evalExprKind(e, ctx, env, exit)
            else applyWiths(e.with, 0, ctx, ctx, env) { c -> tracing.node(NodeKind.WITH, location, env, exit) { kk -> evalExprKind(e, c, env, kk) } }
        }
    }

    /** The body is a [node] of the trace at [location]. */
    override suspend fun evalBodyNode(node: NodeKind, location: Location?, body: Body, ctx: Ctx, env: Env, k: Continuation): Boolean =
        tracing.node(node, location, env, k) { exit -> evalBody(body, 0, ctx, env, exit) }

    /** Gives the [TraceEvent.Unify] of [eq]. */
    override fun unified(eq: Call, env: Env, k: Continuation): Continuation = tracing.unifies(eq.location.withText(eq), env, k)

    /** Gives the [TraceEvent.Read] of each value of the ref. */
    override fun read(location: Location?, root: String, base: Value?, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>) =
        ValueContinuation<Value> { value ->
            tracing.read(location, root, base, readKeys(path, ctx, env), value)
            k(value)
        }

    override fun ruleIndex(node: RuleNode, prefix: List<Value>, candidates: List<Candidate>) = traceIndex(node, prefix, candidates)

    override fun functionIndex(node: RuleNode, path: List<String>, candidates: List<Candidate>) = traceIndex(node, path.map(::Str), candidates)

    override fun ruleValue(location: Location?, prefix: List<Value>, path: List<Value>, value: Value) =
        tracing.ruleValue(location, prefix + path, value)

    override fun ruleMember(location: Location?, prefix: List<Value>, path: List<Value>, member: Value) =
        tracing.ruleMember(location, prefix + path, member)

    /**
     * Gives the [TraceEvent.Index] of the [candidates] of [node] at the data [path]: the locations of the branches that
     * the index keeps, and of the branches that it skips.
     */
    private fun traceIndex(node: RuleNode, path: List<Value>, candidates: List<Candidate>) {
        val kept = Collections.newSetFromMap(IdentityHashMap<Rule.Defined, Boolean>())
        candidates.forEach { kept += it.branches }
        val (evaluated, skipped) = ruleIndexes.index(node).branches.partition { it in kept }
        tracing.index(path, evaluated.map { it.location }, skipped.map { it.location })
    }

    /**
     * The keys of the ref [path] at a read, for the trace. At the read, each var of the path is bound. A key that is a
     * ref into `input` or `data` with known keys is evaluated again, with no events. It gives the same value again,
     * because a ref with known keys reads one value, and the values of rules are cached. The keys end before any other key.
     *
     * ```rego
     * input.users[i].name        # ["users", 1, "name"] at the read with i = 1
     * data.roles[input.user]     # ["roles", "bob"] with input.user = "bob"
     * ```
     */
    private suspend fun readKeys(path: List<Term>, ctx: Ctx, env: Env): List<Value> {
        val keys = ArrayList<Value>(path.size)
        for (p in path) {
            keys += constantValue(p, env) ?: (if (isDocumentRef(p, env)) tracing.muted { firstValue(p, ctx, env) } else null) ?: break
        }
        return keys
    }

    /** True if [t] is a ref into `input` or `data` whose keys are known. */
    private fun isDocumentRef(t: Term, env: Env) =
        t is Ref && t.headVar?.name.let { it == "input" || it == "data" } && t.path.all { constantValue(it, env) != null }

    /** The first value of [t], or null if it is undefined. */
    private suspend fun firstValue(t: Term, ctx: Ctx, env: Env): Value? {
        var first: Value? = null
        evalTerm(t, ctx, env) { first = it; false }
        return first
    }
}

/** The location of [e] for the trace. If the compiler made the expression, the text is the text of its term (see [withText]). */
private fun traceLocation(e: Expr): Location? = (e.kind as? TermExpr)?.let { e.location.withText(it.term) } ?: e.location
