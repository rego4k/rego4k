package rego4k.debugger.pages

import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import java.io.File

/**
 * The files of the page of the debugger: `index.html`, `debugger.css` and `debugger.js`. They are in [directory],
 * next to this Kotlin file. The server reads a file at each request, so a change of a file shows when the browser loads
 * the page again.
 */
class Pages {
    private val directory = File(DIRECTORY)

    init {
        require(directory.resolve("index.html").isFile) { "the pages are not in $directory: start the debugger in the directory of its module" }
    }

    /** The response with the file [name] of the page. */
    fun response(name: String): Response =
        Response(OK).header("Content-Type", contentType(name)).body(directory.resolve(name).readText())
}

private fun contentType(name: String) = when (name.substringAfterLast('.')) {
    "html" -> "text/html; charset=utf-8"
    "css" -> "text/css; charset=utf-8"
    else -> "text/javascript; charset=utf-8"
}

/** The directory of the pages. Gradle runs the tests and the `run` task in the directory of the module. */
private const val DIRECTORY = "src/main/kotlin/rego4k/debugger/pages"
