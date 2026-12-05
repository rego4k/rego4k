package rego4k.fuzz

import rego4k.fuzz.comparison.Json

/**
 * Writes a case in the YAML format of the OPA conformance suite, so that you can copy it into a test. The [comments]
 * give what the engines did. The [expectation] has the lines of the expected result, for example `want_result: []`.
 */
fun caseYaml(case: FuzzCase, comments: List<String>, expectation: List<String> = emptyList()): String = buildString {
    appendLine("- note: ${quoted(case.name)}")
    comments.forEach { appendLine("  # ${it.trimEnd().replace("\n", "\n  # ")}") }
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
    case.unknowns?.let { appendLine("  # the unknowns of the partial evaluation: ${it.joinToString(" ")}, with ${case.options}") }
    expectation.forEach { appendLine("  $it") }
}

/** The [s] as a JSON string, which is also a YAML string. */
fun quoted(s: String) = Json.Text(s).text()
