package rego4k.lsp.workspaces

import rego4k.Rego
import rego4k.ast.Module
import rego4k.errors.RegoException

/**
 * A [SourceFile] and the result of its parse: the [module], or the [error] of the parser.
 * The name of the module is the URI of the file, so each error of the compiler gives the URI of its file.
 *
 * The constructor is private, because the module and the error must come from a parse of the source. `parse` makes it.
 */
class ParsedFile private constructor(val source: SourceFile, val module: Module?, val error: RegoException?) {
    companion object {
        fun parse(source: SourceFile, rego: Rego): ParsedFile =
            try {
                ParsedFile(source, rego.parser.parseModule(source.text, source.uri), null)
            } catch (e: RegoException) {
                ParsedFile(source, null, e)
            }
    }
}
