package rego4k.fuzz.partial

import rego4k.Rego
import rego4k.ast.Body
import rego4k.ast.terms.Term
import rego4k.builtins.Builtin
import rego4k.compiler.RegoCompiler
import rego4k.compiler.checks.graphs.RuleGraph
import rego4k.compiler.typecheck.CheckedRules
import rego4k.compiler.typecheck.TypeChecker
import rego4k.compiler.typecheck.TypedRule
import rego4k.errors.RegoException
import rego4k.fuzz.engines.BUDGET
import rego4k.fuzz.engines.BUILTINS
import rego4k.types.Type
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.RegoText
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

/**
 * The engine that evaluates residual queries. It differs from the engine of a normal policy in two ways:
 * - It has the functions that OPA's compiler makes of a template string and of a call of `print`.
 * - It has no type checker. A residual query can have a type error in an expression that is never true.
 */
val RESIDUAL_ENGINE: Rego = (BUILTINS + Builtin.Pure("internal.template_string", 1, { args -> template(args) }) + Builtin.Pure("internal.print", 1, { Bool.TRUE }))
    .let { Rego(it, compiler = RegoCompiler(it.types, it.generative, NoTypes), budget = BUDGET) }

private fun template(args: List<Value>): Value = Str((args.single() as Arr).items.joinToString("") { part ->
    when (part) {
        is Str -> part.value
        is Num, is Bool, is Null -> RegoText.format(part)
        is SetV -> part.singleOrNull()?.let { if (it is Str) it.value else RegoText.format(it) } ?: "<undefined>"
        else -> error("a template string has no part of the type ${part.typeName}")
    }
})

/** A [TypeChecker] that finds no types and no errors. */
private object NoTypes : TypeChecker {
    override fun checkRules(rules: List<TypedRule>, graph: RuleGraph, subjects: Map<String, Term>) = CheckedRules(emptyMap(), emptyList())

    override fun checkQuery(query: Body, ruleTypes: Map<List<Value>, Type>, graph: RuleGraph, subjects: Map<String, Term>, equalsAsUnification: Boolean): List<RegoException> = emptyList()
}
