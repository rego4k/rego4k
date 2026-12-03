package rego4k.evaluator.tracers

import rego4k.ast.Expr
import rego4k.ast.sources.Location
import rego4k.ast.terms.Term
import rego4k.errors.RegoException
import rego4k.evaluator.Continuation
import rego4k.evaluator.contexts.Env
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The [tracer] of one evaluation, and the query that the evaluation is in now. Only a [TracingEvaluation] has a
 * [Tracing]. Thus an evaluation without a tracer does no work for the trace.
 *
 * The evaluator uses continuations: when a query gives a solution, the evaluation continues in the query that started
 * it, and goes back into the query after that. [query] keeps the current query of the evaluation correct at each step.
 */
@Rego4kVolatile class Tracing(private val tracer: Tracer) {
    /**
     * A query of the trace: its [id], the id of its parent, its depth, and whether it is in a [module]. [expr] is the
     * expression that the query evaluates now. [location] is the last location of an event of the query: as in OPA,
     * an event of a node with no location has it.
     */
    class Frame(val id: Int, val parentId: Int, val depth: Int, val module: Boolean, var location: Location?) {
        var expr: Expr? = null
    }

    /** The id of the last query that the evaluation started. The query of the evaluation has the id 0. */
    private var queries = -1

    /** The current query. Before the query of the evaluation, it is a frame with depth 0, whose child has the id 0 and the parent 0. */
    private var frame = Frame(0, 0, 0, module = false, location = null)

    /** The current query. */
    val current get() = frame

    /**
     * The rule query that stops the evaluation after its first solution, while the evaluation goes back to the rule.
     * OPA does this with an error (`earlyExitError`). Thus a rule above it gives no [Op.REDO] when its continuation returns.
     */
    private var earlyExit: Frame? = null

    /** True if the query whose continuation returns now gives no [Op.REDO] (see [noRedo]). */
    private var skipRedo = false

    /** True if the query whose continuation returns now gives an [Op.DUPLICATE] before its [Op.REDO] (see [duplicate]). */
    private var duplicated = false

    /** The number of [muted] calls that run now. While it is more than 0, the steps make no events. */
    private var mutes = 0

    /** True if the current query is in a module, and not in the query of the evaluation. */
    val module get() = frame.module

    /** Gives the step [op] of [node], with the bindings of [env]. If [early] is true, the step is an early [Op.EXIT]. */
    fun step(op: Op, node: TraceNode, env: Env, early: Boolean = false) {
        if (mutes > 0) return
        val f = frame
        tracer.trace(TraceEvent.Step(op, node, f.id, f.parentId, f.depth, location(node.location), env.bindings(), early))
    }

    /**
     * Evaluates the [node] with [eval], as a query of the trace, and gives its [Op.ENTER], [Op.EXIT] and [Op.REDO] steps.
     * [eval] gets the continuation of the query. [env] holds the bindings of the query. If the query needs only one
     * solution, [early] is true: after the [Op.REDO] of its first solution, its evaluation stops with an early exit.
     * A [rule] gives no [Op.REDO] if its continuation stops with an error or with the early exit of a query after it,
     * as in OPA. The other queries always give an [Op.REDO], even when the evaluation stops with an error of Rego.
     * An exception that is not an error of Rego, for example the pause of a debugger, gives no more events.
     */
    suspend fun query(node: TraceNode, module: Boolean, early: Boolean, rule: Boolean, env: Env, k: Continuation, eval: suspend (Continuation) -> Boolean): Boolean {
        val parent = open(module)
        val child = frame
        try {
            step(Op.ENTER, node, env)
            return eval(Continuation {
                step(Op.EXIT, node, env, early)
                frame = parent
                val more = try {
                    k()
                } catch (e: RegoException) {
                    frame = child
                    if (!rule) step(Op.REDO, node, env)
                    throw e
                }
                frame = child
                if (duplicated) step(Op.DUPLICATE, node, env)
                duplicated = false
                if (!skipRedo && (!rule || earlyExit == null)) step(Op.REDO, node, env)
                skipRedo = false
                if (early && earlyExit == null) earlyExit = child
                more
            })
        } finally {
            if (earlyExit === child) earlyExit = null
            frame = parent
        }
    }

