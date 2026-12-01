package rego4k.lsp.resolution

/**
 * A scope of local vars: the args of a rule, a rule body, the body of a comprehension or the body of `every`.
 * The [parent] is the scope around it. Two scopes are equal only if they are the same object.
 *
 * ```rego
 * f(x) := y if {                  # the args scope: x
 *     y := [z | some z in x]      # the body scope (parent: the args scope): y. The comprehension scope (parent: the body scope): z
 * }
 * ```
 */
internal class Scope(private val parent: Scope?) {
    /** The names that the scope declares: with `:=`, with `some`, as args, or as the key and the value of `every`. */
    val declared = HashSet<String>()

    /** The names of the vars in the scope itself, not in a nested scope. */
    val occurring = HashSet<String>()

    private val localVars = HashMap<String, Target.LocalVar>()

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
