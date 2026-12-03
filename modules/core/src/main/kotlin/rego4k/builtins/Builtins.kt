package rego4k.builtins

import rego4k.builtins.contexts.PureBuiltinContext
import rego4k.types.FunctionType

/**
 * The builtins that an engine can call, by name. The engine has no other builtins: operators such as `==` and `+`
 * are builtins too. If two builtins have the same name, the later builtin replaces the earlier builtin.
 *
 * Core has no builtins. Other modules supply them, as extension properties of `Builtins`:
 * - `Builtins.stdlib` holds the pure builtins of OPA's standard library (see [Builtin.Pure]), without the `yaml.*`
 *   builtins. It is in the `rego4k-builtins-stdlib-pure` module. To use it, `import rego4k.stdlib.stdlib`.
 * - `Builtins.provided` holds the provided builtins of OPA's standard library (see [Builtin.Provided]), for example
 *   `time.now_ns` and the `time.*` builtins with the time zone data. It is in the `rego4k-builtins-stdlib-provided`
 *   module. To use it, `import rego4k.provided.provided`. Add it after `Builtins.stdlib`, because it replaces some
 *   builtins of `Builtins.stdlib`.
 * - `Builtins.impure` holds the impure builtins of OPA's standard library (see [Builtin.Impure]), for example
 *   `http.send` and `rand.intn`. It is in the `rego4k-builtins-stdlib-impure` module. To use it,
 *   `import rego4k.impure.impure`. Add it after `Builtins.stdlib`, because it replaces some builtins of `Builtins.stdlib`.
 * - `Builtins.yaml` holds the `yaml.*` builtins. It is in the `rego4k-builtins-yaml` module, because it is the only module
 *   that depends on snakeyaml. To use it, `import rego4k.yaml.yaml`.
 *   If an engine does not have `yaml.unmarshal`, the parser cannot read a `# METADATA` block.
 *
 * The full OPA library is `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.
 *
 * ```
 * Builtins.stdlib                                                       // OPA's pure standard library
 * Builtins.stdlib + Builtins.provided                                   // and the provided builtins
 * Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml  // OPA's full library
 * Builtins.stdlib + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") }   // and a builtin of your own
 * Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] })  // only your own
 * ```
 *
 * A pure builtin can call only pure builtins, and another builtin can call only pure and provided builtins (see
 * [Builtin.calls] and [PureBuiltinContext.call]). Thus the builtins cannot have a builtin that calls an impure builtin of
 * the same `Builtins`, or a pure builtin that calls a provided builtin.
 *
 * The constructor is private, because the key of each builtin must be its name. Use `Builtins.of`.
 */
@ConsistentCopyVisibility
data class Builtins private constructor(private val byName: Map<String, Builtin>) {
    init {
        for (builtin in byName.values) {
            val impure = builtin.calls.filter { byName[it] is Builtin.Impure }
            require(impure.isEmpty()) { "the builtin ${builtin.name} calls the impure builtin ${impure.first()}. A builtin can call only pure and provided builtins" }
            val provided = builtin.calls.filter { builtin is Builtin.Pure && byName[it] is Builtin.Provided }
            require(provided.isEmpty()) { "the pure builtin ${builtin.name} calls the provided builtin ${provided.first()}. A pure builtin can call only pure builtins" }
        }
    }

    operator fun get(name: String): Builtin? = byName[name]
    operator fun contains(name: String) = name in byName

    /** The type of each builtin, by name. */
    val types: Map<String, FunctionType> get() = byName.mapValues { it.value.type }

    /** The names of the generative builtins (see [Builtin.Pure.generative]). */
    val generative: Set<String> get() = byName.filterValues { it.isGenerative }.keys

    /** The names of the impure builtins (see [Builtin.Impure]). */
    val impure: Set<String> get() = byName.filterValues { it is Builtin.Impure }.keys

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
