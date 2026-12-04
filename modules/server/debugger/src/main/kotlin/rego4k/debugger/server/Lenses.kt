package rego4k.debugger.server

import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.lens.Path
import org.http4k.lens.Query
import org.http4k.lens.datastarEvents
import org.http4k.lens.int
import org.http4k.lens.string
import rego4k.debugger.models.Field
import rego4k.debugger.models.pathName
import rego4k.debugger.replays.Command
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.readSignals
import rego4k.debugger.signals.writeSignals
import rego4k.optins.Rego4kVolatile

// The typed lenses of the API of the debugger. A request that a lens cannot read gets the status 400.

/** The body of each action: all the signals of the page, as Datastar sends them (see `SignalsJson.kt`). */
@Rego4kVolatile val signals = Body.string(ContentType.APPLICATION_JSON, "All the Datastar signals of the page")
    .map(::readSignals, ::writeSignals).toLens()

/** The body of each response of an action: Datastar events that patch the signals and the page. */
@Rego4kVolatile val events = Body.datastarEvents().toLens()

/** The command in the path, for example `step_into`. */
@Rego4kVolatile val command = Path.map(
    { name -> Command.entries.firstOrNull { it.pathName == name } ?: throw IllegalArgumentException("no command $name") },
    Command::pathName,
).of("command", "The command: ${Command.entries.joinToString(", ") { it.pathName }}")

/** The index of a file in the path, or -1 for the query. */
@Rego4kVolatile val file = Path.int().of("index", "The index of a file, or ${Signals.QUERY} for the query")

/** The number of a step of the replay in the path, from 1. */
@Rego4kVolatile val step = Path.int().of("step", "The number of a step of the replay, from 1")

/** The name of a bundle of the catalog in the path. */
@Rego4kVolatile val bundle = Path.of("name", "The name of a bundle of the catalog")

/** The index of an entrypoint of the page in the path. */
@Rego4kVolatile val entrypoint = Path.int().of("index", "The index of an entrypoint: the example entrypoints of the bundle, then the packages of the modules")

/** The name of a tool of the debugger in the path, for example `test`. */
@Rego4kVolatile val tool = Path.of("name", "The name of a tool of the debugger")

/** The index of an example input of the files in the path. */
@Rego4kVolatile val example = Path.int().of("index", "The index of an example input of the files")

/** The name of a bundle of the catalog, for the page. */
@Rego4kVolatile val bundleName = Query.optional("bundle", "The name of a bundle of the catalog")

/** The query of the page, for example `data.billing.allow`. */
@Rego4kVolatile val query = Query.optional("query", "The Rego query")

/** The input of the page, as JSON text. */
@Rego4kVolatile val input = Query.optional("input", "The input document, as JSON text")

/** The index of a folder of the explorer in the path. */
@Rego4kVolatile val folder = Path.int().of("index", "The index of a folder of the explorer, in the order of the paths of the folders")

/** The fields with colours. */
private val COLOURED = listOf(Field.QUERY, Field.EDITOR, Field.INPUT)

/** A field with colours in the path, for example `editor`: the query, the module of the editor, the input or the data. */
@Rego4kVolatile val text = Path.map(
    { name -> COLOURED.firstOrNull { it.signal == name } ?: throw IllegalArgumentException("no field $name with colours") },
    Field::signal,
).of("field", "The field: ${COLOURED.joinToString(", ") { it.signal }}")

/** The row of a line of the code view in the path, from 1. */
@Rego4kVolatile val row = Path.int().of("row", "The line in the source of the tab, from 1")

/** The index of a breakpoint in the path, in the order of the files and the rows of the breakpoints. */
@Rego4kVolatile val breakpoint = Path.int().of("index", "The index of a breakpoint, in the order of the files and the rows")
