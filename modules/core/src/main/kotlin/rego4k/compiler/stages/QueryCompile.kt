package rego4k.compiler.stages

import rego4k.ast.Body
import rego4k.ast.traversals.collectVars
import rego4k.compiler.QueryCaptures
import rego4k.compiler.RegoCompiler
import rego4k.compiler.alwaysDefined
import rego4k.compiler.checks.FunctionCalls
import rego4k.compiler.checks.LocalVars
import rego4k.compiler.checks.graphs.RuleGraph
import rego4k.compiler.checks.WithTargets
import rego4k.compiler.checks.safevars.DynamicTerms
import rego4k.compiler.checks.safevars.Expansion
import rego4k.compiler.checks.safevars.Moves
import rego4k.compiler.checks.safevars.PrintCalls
import rego4k.compiler.checks.safevars.TemplateStrings
import rego4k.compiler.checks.safevars.UnsafeVars
import rego4k.compiler.checks.throwAll
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.resolution.Resolver
import rego4k.compiler.resolution.UniqueNames
import rego4k.compiler.resolution.resolveQuery

/**
 * One compile of the query [body] against the [policy] by the [compiler]. If the query is for a [partial]
 * evaluation, the compile does not capture the values of its expressions (see [QueryCaptures]), and `a == b` becomes the
 * unification `a = b` after the safety check, as in OPA's `rego` package. Thus `{"a": 1} == {"b": 1}` is a type error there. [compile] runs the stages in the order of OPA's
 * query compiler. A stage with an error stops the compile, and throws its errors. The arities of the functions of
 * [policy] show the output argument of a call.
 *
 * The stages share the state of the compile, for example the unique names of the vars. Thus each stage is a private
 * function: a stage out of its order breaks the state of the later stages.
 */
class QueryCompile(private val compiler: RegoCompiler, private val body: Body, private val policy: CompiledPolicy, private val partial: Boolean) {
    private val names = UniqueNames()
    private val arity = { name: String -> policy.functionArity(name) ?: compiler.builtinArity(name) }
    private val captures = QueryCaptures(arity, compiler.generative, names)
    private val moves = Moves()
    private val expansion = Expansion(emptyMap(), names, arity, moves)

    /** Compiles the query: the list of the stages, in their order. */
    fun compile(): CompiledQuery {
        throwAll(LocalVars.check(body))
        val expanded = rewrite()
        checkRewrites(expanded)
        checkWithTargets()
        val captured = captured()
        val resolved = resolve(captured.body)
        checkFunctionCalls()
        val ordered = checkSafety(expanded)
        checkTypes(ordered)
        val query = resolved.getOrThrow()
        val vars = linkedSetOf<String>()
        query.forEach { collectVars(it, vars, deep = false, declarations = true) }
        return CompiledQuery(query, vars.filter { !it.contains("$") }, captured.values)
    }

    /** Captures the values of the query (see [QueryCaptures]), and does the rewrites of OPA (`checks/safevars/Expansion.kt`). */
    private fun rewrite(): Body = expansion.query(captured().body)

    /**
     * The query with the vars that capture the values of its expressions (see [QueryCaptures]). A query
     * for a [partial] evaluation has no captures, as in OPA's `rego` package.
     */
    private fun captured(): QueryCaptures.Captured = if (partial) QueryCaptures.Captured(body, emptyList()) else captures.captured(body)

    /** Examines the parts of template strings, then the arguments of `print`, in the [expanded] query. */
    private fun checkRewrites(expanded: Body) {
        throwAll(TemplateStrings(arity, moves, compiler.generative).check(expanded))
        throwAll(PrintCalls(arity, moves).check(expanded))
    }

    /** Examines the targets of the `with` modifiers (`checks/WithTargets.kt`). */
    private fun checkWithTargets() {
        throwAll(WithTargets({ policy.root.find(it)?.rules?.isNotEmpty() == true }, compiler.builtinNames, compiler.generative).check(body))
    }

    /**
     * Resolves the names of the [captured] query (see [QueryCaptures]), and reorders it for safety. An error of this
     * stage comes after the errors of the stages of OPA, so the result holds it. As in OPA's `rego` package, a query with
     * one expression and no iteration has no check: a captured `false` gives a solution.
     */
    private fun resolve(captured: Body): Result<Body> = runCatching {
        Resolver(emptyMap(), arity, names, { path -> alwaysDefined(policy.root.find(path)?.rules.orEmpty().map { it.rule }) }, equalsAsUnification = partial)
            .resolveQuery(captured)
    }

    /** Examines each call of an unknown function, or with the wrong number of arguments (`checks/FunctionCalls.kt`). */
    private fun checkFunctionCalls() {
        throwAll(FunctionCalls(emptyMap(), arity, compiler.builtins).check(body))
    }

    /** Examines the safety of the vars of the [expanded] query. Returns the query in OPA's order. */
    private fun checkSafety(expanded: Body): Body {
        val checked = UnsafeVars(arity).check(expanded)
        throwAll(checked.errors)
        return checked.body
    }

    /** Examines the types of the [ordered] query against the types of the rules of the [policy]. */
    private fun checkTypes(ordered: Body) {
        val dynamics = DynamicTerms(names, equalsAsUnification = partial)
        val typedQuery = dynamics.body(ordered)
        throwAll(compiler.typeChecker.checkQuery(typedQuery, policy.ruleTypes, RuleGraph.of(policy.root), expansion.subjects + dynamics.subjects, partial))
    }
}
