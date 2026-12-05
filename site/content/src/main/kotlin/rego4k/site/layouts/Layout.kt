package rego4k.site.layouts

import rego4k.site.markdown.DemoLinks
import kotlinx.html.BODY
import java.io.File
import java.security.MessageDigest
import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.a
import kotlinx.html.article
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.details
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
import kotlinx.html.script
import rego4k.debugger.components.webComponent
import rego4k.debugger.scripts.Script
import rego4k.optins.Rego4kVolatile
import rego4k.debugger.scripts.Themes
import rego4k.debugger.scripts.firstPaint
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.stream.createHTML
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.site.pages.Contents
import rego4k.site.pages.Entry
import rego4k.site.pages.ModuleGroup
import rego4k.site.pages.Page

/**
 * The frame of each page: the `head` with the fonts, the tokens of the design system and the styles of the site, the
 * navigation, and the footer. The styles are in `site.css`, next to this file.
 */
object Layout {
    const val DEMO = "https://demo.rego4k.dev"
    const val GITHUB = "https://github.com/rego4k/rego4k"
    const val OPA = "https://www.openpolicyagent.org"

    /**
     * The stylesheet of the fonts from Fontshare: Cabinet Grotesk and Satoshi. The ITF Free Font License forbids their
     * distribution through a public repository, so they load from Fontshare (the owner's decision, 2026-12-03).
     * JetBrains Mono is in `design-system/fonts/`, under the OFL. See `DESIGN.md`.
     */
    const val FONTSHARE = "https://api.fontshare.com/v2/css?f[]=cabinet-grotesk@700,800&f[]=satoshi@400,500,700&display=swap"

