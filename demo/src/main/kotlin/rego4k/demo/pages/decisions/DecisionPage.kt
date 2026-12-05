package rego4k.demo.pages.decisions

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
import rego4k.demo.pages.COMPONENTS
import rego4k.demo.pages.DEBUGGER
import rego4k.demo.pages.DemoPolicy
import rego4k.demo.pages.decisionsOf
import rego4k.demo.pages.document
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str

// The pages of the decisions of a policy: an IDE in the layout of the debugger, for each kind of decision. The input is in
// the Datastar signal `input`, so a page has no state on the server. Each action sends the signals, and the response
// patches the page.

/**
 * The page of the decisions of the [kind] of the [policy], with the [input] of the [example], or of no example, and a
 * choice of the [bundles]. The element `main` holds the signals of the page (see [signals]), around the element
 * `decisions` that the actions patch. If the decision server accepts a [signedInput], the page of the signed decisions
 * has a field for it.
 */
internal fun decisionPage(kind: DecisionKind, policy: DemoPolicy, bundles: List<String>, example: SourceFile?, input: EditorText, signedInput: Boolean): String = document("${kind.label} decisions: ${policy.metadata.title}", "window decisions", listOf(kind.docs), indexed = false) {
    attributes["data-signals"] = signals(kind, input.text)
    decisions(kind, policy, bundles, example, input, null, signedInput)
}

/**
 * The JSON of the signals of the page of the decisions of the [kind], with the text of the [input]: the switch [PURE] of
 * the unsigned decisions, or the choice [VALUES], the [SIGNED_INPUT] and the [ENVELOPE] of the signed decisions.
 */
private fun signals(kind: DecisionKind, input: String): String {
    val signals = when (kind) {
        DecisionKind.UNSIGNED -> Obj.of(Field.INPUT.signal to Str(input), PURE to Bool.FALSE)
        DecisionKind.SIGNED -> Obj.of(Field.INPUT.signal to Str(input), VALUES to Str(""), SIGNED_INPUT to Str(""), ENVELOPE to Str(""))
    }
    return JsonWriter.write(signals, escapeHtml = false).toString()
}

/**
 * The element `decisions`, an IDE in three columns:
 * - a choice of the [kind] (see [kindChoice]) and of the [bundles] (see [bundleChoice]), the examples of the [policy] in
 *   the explorer of the debugger (a click copies an example into the input), with the chosen [example] focused, the path
 *   of the decision, and a link that opens the debugger with the input. If the bundle is writable, a form saves the input
 *   as a new example, with the [status] of the last save;
 * - the description of the chosen [example] (see [exampleDescription]), the [input] in the JSON editor of the debugger,
 *   the controls of a signed decision (see [signingControls]), and the button that asks for the decision;
 * - the decision (see [decision]).
 */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.decisions(kind: DecisionKind, policy: DemoPolicy, bundles: List<String>, example: SourceFile?, input: EditorText, status: String?, signedInput: Boolean) {
    div("ide") {
        id = "decisions"
        nav("explorer") {
            kindChoice(kind, policy, example)
            h1 {
                id = "title"
                a(policy.path) { +policy.metadata.title }
            }
            bundleChoice(kind, policy, bundles)
            h2 { +"Examples" }
            val examples = policy.examples
            with(COMPONENTS) { explorer(Explorer(explorerRows(examples, examples.indexOf(example), emptySet(), emptySet(), { Action(policy.examplePath(kind, examples[it])) }) { null })) }
            if (policy.writable) newExample(Action(policy.newExamplePath(kind)), status)
            h2 { +"Decision" }
            p { code { +policy.apiPath(kind) } }
            debuggerLink(policy, input.text)
        }
        section("input") {
            example?.let { exampleDescription(policy, it) }
            h2 { +"Input (JSON)" }
            textEditor(COMPONENTS, input)
            if (kind == DecisionKind.SIGNED) signingControls(signedInput)
            p("actions") {
                button(classes = "decide") {
                    id = "decide"
                    title = "Ask the decision server (${DECIDE_KEY.label})"
                    on(Action(policy.decisionsPath(kind), DECIDE_KEY))
                    +"Decide"
                }
                span("hint key-hint") { +DECIDE_KEY.label }
                if (kind == DecisionKind.UNSIGNED) pureSwitch()
            }
        }
        decision(policy, input, null, null)
    }
}

/** The switch that also evaluates the decision with only the pure and the provided builtins, in the signal [PURE]. */
private fun FlowContent.pureSwitch() {
    label("switch") {
        title = "Also evaluate the decision with Rego(..., pure = true): only the pure and the provided builtins"
        input(InputType.checkBox) {
            id = "pure"
            attributes["data-bind"] = PURE
        }
        +" Only pure builtins"
    }
}

/**
 * The choice of the kind of decision: a link to the page of each kind, with the same [policy] and the same [example]. The
 * link of the [kind] of this page is the current one.
 */
private fun FlowContent.kindChoice(kind: DecisionKind, policy: DemoPolicy, example: SourceFile?) {
    nav("kind-choice") {
        id = "kind-choice"
        attributes["aria-label"] = "The kind of decision"
        for (each in DecisionKind.entries) a(policy.decisionsUrl(each, example)) {
            if (each == kind) attributes["aria-current"] = "page"
            +each.label
        }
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
 * The choice of the bundle: a list that opens and closes, with the bundle of the [policy] in its summary, and a link
 * to the page of the decisions of the [kind] of each of the [bundles]. A link opens the bundle with its first example. It
 * goes to [decisionsOf] the bundle, so the URL of each page names its bundle. The list is HTML, not a `select`, so it
 * needs no script.
 */
private fun FlowContent.bundleChoice(kind: DecisionKind, policy: DemoPolicy, bundles: List<String>) {
    details("bundle-choice") {
        id = "bundle-choice"
        summary {
            title = "Choose another bundle"
            +"Bundle "
            code { +policy.name }
        }
        ul {
            for (each in bundles) li {
                a(decisionsOf(kind, each), classes = if (each == policy.name) "chosen" else null) {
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
 * The field, and the button that [save]s the input as a new example, `examples/<name>.json`, with the [status] of the
 * last save. The name is in the signal [NEW_EXAMPLE].
 */
private fun FlowContent.newExample(save: Action, status: String?) {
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
            on(save)
            +"Save as example"
        }
    }
    status?.let { p("status") { id = "example-status"; +it } }
}

/** The signal of the name of a new example on the page of the decisions. */
internal const val NEW_EXAMPLE = "newExample"

/** The key that asks for the decision, as the key that starts a replay in the debugger. */
internal val DECIDE_KEY = Key("Enter", ctrl = true)

/** The signal of the switch that also evaluates the decision with only the pure and the provided builtins. */
internal const val PURE = "pure"
