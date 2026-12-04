package rego4k.server.shaking.pages

import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import java.net.URLEncoder
import kotlin.text.Charsets.UTF_8

/**
 * All the state of the tree shaking page, as Datastar signals: the name of the [bundle], the [entrypoints] that the page
 * shakes, the text of the field of a new [entrypoint], the index of the [file] in the code view, and the [view] of the
 * file. The server keeps no state: each action sends the signals, and its response patches them.
 */
data class PageState(val bundle: String, val entrypoints: List<String>, val entrypoint: String, val file: Int, val view: View) {
    /**
     * The state with the entrypoints of the field added to [entrypoints], and an empty field. The field can hold more
     * than one entrypoint (see [entrypointsIn]). The state ignores an entrypoint that it has already.
     */
    fun added(): PageState = copy(entrypoints = (entrypoints + entrypointsIn(entrypoint)).distinct(), entrypoint = "")

    /** The state without the entrypoint at the [index] of [entrypoints]. An index outside the list changes nothing. */
    fun removed(index: Int): PageState = copy(entrypoints = entrypoints.filterIndexed { i, _ -> i != index })

    /**
     * The relative URL of the page in this state, for example `?bundle=billing&entrypoint=billing/allow&file=0&view=dry-run`.
     * It has the parameter `entrypoint` one time for each entrypoint. Thus a link reproduces the view.
     */
    fun url(): String = (listOf(BUNDLE to bundle) + entrypoints.map { ENTRYPOINT to it } + listOf(FILE to "$file", VIEW to view.signal))
        .joinToString("&", prefix = "?") { (name, value) -> "$name=${URLEncoder.encode(value, UTF_8).replace("%2F", "/")}" }

    /** The JSON of the signals, as `data-signals` and a patch of the signals give them. */
    fun json(): String = JsonWriter.write(
        Obj.of(
            BUNDLE to Str(bundle),
            ENTRYPOINTS to Arr(entrypoints.map(::Str)),
            ENTRYPOINT to Str(entrypoint),
            FILE to Num(file),
            VIEW to Str(view.signal),
        ),
        escapeHtml = false,
    ).toString()

    companion object {
        const val BUNDLE = "bundle"
        const val ENTRYPOINTS = "entrypoints"
        const val ENTRYPOINT = "entrypoint"
        const val FILE = "file"
        const val VIEW = "view"

        /** The entrypoints in a [text], for example `authz/allow authz/deny`: the parts between spaces and commas. */
        fun entrypointsIn(text: String): List<String> = text.split(' ', ',', '\n', '\r', '\t').filter { it.isNotEmpty() }

        /** The state in the JSON of the signals of an action. If the JSON has no such signals, this throws an [IllegalArgumentException]. */
        fun of(json: String): PageState {
            val signals = JsonReader.parse(json) as? Obj ?: throw IllegalArgumentException("the signals are not an object")
            fun text(name: String) = (signals[name] as? Str)?.value ?: throw IllegalArgumentException("the signals have no $name")
            val entrypoints = (signals[ENTRYPOINTS] as? Arr)?.map { (it as? Str)?.value ?: throw IllegalArgumentException("an entrypoint is not a string") }
            return PageState(
                text(BUNDLE),
                entrypoints ?: throw IllegalArgumentException("the signals have no $ENTRYPOINTS"),
                text(ENTRYPOINT),
                (signals[FILE] as? Num)?.toIntOrNull() ?: throw IllegalArgumentException("the signals have no $FILE"),
                View.of(text(VIEW)) ?: throw IllegalArgumentException("the signals have no valid $VIEW"),
            )
        }
    }
}

/** How the code view shows a file. */
enum class View(val signal: String, val label: String) {
    /** The original text, with each deleted line marked and each added line. */
    DRY_RUN("dry-run", "Dry run"),

    /** The text of the shaken bundle. */
    SHAKEN("shaken", "Shaken"),
    ;

    companion object {
        /** The view with the [signal], or null. */
        fun of(signal: String): View? = entries.firstOrNull { it.signal == signal }
    }
}
