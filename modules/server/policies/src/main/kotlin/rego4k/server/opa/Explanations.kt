package rego4k.server.opa

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.ast.encodings.AstJson
import rego4k.evaluator.tracers.OpaText
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.TraceNode
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.optins.Rego4kVolatile
import rego4k.values.Arr
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The `explanation` of a response of the Data API or the Query API, as OPA's REST API gives it (`types.NewTraceV1`).
 * With `pretty`, it is the lines of OPA's text of the trace ([Explanation.lines]). Without `pretty`, it is the events
 * of the trace as JSON objects (`TraceEventV1`): the operation, the ids of the query and of its parent, the type and
 * the AST of the node, the bindings of the query (`locals`) and the message.
 *
 * ```json
 * {"op": "enter", "query_id": 1, "parent_id": 0, "type": "rule", "node": {"head": ..., "body": [...]}, "locals": []}
 * ```
 */
@Rego4kVolatile object Explanations {
    /** The explanation of the [trace] in the form [explanation]. If [pretty] is true, it is the lines of text. */
    fun value(explanation: Explanation, trace: List<TraceEvent>, pretty: Boolean): Value {
        val events = trace.map(::asOpaQuery)
        return if (pretty) Arr(explanation.lines(events).joinToString("\n").trim('\n').split("\n").map(::Str))
        else Arr(explanation.events(events).map(::event))
    }

    /**
     * The [event] with the query of OPA's Data API. For the document `data.authz.allow`, rego4k evaluates the query
     * `__output__ = data.authz.allow` (see [rego4k.signing.verifier.Query.Entrypoint]), and OPA the query
     * `data.authz.allow` with a var that captures its value: `data.authz.allow = _`.
     */
    private fun asOpaQuery(event: TraceEvent): TraceEvent {
        if (event !is TraceEvent.Step || event.queryId != 0) return event
        return when (val node = event.node) {
            is TraceNode.Query -> event.copy(node = node.copy(body = node.body.map(::captured)))
            is TraceNode.Expression -> event.copy(node = node.copy(expr = captured(node.expr)))
            is TraceNode.Rule -> event
        }
    }

    /** The expression `__output__ = t` as `t = _`. Other expressions stay. */
    private fun captured(e: Expr): Expr {
        val call = (e.kind as? TermExpr)?.term as? Call ?: return e
        val output = call.args.firstOrNull() as? Var
        if (call.opName != "eq" || call.args.size != 2 || output?.name != OUTPUT) return e
        return e.copy(kind = TermExpr(call.copy(args = listOf(call.args[1], Var("\$_output")))))
    }

    /** The JSON object of the [event], as OPA's `TraceEventV1`. A note has no node. */
    private fun event(event: TraceEvent): Value {
        val (type, node) = node(event)
        val members = mutableListOf<Pair<String, Value>>(
            "op" to Str(event.op!!.text.lowercase()),
            "query_id" to Num(event.queryId),
            "parent_id" to Num(event.parentId),
            "type" to Str(type),
            "node" to node,
            "locals" to locals(event),
        )
        message(event).takeIf { it.isNotEmpty() }?.let { members += "message" to Str(it) }
        return Obj.of(*members.toTypedArray())
    }

    /** The type and the AST of the node of the [event], as OPA's `ast.TypeName` and JSON give them. */
    private fun node(event: TraceEvent): Pair<String, Value> = when (event) {
        is TraceEvent.Step -> when (val node = event.node) {
            is TraceNode.Query -> "body" to json(node.module).body(node.body)
            is TraceNode.Rule -> "rule" to json(true).rule(node.rule)
            is TraceNode.Expression -> "expr" to json(node.module).expr(node.expr, 0)
        }
        is TraceEvent.Unify -> "expr" to json(event.module).expr(Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(event.left, event.right)))), 0)
        is TraceEvent.Index -> event.node?.let { "expr" to json(it.module).expr(it.expr, 0) } ?: ("" to Null)
        else -> "" to Null
    }

    /** The bindings of the query of the [event], with OPA's names of the vars. */
    private fun locals(event: TraceEvent): Value {
        val (bindings, module) = when (event) {
            is TraceEvent.Step -> event.bindings to ((event.node as? TraceNode.Expression)?.module ?: (event.node as? TraceNode.Query)?.module ?: true)
            is TraceEvent.Unify -> event.bindings to event.module
            else -> return Arr(emptyList())
        }
        val json = json(module)
        return Arr(bindings.map { (name, value) -> Obj.of("key" to json.term(Var(name)), "value" to json.value(value)) })
    }

    private fun message(event: TraceEvent): String = when (event) {
        is TraceEvent.Step -> if (event.early) "early" else ""
        is TraceEvent.Index -> event.message
        is TraceEvent.Note -> event.message
        else -> ""
    }

    /** The AST JSON with the names of the vars of OPA's trace in a module or in the query (see [OpaText.varText]). */
    private fun json(module: Boolean) = AstJson(notNodes = false) { OpaText.varText(it, module) }

    /** The var of the output of the query of the Data API. */
    private const val OUTPUT = "__output__"
}
