package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.ul
import rego4k.debugger.colours.jsonSpans
import rego4k.debugger.components.DefaultComponents
import rego4k.debugger.components.spans
import rego4k.debugger.models.Action
import rego4k.debugger.models.Explorer
import rego4k.debugger.pages.codeView
import rego4k.debugger.pages.explorerRows
import rego4k.debugger.signals.SourceFile
import rego4k.optins.Rego4kVolatile

// The HTML of the pages of the policies. A button sends a Datastar `@post`, and the response replaces an element of the
// page that has the same id.

/** The page with the list of the [policies]. A click on a policy opens its page. */
internal fun policyList(policies: List<DemoPolicy>): String = document("Policies", "page") {
    h1 { +"Policies" }
    p {
        +"The demo server hosts these bundles. Each bundle has example inputs. Open a policy to see its files, "
        +"ask the decision server for its decision, or step through it in the debugger."
    }
    ul("policies") {
        id = "policies"
        for (policy in policies) {
            li {
                a(policy.path) { +policy.metadata.title }
                p { +policy.metadata.description }
                p("facts") { +"Bundle "; code { +policy.name }; +", decision "; code { +policy.metadata.query } }
            }
        }
    }
}

/** The page of the [policy], with the [example] chosen. */
internal fun policyPage(policy: DemoPolicy, example: SourceFile): String = document(policy.metadata.title, "page") {
    h1 {
        id = "title"
        +policy.metadata.title
    }
    p { +policy.metadata.description }
    p("facts") {
        +"Bundle "; code { +policy.name }
        policy.revision?.let { +", revision "; code { +it } }
        +", decision "; code { +policy.metadata.query }
    }
    h2 { +"Examples" }
    example(policy, example)
    h2 { +"Files" }
    p("actions") {
        a(policy.shakingUrl, classes = "button") {
            id = "open-shaking"
            +"Show tree shaking for the decision"
        }
    }
    files(policy, policy.firstModule)
}

/**
 * The element `files`: the explorer of the debugger with the files of the [policy], and the [file] in the code view of
 * the debugger. Both are read-only: the folders stay open, and the lines have no breakpoints. A click on a file shows it.
 */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.files(policy: DemoPolicy, file: SourceFile) {
    section {
        id = "files"
        val rows = explorerRows(policy.files, policy.files.indexOf(file), emptySet(), emptySet(), { Action(policy.filePath(policy.files[it])) }) { null }
        with(COMPONENTS) {
            nav("explorer") { explorer(Explorer(rows, null, null)) }
            code(codeView(file, null, emptySet(), emptySet()) { null })
        }
    }
}

/** The components of the debugger that show the files, the examples and the input. */
internal val COMPONENTS = DefaultComponents()

/**
 * The element `example`: the buttons of the examples of the [policy], with the [example] chosen, its input, and links
 * that open the page of the decisions and the debugger with it.
 */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.example(policy: DemoPolicy, example: SourceFile) {
    section {
        id = "example"
        ul("examples") {
            for (each in policy.examples) {
                li {
                    button(classes = if (each == example) "chosen" else null) {
                        id = "example-${each.exampleName}"
                        attributes["data-on:click"] = "@post('${policy.path}/examples/${each.exampleName}')"
                        +each.exampleName
                    }
                }
            }
        }
        h3 { +"Input: ${example.exampleName}" }
        pre {
            id = "input"
            spans(jsonSpans(example.text))
        }
        p("actions") {
            a(policy.decisionsUrl(example), classes = "button") {
                id = "decide"
                +"Ask the decision server"
            }
            a(policy.debuggerUrl(example), classes = "button") {
                id = "open-debugger"
                +"Open in the debugger"
            }
        }
    }
}
