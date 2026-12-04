package rego4k.site.markdown

import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.renderer.html.AttributeProvider

/**
 * The links of a page to the section of a module in the docs, for example
 * ``[`rego4k-core`](/docs/modules/#rego4k-core)``. Each one is a chip (the class `chip` of `site.css`). On the page of
 * the modules, a link to another section of the page (`#rego4k-core`) is a chip too.
 */
object ModuleChips : AttributeProvider {
    private val module = Regex("^(/docs/modules/)?#rego4k-")

    override fun setAttributes(node: Node, tagName: String, attributes: MutableMap<String, String>) {
        if (node is Link && module.containsMatchIn(node.destination)) attributes["class"] = "chip"
    }
}
