package rego4k.lsp.formats

import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextEdit
import rego4k.errors.RegoException
import rego4k.formatter.FormatException
import rego4k.formatter.Formatter
import rego4k.lsp.workspaces.SourceFile

/**
 * The edits that format [file] as `opa fmt` does: one edit that replaces the whole text. A file that is already
 * formatted gets no edit. A file that does not parse, or that the formatter cannot format, also gets no edit: the
 * diagnostics show its errors.
 */
fun formatEdits(file: SourceFile): List<TextEdit> {
    val formatted = try {
        Formatter.format(file.text, file.uri)
    } catch (_: RegoException) {
        return emptyList()
    } catch (_: FormatException) {
        return emptyList()
    }
    if (formatted == file.text) return emptyList()
    return listOf(TextEdit(Range(file.position(0), file.position(file.text.length)), formatted))
}
