package rego4k.parser.annotations

import rego4k.ast.Import
import rego4k.ast.Rule
import rego4k.ast.annotations.Annotation
import rego4k.ast.sources.Span
import rego4k.builtins.contexts.PureBuiltinContext
import rego4k.errors.RegoException
import rego4k.parser.grammar.Grammar
import rego4k.optins.Rego4kVolatile

/**
 * The `# METADATA` blocks of each statement: the package [Span], an [Import] or a [Rule].
 * As in OPA, a block belongs to the first statement below its first row. A statement can have more than one block.
 * As each parse error, an error in the YAML of a block has the line of the source and a `^` below the error.
 * As in OPA, an error of the scope of a block does not have them.
 */
@Rego4kVolatile fun Grammar.statementBlocks(statements: List<Any>, context: PureBuiltinContext): Map<Any, List<Annotations.Block>> {
    val rows = statements.map { location(it.start()).row }
    val out = HashMap<Any, MutableList<Annotations.Block>>()
    val blocks = try {
        Annotations.blocks(commentList(), context)
    } catch (e: RegoException) {
        throw error(offset(e.location!!), e.message)
    }
    for (block in blocks) {
        val statement = statements.getOrNull(rows.indexOfFirst { it > block.location.row })
        Annotations.checkScope(block, statement?.let { statementName(it) })
        out.getOrPut(statement!!) { mutableListOf() } += block
    }
    return out
}

private fun Any.start(): Int = when (this) {
    is Span -> start
    is Import -> span!!.start
    else -> (this as Rule).span!!.start
}

private fun statementName(statement: Any) = when (statement) {
    is Span -> "package"
    is Import -> "import"
    else -> "rule"
}

/** The [Annotation] of [block], with the [defaultScope] if the block has no `scope`. */
@Rego4kVolatile fun annotation(block: Annotations.Block, defaultScope: String) = Annotation(Annotations.withScope(block.annotations, defaultScope), block.location)

@Rego4kVolatile fun withAnnotations(r: Rule, a: List<Annotation>): Rule = when (r) {
    is Rule.Default -> r.copy(annotations = a)
    is Rule.Defined -> r.copy(annotations = a)
}
