package rego4k.ast

import rego4k.ast.terms.*
import rego4k.ast.sources.Location

/**
 * The part of a rule before `if`. It tells what the rule defines and the value that the rule gives.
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
data class Head @JvmOverloads constructor(
    /** The full ref of the head, for example `p` or `p.q[x]`. The compiler adds the prefix `data.<package>` to it. */
    val ref: Ref,
    /**
     * For a function: the parameter terms. They can be patterns, for example `f([a, b])`.
     * For other rules, it is null.
     */
    val args: List<Term>? = null,
    /** For a `contains` rule: the member term. */
    val key: Term? = null,
    /** The value of the rule. Null means `true`, as in `allow if { ... }`. */
    val value: Term? = null,
    /** Whether the rule gives the value with `:=` and not with `=`. */
    val assign: Boolean = false,
    /**
     * The location of the head, as OPA's parser gives it. Its text starts at the name and ends after the value, the key
     * or the arguments, for example `p contains x`. The head of an `else` branch starts at `else`. The head of a more body
     * (`p if { a } { b }`) has the location of the body.
     */
    val location: Location? = null,
)
