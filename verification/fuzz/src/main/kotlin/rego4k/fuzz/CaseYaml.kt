package rego4k.fuzz

import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome

/**
 * Writes a case that has a [Difference] in the YAML format of the OPA conformance suite. The expectation is the
 * outcome of OPA. Thus you can copy the case into a test. A comment gives the outcome of rego4k. For an error,
 * `want_error` holds the message of OPA.
 */
fun caseYaml(case: FuzzCase, difference: Difference): String = buildString {
    appendLine("- note: ${quoted(case.name)}")
    appendLine("  # rego4k: ${difference.rego4k.toString().replace("\n", "\\n")}")
    if (case.modules.isNotEmpty()) {
        appendLine("  modules:")
        for (m in case.modules) {
            if (m.startsWith(" ") || m.isBlank()) appendLine("    - ${quoted(m)}")
            else appendLine("    - |\n" + m.trimEnd().lines().joinToString("\n") { "      $it".trimEnd() })
        }
    }
    appendLine("  data: ${case.data}")
    case.input?.let { appendLine("  input: $it") }
    appendLine("  query: ${quoted(case.query)}")
    if (case.strict) appendLine("  strict_error: true")
    case.unknowns?.let { appendLine("  # the unknowns of the partial evaluation: ${it.joinToString(" ")}") }
    when (val opa = difference.opa) {
        is Outcome.Solutions -> appendLine("  want_result: ${opa.rows.joinToString(", ", "[", "]")}")
        is Outcome.Failure -> appendLine("  want_error_code: ${opa.code}\n  want_error: ${quoted(opa.message)}")
        is Outcome.Unsupported -> error("a difference has no unsupported outcome")
    }
}

private fun quoted(s: String) = Json.Text(s).text()
