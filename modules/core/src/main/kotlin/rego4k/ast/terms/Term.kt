package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.*
import rego4k.optins.Rego4kVolatile

import rego4k.values.RegoText
import rego4k.values.Str

/**
 * A Rego term. A term is anything that can be an operand, from a literal to a comprehension.
 *
 * ```rego
 * 1, "a", true, null           # Scalar(Num(1)), Scalar(Str("a")), Scalar(Bool.TRUE), Scalar(Null)
 * x, _                         # Var("x"), Var("$_0")
 * input.user.roles[0]          # Ref(Var("input"), [Scalar("user"), Scalar("roles"), Scalar(0)])
 * [1, x], {1, x}, {"k": x}     # ArrayTerm([1, x]), SetTerm([1, x]), ObjectTerm([("k", x)])
 * [x | some x in xs]           # ArrayCompr(head = x, body = [SomeIn(value = x, collection = xs)])
 * count(xs), a + b             # Call(Ref(count), [xs]), Call(Ref(plus), [a, b])
 * $"hello {input.name}"        # TemplateString(["hello ", input.name])
 * ```
 *
 * The `#` comments show the AST in a short notation:
 * - Variables and literals have the same form as in Rego, for example `x`, `"a"` and `1`.
 * - Refs also have the same form as in Rego. For example, `input.user` means `Ref(input, ["user"])`.
 * - A call has the form `op(args)`, where `op` is the operator name. For example, `a + b` is `plus(a, b)`.
 * - Each other node shows the name of its class.
 */
sealed interface Term {
    /**
     * The location of the term in the source, or null for a term that the compiler made. As in OPA, the location of a
     * term is the start of its first token. The location does not take part in `equals` and `hashCode`: two terms
     * with the same content at different places are equal. `copy` keeps the location.
     */
    val location: Location?
}

/** This term at [location]. The parser gives each term its location with this function. */
fun Term.at(location: Location?): Term = when (this) {
    is Var -> copy(location = location)
    is Scalar -> copy(location = location)
    is Ref -> copy(location = location)
    is Call -> copy(location = location)
    is ArrayTerm -> copy(location = location)
    is SetTerm -> copy(location = location)
    is ObjectTerm -> copy(location = location)
    is ArrayCompr -> copy(location = location)
    is SetCompr -> copy(location = location)
    is ObjectCompr -> copy(location = location)
    is TemplateString -> copy(location = location)
}

/**
 * [node], a term or an expression, with [location] on each node in it: each term, expression, `with`, `some` and
 * `every`. OPA's parser does this (`setLocRecursive`) for the body of an `else` branch without braces, and for the head
 * of a more body (`p if { a } { b }`).
 */
@Rego4kVolatile fun <N : Any> relocated(node: N, location: Location): N {
    val relocate = DeepRecursiveFunction<Any, Any> { x ->
        suspend fun DeepRecursiveScope<Any, Any>.t(t: Term) = callRecursive(t) as Term
        suspend fun DeepRecursiveScope<Any, Any>.e(e: Expr) = callRecursive(e) as Expr
        suspend fun DeepRecursiveScope<Any, Any>.b(b: Body) = b.map { e(it) }
        when (x) {
            is Var -> x.copy(location = location)
            is Scalar -> x.copy(location = location)
            is Ref -> Ref(t(x.head), x.path.map { t(it) }, location)
            is Call -> Call(t(x.op) as Ref, x.args.map { t(it) }, location)
            is ArrayTerm -> ArrayTerm(x.items.map { t(it) }, location)
            is SetTerm -> SetTerm(x.items.map { t(it) }, location)
            is ObjectTerm -> ObjectTerm(x.entries.map { (k, v) -> t(k) to t(v) }, location)
            is ArrayCompr -> ArrayCompr(t(x.head), b(x.body), location)
            is SetCompr -> SetCompr(t(x.head), b(x.body), location)
            is ObjectCompr -> ObjectCompr(t(x.key), t(x.value), b(x.body), location)
            is TemplateString -> TemplateString(x.parts.map { if (it is String) it else callRecursive(it) }, location, x.textLocations.map { location })
            is Expr -> {
                val kind = when (val k = x.kind) {
                    is TermExpr -> TermExpr(t(k.term))
                    is SomeDecl -> SomeDecl(k.vars.map { t(it) as Var }, location)
                    is SomeIn -> SomeIn(k.key?.let { t(it) }, t(k.value), t(k.collection), location, location, location)
                    is Every -> Every(k.key?.let { t(it) }, t(k.value), t(k.domain), b(k.body), location)
                    is Not -> Not(e(k.expr))
                    is Block -> Block(b(k.body))
                    is Logic.And -> Logic.And(e(k.left), e(k.right))
                    is Logic.Or -> Logic.Or(e(k.left), e(k.right))
                }
                x.copy(kind = kind, with = x.with.map { With(t(it.target) as Ref, t(it.value), location) }, location = location)
            }
            else -> error("not a term or an expression: $x")
        }
    }
    @Suppress("UNCHECKED_CAST")
    return relocate(node) as N
}

