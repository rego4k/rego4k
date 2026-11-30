package rego4k.compiler

import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.ast.Rule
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
 * For each rule, the compiler:
 * 1. resolves the names (`resolution/`): globals become refs, and locals get unique names;
 * 2. reorders each body for safety (`safety/`), so that each expression comes after the expressions that bind its vars;
 * 3. puts the rule into the rule tree at its path.
 */
class Compiler(private val builtinArity: (String) -> Int?) {

    private val names = UniqueNames()

    fun compile(modules: List<Module>): CompiledPolicy {
        val root = RuleNode()
        val globalsByPackage = packageGlobals(modules)
        val metadata = Metadata(modules)
        val arity = functionArities(modules).let { functions -> { name: String -> functions[name] ?: builtinArity(name) } }

        for (module in modules) {
            val pkg = packagePath(module.pkg)
            pkg.fold(root) { node, name -> node.child(name) }.isPackage = true
            val globals = moduleGlobals(module, globalsByPackage.getValue(pkg))
            val notBodies = module.imports.any { it.enablesNotBodies }
            for (rule in module.rules) {
                val resolver = Resolver(globals, arity, names, metadata.of(pkg, rule), notBodies, inModule = true)
                val (resolved, chain) = when (rule) {
                    is Rule.Default -> resolver.resolveDefault(rule) to emptyList()
                    is Rule.Defined -> generateSequence(rule) { it.elseRule }.map { resolver.resolveDefined(it) }.toList().let { it.first() to it }
                }
                val (ground, suffix) = headPath(resolved.head.ref)
                ground.fold(root) { node, name -> node.child(name) }.rules += CompiledRule(suffix, resolved, chain)
            }
        }
        checkConflicts(root, emptyList())
        return CompiledPolicy(root)
    }

    /** Compiles a query against [policy]. The arities of the functions of [policy] show the output argument of a call. */
    fun compileQuery(body: Body, policy: CompiledPolicy): CompiledQuery {
        val arity = { name: String -> policy.functionArity(name) ?: builtinArity(name) }
        val resolved = Resolver(emptyMap(), arity, names).resolveQuery(body)
        val vars = linkedSetOf<String>()
        resolved.forEach { collectVars(it, vars, deep = false, declarations = true) }
        return CompiledQuery(resolved, vars.filter { !it.contains("$") })
    }

    /** The arity of each function, by full name (`data.pkg.f`). The compiler needs it to find the output argument of a call. */
    private fun functionArities(modules: List<Module>): Map<String, Int> = modules.flatMap { m ->
        m.rules.mapNotNull { r -> r.head.args?.let { args -> "data." + (packagePath(m.pkg) + headPath(r.head.ref).first).joinToString(".") to args.size } }
    }.toMap()
}
