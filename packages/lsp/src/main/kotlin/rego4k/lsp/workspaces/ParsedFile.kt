package rego4k.lsp.workspaces

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.errors.RegoException

/**
 * A [SourceFile] and the result of its parse: the [module], or the [error] of the parser.
 * The name of the module is the URI of the file, so each error of the compiler gives the URI of its file.
 */
class ParsedFile private constructor(val source: SourceFile, val module: Module?, val error: RegoException?) {
    companion object {
        fun parse(source: SourceFile, rego: Rego): ParsedFile =
            try {
                ParsedFile(source, rego.parse(RegoFileName(source.uri), RegoFile(source.text)), null)
            } catch (e: RegoException) {
                ParsedFile(source, null, e)
            }
    }
}
