package rego4k.bundles.shaking.modules

import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.annotations.Annotation
import rego4k.ast.sources.Span
import rego4k.optins.Rego4kVolatile

/**
 * The `# METADATA` blocks in the body of a rule, in the [source] text of [module]. As in OPA, such a block belongs to the
 * next statement, not to the rule that has it in its body. Tree shaking keeps only the rules in [kept]. Thus it must
 * keep each block with the rule that it belongs to:
 *
 * ```rego
 * unused if {                     # not kept
 *     input.x
 * # METADATA                      # belongs to `allow`: the shaken text has it above `allow`
 * # title: Allow
 * }
 * allow if {                      # kept
 *     input.y
 * # METADATA                      # belongs to `other`: the shaken text of `allow` does not have it,
 * # title: Other                  # because else it belongs to `deny`
 * }
 * other := 1                      # not kept
 * deny := rego.metadata.rule()    # kept
 * ```
 *
 * A block is the comment `# METADATA` and the comments in column 1 on the rows below it, up to the next `# METADATA`.
 */
@Rego4kVolatile class MetadataBlocksInBodies(private val source: String, private val module: Module, private val kept: Set<Span>) {
    private val lines = source.split('\n')
    private val lineStarts = lines.runningFold(0) { start, line -> start + line.length + 1 }

    /** The text of the blocks of the kept [rule] in the body of a rule that is not kept. The shaken text has them above [rule]. */
    fun moved(rule: Rule): String =
        rule.annotations.filter { block -> module.rules.any { it.span !in kept && block in it.span!! } }.joinToString("") { text(rows(it)) }

    /**
     * The text from [start] to [end], without the blocks of the rules that are not kept.
     * In the shaken text, such a block would belong to an other rule. A comment has no effect on a rule, so the text keeps its behaviour.
     */
    fun withoutRemovedBlocks(start: Int, end: Int): String {
        val removed = module.rules.filter { it.span !in kept }.flatMap { it.annotations }.map { rows(it) }
            .filter { lineStarts[it.first] in start until end }.sortedBy { it.first }
        var from = start
        return buildString {
            for (rows in removed) {
                append(source, from, lineStarts[rows.first])
                from = lineStarts[rows.last + 1]
            }
            append(source, from, end)
        }
    }

    private operator fun Span.contains(block: Annotation) = lineStarts[rows(block).first] in start until end

    /** The rows of [block], from 0. */
    private fun rows(block: Annotation): IntRange {
        val first = block.location.row - 1
        val comments = lines.drop(first + 1).takeWhile { it.startsWith("#") && !isMetadata(it) }.size
        return first..first + comments
    }

    private fun isMetadata(line: String) = line.startsWith("#") && line.drop(1).trim().startsWith("METADATA")

    private fun text(rows: IntRange) = rows.joinToString("") { lines[it] + "\n" }
}
