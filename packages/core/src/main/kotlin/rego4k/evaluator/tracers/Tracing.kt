package rego4k.evaluator.tracers

import rego4k.ast.sources.Location
import rego4k.ast.terms.Term
import rego4k.ast.terms.text
import rego4k.errors.RegoException
import rego4k.evaluator.Continuation
import rego4k.evaluator.contexts.Env
import rego4k.values.Value

/**
 * The [tracer] of one evaluation, and the [depth] of the steps. The evaluator makes the events of a step only if it has
 * a [Tracing]. Thus an evaluation without a tracer does no work for the trace: the evaluator only examines a null field.
 *
 * The depth follows the ports of the nodes (see [Op]): [Op.ENTER] and [Op.REDO] go into a node, and [Op.EXIT] and
 * [Op.FAIL] go out of it.
 */
internal class Tracing(private val tracer: Tracer) {
    private var depth = 0

    /** The number of [muted] calls that run now. While it is more than 0, the steps make no events. */
    private var mutes = 0

    /** Gives the [Op] port of a [node] at [location], with the bindings of [env]. */
    fun port(op: Op, node: NodeKind, location: Location?, env: Env) {
        if (mutes > 0) return
        if (op == Op.EXIT || op == Op.FAIL) depth--
        tracer.trace(TraceEvent.Port(op, node, depth, location, env.bindings()))
        if (op == Op.ENTER || op == Op.REDO) depth++
    }

    /** A continuation that gives the [TraceEvent.Unify] of a unification at [location], and then calls [k]. */
    fun unifies(location: Location?, env: Env, k: Continuation): Continuation {
        val mark = env.mark()
        return Continuation {
            if (mutes == 0) tracer.trace(TraceEvent.Unify(depth, location, env.bindings(), env.bindings(mark)))
            k()
        }
    }

    fun read(location: Location?, root: String, base: Value?, path: List<Value>, value: Value) {
        if (mutes == 0) tracer.trace(TraceEvent.Read(depth, location, root, base, path, value))
    }

    fun ruleValue(location: Location?, path: List<Value>, value: Value) {
        if (mutes == 0) tracer.trace(TraceEvent.RuleValue(depth, location, path, value))
    }

    fun ruleMember(location: Location?, path: List<Value>, member: Value) {
        if (mutes == 0) tracer.trace(TraceEvent.RuleMember(depth, location, path, member))
    }

    fun index(path: List<Value>, evaluated: List<Location?>, skipped: List<Location?>) {
        if (mutes == 0) tracer.trace(TraceEvent.Index(depth, path, evaluated, skipped))
    }

    fun error(error: RegoException) = tracer.trace(TraceEvent.Error(depth, error))

    /**
     * Evaluates the [node] at [location] with [eval], and gives its ports (see [Op]). [eval] gets the continuation of
     * the node. [env] holds the bindings that the ports show. As in OPA, the node has a [Op.FAIL] port only if it gave
     * no solution. After the last [Op.REDO] of a node that gave a solution, the depth goes back with no event.
     *
     * If an exception goes out of the node, the evaluation continues at the caller of the node, if the caller catches
     * it. Thus the depth is the depth before the node again. For example, a part of a lazy `with` value with an error
     * is undefined.
     */
    suspend fun node(node: NodeKind, location: Location?, env: Env, k: Continuation, eval: suspend (Continuation) -> Boolean): Boolean {
        val start = depth
        try {
            port(Op.ENTER, node, location, env)
            var solved = false
            val more = eval(Continuation {
                solved = true
                port(Op.EXIT, node, location, env)
                val more = k()
                if (more) port(Op.REDO, node, location, env)
                more
            })
            if (more && solved) depth = start
            if (more && !solved) port(Op.FAIL, node, location, env)
            return more
        } catch (e: Throwable) {
            depth = start
            throw e
        }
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

/**
 * The location of [term] for the trace. A term that the compiler made has no source text. Then the text of the
 * location is the Rego text of the term, for example `$term7 = item.id`.
 */
internal fun Location?.withText(term: Term): Location? = if (this == null || text.isNotEmpty()) this else copy(text = term.text())
