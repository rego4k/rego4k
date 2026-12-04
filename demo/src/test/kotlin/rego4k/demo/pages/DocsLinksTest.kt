package rego4k.demo.pages

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Each link of [DocsLinks] goes to a page of the site, and to a heading of that page. The test reads the Markdown pages
 * of the site in `site/content/pages`, and makes the id of each heading as the site does (commonmark-java's
 * `HeadingAnchorExtension`): the text in lower case, with only the letters, the digits, `-` and `_`, and `-` for each
 * space.
 */
class DocsLinksTest {
    private val pages = File("../site/content/pages")

    @Test
    fun `each link goes to a page of the site and to a heading of the page`() {
        val missing = DocsLinks.ALL.mapNotNull { link ->
            val file = markdown(link.path)
            when {
                !file.isFile -> "${link.href}: the site has no page $file"
                link.anchor != null && link.anchor !in anchors(file.readText()) -> "${link.href}: the page has no heading #${link.anchor}"
                else -> null
            }
        }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `the footer names each module of rego4k that the build file of the demo depends on, in its order`() {
        val projects = Regex("""^\s*implementation\(project\(":([a-z0-9-]+)"\)\)""", RegexOption.MULTILINE)
            .findAll(File("build.gradle.kts").readText()).map { "rego4k-" + it.groupValues[1] }.toList()
        assertEquals(projects, DocsLinks.MODULES.map { it.label })
    }

    /** The Markdown file of the page at the [path] of the site: `/docs/` is `docs/index.md`, `/docs/bundles/` is `docs/bundles.md`. */
    private fun markdown(path: String): File {
        val name = path.trim('/')
        return if (pages.resolve("$name/index.md").isFile) pages.resolve("$name/index.md") else pages.resolve("$name.md")
    }

    /** The ids of the headings of the Markdown [text]. */
    private fun anchors(text: String): Set<String> = text.lines().filter { it.startsWith("#") }.map { line ->
        line.trimStart('#').trim().replace("`", "").lowercase().filter { it.isLetterOrDigit() || it in " -_" }.replace(' ', '-')
    }.toSet()
}
