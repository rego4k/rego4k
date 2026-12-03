package rego4k.evaluator.tracers

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.sources.Location

/**
 * The node of the AST that a [TraceEvent.Step] is about, as OPA's `Event.Node`: a query, a rule or an expression.
 * The string form is the text of the node in OPA's trace (see [OpaText]).
 *
 * OPA compiles the expressions of a module and of a query in different ways: in a module, `a == b` is the
 * unification `a = b`. Thus a node of a module has [module] = true. A node of a query, and a node in a comprehension
 * of a query, has [module] = false.
 */
sealed interface TraceNode {
    /** The location of the node in the source. The location of a query is the location of its first expression. */
    val location: Location?

    /** A query: the query of the evaluation, the body of `not`, a comprehension, or the body of `every`. */
    data class Query(val body: Body, val module: Boolean) : TraceNode {
        override val location get() = body.firstOrNull()?.location
        override fun toString() = OpaText(module).body(body)
    }

    /** A rule, a function, an `else` branch or a `default` rule. The string form is the path of the rule. */
    data class Rule(val rule: rego4k.ast.Rule) : TraceNode {
        override val location get() = rule.location
        override fun toString() = OpaText.rulePath(rule)
    }

    /** An expression of a query or of a body. */
    data class Expression(val expr: Expr, val module: Boolean) : TraceNode {
        override val location get() = expr.location
        override fun toString() = OpaText(module).expr(expr)
    }
}
