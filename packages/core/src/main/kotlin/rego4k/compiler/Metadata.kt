package rego4k.compiler

import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var

/** The values of `rego.metadata.chain()` and `rego.metadata.rule()` in one rule. The compiler puts them in as constants. */
internal class RuleMetadata(private val chain: Value, private val rule: Value) {
    /**
     * The term that replaces [call] in the rule, as OPA does (`rewriteRegoMetadataCalls`), or null if [call] is not a call of
     * `rego.metadata.chain` or `rego.metadata.rule`. A call without arguments is the value. A call with an output is a unification.
     *
     * ```rego
     * rego.metadata.rule()      # {"title": "Allow"}
     * rego.metadata.rule(x)     # x = {"title": "Allow"}
     * ```
     */
    fun replace(call: Call): Term? {
        val value = when (call.opName) {
            "rego.metadata.chain" -> chain
            "rego.metadata.rule" -> rule
            else -> return null
        }
        return when (call.args.size) {
            0 -> Scalar(value)
            1 -> Call(Ref(Var("eq"), emptyList()), listOf(call.args[0], Scalar(value)), call.location)
            else -> null
        }
    }

    /**
     * The expression that replaces [e] in the rule, or null if [e] is not a call of `rego.metadata.chain` or
     * `rego.metadata.rule`. As in OPA, the new expression has no `not` and no `with` modifiers.
     *
     * ```rego
     * not rego.metadata.rule()                 # {}: a rule without annotations
     * rego.metadata.rule(x) with input as 1    # x = {}
     * ```
     */
    fun replace(e: Expr): Expr? {
        val call = ((e.kind as? Not)?.expr ?: e).let { (it.kind as? TermExpr)?.term as? Call } ?: return null
        return replace(call)?.let { Expr(TermExpr(it), location = e.location) }
    }
}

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
            // The parser permits only the scopes `rule` and `document` on a rule.
            for (r in m.rules) r.annotations?.takeIf { scopeOf(it) == "document" }?.let { a ->
                documents.putIfAbsent(pkg + headPath(r.head.ref).first, a)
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
