package rego4k.parser.terms

import java.nio.CharBuffer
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
import rego4k.ast.terms.at
import rego4k.ast.terms.typeName
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.dotKey
import rego4k.parser.grammar.keyEnd
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

/**
 * A [primary] term, then its suffixes: `.name` and `[term]` make a [Ref], and `(args)` makes a [Call].
 * For example `input.users[0].name` and `count(xs)`. No whitespace can come before a suffix.
 * As in OPA, a `.`, a `[` or a `(` after the term starts a suffix, and the term fails if the suffix fails.
 * `set()` is the empty set. As in OPA, a scalar or a template string cannot have suffixes: `null.a` is a parse error.
 * OPA records this error, and its parse continues with the suffixes ([Grammar.recordError]).
 */
@Rego4kVolatile val Grammar.postfixTerm: Parser<Term> by parser {
    Parser { input ->
        val p = primary.parse(input) ?: return@Parser null
        var t = p.payload
        var cur = p.nextInput
        if ((t is Scalar || t is TemplateString) && src.getOrNull(cur.offset)?.let { it in ".[(" } == true)
            recordError(input.offset, "illegal ref (head cannot be ${t.typeName})")
        // As in OPA, the text of a ref or a call starts at the last token of the primary term, for example at the `]` of
        // `[1][0]`. Its row and its column are the start of the primary term.
        val textStart = if (src.getOrNull(cur.offset - 1)?.let { it in ")]}" } == true) cur.offset - 1 else input.offset
        fun refLocation(end: Int) = location(input.offset).copy(text = CharBuffer.wrap(src, textStart, end))
        while (true) {
            val s = suffix.parse(cur) ?: if (src.getOrNull(cur.offset)?.let { it in ".[(" } == true) return@Parser null else break
            t = when (val sx = s.payload) {
                is Suffix.Path -> (if (t is Ref) t.append(sx.term) else Ref(t, listOf(sx.term))).at(refLocation(s.nextInput.offset))
                is Suffix.Args -> {
                    // As in OPA, any term with a path can be an operator (`input[0](1)`), but args cannot come after a call.
                    if (t is Call) break
                    val op = t as? Ref ?: Ref(t, emptyList(), t.location)
                    if (op == Ref(Var("set"), emptyList()) && sx.args.isEmpty()) SetTerm(emptyList(), refLocation(s.nextInput.offset))
                    else Call(op, sx.args, refLocation(s.nextInput.offset))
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
@Rego4kVolatile val Grammar.refTerm: Parser<Ref> by parser {
    Parser { input ->
        val t = postfixTerm.parse(input) ?: return@Parser null
        val ref = when (val p = t.payload) {
            is Ref -> p
            is Var -> Ref(p, emptyList(), p.location)
            else -> return@Parser fail(input, "reference")
        }
        if (ref.head == Var("contains")) fail(input, "reference") else Output(ref, t.nextInput)
    }
}

private sealed interface Suffix {
    /** `.name` or `[term]`. */
    data class Path(val term: Term) : Suffix
    /** `(args)`. */
    data class Args(val args: List<Term>) : Suffix
}

private val Grammar.suffix: Parser<Suffix> by parser {
    oneOf(
        inOrder(char('.'), located(dotKey.map { Scalar(Str(it)) })).map { (_, key) -> Suffix.Path(key) },
        inOrder(char('['), space, ref { infixTerm }, space, keyEnd).map { (_, _, key, _, _) -> Suffix.Path(key) },
        inOrder(char('('), space, commaList(ref { term }, ")"), space, token(")")).map { (_, _, args, _, _) -> Suffix.Args(args) },
    )
}
