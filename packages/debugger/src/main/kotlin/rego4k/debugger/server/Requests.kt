package rego4k.debugger.server

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.debugger.pages.PageState
import rego4k.debugger.pages.Replayed
import rego4k.debugger.recordings.Snapshot
import rego4k.debugger.recordings.Status
import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Command
import rego4k.debugger.replays.Recorded
import rego4k.debugger.replays.Replay
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.signals.dataDocument
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.NodeKind
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Value

/**
 * What each request of the page does: it gets the signals, and gives the state of the page after the request. It
 * keeps no state between two requests. Each request in a replay compiles the modules with [rego], and replays the
 * query to the step that it shows. A [Rego] with a `RegoCache` compiles the same modules only one time.
 *
 * A request saves the editors into the files first (see [Signals.saved]). A module that does not compile, or an
 * input or a data file that is not JSON, gives a state with the error. Then the page edits again.
 */
internal class Requests(private val rego: Rego) {
    /** Starts a replay ([Command.START]) or continues it with the [command]. While the page edits, only a start has an effect. */
    fun command(signals: Signals, command: Command): PageState {
        val saved = signals.saved()
        if (saved.editing && command != Command.START) return PageState(saved, null, null)
        return try {
            val modules = saved.files.filterNot { it.isData }
            val query = rego.compile(modules.associate { RegoFileName(it.name) to RegoFile(it.text) }).prepare(saved.query)
            val input = document(saved.input, "the input")
            val data = dataDocument(saved.files)
            val recorded = if (command == Command.START) Recorded.record(rego, query, input, data) else
                saved.recorded ?: throw IllegalArgumentException("the signals have no record of a replay")
            val current = if (command == Command.START) 0 else saved.step
            val snapshot = Replay(query, input, data, recorded, saved.breakpoints).pause(current, command)
            val step = if (snapshot.status == Status.PAUSED) snapshot.steps else snapshot.steps + 1
            val replayed = saved.copy(step = step, recorded = recorded)
            val focus = if (command == Command.SHOW) null else focusOf(saved, snapshot)
            PageState(focus?.let(replayed::focused) ?: replayed, null, Replayed(input, data, snapshot))
        } catch (e: RegoException) {
            PageState(editing(saved), e.report, null)
        } catch (e: IllegalArgumentException) {
            PageState(editing(saved), e.message, null)
        }
    }

    /** Ends the replay, and shows the editors. */
    fun edit(signals: Signals) = PageState(editing(signals.saved()), null, null)

    /** Focuses the file [index], or the query. */
    fun focus(signals: Signals, index: Int) = command(signals.saved().focused(index), Command.SHOW)

    /** Opens the folder [index] of the explorer (see [Signals.folders]) if it is closed, or closes it. */
    fun folder(signals: Signals, index: Int): PageState {
        val saved = signals.saved()
        val folder = saved.folders.getOrNull(index) ?: throw IllegalArgumentException("no folder $index")
        return command(saved.toggled(folder), Command.SHOW)
    }

    /** Adds a module, and focuses it in the editors. */
    fun addModule(signals: Signals): PageState {
        val saved = signals.saved()
        val module = SourceFile("module${saved.files.size + 1}.rego", "package app\n")
        return command(saved.copy(files = saved.files + module).focused(saved.files.size), Command.SHOW)
    }

    /** Removes the file of the editors, if it is not the only file. */
    fun removeFile(signals: Signals): PageState {
        val saved = signals.saved()
        if (saved.files.size < 2 || saved.focus !in saved.files.indices) return command(saved, Command.SHOW)
        return command(saved.copy(files = saved.files.filterIndexed { i, _ -> i != saved.focus }).focused(0), Command.SHOW)
    }

    /** Sets or removes the breakpoint on the line [row] of the focused file. */
    fun breakpoint(signals: Signals, row: Int) = command(signals.toggled(Breakpoint(signals.source.name, row)), Command.SHOW)
}

/** The signals while the page edits: no step and no record, and the editors with a file. */
private fun editing(signals: Signals) = signals.copy(step = 0, recorded = null).focused(signals.focus.coerceAtLeast(0))

/**
 * The file of the step of the [snapshot], or null to keep the focus: the module or the query of the location of the
 * step. An `Index` step shows the module of the rules that the index skips. At the end, the focus stays.
 */
private fun focusOf(signals: Signals, snapshot: Snapshot): Int? {
    val event = snapshot.event ?: return null
    val file = event.location?.file
        ?: (event as? TraceEvent.Index)?.skipped?.firstNotNullOfOrNull { it?.file }
        ?: return Signals.QUERY.takeIf { event is TraceEvent.Port && event.node == NodeKind.QUERY }
    return if (file == "") Signals.QUERY else signals.files.indexOfFirst { it.name == file }.takeIf { it >= 0 }
}

/** The document in the JSON [text], or null if the text is empty. The [name] is for the message. */
private fun document(text: String, name: String): Value? = text.takeIf { it.isNotBlank() }?.let {
    try {
        JsonReader.parse(it)
    } catch (e: JsonReader.JsonError) {
        throw IllegalArgumentException("$name is not JSON: ${e.message}")
    }
}
