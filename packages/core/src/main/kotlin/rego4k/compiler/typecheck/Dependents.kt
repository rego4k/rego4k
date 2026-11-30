package rego4k.compiler.typecheck

import rego4k.compiler.checks.RulePath
import rego4k.values.Value

/**
 * The rules that a `with` modifier on `data` can change (`dependentRuleRefs` in OPA): the rules that the target selects,
 * and the rules that use them, directly or through other rules. The type checker gives these rules any type in the
 * expression of the modifier.
 */
internal class Dependents(private val rules: List<RulePath>) {
    private val cache = HashMap<List<Value?>, List<RulePath>>()

    /**
     * The rules that a modifier on the path [target] in `data` can change. A null key of [target] selects each key.
     * If [target] replaces a function, the function itself keeps its type, so that the type checker can compare it with
     * the value: [replacesFunction] leaves out the rules at the path [target].
     */
    fun of(target: List<Value?>, replacesFunction: Boolean): List<List<Value>> =
        cache.getOrPut(target) { closure(rules.filter { it.selectedBy(target) }) }
            .map { it.path }.distinct()
            .filter { !(replacesFunction && it == target) }

    private fun closure(start: List<RulePath>): List<RulePath> {
        val found = LinkedHashSet(start)
        var added = start
        while (added.isNotEmpty()) {
            added = rules.filter { r -> r !in found && added.any { r.dependsOn(it) } }
            found += added
        }
        return found.toList()
    }
}
