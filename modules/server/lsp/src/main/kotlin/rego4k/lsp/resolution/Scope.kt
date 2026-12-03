package rego4k.lsp.resolution

import org.eclipse.lsp4j.Range
import rego4k.optins.Rego4kVolatile

/**
 * A scope of local vars: the args of a rule, the head of a rule, a rule body, the body of a comprehension or the body
 * of `every`. The [parent] is the scope around it. Two scopes are equal only if they are the same object.
 *
 * ```rego
 * f(x) := y if {                  # the args scope: x. The head scope (parent: the args scope): y
 *     y := [z | some z in x]      # the body scope (parent: the head scope). The comprehension scope (parent: the body scope): z
 * }
 * ```
 *
 * The vars of the head of a rule are vars of each body of the rule, for example `x` in `p contains x if { x := 1 } { x := 2 }`.
 * Thus a body ([isRuleBody]) declares a var of the head in the head scope, its [parent]. A var that only the body has
 * stays in the body.
 *
 * The [range] is the source of the scope: the rule statement for the args, the head and the bodies of a rule, or the
 * comprehension or the `every` expression for a nested scope.
 */
@Rego4kVolatile class Scope(private val parent: Scope?, val range: Range, private val isRuleBody: Boolean = false) {
    /** The names that the scope declares: with `:=`, with `some`, as args, or as the key and the value of `every`. */
    private val declared = HashSet<String>()

    /** The names of the vars in the scope itself, not in a nested scope. */
    val occurring = HashSet<String>()

    private val localVars = HashMap<String, Target.LocalVar>()

    /** The names of the local vars of this scope, not of a nested scope. */
    val localVarNames: Set<String> get() = localVars.keys

    /** Declares the var [name] in this scope, or in the head scope if this scope is a rule body and the head has the var. */
    fun declare(name: String) {
        val head = parent?.takeIf { isRuleBody && name in it.occurring }
        (head ?: this).declared += name
    }

    /** The target of the local var [name] of this scope. */
    fun localVar(name: String): Target.LocalVar = localVars.getOrPut(name) { Target.LocalVar(name) }

    /**
     * The scope of the var [name] that occurs in this scope, or null if the name refers to a global.
     *
     * As in OPA, a declaration in a scope or in a scope around it wins. Without a declaration, a [global] name refers to the
     * global, for example a rule of the package. Otherwise the var belongs to the outermost scope in which it occurs:
     * in `x = 1; y := [x | true]`, the `x` of the comprehension is the `x` of the body.
     */
    fun scopeOf(name: String, global: Boolean): Scope? {
        var outermost: Scope? = null
        var scope: Scope? = this
        while (scope != null) {
            if (name in scope.declared) return scope
            if (name in scope.occurring) outermost = scope
            scope = scope.parent
        }
        return if (global) null else outermost
    }
}
