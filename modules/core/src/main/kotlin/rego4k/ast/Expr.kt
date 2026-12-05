package rego4k.ast

import rego4k.ast.traversals.equalNodes
import java.util.Objects
import rego4k.ast.exprkinds.*
import rego4k.ast.sources.Location

/**
 * One expression of a [Body]. It holds:
 * - What the expression does ([kind]). `not` is a kind too: [Not].
 * - Any `with` modifiers. While the evaluator evaluates the expression, these modifiers replace parts of `input`
 *   or `data`, or a function.
 *
 * ```rego
 * input.user == "alice"                # Expr(TermExpr(equal(input.user, "alice")))
 * not deny                             # Expr(Not(Expr(TermExpr(deny))))
 * allow with input.user as "bob"       # Expr(TermExpr(allow), with = [With(input.user, "bob")])
 * ```
 */
data class Expr @JvmOverloads constructor(
    val kind: ExprKind,
    /** The `with target as value` modifiers. The evaluator applies them in order. */
    val with: List<With> = emptyList(),
    val location: Location? = null,
    /**
     * True for an expression that OPA's compiler makes, for example `__local0__ = input.x` for a ref in an operand. OPA
     * keeps the flag in its AST JSON (`generated`). It does not take part in `equals` and `hashCode`.
     */
    val generated: Boolean = false,
) {
    // The parts computed their hashes when they were made, so this needs no recursion. The hash leaves out the location:
    // the hash of its text takes time in proportion to the length of the text, and equal expressions still have equal hashes.
    private val hash = Objects.hash(kind, with)

    override fun equals(other: Any?) = other is Expr && equalNodes(this, other)
    override fun hashCode() = hash
}
