package rego4k.debugger.pages

import rego4k.debugger.recordings.Snapshot
import rego4k.debugger.signals.Signals
import rego4k.values.Value

/**
 * What the page shows: the [signals], the [error] of the last request if it had one, and the step of the replay, or
 * null while the page edits. The [notice] is a message of the last request that is not an error, for example the
 * files that a save wrote.
 */
class PageState(val signals: Signals, val error: String?, val replayed: Replayed?, val notice: String? = null)

/** The [snapshot] of a replay with the [input] and the [data]. */
class Replayed(val input: Value?, val data: Value, val snapshot: Snapshot)
