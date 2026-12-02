package rego4k.debugger.models

/** The top of the page: the query field ([Field.QUERY]), read-only in a replay ([queryReadOnly]), and the [buttons]. */
class Toolbar(val queryReadOnly: Boolean, val buttons: List<CommandButton>)

/**
 * A button that starts its [action]. The [id] is fixed for each command, for example `step_into`. The [title] tells
 * what the button does, with its key, for example `Step into (F11)`. A button that is not [enabled] has no effect now.
 */
class CommandButton(val id: String, val label: String, val title: String, val action: Action, val enabled: Boolean)
