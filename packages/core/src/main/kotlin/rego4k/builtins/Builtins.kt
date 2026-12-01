package rego4k.builtins

import rego4k.types.FunctionType

/**
 * The builtins that an engine can call, by name. The engine has no other builtins: operators such as `==` and `+`
 * are builtins too. If two builtins have the same name, the later builtin replaces the earlier builtin.
 *
 * Core has no builtins. Two other modules supply them, as extension properties of `Builtins`:
 * - `Builtins.stdlib` is OPA's standard library, without the `yaml.*` builtins. It is in the `rego4k-builtins-stdlib` module.
 *   To use it, `import rego4k.stdlib.stdlib`.
 * - `Builtins.yaml` holds the `yaml.*` builtins. It is in the `rego4k-builtins-yaml` module, because it is the only module
 *   that depends on snakeyaml. To use it, `import rego4k.yaml.yaml`.
 *   If an engine does not have `yaml.unmarshal`, the parser cannot read a `# METADATA` block.
 *
 * The full OPA library is `Builtins.stdlib + Builtins.yaml`.
 *
 * ```
 * Builtins.stdlib                                                       // OPA's standard library
 * Builtins.stdlib + Builtins.yaml                                       // and the yaml.* builtins
 * Builtins.stdlib + Builtin("hello", 1) { args -> Str("hello ${args.str(0)}") }   // and a builtin of your own
 * Builtins.of(Builtin("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] })  // only your own
 * ```
 */
@ConsistentCopyVisibility
data class Builtins private constructor(private val byName: Map<String, Builtin>) {
    operator fun get(name: String): Builtin? = byName[name]
    operator fun contains(name: String) = name in byName

    /** The type of each builtin, by name. */
    val types: Map<String, FunctionType> get() = byName.mapValues { it.value.type }

    /** The names of the generative builtins (see [Builtin.generative]). */
    internal val generative: Set<String> get() = byName.filterValues { it.isGenerative }.keys

    /**
     * Only the builtins with the [names]. A name that is not in these builtins has no effect.
     * For example, give an engine only the builtins that a shaken bundle needs (see `ShakenBundle` in `rego4k-bundles-core`).
     */
    fun only(names: Set<String>) = Builtins(byName.filterKeys { it in names })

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
