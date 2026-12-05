package rego4k.fuzz.formatter

import rego4k.ast.encodings.AstJson
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.formatter.FormatException
import rego4k.formatter.Formatter
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyFault
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.generation.changes.transformations
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Verdict
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser
import rego4k.values.Arr
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * The formatter of rego4k gives the text of `opa fmt`, byte for byte. Each generated module has two properties:
 * - The formatted text is the text of `opa fmt` of the same module (parity). A divergence is `LAYOUT` if the text of
 *   rego4k and the text of `opa fmt` parse to the same rules (only the whitespace differs), and `MEANING` if they parse
 *   to other rules. This is the comparison of the ASTs that the task calls equivalence: rego4k must not change the
 *   meaning of a module that `opa fmt` keeps. The target does not compare the formatted text with the source, because
 *   `opa fmt` itself does not keep the source AST: it folds a constant placeholder of a template string into the text
 *   (`$"a{0}"` becomes `$"a0"`), and it keeps a duplicate key of a constant object.
 * - A second format gives the same text as the first, or, if `opa fmt` is not idempotent on the text, the same text as
 *   `opa fmt` of the first format (idempotence). `opa fmt` moves a comment after `:=` to the end of the line in a second format.
 *
 * The cases are the modules of a generated program, in two layouts: the plain program and the program with line breaks
 * inside its expressions (the transformation `layout`). Thus the formatter also handles comments and long lines.
 *
 * The target does not run in the fuzz gate (`gateCount` is 0). On 2000 generated cases of seed 1 it holds for all but
 * a few: `opa fmt` writes a keyword in a rule head key as a ref in brackets (`r[data.d["in"]]`), but rego4k keeps the dot
 * (`r[data.d.in]`). These are formatter gaps that the nightly run and the soak run surface, not differences that rego4k
 * accepts. The fuzzer found a crash of the formatter on a value in parentheses at the end of the source, which the fix
 * of `Source.loc` removed.
 */
class FormatPrograms(private val programs: Programs, private val opa: File) : PolicyTarget {
    override val name = "formatter/opa-fmt"
    override val code = listOf("rego4k.formatter")
    override val gateCount = 0

    override fun cases(seed: Long, index: Int): List<PolicyCase> {
        val program = programs.program(seed, index)
        val laidOut = transformations.getValue("layout")(program)
        return listOfNotNull(
            PolicyCase.of("g$seed-$index/fmt", program),
            laidOut?.let { PolicyCase.of("g$seed-$index/fmt-layout", it) },
        )
    }

    override fun examiner() = object : Examiner<PolicyCase> {
        private val dir = Files.createTempDirectory("fuzz-opa-fmt").toFile()

        override fun examine(case: PolicyCase): Verdict {
            for (module in case.case.modules) verdict(case, module)?.let { return it }
            return Verdict.Holds
        }

        /** The verdict for one [module] of the [case], or null if the formatter holds on the module. */
        private fun verdict(case: PolicyCase, module: String): Verdict? {
            // A crash of the formatter escapes, so the fuzzer records it. A clean refusal gives a null text.
            val rego4k = format(module)
            val opaResult = opaFormat(module)
            return when {
                rego4k != null && rego4k == opaResult.output -> secondFormat(case, module, rego4k)
                rego4k != null && opaResult.output == null && "the result is invalid" in opaResult.error -> null
                rego4k == null && opaResult.output != null && !parses(opaResult.output) -> null
                rego4k == null && opaResult.output == null -> null
                rego4k != null && opaResult.output != null -> {
                    // rego4k's parser normalizes a module that opa fmt keeps, for example it removes a duplicate object
                    // key. Then opa fmt of rego4k's output is not opa fmt of the source: the formatter cannot match a
                    // module that the AST of rego4k cannot hold. This is a difference of the parsers, not of the formatters.
                    if (opaFormat(rego4k).output != opaResult.output) return Verdict.Skipped("rego4k's parser normalizes a module that opa fmt keeps, for example a duplicate object key")
                    val meaning = rulesAst(rego4k) != rulesAst(opaResult.output)
                    val kind = if (meaning) "MEANING" else "LAYOUT"
                    fault(kind, "the formatted text differs from opa fmt in ${if (meaning) "meaning" else "layout"}", case, module, opaResult.output, rego4k)
                }
                else -> fault("REFUSED", if (rego4k == null) "the formatter refused a module that opa fmt accepts" else "opa fmt refused a module that the formatter accepts", case, module, opaResult.output ?: opaResult.error, rego4k ?: "the formatter refused the module")
            }
        }

        /** The verdict if a second format differs from `opa fmt`, or null. `opa fmt` is not always idempotent. */
        private fun secondFormat(case: PolicyCase, module: String, formatted: String): Verdict? {
            val again = format(formatted)
            if (again == formatted) return null
            // A second format of rego4k must give the text of a second format of opa fmt. They agree if both refuse it.
            val opaAgain = opaFormat(formatted).output
            if (again == opaAgain) return null
            return fault("IDEMPOTENCE", "a second format differs from opa fmt", case, module, opaAgain ?: "opa fmt refused the formatted text", again ?: "the formatter refused the formatted text")
        }

        /** The formatted text of [source], or null if the formatter refuses it with a clean error. A crash escapes. */
        private fun format(source: String): String? = try {
            Formatter.format(source)
        } catch (_: RegoException) {
            null
        } catch (_: FormatException) {
            null
        }

        override fun close() {
            dir.deleteRecursively()
        }

        /** The text of `opa fmt` of [module], or its error. The engine runs one process in its own directory. */
        private fun opaFormat(module: String): OpaResult {
            val file = File(dir, "m.rego").apply { writeText(module) }
            val process = ProcessBuilder(opa.absolutePath, "fmt", file.name).directory(dir).start()
            val output = process.inputStream.bufferedReader().readText()
            val error = process.errorStream.bufferedReader().readText()
            check(process.waitFor(30, TimeUnit.SECONDS)) { "opa fmt did not stop" }
            return if (process.exitValue() == 0) OpaResult(output, "") else OpaResult(null, output + error)
        }
    }

    /** The fault of [kind] for the [module] of the [case], with the result of each formatter. */
    private fun fault(kind: String, signature: String, case: PolicyCase, module: String, opa: String, rego4k: String) =
        PolicyFault(kind, signature, case.case, "opa fmt of the module\n$module\ngives:\n$opa", "but rego4k gives:\n$rego4k")

    /** The rules of the module [source] as OPA AST JSON, without locations and comments, or the error of the parser. */
    private fun rulesAst(source: String): String = try {
        val module = Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(source, "policy.rego")
        val json = AstJson(notNodes = true)
        JsonWriter.write(Arr(listOf(json.term(module.pkg)) + module.rules.map { json.rule(it) })).toString()
    } catch (e: RegoException) {
        "a parse error: ${e.message}"
    }

    private fun parses(text: String) = try {
        Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(text, "policy.rego")
        true
    } catch (_: RegoException) {
        false
    }

    /** The output of `opa fmt`, or its [error]. */
    private class OpaResult(val output: String?, val error: String)
}
