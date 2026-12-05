package rego4k.fuzz.differential

import rego4k.ast.terms.Call
import rego4k.ast.traversals.terms
import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.caseYaml
import rego4k.fuzz.quoted
import rego4k.fuzz.comparison.BUILTIN_ERRORS
import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.targets.Verdict
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser

/** The [difference] between rego4k and OPA on the [case]. [builtins] are the names of the builtins of OPA. */
class OpaDifference(private val case: FuzzCase, private val difference: Difference, private val builtins: Set<String>) : Verdict.Broken {
    override val kind get() = difference.kind.name
    override val signature = difference.signature

    /**
     * What the comparison compares: the solutions, the error code, and the message of a builtin error. The message of
     * another error can change from run to run, for example the first of two unsafe vars in a message of OPA.
     */
    override val outcomes get() = "rego4k: ${compared(difference.rego4k)}\nopa: ${compared(difference.opa)}"
    override val reproduction get() = "cases:\n" + caseYaml(case, listOf("rego4k: ${difference.rego4k}"), expectation())

    /** The outcome of OPA, as the conformance suite writes it. For an error, `want_error` holds the message of OPA. */
    private fun expectation() = when (val opa = difference.opa) {
        is Outcome.Solutions -> listOf("want_result: ${opa.rows.joinToString(", ", "[", "]")}")
        is Outcome.Failure -> listOf("want_error_code: ${opa.code}", "want_error: ${quoted(opa.message)}")
        is Outcome.Unsupported -> error("a difference has no unsupported outcome")
    }

    /**
     * In these cases, the key is the signature:
     * - rego4k gives an error. The signature holds the start of its message, for example `regex.match: error parsing regexp`.
     * - OPA gives a compile error (a code that starts with `rego_`). The checks of the compiler do not depend on the
     *   builtins that the case calls, so the builtins of the case are mostly not the cause.
     *
     * Else the signature is too coarse: all the differences of values have the signature `VALUES`. Then the key also has
     * the [builtins] that the case calls, operators included (for example `plus` for `+`). Thus a known fault of a regex
     * builtin does not hide a new fault of `+`. The shrinker removes only whole expressions and rules, so a case can still
     * call a builtin that is not the cause.
     */
    override val key: String get() {
        val opa = difference.opa
        if (difference.rego4k is Outcome.Failure || opa is Outcome.Failure && opa.code.startsWith("rego_")) return signature
        return "$signature | calls: ${calls().joinToString(", ")}"
    }

    private fun calls(): Set<String> {
        val parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS)
        val texts = case.modules + "package query\n\nq if {\n${case.query}\n}"
        val rules = texts.flatMap { text -> parsed { parser.parseModule(text, "m.rego").rules } }
        return rules.flatMap { rule -> rule.terms().filterIsInstance<Call>().map { it.opName } }.filter { it in builtins }.toSortedSet()
    }
}

private fun compared(o: Outcome) = if (o is Outcome.Failure && o.code !in BUILTIN_ERRORS) o.code else o.toString()

/** The rules of a module, or none if the module has a parse error. The difference can be the parse error itself. */
private fun <T> parsed(rules: () -> List<T>): List<T> = try {
    rules()
} catch (_: RegoException) {
    emptyList()
}
