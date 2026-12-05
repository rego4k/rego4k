package rego4k.debugger.scripts

import kotlinx.html.FlowContent
import kotlinx.html.hidden
import kotlinx.html.p
import rego4k.debugger.components.webComponent

/**
 * A failure of the request of an action of a page, and the [message] that says what to do. The web component
 * `<request-failure>` ([Script.REQUEST_FAILURE]) shows the message of the failure.
 */
enum class RequestFailure(val message: String) {
    /** The server has too many requests: the status is 429 or 503. */
    BUSY("The server is busy. Try again in a few seconds."),

    /** The server does not answer. Datastar sends the request again. */
    OFFLINE("The server does not answer. The page tries again."),

    /** The server cannot read the request, or fails. For example, the page is older than the server. */
    REJECTED("The server did not accept the request. Copy your changes, then reload the page."),
}

/**
 * Writes the web component `<request-failure>` with the message of each [RequestFailure]. Put it one time in each page
 * with actions, outside the elements that the actions patch. The page of the debugger and the tree shaking page have it.
 */
fun FlowContent.requestFailure() {
    webComponent("request-failure") {
        attributes["role"] = "alert"
        for (failure in RequestFailure.entries) {
            p {
                attributes["data-failure"] = failure.name.lowercase()
                hidden = true
                +failure.message
            }
        }
    }
}
