package rego4k.ast

import rego4k.Value

data class Location(val file: String, val row: Int, val col: Int) {
    override fun toString() = "$file:$row"
}

/** A Rego term: anything that can appear as an operand. */
sealed interface Term

data class Scalar(val value: Value) : Term
data class Var(val name: String) : Term {
    val isWildcard get() = name.startsWith("\$_") || name == "_"
    val isGenerated get() = name.startsWith("$")
}

/** `head.path[0].path[1]...`. The head is a Var for plain refs, or any term (call, array, ...). */
data class Ref(val head: Term, val path: List<Term>) : Term {
    fun append(t: Term) = Ref(head, path + t)
    val headVar get() = head as? Var
}

data class ArrayTerm(val items: List<Term>) : Term
data class SetTerm(val items: List<Term>) : Term
data class ObjectTerm(val entries: List<Pair<Term, Term>>) : Term
data class ArrayCompr(val head: Term, val body: Body) : Term
data class SetCompr(val head: Term, val body: Body) : Term
data class ObjectCompr(val key: Term, val value: Term, val body: Body) : Term

/** A call such as `count(x)` or `a + b`. The operator is a ref, e.g. `data.pkg.f` or `plus`. */
data class Call(val op: Ref, val args: List<Term>, val location: Location? = null) : Term {
    val opName: String get() = refToName(op)
}

/** `$"... {expr} ..."`; parts are literal strings, terms, or [Expr]s (a term with `with` modifiers). */
data class TemplateString(val parts: List<Any /* String | Term */>) : Term

fun refToName(ref: Ref): String = buildString {
    append((ref.head as Var).name)
    ref.path.forEach { append('.').append(((it as Scalar).value as rego4k.Str).value) }
}

typealias Body = List<Expr>

data class With(val target: Ref, val value: Term)

sealed interface ExprKind

/** A plain term, or a call used as a statement (`x = 1`, `count(a) > 0`, `f(x)`). */
data class TermExpr(val term: Term) : ExprKind

/** `some x, y` */
data class SomeDecl(val vars: List<Var>) : ExprKind

/** `some k, v in coll` / `some v in coll` */
data class SomeIn(val key: Term?, val value: Term, val collection: Term) : ExprKind

/** A braced or parenthesised group of expressions, used with `and`/`or`/`not` (succeeds at most once, own scope). */
data class Block(val body: Body) : ExprKind

/** `left and right` / `left or right`: an existence check over both operands; binds nothing. */
data class Logic(val isAnd: Boolean, val left: Expr, val right: Expr) : ExprKind

/** `every k, v in domain { body }` */
data class Every(val key: Term?, val value: Term, val domain: Term, val body: Body) : ExprKind

data class Expr(
    val kind: ExprKind,
    val negated: Boolean = false,
    val with: List<With> = emptyList(),
    val location: Location? = null,
)

enum class RuleKind { SINGLE, MULTI, FUNCTION }

data class Head(
    /** Full head ref, e.g. `p`, `p.q[x]`. After compilation, prefixed with `data.<package>`. */
    val ref: Ref,
    val args: List<Term>? = null,
    /** For `contains` rules: the member term. */
    val key: Term? = null,
    val value: Term? = null,
    val assign: Boolean = false,
)

data class Rule(
    val head: Head,
    val body: Body,
    val isDefault: Boolean = false,
    val elseRule: Rule? = null,
    val location: Location? = null,
    /** Normalised `# METADATA` annotations (an object including `scope`), if any. */
    val annotations: Value? = null,
) {
    val kind: RuleKind
        get() = when {
            head.args != null -> RuleKind.FUNCTION
            head.key != null -> RuleKind.MULTI
            else -> RuleKind.SINGLE
        }
}

data class Import(val path: Ref, val alias: String?)

data class Module(
    val pkg: Ref,
    val imports: List<Import>,
    val rules: List<Rule>,
    val file: String,
    /** Annotations attached to the package declaration. */
    val annotations: Value? = null,
)
