package rego4k.parse

import parser4k.Parser
import parser4k.inOrder
import parser4k.map
import parser4k.optional
import rego4k.value.Str
import rego4k.ast.Import
import rego4k.ast.term.Scalar
import rego4k.ast.term.Var
import rego4k.parse.term.refTerm

/** `import data.x`, or `import data.x as y`. Some imports enable `and`, `or` and `not { }` for the rest of the module. */
internal val Grammar.importDecl: Parser<Import> by parser {
    inOrder(keyword("import"), space, refTerm, optional(inOrder(space, keyword("as"), space, identifier))).map { (_, _, path, alias) ->
        val name = (path.head as? Var)?.name + path.path.joinToString("") { p -> "." + ((p as? Scalar)?.value as? Str)?.value }
        if (name in LOGIC_IMPORTS) logicOps = true
        Import(path, alias?.let { (_, _, _, name) -> name })
    }
}

private val LOGIC_IMPORTS = setOf("future.keywords", "future.keywords.and", "future.keywords.or", "future.keywords.not", "rego.v2")
