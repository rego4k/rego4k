package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.spellCheck
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.td
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.tr
import kotlinx.html.unsafe
import rego4k.debugger.models.Bindings
import rego4k.debugger.models.Catalog
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Editors
import rego4k.debugger.models.Explorer
import rego4k.debugger.models.FileRow
import rego4k.debugger.models.FolderRow
import rego4k.debugger.models.Field
import rego4k.debugger.models.InputPanel
import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.Messages
import rego4k.debugger.models.StepPanel
import rego4k.debugger.models.Toolbar
import rego4k.debugger.models.Trace
import rego4k.optins.Rego4kVolatile

/**
 * The look of the debugger: a header with the query and the buttons, the sources on the left, and the panels on the
 * right. The stylesheets `sources.css` and `debugger.css` are next to this file. They have a light and a dark theme. Each method is open, so
 * that a subclass can change one part.
 *
 * The elements have fixed ids, for example `status`, `code`, `bindings` and `input-tree`, so that a test can find them.
 */
open class DefaultComponents : DebuggerComponents {
    /** The styles of the sources (see [sourceStyles]), then the stylesheet of the debugger, in `style` elements. */
    override fun HEAD.styles() {
        sourceStyles()
        style { unsafe { +STYLESHEET } }
    }

    override fun FlowContent.layout(parts: Parts) = with(parts) {
        header {
            h1 { +"rego4k debugger" }
            toolbar()
        }
        messages()
        // While the page edits, the page is an IDE: the explorer and the editors use all the space.
        main(if (replaying) "ide replaying" else "ide editing") {
            nav("explorer") {
                catalog()
                explorer()
            }
            // In a replay, the trace stays in view below the code, and the panels of the step scroll in their column.
            section("sources") {
                source()
                if (replaying) {
                    div("panel trace-panel") {
                        h2 { +"Trace" }
                        trace()
                    }
                }
            }
            if (replaying) {
                section("panels") {
                    id = "panels"
                    panel("Step") { step() }
                    panel("Bindings") { bindings() }
                    div("panel") { input() }
                    panel("Output document") { output() }
                    panel("Data") { data() }
                    panel("Result") { result() }
                }
            }
        }
    }

    override fun FlowContent.toolbar(toolbar: Toolbar) {
        div("query") {
            span("label") { +"Query" }
            // A run cannot change its query, so a run shows the query as text, not as an editor.
            if (toolbar.query.readOnly) div("query-text") { id = "query-text"; spans(toolbar.query.spans) }
            else textEditor(this@DefaultComponents, toolbar.query)
        }
        div("controls") {
            for (command in toolbar.buttons) {
                button(classes = command.id) {
                    id = command.id
                    title = command.title
                    disabled = !command.enabled
                    on(command.action)
                    +command.label
                }
            }
        }
    }

    override fun FlowContent.messages(messages: Messages) {
        div(if (messages.error) "status error" else "status") {
            id = "status"
            +messages.status
        }
        for (note in messages.notes) div("status note") { +note }
    }

    override fun FlowContent.catalog(catalog: Catalog) {
        h2 { +"Bundles" }
        ul("bundles") {
            id = "catalog"
            for (bundle in catalog.bundles) {
                li(if (bundle.opened) "bundle opened" else "bundle") {
                    title = "Open the bundle. Hash: ${bundle.hash}"
                    on(bundle.open)
                    span("name") { +bundle.name }
                    bundle.revision?.let { span("revision") { +it } }
                    span("hash") { +bundle.hash.take(12) }
                }
            }
        }
        h2 { +"Files" }
    }

    override fun FlowContent.explorer(explorer: Explorer) {
        div("tree-actions") {
            explorer.add?.let { add -> button { id = "add-module"; title = "Add a module"; on(add); +"+ Module" } }
            explorer.remove?.let { remove -> button { id = "remove-file"; title = "Remove this file"; on(remove); +"− Remove" } }
            explorer.save?.let { save -> button { id = "save"; title = "Save the changed files (Ctrl+S)"; on(save); +"Save" } }
        }
        explorer.readOnly?.let { reason -> div("read-only") { id = "read-only"; +reason } }
        ul("files") {
            id = "explorer"
            for (row in explorer.rows) {
                val classes = when (row) {
                    is FolderRow -> listOfNotNull("folder", "open".takeIf { row.open })
                    is FileRow -> listOfNotNull("file", row.kind.name.lowercase(), "focused".takeIf { row.focused }, "removed".takeIf { row.removed })
                }
                li(classes.joinToString(" ")) {
                    style = "padding-left: calc(8px + ${row.depth}em)"
                    when (row) {
                        is FolderRow -> row.toggle?.let { toggle -> title = if (row.open) "Close the folder" else "Open the folder"; on(toggle) }
                        is FileRow -> {
                            if (row.removed) title = "Removed"
                            on(row.focus)
                        }
                    }
                    +row.name
                }
            }
        }
    }

    override fun FlowContent.editors(editors: Editors) {
        label("name") {
            +"File "
            input { id = "file-name"; spellCheck = false; bind(Field.FILE_NAME) }
        }
        div("module") { textEditor(this@DefaultComponents, editors.file) }
        div("documents") {
            div("examples") {
                id = "examples"
                span("label") { +"Input (JSON)" }
                for (example in editors.examples) button { title = "Use this example input"; on(example.select); +example.name }
                button { id = "format"; title = "Format the JSON of the input and of the file"; on(editors.format); +"Format" }
            }
            textEditor(this@DefaultComponents, editors.input)
        }
    }

