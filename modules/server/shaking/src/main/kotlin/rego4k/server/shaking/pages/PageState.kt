package rego4k.server.shaking.pages

import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str

/**
 * All the state of the tree shaking page, as Datastar signals: the name of the [bundle], the [entrypoints] as the user
 * types them, the index of the [file] in the code view, and the [view] of the file. The server keeps no state: each
 * action sends the signals, and its response patches them.
 */
data class PageState(val bundle: String, val entrypoints: String, val file: Int, val view: View) {
    /** The entrypoints in the text, for example `authz/allow authz/deny`: the parts between spaces and commas. */
    val entrypointList: List<String> get() = entrypoints.split(' ', ',', '\n', '\t').filter { it.isNotEmpty() }

    /** The JSON of the signals, as `data-signals` and a patch of the signals give them. */
    fun json(): String = JsonWriter.write(
        Obj.of(BUNDLE to Str(bundle), ENTRYPOINTS to Str(entrypoints), FILE to Num(file), VIEW to Str(view.signal)),
        escapeHtml = false,
    ).toString()

    companion object {
        const val BUNDLE = "bundle"
        const val ENTRYPOINTS = "entrypoints"
        const val FILE = "file"
        const val VIEW = "view"

        /** The state in the JSON of the signals of an action. If the JSON has no such signals, this throws an [IllegalArgumentException]. */
        fun of(json: String): PageState {
            val signals = JsonReader.parse(json) as? Obj ?: throw IllegalArgumentException("the signals are not an object")
            fun text(name: String) = (signals[name] as? Str)?.value ?: throw IllegalArgumentException("the signals have no $name")
            return PageState(
                text(BUNDLE),
                text(ENTRYPOINTS),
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
