package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import rego4k.debugger.models.Bindings
import rego4k.debugger.models.Breakpoints
import rego4k.debugger.models.Catalog
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Editors
import rego4k.debugger.models.Explorer
import rego4k.debugger.models.InputPanel
import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.Messages
import rego4k.debugger.models.StepPanel
import rego4k.debugger.models.Toolbar
import rego4k.debugger.models.Trace
import rego4k.debugger.models.ToolsPanel

/**
 * The HTML of each part of the page of the debugger, as kotlinx.html builders. Each part gets a typed model of its
 * part. [DefaultComponents] is the look of the debugger, with its stylesheet. A client can give its own components,
 * for example a subclass of [DefaultComponents] that overrides some parts, to give the debugger its own look.
 *
 * The contract between the components and the server:
 * - The server makes the `html`, the `head` with the Datastar client, and the `body` with the signals. It puts the
 *   [layout] in an element with the id `debugger`. Each response replaces that element. Thus the components cannot
 *   change the ids that the responses patch.
 * - The [layout] places the [Parts]. Each part calls the function of its component with its model.
 * - An element starts an action only with [on], and a text field gets its value only with [bind]. The models give
 *   the actions ([rego4k.debugger.models.Action]) and the fields ([rego4k.debugger.models.Field]). A component cannot
 *   make an action of its own, so each action has a route of the server.
 * - A part that the user opens and closes in the browser, for example a section or a node of a tree, has a
 *   [rego4k.debugger.models.Toggle] of a model. Give it to elements with [toggle], [choose], [shownWhen] and
 *   [classWhen]. The browser changes the state with no request, and a response keeps it.
 * - An editor of Rego or JSON is a [textEditor]. It has the ids that the response to a change of the text patches.
 * - The page has no state of its own: each request sends all the signals, and the server renders all the page again.
 *   Thus a component shows only its model, and the state of its toggles.
 *
 * ```
 * class Plain : DefaultComponents() {
 *     override fun FlowContent.toolbar(toolbar: Toolbar) {
 *         textEditor(this@Plain, toolbar.query)
 *         for (button in toolbar.buttons) button(classes = "plain") { id = button.id; on(button.action); +button.label }
 *     }
 * }
 * Debugger(rego, Plain())
 * ```
 */
interface DebuggerComponents {
    /** The styles of the page in the `head`, after the title and the Datastar client, for example a `style` element. */
    fun HEAD.styles()

    /**
     * Places the [parts] of the page: each function of [Parts] renders its part with these components. The server
     * puts the layout in the element with the id `debugger`.
     */
    fun FlowContent.layout(parts: Parts)

    /** The editor of the query (see [textEditor]) and the command buttons, above the source. */
    fun FlowContent.toolbar(toolbar: Toolbar)

    /** The status line and the notes. */
    fun FlowContent.messages(messages: Messages)

    /** The bundles of the catalog of the application. The page has them only if the debugger has a catalog. */
    fun FlowContent.catalog(catalog: Catalog)

    /** The explorer of the files: the tree of the folders, with the modules and the data files, and in a replay the query. */
    fun FlowContent.explorer(explorer: Explorer)

    /**
     * The editors of the focused file and of the input, before a replay, with the example inputs. Make each editor with
     * [textEditor].
     */
    fun FlowContent.editors(editors: Editors)

    /** The coloured spans of the [text] of an editor, in a `pre`, with the marks of the errors. See [textEditor]. */
    fun FlowContent.colouredText(text: EditorText)

    /** The errors of the [text] of an editor, below the editor. */
    fun FlowContent.textErrors(text: EditorText)

    /** The source of the focused file in a replay, with the line numbers, the breakpoints and the current step. */
    fun FlowContent.code(code: CodeView)

    /** The event of the current step. */
    fun FlowContent.step(step: StepPanel)

    /** The bindings of the current step, as a tree of the vars (the locals). */
    fun FlowContent.bindings(bindings: Bindings)

    /** The input document, with the part that the last read examined. */
    fun FlowContent.input(input: InputPanel)

    /** The output document, with the last value that the rules gave. */
    fun FlowContent.output(output: JsonTree)

    /** The base data, with the part that the last read examined. */
    fun FlowContent.data(data: JsonTree)

    /** The result of the query, at the end of the evaluation. */
    fun FlowContent.result(result: JsonTree)

    /** The last lines of the trace, as a call stack: one row for each step. */
    fun FlowContent.trace(trace: Trace)

    /** The breakpoints, each with its file and row, and a way to remove it. */
    fun FlowContent.breakpoints(breakpoints: Breakpoints)

    /** The buttons of the tools of the debugger, and the output of the last tool (see `rego4k.debugger.tools`). */
    fun FlowContent.tools(tools: ToolsPanel)
}
