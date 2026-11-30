package rego4k.parser

import rego4k.ast.terms.Ref
import parser4k.Parser
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.zeroOrMore
import rego4k.builtins.Builtins
import rego4k.values.Value
import rego4k.ast.Import
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.parser.terms.refTerm
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Annotations
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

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

/** `package a.b.c`. */
private val Grammar.packageDecl: Parser<Ref> by parser { inOrder(keyword("package"), space, refTerm).map { (_, _, ref) -> ref } }

/** An [Import] or a [Rule]. */
private val Grammar.statement: Parser<Any> by parser { oneOf(importDecl, defaultRule, definedRule) }

private fun withAnnotations(r: Rule, a: Value): Rule = when (r) {
    is Rule.Default -> r.copy(annotations = a)
    is Rule.Defined -> r.copy(annotations = a)
}
