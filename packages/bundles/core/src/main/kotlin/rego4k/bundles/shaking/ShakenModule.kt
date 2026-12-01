package rego4k.bundles.shaking

import rego4k.RegoFile
import rego4k.ast.Import
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.values.Str
import rego4k.ast.sources.Span
import rego4k.ast.traversals.terms

/**
 * The source text of [file] (parsed as [module]) with only the rules whose spans are in [kept].
 * If no rule is in [kept], returns null, or only the package declaration if [keepPackage] is true.
 *
 * The text has these parts, with a blank line between them:
 * 1. The text from the start of the file to the end of the `package` declaration.
 * 2. The imports that the kept rules use, and the imports of `future` and `rego`, which change the language.
 * 3. Each kept rule, with the comments above it, in the order of the file. These are the comments after the line where
 *    the statement before the rule ends, for example a `# METADATA` block. See [commentsBefore].
 *    As in OPA, a `# METADATA` block in the body of a rule belongs to the next rule. If the rule with the block is not kept,
 *    the text has the block above the next rule. See [movedBlocks].
 *
 * The text does not depend on the rules that are not kept. Thus a change to an unreachable rule does not change it.
 */
internal fun shakenSource(file: RegoFile, module: Module, kept: Set<Span>, keepPackage: Boolean): RegoFile? {
    val source = file.source
    val rules = module.rules.filter { it.span in kept }
    if (rules.isEmpty() && !keepPackage) return null
    val names = rules.flatMap { rule -> rule.terms().filterIsInstance<Var>().map { it.name } }.toSet()
    val imports = module.imports.filter { it.changesLanguage() || it.name() in names }
    val parts = listOf(source.substring(0, module.packageSpan!!.end)) +
        listOfNotNull(imports.joinToString("\n") { source.substring(it.span!!) }.ifEmpty { null }) +
        rules.map { movedBlocks(source, module, it, kept) + source.substring(commentsBefore(source, module, it.span!!.start), it.span!!.end) }
    return RegoFile(parts.joinToString("\n\n") + "\n")
}

private fun String.substring(span: Span) = substring(span.start, span.end)

/** `import future.keywords...` and `import rego.v1` change the language of the module. */
private fun Import.changesLanguage() = (path.head as? Var)?.name in setOf("future", "rego")

/** The name that the module uses for the import: the alias, or the last part of the path. */
private fun Import.name(): String? = alias ?: ((path.path.lastOrNull() as? Scalar)?.value as? Str)?.value ?: (path.head as? Var)?.name

/**
 * The text of the `# METADATA` blocks of [rule] that are in the body of a rule that is not [kept], each with a line end.
 * The shaken text does not have the rule with the blocks, so the blocks must come above [rule].
 * A block is the comment `# METADATA` and the comments in column 1 on the rows below it, up to the next `# METADATA`.
 */
private fun movedBlocks(source: String, module: Module, rule: Rule, kept: Set<Span>): String {
    val lines = source.split('\n')
    val lineStarts = lines.runningFold(0) { start, line -> start + line.length + 1 }
    fun isMetadata(line: String) = line.startsWith("#") && line.drop(1).trim().startsWith("METADATA")
    return rule.annotations.map { it.location.row - 1 }
        .filter { row -> module.rules.any { it.span!!.start < lineStarts[row] && lineStarts[row] < it.span!!.end && it.span !in kept } }
        .joinToString("") { row ->
            (listOf(lines[row]) + lines.drop(row + 1).takeWhile { it.startsWith("#") && !isMetadata(it) }).joinToString("") { "$it\n" }
        }
}

/**
 * The start of the line of the first comment above the statement at [start], or [start] if there is none.
 * Only whitespace and comments come between two statements, so a `#` there starts a comment.
 * The search starts on the line after the end of the statement before, so a comment at the end of that statement stays with it.
 */
private fun commentsBefore(source: String, module: Module, start: Int): Int {
    val ends = listOf(module.packageSpan!!.end) + module.imports.map { it.span!!.end } + module.rules.map { it.span!!.end }
    val previousEnd = ends.filter { it <= start }.max()
    val from = source.indexOf('\n', previousEnd).let { if (it < 0 || it >= start) start else it + 1 }
    val comment = source.indexOf('#', from).takeIf { it in from until start } ?: return start
    return source.lastIndexOf('\n', comment) + 1
}
