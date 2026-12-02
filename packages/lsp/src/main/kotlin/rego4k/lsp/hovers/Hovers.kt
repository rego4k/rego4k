package rego4k.lsp.hovers

import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.MarkupContent
import org.eclipse.lsp4j.MarkupKind
import rego4k.ast.Rule
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.lsp.indexes.Index
import rego4k.lsp.resolution.Definition
import rego4k.lsp.resolution.Occurrence
import rego4k.lsp.resolution.Target
import rego4k.values.Obj
import rego4k.values.Str

/** The hover of the name at [occurrence], in Markdown, or null if the editor has nothing to show. */
fun hover(occurrence: Occurrence, index: Index, builtins: Builtins): Hover? {
    val text = when (val target = occurrence.target) {
        is Target.LocalVar -> "local var `${target.name}`"
        is Target.BuiltinFunction -> builtins[target.name]?.let(::builtinText)
        is Target.DataPath -> dataText(target, index.dataDefinitions(target.keys))
    } ?: return null
    return Hover(MarkupContent(MarkupKind.MARKDOWN, text), occurrence.range)
}

/**
 * The signature of a builtin, with OPA's names of its args and of its result, for example:
 * ```
 * ys := split(x, delimiter)
 * ```
 * then the description of the builtin as a paragraph, if it has one, and the type of each arg and of the result. A builtin
 * without names shows only the types.
 */
private fun builtinText(builtin: Builtin): String {
    val type = builtin.type
    val names = type.names
    val args = type.args.indices.map { names.getOrNull(it) ?: type.args[it].toString() }
    val result = names.getOrNull(type.args.size)
    val call = "${builtin.name}(${args.joinToString(", ")})"
    val lines = listOf("```rego", if (result != null) "$result := $call" else call, "```") +
        listOfNotNull(builtin.description?.let { "\n$it\n" }) +
        type.args.indices.mapNotNull { i -> names.getOrNull(i)?.let { "- `$it`: `${type.args[i]}`" } } +
        listOfNotNull(type.result?.let { "\nReturns ${result?.let { "`$it`: " }.orEmpty()}`$it`" })
    return lines.joinToString("\n")
}

/**
 * The rules or the packages of a data path: the kind and the path, the first line of each definition, and the title and the
 * description of the `# METADATA` blocks of the rules.
 */
private fun dataText(target: Target.DataPath, definitions: List<Definition>): String? {
    val rules = definitions.filterIsInstance<Definition.Rule>()
    if (rules.isEmpty()) {
        val packages = definitions.filterIsInstance<Definition.Package>().filter { it.path == target.keys }
        return if (packages.isEmpty()) null else "package `${target}` (${packages.size} ${if (packages.size == 1) "module" else "modules"})"
    }
    val heads = rules.map { definition ->
        val span = definition.rule.span!!
        definition.file.text.substring(span.start, span.end).lineSequence().first()
    }
    val docs = rules.flatMap { it.rule.annotations }.flatMap { annotation ->
        val value = annotation.value as? Obj
        listOfNotNull((value?.get("title") as? Str)?.value?.let { "**$it**" }, (value?.get("description") as? Str)?.value)
    }
    // A `default` rule comes first in the source, but the kind of the other rules is the better title.
    val main = rules.firstOrNull { it.rule is Rule.Defined } ?: rules.first()
    return (listOf("${main.kindName} `${main.path.joinToString(".")}`", "```rego") + heads.distinct() + "```" + docs).joinToString("\n")
}
