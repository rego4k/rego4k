package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.optional
import rego4k.ast.Import
import rego4k.parser.terms.refTerm
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

/** `import data.x`, or `import data.x as y`. Some imports enable `and`, `or` and `not { }` for the rest of the module (see [Grammar.logicOps] and [Grammar.notBodies]). */
internal val Grammar.importDecl: Parser<Import> by parser {
    Parser { input ->
        val out = inOrder(keyword("import"), space, refTerm, optional(inOrder(space, keyword("as"), space, identifier))).parse(input)
            ?: return@Parser null
        val (_, _, path, alias) = out.payload
        val decl = Import(path, alias?.let { (_, _, _, name) -> name }, Span(input.offset, out.nextInput.offset))
        if (decl.dottedPath in LOGIC_IMPORTS) logicOps = true
        if (decl.enablesNotBodies) notBodies = true
        Output(decl, out.nextInput)
    }
}

private val LOGIC_IMPORTS = setOf("future.keywords", "future.keywords.and", "future.keywords.or", "future.keywords.not", "rego.v2")
