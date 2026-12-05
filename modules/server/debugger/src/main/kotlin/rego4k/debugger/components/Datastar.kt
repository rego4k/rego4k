package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.HTMLTag
import kotlinx.html.HtmlBlockTag
import kotlinx.html.Tag
import kotlinx.html.TagConsumer
import kotlinx.html.visit
import rego4k.debugger.models.Action
import rego4k.debugger.models.Field
import rego4k.debugger.models.Key
import rego4k.debugger.models.Toggle

// The Datastar attributes that a component gives to its elements. Only these functions write the attributes of the
// actions and the fields, so that each component sends the requests that the server expects.

/**
 * A click on this element starts the [action]: a Datastar `@post` with all the signals. If the action has a key, the
 * key starts the action too, from any place in the page.
 */
fun Tag.on(action: Action) {
    val post = "@post('${action.path}')"
    attributes["data-on:click"] = post
    action.key?.let { attributes["data-on:keydown__window"] = "${pressed(it)} && (evt.preventDefault(), $post)" }
}

/** This `input` or `textarea` shows the text of the [field], and a change of the text changes the field. */
fun Tag.bind(field: Field) {
    attributes["data-bind"] = field.signal
}

/** A click on this element opens the [toggle] if it is closed, or closes it if it is open, in the browser. */
fun Tag.toggle(toggle: Toggle) {
    attributes["data-on:click"] = "${signal(toggle)} = !${signal(toggle)}"
}

/** A click on this element opens the [toggle] if [open], or closes it, in the browser. For example a tab. */
fun Tag.choose(toggle: Toggle, open: Boolean) {
    attributes["data-on:click"] = "${signal(toggle)} = $open"
}

/** The element shows only while each of the [toggles] is open. */
fun Tag.shownWhen(toggles: List<Toggle>) {
    if (toggles.isNotEmpty()) attributes["data-show"] = toggles.joinToString(" && ") { signal(it) }
}

/** The element shows only while the [toggle] is [open], or only while it is closed. */
fun Tag.shownWhen(toggle: Toggle, open: Boolean = true) {
    attributes["data-show"] = if (open) signal(toggle) else "!${signal(toggle)}"
}

/** The element has the [cssClass] only while the [toggle] is [open], or only while it is closed. */
@JvmOverloads fun Tag.classWhen(cssClass: String, toggle: Toggle, open: Boolean = true) {
    attributes["data-class:$cssClass"] = if (open) signal(toggle) else "!${signal(toggle)}"
}

/** The Datastar signal of the state of the [toggle]: its key in the signal `open`. */
private fun signal(toggle: Toggle) = "\$open.${toggle.name}"

/**
 * When this element shows, the browser scrolls the nearest box around it that can scroll, so that the element is in
 * view. It does not scroll the page or the other boxes around it, as `Element.scrollIntoView` does, so the toolbar of
 * the page stays in view. The function writes the web component `<scroll-into-view>` (`scroll-into-view.js`) as a
 * hidden child of this element, so a page with it loads that script of the debugger.
 */
fun FlowContent.scrollIntoView() {
    webComponent(SCROLL_INTO_VIEW) { attributes["hidden"] = "" }
}

/**
 * When this element shows, the browser scrolls the page, so that the element starts at the top of the window. If the
 * whole element is in view, the page does not scroll. For example, the source of a replay on a phone, below the
 * navigation of a host. The function writes the web component of [scrollIntoView] with the attribute `page`.
 */
fun FlowContent.scrollPageIntoView() {
    webComponent(SCROLL_INTO_VIEW) {
        attributes["hidden"] = ""
        attributes["page"] = ""
    }
}

/** When this element shows in a narrow window, where the parts of an IDE stack (see `sources.css`), the [toggle] closes. */
fun Tag.closeWhenNarrow(toggle: Toggle) {
    attributes["data-init"] = "matchMedia('(max-width: 900px)').matches && (${signal(toggle)} = false)"
}

/** The tag of the web component of [scrollIntoView] and [scrollPageIntoView]. */
const val SCROLL_INTO_VIEW = "scroll-into-view"

/** The JavaScript condition that the `KeyboardEvent` `evt` is the [key]. */
private fun pressed(key: Key): String = listOf(
    "evt.key === '${key.key}'",
    if (key.shift) "evt.shiftKey" else "!evt.shiftKey",
    if (key.ctrl) "(evt.ctrlKey || evt.metaKey)" else "!(evt.ctrlKey || evt.metaKey)",
).joinToString(" && ")

/**
 * The element of a web component of Rocket, the components of Datastar, with the tag [tagName], for example
 * `rego-editor`. The server writes its children and its attributes. The script of the component defines the tag in the
 * browser, for example `rego-editor.js` of the debugger.
 */
class WebComponent(tagName: String, consumer: TagConsumer<*>) :
    HTMLTag(tagName, consumer, emptyMap(), inlineTag = false, emptyTag = false), HtmlBlockTag

/** Writes the element of the web component with the [tagName] and the CSS [classes], with the children of [block]. */
fun FlowContent.webComponent(tagName: String, classes: String? = null, block: WebComponent.() -> Unit) =
    WebComponent(tagName, consumer).visit {
        classes?.let { attributes["class"] = it }
        block()
    }
