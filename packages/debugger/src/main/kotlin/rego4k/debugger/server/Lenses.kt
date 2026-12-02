package rego4k.debugger.server

import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.lens.Path
import org.http4k.lens.datastarEvents
import org.http4k.lens.int
import org.http4k.lens.string
import rego4k.debugger.models.Field
import rego4k.debugger.models.pathName
import rego4k.debugger.replays.Command
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.readSignals
import rego4k.debugger.signals.writeSignals

// The typed lenses of the API of the debugger. A request that a lens cannot read gets the status 400.

/** The body of each action: all the signals of the page, as Datastar sends them (see `SignalsJson.kt`). */
internal val signals = Body.string(ContentType.APPLICATION_JSON, "All the Datastar signals of the page")
    .map(::readSignals, ::writeSignals).toLens()

/** The body of each response of an action: Datastar events that patch the signals and the page. */
internal val events = Body.datastarEvents().toLens()

/** The command in the path, for example `step_into`. */
internal val command = Path.map(
    { name -> Command.entries.firstOrNull { it.pathName == name } ?: throw IllegalArgumentException("no command $name") },
    Command::pathName,
).of("command", "The command: ${Command.entries.joinToString(", ") { it.pathName }}")

/** The index of a tab in the path: a module, or -1 for the query. */
internal val tab = Path.int().of("index", "The index of a module, or ${Signals.QUERY_TAB} for the query")

/** The fields with colours. */
private val COLOURED = listOf(Field.QUERY, Field.EDITOR, Field.INPUT, Field.DATA)

/** A field with colours in the path, for example `editor`: the query, the module of the editor, the input or the data. */
internal val text = Path.map(
    { name -> COLOURED.firstOrNull { it.signal == name } ?: throw IllegalArgumentException("no field $name with colours") },
    Field::signal,
).of("field", "The field: ${COLOURED.joinToString(", ") { it.signal }}")

/** The row of a line of the code view in the path, from 1. */
internal val row = Path.int().of("row", "The line in the source of the tab, from 1")
