package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.spellCheck
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.debugger.models.Bindings
import rego4k.debugger.models.Breakpoints
import rego4k.debugger.models.Catalog
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.CommandButton
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Editors
import rego4k.debugger.models.ExampleDescription
import rego4k.debugger.models.Explorer
import rego4k.debugger.models.FileRow
import rego4k.debugger.models.FolderRow
import rego4k.debugger.models.Field
import rego4k.debugger.models.InputPanel
import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.Messages
import rego4k.debugger.models.StepPanel
import rego4k.debugger.models.Toggle
import rego4k.debugger.models.Toolbar
import rego4k.debugger.models.Trace
import rego4k.debugger.models.ToolsPanel
import rego4k.optins.Rego4kVolatile
import rego4k.server.styles.Tokens

/**
 * The look of the debugger, in the layout of the debuggers of IDEs. The explorer is on the left, with a tab for the
 * bundles and a tab for the files. The query and the step buttons are above the source. In a replay, the sections on
 * the right show the variables, the call stack and the breakpoints. The variables are a tree of the locals, the input,
 * the data, the output document and the result. The stylesheets `sources.css` and `debugger.css` are next to this
 * file. Their colours, fonts and radii are the design [tokens] (see [Tokens]), with a light and a dark theme. Each
 * method is open, so that a subclass can change one part.
 *
 * The elements have fixed ids, for example `status`, `code`, `bindings` and `input-tree`, so that a test can find them.
 */
open class DefaultComponents(private val tokens: Tokens = Tokens.DEFAULT) : DebuggerComponents {
    /** The [tokens] and the styles of the sources (see [sourceStyles]), then the stylesheet of the debugger. */
    override fun HEAD.styles() {
        sourceStyles(tokens)
        style { unsafe { +STYLESHEET } }
    }

    override fun FlowContent.layout(parts: Parts) = with(parts) {
        header {
            h1 { +"rego4k debugger" }
            messages()
        }
        // While the page edits, the page is an IDE: the explorer and the editors use all the space. If the user closes
        // the explorer, the source gets its width.
        main(if (replaying) "ide replaying" else "ide editing") {
            classWhen("explorer-closed", toggles.explorer, open = false)
            // A phone shows the button Debug, or the code and the step buttons, first: the page scrolls to them, and the explorer closes.
            if (replaying) scrollPageIntoView()
            nav("explorer") {
                id = "explorer-panel"
                closeWhenNarrow(toggles.explorer)
                explorerPanel(parts)
            }
            section("sources") {
                div("source-bar") { toolbar() }
                source()
                // A tool runs on the sources of the editors, so the tools show only while the page edits.
                if (!replaying) tools()
            }
            if (replaying) {
                section("panels") {
                    id = "panels"
                    closeWhenNarrow(toggles.explorer)
                    panelSection("Variables", "variables", toggles.variables) {
                        bindings()
                        input()
                        data()
                        output()
                        result()
                    }
                    panelSection("Call stack", "call-stack", toggles.callStack, { step() }) { trace() }
                    panelSection("Breakpoints", "breakpoint-list", toggles.breakpoints) { breakpoints() }
                }
            }
        }
    }

    /**
     * The panel on the left of the [parts]: the tabs **Bundles** and **Files** if the debugger has a catalog, else only
     * the files, and a button that closes the panel and opens it again.
     */
    protected fun FlowContent.explorerPanel(parts: Parts) = with(parts) {
        div("panel-bar") {
            div("tabs") {
                shownWhen(toggles.explorer)
                if (catalogued) {
                    button(classes = "tab") {
                        id = "tab-bundles"
                        title = "Choose a bundle"
                        choose(toggles.bundles, open = true)
                        classWhen("chosen", toggles.bundles)
                        +"Bundles"
                    }
                    button(classes = "tab") {
                        id = "tab-files"
                        title = "Choose a file of the bundle"
                        choose(toggles.bundles, open = false)
                        classWhen("chosen", toggles.bundles, open = false)
                        +"Files"
                    }
                } else {
                    span("tab chosen") { +"Files" }
                }
            }
            button(classes = "collapse") {
                id = "toggle-explorer"
                title = "Close or open the panel of the files"
                toggle(toggles.explorer)
                unsafe { +icon("""<path d="M10 3 5 8l5 5"/>""") }
            }
        }
        div("panel-body") {
            shownWhen(toggles.explorer)
            if (catalogued) {
                div("tab-page") { id = "bundles-tab"; shownWhen(toggles.bundles); catalog() }
                div("tab-page") { id = "files-tab"; shownWhen(toggles.bundles, open = false); explorer() }
            } else {
                explorer()
            }
        }
    }

