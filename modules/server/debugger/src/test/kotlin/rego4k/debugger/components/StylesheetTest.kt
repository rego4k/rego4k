package rego4k.debugger.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/** The stylesheets of the debugger leave the page of a host alone: a host keeps its own font and colours. */
class StylesheetTest {
    @Test
    fun `no rule styles the body of a host, apart from the height that lets the debugger fill the window`() {
        val selectors = listOf("debugger.css", "sources.css")
            .map { File("src/main/kotlin/rego4k/debugger/components/$it").readText().replace(Regex("""/\*[\s\S]*?\*/"""), "") }
            .flatMap { css -> Regex("""([^{}]+)\{""").findAll(css).map { it.groupValues[1].trim() } }
            .filter { Regex("""(^|[\s,>])body\b""").containsMatchIn(it) }
        assertEquals(listOf("body.debugger", "html, body"), selectors)
    }
}
