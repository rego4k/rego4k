package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.parser.body
import rego4k.ast.traversals.terms
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

/**
 * `{...}`: an [ObjectTerm] (`{"a": 1}`, and `{}`), a [SetTerm] (`{1, 2}`), an [ObjectCompr] (`{k: v | ...}`)
 * or a [SetCompr] (`{x | ...}`). One parser reads all of them, because they start in the same way.
 * After the first term, a `:` shows an object, and a `|` shows a comprehension.
 * If no body comes after the `|`, the `|` is a set union in the first item, as in OPA: `{a | b, c}`.
 */
internal val Grammar.braces: Parser<Term> by parser {
    Parser { input ->
        val open = inOrder(char('{'), space).parse(input) ?: return@Parser fail(input, "'{'")
        char('}').parse(open.nextInput)?.let { return@Parser Output(ObjectTerm(emptyList()), it.nextInput) }
        // The first term has no `|`, so that the `|` of a comprehension can end it.
        val first = intersection.parse(open.nextInput) ?: return@Parser fail(open.nextInput, "term")
        val bar = inOrder(space, char('|'), space)
        val bodyToEnd = inOrder(body, space, token("}")).map { (body, _, _) -> body }

        inOrder(space, char(':'), space).parse(first.nextInput)?.let { colon ->
            val value = intersection.parse(colon.nextInput) ?: return@Parser fail(colon.nextInput, "term")
            bar.parse(value.nextInput)?.let { b ->
                bodyToEnd.parse(b.nextInput)?.let { body -> return@Parser Output(ObjectCompr(first.payload, value.payload, body.payload), body.nextInput) }
            }
            val entry = inOrder(term, space, char(':'), space, term).map { (key, _, _, _, value) -> key to value }
            val items = inOrder(commaList(entry), space, token("}")).parse(open.nextInput) ?: return@Parser null
            val (entries, _, _) = items.payload
            // As in OPA, if two keys are the same term, the later value replaces the earlier value.
            val unique = LinkedHashMap<Term, Term>().apply { entries.forEach { (key, value) -> put(key, value) } }
            return@Parser Output(ObjectTerm(unique.toList()), items.nextInput)
        }
        bar.parse(first.nextInput)?.let { b ->
            bodyToEnd.parse(b.nextInput)?.let { body -> return@Parser Output(SetCompr(first.payload, body.payload), body.nextInput) }
        }
        val items = inOrder(commaList(term), space, token("}")).parse(open.nextInput) ?: return@Parser null
        val (terms, _, _) = items.payload
        Output(SetTerm(terms), items.nextInput)
    }
}
