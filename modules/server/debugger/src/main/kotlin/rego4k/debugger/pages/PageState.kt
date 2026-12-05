package rego4k.debugger.pages

import rego4k.debugger.models.Toggle
import rego4k.debugger.recordings.Snapshot
import rego4k.debugger.signals.Signals
import rego4k.debugger.models.ToolOutput
import rego4k.optins.Rego4kVolatile
import rego4k.sources.reads.Read
import rego4k.values.Value

/**
 * What the page shows: the [signals], the [error] of the last request if it had one, and the step of the replay, or
 * null while the page edits. The [notice] is a message of the last request that is not an error, for example the
 * files that a save wrote. The [tool] is the output of the tool that the last request ran, or null.
 */
class PageState @JvmOverloads constructor(val signals: Signals, val error: String?, val replayed: Replayed?, val notice: String? = null, val tool: ToolOutput? = null)

/** The [snapshot] of a replay with the [input] and the [data], and the [reads] of the documents by the whole query. */
class Replayed @JvmOverloads constructor(val input: Value?, val data: Value, val snapshot: Snapshot, val reads: List<Read> = emptyList())

/**
 * The toggles of a page as the models make them. Each toggle has its state in [open], the signal `open` of the request,
 * or else its first state. A toggle that the page reveals is open, for example a node of the input that holds the
 * part that the current step reads. [states] has the state of each toggle that the models made, for the signal `open`
 * of the response.
 */
@Rego4kVolatile class Toggles(private val open: Map<String, Boolean>) {
    private val made = LinkedHashMap<String, Boolean>()

    val states: Map<String, Boolean> get() = made

    /** The toggle [name]: open if [revealed], else in its state in the request, or [initially] if the request has none. */
    fun toggle(name: String, initially: Boolean, revealed: Boolean = false): Toggle {
        made[name] = revealed || (open[name] ?: initially)
        return Toggle(name)
    }
}
