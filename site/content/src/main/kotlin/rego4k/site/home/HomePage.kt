package rego4k.site.home

import kotlinx.html.ARTICLE
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrInteractiveOrPhrasingContent
import kotlinx.html.H3
import kotlinx.html.HtmlBlockTag
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.article
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.dd
import kotlinx.html.dialog
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.dt
import kotlinx.html.figure
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.img
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.mark
import kotlinx.html.nav
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.site.codeblocks.CodeBlock
import rego4k.site.examples.Examples
import rego4k.site.layouts.Layout
import rego4k.site.markdown.DemoLinks
import rego4k.site.markdown.Markdown
import rego4k.site.pages.Contents
import java.io.File

/**
 * The home page: a hero, a tour of eight properties of rego4k (one band for each), the facts that we
 * measured, and the paths to get started. The layout and the copy are the owner's choice from the rounds of the site
 * (layout v3, copy v1). The prose of each band is the Markdown file `<id>.md` in [prose], and the state of the release
 * of the modules is `release.md`. The code of each band is an example of a program of `site/examples`. The build file
 * is an example of `BuildFilesTest`.
 */
class HomePage(examples: Examples, private val markdown: Markdown, private val prose: File) {
    private val someIn = CodeBlock.example("rego", "home-some-in", examples)
    private val ast = CodeBlock.example("kotlin", "home-ast", examples)
    private val beforePolicy = CodeBlock.example("rego", "shaking-before-policy", examples)
    private val beforeRoles = CodeBlock.example("rego", "shaking-before-roles", examples)
    private val afterPolicy = CodeBlock.example("rego", "shaking-after-policy", examples)
    private val afterRoles = CodeBlock.example("rego", "shaking-after-roles", examples)
    private val shake = CodeBlock.example("kotlin", "shake", examples)
    private val pure = CodeBlock.example("kotlin", "home-pure", examples)
    private val parts = CodeBlock.example("kotlin", "replaceable-parts", examples)
    private val http4k = CodeBlock.example("kotlin", "home-http4k", examples)
    private val buildFile = CodeBlock.example("gradle", "home-build-file", examples)
    private val authz = CodeBlock.example("kotlin", "home-authz", examples)

    /** The code blocks that the page shows. */
    val codeBlocks = listOf(
        someIn,
        ast,
        shake,
        beforePolicy,
        beforeRoles,
        afterPolicy,
        afterRoles,
        pure,
        parts,
        http4k,
        buildFile,
        authz
    )

    fun html(): String = Layout.document(
        "rego4k: Rego in the JVM",
        "rego4k is Kotlin-native Rego as a hackable toolkit: the engine, the builtins, the bundles, the servers and the debugger are separate modules and interfaces, with the same results as OPA.",
    ) {
        main {
            hero()
            tour()
            proof()
            start()
        }
    }

    private fun FlowContent.hero() = section("wrap hero") {
        attributes["aria-labelledby"] = "hero-title"
        div {
            h1 {
                id = "hero-title"
                +"Kotlin-native Rego as a "
                mark { +"hackable toolkit" }
            }
            p("lede") {
                a(Layout.OPA) { +"Rego" }
                +" is a small policy-as-code language similar to Datalog "
                +"that is rapidly becoming the industry standard."
            }
            p("lede") {
                +"The options for a JVM application to run "
                a(Layout.OPA) { +"Rego" }
                +" are via a sidecar, a remote server, or wasm in "
                a("https://www.graalvm.org/webassembly/") { +"GraalWasm" }
                +"."
                +" All of those options add complexity to your application."
            }
            p("lede") {
                +"rego4k is a "
                strong { +"Kotlin library" }
                +" ("
                a("/guides/java/") { +"callable from Java" }
                +") that compiles and evaluates Rego inside your JVM process, with the "
                strong { +"same results as OPA" }
                +"."
            }
            p("lede") {
                +"A toolkit around the core library allows you to do things in your "
                +"JVM app that wouldn't be possible with the OPA binary or WASM, "
                +"like hosting a browser-based Rego debugger, or rewriting Rego "
                +"dynamically."
            }
            div("actions") {
                a("#start", classes = "btn btn-primary") { +"Add rego4k to your application" }
                a(
                    Layout.DEMO,
                    classes = "btn btn-secondary"
                ) { DemoLinks.newTab(attributes); +"Debug a policy in the demo" }
            }
        }
        nav("tour-index") {
            attributes["aria-label"] = "The tour"
            p("muted") { +"More than just parity with OPA" }
            ol {
                for ((id, label) in stops) li { a("#$id") { +label } }
            }
            p("more") { a("/why/") { +"…and more" } }
        }
    }

