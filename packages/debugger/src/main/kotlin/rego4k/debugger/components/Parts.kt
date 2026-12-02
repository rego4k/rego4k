package rego4k.debugger.components

import kotlinx.html.FlowContent
import rego4k.debugger.models.PageModel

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
 */
class Parts internal constructor(private val components: DebuggerComponents, private val page: PageModel) {
    /**
     * True in a replay, and false while the page edits. A layout can show the panels of a replay (the step, the
     * bindings, the documents, the result and the trace) only in a replay.
     */
    val replaying: Boolean get() = page.code != null

    fun FlowContent.toolbar() = with(components) { toolbar(page.toolbar) }

    fun FlowContent.messages() = with(components) { messages(page.messages) }

    /** The bundles of the catalog, if the debugger has a catalog. */
    fun FlowContent.catalog() = with(components) { page.catalog?.let { catalog(it) } }

    fun FlowContent.explorer() = with(components) { explorer(page.explorer) }

    /** The code view in a replay, or the editors while the page edits. */
    fun FlowContent.source() = with(components) {
        page.code?.let { code(it) }
        page.editors?.let { editors(it) }
    }

    fun FlowContent.step() = with(components) { step(page.step) }

    fun FlowContent.bindings() = with(components) { bindings(page.bindings) }

    fun FlowContent.input() = with(components) { input(page.input) }

    fun FlowContent.output() = with(components) { output(page.output) }

    fun FlowContent.data() = with(components) { data(page.data) }

    fun FlowContent.result() = with(components) { result(page.result) }

    fun FlowContent.trace() = with(components) { trace(page.trace) }
}
