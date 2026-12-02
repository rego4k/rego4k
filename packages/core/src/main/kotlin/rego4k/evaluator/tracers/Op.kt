package rego4k.evaluator.tracers

/**
 * A port of a node in a [TraceEvent.Port]: the four ports of the box model of a Prolog debugger. OPA's trace uses the
 * same names. A node has the ports in this order: [ENTER], then [EXIT] and [REDO] for each solution. As in OPA, a node
 * with no solution ends with [FAIL]. A node that gave a solution has no [FAIL]: its search for more solutions ends
 * after its last [REDO], with no event.
 *
 * ```rego
 * some x in [1, 2]
 * # Enter: the evaluation of the expression starts.
 * # Exit: the expression gives the solution x = 1. The evaluation continues after the expression.
 * # Redo: the evaluation after the expression is done. The evaluation goes back into the expression.
 * # Exit: the solution x = 2. Then Redo, and the expression has no more solutions.
 *
 * x == 3
 * # Enter, then Fail: the expression has no solution.
 * ```
 *
 * If the evaluation after an [EXIT] needs no more solutions, the evaluation does not go back into the node. For
 * example, `not` needs only one solution. Then the node has no [REDO] after that [EXIT].
 */
enum class Op {
    /** The evaluation of the node starts. OPA's trace calls it `Eval` for an expression. */
    ENTER,

    /** The node gives a solution. The evaluation continues after the node. */
    EXIT,

    /** The evaluation goes back into the node to find its next solution. */
    REDO,

    /** The node has no solution. */
    FAIL,
}
