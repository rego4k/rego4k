package rego4k.debugger.inputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/** A description comes from the files of a bundle, which anyone can edit in the demo, so its HTML must be safe. */
class ExampleDescriptionsTest {
    private val hostile = """
        <script>alert(1)</script>

        <div onclick="alert(2)">a block of HTML</div>

        Text with <img src=x onerror="alert(3)"> inline HTML.

        [a link](javascript:alert(4)), [another](JAVASCRIPT:alert(5)), <javascript:alert(6)> and ![an image](javascript:alert(7))
    """.trimIndent()

    @Test
    fun `a hostile description has no HTML of its own and no javascript links`() {
        val html = descriptionHtml(hostile)
        for (tag in listOf("<script", "<div", "<img src=\"x\"", "<img src=x", "onclick=\"", "onerror=\"")) {
            assertFalse(html.contains(tag, ignoreCase = true), "$tag in $html")
        }
        assertFalse(Regex("""(href|src)="[^"]*javascript""", RegexOption.IGNORE_CASE).containsMatchIn(html), html)
        assertEquals(true, html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"), html)
    }

    @Test
    fun `a safe description keeps its Markdown and its http links, with nofollow`() {
        assertEquals(
            "<p>Alice <strong>reads</strong> a <a rel=\"nofollow\" href=\"https://rego4k.dev\">report</a>.</p>\n",
            descriptionHtml("Alice **reads** a [report](https://rego4k.dev)."),
        )
    }
}
