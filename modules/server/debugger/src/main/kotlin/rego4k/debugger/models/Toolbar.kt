package rego4k.debugger.models

/** The bar above the source: the editor of the [query], read-only in a replay, and the command [buttons]. */
class Toolbar(val query: EditorText, val buttons: List<CommandButton>)

/**
 * A button that starts its [action]. The [id] is fixed for each command, for example `step_into`. The [title] tells
 * what the button does, with its key, for example `Step into (F11)`. A button that is not [enabled] has no effect now.
 */
class CommandButton(val id: String, val label: String, val title: String, val action: Action, val enabled: Boolean)
