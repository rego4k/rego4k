package rego4k.site.markdown

import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.renderer.NodeRenderer
import org.commonmark.renderer.html.HtmlNodeRendererContext
import rego4k.site.codeblocks.CodeBlock
import rego4k.site.examples.Examples

/** Writes each fenced block of a page as a [CodeBlock] of the design system, with its example from `site/examples`, or its own text. */
class CodeBlockRenderer(private val context: HtmlNodeRendererContext, private val examples: Examples) : NodeRenderer {
    override fun getNodeTypes(): Set<Class<out Node>> = setOf(FencedCodeBlock::class.java)

    override fun render(node: Node) {
        val block = node as FencedCodeBlock
        context.writer.line()
        context.writer.raw(CodeBlock.fenced(block.info, block.literal, examples).html())
        context.writer.line()
    }
}
