package rego4k.compiler.checks

import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.compiler.headPath
import rego4k.compiler.packagePath
import rego4k.errors.RegoException

/**
 * The type errors for rules at one path that conflict: a function together with a rule that is not a function,
 * or functions with different arities. The path of a rule is the ground prefix of its head, for example `data.a.p` for `p[x]` in `package a`.
 */
internal fun ruleConflicts(modules: List<Module>): List<RegoException> =
    modules.flatMap { m -> m.rules.map { r -> packagePath(m.pkg) + headPath(r.head.ref).first to r } }
        .groupBy({ it.first }, { it.second })
        .mapNotNull { (path, rules) -> conflict(path, rules) }

private fun conflict(path: List<String>, rules: List<Rule>): RegoException? {
    val kinds = rules.map { it.kind }.toSet()
    val arities = rules.filter { it.kind == RuleKind.FUNCTION }.map { it.head.args!!.size }.toSet()
    return if ((RuleKind.FUNCTION in kinds && kinds.size > 1) || arities.size > 1)
        RegoException(RegoException.TYPE, "conflicting rules data.${path.joinToString(".")} found", rules.first().location)
    else null
}
