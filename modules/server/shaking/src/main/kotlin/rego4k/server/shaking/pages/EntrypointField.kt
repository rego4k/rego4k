package rego4k.server.shaking.pages

import kotlinx.html.FlowContent
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.li
import kotlinx.html.span
import kotlinx.html.title
import kotlinx.html.ul
import rego4k.debugger.components.on
import rego4k.debugger.models.Action

/**
 * The field of the entrypoints, with the id `entrypoint-field`: a chip for each entrypoint of the [state], with a button
 * that removes it, the input of a new entrypoint, the button that adds it, and the button that shakes the bundle. The
 * buttons are at the end of the field, so that the parts look like one control. If the state has no entrypoints, the
 * button **Shake** is disabled. The actions that add and remove an entrypoint replace only this element.
 */
fun FlowContent.entrypointField(state: PageState) {
    div("entrypoint-field") {
        id = "entrypoint-field"
        ul("chips") {
            id = "entrypoints"
            state.entrypoints.forEachIndexed { index, entrypoint ->
                li("chip") {
                    span("name") { +entrypoint }
                    button(classes = "remove") {
                        id = "remove-$index"
                        title = "Remove $entrypoint"
                        attributes["aria-label"] = "Remove $entrypoint"
                        on(Action("${ShakingPage.REMOVE}/$index"))
                        +"×"
                    }
                }
            }
        }
        input {
            id = "entrypoint"
            placeholder = if (state.entrypoints.isEmpty()) "Add an entrypoint" else "Add another"
            title = "The path of an entrypoint, as opa build -e takes it. Press Enter to add it."
            attributes["list"] = "entrypoint-list"
            attributes["data-bind"] = PageState.ENTRYPOINT
            attributes["data-on:keydown"] = "evt.key === 'Enter' && @post('${ShakingPage.ADD}')"
        }
        button(classes = "add") {
            id = "add"
            title = "Add the entrypoint"
            attributes["aria-label"] = "Add the entrypoint"
            on(Action(ShakingPage.ADD))
            +"+"
        }
        button(classes = "shake") {
            id = "shake"
            title = "Show what tree shaking does to each file, for all the entrypoints"
            disabled = state.entrypoints.isEmpty()
            on(Action(ShakingPage.SHAKE))
            +"Shake"
        }
    }
}
