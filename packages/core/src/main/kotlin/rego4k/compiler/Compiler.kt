@file:OptIn(Rego4kVolatile::class)

package rego4k.compiler

import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.compiler.checks.CompileErrors
import rego4k.compiler.checks.LocalVars
import rego4k.compiler.checks.ruleConflicts
import rego4k.compiler.checks.FunctionCalls
import rego4k.compiler.checks.RuleGraph
import rego4k.compiler.checks.RulePath
import rego4k.compiler.checks.WithTargets
import rego4k.compiler.checks.recursion
import rego4k.compiler.checks.safevars.UnsafeVars
import rego4k.compiler.checks.safevars.DynamicTerms
import rego4k.compiler.checks.safevars.Expansion
import rego4k.compiler.checks.safevars.Moves
import rego4k.compiler.checks.safevars.PrintCalls
import rego4k.compiler.checks.safevars.TemplateStrings
import rego4k.compiler.typecheck.TypeChecker
import rego4k.compiler.typecheck.TypedRule
import rego4k.optins.Rego4kVolatile
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.values.Str
import rego4k.types.FunctionType
import rego4k.types.Type
import rego4k.types.ScalarType
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.ast.terms.refToName
import rego4k.compiler.checks.throwAll
import rego4k.errors.RegoException
import rego4k.compiler.resolution.Resolver
import rego4k.compiler.resolution.UniqueNames
import rego4k.compiler.resolution.resolveDefault
import rego4k.compiler.resolution.resolveDefined
import rego4k.compiler.resolution.resolveQuery
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.ast.traversals.collectVars
import rego4k.parser.body

/**
 * The function that OPA makes of a template string (`internal.template_string`). The checks of OPA examine its calls
 * (see [rego4k.compiler.checks.safevars.Expansion]). The evaluator evaluates a template string itself.
 */
internal val TEMPLATE_STRING = Ref(Var("internal"), listOf(Scalar(Str("template_string"))))

/** The types of the functions that a policy can call without a rule: the [builtins], and the call of a template string (see [TEMPLATE_STRING]). */
fun functionTypes(builtins: Map<String, FunctionType>): Map<String, FunctionType> =
    builtins + (refToName(TEMPLATE_STRING) to Type.function(Type.arrayOf(Type.ANY), result = ScalarType.STRING))

/**
 * Compiles parsed modules into a [CompiledPolicy], and queries into a [CompiledQuery]. `Rego` gets it as a part, so that
 * a user can replace it or decorate it. `Compiler(builtins, generative)` gives [RegoCompiler], the compiler of rego4k.
 */
interface Compiler {
    /** Compiles [modules] into a policy. If the modules have errors, it throws a [RegoException] with all the errors of the stage that failed. */
    fun compile(modules: List<Module>): CompiledPolicy

    /** Compiles a query against [policy]. The arities of the functions of [policy] show the output argument of a call. */
    fun compileQuery(body: Body, policy: CompiledPolicy): CompiledQuery

    companion object {
        /**
         * The compiler of rego4k, with the type checker of OPA. [builtins] are the types of the builtins, by name.
         * [generative] are the names of the builtins that give any number of results, for example `walk`.
         */
        operator fun invoke(builtins: Map<String, FunctionType>, generative: Set<String>): Compiler =
            RegoCompiler(builtins, generative, TypeChecker(functionTypes(builtins)))
    }
}

/**
 * The compiler of rego4k (see [Compiler]). [builtins] are the types of the builtins, by name. `print` is not a builtin:
 * the evaluator handles it. [generative] are the names of the builtins that give any number of results, for example
 * `walk`. The constructor is volatile, because the [typeChecker] is volatile.
 *
 * The compiler has stages, in the order of OPA's stages, so that a program with more than one error gets the errors of OPA.
 * A stage with an error stops the compile, and the compile throws all its errors (`checks/Errors.kt`):
 * 1. It examines the args of functions that are `input` or `data` (`rootShadows` in `Globals.kt`). Then it examines the
 *    names of the imports of each module (`duplicateImports` in `Globals.kt`). These errors do not stop the compile.
 *    Then it examines the declarations of local vars (`checks/LocalVars.kt`).
 * 2. It does the rewrites of OPA (`checks/safevars/Expansion.kt`). Then it examines the parts of template strings
 *    (`checks/safevars/TemplateStrings.kt`), and then the arguments of `print` (`checks/safevars/PrintCalls.kt`).
 * 3. It examines the targets of the `with` modifiers (`checks/WithTargets.kt`).
 * 4. It examines the conflicts of rules (`checks/RuleConflicts.kt`).
 * 5. For each rule, it resolves the names (`resolution/`): globals become refs, and locals get unique names.
 *    It reorders each body for safety (`safety/`), so that each expression comes after the expressions that bind its vars.
 *    A call of an unknown function, or with the wrong number of arguments (`checks/FunctionCalls.kt`), is an error of this stage.
 * 6. It examines the safety of the vars in the heads of the expanded rules, then in the bodies, as OPA does
 *    (`checks/safevars/UnsafeVars.kt`). This check gives OPA's order of each body.
 * 7. It examines the recursion of rules (`checks/Recursion.kt`).
 * 8. It examines the types of the rules in OPA's order, with the [typeChecker] (`typecheck/`).
 * 9. An unsafe var that only the order of rego4k finds is an error of the last stage.
 * 10. It puts the rules into the rule tree at their paths.
 *
 * Each compile has its own state, so a compiler can compile many policies and queries, also at the same time.
 *
 * Two of them are equal if they give the same results: their builtins have the same signatures
 * ([FunctionType.signature]), their [generative] builtins are the same and their type checkers are equal. The key of a
 * cached policy compares them.
 */
