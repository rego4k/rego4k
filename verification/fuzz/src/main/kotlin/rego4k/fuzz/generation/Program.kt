package rego4k.fuzz.generation

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.generation.layout.layout
import rego4k.partial.PartialOptions

/**
 * A generated case: some modules and a query. The terms are Rego text. The expressions, the rules and the `with`
 * modifiers are structured, so that the transformations and the shrinker can change them.
 * [queryVars] are the vars that the query binds at its top level. [input] and [data] are JSON text.
 * If the program is [strict], a builtin error stops the query. If the program is [laidOut], each rule and the query have
 * line breaks inside their expressions (see [layout]). If the program has [unknowns], the engines evaluate it partially,
 * with the [options].
 */
data class Program(
    val modules: List<Module>, val query: List<Expr>, val queryVars: List<String>, val input: String?, val data: String,
    val strict: Boolean = false, val laidOut: Boolean = false, val unknowns: List<String>? = null, val options: PartialOptions = PartialOptions(),
) {
    fun case(name: String): FuzzCase {
        val text: (String) -> String = if (laidOut) ::layout else { s -> s }
        return FuzzCase(name, modules.filter { it.rules.isNotEmpty() }.map { it.render(text) }, text(render(query)), input, data, strict, unknowns, options)
    }

    companion object {
        /** The main package. The transformation `in-rule` adds its rule to this package. */
        const val PACKAGE = "p"
    }
}

/** A module of the package [pkg]. Each import is the text after `import`, for example `data.lib.util as u`. */
data class Module(val pkg: String, val imports: List<String>, val rules: List<Rule>) {
    /** The text of the module. [text] can change the text of each rule. */
    fun render(text: (String) -> String) =
        "package $pkg\n\n" + imports.joinToString("") { "import $it\n" } + "\n" + rules.joinToString("\n") { text(it.render()) }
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

    /** An assignment `left := right`. [left] is a new var. */
    data class Assignment(val left: String, val right: String, override val withs: List<String> = emptyList()) : Expr {
        override fun withWiths(withs: List<String>) = copy(withs = withs)
        override fun text() = "$left := $right"
    }

    /** `some vars in domain`. It cannot have `with` modifiers. */
    data class SomeIn(val vars: String, val domain: String) : Expr {
        override val withs get() = emptyList<String>()
        override fun withWiths(withs: List<String>) = this
        override fun text() = "some $vars in $domain"
    }

    /** Any other expression, as Rego text. */
    data class Text(val text: String, override val withs: List<String> = emptyList()) : Expr {
        override fun withWiths(withs: List<String>) = copy(withs = withs)
        override fun text() = text
    }
}
/** The name of this generated rule. The head has it first. */
val Rule.name: String get() = RULE.find(head)!!.value

/** The names of generated rules in the [text]: `r0`, `r1`, ... and `q`, the rule of the transformation `in-rule`. */
fun ruleNames(text: String): Set<String> = RULE.findAll(text).map { it.value }.toSet()

private val RULE = Regex("\\b(r\\d+|q)\\b")
