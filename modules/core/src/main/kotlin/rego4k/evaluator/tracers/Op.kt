package rego4k.evaluator.tracers

/**
 * The operation of an event of OPA's trace (`topdown.Op`). The [text] is OPA's name of the operation.
 *
 * A query, a rule body, the body of `not`, a comprehension and the body of `every` are queries of the trace. Each has
 * the ports of the box model of a Prolog debugger: [ENTER], then [EXIT] and [REDO] for each solution. An expression
 * has [EVAL], then [REDO] after each solution, or [FAIL] if it has no solution.
 *
 * ```rego
 * some x in [1, 2]
 * # Eval: the evaluation of the expression starts.
 * # The expression gives the solution x = 1. The evaluation continues after the expression.
 * # Redo: the evaluation after the expression is done. The evaluation goes back into the expression.
 * # The solution x = 2, then Redo, and the expression has no more solutions.
 *
 * x == 3
 * # Eval, then Fail: the expression has no solution.
 * ```
 *
 * As in OPA, the evaluation goes back into a node even when it needs no more solutions, for example after the first
 * solution of a rule with an early exit. Then the node has a [REDO] and gives no more solutions.
 */
enum class Op(val text: String) {
    /** The evaluation of a query or of a rule starts. */
    ENTER("Enter"),

    /** A query or a rule gives a solution. The evaluation continues after it. */
    EXIT("Exit"),

    /** The evaluation of an expression starts. */
    EVAL("Eval"),

    /** The evaluation goes back into a query, a rule or an expression to find its next solution. */
    REDO("Redo"),

    /** An expression, or the unification of the head of a rule, has no solution. */
    FAIL("Fail"),

    /** A rule of a partial set or object gives a value that the set or object has already. */
    DUPLICATE("Duplicate"),

    /** The builtin `trace` gives its message. */
    NOTE("Note"),

    /** The builtin `internal.test_case` gives the path of a test case. */
    TEST_CASE("TestCase"),

    /** The rule index selects the rules of a ref. */
    INDEX("Index"),

    /** The evaluator unifies two terms. */
    UNIFY("Unify"),
}
