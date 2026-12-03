package rego4k.debugger.pages

import rego4k.builtins.contexts.ZoneData
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.colours.Colours
import rego4k.debugger.colours.jsonLines
import rego4k.debugger.colours.regoLines
import rego4k.debugger.models.Action
import rego4k.debugger.models.Binding
import rego4k.debugger.inputs.exampleInputs
import rego4k.debugger.models.Bindings
import rego4k.debugger.models.Catalog
import rego4k.debugger.models.CatalogRow
import rego4k.debugger.models.CodeLine
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.CommandButton
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Editors
import rego4k.debugger.models.Example
import rego4k.debugger.models.Explorer
import rego4k.debugger.models.ExplorerRow
import rego4k.debugger.models.FileKind
import rego4k.debugger.models.FileRow
import rego4k.debugger.models.FolderRow
import rego4k.debugger.models.Field
import rego4k.debugger.models.InputPanel
import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.Messages
import rego4k.debugger.models.PageModel
import rego4k.debugger.models.Span
import rego4k.debugger.models.StepPanel
import rego4k.debugger.models.Toolbar
import rego4k.debugger.models.Trace
import rego4k.debugger.models.TraceLine
import rego4k.debugger.models.pathName
import rego4k.debugger.recordings.LastRead
import rego4k.debugger.recordings.Status
import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Command
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonWriter
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The models of the parts of the page in the [state], with the [colours] of the editors, and the bundles of the
 * [catalog] if the debugger has one.
 */
@Rego4kVolatile fun pageModel(state: PageState, colours: Colours, catalog: BundleCatalog?): PageModel {
    val replayed = state.replayed
    val snapshot = replayed?.snapshot
    val read = snapshot?.read
    val examined = read?.examined
    return PageModel(
        toolbar = toolbar(state, colours),
        messages = messages(state),
        catalog = catalog?.let { Catalog(it.bundles().map { b -> CatalogRow(b.name, b.revision, b.hash, b.name == state.signals.bundle, Action.bundle(b.name)) }) },
        explorer = explorer(state.signals),
        editors = state.signals.takeIf { replayed == null }?.let { editors(it, colours) },
        code = replayed?.let { codeView(state) },
        step = StepPanel(snapshot?.event?.let(::stepText) ?: ""),
        bindings = bindings(snapshot?.bindings.orEmpty(), state.signals.generatedVars),
        input = InputPanel(read?.let(::readText) ?: "", jsonTree(replayed?.input, examined?.path?.takeIf { examined.root == "input" }, null)),
        output = jsonTree(snapshot?.output, null, snapshot?.changed),
        data = jsonTree(replayed?.data, examined?.path?.takeIf { examined.root == "data" }, null),
        result = if (snapshot?.status == Status.DONE) jsonTree(results(snapshot.results), null, null) else JsonTree(emptyList()),
        trace = Trace(
            snapshot?.trace.orEmpty().mapIndexed { i, text ->
                val step = snapshot!!.steps - snapshot.trace.size + 1 + i
                TraceLine(text, current = snapshot.status == Status.PAUSED && step == snapshot.steps, Action.step(step))
            },
        ),
    )
}

private fun toolbar(state: PageState, colours: Colours): Toolbar {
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
    )
}

/** The editors of the focused file and the input, with the example inputs of the files. */
@Rego4kVolatile fun editors(signals: Signals, colours: Colours) = Editors(
    colours.file(SourceFile(signals.fileName, signals.editor)),
    colours.json(Field.INPUT, "the input", signals.input, readOnly = false),
    exampleInputs(signals.files).mapIndexed { i, example -> Example(example.name, Action.example(i)) },
    Action.format,
)

/** The coloured text of the [file] in the editor: Rego for a module, JSON for a data file and an example input. */
@Rego4kVolatile fun Colours.file(file: SourceFile): EditorText =
    if (file.isModule) module(file.name, file.text, readOnly = false) else json(Field.EDITOR, file.name, file.text, readOnly = false)

private fun messages(state: PageState): Messages {
    val snapshot = state.replayed?.snapshot
    val status = when {
        state.error != null -> state.error
        snapshot == null -> "Write a policy, an input and a query. Then click Debug."
        snapshot.status == Status.PAUSED -> "Paused at step ${snapshot.steps}: ${snapshot.event?.let(::stepText)}"
        snapshot.status == Status.FAILED -> "Failed after ${snapshot.steps} steps: ${snapshot.error}"
        else -> "Done after ${snapshot.steps} steps: ${snapshot.results.size} ${if (snapshot.results.size == 1) "solution" else "solutions"}."
    }
    val notes = listOfNotNull(
        state.signals.recorded?.zoneData?.takeIf { it != ZoneData.version }?.let { first ->
            "The time zone data of this server is ${ZoneData.version}, but the start had $first. A step that reads a named zone can differ."
        },
    )
    return Messages(status, error = state.error != null || snapshot?.status == Status.FAILED, notes)
}

