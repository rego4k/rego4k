package rego4k.evaluator.tracers

import rego4k.ast.sources.Location
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.errors.RegoException
import rego4k.values.RegoText
import rego4k.values.Value

/**
 * One step of an evaluation, for a [Tracer]. The events with an [op] are the events of OPA's trace (`topdown.Event`),
 * in the order that OPA gives them. [Read], [RuleValue], [RuleMember] and [Error] are events of rego4k only. They have
 * no [op], and OPA's forms of the trace leave them out (see [rego4k.evaluator.tracers.explanations.Explanation]).
 *
 * Each event is in a query of the trace (see [TraceNode.Query]): the query of the evaluation, the body of a rule, the body
 * of `not`, a comprehension or the body of `every`. [queryId] identifies the query, and [parentId] the query that
 * started it. The query of the evaluation has the id 0 and the parent 0.
 *
 * The string form of an event is its line in OPA's trace, without the location: `| ` for each level, then the step.
 *
 * ```rego
 * allow if input.user == "alice"
 *
 * # The trace of the query `data.app.allow` with the input {"user": "alice"}:
 * # Enter data.app.allow = _
 * # | Eval data.app.allow = _
 * # | Index data.app.allow (matched 1 rule, early exit)
 * # | Enter data.app.allow
 * # | | Eval input.user = "alice"
 * # | | Exit data.app.allow early
 * # | Exit data.app.allow = _
 * # Redo data.app.allow = _
 * # | Redo data.app.allow = _
 * # | Redo data.app.allow
 * # | | Redo input.user = "alice"
 * ```
 */
sealed interface TraceEvent {
    /** OPA's operation of the event, or null for an event of rego4k only. */
    val op: Op?

    /** The id of the query of the event. */
    val queryId: Int

    /** The id of the query that started the query of the event. */
    val parentId: Int

    /** The number of queries that hold the event: 1 for the query of the evaluation, and 1 more for each nested query. */
    val depth: Int

    /** The location of the step in the source, or null if the step has no location. In a query, the file name is empty. */
    val location: Location?

    /**
     * The line of the event in OPA's trace, without the location, if the query of the event has the [depth]. A filtered
     * trace can give a query a depth that is not its [TraceEvent.depth] (see [rego4k.evaluator.tracers.explanations.Explanation]).
     */
    fun text(depth: Int): String

    /**
     * A step of a query, a rule or an expression ([node]): [Op.ENTER], [Op.EXIT], [Op.EVAL], [Op.REDO], [Op.FAIL] or
     * [Op.DUPLICATE]. If the rule or the query of an [Op.EXIT] needs only one solution, [early] is true. Then the next
     * [Op.REDO] does not look for more solutions, and OPA's trace shows `Exit data.app.allow early`.
     */
    data class Step(
        override val op: Op,
        val node: TraceNode,
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        /** The bindings of the vars of the query, in the order of their bindings. */
        val bindings: Map<String, Value>,
        val early: Boolean,
    ) : TraceEvent {
        override fun toString() = text(depth)

        /** As OPA's `formatEventSpaces`, a query starts one level to the left of its steps. */
        override fun text(depth: Int): String {
            val levels = if (op == Op.ENTER || (op == Op.REDO && node !is TraceNode.Expression)) depth - 1 else depth
            return line(levels, "${op.text} $node${if (early) " early" else ""}")
        }
    }

    /**
     * The evaluator unifies the terms [left] and [right] (`=` or `:=`). A var of a term that has a value shows the value.
     * The [location] is the location of the expression.
     */
    data class Unify(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        /** The bindings of the vars of the query, in the order of their bindings. */
        val bindings: Map<String, Value>,
        val left: Term,
        val right: Term,
        val module: Boolean,
    ) : TraceEvent {
        override val op get() = Op.UNIFY
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Unify ${OpaText(module).term(left)} = ${OpaText(module).term(right)}")
    }

