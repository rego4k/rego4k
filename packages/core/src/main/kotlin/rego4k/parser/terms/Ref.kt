package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.ref
import rego4k.values.Str
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.typeName
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

/**
 * A [primary] term, then its suffixes: `.name` and `[term]` make a [Ref], and `(args)` makes a [Call].
 * For example `input.users[0].name` and `count(xs)`. No whitespace can come before a suffix.
 * `set()` is the empty set. As in OPA, a scalar or a template string cannot have suffixes: `null.a` is a parse error.
 */
internal val Grammar.postfixTerm: Parser<Term> by parser {
    Parser { input ->
        val p = primary.parse(input) ?: return@Parser null
        var t = p.payload
        var cur = p.nextInput
        if ((t is Scalar || t is TemplateString) && src.getOrNull(cur.offset)?.let { it in ".[(" } == true)
            return@Parser failWith(input.offset, "illegal ref (head cannot be ${t.typeName})")
        while (true) {
            val s = suffix.parse(cur) ?: break
            t = when (val sx = s.payload) {
                is Suffix.Path -> if (t is Ref) t.append(sx.term) else Ref(t, listOf(sx.term))
                is Suffix.Args -> {
                    val op = callOperator(t) ?: return@Parser fail(cur, "call operator")
                    if (op.path.isEmpty() && (op.head as Var).name == "set" && sx.args.isEmpty()) SetTerm(emptyList())
                    else Call(op, sx.args, location(sx.offset))
                }
            }
            cur = s.nextInput
        }
        Output(t, cur)
    }
}

/**
 * A term that must be a ref, for example the target of `with` or the path of `import`. A variable is a ref with no path.
 * As in OPA, the ref cannot start with `contains`: it is a keyword here.
 */
internal val Grammar.refTerm: Parser<Ref> by parser {
    Parser { input ->
        val t = postfixTerm.parse(input) ?: return@Parser null
        val ref = when (val p = t.payload) {
            is Ref -> p
            is Var -> Ref(p, emptyList())
            else -> return@Parser fail(input, "reference")
        }
        if (ref.head == Var("contains")) fail(input, "reference") else Output(ref, t.nextInput)
    }
}

private sealed interface Suffix {
    /** `.name` or `[term]`. */
    data class Path(val term: Term) : Suffix
    /** `(args)`, at [offset]. */
    data class Args(val args: List<Term>, val offset: Int) : Suffix
}

private val Grammar.suffix: Parser<Suffix> by parser {
    oneOf(
        inOrder(char('.'), anyWord).map { (_, name) -> Suffix.Path(Scalar(Str(name))) },
        inOrder(char('['), space, ref { infixTerm }, space, token("]")).map { (_, _, key, _, _) -> Suffix.Path(key) },
        Parser { input ->
            inOrder(char('('), space, commaList(ref { term }), space, token(")")).parse(input)?.let { out ->
                val (_, _, args, _, _) = out.payload
                Output(Suffix.Args(args, input.offset), out.nextInput)
            }
        },
    )
}

/** The function that `t(...)` calls: a variable, or a ref with only names in its path, such as `strings.count`. */
private fun callOperator(t: Term): Ref? = when (t) {
    is Var -> Ref(t, emptyList())
    is Ref -> t.takeIf { t.head is Var && t.path.all { it is Scalar && it.value is Str } }
    else -> null
}
