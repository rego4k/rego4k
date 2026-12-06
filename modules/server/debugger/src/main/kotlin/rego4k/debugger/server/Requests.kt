package rego4k.debugger.server

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.FileChange
import rego4k.debugger.catalogs.SaveException
import rego4k.debugger.catalogs.WritableCatalog
import rego4k.debugger.catalogs.canSave
import rego4k.debugger.inputs.exampleInputs
import rego4k.debugger.pages.ENTRYPOINTS
import rego4k.debugger.pages.PageState
import rego4k.debugger.pages.entrypointQuery
import rego4k.debugger.pages.entrypoints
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
import rego4k.debugger.signals.newFile
import rego4k.debugger.signals.pathError
import rego4k.debugger.signals.prettyJson
import rego4k.debugger.tools.DebuggerTool
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.TraceNode
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * What each request of the page does: it gets the signals, and gives the state of the page after the request. It
 * keeps no state between two requests. Each request in a replay compiles the modules with [rego], and replays the
 * query to the step that it shows. A [Rego] with a `RegoCache` compiles the same modules only one time.
 *
 * A request saves the editors into the files first (see [Signals.saved]). A module that does not compile, or an
 * input or a data file that is not JSON, gives a state with the error. Then the page edits again.
 */
@Rego4kVolatile class Requests(private val rego: Rego, private val catalog: BundleCatalog?) {
    /** Starts a replay ([Command.START]) or continues it with the [command]. While the page edits, only a start has an effect. */
    fun command(signals: Signals, command: Command): PageState {
        val saved = signals.saved()
        // A start formats the JSON documents. Then the editors show them in the pretty form after the replay.
        return replay(if (command == Command.START) saved.formatted() else saved, command, follow = command != Command.SHOW)
    }

    /** Formats the JSON documents of the editors and the files, if they parse (see [Signals.formatted]). */
    fun format(signals: Signals) = PageState(signals.saved().formatted(), null, null)

    /** Shows the [step] of the replay, and focuses the file of the step. While the page edits, it has no effect. */
    fun step(signals: Signals, step: Int): PageState {
        val saved = signals.saved()
        return if (saved.editing) PageState(saved, null, null) else replay(saved.copy(step = maxOf(step, 1)), Command.SHOW, follow = true)
    }

    /**
     * Starts a replay and pauses at the failing step in a policy file when the query fails (see [Replay.failureStep]).
     * If the query produces a value with no error, pauses at the first step in a policy file as [Command.START] does.
     */
    fun startAtFailure(signals: Signals): PageState {
        val started = command(signals, Command.START)
        val replayed = started.replayed ?: return started
        val recorded = started.signals.recorded ?: return started
        val modules = started.signals.files.filter { it.isModule }
        val query = rego.compile(modules.associate { RegoFileName(it.name) to RegoFile(it.text) }).prepare(started.signals.query)
        val failureStep = Replay(query, replayed.input, replayed.data, recorded, started.signals.breakpoints).failureStep()
        return if (failureStep != null && failureStep >= 1) step(started.signals, failureStep) else started
    }

    /**
     * Replays the query of the [saved] signals to the step of the [command]. If [follow], the page focuses the file of
     * the step. While the page edits, only a start has an effect.
     */
    private fun replay(saved: Signals, command: Command, follow: Boolean): PageState {
        if (saved.editing && command != Command.START) return PageState(saved, null, null)
        return try {
            val modules = saved.files.filter { it.isModule }
            val query = rego.compile(modules.associate { RegoFileName(it.name) to RegoFile(it.text) }).prepare(saved.query)
            val input = document(saved.input, "the input")
            val data = dataDocument(saved.files)
            val recorded = if (command == Command.START) Recorded.record(rego, query, input, data) else
                saved.recorded ?: throw IllegalArgumentException("the signals have no record of a replay")
            val current = if (command == Command.START) 0 else saved.step
            val snapshot = Replay(query, input, data, recorded, saved.breakpoints).pause(current, command)
            val step = if (snapshot.status == Status.PAUSED) snapshot.steps else snapshot.steps + 1
            val replayed = saved.copy(step = step, recorded = recorded)
            val focus = if (follow) focusOf(saved, snapshot) else null
            PageState(focus?.let(replayed::focused) ?: replayed, null, Replayed(input, data, snapshot, recorded.reads(query, input, data)))
        } catch (e: RegoException) {
            PageState(editing(saved), e.report, null)
        } catch (e: IllegalArgumentException) {
            PageState(editing(saved), e.message, null)
        }
    }

    /** Ends the replay, and shows the editors. */
    fun edit(signals: Signals) = PageState(editing(signals.saved()), null, null)

