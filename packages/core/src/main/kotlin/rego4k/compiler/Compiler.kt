package rego4k.compiler

import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.compiler.checks.CompileErrors
import rego4k.compiler.checks.LocalVars
import rego4k.compiler.checks.ruleConflicts
import rego4k.compiler.checks.UnsafeVars
import rego4k.compiler.checks.throwFirst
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
 * Compiles parsed modules into a [CompiledPolicy], and queries into a [CompiledQuery].
 * [builtinArity] gives the declared arity of a builtin. If the builtin is unknown, it gives null.
 *
 * The compiler has stages, in the order of OPA's stages, so that a program with more than one error gets the error of OPA:
 * 1. It examines the declarations of local vars (`checks/LocalVars.kt`).
 * 2. It examines the conflicts of rules (`checks/RuleConflicts.kt`).
 * 3. For each rule, it resolves the names (`resolution/`): globals become refs, and locals get unique names.
 *    It reorders each body for safety (`safety/`), so that each expression comes after the expressions that bind its vars.
 *    A call of an unknown function is an error of this stage.
 * 4. It examines the safety of the vars in the heads of the rules, then in the bodies, as OPA does (`checks/UnsafeVars.kt`).
 * 5. An unsafe var that only the order of rego4k finds is an error of the last stage.
 * 6. It puts the rules into the rule tree at their paths.
 */
class Compiler(private val builtinArity: (String) -> Int?) {

    private val names = UniqueNames()

    fun compile(modules: List<Module>): CompiledPolicy {
        val errors = CompileErrors()
        val unused = mutableListOf<RegoException>()
        val localVarErrors = modules.flatMap { m -> m.rules.flatMap { LocalVars.check(it, unused) } }
        errors.recoverable(unused)
        errors.stage(localVarErrors)
        errors.stage(ruleConflicts(modules))

        val root = RuleNode()
        val globalsByPackage = packageGlobals(modules)
        val metadata = Metadata(modules)
        val arity = functionArities(modules).let { functions -> { name: String -> functions[name] ?: builtinArity(name) } }
        val resolutionErrors = mutableListOf<RegoException>()
        for (module in modules) {
            val pkg = packagePath(module.pkg)
            pkg.fold(root) { node, name -> node.child(name) }.isPackage = true
            val globals = moduleGlobals(module, globalsByPackage.getValue(pkg))
            val notBodies = module.imports.any { it.enablesNotBodies }
            for (rule in module.rules) {
                val resolver = Resolver(globals, arity, names, metadata.of(pkg, rule), notBodies, inModule = true)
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
                ground.fold(root) { node, name -> node.child(name) }.rules += CompiledRule(suffix, resolved, chain)
            }
        }
        // The resolution of a rule stops at its first error. A call of an unknown function comes before an unsafe var, as in OPA.
        errors.stage(resolutionErrors.filter { it.code == RegoException.TYPE })
        val branches = modules.flatMap { m ->
            val safety = UnsafeVars(moduleGlobals(m, globalsByPackage.getValue(packagePath(m.pkg))), arity)
            m.rules.filterIsInstance<Rule.Defined>().flatMap { r -> generateSequence(r) { it.elseRule }.map { safety to it } }
        }
        errors.stage(branches.flatMap { (safety, branch) -> safety.checkHead(branch) })
        errors.stage(branches.flatMap { (safety, branch) -> safety.check(branch) })
        errors.stage(resolutionErrors)
        errors.finish()
        return CompiledPolicy(root)
    }

    /** Compiles a query against [policy]. The arities of the functions of [policy] show the output argument of a call. */
    fun compileQuery(body: Body, policy: CompiledPolicy): CompiledQuery {
        throwFirst(LocalVars.check(body))
        val arity = { name: String -> policy.functionArity(name) ?: builtinArity(name) }
        // A call of an unknown function comes before an unsafe var, as in OPA.
        val resolved = runCatching { Resolver(emptyMap(), arity, names).resolveQuery(body) }
        (resolved.exceptionOrNull() as? RegoException)?.takeIf { it.code == RegoException.TYPE }?.let { throw it }
        throwFirst(UnsafeVars(emptyMap(), arity).check(body))
        val query = resolved.getOrThrow()
        val vars = linkedSetOf<String>()
        query.forEach { collectVars(it, vars, deep = false, declarations = true) }
        return CompiledQuery(query, vars.filter { !it.contains("$") })
    }

    /** The arity of each function, by full name (`data.pkg.f`). The compiler needs it to find the output argument of a call. */
    private fun functionArities(modules: List<Module>): Map<String, Int> = modules.flatMap { m ->
        m.rules.mapNotNull { r -> r.head.args?.let { args -> "data." + (packagePath(m.pkg) + headPath(r.head.ref).first).joinToString(".") to args.size } }
    }.toMap()
}