    private fun FlowContent.tour() = section("wrap") {
        id = "tour"
        attributes["aria-labelledby"] = "tour-title"
        div("tour-head") {
            h2 { id = "tour-title"; +"Why use rego4k instead of OPA in JVM applications?" }
        }
        band(
            "surface",
            "band band-split flip",
            { +"Fewer dependencies = less CVE noise" }) {
            // A `div` around each `dt` and `dd` is valid HTML, but kotlinx.html has no `dt` in a `div`. The stream of the
            // page writes each element where the code calls it, so the `dt` of the list goes into the open `div`.
            dl("ledger band-example") ledger@{
                div("rego4k") {
                    this@ledger.dt { +"rego4k-core" }
                    this@ledger.dd {
                        span("count") { +"about 1070 lines" }; +"of Kotlin in "; a("https://github.com/fork-handles/forkhandles/tree/trunk/parser4k") { +"parser4k" }; +" and "; a(
                        "https://github.com/fork-handles/forkhandles/tree/trunk/tuples4k"
                    ) { +"tuples4k" }; +", its only dependencies."
                    }
                }
                div {
                    this@ledger.dt { +"opa 1.23.0" }
                    this@ledger.dd { span("count") { +"84 Go modules" }; +"in the binary, for example gRPC, Protocol Buffers, about 30 OpenTelemetry modules and Prometheus." }
                }
            }
        }
        band("ast", "band band-split", { +"Write your own Rego static analysis/transformation tools in Kotlin" }) {
            div("band-example") {
                unsafe { +someIn.html("policy.rego", "line 6") }
                unsafe { +ast.html("rego4k.ast", "the parsed expression, shortened") }
            }
        }
        band(
            "shaking",
            "band band-split flip band-surface",
            { +"Tree shaking: smaller bundles to audit that only version for real changes" }) {
            div("band-example") {
                unsafe { +shake.html("Deploy.kt", "rego4k-bundles-core") }
                div("shake-files") {
                    attributes["data-signals:shaken"] = "false"
                    attributes["data-class:shaken"] = "\$shaken"
                    div("switch") {
                        attributes["role"] = "group"
                        attributes["aria-label"] = "The files before or after the shake"
                        shakeButton("Before", "!\$shaken", pressed = true, click = "\$shaken = false")
                        shakeButton(
                            "After the shake for authz/allow",
                            "\$shaken",
                            pressed = false,
                            click = "\$shaken = true"
                        )
                    }
                    unsafe { +beforePolicy.html("authz/policy.rego", "the service's policy", shorter = afterPolicy) }
                    unsafe { +beforeRoles.html("lib/roles.rego", "shared by each service", shorter = afterRoles) }
                }
            }
        }
        band("signed", "band band-split", {
            +"Signed "
            a("https://in-toto.io") { +"in-toto" }
            +" attestations for "
            a("https://slsa.dev") { +"SLSA" }
        }) {
            ol("steps band-example") {
                li { span { +"Your app runs a Rego policy to make a "; strong { +"decision" }; +" about a provided input" } }
                li {
                    span {
                        +"rego4k "
                        strong { +"records" }
                        +" everything the decision depended on: input, data, policy, time, etc."
                    }
                }
                li {
                    span {
                        +"rego4k builds an "
                        strong { +"attestation" }
                        +" including the policy's "; strong { +"output" };
                        +" and the "; strong { +"hash" }; +" or value of every contributing fact"
                    }
                }
                li { span { +"Your app "; strong { +"signs" }; +" the attestation with its private key, in the in-toto format that SLSA tools already read." } }
                li { span { +"Anyone who trusts your key can "; strong { +"verify" }; +" the decision later, with rego4k's verifier or with cosign." } }
            }
        }
        band(
            "debugger",
            "band band-wide",
            { +"Host a step-through, time-travelling Rego debugger inside your site" },
            wide = true
        ) {
            figure("screenshot band-example") {
                button(classes = "zoom-in") {
                    attributes["type"] = "button"
                    attributes["aria-label"] = "Enlarge the screenshot"
                    attributes["data-on:click"] = "document.getElementById('debugger-zoom').showModal()"
                    debuggerImages()
                }
                // A click closes it, and so does Escape, as in each modal dialog.
                dialog("zoom") {
                    id = "debugger-zoom"
                    attributes["aria-label"] = "The screenshot of the debugger"
                    attributes["data-on:click"] = "el.close()"
                    button(classes = "btn btn-secondary") { attributes["type"] = "button"; +"Close" }
                    debuggerImages()
                }
            }
        }
        band("deterministic", "band band-narrow", { +"Policy as a pure function" }) {
            div("band-example") {
                div("table-wrap") { kindsTable() }
                unsafe { +pure.html("Audit.kt", "rego4k-builtins-stdlib-provided") }
            }
        }
        band("parts", "band band-split flip", { +"Hackable, composable, pluggable" }) {
            unsafe { +parts.html("ReplaceableParts.kt", "rego4k-core", "band-example") }
        }
        band("http4k", "band band-split", { +"http4k + Datastar integrations to build your own policy server, with bridges into Spring, Ktor, etc." }) {
            unsafe { +http4k.html("AdminApplication.kt", "rego4k-server-core, rego4k-server-debugger", "band-example") }
        }
    }