    /**
     * A section of the panels of a replay with a [title] and its [content], that the [toggle] opens and closes. Its
     * title has the id `<id>-section`. The [header] comes after the title, for example the current step.
     */
    protected fun FlowContent.panelSection(title: String, id: String, toggle: Toggle, header: FlowContent.() -> Unit = {}, content: FlowContent.() -> Unit) {
        div("panel-section") {
            classWhen("open", toggle)
            div("section-title") {
                this.id = "$id-section"
                this.title = "Close or open the section"
                toggle(toggle)
                span("name") { +title }
                header()
            }
            div("section-body") {
                shownWhen(toggle)
                content()
            }
        }
    }

    /** The button **Debug** (`start`) comes before the query, and the buttons of a replay come after it. */
    override fun FlowContent.toolbar(toolbar: Toolbar) {
        val (start, steps) = toolbar.buttons.partition { it.id == "start" }
        div("query") {
            for (command in start) commandButton(command)
            // A run cannot change its query, so a run shows the query as text, not as an editor.
            if (toolbar.query.readOnly) div("query-text") { id = "query-text"; title = "The query"; spans(toolbar.query.spans) }
            else textEditor(this@DefaultComponents, toolbar.query)
            if (toolbar.entrypoints.isNotEmpty()) entrypoints(toolbar)
        }
        if (steps.isNotEmpty()) div("controls") { for (command in steps) commandButton(command) }
    }

    /**
     * The button that opens the list of the entrypoints of the [toolbar], and the list. The example entrypoints of the
     * bundle come first, with the tag `example`. A click on an entrypoint makes it the query.
     */
    protected fun FlowContent.entrypoints(toolbar: Toolbar) {
        div("entrypoints") {
            button(classes = "entrypoints-toggle") {
                id = "entrypoints-toggle"
                title = "Choose an entrypoint as the query"
                toggle(toolbar.choose)
                unsafe { +icon("""<path d="m4 6 4 4 4-4"/>""") }
            }
            ul("entrypoint-list") {
                id = "entrypoint-list"
                shownWhen(toolbar.choose)
                for (entrypoint in toolbar.entrypoints) {
                    li(if (entrypoint.example) "entrypoint example" else "entrypoint") {
                        title = "Make this entrypoint the query"
                        on(entrypoint.select)
                        span("path") { +entrypoint.path }
                        if (entrypoint.example) span("tag") { +"example" }
                    }
                }
            }
        }
    }

