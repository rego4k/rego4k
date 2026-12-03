package rego4k.compiler.checks

import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.sources.Location
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.packagePath
import rego4k.compiler.typecheck.errors.text
import rego4k.errors.RegoException
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The type errors for rules that conflict (`checkRuleConflicts` in OPA). OPA puts each rule into a tree at the ground prefix of
 * its ref: the leading scalar terms, for example `data.a.p` for `p[x]` in `package a`. At one node of the tree:
 * - a rule with a ground ref cannot have rules below it: "rule data.a.p conflicts with: rule data.a.p.q at ...";
 * - the rules cannot mix a function and a rule that is not a function, functions with other arities, a complete rule
 *   and a partial rule, or a partial set and a partial object: "conflicting rules data.a.p found";
 * - the rules can have only one default rule: "multiple default rules data.a.p found at ...".
 * A rule also cannot have the path of a package of another module.
 */
@Rego4kVolatile fun ruleConflicts(modules: List<Module>): List<RegoException> {
    val rules = modules.flatMap { m -> m.rules.map { r -> PlacedRule(m, r) } }
    val byNode = rules.groupBy { it.node }
    // The rules below each node. Each rule is below the nodes of the proper prefixes of its node.
    val below = HashMap<List<Value>, MutableList<PlacedRule>>()
    for (r in rules) for (size in 1 until r.node.size) r.node.subList(0, size).takeIf { it in byNode }?.let { below.getOrPut(it) { mutableListOf() } += r }
    val errors = byNode.mapNotNull { (node, here) -> conflict(node, here, below[node].orEmpty()) }
    return errors + packageConflicts(modules, rules)
}

/** A rule with its full ref, for example `data.a.p[x]`, and its node: the leading scalars of the ref. */
private class PlacedRule(val module: Module, val rule: Rule) {
    val ref: List<Term> = (listOf("data") + packagePath(module.pkg)).map { Scalar(Str(it)) } +
        Scalar(Str((rule.head.ref.head as Var).name)) + rule.head.ref.path
    val node: List<Value> = ref.takeWhile { it is Scalar }.map { (it as Scalar).value }
    val ground = node.size == ref.size

    /**
     * The location of the package of the module. OPA reports some conflicts there. The parser gives no location for a package,
     * but a module starts with its package. Thus the location is the start of the file.
     */
    val packageLocation get() = rule.location?.let { Location(it.file, 1, 1) }

    /** The ref as OPA prints it in an error. */
    val name: String get() = text(Ref(Var("data"), ref.drop(1)), emptyMap())
}

/** The error of the rules [here] at [node], if they conflict. [below] are the rules below [node]. */
private fun conflict(node: List<Value>, here: List<PlacedRule>, below: List<PlacedRule>): RegoException? {
    val name = here.last().name
    val location = here.first().rule.location
    val conflicts = when {
        below.isEmpty() -> emptyList()
        here.any { it.ground } -> below
        else -> below.filter { it.rule.kind == RuleKind.FUNCTION }
    }
    if (conflicts.isNotEmpty()) {
        val list = conflicts.sortedBy { it.name }.joinToString("") { "\n  rule ${it.name} at ${it.rule.location}" }
        return RegoException(RegoException.TYPE, "rule $name conflicts with:$list", location)
    }
    val kinds = here.map { it.rule.kind }.toSet()
    val arities = here.map { it.rule.head.args?.size ?: 0 }.toSet()
    val complete = here.count { it.rule.kind == RuleKind.SINGLE && it.ground }
    val multi = here.filter { it.rule.kind == RuleKind.MULTI }
    val mixedKinds = { here.withIndex().any { (i, a) -> here.drop(i + 1).any { b -> a.rule.kind != b.rule.kind && overlap(a.ref, b.ref) } } }
    if ((kinds.size > 1 && mixedKinds()) || arities.size > 1 || (complete >= 1 && here.size - complete >= 1) ||
        (multi.any { it.ground } && multi.any { !it.ground })
    ) return RegoException(RegoException.TYPE, "conflicting rules $name found", location)
    val defaults = here.filter { it.rule is Rule.Default }
    if (defaults.size > 1) {
        val at = defaults.first().packageLocation
        return RegoException(RegoException.TYPE, "multiple default rules $name found at ${defaults.joinToString(", ") { it.rule.location.toString() }}", at)
    }
    return null
}

/** Two refs overlap if no position has two different ground terms. */
private fun overlap(a: List<Term>, b: List<Term>) = a.zip(b).none { (x, y) -> x is Scalar && y is Scalar && x != y }

/** A rule with a ground ref cannot have the path of the package of another module. */
private fun packageConflicts(modules: List<Module>, rules: List<PlacedRule>): List<RegoException> {
    val byPath = modules.groupBy { m -> (listOf("data") + packagePath(m.pkg)).map(::Str) }
    return rules.filter { it.ground }.flatMap { r -> packageConflicts(r, byPath[r.node].orEmpty()) }
}

/** The errors of the rule [r] with a ground ref, if one of the [modules] with the path of [r] is not its module. */
private fun packageConflicts(r: PlacedRule, modules: List<Module>): List<RegoException> =
    modules.filter { m -> m !== r.module }.map { m ->
        RegoException(RegoException.TYPE, "package ${packagePath(m.pkg).joinToString(".")} conflicts with rule ${text(r.rule.head.ref, emptyMap())} defined at ${r.rule.location}", r.packageLocation)
    }
