package rego4k.fuzz.generation

import rego4k.types.Type

/** A Rego term as text, with the type of its value. */
internal data class Term(val text: String, val type: Type)

/**
 * A rule that a later rule or the query can use. [type] is the type of the ref `data.<pkg>.<name>`, or the result type
 * of a function. A function has the types of its [params]. Other rules have no params.
 */
internal data class RuleSignature(val pkg: String, val name: String, val type: Type, val params: List<Type>?)

/** A builtin function: the types of its [args] and of its [result]. */
data class BuiltinSignature(val name: String, val args: List<Type>, val result: Type)

/**
 * The names that a body can use: the bound [vars] with their types, and the [rules] before the current rule.
 * [pkg] is the package of the module, or null in the query.
 *
 * A var is in [vars] only after an expression binds it. Thus a term that uses a var of the scope is safe.
 * If [canBind] is true, a term can bind a new var or have `_`, for example `data.d.a[i]` or `data.d.a[_]`.
 */
internal class Scope(val vars: MutableMap<String, Type>, val rules: List<RuleSignature>, val pkg: String?, val canBind: Boolean = true) {
    /** A scope for a nested body, for example of a comprehension. The vars that it binds stay in the nested body. */
    fun child() = Scope(vars.toMutableMap(), rules, pkg)

    /**
     * A scope for a term that must be safe without the other terms of its expression, for example the head of a rule,
     * the value of `with`, or a negated expression.
     */
    fun closed() = Scope(vars.toMutableMap(), rules, pkg, canBind = false)

    /** The vars that `some` declares in this scope. A later expression must use each of them, or OPA rejects the body. */
    val declarations = mutableListOf<String>()

    val functions get() = rules.filter { it.params != null }
    val values get() = rules.filter { it.params == null }
}