class RegoCompiler @Rego4kVolatile constructor(
    private val builtins: Map<String, FunctionType>,
    private val generative: Set<String>,
    private val typeChecker: TypeChecker,
) : Compiler {
    private val signatures = builtins.mapValues { it.value.signature }

    /** The types of the functions, with the call that OPA makes of a template string (see [functionTypes]). */
    private val types = functionTypes(builtins)

    private fun builtinArity(name: String): Int? = if (name == "print") -1 else types[name]?.args?.size

    /** The names of the builtins, with `eq` (`=`), `assign` (`:=`) and `print`, which the evaluator handles itself. */
    private val builtinNames = builtins.keys + setOf("eq", "assign", "print")

    override fun compile(modules: List<Module>): CompiledPolicy {
        val names = UniqueNames()
        val errors = CompileErrors()
        errors.stage(rootShadows(modules))
        errors.recoverable(duplicateImports(modules))
        val unused = mutableListOf<RegoException>()
        val localVarErrors = modules.flatMap { m -> m.rules.flatMap { LocalVars.check(it, unused) } }
        errors.recoverable(unused)
        errors.stage(localVarErrors)
        val globalsByPackage = packageGlobals(modules)
        val metadata = Metadata(modules)
        val arity = functionArities(modules).let { functions -> { name: String -> functions[name] ?: builtinArity(name) } }
        val subjects = HashMap<String, Term>()
        val moves = Moves()
        val branches = modules.flatMap { m ->
            val pkg = packagePath(m.pkg)
            val expansion = Expansion(moduleGlobals(m, globalsByPackage.getValue(pkg)), names, arity, moves)
            m.rules.flatMap { rule -> generateSequence(rule) { (it as? Rule.Defined)?.elseRule }.map { rule to it } }
                .map { (rule, r) -> pkg to if (r is Rule.Defined) expansion.rule(r, metadata.of(pkg, rule)) else r }
                .also { subjects += expansion.subjects }
        }
        val defined = branches.mapNotNull { (_, r) -> r as? Rule.Defined }
        errors.stage(defined.flatMap { TemplateStrings(arity).check(it) })
        errors.stage(defined.flatMap { PrintCalls(arity, moves).check(it) })
        errors.stage(metadata.errors)
        val rulesByPath = modules.flatMap { m -> m.rules.map { (packagePath(m.pkg) + headPath(it.head.ref).first) to it } }.groupBy({ it.first }, { it.second })
        val withTargets = WithTargets(rulesByPath::containsKey, builtinNames, generative)
        errors.stage(modules.flatMap { m ->
            val globals = moduleGlobals(m, globalsByPackage.getValue(packagePath(m.pkg)))
            m.rules.flatMap { withTargets.check(it, globals) }
        })
        errors.stage(ruleConflicts(modules))

        val root = RuleNode()
        val resolutionErrors = mutableListOf<RegoException>()
        for (module in modules) {
            val pkg = packagePath(module.pkg)
            pkg.fold(root) { node, name -> node.child(name) }.isPackage = true
            val globals = moduleGlobals(module, globalsByPackage.getValue(pkg))
            val notBodies = module.imports.any { it.enablesNotBodies }
            for (rule in module.rules) {
                val resolver = Resolver(globals, arity, names, { alwaysDefined(rulesByPath[it].orEmpty()) }, metadata.of(pkg, rule), notBodies, pkg)
                val (resolved, chain) = try {
                    when (rule) {
                        is Rule.Default -> resolver.resolveDefault(rule) to emptyList()
                        is Rule.Defined -> generateSequence(rule) { it.elseRule }.map { resolver.resolveDefined(it) }.toList().let { it.first() to it }
                    }
                } catch (e: RegoException) {
                    resolutionErrors += e
                    continue
                }
                val (ground, suffix) = headPath(resolved.head.ref)
                ground.fold(root) { node, name -> node.child(name) }.rules += CompiledRule(suffix, resolved, chain, isPartialObject(rule))
            }
        }
        val calls = modules.flatMap { m ->
            val check = FunctionCalls(moduleGlobals(m, globalsByPackage.getValue(packagePath(m.pkg))), arity, builtins)
            m.rules.flatMap { check.check(it) }
        }
        errors.stage(calls)

        val safety = UnsafeVars(arity)
        errors.stage(defined.flatMap { safety.checkHead(it) })
        val checked = branches.map { (pkg, r) -> pkg to if (r is Rule.Defined) safety.check(r) else null }
        errors.stage(checked.flatMap { it.second?.errors.orEmpty() })

        val dynamics = DynamicTerms(names)
        val typed = branches.zip(checked) { (pkg, r), (_, c) ->
            val ordered = if (r is Rule.Defined) r.copy(body = dynamics.body(c!!.body)) else r
            val (ground, suffix) = headPath(r.head.ref)
            val scalars = suffix.takeWhile { it is Scalar }.map { (it as Scalar).value }
            TypedRule((pkg + ground).map(::Str) + scalars, suffix.drop(scalars.size), ordered)
        }
        val graph = RuleGraph(typed.map { RulePath(it.path, it.rule) })
        errors.stage(recursion(graph))
        val types = typeChecker.checkRules(typed, graph, subjects + dynamics.subjects)
        errors.stage(types.errors)
        errors.finish(resolutionErrors)
        return CompiledPolicy(root, types.types, modules.map { packagePath(it.pkg) })
    }

    /** See [CompiledRule.isPartialObject]. [rule] is a rule as the parser gives it. */
    private fun isPartialObject(rule: Rule) =
        rule is Rule.Defined && rule.body.isEmpty() && rule.kind == RuleKind.SINGLE && rule.head.ref.path.size == 1

    override fun compileQuery(body: Body, policy: CompiledPolicy): CompiledQuery {
        throwAll(LocalVars.check(body))
        val names = UniqueNames()
        val arity = { name: String -> policy.functionArity(name) ?: builtinArity(name) }
        val captures = QueryCaptures(arity, generative, names)
        val moves = Moves()
        val expansion = Expansion(emptyMap(), names, arity, moves)
        val expanded = expansion.query(captures.captured(body))
        throwAll(TemplateStrings(arity).check(expanded))
        throwAll(PrintCalls(arity, moves).check(expanded))
        throwAll(WithTargets({ policy.root.find(it)?.rules?.isNotEmpty() == true }, builtinNames, generative).check(body))
        // Without checks, a captured false gives a result in OPA's `rego` package. The evaluator gives none, as OPA's
        // `topdown` package and its conformance suite do. Thus it evaluates such a query without captures.
        val evaluated = if (captures.checks(body)) captures.captured(body) else body
        val resolved = runCatching { Resolver(emptyMap(), arity, names, { path -> alwaysDefined(policy.root.find(path)?.rules.orEmpty().map { it.rule }) }).resolveQuery(evaluated) }
        throwAll(FunctionCalls(emptyMap(), arity, builtins).check(body))
        val checked = UnsafeVars(arity).check(expanded)
        throwAll(checked.errors)
        val dynamics = DynamicTerms(names)
        val typedQuery = dynamics.body(checked.body)
        throwAll(typeChecker.checkQuery(typedQuery, policy.ruleTypes, RuleGraph(rulePaths(policy.root, emptyList())), expansion.subjects + dynamics.subjects))
        val query = resolved.getOrThrow()
        val vars = linkedSetOf<String>()
        query.forEach { collectVars(it, vars, deep = false, declarations = true) }
        return CompiledQuery(query, vars.filter { !it.contains("$") })
    }

    /** The rules of the tree at [node], with their paths in the data document. [path] is the path of [node]. */
    private fun rulePaths(node: RuleNode, path: List<String>): List<RulePath> =
        node.rules.flatMap { r ->
            val scalars = r.suffix.takeWhile { it is Scalar }.map { (it as Scalar).value }
            r.elseChain.ifEmpty { listOf(r.rule) }.map { RulePath(path.map(::Str) + scalars, it) }
        } + node.children.flatMap { (name, child) -> rulePaths(child, path + name) }

    /** The arity of each function, by full name (`data.pkg.f`). The compiler needs it to find the output argument of a call. */
    private fun functionArities(modules: List<Module>): Map<String, Int> = modules.flatMap { m ->
        m.rules.mapNotNull { r -> r.head.args?.let { args -> "data." + (packagePath(m.pkg) + headPath(r.head.ref).first).joinToString(".") to args.size } }
    }.toMap()

    override fun equals(other: Any?) =
        this === other || other is RegoCompiler && signatures == other.signatures && generative == other.generative && typeChecker == other.typeChecker

    override fun hashCode() = signatures.hashCode()
}
