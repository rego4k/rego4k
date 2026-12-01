package rego4k.evaluator.tracers

/** The kind of a node of the evaluation. A node has the [Op] ports. See [TraceEvent.Port]. */
enum class NodeKind {
    /** The body of the query. */
    QUERY,

    /** The body of a rule or of an `else` branch. The rule can be complete or partial. */
    RULE,

    /** The body of a function rule or of its `else` branch, for one call. The args of the call are bound. */
    FUNCTION,

    /** An expression of a body, but not a `not` expression. */
    EXPR,

    /** A `not` expression. It gives one solution if the expression in it has no solution. */
    NOT,

    /** An expression with `with` modifiers, in the context of its modifiers. It is in the node of the expression. */
    WITH,

    /** The body of `every`, for one key and value of the domain. */
    EVERY,

    /** The body of an array, set or object comprehension. Each solution adds one item to the collection. */
    COMPREHENSION,
}
