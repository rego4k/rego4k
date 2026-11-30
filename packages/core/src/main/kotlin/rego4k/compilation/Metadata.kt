package rego4k.compilation

import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.ast.Module
import rego4k.ast.Rule

/** The values of `rego.metadata.chain()` and `rego.metadata.rule()` in one rule. The compiler puts them in as constants. */
internal class RuleMetadata(val chain: Value, val rule: Value)

/**
 * The `# METADATA` annotations of all modules, by scope: `package`, `subpackages`, `document` and `rule`.
 * If two annotations have the same scope and path, the first one wins.
 */
internal class Metadata(modules: List<Module>) {
    private val packages = HashMap<List<String>, Value>()
    private val subpackages = HashMap<List<String>, Value>()
    private val documents = HashMap<List<String>, Value>()

    init {
        for (m in modules) {
            val pkg = packagePath(m.pkg)
            m.annotations?.let { a -> if (scopeOf(a) == "subpackages") subpackages.putIfAbsent(pkg, a) else packages.putIfAbsent(pkg, a) }
            for (r in m.rules) r.annotations?.let { a ->
                when (scopeOf(a)) {
                    "document" -> documents.putIfAbsent(pkg + headPath(r.head.ref).first, a)
                    "package" -> packages.putIfAbsent(pkg, a)
                    "subpackages" -> subpackages.putIfAbsent(pkg, a)
                }
            }
        }
    }

    /**
     * The metadata of [rule] in package [pkg]. The chain starts at the rule, then has the annotations of its
     * document, its package, and each enclosing package from the nearest.
     */
    fun of(pkg: List<String>, rule: Rule): RuleMetadata {
        val path = pkg + headPath(rule.head.ref).first
        val own = rule.annotations?.takeIf { scopeOf(it) == "rule" }
        val chain = mutableListOf<Value>(entry(path, own))
        documents[path]?.let { chain += entry(path, it) }
        packages[pkg]?.let { chain += entry(pkg, it) }
        for (n in pkg.size downTo 1) subpackages[pkg.subList(0, n)]?.let { chain += entry(pkg.subList(0, n), it) }
        return RuleMetadata(Arr(chain), own ?: Obj.EMPTY)
    }

    private fun scopeOf(a: Value) = ((a as? Obj)?.get("scope") as? Str)?.value

    private fun entry(path: List<String>, annotations: Value?) =
        Obj(listOfNotNull(Str("path") to Arr(path.map { Str(it) }), annotations?.let { Str("annotations") to it }))
}
