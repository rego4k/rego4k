package rego4k.debugger.models

import rego4k.debugger.replays.Command
import java.net.URLEncoder

// The protocol between the components and the server: the fields of the page and the actions that it sends.

/**
 * A text field of the page, bound to the Datastar [signal] of the same text (see `rego4k.debugger.signals.Signals`).
 * A component binds an `input` or a `textarea` to a field with `bind` (see `rego4k.debugger.components`).
 */
enum class Field(val signal: String) {
    /** The query. */
    QUERY("query"),

    /**
     * The path in the field of the explorer, for example `billing/policy.rego`. Each focus of a file puts the path of
     * the file in the field. The user changes it to add a file or to rename the focused file.
     */
    PATH("path"),

    /** The text of the file in the editor: a module, or a data file as JSON text. */
    EDITOR("editor"),

    /** The input document, as JSON text. An empty text is no input. */
    INPUT("input"),
}

/**
 * A request of the page to the server: a Datastar `@post` to [path], with all the signals. The response patches the
 * signals and the page. A [key] of the keyboard can also start the action. The [path] is relative to the page, for
 * example `api/edit`. Thus the debugger works below any path of an application, for example `/debugger/`.
 *
 * The server of the debugger makes the actions of the debugger, so that each action has a route. A host application
 * that shows the components on its own pages makes the actions of its own routes, with any [path], for example
 * `/policies/default/files/policy.rego`. A component gives an action to an element with `on`, and `textEditor` gives
 * [text] to an editor (see `rego4k.debugger.components`).
 */
class Action @JvmOverloads constructor(val path: String, val key: Key? = null) {
    companion object {
        /** The paths of the routes of the actions, relative to the page. */
        const val COMMANDS = "api/commands"
        const val EDIT = "api/edit"
        const val FOCUS = "api/focus"
        const val FOLDERS = "api/folders"
        const val ADD_FILE = "api/files/add"
        const val RENAME_FILE = "api/files/rename"
        const val DELETE_FILE = "api/files/delete"
        const val DESCRIBE = "api/files/describe"
        const val BUNDLES = "api/bundles"
        const val EXAMPLES = "api/examples"
        const val ENTRYPOINTS = "api/entrypoints"
        const val STEPS = "api/steps"
        const val FORMAT = "api/format"
        const val GENERATED_VARS = "api/generated-vars"
        const val BREAKPOINTS = "api/breakpoints"
        const val REMOVE_BREAKPOINT = "api/breakpoints/remove"
        const val TEXTS = "api/texts"
        const val SAVE = "api/save"
        const val TOOLS = "api/tools"

        /** The [command], for example `api/commands/step_into`. */
        fun command(command: Command) = Action("$COMMANDS/${command.pathName}", keys[command])

        /** Goes back to the editors. */
        val edit = Action(EDIT)

        /** Focuses the file [index]: a module, a data file, or the query (`-1`). */
        fun focus(index: Int) = Action("$FOCUS/$index")

        /** Opens the folder [index] of the explorer if it is closed, or closes it if it is open. */
        fun folder(index: Int) = Action("$FOLDERS/$index")

        /** Adds a file at the path of the field [Field.PATH], and focuses it in the editors. */
        val addFile = Action(ADD_FILE)

        /** Gives the file of the editors the path of the field [Field.PATH]. */
        val renameFile = Action(RENAME_FILE)

        /** Deletes the file of the editors. */
        val deleteFile = Action(DELETE_FILE)

        /** Opens the description of the example input of the editors in the editor, and adds an empty one if it has none. */
        val describe = Action(DESCRIBE)

        /** Writes the files that the user changed to the catalog (see `WritableCatalog`), as Ctrl+S does in an editor. */
        val save = Action(SAVE, Key("s", ctrl = true))

        /** Opens the bundle with the [name] of the catalog: its files, a query and an example input. */
        fun bundle(name: String) = Action("$BUNDLES/${URLEncoder.encode(name, Charsets.UTF_8)}")

        /** Shows the vars that the compiler made in the bindings, or hides them. */
        val generatedVars = Action(GENERATED_VARS)

        /** Formats the JSON documents of the editors, if they parse. */
        val format = Action(FORMAT)

        /** Shows the [step] of the replay: the replay goes back or forward to it. */
        fun step(step: Int) = Action("$STEPS/$step")

        /** Makes the entrypoint [index] the query (see `rego4k.debugger.pages.entrypoints`). */
        fun entrypoint(index: Int) = Action("$ENTRYPOINTS/$index")

        /** Copies the example input [index] into the editor of the input. */
        fun example(index: Int) = Action("$EXAMPLES/$index")

        /** Runs the tool with the [name] (see `rego4k.debugger.tools.DebuggerTool`), for example `api/tools/test`. */
        fun tool(name: String) = Action("$TOOLS/${URLEncoder.encode(name, Charsets.UTF_8)}")

        /** Colours the new text of the [field], and marks its errors. */
        fun text(field: Field) = Action("$TEXTS/${field.signal}")

        /** Sets or removes the breakpoint on the line [row] of the source that the code view shows. */
        fun breakpoint(row: Int) = Action("$BREAKPOINTS/$row")

        /** Removes the breakpoint [index] of the breakpoints in their order (see `Signals.breakpointList`). */
        fun removeBreakpoint(index: Int) = Action("$REMOVE_BREAKPOINT/$index")

        /** The keys of the debuggers of IDEs. */
        private val keys = mapOf(
            Command.START to Key("Enter", ctrl = true),
            Command.STEP_INTO to Key("F11"),
            Command.STEP_OVER to Key("F10"),
            Command.STEP_OUT to Key("F11", shift = true),
            Command.CONTINUE to Key("F8"),
        )
    }
}

/**
 * A part of the page that the user opens and closes in the browser, with no request to the server: a panel, a tab, a
 * section or a node of a tree. Its state is the value at its [name] in the Datastar signal `open`, true if it is open.
 * A component gives a toggle to an element with `toggle`, `choose`, `shownWhen` and `classWhen` (see
 * `rego4k.debugger.components`). The page sends the signal `open` with each action, and the response gives it back.
 * Thus a patch of the page keeps what the user opened.
 */
data class Toggle(val name: String)

/** The name of the [Command] in a path, for example `step_into`. */
val Command.pathName: String get() = name.lowercase()

/**
 * A key of the keyboard, as the `key` of a JavaScript `KeyboardEvent`, with the [shift] and [ctrl] modifiers. On a Mac,
 * the Command key is also [ctrl].
 */
data class Key @JvmOverloads constructor(val key: String, val shift: Boolean = false, val ctrl: Boolean = false) {
    /** The name of the key for a person, for example `Shift+F11`. */
    val label: String get() = listOfNotNull("Ctrl".takeIf { ctrl }, "Shift".takeIf { shift }, key).joinToString("+")
}
