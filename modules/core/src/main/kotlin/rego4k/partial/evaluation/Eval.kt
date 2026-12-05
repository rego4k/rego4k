package rego4k.partial.evaluation

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.errors.RegoException
import rego4k.partial.bindings.Bindings
import rego4k.partial.forms.OpaNode
import rego4k.partial.saves.InliningControl
import rego4k.partial.saves.SaveRequired
import rego4k.partial.saves.SaveSet
import rego4k.partial.saves.SaveStack
import rego4k.partial.saves.Saved
import rego4k.partial.saves.Support
import rego4k.ast.terms.refToName
import rego4k.partial.terms.isGround
import rego4k.partial.terms.objectEntries
import rego4k.partial.terms.objectOf
import rego4k.partial.terms.terms
import rego4k.partial.terms.walkRefs
import rego4k.values.Bool
import rego4k.values.Str
import rego4k.values.Value

/** The continuation of a unification or a call. */
typealias Iter = () -> Unit

/** The continuation of a query: it gets the evaluation of the query at its end. */
typealias EvalIter = (Eval) -> Unit

/**
 * The state that the queries of one partial evaluation share: the rule [tree], the base [data], the builtins and the
 * [arity] of each function and builtin, the unknowns ([saveSet]), the saved expressions ([saveStack]), the [support] rules
 * and the [inlining] control. [passesTypeCheck] is false for a residual body with a type error (OPA's `PassesTypeCheck`).
 */
class Shared(
    val tree: OpaNode,
    val data: Value,
    val builtins: Builtins,
    val arity: (String) -> Int?,
    val builtinContext: BuiltinContext,
    val strict: Boolean,
    val saveSet: SaveSet,
    val inlining: InliningControl,
    val passesTypeCheck: (Body) -> Boolean,
) {
    val saveStack = SaveStack()
    val support = Support()
    val saveRequired = SaveRequired(tree, saveSet, inlining)

    /** The refs of the `with` modifiers on `data` and `input` that apply now, a list for each modifier (OPA's `targetStack`). */
    val targets = ArrayList<List<List<Term>>>()

    /**
     * The replacements of functions and builtins of the `with` modifiers that apply now (OPA's `functionMocksStack`):
     * a group of frames for each call of a replacement function, so that a replacement does not see its own replacements.
     */
    val mocks = ArrayList<ArrayList<Map<String, Term>>>().apply { add(ArrayList()) }

    /** The replacement of the function or builtin [name], or null. */
    fun mock(name: String): Term? = mocks.last().asReversed().firstNotNullOfOrNull { it[name] }

    private var nextQuery = 0L
    var nextVar = 0

    /** The number of the next query (OPA's `queryIDFactory`). The first query has the number 0. */
    fun queryId(): Long = nextQuery++

    /** True if a `with` modifier replaces a document at [ref] or above it. */
    fun prefixed(ref: List<Term>): Boolean = targets.any { frame -> frame.any { t -> t.size <= ref.size && t.indices.all { t[it] == ref[it] } } }


    companion object {
        /** The namespace of the support rules: `data.partial`. */
        val NAMESPACE = Scalar(Str("partial"))
    }
}

/**
 * The evaluation of one query, rule body or comprehension body in a partial evaluation: a port of OPA's `eval`. A
 * closure (`not`, a comprehension, `every`) shares the [bindings] of its parent. A rule body gets its own bindings.
 * [caller] is the evaluation of the query: the partial evaluator namespaces the vars of the saved terms for its bindings.
 */
