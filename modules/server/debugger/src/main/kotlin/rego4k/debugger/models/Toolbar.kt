package rego4k.debugger.models

/**
 * The bar above the source: the editor of the [query], read-only in a replay, and the command [buttons]. While the page
 * edits, the [entrypoints] are the entrypoints that the user can choose as the query, in a list that the [choose]
 * toggle opens. In a replay, there are none.
 */
class Toolbar(val query: EditorText, val buttons: List<CommandButton>, val entrypoints: List<EntrypointOption>, val choose: Toggle)

/**
 * An entrypoint at its [path], for example `httpapi/authz/decision`. An [example] entrypoint comes from the manifest of
 * the bundle. The others are the packages of the modules. [select] makes the entrypoint the query.
 */
class EntrypointOption(val path: String, val example: Boolean, val select: Action)

/**
 * A button that starts its [action]. The [id] is fixed for each command, for example `step_into`. The [title] tells
 * what the button does, with its key, for example `Step into (F11)`. A button that is not [enabled] has no effect now.
 */
class CommandButton(val id: String, val label: String, val title: String, val action: Action, val enabled: Boolean)