/**
 * True if the term has only vars, scalars, arrays, sets and objects. Such a term binds no vars when the evaluator
 * evaluates it, so it can be evaluated if and only if each of its vars is bound (see `ast/traversals/Evaluable.kt`).
 * An array, a set and an object compute it when they are made.
 */
val Term.isPattern: Boolean
    get() = when (this) {
        is Var, is Scalar -> true
        is ArrayTerm -> isPattern
        is SetTerm -> isPattern
        is ObjectTerm -> isPattern
        is Ref, is Call, is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> false
    }

/** OPA's name of the kind of a term (`ast.TypeName`), for error messages. For example `number`, `var` and `arraycomprehension`. */
val Term.typeName: String
    get() = when (this) {
        is Scalar -> value.typeName
        is Var -> "var"
        is Ref -> "ref"
        is Call -> "call"
        is ArrayTerm -> "array"
        is ObjectTerm -> "object"
        is SetTerm -> "set"
        is ArrayCompr -> "arraycomprehension"
        is ObjectCompr -> "objectcomprehension"
        is SetCompr -> "setcomprehension"
        is TemplateString -> "templatestring"
    }

/**
 * The term as Rego text, as OPA prints a term in an error, for example `input.users[0]` or `count(xs)`.
 * [varText] gives the text of each var. A comprehension shows only its head, for example `[x | ...]`.
 */
@JvmOverloads fun Term.text(varText: (Var) -> String = { it.name }): String = when (this) {
    is Var -> varText(this)
    is Scalar -> RegoText.format(value)
    is Ref -> head.text(varText) + path.joinToString("") { p ->
        val v = (p as? Scalar)?.value
        if (v is Str && IDENTIFIER.matches(v.value)) ".${v.value}" else "[${p.text(varText)}]"
    }
    is ArrayTerm -> items.joinToString(", ", "[", "]") { it.text(varText) }
    is SetTerm -> if (items.isEmpty()) "set()" else items.joinToString(", ", "{", "}") { it.text(varText) }
    is ObjectTerm -> entries.joinToString(", ", "{", "}") { (k, v) -> "${k.text(varText)}: ${v.text(varText)}" }
    is Call -> refToName(op) + args.joinToString(", ", "(", ")") { it.text(varText) }
    is ArrayCompr -> "[${head.text(varText)} | ...]"
    is SetCompr -> "{${head.text(varText)} | ...}"
    is ObjectCompr -> "{${key.text(varText)}: ${value.text(varText)} | ...}"
    is TemplateString -> "\$\"...\""
}

private val IDENTIFIER = Regex("[a-zA-Z_][a-zA-Z0-9_]*")

/** True if the term has no var, no ref, no call and no comprehension (OPA's `IsConstant`), for example `[1, {"a": 2}]`. */
val Term.isConstant: Boolean get() = constant(this)

/** The function of [isConstant]. It is deep-recursive, so a deep term does not overflow the stack. */
private val constant = DeepRecursiveFunction<Term, Boolean> { t ->
    when (t) {
        is Scalar -> true
        is ArrayTerm -> t.items.all { callRecursive(it) }
        is SetTerm -> t.items.all { callRecursive(it) }
        is ObjectTerm -> t.entries.all { (k, v) -> callRecursive(k) && callRecursive(v) }
        else -> false
    }
}
