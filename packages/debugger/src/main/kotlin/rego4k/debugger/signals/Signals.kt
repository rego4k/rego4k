package rego4k.debugger.signals

import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Recorded

/**
 * All the state of the page of the debugger, as Datastar signals. The page sends the signals with each request, and the
 * response patches them. The server keeps no state, so any instance of the server can answer any request.
 *
 * - The sources: the [modules], the [query], and the [input] and the [data] as JSON text.
 * - The editors: the page edits the module of the [tab] in two fields, [moduleName] and [editor]. A request saves the
 *   fields into [modules] (see [saved]).
 * - The [breakpoints], and the current [step]: 0 while the page edits, then the number of the step where the replay
 *   pauses. After the last step, [step] is the number of the last step + 1.
 * - The [recorded] values that make each replay give the same steps, or null while the page edits.
 */
data class Signals(
    val modules: List<ModuleSource>,
    val tab: Int,
    val editor: String,
    val moduleName: String,
    val query: String,
    val input: String,
    val data: String,
    val breakpoints: Set<Breakpoint>,
    val step: Int,
    val recorded: Recorded?,
) {
    /** True while the page edits the sources, before a start and after `Edit`. */
    val editing: Boolean get() = step == 0

    /** The source of the [tab]: a module, or the query with the file name "", as in the locations of its steps. */
    val source: ModuleSource get() = modules.getOrNull(tab) ?: ModuleSource("", query)

    /** These signals, with the fields of the editors saved in the module of the [tab] while the page edits. */
    fun saved(): Signals =
        if (editing && tab in modules.indices) copy(modules = modules.replaced(tab, ModuleSource(moduleName, editor))) else this

    /** These signals with the [tab] shown. While the page edits, the editors get the module of the tab. */
    fun showing(tab: Int): Signals {
        val shown = copy(tab = tab)
        return if (editing) shown.copy(editor = shown.source.text, moduleName = shown.source.name) else shown
    }

    /** These signals with the [breakpoint] if they do not have it, or without it if they have it. */
    fun toggled(breakpoint: Breakpoint): Signals =
        copy(breakpoints = if (breakpoint in breakpoints) breakpoints - breakpoint else breakpoints + breakpoint)

    companion object {
        /** The [tab] of the query. Only a replay shows it. */
        const val QUERY_TAB = -1

        /**
         * The signals of a new page with the [modules], the [query], and the [input] and the [data] as JSON text. The
         * page edits the first module. If there is no module, the editors are empty.
         */
        fun of(modules: List<ModuleSource>, query: String, input: String, data: String): Signals {
            val module = modules.firstOrNull() ?: ModuleSource("", "")
            return Signals(modules, 0, module.text, module.name, query, input, data, breakpoints = emptySet(), step = 0, recorded = null)
        }

        /** The signals of a new page: a policy with the rules `allow` and `deny`, an input, the data and a query. */
        val EXAMPLE: Signals = of(
            listOf(ModuleSource("policy.rego", EXAMPLE_POLICY)), "data.app",
            """{"user": {"roles": ["dev", "admin"]}, "items": [{"id": "a", "price": 5}, {"id": "b", "price": 500}]}""",
            """{"admins": ["admin"]}""",
        )
    }
}

/** A module of the page: its file [name] and its source [text]. */
data class ModuleSource(val name: String, val text: String)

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
