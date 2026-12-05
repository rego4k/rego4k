package rego4k.demo.pages

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.textArea
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.li
import kotlinx.html.unsafe
import rego4k.debugger.components.bind
import rego4k.debugger.components.on
import rego4k.debugger.components.textEditor
import rego4k.debugger.inputs.descriptionHtml
import rego4k.debugger.models.Action
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Explorer
import rego4k.debugger.models.Field
import rego4k.debugger.models.Key
import rego4k.debugger.pages.explorerRows
import rego4k.debugger.signals.SourceFile
import rego4k.optins.Rego4kVolatile
import rego4k.signing.verifier.inclusions.Inclusion

// The page of the decisions of a policy: an IDE in the layout of the debugger. The input is in the Datastar signal
// `input`, so the page has no state on the server. Each action sends the signal, and the response patches the page.

/**
 * The page of the decisions of the [policy] with the [input] of the [example], or of no example, and a choice of the
 * [bundles]. The element `main`
 * holds the signal `input`, around the element `decisions` that the actions patch, the signal `envelope` of the signed
 * decision, the signal `signedInput` of the field of the signed input, the switch `pure`, and the choice `values`. If the decision server
 * accepts a [signedInput], the page has the field.
 */
internal fun decisionPage(policy: DemoPolicy, bundles: List<String>, example: SourceFile?, input: EditorText, signedInput: Boolean): String = document("Decisions: ${policy.metadata.title}", "window decisions", listOf(DocsLinks.DECISIONS), indexed = false) {
    attributes["data-signals"] = inputSignal(input.text).removeSuffix("}") + "," + envelopeSignal("").removePrefix("{").removeSuffix("}") + ""","$SIGNED_INPUT": "","$PURE": false,"$VALUES": ""}"""
    decisions(policy, bundles, example, input, emptyList(), null, signedInput)
}

/**
 * The element `decisions`, an IDE in three columns:
 * - a choice of the [bundles] (see [bundleChoice]), the examples of the [policy] in the explorer of the debugger (a
 *   click copies an example into the input), with the chosen [example] focused, the paths of the decision, and a link
 *   that opens the debugger with the input. If the bundle is writable, a form saves the input as a new example, with
 *   the [status] of the last save;
 * - the description of the chosen [example] (see [exampleDescription]), the [input] in the JSON editor of the
 *   debugger, the field of the signed input if the server accepts a [signedInput] (see [signedInputField]), the choice
 *   of the values of the signed decision (see [valuesChoice]), and the button that asks for the decision;
 * - the [calls] of the decision (see [decision]).
 */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.decisions(policy: DemoPolicy, bundles: List<String>, example: SourceFile?, input: EditorText, calls: List<Decisions.Call>, status: String?, signedInput: Boolean) {
    div("ide") {
        id = "decisions"
        nav("explorer") {
            h1 {
                id = "title"
                a(policy.path) { +policy.metadata.title }
            }
            bundleChoice(policy, bundles)
            h2 { +"Examples" }
            val examples = policy.examples
            with(COMPONENTS) { explorer(Explorer(explorerRows(examples, examples.indexOf(example), emptySet(), emptySet(), { Action(policy.examplePath(examples[it])) }) { null })) }
            if (policy.writable) newExample(policy, status)
            h2 { +"Decision" }
            p { code { +policy.dataPath } }
            p { code { +policy.signedPath } }
            debuggerLink(policy, input.text)
        }
        section("input") {
            example?.let { exampleDescription(policy, it) }
            h2 { +"Input (JSON)" }
            textEditor(COMPONENTS, input)
            if (signedInput) signedInputField()
            valuesChoice()
            p("actions") {
                button(classes = "decide") {
                    id = "decide"
                    title = "Ask the decision server (${DECIDE_KEY.label})"
                    on(Action(policy.decisionsPath, DECIDE_KEY))
                    +"Decide"
                }
                span("hint key-hint") { +DECIDE_KEY.label }
                label("switch") {
                    title = "Also evaluate the decision with Rego(..., pure = true): only the pure and the provided builtins"
                    input(InputType.checkBox) {
                        id = "pure"
                        attributes["data-bind"] = PURE
                    }
                    +" Only pure builtins"
                }
            }
        }
        decision(policy, input, calls, null)
    }
}

/**
 * The element `example-description`: the name of the [example] of the [policy], and its Markdown description as HTML
 * (see [descriptionHtml]). The HTML escapes each HTML tag of the Markdown, and it keeps only safe links. If the example
 * has no description, the element shows only the name.
 */
@OptIn(Rego4kVolatile::class)
private fun FlowContent.exampleDescription(policy: DemoPolicy, example: SourceFile) {
    div("example-description") {
        id = "example-description"
        h2 { +"Example: ${example.exampleName}" }
        policy.description(example)?.let { markdown -> div("markdown") { unsafe { +descriptionHtml(markdown) } } }
    }
}

