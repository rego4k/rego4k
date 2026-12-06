package rego4k.debugger.pages

import kotlinx.html.div
import kotlinx.html.html
import kotlinx.html.id
import kotlinx.html.script
import kotlinx.html.stream.createHTML
import kotlinx.html.unsafe
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.components.DebuggerComponents
import rego4k.debugger.components.PageElements
import rego4k.debugger.components.PageFrame
import rego4k.debugger.components.Part
import rego4k.debugger.components.Parts
import rego4k.debugger.components.errors
import rego4k.debugger.colours.Colours
import rego4k.debugger.models.Field
import rego4k.debugger.models.PageModel
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.writeSignals
import rego4k.debugger.scripts.Script
import rego4k.debugger.scripts.requestFailure
import rego4k.optins.Rego4kVolatile
import rego4k.debugger.tools.DebuggerTool

/**
 * The HTML of the page of the debugger, with the [components] and the bundles of the [catalog], if there is one, in
 * the [frame], with a button for each of the [tools]. The debugger gives the frame its elements: in the `head` the Datastar client, the colours and the
 * styles, and in the `body` an element with the signals around the element with the id [ID] that holds the layout of
 * the components. Each response of an action patches only the elements of the debugger (see [element] and [parts]), so
 * the parts of the frame stay.
 */
@Rego4kVolatile class Pages(
    private val components: DebuggerComponents,
    private val colours: Colours,
    private val catalog: BundleCatalog?,
    private val frame: PageFrame,
    private val tools: List<DebuggerTool>,
) {
    /** The models of the parts of the page in the [state]. */
    fun model(state: PageState): PageModel = pageModel(state, colours, catalog, tools)

    /** The whole page in the [state]. */
    fun document(state: PageState): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        val model = model(state)
        val elements = PageElements(
            title = "Debugger",
            head = {
                for (script in Script.entries) script(type = "module", src = script.fileName) {}
                with(components) { styles() }
            },
            content = {
                val initialViews = if (state.replayed != null) views(state).map { (part, key) -> part.name.lowercase() to key }.toMap() else state.signals.views
                div(classes = SIGNALS) {
                    attributes["data-signals"] = writeSignals(state.signals.copy(views = initialViews, open = model.open))
                    unsafe { +element(model) }
                    requestFailure()
                }
            },
        )
        frame.page(this, elements)
    }

    /** The element with the id [ID] with the [model] of the page. */
    fun element(model: PageModel): String = createHTML(prettyPrint = false).div {
        id = ID
        with(components) { layout(Parts(components, model)) }
    }

    /**
     * The [parts] with the [model] of the page, each in its element with its id, for a patch of these elements. The
     * parts that a layout does not place have no element in the page, and the client ignores their patch.
     */
    fun parts(model: PageModel, parts: Collection<Part>): String {
        val all = Parts(components, model)
        return parts.joinToString("") { part -> createHTML(prettyPrint = false).div { with(all) { render(part) } }.removePrefix("<div>").removeSuffix("</div>") }
    }

    /** The errors of the editor of the [field] in the [signals]: the element that a change of the text patches (see `textEditor`). */
    fun text(signals: Signals, field: Field): String {
        val text = when (field) {
            Field.QUERY -> colours.query(signals.query, readOnly = !signals.editing)
            Field.EDITOR -> colours.file(signals.edited)
            Field.INPUT -> colours.json(field, "the input", signals.input, readOnly = false)
            Field.PATH -> throw IllegalArgumentException("the path has no colours")
        }
        return createHTML(prettyPrint = false).div { errors(components, text) }.removePrefix("<div>").removeSuffix("</div>")
    }

    companion object {
        /** The class of the element that holds the signals of the page and the element [ID]. Its style fills its box. */
        const val SIGNALS = "debugger-signals"

        /** The id of the element that holds the layout. */
        const val ID = "debugger"
    }
}
