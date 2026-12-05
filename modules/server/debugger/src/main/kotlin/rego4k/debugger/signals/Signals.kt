package rego4k.debugger.signals

import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Recorded
import rego4k.optins.Rego4kVolatile

/**
 * All the state of the page of the debugger, as Datastar signals. The page sends the signals with each request, and the
 * response patches them. The server keeps no state, so any instance of the server can answer any request.
 *
 * - The sources: the [files] (the modules, the data files and the example inputs, as in a bundle), the [query], and the
 *   [input] as JSON text. The [bundle] is the name of the bundle of the catalog that the page opened, or "" if none.
 *   The [hashes] are the [hash][SourceFile.hash] of each file of the bundle when the page read or saved it, by the
 *   path of the file. A file whose hash is not the same now is a file that the user changed.
 * - The explorer: the [focus] file, and the folders that the user [closed]. Each other folder is open.
 * - The editors: the page edits the text of the [focus] file in the field [editor]. A request saves the field into
 *   [files] (see [saved]). The field [path] of the explorer has the path of the [focus] file, or a path that the user
 *   wrote, for a new file or a rename.
 * - The [breakpoints], and the current [step]: 0 while the page edits, then the number of the step where the replay
 *   pauses. After the last step, [step] is the number of the last step + 1.
 * - The [recorded] values that make each replay give the same steps, or null while the page edits.
 * - [generatedVars]: the bindings show the vars that the compiler made, for example `$local3`.
 * - The [views]: for each large part of the page in a replay, a key of the content that the page shows, for example
 *   the location of the step in the code view. The response of a command patches only the parts whose key changes.
 * - [open]: the state of each toggle of the page (see `rego4k.debugger.models.Toggle`), by its name. The browser
 *   changes it with no request, and the page sends it, so that a response keeps what the user opened.
 */
