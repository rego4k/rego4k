package rego4k.debugger.pages

import rego4k.builtins.contexts.ZoneData
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.WritableCatalog
import rego4k.debugger.catalogs.canSave
import rego4k.debugger.colours.Colours
import rego4k.debugger.colours.jsonSpans
import rego4k.debugger.models.Span
import rego4k.debugger.models.Action
import rego4k.debugger.inputs.descriptionHtml
import rego4k.debugger.inputs.exampleInputs
import rego4k.debugger.models.Bindings
import rego4k.debugger.models.BreakpointRow
import rego4k.debugger.models.Breakpoints
import rego4k.debugger.models.LayoutToggles
import rego4k.debugger.models.Catalog
import rego4k.debugger.models.CatalogRow
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.CommandButton
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Editors
import rego4k.debugger.models.EntrypointOption
import rego4k.debugger.models.Example
import rego4k.debugger.models.ExampleDescription
import rego4k.debugger.models.Explorer
import rego4k.debugger.models.FileActions
import rego4k.debugger.models.FileKind
import rego4k.debugger.models.FileRow
import rego4k.debugger.models.Field
import rego4k.debugger.models.InputPanel
import rego4k.debugger.models.Messages
import rego4k.debugger.models.PageModel
import rego4k.debugger.models.StepPanel
import rego4k.debugger.models.Toolbar
import rego4k.debugger.models.Trace
import rego4k.debugger.models.TraceLine
import rego4k.debugger.models.pathName
import rego4k.debugger.recordings.LastRead
import rego4k.debugger.recordings.Status
import rego4k.debugger.replays.Command
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.signals.prettyJson
import rego4k.encodings.JsonWriter
import rego4k.evaluator.tracers.TraceEvent
import rego4k.sources.reads.Aspect
import rego4k.sources.reads.Read
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.models.ToolButton
import rego4k.debugger.models.ToolsPanel

/**
 * The models of the parts of the page in the [state], with the [colours] of the editors, and the bundles of the
 * [catalog] if the debugger has one, and a button for each of the [tools].
 */
@Rego4kVolatile fun pageModel(state: PageState, colours: Colours, catalog: BundleCatalog?, tools: List<DebuggerTool>): PageModel {
    val replayed = state.replayed
    val snapshot = replayed?.snapshot
    val read = snapshot?.read
    val examined = read?.examined
    val event = snapshot?.event
    val toggles = Toggles(state.signals.open)
    // A step that reads a document or that gives a value of a rule reveals its part in the tree.
    val readNow = examined?.takeIf { event is TraceEvent.Read }
    val changedNow = snapshot?.changed?.takeIf { event is TraceEvent.RuleValue || event is TraceEvent.RuleMember }
    val layout = LayoutToggles(
        explorer = toggles.toggle("explorer", initially = true),
        bundles = toggles.toggle("bundles", initially = catalog != null && state.signals.bundle == ""),
        variables = toggles.toggle("variables", initially = true),
        callStack = toggles.toggle("callStack", initially = true),
        breakpoints = toggles.toggle("breakpoints", initially = true),
    )
    return PageModel(
        toolbar = toolbar(state, colours, catalog, toggles),
        messages = messages(state),
        catalog = catalog?.let { Catalog(it.bundles().map { b -> CatalogRow(b.name, b.revision, b.hash, b.name == state.signals.bundle, Action.bundle(b.name)) }) },
        explorer = explorer(state.signals, catalog),
        editors = state.signals.takeIf { replayed == null }?.let { editors(it, colours) },
        code = replayed?.let { codeView(state) },
        step = StepPanel(event?.let(::stepText) ?: ""),
        bindings = bindings(toggles, snapshot?.bindings.orEmpty(), state.signals.generatedVars),
        input = InputPanel(
            read?.let(::readText) ?: "",
            jsonTree(
                toggles, "input", false, replayed?.input, examined?.path?.takeIf { examined.root == "input" }, null, readNow?.path?.takeIf { readNow.root == "input" },
                read = readBy(replayed?.reads.orEmpty(), "input"),
            ),
        ),
        output = jsonTree(toggles, "output", false, snapshot?.output, null, snapshot?.changed, changedNow),
        data = jsonTree(
            toggles, "data", false, replayed?.data, examined?.path?.takeIf { examined.root == "data" }, null, readNow?.path?.takeIf { readNow.root == "data" },
            read = readBy(replayed?.reads.orEmpty(), "data"),
        ),
        result = if (snapshot?.status == Status.DONE) jsonTree(toggles, "result", true, results(snapshot.results), null, null, emptyList())
        else jsonTree(toggles, "result", true, null, null, null, null),
        trace = Trace(
            snapshot?.trace.orEmpty().mapIndexed { i, traced ->
                val step = snapshot!!.steps - snapshot.trace.size + 1 + i
                val text = stepText(traced)
                TraceLine(
                    step,
                    operation = text.substringBefore(' '),
                    text = text.substringAfter(' '),
                    depth = traced.depth,
                    location = traced.location?.let { "${it.file.ifEmpty { "query" }}:${it.row}" } ?: "",
                    current = snapshot.status == Status.PAUSED && step == snapshot.steps,
                    select = Action.step(step),
                )
            },
        ),
        breakpoints = Breakpoints(
            state.signals.breakpointList.mapIndexed { i, breakpoint ->
                val file = if (breakpoint.file == "") Signals.QUERY else state.signals.files.indexOfFirst { it.name == breakpoint.file }.takeIf { it >= 0 }
                BreakpointRow(breakpoint.file.ifEmpty { "query" }, breakpoint.row, file?.let(Action::focus), Action.removeBreakpoint(i))
            },
        ),
        toggles = layout,
        tools = ToolsPanel(
            tools.map { ToolButton("tool-${it.name}", it.label, it.title, Action.tool(it.name)) },
            state.tool,
            state.tool?.let { if (it.json) jsonSpans(it.text) else listOf(Span(it.text, null, null)) }.orEmpty().filter { it.text.isNotEmpty() },
        ),
        open = toggles.states,
    )
}

