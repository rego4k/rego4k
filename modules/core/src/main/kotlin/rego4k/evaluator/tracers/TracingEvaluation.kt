package rego4k.evaluator.tracers

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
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
import rego4k.evaluator.analysis.constantValue
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.documents.forEachKeyValue
import rego4k.evaluator.evalBody
import rego4k.evaluator.evalTerm
import rego4k.evaluator.rules.NodeRule
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.rules.candidates
import rego4k.evaluator.rules.indexes.Lookup
import rego4k.evaluator.rules.indexes.OpaRewrites
import rego4k.evaluator.arityOf
import rego4k.evaluator.rules.unifyKeys
import rego4k.evaluator.succeeds
import rego4k.evaluator.unifyItems
import rego4k.evaluator.unifyKeyValue
import rego4k.evaluator.unifyValue
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value
import java.util.Collections
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * An [Evaluation] that gives each step of the evaluation to a [tracer], in the order of OPA's trace. It overrides the
 * steps that [Evaluation] opens for the trace. `RegoEvaluator` makes it only for a query with a tracer. A traced step
 * runs in a function of its own, so that the functions of the evaluator keep their tail calls (see "Deep evaluations"
 * in `HANDOFF.md`).
 *
 * OPA's trace shows the expressions of OPA's compiler. Thus the traced evaluation evaluates each body in OPA's form
 * (see [OpaRewrites]): for example `count(input.xs) > 1` is `__local0__ = input.xs; count(__local0__, __local1__);
 * gt(__local1__, 1)`. OPA evaluates these forms, so they give the same results. `OpaConformanceTest.traced` runs the
 * conformance suite with a tracer.
 */
