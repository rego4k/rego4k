package rego4k.bundles.shaking

import rego4k.Rego
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.refToName
import rego4k.ast.traversals.terms
import rego4k.bundles.Bundle
import rego4k.compiler.compiled.CompiledRule
import rego4k.optins.Rego4kVolatile

/**
 * The names of the builtins of [rego] that an engine needs to compile the [shaken] bundle, to read its data, and to
 * evaluate the [rules] that it keeps. The list has these builtins:
 * - Each builtin that a term of a kept rule names. This includes a call of the builtin, the target or the value of a
 *   `with` modifier, and an operator such as `+` (`plus`) or `in` (`internal.member_2`). The calls in a template string,
 *   in a call of `print` and in a user function are terms of a rule too.
 * - Each builtin that the text of a shaken module calls. The compiler examines each call, but the resolved terms do not
 *   have all of them: it changes `a == b` (`equal`) to `a = b`, and it removes the `with` modifiers of a call of `print`.
 * - `yaml.unmarshal`, if the parser of [rego] reads a `# METADATA` block of a shaken module, or if a shaken data file is YAML.
 * - Each builtin that a builtin of the list calls (see `Builtin.calls`), for example `yaml.unmarshal` for `http.send`.
 *
 * ```rego
 * allow if count(input.roles) > 0 with input.roles as split(input.header, ",")   # count, gt, split
 * deny if print($"user {upper(input.user)}")                                       # print is not a builtin: upper
 * ```
 *
 * The evaluator does not call a builtin for `=`, `:=`, `print`, `some ... in`, `every` or a template string.
 */
@Rego4kVolatile fun shakenBuiltins(rego: Rego, rules: Collection<CompiledRule>, shaken: Bundle): Set<String> {
    val named = rules.flatMap { rule -> rule.resolvedTerms().mapNotNull { it.name() } }
    val parsed = shaken.parse(rego).values
    val readsYaml = parsed.any { m -> m.annotations.isNotEmpty() || m.rules.any { it.annotations.isNotEmpty() } } ||
        shaken.dataFiles.keys.any { !it.isJson }
    val called = parsed.flatMap { m -> m.rules.flatMap { r -> r.terms().filterIsInstance<Call>().map { it.opName } } }
    val pending = ArrayDeque(named + called + listOfNotNull("yaml.unmarshal".takeIf { readsYaml }))
    val builtins = sortedSetOf<String>()
    while (pending.isNotEmpty()) {
        val name = pending.removeFirst()
        val builtin = rego.builtins[name] ?: continue
        if (builtins.add(name)) pending += builtin.calls
    }
    return builtins
}

/** The name of a var, or the dotted name of a ref, for example `count` or `time.now_ns`. */
private fun Term.name(): String? = when (this) {
    is Var -> name
    is Ref -> refToName(this)
    else -> null
}
