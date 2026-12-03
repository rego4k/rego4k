package rego4k.lsp.completions

import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionItemKind
import org.eclipse.lsp4j.Position
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.builtins.Builtins
import rego4k.lsp.hovers.signature
import rego4k.lsp.indexes.Index
import rego4k.lsp.keywords.keywords
import rego4k.lsp.resolution.Definition
import rego4k.lsp.resolution.Globals
import rego4k.lsp.workspaces.SourceFile

/**
 * The completions at [position] in [source], the text of the document now. They depend on the ref before [position]:
 * ```rego
 * allow if {
 *     st|        # the keywords, data and input, the local vars, the rules of the package, the imports and the builtins
 *     data.lib.| # the rules and the packages below data.lib
 *     r.|        # with `import data.lib.roles as r`: the rules below data.lib.roles
 *     time.|     # the builtins time.*
 * }
 * ```
 * The editor filters the items by the word before [position], so the server gives all the items for the ref.
 *
 * While the editor changes a document, the document often does not parse. Thus [index] holds the last parse of each file
 * that gave a module (see `Workspace.lastParsedFiles`). The ref before [position] comes from the text now, and the
 * package, the imports and the local vars of the document come from its last parse.
 */
fun completions(source: SourceFile, position: Position, index: Index, builtins: Builtins): List<CompletionItem> {
    val line = source.text.substring(source.offset(Position(position.line, 0)), source.offset(position))
    val ref = REF.find(line)?.value ?: return emptyList()
    val qualifier = ref.split(".").dropLast(1)
    val globals = index.globals(source.uri)
    val localVars = index.localVarsAt(source.uri, position)
    if (qualifier.isEmpty()) {
        return keywords.map { item(it, CompletionItemKind.Keyword, null) } +
            listOf(item("data", CompletionItemKind.Module, "the data document"), item("input", CompletionItemKind.Module, "the input document")) +
            localVars.map { item(it, CompletionItemKind.Variable, "local var") } +
            globals?.let { globalItems(it, index) }.orEmpty() +
            builtinItems("", builtins)
    }
    val first = qualifier.first()
    // The server does not know the value of a local var, so it has no keys to give.
    if (first in localVars) return emptyList()
    val base = globals?.dataPath(first) ?: listOf("data").takeIf { first == "data" } ?: return builtinItems("${qualifier.joinToString(".")}.", builtins)
    val path = base + qualifier.drop(1)
    return index.definitionsUnder(path).filter { it.path.size > path.size }.map { it.path[path.size] }.distinct().map { dataItem(it, path + it, index) }
}

/**
 * A ref before the cursor: names with a dot after each, and then the start of a name. The text before it is not a part
 * of a ref, so the text `1.` or `f(x).` has no ref.
 */
private val REF = Regex("""(?<![A-Za-z0-9_.])(?:[A-Za-z_][A-Za-z0-9_]*\.)*(?:[A-Za-z_][A-Za-z0-9_]*)?$""")

/** The rules of the package, in each module of the package, and the imports of the module. */
private fun globalItems(globals: Globals, index: Index): List<CompletionItem> =
    globals.ruleNames.map { dataItem(it, globals.packagePath + it, index) } +
        globals.imports.map { item(it.name, CompletionItemKind.Module, "import ${it.dottedPath}") }

/**
 * The item [label] for the data path [keys]: a rule, a function, a package, or a path above rules, for example `roles`
 * for the rules `roles.reader` and `roles.writer`.
 */
private fun dataItem(label: String, keys: List<String>, index: Index): CompletionItem {
    val definitions = index.definitionsUnder(keys).filter { it.path == keys }
    val rules = definitions.filterIsInstance<Definition.Rule>()
    // A `default` rule comes first in the source, but the kind of the other rules is the better detail.
    val rule = rules.firstOrNull { it.rule is Rule.Defined } ?: rules.firstOrNull()
    val path = keys.joinToString(".")
    return when {
        rule != null -> item(label, if (rule.rule.kind == RuleKind.FUNCTION) CompletionItemKind.Function else CompletionItemKind.Field, "${rule.kindName} $path")
        definitions.isNotEmpty() -> item(label, CompletionItemKind.Module, "package $path")
        else -> item(label, CompletionItemKind.Module, path)
    }
}

/**
 * The builtins whose names start with [prefix], without the prefix, with their signatures and their descriptions. The
 * names of OPA's internal builtins start with `internal.`, and a policy does not call them.
 */
private fun builtinItems(prefix: String, builtins: Builtins): List<CompletionItem> =
    builtins.types.keys.filter { it.startsWith(prefix) && !it.startsWith("internal.") }.sorted().map { name ->
        val builtin = builtins[name]!!
        item(name.removePrefix(prefix), CompletionItemKind.Function, signature(builtin)).also { item ->
            builtin.description?.let { item.setDocumentation(it) }
        }
    }

private fun item(label: String, kind: CompletionItemKind, detail: String?) = CompletionItem(label).also {
    it.kind = kind
    it.detail = detail
}
