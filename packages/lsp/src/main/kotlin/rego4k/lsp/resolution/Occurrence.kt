package rego4k.lsp.resolution

import org.eclipse.lsp4j.Range

/**
 * One name in the source of the file at [uri]: its [range] and its [target]. If [declaration] is true, the name declares
 * the target, for example the name of a rule in its head, or a local var after `some`.
 */
data class Occurrence(val uri: String, val range: Range, val target: Target, val declaration: Boolean)
