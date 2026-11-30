package rego4k.fuzz

import rego4k.encodings.JsonWriter
import rego4k.values.Str
import rego4k.values.Value

/**
 * Writes a case that has a [Difference] in the YAML format of the OPA conformance suite. The expectation is the
 * outcome of OPA. Thus you can copy the case into a test. A comment gives the outcome of rego4k.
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
    appendLine("  data: ${json(case.data)}")
    case.input?.let { appendLine("  input: ${json(it)}") }
    appendLine("  query: ${quoted(case.query)}")
    when (val opa = difference.opa) {
        is Outcome.Solutions -> appendLine("  want_result: ${json(opa.rows)}")
        is Outcome.Failure -> appendLine("  want_error_code: ${opa.code}\n  # opa: ${opa.message.replace("\n", "\\n")}")
        is Outcome.Unsupported -> error("a difference has no unsupported outcome")
    }
}

private fun quoted(s: String) = json(Str(s))

private fun json(v: Value) = JsonWriter.write(v, escapeHtml = false).toString()
