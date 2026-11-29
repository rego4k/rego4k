package rego4k.ast

data class Head(
    /** Full head ref, e.g. `p`, `p.q[x]`. After compilation, prefixed with `data.<package>`. */
    val ref: Ref,
    val args: List<Term>? = null,
    /** For `contains` rules: the member term. */
    val key: Term? = null,
    val value: Term? = null,
    val assign: Boolean = false,
)