    /**
     * OPA's rule index selects the rules at the [path] of the data document that the evaluator evaluates. The index
     * examines the conditions of the rules on the input, the base data and the args of a function call. It keeps
     * [matched] rules, and skips the rules whose conditions cannot hold. If each rule that it keeps gives the same
     * constant value, the evaluator stops at the first solution: [earlyExit] is true. As in OPA, the event comes at
     * each ref to the rules, even if the value of the rules is in the cache.
     *
     * [skipped] holds the locations of the rules and `else` branches that the index does not keep. The index has no `default` rule. The [node] is the expression that has the ref, and the [location] is its location.
     *
     * ```rego
     * allow if input.role == "admin"     # Index data.app.allow (matched 1 rule, early exit)
     * allow if input.role == "owner"     # with the input {"role": "admin"}
     * ```
     */
    data class Index(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        val node: TraceNode.Expression?,
        val path: List<Value>,
        val matched: Int,
        val earlyExit: Boolean,
        val skipped: List<Location?>,
    ) : TraceEvent {
        override val op get() = Op.INDEX
        /** OPA's message of the event, for example `(matched 2 rules, early exit)`. */
        val message: String
            get() = "(matched ${if (matched == 1) "1 rule" else "$matched rules"}${if (earlyExit) ", early exit" else ""})"

        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Index ${OpaText(module = true).term(Ref(Var("data"), path.map { Scalar(it) }))} $message")
    }

    /** The builtin `trace` gives the [message]. */
    data class Note(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        val message: String,
    ) : TraceEvent {
        override val op get() = Op.NOTE
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Note \"$message\"")
    }

    /**
     * The builtin `internal.test_case` gives the [path] of a test case. A test rule with a ref head calls it, and OPA's
     * test runner finds the test cases that the rule reaches from these events. As in OPA, the event has no location.
     */
    data class TestCase(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        val path: Value,
    ) : TraceEvent {
        override val location: Location? get() = null
        override val op get() = Op.TEST_CASE
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "TestCase internal.test_case(${RegoText.format(path)})")
    }

    /**
     * A ref reads the [value] at [path] in the value of its head var [root]: `input`, `data` or a local var. For a ref
     * with a var in its path, each value has a read, with its keys.
     *
     * For a local var, [base] is the value of the var. If the value came from the input, it is the same object as a
     * part of the input. Thus a debugger can find the path of the read in the input. For `input` and `data`, [base]
     * is null.
     *
     * A key of the ref can be a term that has no value of its own, for example the ref `input.user` in
     * `data.roles[input.user]`. Then the tracer evaluates the key again, with no events, to get its value. It does
     * this only for a ref into `input` or `data` with known keys, which gives the same value again. For another such
     * key, the [path] ends before the key.
     *
     * ```rego
     * some u in input.users     # Read input.users = [{"name": "bob"}]
     * u.name == "bob"           # Read u.name = "bob", with the base {"name": "bob"}: the object in input.users
     * ```
     */
    data class Read(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        val root: String,
        val base: Value?,
        val path: List<Value>,
        val value: Value,
    ) : TraceEvent {
        override val op get() = null
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Read ${ref(root, path)} = ${RegoText.format(value)}")
    }

    /**
     * The rules give the [value] at the [path] of the data document: a complete rule gives its value, or a partial
     * rule gives a value at a key. These values are the parts of the output document, in the order that the rules make
     * them. The [location] is the location of the rule.
     */
    data class RuleValue(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        val path: List<Value>,
        val value: Value,
    ) : TraceEvent {
        override val op get() = null
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Value ${ref("data", path)} = ${RegoText.format(value)}")
    }

    /** A `contains` rule adds the [member] to the set at the [path] of the data document. See [RuleValue]. */
    data class RuleMember(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        override val location: Location?,
        val path: List<Value>,
        val member: Value,
    ) : TraceEvent {
        override val op get() = null
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Member ${ref("data", path)} contains ${RegoText.format(member)}")
    }

    /** The evaluation stops with the [error]. It is the last event of the evaluation. */
    data class Error(
        override val queryId: Int,
        override val parentId: Int,
        override val depth: Int,
        val error: RegoException,
    ) : TraceEvent {
        override val op get() = null
        override val location get() = error.location
        override fun toString() = text(depth)
        override fun text(depth: Int) = line(depth, "Error ${error.fullMessage}")
    }
}

/** A line of a trace with [levels] levels, as OPA's `formatEventPadding`. */
private fun line(levels: Int, step: String) = "| ".repeat(levels) + step

/** The ref of [path] in the document [root] as Rego text, for example `input.users[0]`. */
private fun ref(root: String, path: List<Value>) = Ref(Var(root), path.map { Scalar(it) }).text()