private fun toolbar(state: PageState, colours: Colours, catalog: BundleCatalog?, toggles: Toggles): Toolbar {
    val replaying = state.replayed != null
    val paused = state.replayed?.snapshot?.status == Status.PAUSED
    fun button(command: Command, label: String, enabled: Boolean): CommandButton {
        val action = Action.command(command)
        val title = action.key?.let { "$label (${it.label})" } ?: label
        return CommandButton(command.pathName, label, title, action, enabled)
    }
    return Toolbar(
        query = colours.query(state.signals.query, readOnly = replaying),
        // Each mode shows only its own buttons: the edit mode starts a run, and a run steps or goes back to edit.
        buttons = if (!replaying) listOf(button(Command.START, "Debug", enabled = true)) else listOf(
            button(Command.STEP_BACK, "Step back", enabled = state.signals.step > 1),
            button(Command.STEP_INTO, "Step into", enabled = paused),
            button(Command.STEP_OVER, "Step over", enabled = paused),
            button(Command.STEP_OUT, "Step out", enabled = paused),
            button(Command.CONTINUE, "Continue", enabled = paused),
            CommandButton("edit", "Edit", "Edit the files and the input", Action.edit, enabled = true),
        ),
        entrypoints = if (replaying) emptyList() else {
            val examples = catalog.exampleEntrypoints(state.signals.bundle)
            entrypoints(state.signals, catalog).mapIndexed { i, path -> EntrypointOption(path, path in examples, Action.entrypoint(i)) }
        },
        choose = toggles.toggle(ENTRYPOINTS, initially = false),
    )
}

/** The name of the toggle of the list of the entrypoints. A choice of an entrypoint closes it. */
const val ENTRYPOINTS = "entrypoints"

/**
 * The entrypoints that the page offers for its [signals]: first the example entrypoints of its bundle in the [catalog]
 * (see `CatalogBundle.entrypoints`), then the package of each module, in the order of the paths. Each one has the form
 * of `opa build -e`, for example `httpapi/authz/decision`.
 */
