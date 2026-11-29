package rego4k.ast

import rego4k.ast.term.*

/**
 * The part of a rule before `if`: what it defines and with what value.
 *
 * ```rego
 * allow if { ... }                 # Head(ref = allow): value absent, meaning true
 * max_age := 30                    # Head(ref = max_age, value = 30, assign = true)
 * roles[user] := r if { ... }      # Head(ref = roles[user], value = r, assign = true)
 * admins contains u if { ... }     # Head(ref = admins, key = u)
 * double(x) := y if { ... }        # Head(ref = double, args = [x], value = y, assign = true)
 * p = 1                            # Head(ref = p, value = 1, assign = false): the older `=` form, still accepted
 * ```
 */
data class Head(
    /** Full head ref, e.g. `p`, `p.q[x]`. After compilation, prefixed with `data.<package>`. */
    val ref: Ref,
    /** For functions: the parameter terms, which may be patterns such as `f([a, b])`. Null for other rules. */
    val args: List<Term>? = null,
    /** For `contains` rules: the member term. */
    val key: Term? = null,
    /** The rule's value; null means `true`, as in `allow if { ... }`. */
    val value: Term? = null,
    /** Whether the value was given with `:=` rather than `=`. */
    val assign: Boolean = false,
)
