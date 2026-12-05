package rego4k.formatter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File

/**
 * The formatter on the modules of OPA's bug reports. The directory `cases` has a module `<number of the issue>-<name>.rego`
 * for each one, and `.formatted.rego` is the text of `opa fmt` of OPA 1.23.0.
 */
class OpaIssuesTest {
    @TestFactory
    fun `the formatter gives the text of opa fmt`(): List<DynamicTest> =
        File("src/test/kotlin/rego4k/formatter/cases").listFiles { file -> !file.name.endsWith(".formatted.rego") }!!.sorted().map { module ->
            dynamicTest(module.nameWithoutExtension) {
                assertEquals(module.resolveSibling("${module.nameWithoutExtension}.formatted.rego").readText(), Formatter.format(module.readText()))
            }
        }
}