data class Signals @JvmOverloads constructor(
    val files: List<SourceFile>,
    val bundle: String,
    val hashes: Map<String, String>,
    val focus: Int,
    val editor: String,
    val path: String,
    val query: String,
    val input: String,
    val closed: Set<List<String>>,
    val breakpoints: Set<Breakpoint>,
    val step: Int,
    val recorded: Recorded?,
    val generatedVars: Boolean,
    val views: Map<String, String>,
    val open: Map<String, Boolean> = emptyMap(),
) {
    /** True while the page edits the sources, before a start and after `Edit`. */
    val editing: Boolean get() = step == 0

    /** The files that the user changed or added since the page read or saved them (see [hashes]). */
    val changed: List<SourceFile> get() = files.filter { it.hash != hashes[it.name] }

    /** The paths of the files that the page read or saved, and that the user deleted or renamed since (see [hashes]). */
    val deleted: List<String> get() = hashes.keys.filter { name -> files.none { it.name == name } }

    /** The [focus] file: a file, or the query with the file name "", as in the locations of its steps. */
    val source: SourceFile get() = files.getOrNull(focus) ?: SourceFile("", query)

    /** The file of the editor: the [focus] file with the text of the [editor], or a file with no path if no file is focused. */
    val edited: SourceFile get() = SourceFile(files.getOrNull(focus)?.name ?: "", editor)

    /** The [breakpoints] in the order of their files and rows. */
    val breakpointList: List<Breakpoint> get() = breakpoints.sortedWith(compareBy({ it.file }, { it.row }))

    /** The folders of the explorer: the folder of each file and the folders above it, in the order of their paths. */
    val folders: List<List<String>> get() = folders(files)

    /** These signals, with the fields of the editors saved in the [focus] file while the page edits. */
    fun saved(): Signals =
        if (editing && focus in files.indices) copy(files = files.replaced(focus, edited)) else this

    /**
     * These signals with each JSON document in the pretty form (see [prettyJson]): the input, the data files and the
     * example inputs, also in the editor. The debugger formats a document when it puts the document in an editor, and
     * never while the user writes.
     */
    fun formatted(): Signals = copy(
        input = prettyJson(input),
        files = files.map { if (it.isModule || it.isExampleDescription) it else it.copy(text = prettyJson(it.text)) },
        editor = if (edited.isModule || edited.isExampleDescription) editor else prettyJson(editor),
    )

    /**
     * These signals with the [focus] file shown, and the folders above it open. While the page edits, the editor and
     * the field [path] get the file. If there is no such file, they are empty.
     */
    fun focused(focus: Int): Signals {
        val folder = copy(focus = focus).source.folder
        val shown = copy(focus = focus, closed = closed.filterNot { folder.take(it.size) == it }.toSet())
        val file = files.getOrNull(focus) ?: SourceFile("", "")
        return if (editing) shown.copy(editor = file.text, path = file.name) else shown
    }

    /** These signals with the new [file], focused. */
    fun added(file: SourceFile): Signals = copy(files = files + file).focused(files.size)

    /** These signals with the file [index] at the new [path], focused. Its breakpoints move with it. */
    fun renamed(index: Int, path: String): Signals {
        val old = files[index].name
        return copy(
            files = files.replaced(index, files[index].copy(name = path)),
            breakpoints = breakpoints.map { if (it.file == old) it.copy(file = path) else it }.toSet(),
        ).focused(index)
    }

    /**
     * These signals without the file [index] and its breakpoints. The file that comes next in [files] is focused, or the
     * last file if the file [index] was the last.
     */
    fun withoutFile(index: Int): Signals {
        val name = files[index].name
        val rest = copy(files = files.filterIndexed { i, _ -> i != index }, breakpoints = breakpoints.filterNot { it.file == name }.toSet())
        return rest.focused(minOf(index, rest.files.size - 1).coerceAtLeast(0))
    }

    /** These signals with the [folder] closed if it is open, or open if it is closed. */
    fun toggled(folder: List<String>): Signals = copy(closed = if (folder in closed) closed - setOf(folder) else closed + setOf(folder))

    /** These signals with the [breakpoint] if they do not have it, or without it if they have it. */
    fun toggled(breakpoint: Breakpoint): Signals =
        copy(breakpoints = if (breakpoint in breakpoints) breakpoints - breakpoint else breakpoints + breakpoint)

    companion object {
        /** The [focus] of the query. Only a replay shows it. */
        const val QUERY = -1

        /**
         * The signals of a new page with the [files], the [query], and the [input] as JSON text. The page edits the
         * first file, and all the folders are open. If there is no file, the editors are empty. The JSON documents are
         * in the pretty form (see [formatted]).
         */
        fun of(files: List<SourceFile>, query: String, input: String): Signals {
            val file = files.firstOrNull() ?: SourceFile("", "")
            return Signals(files, "", emptyMap(), 0, file.text, file.name, query, input, emptySet(), breakpoints = emptySet(), step = 0, recorded = null, generatedVars = false, views = emptyMap())
                .formatted()
        }

        /** The signals of a new page: a policy with the rules `allow` and `deny`, the data, an input and a query. */
        val EXAMPLE: Signals = of(
            listOf(SourceFile("policy.rego", EXAMPLE_POLICY), SourceFile(SourceFile.DATA_FILE, """{"admins": ["admin"]}""")),
            "data.app",
            """{"user": {"roles": ["dev", "admin"]}, "items": [{"id": "a", "price": 5}, {"id": "b", "price": 500}]}""",
        )
    }
}

/** The folders of an explorer of the [files]: the folder of each file and the folders above it, in the order of their paths. */
@Rego4kVolatile fun folders(files: List<SourceFile>): List<List<String>> =
    files.flatMap { file -> (1..file.folder.size).map { file.folder.subList(0, it) } }.distinct().sortedWith(PATHS)

/** The order of the paths of folders: by their parts, so that a folder comes before the folders in it. */
private val PATHS = Comparator<List<String>> { a, b ->
    a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)
}

private fun <T> List<T>.replaced(index: Int, item: T): List<T> = toMutableList().also { it[index] = item }

private const val EXAMPLE_POLICY = """package app

default allow := false

allow if {
	some role in input.user.roles
	role in data.admins
}

deny contains msg if {
	some item in input.items
	item.price > 100
	msg := sprintf("item %s costs too much", [item.id])
}
"""
