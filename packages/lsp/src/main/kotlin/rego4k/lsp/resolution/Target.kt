package rego4k.lsp.resolution

/**
 * The thing that a name in the source refers to. Two names refer to the same thing if their targets are equal.
 *
 * ```rego
 * package app
 * import data.lib.roles as r      # r: DataPath(data.lib.roles)
 *
 * allow if {
 *     some user in input.users    # user: LocalVar("user") of the scope of the body
 *     r.admin[user]               # r: DataPath(data.lib.roles), admin: DataPath(data.lib.roles.admin)
 *     count(user.groups) > 0      # count: BuiltinFunction("count")
 * }
 * ```
 */
sealed interface Target {
    /**
     * A path in the data document, for example `["data", "app", "allow"]`. A rule, a package, or a part of the value
     * of a rule has such a path.
     */
    data class DataPath(val keys: List<String>) : Target {
        /** The path as Rego text, for example `data.app.allow`. */
        override fun toString() = keys.joinToString(".")
    }

    /**
     * A local var with the [name] in one [Scope]. [Scope.localVar] gives the target, and two targets are equal only if they
     * are the same object. Thus two vars with the same name in different scopes are different targets.
     */
    class LocalVar internal constructor(val name: String) : Target

    /** A builtin function, by its [name], for example `count` or `time.now_ns`. */
    data class BuiltinFunction(val name: String) : Target
}
