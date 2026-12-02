package rego4k.debugger.pages

import rego4k.builtins.contexts.ZoneData
import rego4k.debugger.colours.Colours
import rego4k.debugger.colours.regoLines
import rego4k.debugger.models.Action
import rego4k.debugger.models.Binding
import rego4k.debugger.models.Bindings
import rego4k.debugger.models.CodeLine
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.CommandButton
import rego4k.debugger.models.Editors
import rego4k.debugger.models.Field
import rego4k.debugger.models.InputPanel
import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.Messages
import rego4k.debugger.models.PageModel
import rego4k.debugger.models.Span
import rego4k.debugger.models.StepPanel
import rego4k.debugger.models.Tab
import rego4k.debugger.models.Tabs
import rego4k.debugger.models.Toolbar
import rego4k.debugger.models.Trace
import rego4k.debugger.models.pathName
import rego4k.debugger.recordings.LastRead
import rego4k.debugger.recordings.Status
import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Command
import rego4k.debugger.signals.Signals
import rego4k.encodings.JsonWriter
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** The models of the parts of the page in the [state], with the [colours] of the editors. */
internal fun pageModel(state: PageState, colours: Colours): PageModel {
    val replayed = state.replayed
    val snapshot = replayed?.snapshot
    val read = snapshot?.read
    val examined = read?.examined
    return PageModel(
        toolbar = toolbar(state, colours),
        messages = messages(state),
        tabs = tabs(state.signals),
        editors = state.signals.takeIf { replayed == null }?.let { editors(it, colours) },
        code = replayed?.let { codeView(state) },
        step = StepPanel(snapshot?.event?.let(::stepText) ?: ""),
        bindings = Bindings(snapshot?.bindings.orEmpty().map { (name, value) -> Binding(name, json(value)) }),
        input = InputPanel(read?.let(::readText) ?: "", jsonTree(replayed?.input, examined?.path?.takeIf { examined.root == "input" }, null)),
        output = jsonTree(snapshot?.output, null, snapshot?.changed),
        data = jsonTree(replayed?.data, examined?.path?.takeIf { examined.root == "data" }, null),
        result = if (snapshot?.status == Status.DONE) jsonTree(results(snapshot.results), null, null) else JsonTree(emptyList()),
        trace = Trace(snapshot?.trace.orEmpty(), current = snapshot?.status == Status.PAUSED),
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
        buttons = listOf(
            button(Command.START, "Debug", enabled = true),
            button(Command.STEP_BACK, "Step back", enabled = replaying && state.signals.step > 1),
            button(Command.STEP_INTO, "Step into", enabled = paused),
            button(Command.STEP_OVER, "Step over", enabled = paused),
            button(Command.STEP_OUT, "Step out", enabled = paused),
            button(Command.CONTINUE, "Continue", enabled = paused),
            CommandButton("edit", "Edit", "Edit the modules and the documents", Action.edit, enabled = replaying),
        ),
    )
}

/** The editors of the module of the tab, the input and the data. */
internal fun editors(signals: Signals, colours: Colours) = Editors(
    colours.module(signals.moduleName, signals.editor, readOnly = false),
    colours.json(Field.INPUT, signals.input, readOnly = false),
    colours.json(Field.DATA, signals.data, readOnly = false),
)

private fun messages(state: PageState): Messages {
    val snapshot = state.replayed?.snapshot
    val status = when {
        state.error != null -> state.error
        snapshot == null -> "Write a policy, an input and a query. Then click Debug."
        snapshot.status == Status.PAUSED -> "Paused at step ${snapshot.steps}: ${snapshot.event?.let(::stepText)}"
        snapshot.status == Status.FAILED -> "Failed after ${snapshot.steps} steps: ${snapshot.error}"
        else -> "Done after ${snapshot.steps} steps."
    }
    val notes = listOfNotNull(
        state.signals.recorded?.zoneData?.takeIf { it != ZoneData.version }?.let { first ->
            "The time zone data of this server is ${ZoneData.version}, but the start had $first. A step that reads a named zone can differ."
        },
    )
    return Messages(status, error = state.error != null || snapshot?.status == Status.FAILED, notes)
}

private fun tabs(signals: Signals): Tabs {
    val modules = signals.modules.mapIndexed { i, module -> Tab(module.name, i == signals.tab, Action.tab(i)) }
    if (!signals.editing) return Tabs(modules + Tab("Query", signals.tab == Signals.QUERY_TAB, Action.tab(Signals.QUERY_TAB)), null, null)
    return Tabs(modules, Action.addModule, Action.removeModule.takeIf { signals.modules.size > 1 })
}

/** The source of the tab as lines, with the current step, the breakpoints and the rules that the rule index skips. */
private fun codeView(state: PageState): CodeView {
    val source = state.signals.source
    val snapshot = state.replayed?.snapshot
    val here = snapshot?.location?.takeIf { it.file == source.name }
    val skipped = (snapshot?.event as? TraceEvent.Index)?.skipped.orEmpty().filterNotNull().filter { it.file == source.name }.map { it.row }.toSet()
    val coloured = regoLines(source.text)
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
