package rego4k.lsp

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import rego4k.builtins.Builtin
import rego4k.lsp.hovers.builtinText
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.lsp.sessions.Workspaces
import rego4k.lsp.sessions.Workspaces.APP
import rego4k.lsp.sessions.Workspaces.LIB
import rego4k.lsp.sessions.Workspaces.app
import rego4k.lsp.sessions.Workspaces.lib
import rego4k.lsp.sessions.position
import rego4k.lsp.sessions.range

/** Hovers in [Workspaces]. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HoversTest {
    private val session = Workspaces.session()

    @AfterAll
    fun close() = session.close()

    private fun hover(snippet: String, occurrence: Int = 0, offset: Int = 0) = session.hover(APP, position(app, snippet, occurrence, offset))?.contents?.right?.value

    @Test
    fun `a builtin shows its signature with OPA's names, and its description`() {
        assertEquals(
            "```rego\nresult := startswith(search, base)\n```\n\nReturns true if the search string begins with the base string.\n\n" +
                "- `search`: `string`\n- `base`: `string`\n\nReturns `result`: `boolean`",
            hover("startswith"),
        )
    }

    @Test
    fun `the text of a builtin shows its signature, its description and its types`() {
        val builtin = Builtin.Pure("hash", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Hashes x.") { it[0] }
        assertEquals("```rego\ny := hash(x)\n```\n\nHashes x.\n\n- `x`: `string`\n\nReturns `y`: `string`", builtinText(builtin))
        assertEquals("```rego\nhash(any)\n```\n\nReturns `any`", builtinText(Builtin.Pure("hash", 1) { it[0] }))
    }

    @Test
    fun `the hover of a builtin has the range of its name`() {
        assertEquals(range(app, "count"), session.hover(APP, position(app, "count"))!!.range)
    }

    @Test
    fun `a rule shows the first line of each definition`() {
        assertEquals("rule `data.app.allow`\n```rego\ndefault allow := false\nallow if {\n```", hover("not allow", offset = 4))
    }

    @Test
    fun `a rule shows the title and the description of its metadata`() {
        assertEquals(
            "multi-value rule `data.lib.admins`\n```rego\nadmins contains name if {\n```\n**Admins**\nThe names of the admins.",
            hover("admins"),
        )
    }

    @Test
    fun `a function shows its head`() {
        assertEquals("function `data.lib.grade`\n```rego\ngrade(score) := \"A\" if {\n```", hover("grade"))
        assertEquals(hover("grade"), session.hover(LIB, position(lib, "else"))?.contents?.right?.value)
    }

    @Test
    fun `a package shows its path`() {
        assertEquals("package `data.lib` (1 module)", hover("library"))
    }

    @Test
    fun `a local var shows its name`() {
        assertEquals("local var `n`", hover("some n", offset = 5))
    }

    @Test
    fun `a position without a name has no hover`() {
        assertNull(hover("input"))
        assertEquals(emptyList<String>(), session.logs())
    }
}
