package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.parser.bodyBefore
import rego4k.ast.traversals.terms
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

/**
 * `{...}`: an [ObjectTerm] (`{"a": 1}`, and `{}`), a [SetTerm] (`{1, 2}`), an [ObjectCompr] (`{k: v | ...}`)
 * or a [SetCompr] (`{x | ...}`). One parser reads all of them, because they start in the same way.
 *
 * As in OPA, the head of a set comprehension and the value of an object comprehension are terms without operators.
 * After an operator, the braces hold a collection, and a `|` is a set union: `{x - y | z}` is a set with one item.
 * The key of an object comprehension can have operators: `{x + 1: y | ...}`.
 * If no body comes after the `|`, the `|` is a set union in the first item, as in OPA: `{a | b, c}`.
 */
@Rego4kVolatile val Grammar.braces: Parser<Term> by parser {
    Parser { input ->
        val open = inOrder(char('{'), space).parse(input) ?: return@Parser fail(input, "'{'")
        char('}').parse(open.nextInput)?.let { return@Parser Output(ObjectTerm(emptyList()), it.nextInput) }
        val bar = inOrder(space, char('|'), space)
        // As in OPA's scanner, `:=` is one token, so its `:` does not separate a key and a value.
        val colonToken = Parser { at -> char(':').parse(at)?.takeIf { src.getOrNull(it.nextInput.offset) != '=' } }
        val colon = inOrder(space, colonToken, space)
        val bodyToEnd = inOrder(bodyBefore("}"), space, token("}")).map { (body, _, _) -> body }
        // As in OPA, a comma can come after the `{`. Then the braces hold a set or an object: `{, 1}` is `{1}`.
        val comma = inOrder(char(','), space).parse(open.nextInput)
        val first = comma?.nextInput ?: open.nextInput

        val head = unary.parse(first) ?: return@Parser fail(first, "term")
        if (comma == null) bar.parse(head.nextInput)?.let { b ->
            // As in OPA, if the body fails at a token that is not `,`, the braces fail.
            val (body, reached) = failuresOf { bodyToEnd.parse(b.nextInput) }
            if (body != null) return@Parser Output(SetCompr(head.payload, body.payload), body.nextInput)
            if (reached != null && src.getOrNull(reached) != ',') return@Parser null
        }
        val key = if (oneOf(bar, colon).parse(head.nextInput) != null) head else term.parse(first) ?: return@Parser null
        colon.parse(key.nextInput)?.let { afterColon ->
            val value = unary.parse(afterColon.nextInput) ?: return@Parser fail(afterColon.nextInput, "term")
            // As in OPA, if the body fails, the braces can hold an object, and the errors of the body are not errors.
            if (comma == null) bar.parse(value.nextInput)?.let { b ->
                speculative { bodyToEnd.parse(b.nextInput) }?.let { body -> return@Parser Output(ObjectCompr(key.payload, value.payload, body.payload), body.nextInput) }
            }
            // As in OPA, if no `:` comes after a later key, the note is `expected ":"`.
            val entryColon = Parser { at -> colon.parse(at) ?: null.also { note(space.parse(at)!!.nextInput.offset, "expected \":\"") } }
            val entry = inOrder(term, entryColon, term).map { (key, _, value) -> key to value }
            val items = inOrder(commaList(entry, "}", "non-terminated object"), space, token("}")).parse(first) ?: return@Parser null
            val (entries, _, _) = items.payload
            // As in OPA, if two keys are the same term, the later value replaces the earlier value.
            val unique = LinkedHashMap<Term, Term>().apply { entries.forEach { (key, value) -> put(key, value) } }
            return@Parser Output(ObjectTerm(unique.toList()), items.nextInput)
        }
        val items = inOrder(commaList(term, "}", "non-terminated set"), space, token("}")).parse(first) ?: return@Parser null
        val (terms, _, _) = items.payload
        Output(SetTerm(terms), items.nextInput)
    }
}
