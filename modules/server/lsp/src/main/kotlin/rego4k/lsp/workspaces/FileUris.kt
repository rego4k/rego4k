package rego4k.lsp.workspaces

import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Path

/**
 * The one form of the URI of a file, so that the workspace never has the same file two times. The form is the form of
 * `Path.toUri`, without `.` and `..` segments. For example, `file:/a/b.rego`, `file:///a/%62.rego` and
 * `file:///a/c/../b.rego` all give `file:///a/b.rego`.
 *
 * A URI that does not name a local file stays as it is, for example `untitled:Untitled-1` or a `file:` URI with a host.
 */
fun normalizedUri(uri: String): String {
    val parsed = try {
        URI(uri)
    } catch (_: URISyntaxException) {
        return uri
    }
    if (parsed.scheme != "file") return uri
    val path = try {
        Path.of(parsed)
    } catch (_: IllegalArgumentException) {
        return uri
    }
    return path.normalize().toUri().toString()
}
