package rego4k.debugger.scripts

import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.RoutingHttpHandler
import org.http4k.routing.bind
import rego4k.optins.Rego4kVolatile

/**
 * A script of the pages of the debugger and of the other server modules: the Datastar client with Rocket, or a web
 * component of Rocket. Its file is next to this file, and the build copies it to the classes (see `build.gradle.kts`).
 * Thus the debugger works in any working directory, also in the jar of an application.
 *
 * A page of a server module loads each script, and the module serves each script at the path `/<fileName>` (see
 * [route]), relative to its pages. Thus the `PageFrame` of a host can use each component, for example `<theme-switch>`.
 * Each component imports `./datastar.js`, so each page loads one Datastar.
 */
@Rego4kVolatile enum class Script(val fileName: String) {
    /** Datastar 1.0.5 with Rocket beta.3, with its licence in `datastar-LICENSE.md`. */
    DATASTAR("datastar.js"),

    /** The web component `<rego-editor>` of `textEditor`. */
    REGO_EDITOR("rego-editor.js"),

    /** The web component `<request-failure>` of [requestFailure]. */
    REQUEST_FAILURE("request-failure.js"),

    /** The web component `<scroll-into-view>` of `scrollIntoView`. */
    SCROLL_INTO_VIEW("scroll-into-view.js"),

    /** The web component `<theme-switch>` (see [Themes]). */
    THEME_SWITCH("theme-switch.js");

    /** The text of the script. */
    val text: String = Script::class.java.getResource(fileName)!!.readText()

    /** The route that serves the script at `/<fileName>`, as JavaScript. */
    val route: RoutingHttpHandler
        get() = "/$fileName" bind GET to { Response(OK).header("Content-Type", "text/javascript; charset=utf-8").body(text) }
}
