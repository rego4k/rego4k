package rego4k.compiler.stages

import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.compiler.Metadata
import rego4k.compiler.RegoCompiler
import rego4k.compiler.alwaysDefined
import rego4k.compiler.checks.CompileErrors
import rego4k.compiler.checks.FunctionCalls
import rego4k.compiler.checks.LocalVars
import rego4k.compiler.checks.graphs.RuleGraph
import rego4k.compiler.checks.graphs.RulePath
import rego4k.compiler.checks.WithTargets
import rego4k.compiler.checks.graphs.recursion
import rego4k.compiler.checks.ruleConflicts
import rego4k.compiler.checks.safevars.DynamicTerms
import rego4k.compiler.checks.safevars.Expansion
import rego4k.compiler.checks.safevars.Moves
import rego4k.compiler.checks.safevars.PrintCalls
import rego4k.compiler.checks.safevars.TemplateStrings
import rego4k.compiler.checks.safevars.UnsafeVars
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.compiler.duplicateImports
import rego4k.compiler.headPath
import rego4k.compiler.moduleGlobals
import rego4k.compiler.packageGlobals
import rego4k.compiler.packagePath
import rego4k.compiler.resolution.Resolver
import rego4k.compiler.resolution.UniqueNames
import rego4k.compiler.resolution.resolveDefault
import rego4k.compiler.resolution.resolveDefined
import rego4k.compiler.rootOverrides
import rego4k.compiler.rootShadows
import rego4k.compiler.typecheck.TypedRule
import rego4k.errors.RegoException
import rego4k.types.Type
import rego4k.values.Str
import rego4k.values.Value

/**
 * One compile of the [modules] of a policy by the [compiler]. [compile] runs the stages in the order of OPA's stages,
 * so that a program with more than one error gets the errors of OPA. A stage with an error stops the compile, and the
 * compile throws all its errors (see [CompileErrors]).
 *
 * The stages share the state of the compile, for example the unique names of the vars. Thus each stage is a private
 * function: a stage out of its order breaks the state of the later stages.
 */
class PolicyCompile(private val compiler: RegoCompiler, private val modules: List<Module>) {
    private val errors = CompileErrors()
    private val names = UniqueNames()

    /** The globals of each package. The stage [checkLocalVars] comes first, as in OPA. */
    private val globalsByPackage by lazy { packageGlobals(modules) }

    /** The arity of each function of the modules and of each builtin. It shows the output argument of a call. */
    private val arity = { name: String -> functionArities[name] ?: compiler.builtinArity(name) }

    /** The arity of each function of the modules, by full name (`data.pkg.f`). The first use comes after [checkLocalVars]. */
    private val functionArities: Map<String, Int> by lazy {
        modules.flatMap { m ->
            m.rules.mapNotNull { r -> r.head.args?.let { args -> "data." + (packagePath(m.pkg) + headPath(r.head.ref).first).joinToString(".") to args.size } }
        }.toMap()
    }

    /** The rules of the modules, by their paths in the data document. */
    private val rulesByPath by lazy {
        modules.flatMap { m -> m.rules.map { (packagePath(m.pkg) + headPath(it.head.ref).first) to it } }.groupBy({ it.first }, { it.second })
    }

    /** The moves of the rewrites, for the check of `print`. */
    private val moves = Moves()

    /** The term that each var of the compiler stands for, for the messages of the type checker. */
    private val subjects = HashMap<String, Term>()

    /** The errors of the resolution of names. Only rego4k finds them, so they come after the errors of OPA. */
    private val resolutionErrors = mutableListOf<RegoException>()

    /** Compiles the [modules]: the list of the stages, in their order. */
    fun compile(): CompiledPolicy {
        checkGlobals()
        checkLocalVars()
        val metadata = Metadata(modules)
        val branches = rewrite(metadata)
        checkRewrites(branches, metadata)
        checkWithTargets()
        checkRuleConflicts()
        val root = resolve(metadata)
        checkFunctionCalls()
        val typed = checkSafety(branches)
        val graph = RuleGraph(typed.map { RulePath(it.path, it.rule) })
        checkRecursion(graph)
        val types = checkTypes(typed, graph)
        errors.finish(resolutionErrors)
        return CompiledPolicy(root, types, modules.map { packagePath(it.pkg) })
    }

    /**
     * Examines the args of functions that are `input` or `data` (`rootShadows` in `Globals.kt`). Then examines the names
     * of rules, vars and imports (`rootOverrides` and `duplicateImports`). These errors do not stop the compile.
     */
    private fun checkGlobals() {
        errors.stage(rootShadows(modules))
        errors.recoverable(rootOverrides(modules))
        errors.recoverable(duplicateImports(modules))
    }

    /** Examines the declarations of local vars (`checks/LocalVars.kt`). An unused var does not stop the compile. */
    private fun checkLocalVars() {
        val unused = mutableListOf<RegoException>()
        val localVarErrors = modules.flatMap { m -> m.rules.flatMap { LocalVars.check(it, unused) } }
        errors.recoverable(unused)
        errors.stage(localVarErrors)
    }

