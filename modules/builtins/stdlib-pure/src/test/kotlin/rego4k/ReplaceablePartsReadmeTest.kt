package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The README shows the code of the example of `ReplaceablePartsTest`. This test reads only the two texts, by their paths
 * from the directory of this module. Thus PIT does not run it (see `verification/mutation`).
 */
class ReplaceablePartsReadmeTest {
    @Test
    fun `the README shows the code of the example`() {
        val source = File("src/test/kotlin/rego4k/ReplaceablePartsTest.kt").readText()
        val code = source.substringAfter("// README start\n").substringBefore("        // README end").trimIndent()
        val readme = File("../../../README.md").readText().substringAfter("### Hackable, composable, pluggable").substringAfter("```kotlin\n").substringBefore("```")
        assertEquals(code + "\n", readme)
    }
}
