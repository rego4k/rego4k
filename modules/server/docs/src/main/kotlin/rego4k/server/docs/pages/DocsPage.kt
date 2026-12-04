package rego4k.server.docs.pages

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.code
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.h4
import kotlinx.html.html
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.encodings.JsonWriter
import rego4k.server.styles.Tokens
import rego4k.server.docs.descriptions.Description
import rego4k.server.docs.descriptions.MediaType
import rego4k.server.docs.descriptions.Operation
import rego4k.server.docs.descriptions.Schema

/**
 * The HTML document of the [descriptions] in the [frame], with the design [tokens]. The page is at [pagePath] on the server. Its links to the JSON
 * of each description are relative, so that the page also works below a `Mount`. The page has no JavaScript.
 */
internal fun docsPage(pagePath: String, descriptions: List<Description>, frame: DocsFrame, tokens: Tokens): String =
    "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        frame.page(this, DocsElements({ unsafe { +tokens.head }; style { unsafe { +DOCS_STYLESHEET } } }, { content(pagePath, descriptions) }))
    }

/** Each description: its title, the link to its JSON, the list of its operations, and each operation. */
private fun FlowContent.content(pagePath: String, descriptions: List<Description>) {
    div("api-docs") {
        descriptions.forEachIndexed { d, description ->
            section("description") {
                h2 { +description.title; span("version") { +" version ${description.version}" } }
                p { +description.summary }
                p("json") { +"The JSON of this description: "; a(relative(pagePath, description.path)) { +description.path } }
                ul("operations") {
                    description.operations.forEachIndexed { o, operation ->
                        li { a("#d$d-o$o") { signature(operation) }; +" ${operation.summary}" }
                    }
                }
                description.operations.forEachIndexed { o, operation -> operation(operation, "d$d-o$o") }
            }
        }
    }
}

/** The operation with the element [id]: its summary, its description, its parameters, its request bodies and its responses. */
private fun FlowContent.operation(operation: Operation, id: String) {
    section("operation") {
        this.id = id
        h3 { signature(operation) }
        p { +operation.summary }
        if (operation.description.isNotEmpty()) p { +operation.description }
        if (operation.parameters.isNotEmpty()) {
            h4 { +"Parameters" }
            table {
                tr { th { +"Name" }; th { +"In" }; th { +"Type" }; th { +"Required" }; th { +"Description" } }
                for (parameter in operation.parameters) tr {
                    td { code { +parameter.name } }
                    td { +parameter.location }
                    td { code { +parameter.schema.text } }
                    td { +(if (parameter.required) "yes" else "no") }
                    td { +parameter.description }
                }
            }
        }
        if (operation.requestBodies.isNotEmpty()) {
            h4 { +"Request body" }
            operation.requestBodies.forEach { body(it) }
        }
        h4 { +"Responses" }
        for (response in operation.responses) div("response") {
            p { span("status") { +response.status }; +" ${response.description}" }
            response.bodies.forEach { body(it) }
        }
    }
}

/** The method and the path of the [operation], for example `POST /v1/data/{path}`. */
private fun FlowContent.signature(operation: Operation) {
    span("method") { +operation.method }
    +" "
    code { +operation.path }
}

/** The content type, the schema and the example of a [body]. */
private fun FlowContent.body(body: MediaType) {
    p { code { +body.contentType }; +" "; code { +body.schema.text } }
    members(body.schema)
    body.example?.let { pre { +JsonWriter.pretty(it, "", "  ", escapeHtml = false) } }
}

/** The properties of the [schema], each with its type and its own properties. */
private fun FlowContent.members(schema: Schema) {
    if (schema.members.isEmpty()) return
    ul("schema") {
        for ((name, member) in schema.members) li {
            code { +name }
            +": "
            code { +member.text }
            members(member)
        }
    }
}

/** The URL of the [path] on the server, relative to the page at [pagePath]. For example `openapi.json` from `/openapi`. */
private fun relative(pagePath: String, path: String): String = "../".repeat(pagePath.count { it == '/' } - 1) + path.removePrefix("/")

/**
 * The styles of the page. Each rule starts with `.api-docs`, so that the styles do not change the frame. Its colours,
 * fonts and radius come from the design tokens (see `Tokens`).
 */
val DOCS_STYLESHEET = """
    .api-docs { max-width: 1100px; margin: 0 auto; padding: 8px 24px 40px; font: 15px/1.5 var(--sans); color: var(--text); }
    .api-docs code, .api-docs pre { font: 13px/1.45 var(--mono); }
    .api-docs pre { background: var(--panel); border: 1px solid var(--border); border-radius: var(--radius); padding: 8px 12px; overflow: auto; max-height: 320px; }
    .api-docs .version { color: var(--muted); font-weight: normal; font-size: 15px; }
    .api-docs .operations { list-style: none; padding: 0; }
    .api-docs .operation { border-top: 1px solid var(--border); margin-top: 24px; }
    .api-docs .method { display: inline-block; min-width: 56px; font-weight: 600; font-size: 13px; }
    .api-docs .status { font-weight: 600; }
    .api-docs table { display: block; overflow-x: auto; border-collapse: collapse; }
    .api-docs th, .api-docs td { text-align: left; vertical-align: top; padding: 4px 12px 4px 0; border-bottom: 1px solid var(--border); }
    .api-docs .schema { margin: 0; }
""".trimIndent()