@Rego4kVolatile fun entrypoints(signals: Signals, catalog: BundleCatalog?): List<String> =
    (catalog.exampleEntrypoints(signals.bundle) + signals.files.filter { it.isModule }.map { it.folder.joinToString("/") }.filter { it.isNotEmpty() }.sorted()).distinct()

/** The query of the [entrypoint], for example `data.httpapi.authz.decision` for `httpapi/authz/decision`. */
@Rego4kVolatile fun entrypointQuery(entrypoint: String): String = (listOf("data") + entrypoint.split('/').filter { it.isNotEmpty() }).joinToString(".")

/** The example entrypoints of the bundle [name] of this catalog, or none. */
private fun BundleCatalog?.exampleEntrypoints(name: String): List<String> =
    if (this == null || name == "") emptyList() else bundles().firstOrNull { it.name == name }?.entrypoints.orEmpty()

/**
 * The editors of the focused file and the input, with the example inputs of the files, and the description of the
 * focused example input (see [exampleDescription]).
 */
@Rego4kVolatile fun editors(signals: Signals, colours: Colours) = Editors(
    signals.edited.name,
    colours.file(signals.edited),
    colours.json(Field.INPUT, "the input", signals.input, readOnly = false),
    exampleInputs(signals.files).mapIndexed { i, example -> Example(example.name, Action.example(i), prettyJson(example.text) == prettyJson(signals.input), example.description?.let(::descriptionHtml)) },
    Action.format,
    exampleDescription(signals),
)

/**
 * The description above the editor of the [signals]: of the focused example input, or of the example input whose
 * description is focused. For another file, it is null.
 */
@Rego4kVolatile fun exampleDescription(signals: Signals): ExampleDescription? {
    val file = signals.files.getOrNull(signals.focus) ?: return null
    if (file.isExample) {
        val description = signals.files.firstOrNull { it.name == file.descriptionName }
        return ExampleDescription(file.exampleName, description?.text?.let(::descriptionHtml), editing = false, Action.describe)
    }
    val example = signals.files.indexOfFirst { it.isExample && it.descriptionName == file.name }
    return if (example < 0) null else ExampleDescription(file.exampleName, null, editing = true, Action.focus(example))
}

/**
 * The coloured text of the [file] in the editor: Rego for a module, JSON for a data file and an example input, and text
 * with no colours for a description.
 */
@Rego4kVolatile fun Colours.file(file: SourceFile): EditorText = when {
    file.isModule -> module(file.name, file.text, readOnly = false)
    file.isExampleDescription -> text(Field.EDITOR, file.text, readOnly = false)
    else -> json(Field.EDITOR, file.name, file.text, readOnly = false)
}

private fun messages(state: PageState): Messages {
    val snapshot = state.replayed?.snapshot
    val status = when {
        state.error != null -> state.error
        state.notice != null -> state.notice
        snapshot == null -> "Write a policy, an input and a query. Then click Debug."
        snapshot.status == Status.PAUSED -> "Paused at step ${snapshot.steps}: ${snapshot.event?.let(::stepText)}"
        snapshot.status == Status.FAILED -> "Failed after ${snapshot.steps} steps: ${snapshot.error}"
        else -> "Done after ${snapshot.steps} steps: ${snapshot.results.size} ${if (snapshot.results.size == 1) "solution" else "solutions"}."
    }
    val notes = listOfNotNull(
        state.signals.recorded?.zoneData?.takeIf { it != ZoneData.version }?.let { first ->
            "The time zone data of this server is ${ZoneData.version}, but the start had $first. A step that reads a named zone can differ."
        },
    ) + snapshot?.printed.orEmpty().map { "print: $it" }
    return Messages(status, error = state.error != null || snapshot?.status == Status.FAILED, notes)
}

/**
 * The explorer of the files. In a replay, the query is the first row. While the page edits, a file can be added,
 * renamed or deleted on the page. If the page edits a bundle of a [WritableCatalog], it can save the files, or it tells
 * why the bundle is read-only.
 */
