package rego4k.debugger.inputs

import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer

/**
 * The HTML of the description of an example input, from its CommonMark [markdown] (commonmark-java). The description
 * comes from the files of a bundle, so the HTML escapes each HTML tag of the Markdown, and it keeps only safe links.
 */
fun descriptionHtml(markdown: String): String = RENDERER.render(PARSER.parse(markdown))

private val PARSER = Parser.builder().build()
private val RENDERER = HtmlRenderer.builder().escapeHtml(true).sanitizeUrls(true).build()