    /**
     * The signals of a new page with the files of the bundle [name] of the catalog, or null if there is no such bundle.
     * The [query] is the package of the first module if it is null, and the [input] is the first example input of the
     * files (see [exampleInputs]) if it is null.
     */
    fun opened(name: String, query: String?, input: String?): Signals? {
        val files = catalog?.files(name) ?: return null
        val entrypoint = catalog.bundles().firstOrNull { it.name == name }?.entrypoints?.firstOrNull()
            ?: files.firstOrNull { it.isModule }?.folder.orEmpty().joinToString("/")
        val example = exampleInputs(files).firstOrNull()?.text.orEmpty()
        val signals = Signals.of(files, query ?: entrypointQuery(entrypoint), input ?: example)
        return signals.copy(bundle = name, hashes = signals.files.associate { it.name to it.hash })
    }

    /** Opens the bundle [name] of the catalog. If there is no such bundle, the page shows an error. */
    fun open(signals: Signals, name: String): PageState =
        // The page keeps its toggles, but it shows the tab of the files of the bundle.
        opened(name, null, null)?.let { PageState(it.copy(open = signals.open - "bundles"), null, null) }
            ?: PageState(signals.saved(), "The catalog has no bundle $name.", null)

    /** Makes the entrypoint [index] of the page (see [entrypoints]) the query, and closes the list of the entrypoints. */
    fun entrypoint(signals: Signals, index: Int): PageState {
        val saved = signals.saved()
        val entrypoint = entrypoints(saved, catalog).getOrNull(index) ?: throw IllegalArgumentException("no entrypoint $index")
        return PageState(saved.copy(query = entrypointQuery(entrypoint), open = saved.open - ENTRYPOINTS), null, null)
    }

    /** Copies the example input [index] of the files into the input, and edits again. */
    fun example(signals: Signals, index: Int): PageState {
        val saved = editing(signals.saved())
        val example = exampleInputs(saved.files).getOrNull(index) ?: throw IllegalArgumentException("no example input $index")
        return PageState(saved.copy(input = prettyJson(example.text)), null, null)
    }

    /** Focuses the file [index], or the query. */
    fun focus(signals: Signals, index: Int) = command(signals.saved().focused(index), Command.SHOW)

    /** Opens the folder [index] of the explorer (see [Signals.folders]) if it is closed, or closes it. */
    fun folder(signals: Signals, index: Int): PageState {
        val saved = signals.saved()
        val folder = saved.folders.getOrNull(index) ?: throw IllegalArgumentException("no folder $index")
        return command(saved.toggled(folder), Command.SHOW)
    }

    /**
     * Adds a file at the path of the field `path`, and focuses it. The new file has the text of an empty file of its
     * kind (see [newFile]). If the page cannot add the file, the page shows why (see [pathError]).
     */
    fun addFile(signals: Signals): PageState {
        val saved = signals.saved()
        val path = saved.path.trim()
        val refused = refused(saved) ?: pathError(path, saved.files)
        if (refused != null) return PageState(saved, refused, null)
        return PageState(saved.added(newFile(path)), null, null, notice(saved, "Added $path."))
    }

    /**
     * Opens the description of the focused example input in the editor (see [SourceFile.descriptionName]). If the
     * example has no description, it adds an empty one.
     */
    fun describe(signals: Signals): PageState {
        val saved = signals.saved()
        val example = saved.files.getOrNull(saved.focus)
        val refused = refused(saved) ?: "Choose an example input to describe.".takeIf { example?.isExample != true }
        if (refused != null || example == null) return PageState(saved, refused, null)
        val description = saved.files.indexOfFirst { it.name == example.descriptionName }
        if (description >= 0) return PageState(saved.focused(description), null, null)
        return PageState(saved.added(newFile(example.descriptionName)), null, null, notice(saved, "Added ${example.descriptionName}."))
    }

    /**
     * Gives the focused file the path of the field `path`. Its breakpoints move with it. If the file is an example input
     * with a description, and the path is of an example input, the description moves with it. If the page cannot rename
     * the files, the page shows why (see [pathError]).
     */
    fun renameFile(signals: Signals): PageState {
        val saved = signals.saved()
        val path = saved.path.trim()
        val file = saved.files.getOrNull(saved.focus)
        val description = descriptionOf(saved, file)
        val moved = SourceFile(path, "").takeIf { description != null && it.isExample }?.descriptionName
        val refused = refused(saved) ?: when {
            file == null -> "Choose a file to rename."
            file.name == path -> "The file already has the path $path."
            else -> pathError(path, saved.files) ?: moved?.let { pathError(it, saved.files) }
        }
        if (refused != null || file == null) return PageState(saved, refused, null)
        val renamed = if (description != null && moved != null) saved.renamed(description, moved).renamed(saved.focus, path) else saved.renamed(saved.focus, path)
        val also = moved?.let { " and its description to $it" }.orEmpty()
        return PageState(renamed, null, null, notice(saved, "Renamed ${file.name} to $path$also."))
    }

