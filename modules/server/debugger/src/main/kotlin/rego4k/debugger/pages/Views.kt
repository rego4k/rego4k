package rego4k.debugger.pages

import rego4k.debugger.components.Part
import rego4k.evaluator.tracers.TraceEvent
import rego4k.optins.Rego4kVolatile

/**
 * The key of the content of each large part of the page in a replay of the [state]: the code view, the input, the data,
 * the output document, the result, the catalog and the tools. Two states with the same key give the same content of the part. The server
 * keeps no state: the page sends the keys of what it shows in the signal `views`, and the response of a command
 * patches only the parts whose key changes. The other parts are small, and each response patches them.
 *
 * A key is the hash of the values that the part shows, as hexadecimal text. The input and the data are the same in
 * each step of a replay, so only their highlights are in the keys. Two contents with the same hash are possible but
 * rare (one in 2^32): then the part keeps the content of the step before, until the next change of its key.
 */
@Rego4kVolatile fun views(state: PageState): Map<Part, String> {
    val signals = state.signals
    val snapshot = state.replayed?.snapshot ?: return emptyMap()
    val examined = snapshot.read?.examined
    val skipped = (snapshot.event as? TraceEvent.Index)?.skipped
    return mapOf(
        Part.SOURCE to key(signals.focus, signals.source, snapshot.location, signals.breakpoints, skipped),
        Part.INPUT to key(snapshot.read),
        Part.DATA to key(examined?.takeIf { it.root == "data" }),
        Part.OUTPUT to key(snapshot.output, snapshot.changed),
        Part.RESULT to key(snapshot.status.name, snapshot.results),
        Part.CATALOG to key(signals.bundle),
        Part.TOOLS to key(state.tool),
    )
}

/** The hash of the [values] as hexadecimal text. */
private fun key(vararg values: Any?): String = values.toList().hashCode().toUInt().toString(16)
