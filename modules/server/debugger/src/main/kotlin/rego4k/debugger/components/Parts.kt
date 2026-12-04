package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.id
import rego4k.debugger.models.LayoutToggles
import rego4k.debugger.models.PageModel
import rego4k.optins.Rego4kVolatile

/**
 * The parts of the [page], for [DebuggerComponents.layout]. Each function renders its part with the [components], at
 * the place where the layout calls it. Thus a layout places the parts, and the components of the parts render them.
 *
 * ```
 * override fun FlowContent.layout(parts: Parts) = with(parts) {
 *     toolbar()
 *     div("main") { source(); trace() }
 * }
 * ```
 *
 * Each part is in an element with the id `part-<name>`, for example `part-step`, with the class `part`. In a replay,
 * the response of a command patches only the parts that the command can change (see [Part]). Thus a layout places each
 * part one time.
 */
class Parts @Rego4kVolatile constructor(private val components: DebuggerComponents, private val page: PageModel) {
    /**
     * True in a replay, and false while the page edits. A layout can show the panels of a replay (the step, the
     * bindings, the documents, the result and the trace) only in a replay.
     */
    val replaying: Boolean get() = page.code != null

    /** True if the debugger has a catalog of bundles. Then a layout can show the bundles and the files in two tabs. */
    val catalogued: Boolean get() = page.catalog != null

    /** The toggles of the layout: the explorer panel, its tabs, and the sections of a replay. */
    val toggles: LayoutToggles get() = page.toggles

    fun FlowContent.toolbar() = part(Part.TOOLBAR) { with(components) { toolbar(page.toolbar) } }

    fun FlowContent.messages() = part(Part.MESSAGES) { with(components) { messages(page.messages) } }

    /** The bundles of the catalog, if the debugger has a catalog. */
    fun FlowContent.catalog() = part(Part.CATALOG) { with(components) { page.catalog?.let { catalog(it) } } }

    fun FlowContent.explorer() = part(Part.EXPLORER) { with(components) { explorer(page.explorer) } }

    /** The code view in a replay, or the editors while the page edits. */
    fun FlowContent.source() = part(Part.SOURCE) {
        with(components) {
            page.code?.let { code(it) }
            page.editors?.let { editors(it) }
        }
    }

    fun FlowContent.step() = part(Part.STEP) { with(components) { step(page.step) } }

    fun FlowContent.bindings() = part(Part.BINDINGS) { with(components) { bindings(page.bindings) } }

    fun FlowContent.input() = part(Part.INPUT) { with(components) { input(page.input) } }

    fun FlowContent.output() = part(Part.OUTPUT) { with(components) { output(page.output) } }

    fun FlowContent.data() = part(Part.DATA) { with(components) { data(page.data) } }

    fun FlowContent.result() = part(Part.RESULT) { with(components) { result(page.result) } }

    fun FlowContent.trace() = part(Part.TRACE) { with(components) { trace(page.trace) } }

    fun FlowContent.breakpoints() = part(Part.BREAKPOINTS) { with(components) { breakpoints(page.breakpoints) } }

    /** The buttons of the tools of the debugger, and the output of the last tool. */
    fun FlowContent.tools() = part(Part.TOOLS) { with(components) { tools(page.tools) } }

    /** Renders the [part] alone, for a patch of its element. */
    @Rego4kVolatile fun FlowContent.render(part: Part) = when (part) {
        Part.TOOLBAR -> toolbar()
        Part.MESSAGES -> messages()
        Part.CATALOG -> catalog()
        Part.EXPLORER -> explorer()
        Part.SOURCE -> source()
        Part.STEP -> step()
        Part.BINDINGS -> bindings()
        Part.INPUT -> input()
        Part.OUTPUT -> output()
        Part.DATA -> data()
        Part.RESULT -> result()
        Part.TRACE -> trace()
        Part.BREAKPOINTS -> breakpoints()
        Part.TOOLS -> tools()
    }

    /** The element of the [part], with its [content]. */
    private fun FlowContent.part(part: Part, content: FlowContent.() -> Unit) = div("part") {
        id = part.id
        content()
    }
}
