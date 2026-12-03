package rego4k.lsp.resolution

import org.eclipse.lsp4j.Range
import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.lsp.workspaces.SourceFile
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The names of one [module]: the [definitions] of its package and its rules, the [occurrences] of all its names, and the
 * [scopes] of its local vars.
 *
 * ```rego
 * package app.authz               # app: data.app, authz: data.app.authz (a declaration)
 * import data.lib.roles as r      # lib: data.lib, roles: data.lib.roles, r: data.lib.roles
 * users.admin[name] := true if {  # users: data.app.authz.users, admin: data.app.authz.users.admin (a declaration)
 *     ...                         # the occurrences of the body (see RuleOccurrences)
 * }
 * ```
 */
@Rego4kVolatile class ModuleNames(val file: SourceFile, module: Module, val globals: Globals) {
    val definitions = mutableListOf<Definition>()
    val occurrences = mutableListOf<Occurrence>()

    /** The scopes of the local vars of each rule. */
    val scopes = mutableListOf<Scope>()

    init {
        val pkg = path(module.pkg, listOf("data"), declaration = true)
        occurrences += pkg
        pkg.lastOrNull()?.let { definitions += Definition.Package(file, globals.packagePath, it.range) }
        module.imports.forEach { import ->
            if ((import.path.head as? Var)?.name != "data") return@forEach
            occurrences += path(import.path, emptyList(), declaration = false)
            val alias = import.alias
            val span = import.span
            if (alias != null && span != null) {
                val aliasRange = Range(file.position(span.end - alias.length), file.position(span.end))
                occurrences += Occurrence(file.uri, aliasRange, Target.DataPath(staticPath(import.path)!!), declaration = false, import)
            }
        }
        // A rule of a more body (`p if { a } { b }`) has no span. It comes after the rule with the first body, and has its head.
        val statements = mutableListOf<Pair<Rule, MutableList<Body>>>()
        module.rules.forEach { rule ->
            if (rule.span != null) statements += rule to mutableListOf() else statements.last().second += (rule as Rule.Defined).body
        }
        statements.forEach { (rule, moreBodies) ->
            val rulePath = globals.packagePath + staticPath(rule.head.ref)!!
            val head = path(rule.head.ref, globals.packagePath, declaration = true)
            occurrences += head
            head.lastOrNull()?.let { definitions += Definition.Rule(file, rule, rulePath, it.range) }
            val ruleOccurrences = RuleOccurrences(file, globals, rule, moreBodies, rulePath)
            occurrences += ruleOccurrences.occurrences
            scopes += ruleOccurrences.scopes
        }
    }

    /**
     * The occurrences of the head and of the string keys at the start of [ref], with the data paths after [base].
     * If [declaration] is true, the last of them declares its path. A path with only `data` has no occurrence.
     */
    private fun path(ref: Ref, base: List<String>, declaration: Boolean): List<Occurrence> {
        val parts = listOf(ref.head) + ref.path.takeWhile { (it as? Scalar)?.value is Str }
        var keys = base
        return parts.mapIndexedNotNull { i, part ->
            keys = keys + name(part)
            val location = part.location ?: return@mapIndexedNotNull null
            Occurrence(file.uri, file.range(location), Target.DataPath(keys), declaration && i == parts.lastIndex).takeIf { keys.size > 1 }
        }
    }

    private fun name(t: Term): String = (t as? Var)?.name ?: ((t as Scalar).value as Str).value
}
