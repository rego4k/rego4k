package rego4k.lsp.diagnostics

import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.jsonrpc.messages.Either
import rego4k.Rego
import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.lsp.workspaces.ParsedFile

/**
 * The diagnostics of each of the [files], by URI. Each file has a list, which is empty if the file has no errors.
 *
 * The compiler needs all the modules of a policy. Thus, if each file parses, the diagnostics are the errors of the
 * compile of all the modules, with OPA's messages. If a file does not parse, the diagnostics are only the parse errors.
 * Without the module of that file, a compile can give errors that are not correct, for example for a call of a function
 * of that file.
 *
 * A diagnostic has the message of the error and its details, for example the types of a type error. The details of a
 * parse error are the line of the source and a `^` below the error. The editor shows the range, so the diagnostic does not repeat them.
 */
fun diagnostics(files: List<ParsedFile>, rego: Rego): Map<String, List<Diagnostic>> {
    val parseErrors = files.mapNotNull { it.error }.flatMap { it.errors }
    val errors = parseErrors.ifEmpty {
        try {
            rego.compileModules(files.map { it.module!! })
            emptyList()
        } catch (e: RegoException) {
            e.errors
        }
    }
    val sources = files.associate { it.source.uri to it.source }
    // An error without a location, for example "error limit reached", gets the location of the error before it.
    var last: Location? = null
    val located = errors.mapNotNull { error -> (error.location ?: last)?.let { location -> last = location; error to location } }
    val byUri = located.filter { (_, location) -> location.file in sources }.groupBy({ (_, location) -> location.file }) { (error, location) ->
        val message = if (error.code == RegoException.PARSE || error.details == null) error.message else "${error.message}\n${error.details}"
        Diagnostic(sources.getValue(location.file).range(location), message, DiagnosticSeverity.Error, "rego4k").apply { code = Either.forLeft(error.code) }
    }
    return sources.keys.associateWith { byUri[it].orEmpty() }
}
