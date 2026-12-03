package rego4k.evaluator.tracers

import rego4k.ast.sources.Location
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.errors.RegoException
import rego4k.values.RegoText
import rego4k.values.Value

/**
 * One step of an evaluation, for a [Tracer]. The string form of an event is one line of a trace, as OPA's
 * `--explain full` writes it: a `| ` for each level of [depth], then the step.
 *
 * ```rego
 * allow if input.user == "alice"
 *
 * # Some lines of the trace of the query `data.app.allow` with the input {"user": "alice"}:
 * # | | Enter rule policy.rego:3 allow if input.user == "alice"
 * # | | | Enter expr policy.rego:3 input.user == "alice"
 * # | | | | Read input.user = "alice"
 * # | | | Exit expr policy.rego:3 input.user == "alice"
 * # | | Exit rule policy.rego:3 allow if input.user == "alice"
 * # | | Value data.app.allow = true
 * ```
 */
sealed interface TraceEvent {
    /**
     * The number of nodes that hold the step. A [Port] of a node has the depth of the steps around the node. The steps
     * in the node have one more level.
     */
    val depth: Int

    /** The location of the step in the source, or null if the step has no location. In a query, the file name is empty. */
    val location: Location?

    /** A port of a node: its evaluation starts, gives a solution, goes back into the node, or ends. See [Op]. */
    data class Port(
        val op: Op,
        val node: NodeKind,
        override val depth: Int,
        override val location: Location?,
        /** The vars that the body of the node binds at the port, in the order of their bindings. */
        val bindings: Map<String, Value>,
    ) : TraceEvent {
        /** The string form shows the [bindings] at an [Op.EXIT]. */
        override fun toString(): String {
            val step = "${op.name.lowercase().replaceFirstChar(Char::uppercase)} ${node.name.lowercase()} ${source(location)}".trimEnd()
            return line(depth, if (op == Op.EXIT && bindings.isNotEmpty()) "$step ${text(bindings)}" else step)
        }
    }

    /**
     * A unification (`=` or `:=`) succeeds. [bound] holds the vars that it binds, with their values. [bindings] holds
     * all the vars of the body, in the order of their bindings.
     */
    data class Unify(
        override val depth: Int,
        override val location: Location?,
        val bindings: Map<String, Value>,
        val bound: Map<String, Value>,
    ) : TraceEvent {
        override fun toString() = line(depth, "Unify ${source(location)} ${text(bound)}")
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
        override val depth: Int,
        override val location: Location?,
        val root: String,
        val base: Value?,
        val path: List<Value>,
        val value: Value,
    ) : TraceEvent {
        override fun toString() = line(depth, "Read ${ref(root, path)} = ${RegoText.format(value)}")
    }

    /**
     * The rules give the [value] at the [path] of the data document: a complete rule gives its value, or a partial
     * rule gives a value at a key. These values are the parts of the output document, in the order that the rules make
     * them. The [location] is the location of the rule.
     */
    data class RuleValue(
        override val depth: Int,
        override val location: Location?,
        val path: List<Value>,
        val value: Value,
    ) : TraceEvent {
        override fun toString() = line(depth, "Value ${ref("data", path)} = ${RegoText.format(value)}")
    }

    /** A `contains` rule adds the [member] to the set at the [path] of the data document. See [RuleValue]. */
    data class RuleMember(
        override val depth: Int,
        override val location: Location?,
        val path: List<Value>,
        val member: Value,
    ) : TraceEvent {
        override fun toString() = line(depth, "Member ${ref("data", path)} contains ${RegoText.format(member)}")
    }

    /**
     * OPA's rule index selects the rules at the [path] of the data document that the evaluator evaluates. The index
     * examines the conditions of the rules on the input, the base data and the args of a function call. It skips
     * each rule whose conditions cannot hold, so the evaluator does not evaluate it. [evaluated] holds the locations of
     * the rules and `else` branches that the index keeps, and [skipped] the locations of the others. The index has no
     * `default` rule.
     *
     * ```rego
     * allow if input.role == "admin"     # Index data.app.allow: evaluates 1 of 2 rules, skips policy.rego:4
     * allow if input.role == "owner"     # with the input {"role": "admin"}
     * ```
     */
    data class Index(
        override val depth: Int,
        val path: List<Value>,
        val evaluated: List<Location?>,
        val skipped: List<Location?>,
    ) : TraceEvent {
        override val location: Location? get() = null
        override fun toString(): String {
            val rules = evaluated.size + skipped.size
            val skips = if (skipped.isEmpty()) "" else ", skips " + skipped.joinToString(", ")
            return line(depth, "Index ${ref("data", path)}: evaluates ${evaluated.size} of $rules ${if (rules == 1) "rule" else "rules"}$skips")
        }
    }

    /** The evaluation stops with the [error]. It is the last event of the evaluation. */
    data class Error(override val depth: Int, val error: RegoException) : TraceEvent {
        override val location get() = error.location
        override fun toString() = line(depth, "Error ${error.fullMessage}")
    }
}

/** A line of a trace at [depth]. */
private fun line(depth: Int, step: String) = "| ".repeat(depth) + step

/** The location and the first line of the source text of a node, for example `policy.rego:3 allow if {`. */
private fun source(location: Location?): String {
    if (location == null) return ""
    val text = location.text.lineSequence().first().trim()
    return if (location.file.isEmpty()) text else "$location $text"
}

/** The ref of [path] in the document [root] as Rego text, for example `input.users[0]`. */
private fun ref(root: String, path: List<Value>) = Ref(Var(root), path.map { Scalar(it) }).text()

/** Bindings as Rego text, for example `{x: 1, y: "a"}`. */
private fun text(bindings: Map<String, Value>) = bindings.entries.joinToString(", ", "{", "}") { (name, v) -> "$name: ${RegoText.format(v)}" }
