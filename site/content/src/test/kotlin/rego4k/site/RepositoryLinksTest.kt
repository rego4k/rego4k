package rego4k.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The links to the files of the repository: each link of the site to a file on GitHub, and each link of a README of
 * the repository. A link must go to a file or a directory that exists, and a line in the link (`#L12` or `#L12-L20`)
 * must be a line of the file. Thus a link fails this test when its file moves, or when the file gets shorter.
 */
class RepositoryLinksTest {
    private val repository = File("../..").canonicalFile
    private val site = Site(File("."))

    @Test
    fun `each link of the site to a file of the repository on GitHub goes to a file and a line that exist`() {
        val links = site.html.flatMap { (page, html) -> Regex("""href="([^"]*)"""").findAll(html).map { page to it.groupValues[1].replace("&amp;", "&") }.toList() }
        val failures = links.mapNotNull { (page, link) -> gitHubFailure(link)?.let { "$page: $link: $it" } }
        assertEquals(emptyList<String>(), failures)
        assertTrue(links.any { (_, link) -> github.matches(link) && "#L" in link })
    }

    @Test
    fun `each link of each README of the repository goes to a file that exists`() {
        val failures = readmes().flatMap { readme ->
            links(readme.readText()).mapNotNull { link ->
                val failure = when {
                    link.startsWith("https://github.com/rego4k/rego4k/") -> gitHubFailure(link)
                    scheme.containsMatchIn(link) || link.startsWith("#") -> null
                    readme.parentFile.resolve(link.substringBefore('#').substringBefore('?')).exists() -> null
                    else -> "no file"
                }
                failure?.let { "${readme.relativeTo(repository)}: $link: $it" }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /** Why the [link] to a file of the repository on GitHub is wrong, or null if it is right or goes elsewhere. */
    private fun gitHubFailure(link: String): String? {
        val match = github.matchEntire(link) ?: return null
        val file = repository.resolve(match.groupValues[1].trimEnd('/'))
        if (!file.exists()) return "no file"
        val last = match.groupValues.drop(2).mapNotNull { it.toIntOrNull() }.maxOrNull() ?: return null
        return if (file.isFile && file.readLines().size >= last) null else "no line $last"
    }

    /** The README files of the repository, without the directories of the build and of the tools. */
    private fun readmes() = repository.walkTopDown()
        .onEnter { it.name !in setOf("build", "node_modules", ".git", ".gradle", ".claude", ".scratch", ".bench-tools", ".idea", ".kotlin") }
        .filter { it.isFile && it.name == "README.md" }.toList()

    /** The targets of the links and the images of the Markdown [text], without the code in it. */
    private fun links(text: String): List<String> {
        val prose = text.replace(Regex("(?s)```.*?```"), "").replace(Regex("`[^`\n]*`"), "")
        return Regex("""\]\(([^)\s]+)(?:\s+"[^"]*")?\)""").findAll(prose).map { it.groupValues[1] }.toList()
    }

    private companion object {
        /** A link to a file or a directory of the repository on GitHub, with its path and its lines. */
        val github = Regex("""https://github\.com/rego4k/rego4k/(?:blob|tree)/[^/]+/([^#?]*)(?:#L(\d+)(?:-L(\d+))?|#.*)?""")
        val scheme = Regex("^[a-z]+:")
    }
}