    /**
     * One band of the tour: the [title] and the prose of `<id>.md`, then the [example]. A [wide] band has the example
     * below the title, at the full width, and then the prose.
     */
    private fun FlowContent.band(
        id: String,
        classes: String,
        title: H3.() -> Unit,
        wide: Boolean = false,
        example: ARTICLE.() -> Unit
    ) = article(classes) {
        this.id = id
        attributes["aria-labelledby"] = "$id-title"
        val text = markdown.html(prose.resolve("$id.md").readText())
        if (wide) {
            h3 { this.id = "$id-title"; title() }
            example()
            div("band-text") { unsafe { +text } }
        } else {
            div("band-text") {
                h3 { this.id = "$id-title"; title() }
                unsafe { +text }
            }
            example()
        }
    }

    /** The screenshot of the debugger: an image for each theme. The page shows the image of its theme. */
    private fun FlowOrInteractiveOrPhrasingContent.debuggerImages() {
        for (scheme in listOf("light", "dark")) img(src = "/images/debugger-$scheme.png", alt = DEBUGGER_ALT, classes = scheme) {
            width = "1400"
            height = "900"
        }
    }

    private fun HtmlBlockTag.kindsTable() = table {
        thead {
            tr {
                th { scope = ThScope.col; +"Kind" }
                th { scope = ThScope.col; +"Its result depends on" }
                th { scope = ThScope.col; +"Examples" }
            }
        }
        tbody {
            kind("Builtin.Pure", "its arguments only", "count", "sprintf", "regex.match")
            kind(
                "Builtin.Provided",
                "its arguments, and a value that the runtime gives and the query records",
                "time.now_ns",
                "time.date",
                "opa.runtime"
            )
            kind("Builtin.Impure", "something outside the query", "rand.intn", "http.send", "uuid.rfc4122")
        }
    }

    private fun kotlinx.html.TBODY.kind(name: String, dependsOn: String, vararg builtins: String) = tr {
        th { scope = ThScope.row; code { +name } }
        td { +dependsOn }
        td {
            builtins.forEachIndexed { i, builtin ->
                if (i > 0) +", "
                code { +builtin }
                if (builtin == "time.date") +" with a zone"
            }
        }
    }

    private fun FlowContent.proof() = section("wrap proof") {
        id = "proof"
        attributes["aria-labelledby"] = "proof-title"
        h2 { id = "proof-title"; +"Correctness: measured against OPA 1.23.0" }
        ul("facts") {
            li { strong { +"2538 of 2538" }; p { +"cases of OPA's v1 conformance suite pass." } }
            // `OpaBuiltinsTest` checks this number.
            li {
                strong { +"196 of 196" }
                p {
                    +"non-deprecated builtins of OPA work in rego4k. (We do not implement 11 deprecated builtins - "
                    code { +"set_diff" }
                    +" etc.)"
                }
            }
            li {
                strong { +"2045 of 2193" }; p {
                +"explanations match "; code { +"opa eval --explain full" }; +" exactly. "; a(
                "/divergences/#the-trace-and-the-explanations"
            ) { +"Each difference is listed and explained" }; +"."
            }
            }
            li { strong { +"3× faster" }; p { +"than native OPA: 2.8 times on average, over 225 cases of OPA's conformance suite." } }
            // The numbers of the soak run of 2026-12-04 (verification/soak/state/report.md of that run).
            li {
                strong { +"30 million" }
                p {
                    +"generated cases compared with OPA. Each commit compares 30,142 cases. Each night runs 50,000 more programs, and "
                    a("https://pitest.org") { +"PIT" }
                    +" mutation tests on a part of the code. "
                    a("/verification/") { +"How we test rego4k" }
                    +"."
                }
            }
            // The lines of `commands.txt` of `modules/cli/opa`. The docs list the lines that differ.
            li {
                strong { +"234 of 244" }
                p {
                    +"command lines give the same output and exit code with "
                    code { +"rego4k" }
                    +" as with "
                    code { +"opa" }
                    +". "
                    a("/docs/cli/#the-command-lines-that-differ") { +"See the other 10" }
                    +"."
                }
            }
        }
    }