@Rego4kVolatile class TracingEvaluation(
    policy: CompiledPolicy,
    builtins: Builtins,
    baseData: Value,
    ruleIndexes: RuleIndexes,
    tracer: Tracer,
) : Evaluation(policy, builtins, baseData, ruleIndexes) {
    private val tracing = Tracing(tracer)

    /** The rewrites of the bodies of the modules and of the query. */
    private val moduleRewrites = OpaRewrites(module = true, nested = true)
    private val queryRewrites = OpaRewrites(module = false, nested = true)

    /** Evaluates [query], and gives the error that stops the evaluation as a [TraceEvent.Error]. */
    override fun query(query: CompiledQuery, input: Value?, context: BuiltinContext, strict: Boolean): QueryResult =
        try {
            super.query(query, input, context, strict)
        } catch (e: RegoException) {
            tracing.error(e)
            throw e
        }

    /**
     * The query of the evaluation is a query of the trace with the id 0. As in OPA, it has no [Op.FAIL].
     *
     * As OPA's `rego` package does, a query of one expression captures the value of the expression in a var (see
     * `QueryCaptures`). Thus a value `false` is a solution in OPA's trace. The evaluator of rego4k gives no result for
     * it, as OPA's `topdown` package: the traced evaluation does not give that solution to [k].
     */
    override suspend fun evalQueryBody(body: Body, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val captured = if (body.size == 1) captured(body[0]) else body
        val traced = opa(captured, module = false)
        return tracing.query(TraceNode.Query(traced, false), module = false, early = false, rule = false, env, Continuation { if (env[CAPTURE.name] == Bool.FALSE) true else k() }) { exit ->
            evalBody(traced, 0, ctx, env, exit)
        }
    }

    /** [e] with a var that captures its value, as OPA's `rewriteQueryToCaptureValue`, if it needs one. */
    private fun captured(e: Expr): Body {
        val t = (e.kind as? TermExpr)?.term ?: return listOf(e)
        val term = when {
            t !is Call -> Call(Ref(Var("eq"), emptyList()), listOf(t, CAPTURE))
            t.opName != "eq" && t.opName != "assign" && arityOf(t.opName) == t.args.size -> t.copy(args = t.args + CAPTURE)
            else -> t
        }
        return listOf(e.copy(kind = TermExpr(term)))
    }

    /**
     * The [body] of the [rule] in OPA's form, for the trace. As in OPA, a rule with no body has the body `true`, at the
     * location of the rule.
     */
    private fun tracedBody(rule: Rule, body: Body): Body = opa(body, module = true).ifEmpty { listOf(Expr(TermExpr(Scalar(Bool.TRUE)), location = rule.location)) }

    /** The [body] of a [module] or of the query in OPA's form. */
    private fun opa(body: Body, module: Boolean): Body = (if (module) moduleRewrites else queryRewrites).body(body)

    /**
     * Gives the steps of the expression. As in OPA, a negated expression (`not x`) has no [Op.REDO], but `not { }` has
     * one. The declaration `some x` has no steps: OPA's compiler removes it.
     */
    override suspend fun evalExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean = when (val kind = e.kind) {
        is SomeDecl -> super.evalExpr(e, ctx, env, k)
        is Not -> tracing.expression(e, env, redo = kind.expr.kind is Block, k) { kk -> super.evalExpr(e, ctx, env, kk) }
        else -> tracing.expression(e, env, redo = true, k) { kk -> super.evalExpr(e, ctx, env, kk) }
    }

    /** The expression of `not` is a query of the trace, as OPA's body of `not`. The body of `not { }` is the block. */
    override suspend fun evalNotExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val module = tracing.module
        val body = (e.kind as? Block)?.body?.let { opa(it, module) } ?: opaNots.getOrPut(e) { opa(listOf(e), module) }
        return tracing.query(TraceNode.Query(body, module), module, early = false, rule = false, env, k) { exit -> evalBody(body, 0, ctx, env, exit) }
    }

    /** The body of each expression of `not` in OPA's form, by the identity of the expression. */
    private val opaNots = IdentityHashMap<Expr, Body>()

    /** The operand of `and` or `or` is a query of the trace, which stops at its first solution, as OPA's `evalLogicalOperand`. */
    override suspend fun evalLogicOperand(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val module = tracing.module
        val body = (e.kind as? Block)?.body ?: opaOperands.getOrPut(e) { listOf(e) }
        return tracing.query(TraceNode.Query(body, module), module, early = true, rule = false, env, k) { exit -> evalBody(body, 0, ctx, env, exit) }
    }

    /** The body of each operand of `and` or `or` that is not a block, by the identity of the operand. */
    private val opaOperands = IdentityHashMap<Expr, Body>()

    override suspend fun evalComprehensionBody(body: Body, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val module = tracing.module
        val traced = opa(body, module)
        return tracing.query(TraceNode.Query(traced, module), module, early = false, rule = false, env, k) { exit -> evalBody(traced, 0, ctx, env, exit) }
    }

    override suspend fun evalRuleBody(rule: Rule, body: Body, early: Boolean, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val traced = tracedBody(rule, body)
        return tracing.query(TraceNode.Rule(rule), module = true, early, rule = true, env, k) { exit -> evalBody(traced, 0, ctx, env, exit) }
    }

    /**
     * A partial rule is a query of the trace. If the ref has a key after the rules, OPA unifies the key with the head of
     * each rule before it evaluates the body. Then a rule whose head does not match has an [Op.FAIL].
     */
    override suspend fun evalPartialRule(r: NodeRule, keys: List<Value?>, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val traced = tracedBody(r.branch, r.branch.body)
        val node = TraceNode.Rule(r.branch)
        val keyed = keys.firstOrNull() != null
        return tracing.query(node, module = true, early = false, rule = true, env, Continuation { keyedRule = keyed; k() }) { exit ->
            var matched = false
            val more = unifyKeys(r, keys, 0, ctx, env) { matched = true; evalBody(traced, 0, ctx, env, exit) }
            if (keyed && !matched) tracing.step(Op.FAIL, node, env)
            more
        }
    }

    /** True if the partial rule whose solution the evaluator gives now has a key of the ref (see [evalPartialRule]). */
    private var keyedRule = false

    /** As in OPA, a partial rule for a key of a ref gives a [Op.DUPLICATE] if its value is in the set or object already. */
    override fun partialDuplicate() {
        if (keyedRule) tracing.duplicate()
    }

    /**
     * A branch of a function is a query of the trace. As in OPA, the unifications of the args are in the query, and
     * the value `false` of a call without an output argument gives no [Op.REDO].
     */
    override suspend fun evalFunctionBranch(rule: Rule, head: Head, body: Body, args: List<Value>, output: Value?, early: Boolean, ctx: Ctx, emit: ValueContinuation<Value>): Boolean {
        val env = Env()
        val value = head.value ?: Scalar(Bool.TRUE)
        val traced = tracedBody(rule, body)
        val solution = ValueContinuation<Value> { v -> emit(v).also { if (output == null && v == Bool.FALSE) tracing.noRedo() } }
        return tracing.query(TraceNode.Rule(rule), module = true, early, rule = true, env, Continuation { evalTerm(value, ctx, env, solution) }) { exit ->
            args.zip(head.args!!).forEach { (arg, term) -> tracing.unify(Scalar(arg), term, env) }
            if (output != null) tracing.unify(value, Scalar(output), env)
            unifyItems(head.args, args, 0, ctx, env) {
                if (output == null) evalBody(traced, 0, ctx, env, exit) else unifyValue(value, output, ctx, env) { evalBody(traced, 0, ctx, env, exit) }
            }
        }
    }

    /**
     * Gives the steps of `every` as OPA's `evalEvery`: the domain is a query of the trace, with the expression
     * `domain[key] = value` that gives each key and value. The body for each key and value is a query in it, which
     * stops at its first solution. As in OPA, the domain gives the steps of its expression for each key, also after
     * the body failed for a key. The evaluator does not evaluate the body again after it failed.
     */
    override suspend fun evalEvery(e: Expr, every: Every, ctx: Ctx, env: Env, k: Continuation): Boolean {
        val module = tracing.module
        val node = TraceNode.Expression(e, module)
        return evalTerm(every.domain, ctx, env) { d ->
            if (d !is Arr && d !is Obj && d !is SetV) {
                tracing.step(Op.FAIL, node, env)
                return@evalTerm true
            }
            val generator = generator(e, every, (if (module) moduleRewrites else queryRewrites).local())
            val parent = tracing.open(module)
            val domain = tracing.current
            try {
                tracing.step(Op.ENTER, node, env)
                tracing.step(Op.EVAL, TraceNode.Expression(generator, module), env)
                val pair = (generator.kind as TermExpr).term as Call
                tracing.unify(pair.args[0], pair.args[1], env)
                var all = true
                var any = false
                forEachKeyValue(d) { key, value ->
                    any = true
                    every.key?.let { tracing.unify(Scalar(key), it, env) }
                    tracing.unify(Scalar(value), every.value, env)
                    if (all) {
                        val traced = opa(every.body, module)
                        all = succeeds { kk ->
                            unifyKeyValue(every.key, every.value, key, value, ctx, env) {
                                tracing.query(TraceNode.Query(traced, module), module, early = true, rule = false, env, kk) { exit -> evalBody(traced, 0, ctx, env, exit) }
                            }
                        }
                        tracing.step(Op.REDO, node, env)
                    }
                    tracing.step(Op.REDO, TraceNode.Expression(generator, module), env)
                    true
                }
                if (!any) tracing.step(Op.FAIL, TraceNode.Expression(generator, module), env)
                if (!all) {
                    tracing.step(Op.FAIL, node, env)
                    return@evalTerm true
                }
                tracing.resume(parent)
                val more = k()
                tracing.resume(domain)
                tracing.step(Op.EXIT, node, env)
                more
            } finally {
                tracing.resume(parent)
            }
        }
    }

    /** Gives the [TraceEvent.Unify] of [left] and [right]. A var with a value shows the value, as OPA's `bindings.apply` does. */
    override fun unifying(left: Term, right: Term, env: Env) = tracing.unify(applied(left, env), applied(right, env), env)

    /** Gives the [TraceEvent.Read] of each value of the ref. */
    override fun read(location: Location?, root: String, base: Value?, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>) =
        ValueContinuation<Value> { value ->
            tracing.read(location, root, base, readKeys(path, ctx, env), value)
            k(value)
        }

    override fun rulesRead(node: RuleNode, prefix: List<Value>, ctx: Ctx) = traceIndex(node, prefix, candidates(node, null, ctx))

    override fun functionCalled(node: RuleNode, path: List<String>, args: List<Value>, ctx: Ctx) = traceIndex(node, path.map(::Str), candidates(node, args, ctx))

    /**
     * The builtin `trace` gives a [TraceEvent.Note] with its message, and `internal.test_case` a [TraceEvent.TestCase]
     * with its path, as in OPA.
     */
    override fun builtinCalled(name: String, args: List<Value>, location: Location?) {
        if (name == "trace") (args.firstOrNull() as? Str)?.let { tracing.note(location, it.value) }
        if (name == "internal.test_case") args.firstOrNull()?.let(tracing::testCase)
    }

    override fun ruleValue(location: Location?, prefix: List<Value>, path: List<Value>, value: Value) =
        tracing.ruleValue(location, prefix + path, value)

    override fun ruleMember(location: Location?, prefix: List<Value>, path: List<Value>, member: Value) =
        tracing.ruleMember(location, prefix + path, member)

    /**
     * Gives the [TraceEvent.Index] of the [lookup] of the rules of [node] at the data [path]: the number of rules that
     * the index keeps, and the locations of the branches that it skips.
     */
    private fun traceIndex(node: RuleNode, path: List<Value>, lookup: Lookup) {
        val kept = Collections.newSetFromMap(IdentityHashMap<Rule.Defined, Boolean>())
        lookup.candidates.forEach { kept += it.branches }
        val skipped = ruleIndexes.index(node).branches.filter { it !in kept }
        tracing.index(path, lookup.candidates.size, lookup.earlyExit, skipped.map { it.location })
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


/**
 * The expression that gives each key and value of the domain of `every` in OPA's trace: `domain[key] = value`. If
 * `every` has no key, the key is the new [local].
 */
private fun generator(e: Expr, every: Every, local: Var): Expr {
    val key = every.key ?: local
    return Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(Ref(every.domain, listOf(key)), every.value))), location = e.location)
}

/** The var that captures the value of a query of one expression (see [TracingEvaluation.evalQueryBody]). */
private val CAPTURE = Var("\$_capture")

/** [t] with the value of a var that has one, as OPA's `bindings.apply`. */
private fun applied(t: Term, env: Env): Term = if (t is Var) env[t.name]?.let(::Scalar) ?: t else t
