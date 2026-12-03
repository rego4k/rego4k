package rego4k.site.layouts

import kotlinx.html.BODY
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.article
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.footer
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.html
import kotlinx.html.li
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.site.pages.Contents
import rego4k.site.pages.Entry
import rego4k.site.pages.Page

/**
 * The frame of each page: the `head` with the fonts, the tokens of the design system and the styles of the site, the
 * navigation, and the footer. The styles are in `site.css`, next to this file.
 */
object Layout {
    const val DEMO = "https://demo.rego4k.dev"
    const val GITHUB = "https://github.com/rego4k/rego4k"

    /**
     * The stylesheet of the fonts from Fontshare: Cabinet Grotesk and Satoshi. The ITF Free Font License forbids their
     * distribution through a public repository, so they load from Fontshare (the owner's decision, 2026-12-03).
     * JetBrains Mono is in `design-system/fonts/`, under the OFL. See `DESIGN.md`.
     */
    const val FONTSHARE = "https://api.fontshare.com/v2/css?f[]=cabinet-grotesk@700,800&f[]=satoshi@400,500,700&display=swap"

    /** The page with the [title] and the [description] in its `head`, and the [content] between the navigation and the footer. */
    fun document(title: String, description: String, content: BODY.() -> Unit): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        attributes["lang"] = "en"
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            title(title)
            meta(name = "description", content = description)
            link(rel = "icon", href = "/design-system/assets/favicon.svg", type = "image/svg+xml")
            link(rel = "preconnect", href = "https://api.fontshare.com")
            link(rel = "preconnect", href = "https://cdn.fontshare.com") { attributes["crossorigin"] = "" }
            link(rel = "stylesheet", href = FONTSHARE)
            link(rel = "stylesheet", href = "/design-system/fonts/fonts.css")
            link(rel = "stylesheet", href = "/design-system/tokens.css")
            link(rel = "stylesheet", href = "/site.css")
        }
        body {
            header("wrap site-nav") {
                brand()
                nav {
                    attributes["aria-label"] = "Main"
                    ul {
                        li { a("/#start") { +"Get started" } }
                        li { a("/#tour") { +"What it adds" } }
                        li { a("/#proof") { +"Facts" } }
                        li { a(DEMO) { +"Demo" } }
                        li { a(GITHUB) { +"GitHub" } }
                    }
                }
            }
            content()
            siteFooter()
        }
    }

    /** The page of a Markdown [page]: its article, and the list of the pages beside it. */
    fun article(page: Page): String = document("${page.title} | rego4k", page.description) {
        main("wrap doc") {
            article("prose") { unsafe { +page.html } }
            nav("doc-nav") {
                attributes["aria-label"] = "Pages"
                contents("Get started", Contents.guides, page.path)
                contents("Reference", Contents.reference, page.path)
            }
        }
    }

    private fun FlowContent.contents(heading: String, entries: List<Entry>, current: String) {
        h2 { +heading }
        ul {
            for (entry in entries) li {
                a(entry.path) {
                    if (entry.path == current) attributes["aria-current"] = "page"
                    +entry.label
                }
            }
        }
    }

    /** The mark and the wordmark, with a link to the home page. The mark is inline, so that it follows the theme. */
    private fun FlowContent.brand() {
        a("/", classes = "brand") {
            attributes["aria-label"] = "rego4k home"
            unsafe { +MARK }
            span("wordmark") { +"rego"; span { +"4k" } }
        }
    }

    private fun BODY.siteFooter() {
        footer("site-footer") {
            div("wrap footer-grid") {
                div {
                    brand()
                    p("muted") { +"An implementation of Rego in Kotlin for JVM applications, under the Apache 2.0 licence." }
                }
                div {
                    h2 { +"Get started" }
                    ul { for (entry in Contents.guides) li { a(entry.path) { +entry.label } } }
                }
                div {
                    h2 { +"Reference" }
                    ul { for (entry in Contents.reference) li { a(entry.path) { +entry.label } } }
                }
                div {
                    h2 { +"Project" }
                    ul {
                        li { a(GITHUB) { +"github.com/rego4k/rego4k" } }
                        li { a(DEMO) { +"demo.rego4k.dev" } }
                        li { a("https://central.sonatype.com/namespace/dev.rego4k") { +"dev.rego4k on Maven Central" } }
                    }
                }
            }
        }
    }

    /** The braces mark of `design-system/assets/logo.svg`, with the classes of the design system for its colours. */
    private const val MARK = """<svg class="mark" viewBox="0 0 32 32" aria-hidden="true"><path class="brace" d="M11.5 4 C7.5 4 7.5 6.5 7.5 10 L7.5 13 C7.5 15 6 16 4.5 16 C6 16 7.5 17 7.5 19 L7.5 22 C7.5 25.5 7.5 28 11.5 28"/><path class="brace" d="M20.5 4 C24.5 4 24.5 6.5 24.5 10 L24.5 13 C24.5 15 26 16 27.5 16 C26 16 24.5 17 24.5 19 L24.5 22 C24.5 25.5 24.5 28 20.5 28"/><path class="check" d="M12 16.5 L14.8 19.3 L20 12.8"/></svg>"""
}
