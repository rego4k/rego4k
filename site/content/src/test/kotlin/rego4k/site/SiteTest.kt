package rego4k.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.site.examples.Example
import rego4k.site.layouts.Layout
import java.io.File
import java.net.URI
import java.nio.file.Files
import javax.imageio.ImageIO

/**
 * The site as the task `site` writes it: each page has one `h1`, each link in the site and each link to a file of the
 * repository resolves, each page loads only files of the site and the fonts of Fontshare, and each block of code comes
 * from a tested program of `site/examples`.
 */
class SiteTest {
    private val site = Site(File("."))
    private val output = Files.createTempDirectory("site").toFile().also { site.write(it, PlaceholderScreenshots.directory) }

    /** Each attribute `href` and `src` of each page, by the path of the page. */
    private val references = site.html.mapValues { (_, html) ->
        Regex("""(?:href|src)="([^"]*)"""").findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.toList()
    }

    @Test
    fun `each page has one h1`() {
        site.html.forEach { (path, html) -> assertEquals(1, Regex("<h1[ >]").findAll(html).count(), path) }
    }

    /** A reader who cannot see an image reads its `alt` text. An image for decoration has an empty `alt`. */
    @Test
    fun `each image has alt text`() {
        val failures = site.html.flatMap { (path, html) -> Regex("<img\\b[^>]*>").findAll(html).map { it.value }.filter { !Regex("\\balt=\"").containsMatchIn(it) }.map { "$path: $it" }.toList() }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `each link in the site goes to a page or a file of the site, and to an id of the page`() {
        val failures = references.flatMap { (page, refs) ->
            refs.filter { it.startsWith("/") || it.startsWith("#") }.mapNotNull { ref ->
                // A query, such as the `?v=` of a stylesheet (see `Layout.stylesVersion`), does not change the file.
                val path = ref.substringBefore('#').substringBefore('?').ifEmpty { page }
                val anchor = ref.substringAfter('#', "")
                val html = site.html[path]
                when {
                    html == null && !output.resolve(path.removePrefix("/")).isFile -> "$page: $ref: no page or file"
                    anchor.isNotEmpty() && (html == null || "id=\"$anchor\"" !in html) -> "$page: $ref: no id $anchor"
                    else -> null
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `each link to a file of the repository names a file or a directory`() {
        val failures = references.flatMap { (page, refs) ->
            refs.filter { it.startsWith(Example.GITHUB_FILES) }
                .filter { !File("../..", it.removePrefix(Example.GITHUB_FILES).substringBefore('#')).exists() }
                .map { "$page: $it" }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /**
     * A page loads only the files of the site, and the fonts of Fontshare (`api.fontshare.com` and `cdn.fontshare.com`):
     * the owner decided that Cabinet Grotesk and Satoshi load from Fontshare, because their licence forbids their
     * distribution through a public repository. A link that the reader follows (`<a href>`) can go to any host.
     */
    @Test
    fun `each page names the social preview, and the site serves it at 1280 x 640 px`() {
        val tag = """<meta content="${Layout.SOCIAL_PREVIEW}" property="og:image">"""
        assertEquals(emptyList<String>(), site.html.filterValues { tag !in it }.keys.toList())
        val image = ImageIO.read(output.resolve(URI(Layout.SOCIAL_PREVIEW).path.removePrefix("/")))
        assertEquals(1280 to 640, image.width to image.height)
    }

    @Test
    fun `a page loads nothing from another host except the fonts of Fontshare`() {
        val fontshare = setOf("api.fontshare.com", "cdn.fontshare.com")
        val loads = site.html.flatMap { (page, html) ->
            Regex("""<(link|script|img|iframe|source)\b[^>]*\b(?:href|src)="(https?:[^"]*)"""").findAll(html).map { page to it.groupValues[2] }.toList()
        }
        assertEquals(emptyList<Pair<String, String>>(), loads.filter { (_, url) -> URI(url.replace("&amp;", "&").replace("[", "%5B").replace("]", "%5D")).host !in fontshare })
        val styles = output.walkTopDown().filter { it.extension == "css" }.filter { "url(\"http" in it.readText() || "url(http" in it.readText() || "@import" in it.readText() }.toList()
        assertEquals(emptyList<File>(), styles)
    }

    @Test
    fun `the families of the tokens are the families of the fonts`() {
        val tokens = File("design-system/tokens.css").readText()
        fun family(token: String) = Regex("""--$token: "([^"]+)"""").find(tokens)!!.groupValues[1]
        assertTrue("font-family: '${family("font-mono")}'" in File("design-system/fonts/fonts.css").readText())
        val fontshare = rego4k.site.layouts.Layout.FONTSHARE
        assertTrue("f[]=${family("font-display").lowercase().replace(' ', '-')}@" in fontshare)
        assertTrue("f[]=${family("font-body").lowercase().replace(' ', '-')}@" in fontshare)
    }

    @Test
    fun `each example of the sources is on a page`() {
        assertEquals(site.exampleNames, site.codeBlocks.values.flatten().mapNotNull { it.example?.name }.toSet())
    }

    /**
     * Each page shows only code that a program or a test of `site/examples` holds, and a test of that module runs it.
     * Only these blocks can hold their own text, or come from a test of this module:
     * - a block of `sh`, `json` or `text`: a command line, a JSON document or plain text, which is not code of a program;
     * - a build file (`gradle`): `BuildFilesTest` checks that it names modules of the repository.
     */
    @Test
    fun `each block of code of each page is a part of a tested program of site examples`() {
        val ownText = setOf("sh", "json", "text")
        val failures = site.codeBlocks.flatMap { (page, blocks) ->
            blocks.filter { block ->
                val example = block.example
                when {
                    example == null -> block.language !in ownText
                    block.language == "gradle" -> false
                    else -> !example.path.startsWith("site/examples/") && !example.path.startsWith("site/examples-spring-boot/")
                }
            }.map { "$page: ${it.language} ${it.example?.name ?: it.code.lineSequence().first()}" }
        }
        assertEquals(emptyList<String>(), failures)
        assertTrue(site.codeBlocks.getValue("/").isNotEmpty())
    }

    /** The link under the code of an example goes to the lines of the file that hold the code. */
    @Test
    fun `the link of each example goes to the lines of its code`() {
        val failures = site.codeBlocks.values.flatten().mapNotNull { it.example }.distinctBy { it.name }.filter { example ->
            val lines = File("../..", example.path).readLines()
            lines.subList(example.lines.first - 1, example.lines.last).joinToString("\n").trimIndent() != example.code
        }
        assertEquals(emptyList<String>(), failures.map { it.url })
    }

    /**
     * A comment in a block of code is on its own line, above the code that it explains. A comment at the end of a line
     * of code makes the line long, and on a phone the reader must scroll to see it. The check removes the strings of a
     * line first, so that `//` in a URL and `#` in a Rego string do not count.
     */
    @Test
    fun `no line of a block of code has a comment after its code`() {
        val marker = mapOf("kotlin" to "//", "java" to "//", "gradle" to "//", "rego" to "#")
        val strings = Regex("\"\"\".*?\"\"\"|\"(\\\\.|[^\"\\\\])*\"|`[^`]*`")
        val failures = site.codeBlocks.flatMap { (page, blocks) ->
            blocks.flatMap { block ->
                val comment = marker[block.language] ?: return@flatMap emptyList()
                block.code.lines().filter { line ->
                    val code = line.replace(strings, "\"\"")
                    comment in code && code.substringBefore(comment).isNotBlank()
                }.map { "$page: $it" }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /**
     * Each line of a block of code has at most [CODE_COLUMNS] characters. At 1440 px, a block of code on a page is 768 px
     * wide, and a line of JetBrains Mono at `--text-sm` (15 px) holds 85 characters. Thus the reader does not scroll
     * sideways on a desktop. A narrow column of the home page can still scroll its block.
     */
    @Test
    fun `each line of a block of code fits the width of a block on a desktop`() {
        val failures = site.codeBlocks.flatMap { (page, blocks) ->
            blocks.filter { it.language in setOf("kotlin", "java", "gradle", "rego") }.flatMap { block ->
                block.code.lines().filter { it.replace("\t", "    ").length > CODE_COLUMNS }.map { "$page: ${block.example?.name}: $it" }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /**
     * Each module of the repository (each directory below `modules` with a `build.gradle.kts`) has a section in the docs,
     * at [rego4k.site.pages.Contents.module], with the facts that the build files give (its Maven coordinates), and a
     * link in the index of the modules: in the sidebar, and in the list above the article. Thus a new module fails this
     * test until the docs describe it. The test
     * `each link in the site goes to a page or a file of the site, and to an id of the page` checks each link to a section.
     */
    @Test
    fun `each module of the repository has a section in the docs with its facts`() {
        val modules = File("../../modules")
        val artifactIds = modules.walkTopDown().onEnter { it.name != "build" && it.name != "src" }
            .filter { it.name == "build.gradle.kts" }
            .map { "rego4k-" + it.parentFile.relativeTo(modules).invariantSeparatorsPath.replace('/', '-') }.toList()
        val page = site.html.getValue("/docs/modules/")
        assertEquals(emptyList<String>(), artifactIds.filter { "id=\"$it\"" !in page })
        assertEquals(emptyList<String>(), artifactIds.filter { "<code>dev.rego4k:$it</code>" !in page })
        val sidebar = page.substringAfter("<div class=\"module-index\">").substringBefore("</div>")
        assertEquals(emptyList<String>(), artifactIds.filter { "<a href=\"#$it\">$it</a>" !in sidebar })
        val top = page.substringAfter("<details class=\"module-index-top\">").substringBefore("</details>")
        assertEquals(emptyList<String>(), artifactIds.filter { "<a href=\"#$it\" class=\"chip\">$it</a>" !in top })
        assertTrue("module-index" !in site.html.getValue("/docs/engine/"))
        assertTrue(artifactIds.size > 30)
    }

    /**
     * Each module name in the prose of a page is a chip: a link chip in a line of text, and a `code` chip in a heading.
     * A heading keeps its `id`. A block of code (`pre`) has no chips.
     */
    @Test
    fun `each module name in the prose is a chip`() {
        val page = site.html.getValue("/docs/modules/")
        assertTrue("<h3 id=\"rego4k-core\"><code class=\"chip\">rego4k-core</code></h3>" in page)
        val failures = site.html.flatMap { (path, html) ->
            val prose = html.replace(Regex("(?s)<pre.*?</pre>"), "").replace(Regex("""<a [^>]*class="chip"[^>]*><code>[^<]*</code></a>"""), "")
            Regex("""<code>rego4k-[\w-]+</code>""").findAll(prose).map { "$path: ${it.value}" }.toList()
        }
        assertEquals(emptyList<String>(), failures)
    }

    private companion object {
        /** The most characters in a line of a block of code: the width of a block on a page at 1440 px. */
        const val CODE_COLUMNS = 84
    }
}
