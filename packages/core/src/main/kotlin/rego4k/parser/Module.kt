package rego4k.parser

import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.typeName
import rego4k.errors.RegoException
import rego4k.values.Str
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.zeroOrMore
import rego4k.builtins.Builtins
import rego4k.values.Value
import rego4k.ast.Import
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.parser.terms.term
import rego4k.parser.terms.variable
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Annotations
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

/** Parses the source text as a module: `package`, then imports and rules. `# METADATA` blocks become annotations. */
internal fun Grammar.parseModule(builtins: Builtins): Module {
    val annotations = Annotations.scan(src, file, builtins)
    var packageRow = 0
    var packageSpan: Span? = null
    val pkg = Parser { input ->
        packageDecl.parse(input)?.also {
            packageRow = location(input.offset).row
            packageSpan = Span(input.offset, it.nextInput.offset)
        }
    }
    val (ref, statements) = parseAll(inOrder(pkg, zeroOrMore(inOrder(space, statement).map { (_, s) -> s })))
    return Module(
        pkg = ref,
        imports = statements.filterIsInstance<Import>(),
        rules = statements.filterIsInstance<Rule>().map { r ->
            annotations[r.location?.row]?.let { withAnnotations(r, Annotations.normalize(it, "rule")) } ?: r
        },
        annotations = annotations[packageRow]?.let { Annotations.normalize(it, "package") },
        packageSpan = packageSpan,
    )
}

/** `package a.b.c` or `package a["b"].c`. */
private val Grammar.packageDecl: Parser<Ref> by parser {
    inOrder(keyword("package"), space, variable, zeroOrMore(packageKey)).map { (_, _, head, keys) -> Ref(head, keys) }
}

/** `.name` or `[term]`. As in OPA, a term in brackets that is not a string is a parse error. */
private val Grammar.packageKey: Parser<Term> by parser {
    val key = Parser { input ->
        term.parse(input)?.also {
            val t = it.payload
            if (!(t is Scalar && t.value is Str)) throw RegoException.parse(location(input.offset), "unexpected ${t.typeName} token: expecting string")
        }
    }
    oneOf(
        inOrder(char('.'), anyWord).map { (_, name) -> Scalar(Str(name)) },
        inOrder(char('['), space, key, space, token("]")).map { (_, _, t, _, _) -> t },
    )
}

/** An [Import] or a [Rule]. */
private val Grammar.statement: Parser<Any> by parser { oneOf(importDecl, defaultRule, definedRule) }

private fun withAnnotations(r: Rule, a: Value): Rule = when (r) {
    is Rule.Default -> r.copy(annotations = a)
    is Rule.Defined -> r.copy(annotations = a)
}