    /** The spans in a `pre` (see [spans]). */
    override fun FlowContent.colouredText(text: EditorText) {
        pre {
            spans(text.spans)
            // A text that ends with a newline has one more line, so the coloured text keeps the height of the text.
            +"\n"
        }
    }

    override fun FlowContent.textErrors(text: EditorText) {
        for (error in text.errors) div("text-error") { +error }
    }

    override fun FlowContent.code(code: CodeView) {
        div("code") {
            id = "code"
            for (line in code.lines) {
                val classes = listOfNotNull(
                    "line",
                    "current".takeIf { line.current },
                    "breakpoint".takeIf { line.breakpoint },
                    "skipped".takeIf { line.skipped },
                    "deleted".takeIf { line.deleted },
                    "added".takeIf { line.added },
                )
                div(classes.joinToString(" ")) {
                    if (line.current) scrollIntoView()
                    if (line.skipped) title = "The rule index skips this rule: its conditions cannot hold."
                    if (line.deleted) title = "Deleted"
                    if (line.added) title = "Added"
                    span(if (line.toggle == null) "number" else "number toggle") {
                        line.toggle?.let { toggle -> title = "Toggle a breakpoint"; on(toggle) }
                        // An added line has no row in the first text.
                        +if (line.added) "+" else line.row.toString()
                    }
                    span("text") {
                        spans(line.before)
                        line.marked?.let { span("mark") { spans(it) } }
                        spans(line.after)
                        if (line.before.isEmpty() && line.marked == null) +" "
                    }
                    if (line.skipped) span("note") { +"skipped by the rule index" }
                }
            }
        }
    }

    override fun FlowContent.step(step: StepPanel) {
        div("step") { id = "step"; +step.text }
    }

    override fun FlowContent.bindings(bindings: Bindings) {
        table {
            id = "bindings"
            for (binding in bindings.bindings) {
                tr {
                    if (binding.compiledName != binding.name) title = "The compiler calls it ${binding.compiledName}"
                    td { +binding.name }
                    td { pre("value") { +binding.value } }
                }
            }
        }
        if (bindings.generated || bindings.hidden > 0) {
            button(classes = "generated") {
                id = "generated-vars"
                on(bindings.toggle)
                +if (bindings.generated) "Hide the vars of the compiler" else "Show ${bindings.hidden} vars of the compiler"
            }
        }
    }

    override fun FlowContent.input(input: InputPanel) {
        h2 {
            +"Input "
            span("read") { id = "read"; +input.read }
        }
        tree("input-tree", input.tree)
    }

    override fun FlowContent.output(output: JsonTree) = tree("output-tree", output)

    override fun FlowContent.data(data: JsonTree) = tree("data-tree", data)

    override fun FlowContent.result(result: JsonTree) = tree("result", result)

    override fun FlowContent.trace(trace: Trace) {
        pre("trace") {
            id = "trace"
            title = "A click on a line shows its step"
            scrollToEnd(trace.lines.map { it.text }.hashCode())
            for (line in trace.lines) {
                div(if (line.current) "current" else null) {
                    if (line.current) scrollIntoView()
                    on(line.select)
                    title = line.text
                    +line.text
                }
            }
        }
    }

    /** A panel with a [title] and its [content]. */
    protected fun FlowContent.panel(title: String, content: FlowContent.() -> Unit) {
        div("panel") {
            h2 { +title }
            content()
        }
    }

    /** The JSON [tree] in a box with the [id]. The rows that the last read examined, or that the rules changed, have a color. */
    protected fun FlowContent.tree(id: String, tree: JsonTree) {
        div("tree") {
            this.id = id
            var scrolled = false
            for (row in tree.rows) {
                val classes = listOfNotNull("row", "hit".takeIf { row.hit }, "changed".takeIf { row.changed })
                div(classes.joinToString(" ")) {
                    if ((row.hit || row.changed) && !scrolled) scrollIntoView().also { scrolled = true }
                    +"  ".repeat(row.depth)
                    row.key?.let { span("key") { +it }; +": " }
                    +row.text
                }
            }
        }
    }
}

/**
 * The styles of the sources, in a `style` element: the colours of the page in a light and a dark theme, the classes
 * of the tokens (see [spans]), the [explorer][DefaultComponents.explorer], the [code view][DefaultComponents.code],
 * the editors (see [textEditor]), and the IDE layout: an element with the class `ide` is a grid of columns that fills
 * its box, and each column scrolls in its own box. A host page that shows these parts without the debugger writes
 * these styles in its `head`. The stylesheet is `sources.css`, next to this file.
 */
@Rego4kVolatile fun HEAD.sourceStyles() {
    style { unsafe { +SOURCE_STYLESHEET } }
}

/**
 * The stylesheets of [DefaultComponents]: `sources.css` and `debugger.css`, next to this file. The build copies them to
 * the classes (see `build.gradle.kts`), so that the debugger works in any working directory, also in the jar of an
 * application.
 */
private val SOURCE_STYLESHEET = DefaultComponents::class.java.getResource("sources.css")!!.readText()
private val STYLESHEET = DefaultComponents::class.java.getResource("debugger.css")!!.readText()
