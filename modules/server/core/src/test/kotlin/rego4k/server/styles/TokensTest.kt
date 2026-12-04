package rego4k.server.styles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The design tokens of the pages of the server modules, and the check that a stylesheet takes its values from them. */
class TokensTest {
    @Test
    fun `the head has the default tokens, then a link to each stylesheet of the host in its order`() {
        val head = Tokens(listOf("/brand/tokens.css", "/a\"b.css")).head
        assertTrue(head.startsWith("<style>" + Tokens.DEFAULT_CSS + "</style>"))
        assertTrue(head.endsWith("""<link rel="stylesheet" href="/brand/tokens.css"><link rel="stylesheet" href="/a&quot;b.css">""")) { head }
        assertEquals("<style>" + Tokens.DEFAULT_CSS + "</style>", Tokens.DEFAULT.head)
    }

    @Test
    fun `the dark theme follows the system unless the page chooses the light theme, data-theme dark chooses it, and a host rule on root wins`() {
        val css = Tokens.DEFAULT_CSS
        assertTrue(css.contains("@media (prefers-color-scheme: dark) {\n  :root:where(:not([data-theme=\"light\"])) {"))
        assertTrue(css.contains(":root:where([data-theme=\"dark\"]) {"))
        val system = css.substringAfter(":root:where(:not([data-theme=\"light\"])) {").substringBefore("}")
        val chosen = css.substringAfter(":root:where([data-theme=\"dark\"]) {").substringBefore("}")
        assertEquals(system.lines().map { it.trim() }.filter { it.isNotEmpty() }, chosen.lines().map { it.trim() }.filter { it.isNotEmpty() })
    }

    @Test
    fun `literals finds each colour, font family and radius that does not come from a token`() {
        val css = """
            /* #ffffff in a comment does not count */
            .a { color: #fff; background: rgba(0, 0, 0, 0.5); border-radius: 6px; font-family: Menlo, monospace; }
            .b { color: var(--text); border-radius: var(--radius); font: 12px var(--mono); white-space: pre; }
            .c { border-radius: 50%; font: inherit; font-size: 13px; font-weight: 600; border-top-left-radius: 0; }
            .d { font: 13px system-ui; border-radius: 0 var(--radius) var(--radius) 0; }
            #add-module, .e #face { color: var(--accent); }
        """
        assertEquals(listOf("#fff", "rgba(0, 0, 0, 0.5)", "border-radius: 6px", "font-family: Menlo, monospace", "font: 13px system-ui"), Tokens.literals(css))
    }
}
