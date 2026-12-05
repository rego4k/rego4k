package rego4k.lsp.resolution

import org.eclipse.lsp4j.Range
import rego4k.ast.Import

/**
 * One name in the source of the file at [uri]: its [range] and its [target]. If [declaration] is true, the name declares
 * the target, for example the name of a rule in its head, or a local var after `some`.
 *
 * If the name is the name of an [import], the occurrence has the import: an alias in its import, or a var that refers to
 * the import. The last key of the path of an import without an alias is a key of the path, so it does not have the import.
 */
data class Occurrence @JvmOverloads constructor(val uri: String, val range: Range, val target: Target, val declaration: Boolean, val import: Import? = null)
