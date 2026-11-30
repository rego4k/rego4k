package rego4k.fuzz.generation

import rego4k.fuzz.FuzzCase
import rego4k.values.Value

/**
 * A generated case: one module (`package p`) and a query. The terms are Rego text. The expressions, the rules and
 * the `with` modifiers are structured, so that the transformations and the shrinker can change them.
 * [queryVars] are the vars that the query declares at its top level.
 */
data class Program(val rules: List<Rule>, val query: List<Expr>, val queryVars: List<String>, val input: Value?, val data: Value) {
    fun case(name: String) = FuzzCase(name, if (rules.isEmpty()) emptyList() else listOf(module()), render(query), input, data)

    fun module() = "package $PACKAGE\n\n" + rules.joinToString("\n") { it.render() }

    companion object {
        const val PACKAGE = "p"
    }
}

/** A body, as Rego text: `a; b; c`. */
fun render(body: List<Expr>) = body.joinToString("; ") { it.render() }

/**
 * A rule. [head] is the text before `if`, for example `r1 contains x` or `default r2 := 1`.
 * If [body] is null, the rule has no body. Each [Else] is one `else` branch.
 */
data class Rule(val head: String, val body: List<Expr>?, val elses: List<Else> = emptyList()) {
    fun render(): String = head + (body?.let { " if { ${render(it)} }" } ?: "") + elses.joinToString("") { it.render() }
}

/** An `else` branch. If [value] is null, the value is `true`. */
data class Else(val value: String?, val body: List<Expr>) {
    fun render() = " else" + (value?.let { " := $it" } ?: "") + " if { ${render(body)} }"
}

/** An expression of a body, with its `with` modifiers. Each modifier is the text `target as value`. */
sealed interface Expr {
    val withs: List<String>
    fun withWiths(withs: List<String>): Expr
    fun text(): String
    fun render() = text() + withs.joinToString("") { " with $it" }

    /** A unification `left = right`. */
    data class Unification(val left: String, val right: String, override val withs: List<String> = emptyList()) : Expr {
        override fun withWiths(withs: List<String>) = copy(withs = withs)
        override fun text() = "$left = $right"
    }

    /** Any other expression, as Rego text. */
    data class Text(val text: String, override val withs: List<String> = emptyList()) : Expr {
        override fun withWiths(withs: List<String>) = copy(withs = withs)
        override fun text() = text
    }
}
