package rego4k.debugger.signals

/**
 * The most [files], and the most characters in one file, the input or the query ([fileSize]), that the debugger takes
 * in the signals of a page. A debugger on the internet needs limits, because each action sends all the files, and each replay compiles them.
 * If the signals have more, the action does nothing, and the page shows the [exceeded] message.
 *
 * ```
 * val debugger = Debugger(rego, limits = EditorLimits(files = 50, fileSize = 64 * 1024))
 * ```
 */
data class EditorLimits(val files: Int = Int.MAX_VALUE, val fileSize: Int = Int.MAX_VALUE) {
    /** The message for [signals] that have more than the limits, or null if they are in the limits. */
    fun exceeded(signals: Signals): String? {
        val saved = signals.saved()
        if (saved.files.size > files) return "The page has ${saved.files.size} files. The debugger takes at most $files files."
        val large = saved.files.map { it.name to it.text.length } + ("The input" to saved.input.length) + ("The query" to saved.query.length)
        return large.firstOrNull { (_, size) -> size > fileSize }?.let { (name, size) ->
            "$name has $size characters. The debugger takes at most $fileSize characters in a file."
        }
    }

    companion object {
        /** No limits. */
        val NONE = EditorLimits()
    }
}
