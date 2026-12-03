package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.details
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.summary
import kotlinx.html.ul
import rego4k.debugger.signals.SourceFile

// The HTML of the pages of the policies. A button sends a Datastar `@post`, and the response replaces an element of the
// page that has the same id.

/** The page with the list of the [policies]. A click on a policy opens its page. */
internal fun policyList(policies: List<DemoPolicy>): String = document("Policies") {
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
internal fun policyPage(policy: DemoPolicy, example: SourceFile): String = document(policy.metadata.title) {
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
    example(policy, example, emptyList())
    h2 { +"Files" }
    section {
        id = "files"
        for (file in policy.files.filter { !it.isExample }) {
            details {
                attributes["open"] = "open"
                summary { +file.name }
                pre { +file.text }
            }
        }
    }
}

/**
 * The element `example`: the buttons of the examples of the [policy], with the [example] chosen, its input, a link that
 * opens the debugger with it, a button that asks for the decision, and the [calls] of that decision.
 */
internal fun FlowContent.example(policy: DemoPolicy, example: SourceFile, calls: List<Decisions.Call>) {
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
            +example.text
        }
        p("actions") {
            button {
                id = "decide"
                attributes["data-on:click"] = "@post('${policy.path}/examples/${example.exampleName}/decision')"
                +"Ask the decision server"
            }
            a(policy.debuggerUrl(example), classes = "button") {
                id = "open-debugger"
                +"Open in the debugger"
            }
        }
        decision(calls)
    }
}