/**
 * The field of the signed input, in the signal [SIGNED_INPUT]: the DSSE envelope with which an upstream signed the
 * input, for example the output of `rego4k sign-input`. The page sends it with the input to the signed decisions, and
 * the signed decision holds it. If the field is empty, the server signs a decision with no signed input.
 */
private fun FlowContent.signedInputField() {
    h2 {
        label {
            htmlFor = "signed-input"
            +"Signed input (DSSE envelope, optional)"
        }
    }
    textArea(classes = "signed-input") {
        id = "signed-input"
        rows = "4"
        placeholder = "The envelope of rego4k sign-input, for the input above and the entrypoint of the decision"
        attributes["data-bind"] = SIGNED_INPUT
    }
}

/**
 * The choice of the values of the signed decision, in the signal [VALUES]: the hashes only, or the values of the items of
 * [DEMO_INCLUSIONS] too. A note says why the demo never includes the data.
 */
private fun FlowContent.valuesChoice() {
    val allowed = Inclusion.text(DEMO_INCLUSIONS.allowed)
    div("values-choice") {
        id = "values-choice"
        h2 { +"Signed decision" }
        p("choices") {
            label("switch") {
                input(InputType.radio, name = VALUES) {
                    id = "values-hashes"
                    value = ""
                    attributes["data-bind"] = VALUES
                }
                +" Hashes only"
            }
            label("switch") {
                title = "Ask the server with ?include=$allowed"
                input(InputType.radio, name = VALUES) {
                    id = "values-included"
                    value = allowed
                    attributes["data-bind"] = VALUES
                }
                +" With values: the input and the policy source"
            }
        }
        p("note") {
            id = "values-note"
            +"The demo can include the input, because you sent it, and the policy source, because its pages show each policy to "
            +"every visitor. It does not allow the data. The demo is public, and the data of a real server can hold secrets, for "
            +"example user lists or keys. With dangerouslyAllowDataInAttestations, everyone who can get or read a decision sees all of it."
        }
    }
}

/**
 * The choice of the bundle: a list that opens and closes, with the bundle of the [policy] in its summary, and a link
 * to the page of the decisions of each of the [bundles]. A link opens the bundle with its first example. It goes to
 * `GET /decisions?bundle=<name>`, so the URL of each page names its bundle. The list is HTML, not a `select`, so it
 * needs no script.
 */
private fun FlowContent.bundleChoice(policy: DemoPolicy, bundles: List<String>) {
    details("bundle-choice") {
        id = "bundle-choice"
        summary {
            title = "Choose another bundle"
            +"Bundle "
            code { +policy.name }
        }
        ul {
            for (each in bundles) li {
                a(decisionsOf(each), classes = if (each == policy.name) "chosen" else null) {
                    id = "bundle-$each"
                    +each
                }
            }
        }
    }
}

/**
 * A form that opens the debugger with the files of the [policy], its [query][DemoPolicy.debuggerQuery], and the input
 * of the page: the field `input` of the form has the signal `input`. A form needs no script to build the URL.
 *
 * The field also has the [input] as its value. When a patch replaces the element `decisions`, Datastar copies the
 * value of the new field into the signal. Without the value, the patch makes the input empty.
 */
private fun FlowContent.debuggerLink(policy: DemoPolicy, input: String) {
    form(DEBUGGER, method = FormMethod.get) {
        input(InputType.hidden, name = "bundle") { value = policy.name }
        input(InputType.hidden, name = "query") { value = policy.debuggerQuery }
        input(InputType.hidden, name = Field.INPUT.signal) {
            value = input
            bind(Field.INPUT)
        }
        button(type = ButtonType.submit, classes = "button") {
            id = "open-debugger"
            +"Open in the debugger"
        }
    }
}

/**
 * The field and the button that save the input as a new example of the [policy], `examples/<name>.json`, with the
 * [status] of the last save. The name is in the signal [NEW_EXAMPLE].
 */
private fun FlowContent.newExample(policy: DemoPolicy, status: String?) {
    div("new-example") {
        attributes["data-signals"] = """{"$NEW_EXAMPLE": ""}"""
        input {
            id = "new-example"
            placeholder = "name of a new example"
            attributes["data-bind"] = NEW_EXAMPLE
        }
        button {
            id = "save-example"
            title = "Save the input as a new example"
            on(Action(policy.newExamplePath))
            +"Save as example"
        }
    }
    status?.let { p("status") { id = "example-status"; +it } }
}

/** The signal of the name of a new example on the page of the decisions. */
internal const val NEW_EXAMPLE = "newExample"

/** The key that asks for the decision, as the key that starts a replay in the debugger. */
internal val DECIDE_KEY = Key("Enter", ctrl = true)
