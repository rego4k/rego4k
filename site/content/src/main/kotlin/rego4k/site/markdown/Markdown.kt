package rego4k.site.markdown

import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.commonmark.renderer.text.TextContentRenderer
import rego4k.site.codeblocks.CodeBlock
import rego4k.site.examples.Examples
import rego4k.site.pages.ModuleGroup
import rego4k.site.pages.Page

/**
 * The Markdown of the pages, as CommonMark with tables (commonmark-java). Each heading gets an `id` from its text, as on
 * GitHub. Each fenced block becomes a [CodeBlock] with its example from [examples]. A link to a file of the repository
 * goes to GitHub ([RepositoryLinks]). The name of a module is a chip ([ModuleChips]). A link to `decl:<name>` goes to the declaration on GitHub ([Declarations]). HTML in the Markdown stays as it is.
 */
class Markdown(private val examples: Examples, private val declarations: Declarations, private val chips: ModuleChips) {
    private val extensions = listOf(TablesExtension.create(), HeadingAnchorExtension.create())
    private val parser = Parser.builder().extensions(extensions).postProcessor(chips).build()
    private val renderer = HtmlRenderer.builder().extensions(extensions)
        .nodeRendererFactory { CodeBlockRenderer(it, examples) }
        .attributeProviderFactory { RepositoryLinks }
        .attributeProviderFactory { DemoLinks }
        .attributeProviderFactory { chips }
        .attributeProviderFactory { declarations }
        .build()
    private val text = TextContentRenderer.builder().build()

    /** The HTML of the Markdown [source]. */
    fun html(source: String): String = renderer.render(parser.parse(source))

    /**
     * The page at the [path] of the site from the Markdown [source]. Its title is the text of its `#` heading, and its
     * description is the text of its first paragraph outside a list, a quote or a table. Its index of the modules
     * has each `##` heading with the modules of its `###` headings.
     */
    fun page(path: String, source: String): Page {
        val document = parser.parse(source)
        val headings = mutableListOf<Heading>()
        val paragraphs = mutableListOf<Paragraph>()
        val codeBlocks = mutableListOf<CodeBlock>()
        val groups = mutableListOf<Pair<String, MutableList<String>>>()
        document.accept(object : AbstractVisitor() {
            override fun visit(heading: Heading) {
                when (heading.level) {
                    1 -> headings += heading
                    2 -> groups += plainText(heading) to mutableListOf()
                    3 -> moduleName(heading)?.let { groups.lastOrNull()?.second?.add(it) }
                }
            }
            override fun visit(paragraph: Paragraph) { if (paragraph.parent is Document) paragraphs += paragraph }
            override fun visit(fencedCodeBlock: FencedCodeBlock) { codeBlocks += CodeBlock.fenced(fencedCodeBlock.info, fencedCodeBlock.literal, examples) }
        })
        val title = headings.firstOrNull() ?: throw IllegalArgumentException("The page $path has no # heading.")
        val moduleIndex = groups.filter { it.second.isNotEmpty() }.map { (heading, artifactIds) -> ModuleGroup(heading, artifactIds) }
        return Page(path, plainText(title), paragraphs.firstOrNull()?.let { plainText(it) } ?: "", renderer.render(document), codeBlocks, moduleIndex)
    }

    /** The name of the module of a [heading] that holds only the name, for example ``### `rego4k-core` ``, or null. */
    private fun moduleName(heading: Heading): String? =
        (heading.firstChild as? Code)?.takeIf { it.next == null && it.literal in chips.artifactIds }?.literal

    private fun plainText(node: Node) = text.render(node).replace(Regex("\\s+"), " ").trim()
}
