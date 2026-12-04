package rego4k.debugger.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.server.styles.Tokens
import java.io.File

/**
 * The stylesheets of the debugger leave the page of a host alone: a host keeps its own font and colours. Each colour,
 * font and radius of the stylesheets comes from a design token, so that a host can change it (see `Tokens`).
 */
class StylesheetTest {
    @Test
    fun `no rule styles the body of a host, apart from the height that lets the debugger fill the window`() {
        val selectors = listOf("debugger.css", "sources.css")
            .map { File("src/main/kotlin/rego4k/debugger/components/$it").readText().replace(Regex("""/\*[\s\S]*?\*/"""), "") }
            .flatMap { css -> Regex("""([^{}]+)\{""").findAll(css).map { it.groupValues[1].trim() } }
            .filter { Regex("""(^|[\s,>])body\b""").containsMatchIn(it) }
        assertEquals(listOf("html, body", "body.alone"), selectors)
    }

    @Test
    fun `each colour, font family and radius of the stylesheets comes from a design token`() {
        val literals = listOf("debugger.css", "sources.css").associateWith { Tokens.literals(File("src/main/kotlin/rego4k/debugger/components/$it").readText()) }
        assertEquals(mapOf("debugger.css" to emptyList<String>(), "sources.css" to emptyList()), literals)
    }
}