/**
 * The explorer of the files: each folder with its folders first, then its files, in the order of their names. The rows
 * in a closed folder do not show. In a replay, the query is the first row.
 */
private fun explorer(signals: Signals): Explorer {
    val rows = ArrayList<ExplorerRow>()
    if (!signals.editing) rows += FileRow(0, "Query", FileKind.QUERY, signals.focus == Signals.QUERY, Action.focus(Signals.QUERY))
    val folders = signals.folders
    fun add(folder: List<String>) {
        folders.forEachIndexed { i, child ->
            if (child.size != folder.size + 1 || child.take(folder.size) != folder) return@forEachIndexed
            val open = child !in signals.closed
            rows += FolderRow(folder.size, child.last(), open, Action.folder(i))
            if (open) add(child)
        }
        signals.files.withIndex().filter { it.value.folder == folder }.sortedBy { it.value.name.substringAfterLast('/') }.forEach { (i, file) ->
            val kind = when {
                file.isData -> FileKind.DATA
                file.isExample -> FileKind.EXAMPLE
                else -> FileKind.MODULE
            }
            rows += FileRow(folder.size, file.name.substringAfterLast('/'), kind, i == signals.focus, Action.focus(i))
        }
    }
    add(emptyList())
    if (!signals.editing) return Explorer(rows, null, null)
    return Explorer(rows, Action.addModule, Action.removeFile.takeIf { signals.files.size > 1 })
}

/** The source of the focused file as lines, with the current step, the breakpoints and the rules that the rule index skips. */
private fun codeView(state: PageState): CodeView {
    val source = state.signals.source
    val snapshot = state.replayed?.snapshot
    val here = snapshot?.location?.takeIf { it.file == source.name }
    val skipped = (snapshot?.event as? TraceEvent.Index)?.skipped.orEmpty().filterNotNull().filter { it.file == source.name }.map { it.row }.toSet()
    val coloured = if (source.isModule) regoLines(source.text) else jsonLines(source.text)
    return CodeView(
        source.text.split("\n").mapIndexed { i, text ->
            val row = i + 1
            val mark = here?.takeIf { it.row == row }?.let { location ->
                val start = (location.col - 1).coerceIn(0, text.length)
                start until (start + maxOf(1, location.text.toString().lineSequence().first().length)).coerceAtMost(text.length)
            }
            CodeLine(
                row = row,
                before = mark?.let { coloured[i].cut(0, it.first) } ?: coloured[i],
                marked = mark?.let { coloured[i].cut(it.first, it.last + 1) },
                after = mark?.let { coloured[i].cut(it.last + 1, text.length) } ?: emptyList(),
                current = mark != null,
                breakpoint = Breakpoint(source.name, row) in state.signals.breakpoints,
                skipped = row in skipped,
                toggle = Action.breakpoint(row),
            )
        },
    )
}

/** The parts of the [Span]s of a line from the column [from] (inclusive) to [to] (exclusive), both from 0. */
private fun List<Span>.cut(from: Int, to: Int): List<Span> {
    var start = 0
    return mapNotNull { span ->
        val length = span.text.length
        val part = span.text.substring((from - start).coerceIn(0, length), (to - start).coerceIn(0, length))
        start += length
        part.takeIf { it.isNotEmpty() }?.let { Span(it, span.token, span.error) }
    }
}

/**
 * The [bindings] with the names of their vars in the source, as `CompiledQuery` names them: the compiler renames a var
 * `x` of a nested body to `x$<n>`, and the name of a var that it makes starts with `$`. The vars that the compiler made
 * show only if [generated]. Each value is pretty JSON, with an indent of 2 spaces.
 */
private fun bindings(bindings: Map<String, Value>, generated: Boolean): Bindings {
    val all = bindings.map { (name, value) -> Binding(if (name.startsWith("$")) name else name.substringBefore('$'), name, JsonWriter.pretty(value, "", "  ", escapeHtml = false)) }
    val shown = if (generated) all else all.filterNot { it.compiledName.startsWith("$") }
    return Bindings(shown, generated, all.size - shown.size, Action.generatedVars)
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
