package rego4k.compiler

import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.annotations.Annotation
import rego4k.errors.RegoException
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.optins.Rego4kVolatile

/** The values of `rego.metadata.chain()` and `rego.metadata.rule()` in one rule. The compiler puts them in as constants. */
@Rego4kVolatile class RuleMetadata(private val chain: Value, private val rule: Value) {
    /**
     * The term that replaces [call] in the rule, as OPA does (`rewriteRegoMetadataCalls`), or null if [call] is not a call of
     * `rego.metadata.chain` or `rego.metadata.rule`. A call without arguments is the value. A call with an output is a unification.
     * [term] gives the term of the value, by the name of the builtin. OPA's checks see a var that the body binds to the value.
     *
     * ```rego
     * rego.metadata.rule()      # {"title": "Allow"}
     * rego.metadata.rule(x)     # x = {"title": "Allow"}
     * ```
     */
    fun replace(call: Call, term: (String, Value) -> Term = { _, value -> Scalar(value) }): Term? {
        val value = when (call.opName) {
            "rego.metadata.chain" -> chain
            "rego.metadata.rule" -> rule
            else -> return null
        }
        return when (call.args.size) {
            0 -> term(call.opName, value)
            1 -> Call(Ref(Var("eq"), emptyList()), listOf(call.args[0], term(call.opName, value)), call.location)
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
    fun replace(e: Expr, term: (String, Value) -> Term = { _, value -> Scalar(value) }): Expr? =
        e.metadataCall?.let { replace(it, term) }?.let { Expr(TermExpr(it), location = e.location) }
}

/**
 * The call of `rego.metadata.chain` or `rego.metadata.rule` that the expression is, also under `not`, or null. In a rule,
 * the compiler replaces such an expression (see [RuleMetadata.replace]).
 */
@Rego4kVolatile val Expr.metadataCall: Call?
    get() = ((kind as? Not)?.expr ?: this).let { (it.kind as? TermExpr)?.term as? Call }
        ?.takeIf { (it.opName == "rego.metadata.chain" || it.opName == "rego.metadata.rule") && it.args.size <= 1 }

/**
 * The `# METADATA` blocks of all modules, as OPA's `AnnotationSet` holds them:
 * - A rule can have more than one block of the scope `rule`.
 * - A package can have only one block of the scope `package`, also in two modules.
 * - A path can have only one block of the scope `document` or `subpackages`. The path of a `document` block is the path
 *   of its rule. The path of a `subpackages` block is the path of its package.
 *
 * [errors] has a type error for each block that breaks these rules, as in OPA. The first block in the order of the
 * file names and the rows counts.
 */
@Rego4kVolatile class Metadata(modules: List<Module>) {
    private val packages = HashMap<List<String>, Annotation>()
    private val paths = HashMap<List<String>, Annotation>()
    val errors = mutableListOf<RegoException>()

    init {
        val blocks = modules.flatMap { m ->
            val pkg = packagePath(m.pkg)
            m.annotations.map { pkg to it } + m.rules.flatMap { r -> r.annotations.map { (pkg + headPath(r.head.ref).first) to it } }
        }
        for ((path, block) in blocks.sortedWith(compareBy({ it.second.location.file }, { it.second.location.row }))) {
            when (block.scope) {
                "package" -> add(packages, path, block)
                "document", "subpackages" -> add(paths, path, block)
            }
        }
    }

    private fun add(blocks: HashMap<List<String>, Annotation>, path: List<String>, block: Annotation) {
        val first = blocks.putIfAbsent(path, block) ?: return
        errors += RegoException(RegoException.TYPE, "${block.scope} annotation redeclared: ${first.location}", block.location)
    }

    /**
     * The metadata of [rule] in package [pkg]. The chain starts at the `rule` blocks of the rule, from the block nearest
     * to the rule. Then it has the block of the path of the rule, of its package, and of each path of the package from
     * the nearest. `rego.metadata.rule()` gives the first `rule` block in the source.
     */
    fun of(pkg: List<String>, rule: Rule): RuleMetadata {
        val path = pkg + headPath(rule.head.ref).first
        val own = rule.annotations.filter { it.scope == "rule" }
        val chain = own.reversed().map { entry(path, it.value) }.ifEmpty { listOf(entry(path, null)) }.toMutableList()
        paths[path]?.let { chain += entry(path, it.value) }
        packages[pkg]?.let { chain += entry(pkg, it.value) }
        for (n in pkg.size downTo 1) paths[pkg.subList(0, n)]?.let { chain += entry(pkg.subList(0, n), it.value) }
        return RuleMetadata(Arr(chain), own.firstOrNull()?.value ?: Obj.EMPTY)
    }

    private fun entry(path: List<String>, annotations: Value?) =
        Obj(listOfNotNull(Str("path") to Arr(path.map { Str(it) }), annotations?.let { Str("annotations") to it }))
}
