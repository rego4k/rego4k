package rego4k.builtin

/**
 * The builtins that an engine can call, by name. The engine has no other builtins: operators such as `==` and `+`
 * are builtins too. If two builtins have the same name, the later builtin replaces the earlier builtin.
 *
 * Core has no builtins. The other modules supply them:
 * - `Builtins.stdlib` is OPA's standard library. It is an extension property in the `rego4k-stdlib` module.
 *   To use it, `import rego4k.stdlib.stdlib`.
 * - `YamlBuiltins.all` holds the `yaml.*` builtins. It is in the `rego4k-yaml` module, in the package `rego4k.yaml`.
 *
 * ```
 * Builtins.stdlib                                                       // OPA's standard library
 * Builtins.stdlib + YamlBuiltins.all                                    // and the yaml.* builtins
 * Builtins.stdlib + Builtin("hello", 1) { args -> Str("hello ${args.str(0)}") }   // and a builtin of your own
 * Builtins.of(Builtin("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] })  // only your own
 * ```
 */
@ConsistentCopyVisibility
data class Builtins private constructor(private val byName: Map<String, Builtin>) {
    operator fun get(name: String): Builtin? = byName[name]
    operator fun contains(name: String) = name in byName

    /** These builtins and [builtin]. If a builtin has the same name as [builtin], [builtin] replaces it. */
    operator fun plus(builtin: Builtin) = Builtins(byName + (builtin.name to builtin))

    /** These builtins and [other]. If a builtin has the same name as a builtin of [other], the builtin of [other] replaces it. */
    operator fun plus(other: Builtins) = Builtins(byName + other.byName)

    companion object {
        val NONE = Builtins(emptyMap())

        fun of(builtins: Iterable<Builtin>) = Builtins(builtins.associateBy { it.name })
        fun of(vararg builtins: Builtin) = of(builtins.asList())
    }
}
