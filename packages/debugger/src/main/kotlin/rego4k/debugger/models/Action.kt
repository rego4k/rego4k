package rego4k.debugger.models

import rego4k.debugger.replays.Command

/**
 * A request of the page to the server: a Datastar `@post` to [path], with all the signals. The response patches the
 * signals and the page. A [key] of the keyboard can also start the action. The [path] is relative to the page, for
 * example `api/edit`. Thus the debugger works below any path of an application, for example `/debugger/`.
 *
 * Only the server makes actions, so that each action has a route. A component gives an action to an element with
 * `on`, and `textEditor` gives [text] to an editor (see `rego4k.debugger.components`).
 */
class Action private constructor(val path: String, val key: Key? = null) {
    companion object {
        /** The paths of the routes of the actions, relative to the page. */
        const val COMMANDS = "api/commands"
        const val EDIT = "api/edit"
        const val TABS = "api/tabs"
        const val ADD_MODULE = "api/modules/add"
        const val REMOVE_MODULE = "api/modules/remove"
        const val BREAKPOINTS = "api/breakpoints"
        const val TEXTS = "api/texts"

        /** The [command], for example `api/commands/step_into`. */
        fun command(command: Command) = Action("$COMMANDS/${command.pathName}", keys[command])

        /** Goes back to the editors. */
        val edit = Action(EDIT)

        /** Shows the source of the tab [index]: a module, or the query (`-1`). */
        fun tab(index: Int) = Action("$TABS/$index")

        /** Adds a module, and shows it in the editors. */
        val addModule = Action(ADD_MODULE)

        /** Removes the module of the editors. */
        val removeModule = Action(REMOVE_MODULE)

        /** Colours the new text of the [field], and marks its errors. */
        fun text(field: Field) = Action("$TEXTS/${field.signal}")

        /** Sets or removes the breakpoint on the line [row] of the source that the code view shows. */
        fun breakpoint(row: Int) = Action("$BREAKPOINTS/$row")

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

/** The name of the [Command] in a path, for example `step_into`. */
val Command.pathName: String get() = name.lowercase()

/**
 * A key of the keyboard, as the `key` of a JavaScript `KeyboardEvent`, with the [shift] and [ctrl] modifiers. On a Mac,
 * the Command key is also [ctrl].
 */
data class Key(val key: String, val shift: Boolean = false, val ctrl: Boolean = false) {
    /** The name of the key for a person, for example `Shift+F11`. */
    val label: String get() = listOfNotNull("Ctrl".takeIf { ctrl }, "Shift".takeIf { shift }, key).joinToString("+")
}
