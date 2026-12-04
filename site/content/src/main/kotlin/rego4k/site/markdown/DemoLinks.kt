package rego4k.site.markdown

import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.renderer.html.AttributeProvider
import rego4k.site.layouts.Layout

/**
 * A link of a page to the demo (`https://demo.rego4k.dev`) opens in a new tab, so the reader keeps the page of the site.
 * `rel="noopener"` keeps the demo from the `window.opener` of the page.
 */
object DemoLinks : AttributeProvider {
    override fun setAttributes(node: Node, tagName: String, attributes: MutableMap<String, String>) {
        if (node is Link && attributes["href"]?.startsWith(Layout.DEMO) == true) newTab(attributes)
    }

    /** Sets the attributes of a link that opens in a new tab. */
    fun newTab(attributes: MutableMap<String, String>) {
        attributes["target"] = "_blank"
        attributes["rel"] = "noopener"
    }
}