    /**
     * A digest of `tokens.css` and `site.css`. The links to the two stylesheets end with `?v=` and the digest, so a
     * browser loads the new styles after a change, and not an old copy from its cache. Gradle runs the generator and
     * the tests in the directory of this module, so the paths are relative to it.
     */
    val stylesVersion: String by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf("design-system/tokens.css", "src/main/kotlin/rego4k/site/layouts/site.css").forEach { digest.update(File(it).readBytes()) }
        digest.digest().take(5).joinToString("") { "%02x".format(it) }
    }

    /**
     * The tags of Open Graph and of X (Twitter) that a link preview reads: the [title], the [description] and the image
     * [SOCIAL_PREVIEW]. A preview needs the absolute URL of the image.
     */
    private fun HEAD.socialPreview(title: String, description: String) {
        for ((property, content) in listOf("og:title" to title, "og:description" to description, "og:type" to "website", "og:image" to SOCIAL_PREVIEW, "og:image:width" to "1280", "og:image:height" to "640")) {
            meta(content = content) { attributes["property"] = property }
        }
        meta(name = "twitter:card", content = "summary_large_image")
        meta(name = "twitter:image", content = SOCIAL_PREVIEW)
    }

    /**
     * The image of a link preview: the headline of the home page on the paper of the design system, 1280 x 640 px. The
     * site serves it from `design-system/assets`. GitHub has a copy as the social preview of the repository.
     */
    const val SOCIAL_PREVIEW = "https://rego4k.dev/design-system/assets/social-preview.png"

    /** The page with the [title] and the [description] in its `head`, and the [content] between the navigation and the footer. */
    @OptIn(Rego4kVolatile::class)
    fun document(title: String, description: String, content: BODY.() -> Unit): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        attributes["lang"] = "en"
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            firstPaint()
            title(title)
            meta(name = "description", content = description)
            socialPreview(title, description)
            link(rel = "icon", href = "/design-system/assets/favicon.svg", type = "image/svg+xml")
            link(rel = "preconnect", href = "https://api.fontshare.com")
            link(rel = "preconnect", href = "https://cdn.fontshare.com") { attributes["crossorigin"] = "" }
            link(rel = "stylesheet", href = FONTSHARE)
            link(rel = "stylesheet", href = "/design-system/fonts/fonts.css")
            link(rel = "stylesheet", href = "/design-system/tokens.css?v=$stylesVersion")
            link(rel = "stylesheet", href = "/site.css?v=$stylesVersion")
            script(type = "module", src = "/${Script.DATASTAR.fileName}") {}
            script(type = "module", src = "/${Script.THEME_SWITCH.fileName}") {}
        }
        body {
            header("wrap site-nav") {
                brand()
                nav {
                    attributes["aria-label"] = "Main"
                    ul {
                        li { a("/#start") { +"Get started" } }
                        li { a("/#tour") { +"Features" } }
                        li { a("/#proof") { +"Correctness" } }
                        li { a("/guides/") { unsafe { +COMPASS }; +"Guides" } }
                        li { a("/docs/") { unsafe { +BOOK }; +"Docs" } }
                        li { a(DEMO) { DemoLinks.newTab(attributes);  unsafe { +GLOBE }; +"Demo" } }
                        li {
                            a(GITHUB, classes = "github") {
                                attributes["aria-label"] = "GitHub"
                                attributes["title"] = "GitHub"
                                unsafe { +GITHUB_MARK }
                            }
                        }
                        li { themeSwitch() }
                    }
                }
            }
            content()
            siteFooter()
        }
    }

    /**
     * The page of a Markdown [page]: its article, and the list of the pages beside it. A page of the docs has the
     * sidebar of the docs in place of the list.
     */
    fun article(page: Page): String = if (Contents.isDocs(page.path)) docsArticle(page) else document("${page.title} | rego4k", page.description) {
        main("wrap doc") {
            article("prose") { unsafe { +page.html } }
            nav("doc-nav") {
                attributes["aria-label"] = "Pages"
                contents("Get started", Contents.guides, page.path)
                contents("Reference", Contents.reference, page.path)
            }
        }
    }

    /**
     * A page of the docs: the sidebar with the sections of the docs, and the article. If the page has an index of the
     * modules, the entry of the page in the sidebar shows it. Below 60rem, the sidebar is after the article, so the
     * index is also a list that opens above the article, with a chip for each module.
     */
    private fun docsArticle(page: Page): String = document("${page.title} | rego4k docs", page.description) {
        main("wrap docs") {
            if (page.moduleIndex.isNotEmpty()) details("module-index-top") {
                summary { +"Index of the modules" }
                moduleIndex(page.moduleIndex, "chip")
            }
            article("prose") { unsafe { +page.html } }
            nav("docs-nav") {
                attributes["aria-label"] = "Docs"
                p("docs-label") { +"Docs" }
                for (section in Contents.docs) contents(section.heading, section.entries, page.path, page.moduleIndex)
            }
        }
    }

    private fun FlowContent.contents(heading: String, entries: List<Entry>, current: String, moduleIndex: List<ModuleGroup> = emptyList()) {
        h2 { +heading }
        ul {
            for (entry in entries) li {
                a(entry.path) {
                    if (entry.path == current) attributes["aria-current"] = "page"
                    +entry.label
                }
                if (entry.path == current && moduleIndex.isNotEmpty()) div("module-index") { moduleIndex(moduleIndex, null) }
            }
        }
    }

    /** Each group of the [index] with a link to the section of each of its modules. Each link has the [linkClass]. */
    private fun FlowContent.moduleIndex(index: List<ModuleGroup>, linkClass: String?) {
        for (group in index) {
            p("module-group") { +group.heading }
            ul { for (artifactId in group.artifactIds) li { a("#$artifactId", classes = linkClass) { +artifactId } } }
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

    /**
     * The button that changes the theme from light to dark, and back, in the web component `<theme-switch>` of the
     * debugger (see `Themes`). The button is pressed when the page is dark: the component keeps `aria-pressed` the same
     * as its signal `$$dark`. A click chooses the other theme. The icon is a moon, or a sun when the page is dark.
     */
    private fun FlowContent.themeSwitch() {
        webComponent(Themes.THEME_SWITCH) {
            button(classes = "theme-switch") {
                attributes["type"] = "button"
                attributes["aria-label"] = "Dark theme"
                attributes["aria-pressed"] = "false"
                attributes["data-on:click"] = "@choose(\$\$dark ? 'light' : 'dark')"
                attributes["data-attr:aria-pressed"] = "String(\$\$dark)"
                unsafe { +(MOON + SUN) }
            }
        }
    }

    private fun BODY.siteFooter() {
        footer("site-footer") {
            div("wrap footer-grid") {
                div {
                    brand()
                    p("muted") { +"An implementation of Rego in Kotlin for JVM applications, under the Apache 2.0 licence." }
                    p("muted") {
                        +"rego4k implements Rego, the policy language of "
                        a(OPA) { +"Open Policy Agent" }
                        +", a CNCF graduated project. rego4k is not part of the OPA project."
                    }
                }
                div {
                    h2 { +"Get started" }
                    ul { for (entry in Contents.guides) li { a(entry.path) { +entry.label } } }
                }
                div {
                    h2 { +"Docs" }
                    ul { for (section in Contents.docs) li { a(section.entries.first().path) { +section.heading } } }
                }
                div {
                    h2 { +"Reference" }
                    ul { for (entry in Contents.reference) li { a(entry.path) { +entry.label } } }
                }
                div {
                    h2 { +"Project" }
                    ul {
                        li { a(GITHUB) { +"github.com/rego4k/rego4k" } }
                        li { a(DEMO) { DemoLinks.newTab(attributes);  +"demo.rego4k.dev" } }
                    }
                }
            }
        }
    }

    /** The GitHub mark (the Octocat), from GitHub's Octicons (`mark-github`, 16 x 16). It takes the colour of the text. */
    private const val GITHUB_MARK = """<svg class="icon" viewBox="0 0 16 16" aria-hidden="true"><path d="M8 0c4.42 0 8 3.58 8 8a8.013 8.013 0 0 1-5.45 7.59c-.4.08-.55-.17-.55-.38 0-.27.01-1.13.01-2.2 0-.75-.25-1.23-.54-1.48 1.78-.2 3.65-.88 3.65-3.95 0-.88-.31-1.59-.82-2.15.08-.2.36-1.02-.08-2.12 0 0-.67-.22-2.2.82-.64-.18-1.32-.27-2-.27-.68 0-1.36.09-2 .27-1.53-1.03-2.2-.82-2.2-.82-.44 1.1-.16 1.92-.08 2.12-.51.56-.82 1.28-.82 2.15 0 3.06 1.86 3.75 3.64 3.95-.23.2-.44.55-.51 1.07-.46.21-1.61.55-2.33-.66-.15-.24-.6-.83-1.23-.82-.67.01-.27.38.01.53.34.19.73.9.82 1.13.16.45.68 1.31 2.69.94 0 .67.01 1.3.01 1.49 0 .21-.15.45-.55.38A7.995 7.995 0 0 1 0 8c0-4.42 3.58-8 8-8Z"/></svg>"""

    // The icons of the navigation and of the theme switch are from Lucide (https://lucide.dev, ISC licence): `book`,
    // `globe`, `moon` and `sun`. They have the stroke of Lucide (2 units in 24), in the colour of the text.
    private const val BOOK = """<svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.5a1 1 0 0 1 0-5H20"/></svg>"""
    private const val COMPASS = """<svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="10"/><path d="m16.2 7.8-2.1 6.3-6.3 2.1 2.1-6.3Z"/></svg>"""
    private const val GLOBE = """<svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="10"/><path d="M12 2a14.5 14.5 0 0 0 0 20 14.5 14.5 0 0 0 0-20"/><path d="M2 12h20"/></svg>"""
    private const val MOON = """<svg class="icon moon" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/></svg>"""
    private const val SUN = """<svg class="icon sun" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>"""

    /** The braces mark of `design-system/assets/logo.svg`, with the classes of the design system for its colours. */
    private const val MARK = """<svg class="mark" viewBox="0 0 32 32" aria-hidden="true"><path class="brace" d="M10 4 C6 4 6 6.5 6 10 L6 13 C6 15 4.5 16 3 16 C4.5 16 6 17 6 19 L6 22 C6 25.5 6 28 10 28"/><path class="brace" d="M22 4 C26 4 26 6.5 26 10 L26 13 C26 15 27.5 16 29 16 C27.5 16 26 17 26 19 L26 22 C26 25.5 26 28 22 28"/><path class="check" d="M12.4 16.45 L14.92 18.97 L19.6 13.12"/></svg>"""
}
