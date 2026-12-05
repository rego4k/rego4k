package rego4k

import rego4k.ast.Module
import rego4k.budgets.Budget
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.Builtins
import rego4k.caches.CachedPolicy
import rego4k.caches.CanonicalForm
import rego4k.caches.PolicyKey
import rego4k.caches.RegoCache
import rego4k.compiler.Compiler
import rego4k.evaluator.Evaluator
import rego4k.parser.grammar.Parser
import rego4k.types.Type
import rego4k.values.Value
import java.time.InstantSource
import java.time.ZoneId

/**
 * The engine of rego4k: a [Rego] with the parts that it gets (see [Rego.Companion.invoke]). If [pure] is true, it
 * rejects each impure builtin.
 */
class RegoEngine(
    override val builtins: Builtins,
    override val parser: Parser,
    override val compiler: Compiler,
    override val evaluator: Evaluator,
    override val cache: RegoCache,
    override val clock: InstantSource,
    override val localZone: ZoneId,
    override val runtime: Value,
    override val budget: Budget,
    pure: Boolean,
) : Rego {
    init {
        val impure = builtins.impure
        require(!pure || impure.isEmpty()) { "a pure Rego cannot have impure builtins: ${impure.sorted().joinToString(", ")}" }
    }

    override fun compile(modules: Map<RegoFileName, RegoFile>): Rego.Policy {
        val cached = cache.policy({ key(modules) }) { compiler.compile(modules.map { (name, file) -> parser.parseModule(file.source, name.value) }) }
        return Rego.Policy(this, cached)
    }

    /** The key of [modules] in the [cache]: the SHA-256 hash of the modules, with the [parser] and the [compiler]. */
    private fun key(modules: Map<RegoFileName, RegoFile>): PolicyKey {
        val hash = CanonicalForm().run {
            size(modules.size)
            for ((name, file) in modules) {
                text(name.value)
                text(file.source)
            }
            sha256()
        }
        return PolicyKey(hash, parser, compiler)
    }

    override fun compileModules(modules: List<Module>): Rego.Policy = Rego.Policy(this,
        CachedPolicy(compiler.compile(modules))
    )
}

/**
 * `rego.metadata.chain` and `rego.metadata.rule`. In a rule, the compiler replaces a call of `rego.metadata.*` with the
 * metadata of the rule. Thus these two builtins run only in a query, where they give an error, as in OPA.
 * `Rego` adds them to its builtins. If you make a `Compiler` yourself, give it their types, so that a rule can call them.
 */
val metadataBuiltins = Builtins.of(
    Builtin.Pure(
        "rego.metadata.chain",
        Type.function(result = "chain" to Type.arrayOf(Type.ANY)),
        description = "Returns the chain of metadata for the active rule.\n" +
                "Ordered starting at the active rule, going outward to the most distant node in its package ancestry.\n" +
                "A chain entry is a JSON document with two members: \"path\", an array representing the path of the node; and \"annotations\", a JSON document containing the annotations declared for the node.\n" +
                "The first entry in the chain always points to the active rule, even if it has no declared annotations (in which case the \"annotations\" member is not present).",
    ) { outsideRule("rego.metadata.chain") },
    Builtin.Pure(
        "rego.metadata.rule",
        Type.function(result = "output" to Type.ANY),
        description = "Returns annotations declared for the active rule and using the _rule_ scope."
    ) { outsideRule("rego.metadata.rule") },
)

private fun outsideRule(name: String): Nothing =
    throw BuiltinException("the $name function must only be called within the scope of a rule")