private fun explorer(signals: Signals, catalog: BundleCatalog?): Explorer {
    val query = FileRow(0, "Query", FileKind.QUERY, signals.focus == Signals.QUERY, false, Action.focus(Signals.QUERY)).takeIf { !signals.editing }
    val rows = listOfNotNull(query) + explorerRows(signals.files, signals.focus, signals.closed, emptySet(), { Action.focus(it) }, { Action.folder(it) })
    val bundle = signals.bundle.takeIf { it != "" }
    if (!signals.editing) return Explorer(rows, bundle = bundle)
    val focused = signals.focus in signals.files.indices
    return Explorer(
        rows,
        FileActions(Action.addFile, Action.renameFile.takeIf { focused }, Action.deleteFile.takeIf { focused && signals.files.size > 1 }),
        save = Action.save.takeIf { canSave(catalog, signals.bundle) },
        readOnly = (catalog as? WritableCatalog)?.takeIf { bundle != null }?.readOnly(signals.bundle),
        bundle = bundle,
    )
}

/** The source of the focused file as lines, with the current step, the breakpoints and the rules that the rule index skips. */
private fun codeView(state: PageState): CodeView {
    val source = state.signals.source
    val snapshot = state.replayed?.snapshot
    val skipped = (snapshot?.event as? TraceEvent.Index)?.skipped.orEmpty().filterNotNull().filter { it.file == source.name }.map { it.row }.toSet()
    val breakpoints = state.signals.breakpoints.filter { it.file == source.name }.map { it.row }.toSet()
    return codeView(source, snapshot?.location, breakpoints, skipped) { Action.breakpoint(it) }
}

/**
 * The [bindings] with the names of their vars in the source, as `CompiledQuery` names them: the compiler renames a var
 * `x` of a nested body to `x$<n>`, and the name of a var that it makes starts with `$`. The vars that the compiler made
 * show only if [generated].
 */
private fun bindings(toggles: Toggles, bindings: Map<String, Value>, generated: Boolean): Bindings {
    val shown = bindings.filterKeys { generated || !it.startsWith("$") }
    val roots = shown.map { (name, value) ->
        val source = if (name.startsWith("$")) name else name.substringBefore('$')
        TreeRoot(source, value, listOf(Str(name)), title = "The compiler calls it $name".takeIf { name != source })
    }
    return Bindings(tree(toggles, "locals", true, roots, null, null, null), generated, bindings.size - shown.size, Action.generatedVars)
}

/** The text of the [event] without the `| ` of its depth. */
private fun stepText(event: TraceEvent): String = event.toString().replace(Regex("^(\\| )+"), "")

/** The results of the query as an array of objects, one for each solution. */
private fun results(results: List<Map<String, Value>>): Value = Arr(results.map { row -> Obj(row.map { (name, v) -> Str(name) to v }) })

private fun json(v: Value) = JsonWriter.write(v, escapeHtml = false).toString()

/** The ref of a [path] in a document or a var, for example `input["users"][1]`. */
private fun refText(root: String, path: List<Value>): String = root + path.joinToString("") { "[${json(it)}]" }

/**
 * The title of the last [read]: the ref as the policy reads it, and the part of the input or the data that it
 * examines. A value that the policy made, for example with `object.union` or `with input as`, is not a part of the
 * documents. Only a part of it can come from them.
 */
private fun readText(read: LastRead): String {
    val ref = refText(read.root, read.path)
    val examined = read.examined?.let { refText(it.root, it.path) }
    return when {
        !read.made -> if (ref == examined) ref else "$ref = $examined"
        examined != null -> "$ref: a value that the policy made, from $examined"
        else -> "$ref: a value that the policy made"
    }
}

/**
 * True for a path of the document [root] that [reads] read: the path of a read or a path above it, which the policy
 * went through, or a path below a read of a whole value. A read of the keys, the size or the type of a collection does
 * not mark its members.
 */
private fun readBy(reads: List<Read>, root: String): (List<Value>) -> Boolean {
    val paths = reads.filter { it.root == root && it.aspect != Aspect.ABSENT }
    return { path -> paths.any { read -> read.path.startsWith(path) || (read.aspect == Aspect.VALUE && path.startsWith(read.path)) } }
}

/** True if the first items of this path are the items of [start]. */
private fun List<Value>.startsWith(start: List<Value>) = start.size <= size && subList(0, start.size) == start
