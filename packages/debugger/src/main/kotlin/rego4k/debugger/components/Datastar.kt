package rego4k.debugger.components

import kotlinx.html.Tag
import rego4k.debugger.models.Action
import rego4k.debugger.models.Field
import rego4k.debugger.models.Key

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

/** The browser scrolls the page or its box, so that this element is in view, when the element shows. */
fun Tag.scrollIntoView() {
    attributes["data-init"] = "el.scrollIntoView({block: 'nearest'})"
}

/**
 * The browser scrolls this box to its end when the box shows, and again for each new [version] of its content, for
 * example a trace with the newest line last. A patch keeps an attribute that does not change, and Datastar runs the
 * expression again only for a new attribute. Thus the expression holds the version.
 */
fun Tag.scrollToEnd(version: Int) {
    attributes["data-init"] = "el.scrollTop = el.scrollHeight; $version"
}

/** The JavaScript condition that the `KeyboardEvent` `evt` is the [key]. */
private fun pressed(key: Key): String = listOf(
    "evt.key === '${key.key}'",
    if (key.shift) "evt.shiftKey" else "!evt.shiftKey",
    if (key.ctrl) "(evt.ctrlKey || evt.metaKey)" else "!(evt.ctrlKey || evt.metaKey)",
).joinToString(" && ")
