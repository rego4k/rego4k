package rego4k.lsp.outlines

import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.SymbolKind
import rego4k.ast.RuleKind
import rego4k.lsp.resolution.Definition

/**
 * The outline of a file, from the [definitions] in it: its package, with a child for each rule and each function, in the
 * order of the source. The package symbol holds the whole file.
 *
 * ```rego
 * package app                 # package app
 * default allow := false      #     allow: default rule
 * allow if input.admin        #     allow: rule
 * roles contains r if { ... } #     roles: multi-value rule
 * f(x) := x + 1               #     f(x): function
 * ```
 */
fun outline(definitions: List<Definition>): List<DocumentSymbol> {
    val pkg = definitions.filterIsInstance<Definition.Package>().singleOrNull() ?: return emptyList()
    val source = pkg.file
    val rules = definitions.filterIsInstance<Definition.Rule>().map { definition ->
        val head = definition.rule.head
        val name = head.ref.location!!.text.toString() + (head.args?.joinToString(", ", "(", ")") { it.location?.text ?: "_" } ?: "")
        val kind = if (definition.rule.kind == RuleKind.FUNCTION) SymbolKind.Function else SymbolKind.Variable
        DocumentSymbol(name, kind, source.range(definition.rule.span!!), source.range(head.ref.location!!), definition.kindName)
    }
    val range = Range(source.position(0), source.position(source.text.length))
    return listOf(DocumentSymbol("package ${pkg.path.drop(1).joinToString(".")}", SymbolKind.Package, range, pkg.nameRange, null, rules))
}