    private fun FlowContent.start() = section("wrap start") {
        id = "start"
        attributes["aria-labelledby"] = "start-title"
        h2 { id = "start-title"; +"Adopting rego4k" }
        // The state of the release is in one place, `release.md`. Change it when the first release is on Maven Central.
        div("muted") { unsafe { +markdown.html(prose.resolve("release.md").readText()) } }
        div("start-grid") {
            ol("paths") {
                path(
                    "Use the library in an existing application",
                    listOf("rego4k-core", "rego4k-builtins-stdlib-pure"),
                    "/guides/library/",
                    "Read the guide for the library"
                ) {
                    p {
                        +"If your service is currently calling an OPA sidecar, evaluate the same policies in-process. Use "
                        chip("rego4k-http4k-json")
                        +" to convert JSON from a request, using any popular JSON library."
                    }
                }
                path(
                    "Build a custom decision server",
                    listOf("rego4k-server-core", "rego4k-server-policies"),
                    "/guides/server/",
                    "Read the guide for the server"
                ) {
                    p { +"If other services call OPA's REST API, serve the same API from your own http4k application." }
                    p { +"Add any additional rego4k module you need, such as signed decisions, or the debugger." }
                    p { +"Modify the Rego runtime environment as you wish: add your own builtins, logging, auditing, RBAC, etc." }
                    p { +"Build your own HTTP APIs and frontends, using components provided by rego4k where we can help." }
                }
                path(
                    "Test your Rego with JUnit",
                    listOf("rego4k-testing-junit"),
                    "/guides/junit/",
                    "Read the guide for tests"
                ) {
                    p {
                        +"Running "
                        code { +"opa test" }
                        +" on a JVM codebase requires two tools. Instead, you can use rego4k to run your policies via JUnit, "
                        +"so Gradle and the IDE show policy tests right next to your other tests."
                    }
                }
                path("Try the debugger", emptyList(), Layout.DEMO, "Open demo.rego4k.dev") {
                    p { +"To see a policy run first, step through the policies of the demo bundles in your browser." }
                }
            }
            div {
                unsafe { +buildFile.html("build.gradle.kts", "the library path") }
                unsafe { +authz.html("Authz.kt", "rego4k-core, rego4k-http4k-json") }
            }
        }
    }

    private fun kotlinx.html.OL.path(
        title: String,
        modules: List<String>,
        href: String,
        link: String,
        text: kotlinx.html.LI.() -> Unit
    ) = li {
        h3 { +title }
        text()
        if (modules.isNotEmpty()) ul("chips") { for (module in modules) li { chip(module) } }
        a(
            href,
            classes = "cta-link"
        ) {
            if (href.startsWith(Layout.DEMO)) DemoLinks.newTab(attributes); span {
            attributes["aria-hidden"] = "true"; +"→"
        }; +link
        }
    }

    /** A button of the switch of the shaken files. It is pressed while the Datastar expression [isPressed] is true. */
    private fun FlowContent.shakeButton(label: String, isPressed: String, pressed: Boolean, click: String) = button {
        attributes["type"] = "button"
        attributes["aria-pressed"] = pressed.toString()
        attributes["data-attr:aria-pressed"] = "String($isPressed)"
        attributes["data-on:click"] = click
        +label
    }

    /** The name of the module [artifactId] as a chip: a link to its section of the docs. */
    private fun FlowOrInteractiveOrPhrasingContent.chip(artifactId: String) =
        a(Contents.module(artifactId), classes = "chip") { +artifactId }

    private companion object {
        /** The text of the screenshot of the debugger, in the light and in the dark theme. */
        const val DEBUGGER_ALT =
            "The debugger of the demo paused at a breakpoint on line 12 of approval.rego, not money.within_limit(...), for an order of 2500 over the limit. The code view marks the line, and the Input panel marks the part of the input that the line reads."

        /** The stops of the tour: the id of each band, and its name in the tour index. */
        val stops = listOf(
            "surface" to "Fewer CVE alerts in your image",
            "ast" to "The AST as Kotlin data",
            "shaking" to "Tree shaking",
            "signed" to "Signed in-toto statements for SLSA",
            "debugger" to "Host a step-through, time-travelling Rego debugger inside your site",
            "deterministic" to "Reproducible decisions, by choice",
            "parts" to "Hackable, composable, pluggable",
            "http4k" to "http4k + Datastar integrations to build your own policy server, with bridges into Spring, Ktor, etc.",
        )
    }
}
