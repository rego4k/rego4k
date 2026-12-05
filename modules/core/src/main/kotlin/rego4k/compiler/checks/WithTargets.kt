package rego4k.compiler.checks

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.sources.Location
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.traversals.exprs
import rego4k.ast.traversals.nodes
import rego4k.compiler.isPrintCall
import rego4k.compiler.metadataCall
import rego4k.errors.RegoException
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The check of the targets of `with` modifiers (`validateWith` in OPA). A target must be one of these:
 * - A ref into `input`.
 * - A ref into `data` that does not go below a rule. A modifier cannot replace a part of the value of a rule.
 *   A user function is a ref into `data` too.
 * - A builtin that a modifier can replace. `eq`, `rego.metadata.*`, the `internal.*` builtins, the generative builtins
 *   (a relation in OPA, for example `walk`) and `print` cannot be replaced.
 *
 * [hasRules] tells if the node of the rule tree at a path has rules, for example `["p", "r"]` for `r[x] := 1` in `package p`.
 * [builtins] holds the names of the builtins, and [generative] the names of the generative builtins.
 */
@Rego4kVolatile class WithTargets(
    private val hasRules: (List<String>) -> Boolean,
    private val builtins: Set<String>,
    private val generative: Set<String>,
) {
    /**
     * The errors of the modifiers of [rule], at each depth. [globals] gives the ref of each name of a rule or an import.
     * As in OPA, the check ignores the modifiers of a call of `print` (see [isPrintCall]), and the modifiers of a call of
     * `rego.metadata.*` (see [metadataCall]): OPA replaces that expression with one that has no modifiers before its check.
     * Thus the check ignores the modifiers in the closures of such a modifier too.
     */
    fun check(rule: Rule, globals: Map<String, Ref>): List<RegoException> {
        val dropped: MutableSet<Expr> = Collections.newSetFromMap(IdentityHashMap())
        return rule.exprs().flatMap { e ->
            when {
                e in dropped -> emptyList()
                e.isPrintCall || e.metadataCall != null -> emptyList<RegoException>().also { dropped += nodes(e.with.map { it.value }).filterIsInstance<Expr>() }
                else -> e.with.mapNotNull { check(resolve(it.target, globals), e.location) }
            }
        }.toList()
    }

    /** The errors of the modifiers of a query. As OPA does, the check examines only the expressions at the top level. */
    fun check(query: Body): List<RegoException> =
        query.filter { !it.isPrintCall }.flatMap { e -> e.with.mapNotNull { check(it.target, e.location) } }

    /** A target that starts with the name of a rule or an import starts with its ref. */
    private fun resolve(target: Ref, globals: Map<String, Ref>): Ref =
        globals[target.headVar?.name]?.let { Ref(it.head, it.path + target.path) } ?: target

    private fun check(target: Ref, location: Location?): RegoException? {
        val keys = target.path.map { ((it as? Scalar)?.value as? Str)?.value }
        val name = if (keys.all { it != null }) (listOf(target.headVar?.name) + keys).joinToString(".") else null
        return when {
            target.headVar?.name == "input" -> null
            target.headVar?.name == "data" -> {
                val ground = keys.dropLast(1).takeWhile { it != null }.map { it!! }
                if ((1..ground.size).any { hasRules(ground.subList(0, it)) }) {
                    RegoException(RegoException.COMPILE, "with keyword cannot partially replace virtual document(s)", location)
                } else null
            }
            name != null && name in builtins -> builtinError(name, location)
            else -> RegoException(RegoException.TYPE, "with keyword target must reference existing input, data, or a function", location)
        }
    }

    private fun builtinError(name: String, location: Location?): RegoException? {
        val message = when {
            name == "eq" || name == "rego.metadata.chain" || name == "rego.metadata.rule" -> "replacement of \"$name\" invalid"
            name.startsWith("internal.") -> "replacement of internal function \"$name\" invalid"
            name in generative -> "target must not be a relation"
            name == "print" -> "target must not be a void function"
            else -> return null
        }
        return RegoException(RegoException.COMPILE, "with keyword replacing built-in function: $message", location)
    }
}
