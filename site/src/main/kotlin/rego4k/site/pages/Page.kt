package rego4k.site.pages

import rego4k.site.codeblocks.CodeBlock

/**
 * A page of the site from a Markdown file: its [path] on the site (for example `/guides/library/`), its [title] and
 * [description] for the `head`, the [html] of its article, and the [codeBlocks] that it shows.
 */
class Page(val path: String, val title: String, val description: String, val html: String, val codeBlocks: List<CodeBlock>)