    /**
     * The query whose continuation returns now gives no [Op.REDO]. As in OPA, a call of a function without an output
     * argument does not continue if the value of the function is `false`, and the rule of the function has no [Op.REDO].
     */
    fun noRedo() {
        skipRedo = true
    }

    /** The rule whose continuation returns now gave a value that its partial set or object has already. */
    fun duplicate() {
        duplicated = true
    }

    /** Starts a query in a [module] or not, as a child of the current query. Returns the current query before it. */
    fun open(module: Boolean): Frame {
        val parent = frame
        frame = Frame(++queries, parent.id, parent.depth + 1, module, parent.location)
        return parent
    }

    /** Makes [query] the current query again, for example the parent of a query that gives a solution. */
    fun resume(query: Frame) {
        frame = query
    }

    /**
     * Evaluates the expression [e] with [eval], and gives its [Op.EVAL] step, an [Op.REDO] step after each solution, and
     * an [Op.FAIL] step if it has no solution. If [redo] is false, the expression gives no [Op.REDO] steps, as OPA's
     * `not` does. As in OPA, an error of Rego after the expression gives its [Op.REDO] too.
     */
    suspend fun expression(e: Expr, env: Env, redo: Boolean, k: Continuation, eval: suspend (Continuation) -> Boolean): Boolean {
        val f = frame
        val node = TraceNode.Expression(e, f.module)
        f.expr = e
        step(Op.EVAL, node, env)
        var defined = false
        val more = eval(Continuation {
            defined = true
            if (!redo) return@Continuation k()
            val more = try {
                k()
            } catch (error: RegoException) {
                redo(f, e, node, env)
                throw error
            }
            redo(f, e, node, env)
            more
        })
        if (!defined) step(Op.FAIL, node, env)
        return more
    }

    /** Gives the [Op.REDO] step of the expression [e] of the query [f]. */
    private fun redo(f: Frame, e: Expr, node: TraceNode, env: Env) {
        frame = f
        f.expr = e
        step(Op.REDO, node, env)
    }

    fun unify(left: Term, right: Term, env: Env) {
        if (mutes == 0) {
            val f = frame
            tracer.trace(TraceEvent.Unify(f.id, f.parentId, f.depth, location(null), env.bindings(), left, right, f.module))
        }
    }

    fun index(path: List<Value>, matched: Int, earlyExit: Boolean, skipped: List<Location?>) {
        if (mutes == 0) {
            val f = frame
            val location = location(f.expr?.location)
            tracer.trace(TraceEvent.Index(f.id, f.parentId, f.depth, location, f.expr?.let { TraceNode.Expression(it, f.module) }, path, matched, earlyExit, skipped))
        }
    }

    fun note(location: Location?, message: String) {
        if (mutes == 0) {
            val f = frame
            tracer.trace(TraceEvent.Note(f.id, f.parentId, f.depth, location(location), message))
        }
    }

    fun testCase(path: Value) {
        if (mutes == 0) {
            val f = frame
            tracer.trace(TraceEvent.TestCase(f.id, f.parentId, f.depth, path))
        }
    }

    fun read(location: Location?, root: String, base: Value?, path: List<Value>, value: Value) {
        if (mutes == 0) {
            val f = frame
            tracer.trace(TraceEvent.Read(f.id, f.parentId, f.depth, location(location), root, base, path, value))
        }
    }

    fun ruleValue(location: Location?, path: List<Value>, value: Value) {
        if (mutes == 0) {
            val f = frame
            tracer.trace(TraceEvent.RuleValue(f.id, f.parentId, f.depth, location, path, value))
        }
    }

    fun ruleMember(location: Location?, path: List<Value>, member: Value) {
        if (mutes == 0) {
            val f = frame
            tracer.trace(TraceEvent.RuleMember(f.id, f.parentId, f.depth, location, path, member))
        }
    }

    /** Gives the [error] that stops the evaluation, in the query of the evaluation. */
    fun error(error: RegoException) = tracer.trace(TraceEvent.Error(0, 0, 1, error))

    /** The location of an event: the [location] of its node, or else the last location of the query, as in OPA. */
    private fun location(location: Location?): Location? {
        if (location == null) return frame.location
        frame.location = location
        return location
    }

    /** Runs [f] with no events. The tracer uses it to evaluate a term again, for example a key of a read. */
    suspend fun <T> muted(f: suspend () -> T): T {
        mutes++
        try {
            return f()
        } finally {
            mutes--
        }
    }
}