    /**
     * Does the rewrites of OPA (`checks/safevars/Expansion.kt`) on each branch of each rule: the rule and each of its
     * `else` branches. Returns each branch with the path of its package.
     */
    private fun rewrite(metadata: Metadata): List<Branch> {
        return modules.flatMap { m ->
            val pkg = packagePath(m.pkg)
            val expansion = Expansion(moduleGlobals(m, globalsByPackage.getValue(pkg)), names, arity, moves)
            m.rules.flatMap { rule -> generateSequence(rule) { (it as? Rule.Defined)?.elseRule }.map { rule to it } }
                .map { (rule, r) -> Branch(pkg, if (r is Rule.Defined) expansion.rule(r, metadata.of(pkg, rule)) else r, isElse = r !== rule) }
                .also { subjects += expansion.subjects }
        }
    }

    /**
     * Examines the parts of template strings (`checks/safevars/TemplateStrings.kt`), then the arguments of `print`
     * (`checks/safevars/PrintCalls.kt`), then the `# METADATA` blocks.
     */
    private fun checkRewrites(branches: List<Branch>, metadata: Metadata) {
        val defined = branches.mapNotNull { it.rule as? Rule.Defined }
        errors.stage(defined.flatMap { TemplateStrings(arity, moves, compiler.generative).check(it) })
        errors.stage(defined.flatMap { PrintCalls(arity, moves).check(it) })
        errors.stage(metadata.errors)
    }

    /** Examines the targets of the `with` modifiers (`checks/WithTargets.kt`). */
    private fun checkWithTargets() {
        val withTargets = WithTargets(rulesByPath::containsKey, compiler.builtinNames, compiler.generative)
        errors.stage(modules.flatMap { m ->
            val globals = moduleGlobals(m, globalsByPackage.getValue(packagePath(m.pkg)))
            m.rules.flatMap { withTargets.check(it, globals) }
        })
    }

    /** Examines the conflicts of rules (`checks/RuleConflicts.kt`). */
    private fun checkRuleConflicts() {
        errors.stage(ruleConflicts(modules))
    }

    /**
     * Resolves the names of each rule (`resolution/`): globals become refs, and locals get unique names. Reorders each
     * body for safety (`safety/`), so that each expression comes after the expressions that bind its vars. Puts the rules
     * into the rule tree at their paths, and returns the root of the tree. An error goes to [resolutionErrors].
     */
    private fun resolve(metadata: Metadata): RuleNode {
        val root = RuleNode()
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
        return root
    }

    /** Examines each call of an unknown function, or with the wrong number of arguments (`checks/FunctionCalls.kt`). */
    private fun checkFunctionCalls() {
        errors.stage(modules.flatMap { m ->
            val check = FunctionCalls(moduleGlobals(m, globalsByPackage.getValue(packagePath(m.pkg))), arity, compiler.builtins)
            m.rules.flatMap { check.check(it) }
        })
    }

    /**
     * Examines the safety of the vars in the heads of the rewritten branches, then in the bodies, as OPA does
     * (`checks/safevars/UnsafeVars.kt`). This check gives OPA's order of each body. Returns each branch in that order,
     * with its path in the data document, for the type checker.
     */
    private fun checkSafety(branches: List<Branch>): List<TypedRule> {
        val safety = UnsafeVars(arity)
        errors.stage(branches.mapNotNull { it.rule as? Rule.Defined }.flatMap { safety.checkHead(it) })
        val checked = branches.map { if (it.rule is Rule.Defined) safety.check(it.rule) else null }
        errors.stage(checked.flatMap { it?.errors.orEmpty() })
        val dynamics = DynamicTerms(names, equalsAsUnification = true)
        val typed = branches.zip(checked) { (pkg, r, isElse), c ->
            val ordered = if (r is Rule.Defined) r.copy(body = dynamics.body(c!!.body)) else r
            val (ground, suffix) = headPath(r.head.ref)
            val scalars = suffix.takeWhile { it is Scalar }.map { (it as Scalar).value }
            TypedRule((pkg + ground).map(::Str) + scalars, suffix.drop(scalars.size), ordered, isElse)
        }
        subjects += dynamics.subjects
        return typed
    }

    /** Examines the recursion of rules (`checks/graphs/Recursion.kt`). */
    private fun checkRecursion(graph: RuleGraph) {
        errors.stage(recursion(graph))
    }

    /** Examines the types of the rules in OPA's order, with the type checker of the [compiler]. Returns the types of the rules. */
    private fun checkTypes(typed: List<TypedRule>, graph: RuleGraph): Map<List<Value>, Type> {
        val types = compiler.typeChecker.checkRules(typed, graph, subjects)
        errors.stage(types.errors)
        return types.types
    }

    /** See [CompiledRule.isPartialObject]. [rule] is a rule as the parser gives it. */
    private fun isPartialObject(rule: Rule) =
        rule is Rule.Defined && rule.body.isEmpty() && rule.kind == RuleKind.SINGLE && rule.head.ref.path.size == 1

    /** A branch of a rule (the rule or one of its `else` branches) after the rewrites, with the path of its package. */
    private data class Branch(val pkg: List<String>, val rule: Rule, val isElse: Boolean)
}
