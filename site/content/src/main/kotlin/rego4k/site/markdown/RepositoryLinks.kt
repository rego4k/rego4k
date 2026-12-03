package rego4k.site.markdown

import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.renderer.html.AttributeProvider

/**
 * The links of a page to files of the repository. A page links a file by its path from the root of the repository, as
 * the root `README.md` does, for example `[rego4k-core](modules/core/README.md)`. The site shows the file on GitHub.
 * A link that starts with `/` or `#` is a link in the site, and a link with a scheme (`https:`) stays as it is.
 */
object RepositoryLinks : AttributeProvider {
    /** The URL of the files of the repository on GitHub. A path follows it. */
    const val GITHUB_FILES = "https://github.com/rego4k/rego4k/blob/main/"

    private val scheme = Regex("^[a-z]+:")

    override fun setAttributes(node: Node, tagName: String, attributes: MutableMap<String, String>) {
        val href = attributes["href"]
        if (node is Link && href != null && !href.startsWith("/") && !href.startsWith("#") && !scheme.containsMatchIn(href)) {
            attributes["href"] = GITHUB_FILES + href
        }
    }
}
