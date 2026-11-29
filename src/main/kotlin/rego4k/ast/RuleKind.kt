package rego4k.ast

/**
 * The three shapes of rule, as derived by [Rule.kind] from its [Head]:
 *
 * ```rego
 * allow if input.admin                 # SINGLE: one value (here true) for a document
 * max_age := 30                        # SINGLE
 * roles[user] := r if { ... }          # SINGLE: one value per key, the key being part of the ref
 * admins contains u if { ... }         # MULTI: contributes members to a set
 * double(x) := y if { y := x * 2 }     # FUNCTION: called with arguments
 * ```
 */
enum class RuleKind { SINGLE, MULTI, FUNCTION }
