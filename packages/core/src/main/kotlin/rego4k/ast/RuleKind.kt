package rego4k.ast

/**
 * The three kinds of rule. [Rule.kind] gets the kind of a rule from its [Head]:
 *
 * ```rego
 * allow if input.admin                 # SINGLE    Head(ref = allow): one value, here true
 * max_age := 30                        # SINGLE    Head(ref = max_age, value = 30, assign = true)
 * roles[user] := r if { ... }          # SINGLE    Head(ref = roles[user], value = r, assign = true): one value per key
 * admins contains u if { ... }         # MULTI     Head(ref = admins, key = u): contributes members to a set
 * double(x) := y if { y := x * 2 }     # FUNCTION  Head(ref = double, args = [x], value = y, assign = true)
 * ```
 */
enum class RuleKind { SINGLE, MULTI, FUNCTION }
