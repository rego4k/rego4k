package rego4k.soak.rounds

import rego4k.ast.terms.Call
import rego4k.ast.traversals.terms
import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.Outcome
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser
import java.io.File

/**
 * The smallest case of a group of differences in a round, after the shrinker. A group has the differences with the
 * same [oracle], signature and [transformation]. [count] is the size of the group. The [file] in the directory of the
 * round holds the reproduction, in the YAML format of the conformance suite. Two samples with the same [key] probably
 * have the same cause (see [key]).
 */
data class Sample(val key: String, val oracle: String, val transformation: String, val case: String, val count: Int, val file: String) {
    companion object {
        /** Writes the [samples] to `samples.tsv` in the [directory] of a round. */
        fun write(directory: File, samples: List<Sample>) =
            File(directory, SAMPLES).writeText(samples.joinToString("") { s -> listOf(s.key, s.oracle, s.transformation, s.case, s.count, s.file).joinToString("\t") + "\n" })

        /** Reads the samples that [write] wrote. */
        fun read(directory: File): List<Sample> = File(directory, SAMPLES).readLines().filter { it.isNotEmpty() }.map { line ->
            val v = line.split('\t')
            Sample(v[0], v[1], v[2], v[3], v[4].toInt(), v[5])
        }

        private const val SAMPLES = "samples.tsv"
    }
}

/**
 * The key of the [difference] in the shrunk [case]. In these cases, the key is the signature:
 * - rego4k gives an error. The signature holds the start of its message, for example `regex.match: error parsing regexp`.
 * - OPA gives a compile error (a code that starts with `rego_`). The checks of the compiler do not depend on the
 *   builtins that the case calls, so the builtins of the case are mostly not the cause.
 *
 * Else the signature is too coarse: all the differences of values have the signature `VALUES`. Then the key also has
 * the [builtins] that the case calls, operators included (for example `plus` for `+`). Thus a known fault of a regex
 * builtin does not hide a new fault of `+`. The shrinker removes only whole expressions and rules, so a case can still
 * call a builtin that is not the cause.
 */
fun key(difference: Difference, case: FuzzCase, builtins: Set<String>): String {
    val opa = difference.opa
    if (difference.rego4k is Outcome.Failure || opa is Outcome.Failure && opa.code.startsWith("rego_")) return difference.signature.replace('\t', ' ')
    val parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS)
    val rules = case.modules.flatMap { m -> parsed { parser.parseModule(m, "m.rego").rules } } +
        parsed { parser.parseModule("package query\n\nq if {\n${case.query}\n}", "query.rego").rules }
    val calls = rules.flatMap { it.terms().filterIsInstance<Call>().map { c -> c.opName } }.filter { it in builtins }.toSortedSet()
    return "${difference.signature} | calls: ${calls.joinToString(", ")}".replace('\t', ' ')
}

/** The rules of a module, or none if the module has a parse error. The difference can be the parse error itself. */
private fun <T> parsed(rules: () -> List<T>): List<T> = try {
    rules()
} catch (_: RegoException) {
    emptyList()
}