    /** The button of the [command], with its icon and its label. */
    protected fun FlowContent.commandButton(command: CommandButton) {
        button(classes = command.id) {
            id = command.id
            title = command.title
            disabled = !command.enabled
            on(command.action)
            ICONS[command.id]?.let { unsafe { +icon(it) } }
            span("label") { +command.label }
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
    }

    override fun FlowContent.explorer(explorer: Explorer) {
        explorer.bundle?.let { bundle -> div("bundle-name") { id = "bundle-name"; title = "The bundle of the files"; +bundle } }
        div("tree-actions") {
            explorer.files?.let { files ->
                input(classes = "path") {
                    id = "path"
                    spellCheck = false
                    placeholder = "lib/policy.rego"
                    title = "The path of a new file, or the new path of the open file"
                    bind(Field.PATH)
                }
                button { id = "add-file"; title = "Add a file at the path"; on(files.add); +"New" }
                files.rename?.let { rename -> button { id = "rename-file"; title = "Give the open file the path"; on(rename); +"Rename" } }
                files.delete?.let { delete -> button { id = "delete-file"; title = "Delete the open file"; on(delete); +"Delete" } }
            }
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
        // The path of the file as a breadcrumb, for example lib / roles / roles.rego. Its parts are not links.
        div("breadcrumb") {
            id = "file-name"
            title = "The path of the file"
            editors.path.split('/').forEachIndexed { i, part ->
                if (i > 0) span("separator") { +"/" }
                span("crumb") { +part }
            }
        }
        // The code and the examples are side by side. A narrow window stacks them.
        div("editor-panes") {
            div("module") {
                editors.description?.let { exampleDescription(it) }
                textEditor(this@DefaultComponents, editors.file)
            }
            div("documents") {
                if (editors.examples.isNotEmpty()) {
                    div("label") { +"Examples" }
                    ul("examples") {
                        id = "examples"
                        for (example in editors.examples) {
                            li(if (example.selected) "example selected" else "example") {
                                title = "Use this example input"
                                on(example.select)
                                +example.name
                            }
                        }
                    }
                    // The description of the example of the input, as HTML from its Markdown. A test rule can have the same input.
                    editors.examples.filter { it.selected }.firstNotNullOfOrNull { it.description }?.let { html ->
                        div("example-description") { id = "example-description"; unsafe { +html } }
                    }
                }
                div("input-bar") {
                    span("label") { +"Input (JSON)" }
                    button { id = "format"; title = "Format the JSON of the input and of the file"; on(editors.format); +"Format" }
                }
                textEditor(this@DefaultComponents, editors.input)
            }
        }
    }

    /**
     * The [description] of an example input above the editor: its Markdown as HTML, and a button that opens it in the
     * editor. While the editor shows the description, a button shows the example input again.
     */
    private fun FlowContent.exampleDescription(description: ExampleDescription) {
        div("file-description") {
            id = "file-description"
            if (description.editing) {
                span("label") { +"The description of the example ${description.example}, in Markdown" }
                button { id = "show-example"; title = "Show the example input with its description"; on(description.action); +"Done" }
            } else {
                description.html?.let { html -> div("example-description") { unsafe { +html } } }
                    ?: span("label") { +"The example ${description.example} has no description." }
                button {
                    id = "edit-description"
                    title = "Edit the description of the example in Markdown"
                    on(description.action)
                    +(if (description.html == null) "Add a description" else "Edit the description")
                }
            }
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
                    if (line.skipped) title = "The rule index skips this rule: its conditions cannot hold."
                    if (line.deleted) title = "Deleted"
                    if (line.added) title = "Added"
                    if (line.current) scrollIntoView()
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
        div("step") { id = "step"; title = step.text; +step.text }
    }

    override fun FlowContent.bindings(bindings: Bindings) {
        scope("Locals", "bindings", bindings.tree) {
            if (bindings.tree.rows.isEmpty()) div("empty") { +"No vars" }
        }
        if (bindings.generated || bindings.hidden > 0) {
            button(classes = "generated") {
                id = "generated-vars"
                on(bindings.toggle)
                +if (bindings.generated) "Hide the vars of the compiler" else "Show ${bindings.hidden} vars of the compiler"
            }
        }
    }

    override fun FlowContent.input(input: InputPanel) = scope("Input", "input-tree", input.tree) {
        if (input.read != "") div("read") { id = "read"; +input.read }
    }

    override fun FlowContent.output(output: JsonTree) = scope("Output document", "output-tree", output) {}

    override fun FlowContent.data(data: JsonTree) = scope("Data", "data-tree", data) {}

    override fun FlowContent.result(result: JsonTree) = scope("Result", "result", result) {
        if (result.rows.isEmpty()) div("empty") { +"The result shows at the end." }
    }

    override fun FlowContent.trace(trace: Trace) {
        // The newest step comes first, as in the call stack of an IDE.
        div("stack") {
            id = "trace"
            for (line in trace.lines.asReversed()) {
                div(if (line.current) "frame current" else "frame") {
                    on(line.select)
                    title = "Show step ${line.step}"
                    if (line.current) scrollIntoView()
                    span("number") { +line.step.toString() }
                    span("operation op-${line.operation.lowercase()}") { +line.operation }
                    span("text") { style = "--depth: ${maxOf(0, line.depth - 1)}"; +line.text }
                    span("location") { +line.location }
                }
            }
        }
    }

    /**
     * The [tools]: a bar with a button for each tool, then the output of the last tool.
     * The output has a summary, the result of each test, or a text in a code view. The elements have fixed ids, for
     * example `tool-test`, `tool-summary`, `tests` and `tool-text`, so that a test can find them.
     */
    override fun FlowContent.tools(tools: ToolsPanel) {
        div("tools") {
            id = "tools"
            div("tool-bar") {
                span("label") { +"Tools" }
                for (tool in tools.buttons) {
                    button(classes = "tool") {
                        id = tool.id
                        title = tool.title
                        on(tool.action)
                        +tool.label
                    }
                }
            }
            val output = tools.output ?: return@div
            div("tool-output") {
                id = "tool-output"
                div(if (output.failed) "tool-summary error" else "tool-summary") {
                    id = "tool-summary"
                    span("tool-name") { +output.label }
                    +" ${output.summary}"
                }
                if (output.tests.isNotEmpty()) {
                    ul("tests") {
                        id = "tests"
                        for (test in output.tests) {
                            li("test ${test.outcome.lowercase()}") {
                                span("outcome") { +test.outcome }
                                span("name") { +test.name }
                                span("location") { +test.location }
                                if (test.message.isNotEmpty()) pre("message") { +test.message }
                            }
                        }
                    }
                }
                if (tools.text.isNotEmpty()) {
                    pre("tool-text") {
                        id = "tool-text"
                        spans(tools.text)
                    }
                }
            }
        }
    }

    override fun FlowContent.breakpoints(breakpoints: Breakpoints) {
        ul("breakpoints") {
            id = "breakpoints"
            for (breakpoint in breakpoints.breakpoints) {
                li("breakpoint") {
                    span("place") {
                        breakpoint.focus?.let { title = "Show the file of the breakpoint"; on(it) }
                        +"${breakpoint.file}:${breakpoint.row}"
                    }
                    button(classes = "remove") { title = "Remove the breakpoint"; on(breakpoint.remove); +"×" }
                }
            }
        }
        if (breakpoints.breakpoints.isEmpty()) div("empty") { +"Click a line number to set a breakpoint." }
    }

    /**
     * A scope of the variables with a [title], for example `Input`: a row that opens and closes the [tree], then the
     * [extra] content and the rows of the tree in a box with the [id]. The row of the title has the id `<id>-scope`.
     */
    protected fun FlowContent.scope(title: String, id: String, tree: JsonTree, extra: FlowContent.() -> Unit) {
        div("scope") {
            classWhen("open", tree.toggle)
            div("scope-title") {
                this.id = "$id-scope"
                toggle(tree.toggle)
                +title
            }
            div("scope-body") {
                shownWhen(tree.toggle)
                extra()
                tree(id, tree)
            }
        }
    }

    /**
     * The rows of the JSON [tree] in a box with the [id]. A click on the row of a collection opens or closes its
     * members. The rows that the last read examined, or that the rules changed, have a colour. The key of a row that
     * the whole query reads is underlined.
     */
    protected fun FlowContent.tree(id: String, tree: JsonTree) {
        div("tree") {
            this.id = id
            var scrolled = false
            for (row in tree.rows) {
                val classes = listOfNotNull("row", "parent".takeIf { row.toggle != null }, "hit".takeIf { row.hit }, "changed".takeIf { row.changed }, "read".takeIf { row.read })
                div(classes.joinToString(" ")) {
                    style = "--depth: ${row.depth}"
                    shownWhen(row.shownBy)
                    row.toggle?.let { toggle(it); classWhen("open", it) }
                    row.title?.let { title = it }
                    if ((row.hit || row.changed) && !scrolled) scrollIntoView().also { scrolled = true }
                    row.key?.let { span("key") { +it }; +": " }
                    span("value") { +row.text }
                }
            }
        }
    }
}

/** An icon of 16 by 16 pixels with the [paths] of an SVG, in the colour of the text. */
private fun icon(paths: String) =
    """<svg class="icon" aria-hidden="true" viewBox="0 0 16 16" width="16" height="16" fill="none" stroke="currentColor" """ +
        """stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">$paths</svg>"""

/** The paths of the icons of the command buttons, by the ids of the buttons. */
private val ICONS = mapOf(
    "start" to """<path d="M4.5 2.5v11l9-5.5z" fill="currentColor"/>""",
    "step_back" to """<path d="M6 3 3 6l3 3"/><path d="M3 6h7a3 3 0 0 1 0 6H7"/>""",
    "step_into" to """<path d="M8 1.5v7"/><path d="m5 5.5 3 3 3-3"/><circle cx="8" cy="13" r="1.4" fill="currentColor"/>""",
    "step_over" to """<path d="M2.5 9a5.5 5.5 0 0 1 10.5-3"/><path d="M13.5 2.5v3.5H10"/><circle cx="8" cy="13" r="1.4" fill="currentColor"/>""",
    "step_out" to """<path d="M8 9.5v-7"/><path d="m5 5.5 3-3 3 3"/><circle cx="8" cy="13" r="1.4" fill="currentColor"/>""",
    "continue" to """<path d="M3 3v10"/><path d="M6.5 3v10l7-5z" fill="currentColor"/>""",
    "edit" to """<path d="M3 13l.8-3.2 7.4-7.4 2.4 2.4-7.4 7.4z"/><path d="M9.8 3.8l2.4 2.4"/>""",
)

/**
 * The design [tokens] (see [Tokens]), then the styles of the sources, in a `style` element: the classes
 * of the tokens (see [spans]), the [explorer][DefaultComponents.explorer], the [code view][DefaultComponents.code],
 * the editors (see [textEditor]), and the IDE layout: an element with the class `ide` is a grid of columns that fills
 * its box, and each column scrolls in its own box. A host page that shows these parts without the debugger writes
 * these styles in its `head`. The stylesheet is `sources.css`, next to this file.
 */
@Rego4kVolatile fun HEAD.sourceStyles(tokens: Tokens = Tokens.DEFAULT) {
    unsafe { +tokens.head }
    style { unsafe { +SOURCE_STYLESHEET } }
}

/**
 * The stylesheets of [DefaultComponents]: `sources.css` and `debugger.css`, next to this file. The build copies them to
 * the classes (see `build.gradle.kts`), so that the debugger works in any working directory, also in the jar of an
 * application.
 */
private val SOURCE_STYLESHEET = DefaultComponents::class.java.getResource("sources.css")!!.readText()
private val STYLESHEET = DefaultComponents::class.java.getResource("debugger.css")!!.readText()