    /**
     * Deletes the focused file and its breakpoints, and focuses the next file (see [Signals.withoutFile]). The
     * description of an example input goes with it. The page keeps one file at least.
     */
    fun deleteFile(signals: Signals): PageState {
        val saved = signals.saved()
        val file = saved.files.getOrNull(saved.focus)
        val description = descriptionOf(saved, file)
        val refused = refused(saved) ?: when {
            file == null -> "Choose a file to delete."
            saved.files.size <= if (description == null) 1 else 2 -> "The page keeps one file at least. Add a file, then delete this file."
            else -> null
        }
        if (refused != null || file == null) return PageState(saved, refused, null)
        val rest = if (description == null) saved.withoutFile(saved.focus)
        else saved.withoutFile(description).let { it.withoutFile(it.files.indexOfFirst { other -> other.name == file.name }) }
        val also = description?.let { " and its description ${saved.files[it].name}" }.orEmpty()
        return PageState(rest, null, null, notice(saved, "Deleted ${file.name}$also."))
    }

    /** The index of the description of the [file] in the [saved] signals, if the file is an example input with one. */
    private fun descriptionOf(saved: Signals, file: SourceFile?): Int? =
        file?.takeIf { it.isExample }?.let { example -> saved.files.indexOfFirst { it.name == example.descriptionName } }?.takeIf { it >= 0 }

    /** Why the page cannot change the files of the [saved] signals now, or null if it can: in a replay, it cannot. */
    private fun refused(saved: Signals): String? = if (!saved.editing) "Click Edit to change the files." else null

    /** The [notice] of a change of the files of the [saved] signals. If the page can save the bundle, it tells how. */
    private fun notice(saved: Signals, notice: String): String =
        if (canSave(catalog, saved.bundle)) "$notice Save writes the change to the bundle." else notice

    /**
     * Writes the files that the user changed in the bundle of the catalog (see [Signals.changed]), deletes the files that
     * the user deleted (see [Signals.deleted]), and edits again. Then the page has the new hashes of the files. If the
     * catalog cannot change them, the page shows why, and it keeps the changes, so that the user can save them again or
     * copy them.
     */
    fun save(signals: Signals): PageState {
        val saved = editing(signals.saved())
        val writable = catalog as? WritableCatalog
        val refused = when {
            writable == null || saved.bundle == "" -> "Open a bundle of the catalog to save its files."
            else -> writable.readOnly(saved.bundle)
        }
        if (refused != null || writable == null) return PageState(saved, refused, null)
        val changed = saved.changed
        val deleted = saved.deleted
        if (changed.isEmpty() && deleted.isEmpty()) return PageState(saved, null, null, "No file changed.")
        return try {
            val changes = deleted.map { FileChange.Delete(it, saved.hashes.getValue(it)) } + changed.map { FileChange.Write(it, saved.hashes[it.name]) }
            val message = writable.save(saved.bundle, changes)
            PageState(saved.copy(hashes = saved.hashes - deleted.toSet() + changed.associate { it.name to it.hash }), null, null, message)
        } catch (e: SaveException) {
            PageState(saved, e.message, null)
        }
    }

    /**
     * Runs the [tool] on the files, the query and the input, and shows its output. The page edits: if it was in a
     * replay, the replay ends.
     */
    fun tool(signals: Signals, tool: DebuggerTool): PageState {
        val run = tool.run(rego, editing(signals.saved()))
        return PageState(run.signals, null, null, tool = run.output)
    }

    /** Shows the vars that the compiler made in the bindings, or hides them. */
    fun generatedVars(signals: Signals) = command(signals.copy(generatedVars = !signals.generatedVars), Command.SHOW)

    /** Sets or removes the breakpoint on the line [row] of the focused file. */
    fun breakpoint(signals: Signals, row: Int) = command(signals.toggled(Breakpoint(signals.source.name, row)), Command.SHOW)

    /** Removes the breakpoint [index] of [Signals.breakpointList]. */
    fun removeBreakpoint(signals: Signals, index: Int): PageState {
        val breakpoint = signals.breakpointList.getOrNull(index) ?: throw IllegalArgumentException("no breakpoint $index")
        return command(signals.toggled(breakpoint), Command.SHOW)
    }
}

/** The signals while the page edits: no step and no record, and the editors with a file. */
private fun editing(signals: Signals) = signals.copy(step = 0, recorded = null).focused(signals.focus.coerceAtLeast(0))

/**
 * The file of the step of the [snapshot], or null to keep the focus: the module or the query of the location of the
 * step. An `Index` step shows the module of the rules that the index skips. At the end, the focus stays.
 */
private fun focusOf(signals: Signals, snapshot: Snapshot): Int? {
    val event = snapshot.event ?: return null
    val file = (event as? TraceEvent.Index)?.skipped?.firstNotNullOfOrNull { it?.file }
        ?: event.location?.file
        ?: return Signals.QUERY.takeIf { event is TraceEvent.Step && event.node is TraceNode.Query }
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
