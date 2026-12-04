package rego4k.partial

/**
 * The options of a partial evaluation, as `opa eval --partial` has them.
 * - [disableInlining] holds refs, for example `data.authz.is_admin` (`--disable-inlining`). The evaluator does not
 *   inline a rule at or below one of these refs. It writes a support rule and saves a ref to it.
 * - If [shallowInlining] is true (`--shallow-inlining`), the evaluator inlines no rule that depends on an unknown, and
 *   does no copy propagation.
 * - If [nondeterministicBuiltins] is true (`--nondeterminstic-builtins`), the evaluator calls a nondeterministic
 *   builtin, for example `time.now_ns`, if its operands are known. By default it saves each call of these builtins.
 */
data class PartialOptions(
    val disableInlining: List<String> = emptyList(),
    val shallowInlining: Boolean = false,
    val nondeterministicBuiltins: Boolean = false,
)