class Eval(
    val s: Shared,
    val query: Body,
    val queryId: Long,
    var bindings: Bindings,
    var input: Term?,
    var data: Term?,
    caller: Eval?,
) {
    val caller: Eval = caller ?: this
    var index = 0

    /** True if a solution of the body was found (OPA's `defined`). */
    var defined = false

    /** The factor of the size of the `every` domains that the evaluator unrolled around this body. */
    var everyUnrollDiv = 0

    /** A closure: the [body] with the bindings of this evaluation. */
    fun closure(body: Body): Eval = Eval(s, body, s.queryId(), bindings, input, data, caller).also { it.everyUnrollDiv = everyUnrollDiv }

    /** A child: the [body] with new bindings, for a rule body. */
    fun child(body: Body): Eval {
        val id = s.queryId()
        return Eval(s, body, id, Bindings(id), input, data, caller).also { it.everyUnrollDiv = everyUnrollDiv }
    }

    val expr: Expr get() = query[index]

    fun run(iter: EvalIter) = evalExpr(iter)

    /** Evaluates the expressions from [index]. Each call spends a step of the budget of the query (see `BudgetMeter`). */
    fun evalExpr(iter: EvalIter) {
        s.builtinContext.meter.spend()
        if (index >= query.size) return iter(this)
        if (expr.with.isNotEmpty()) return evalWith(iter)
        evalStep(iter, true)
    }

    fun next(iter: EvalIter) {
        index++
        try {
            evalExpr(iter)
        } finally {
            index--
        }
    }

    private fun cont(iter: EvalIter, advance: Boolean) = if (advance) next(iter) else iter(this)

    /** Evaluates the expression at [index]. If [advance] is true, the evaluation continues with the next expression. */
    fun evalStep(iter: EvalIter, advance: Boolean) {
        val e = expr
        when (val k = e.kind) {
            is Not -> when {
                k.expr.kind is Block && !s.inlining.shallow -> evalNotBlock(k.expr.kind.body) { cont(iter, advance) }
                advance -> evalNot { it.next(iter) }
                else -> evalNot(iter)
            }
            is Logic -> evalLogic(k) { cont(iter, advance) }
            is TermExpr -> {
                val t = k.term
                when {
                    t is Call && Saved.isEquality(e) -> unify(t.args[0], t.args[1]) { cont(iter, advance) }
                    // OPA saves a call of `print` if an arg is unknown. `print` has no output arg.
                    t is Call && t.opName == "print" ->
                        if (unknownExpr(e, bindings)) saveCall(-1, listOf<Term>(t.op) + t.args) { cont(iter, advance) } else cont(iter, advance)
                    t is Call -> evalCall(listOf<Term>(t.op) + t.args) { cont(iter, advance) }
                    else -> {
                        val rterm = Var("\$_term_${queryId}_$index")
                        unify(t, rterm) {
                            if (s.saveSet.contains(rterm, bindings)) {
                                saveExpr(Expr(TermExpr(rterm)), bindings) { cont(iter, advance) }
                            } else if (bindings.plug(rterm) != FALSE) {
                                cont(iter, advance)
                            }
                        }
                    }
                }
            }
            is Every -> evalEvery(k, e) { cont(iter, advance) }
            else -> throw RegoException(RegoException.INTERNAL, "partial evaluation does not support ${k::class.simpleName}", e.location)
        }
    }

    /**
     * Evaluates the expression at [index] with its `with` modifiers (OPA's `evalWith`). If the value of a modifier on
     * `input` or `data` is unknown, the evaluator saves the expression. If not, it evaluates the expression with the
     * values, and it does not inline the refs of the expression, so that the saved expressions keep the modifiers.
     */
    private fun evalWith(iter: EvalIter) {
        val e = expr
        val disable = ArrayList<List<Term>>()
        for (w in e.with) {
            if (!isRootRef(w.target) || isFunction(w.target)) {
                groundRefs(w.value, disable)
                continue
            }
            if (s.saveSet.containsRecursive(w.value, bindings)) return saveExprMarkUnknowns(e, bindings) { next(iter) }
            groundRefs(w.target, disable)
            groundRefs(w.value, disable)
        }
        groundRefs(e.copy(with = emptyList()), disable)
        var newInput = input
        var newData = data
        val targets = ArrayList<List<Term>>()
        val mocks = HashMap<String, Term>()
        for (w in e.with) {
            val value = bindings.plug(w.value)
            val root = (w.target.head as? Var)?.name
            when {
                isFunction(w.target) -> mocks[refToName(w.target)] = value
                root == "input" -> newInput = upsert(newInput, w.target.path, value)
                root == "data" -> newData = upsert(newData, w.target.path, value)
                else -> {
                    mocks[refToName(w.target)] = value
                    continue
                }
            }
            targets += w.target.terms()
        }
        val oldInput = input
        val oldData = data
        fun push() {
            input = newInput
            data = newData
            s.targets += targets
            s.inlining.push(disable, internal = true)
            s.mocks.last() += mocks
        }
        fun pop() {
            s.mocks.last().removeAt(s.mocks.last().lastIndex)
            s.inlining.pop()
            s.targets.removeAt(s.targets.lastIndex)
            input = oldInput
            data = oldData
        }
        push()
        try {
            evalStep({ _ ->
                pop()
                try {
                    next(iter)
                } finally {
                    push()
                }
            }, false)
        } finally {
            pop()
        }
    }

    /** True if [ref] names a user function. */
    private fun isFunction(ref: Ref): Boolean = (ref.head as? Var)?.name == "data" && s.arity(refToName(ref)) != null

    /** True if [t] gives saves with the bindings [b] (OPA's `unknown`). */
    fun unknown(t: Term, b: Bindings): Boolean = s.saveRequired.term(t, b, false)

    fun unknownExpr(e: Expr, b: Bindings): Boolean = s.saveRequired.expr(e, b, false)

    fun unknownBody(body: Body, b: Bindings): Boolean = s.saveRequired.body(body, b, false)

    fun unknownRef(ref: List<Term>, b: Bindings): Boolean = unknown(Ref(ref[0], ref.drop(1)), b)

    /** [ref] with the namespace of the support rules after its head: `data.partial.<path>`. */
    fun namespaceRef(ref: List<Term>): List<Term> = listOf(ref[0], Shared.NAMESPACE) + ref.drop(1)

    /** The `with` modifiers of the expression at [index] on `input` and `data`, for a saved expression. */
    fun savedWith(): List<rego4k.ast.With> = expr.with.filter { isRootRef(it.target) && !isFunction(it.target) }

    companion object {
        val FALSE = Scalar(Bool.FALSE)

        /** True if [ref] is `input` or `data`, or below them. */
        fun isRootRef(ref: Ref) = (ref.head as? Var)?.name.let { it == "input" || it == "data" }

        /** Adds the ground prefix of each ref of [e] (with the operators of calls) to [out]. */
        private fun groundRefs(e: Expr, out: MutableList<List<Term>>) = walkRefs(e) { out += groundPrefix(it) }

        private fun groundRefs(t: Term, out: MutableList<List<Term>>) = walkRefs(t) { out += groundPrefix(it) }

        private fun groundPrefix(r: Ref): List<Term> = listOf(r.head) + r.path.takeWhile(::isGround)

        /** [doc] with [value] at [path]. The objects on the path are made if they are missing. */
        private fun upsert(doc: Term?, path: List<Term>, value: Term): Term {
            if (path.isEmpty()) return value
            val entries = doc?.let(::objectEntries) ?: emptyList()
            val child = entries.firstOrNull { it.first == path[0] }?.second?.takeIf { objectEntries(it) != null }
            return objectOf(entries.filter { it.first != path[0] } + (path[0] to upsert(child, path.drop(1), value)))
        }
    }
}
