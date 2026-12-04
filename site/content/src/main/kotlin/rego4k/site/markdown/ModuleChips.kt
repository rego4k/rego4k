package rego4k.site.markdown

import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Code
import org.commonmark.node.Heading
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.parser.PostProcessor
import org.commonmark.renderer.html.AttributeProvider
import rego4k.site.pages.Contents

/**
 * The name of each module in the prose of a page is a chip (the class `chip` of `site.css`). The name is code, for
 * example `` `rego4k-core` ``, and one of the [artifactIds] of the modules. A block of code has no chips.
 * - A link to the section of a module in the docs, for example ``[`rego4k-core`](/docs/modules/#rego4k-core)``, is a
 *   chip. On the page of the modules, a link to another section of the page (`#rego4k-core`) is a chip too.
 * - The name of a module in a line of text becomes a chip that links to the section of the module ([process]).
 * - The name of a module in a heading, or in the text of another link, is a chip without a link of its own. The heading
 *   keeps its `id`.
 */
class ModuleChips(private val artifactIds: Set<String>) : AttributeProvider, PostProcessor {
    override fun process(document: Node): Node {
        val names = mutableListOf<Code>()
        document.accept(object : AbstractVisitor() {
            override fun visit(code: Code) { if (code.literal in artifactIds && code.ancestors().none { it is Link || it is Heading }) names += code }
        })
        for (code in names) {
            val link = Link(Contents.module(code.literal), null)
            code.insertBefore(link)
            link.appendChild(code)
        }
        return document
    }

    override fun setAttributes(node: Node, tagName: String, attributes: MutableMap<String, String>) {
        when {
            node is Link && module.containsMatchIn(node.destination) -> attributes["class"] = "chip"
            node is Code && node.literal in artifactIds && !node.parent.let { it is Link && module.containsMatchIn(it.destination) } -> attributes["class"] = "chip"
        }
    }

    private fun Node.ancestors() = generateSequence(parent) { it.parent }

    private companion object {
        val module = Regex("^(/docs/modules/)?#rego4k-")
    }
}
