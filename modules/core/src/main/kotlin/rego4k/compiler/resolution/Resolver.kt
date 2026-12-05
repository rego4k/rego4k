package rego4k.compiler.resolution

import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.RuleMetadata
import rego4k.compiler.safety.Safety
import rego4k.trampolines.checkpoint
import rego4k.optins.Rego4kVolatile

/**
 * Resolves the names in one rule or query. A global (a rule of the package, or an import) becomes its ref.
 * A local of a nested scope gets a unique name, so that the evaluator can keep all the vars of a rule in one map.
 * The parts of the resolver are in this package: `Rule.kt`, `Body.kt` (bodies and expressions) and `Term.kt`.
 *
 * [definedRules] tells if the rules at a path of the data document always give a value (see [rego4k.compiler.alwaysDefined]).
 * [metadata] gives the values of `rego.metadata.chain()` and `rego.metadata.rule()`. A query has none.
 * [notBodies] is true if the module enables `not { }`. Then the resolver does not rewrite a `not` (see [rewriteNot]).
 * [pkg] is the path of the package of a rule of a module, and null for a query. OPA compiles the two in different ways (see [hoistNotRefs]).
 * If [equalsAsUnification] is true, `a == b` becomes the unification `a = b` after the safety check (see [order]). OPA
 * does this for a module, and for the query of a partial evaluation.
 */
@Rego4kVolatile class Resolver(
    val globals: Map<String, Ref>,
    val arity: (String) -> Int?,
    val names: UniqueNames,
    val definedRules: (List<String>) -> Boolean,
    val metadata: RuleMetadata? = null,
    val notBodies: Boolean = false,
    val pkg: List<String>? = null,
    val equalsAsUnification: Boolean = pkg != null,
) {
    val safety = Safety(arity)

    /**
     * The unique name for a local [name] that [scope] declares. The name stays the same at the top level of a rule,
     * unless it shadows a name. In a nested scope it gets a suffix: `x$3`.
     */
    fun fresh(name: String, scope: Scope): String =
        if (scope.parent != null || scope.lookup(name) != null) "$name\$${names.next()}" else name

    /** A new var for a term that moves into an expression of its own, for example a call (see [moveNestedCalls]). */
    fun newVar() = Var("\$local${names.next()}")

    /** Declares the vars of [term] in [scope] (`some x`, `x := ...`, `some k, v in ...`). Other parts of [term] are resolved. */
    suspend fun declare(term: Term, scope: Scope): Term = declare(listOf(term), scope).single()

    /**
     * Declares the vars of [terms] in [scope], as one declaration. As in OPA, a var that occurs more than one time
     * is one var: `some x, x in xs` enumerates only the items whose key and value are equal.
     * The functions do a checkpoint of the trampoline, so a deep pattern does not overflow the stack.
     */
    suspend fun declare(terms: List<Term>, scope: Scope): List<Term> {
        val declared = HashSet<String>()
        suspend fun declare(term: Term): Term {
            checkpoint()
            return when (term) {
                is Var -> when {
                    term.isWildcard -> term
                    !declared.add(term.name) -> Var(scope.local(term.name))
                    else -> Var(fresh(term.name, scope).also { scope.declare(term.name, it) })
                }
                is ArrayTerm -> ArrayTerm(term.items.map { declare(it) })
                is ObjectTerm -> ObjectTerm(term.entries.map { (k, v) -> resolveTerm(k, scope) to declare(v) })
                else -> resolveTerm(term, scope)
            }
        }
        return terms.map { declare(it) }
    }

    /** Declares the vars of a function parameter in [scope]. Parameters keep their names. */
    suspend fun declareArg(t: Term, scope: Scope): Term {
        checkpoint()
        return when (t) {
            is Var -> if (t.isWildcard) t else Var(t.name).also { scope.declare(t.name, t.name) }
            is ArrayTerm -> ArrayTerm(t.items.map { declareArg(it, scope) })
            is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> resolveTerm(k, scope) to declareArg(v, scope) })
            else -> resolveTerm(t, scope)
        }
    }
}
